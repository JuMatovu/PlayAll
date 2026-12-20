package com.example.data.football

import android.content.Context
import android.util.Log
import com.example.data.local.CategoryEntity
import com.example.data.local.ChannelCategoryCrossRef
import com.example.data.local.ChannelWithStreams
import com.example.data.local.FavoriteTeamEntity
import com.example.data.local.FootballCompetitionEntity
import com.example.data.local.FootballDao
import com.example.data.local.FootballMatchEntity
import com.example.data.local.FootballSyncStateEntity
import com.example.data.local.LeagueStandingEntity
import com.example.data.local.LiveTvDao
import com.example.data.local.MatchHighlightEntity
import com.example.data.local.MatchReminderEntity
import com.example.data.local.MatchWithBroadcasts
import com.example.data.local.SportsChannelHealthEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.TimeZone
import java.util.UUID

sealed class FootballSyncResult {
    data class Success(val matchCount: Int, val sportsChannelCount: Int) : FootballSyncResult()
    data class PartialOrError(
        val message: String,
        val httpStatusCode: Int? = null,
        val retryAfterSeconds: Int? = null,
        val hasCachedMatches: Boolean = false
    ) : FootballSyncResult()
}

class FootballRepository(
    private val context: Context,
    private val footballDao: FootballDao,
    private val liveTvDao: LiveTvDao,
    private val fixtureProvider: FootballFixtureProvider = OpenPublicFootballFixtureProvider(),
    private val broadcastProvider: SportsBroadcastProvider = SupabaseFootballBackendProvider(),
    private val sportsPlaylistClient: IptvOrgSportsPlaylistClient = IptvOrgSportsPlaylistClient()
) {
    private val syncMutex = Mutex()

    companion object {
        private const val TAG = "FootballRepository"
    }

    fun observeCompetitions(): Flow<List<FootballCompetitionEntity>> =
        footballDao.observeCompetitions()

    fun observeMatches(competitionCode: String): Flow<List<MatchWithBroadcasts>> =
        footballDao.observeMatches(competitionCode)

    fun observeSyncState(scopeKey: String = "all_matches"): Flow<FootballSyncStateEntity?> =
        footballDao.observeSyncState(scopeKey)

    fun observeSportsChannels(preferredCountry: String): Flow<List<ChannelWithStreams>> =
        liveTvDao.observeFilteredChannels(
            countryCode = "ALL",
            categoryId = "sports",
            searchQuery = "",
            preferredCountry = preferredCountry
        )

    fun observeStandings(competitionCode: String): Flow<List<LeagueStandingEntity>> =
        footballDao.observeStandings(competitionCode)

    fun observeHighlights(): Flow<List<MatchHighlightEntity>> =
        footballDao.observeHighlights()

    fun observeChannelHealth(): Flow<List<SportsChannelHealthEntity>> =
        footballDao.observeChannelHealth()

    fun observeFavoriteTeams(): Flow<List<FavoriteTeamEntity>> =
        footballDao.observeFavoriteTeams()

    fun observeReminders(): Flow<List<MatchReminderEntity>> =
        footballDao.observeReminders()

    fun isSupabaseConfigured(): Boolean =
        (broadcastProvider as? SupabaseFootballBackendProvider)?.isConfigured() ?: false

    suspend fun refreshAllFootballAndSports(
        targetDateYyyyMmDd: String? = null,
        timeZone: TimeZone = TimeZone.getDefault()
    ): FootballSyncResult = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            footballDao.insertCompetitions(OpenPublicFootballFixtureProvider.defaultEntities())
            val correlationId = UUID.randomUUID().toString().take(12)
            val now = System.currentTimeMillis()
            val prevState = footballDao.getSyncState("all_matches")

            // Honor server Retry-After cooldown when cached matches already exist
            if (prevState != null && prevState.isRateLimited && prevState.retryAfterEpochMs > now) {
                val cachedCount = footballDao.getAllMatchesSnapshot().size
                if (cachedCount > 0) {
                    val waitSec = ((prevState.retryAfterEpochMs - now) / 1000L).toInt().coerceAtLeast(1)
                    return@withContext FootballSyncResult.PartialOrError(
                        message = "Rate-limited by upstream; showing cached schedule (${waitSec}s cooldown)",
                        httpStatusCode = 429,
                        retryAfterSeconds = waitSec,
                        hasCachedMatches = true
                    )
                }
            }

            val errors = ArrayList<String>()
            var matchCount = 0
            var sportsCount = 0
            var httpStatus: Int? = null
            var retryAfterSec: Int? = null

            val (sportsRes, fixturesRes, broadcastRes) = coroutineScope {
                val sportsDeferred = async { sportsPlaylistClient.fetchSportsChannels() }
                val fixturesDeferred = async { fixtureProvider.fetchCompetitionsAndMatches(targetDateYyyyMmDd, timeZone) }
                val broadcastDeferred = async { broadcastProvider.fetchAuthorizedBroadcasts() }
                Triple(sportsDeferred.await(), fixturesDeferred.await(), broadcastDeferred.await())
            }

            sportsRes
                .onSuccess { (channels, streams, refs) ->
                    sportsCount = channels.size
                    liveTvDao.mergeSportsCatalog(
                        namespace = "sports_m3u",
                        channels = channels,
                        streams = streams,
                        categories = listOf(CategoryEntity("sports", "Sports")),
                        crossRefs = refs
                    )
                }
                .onFailure {
                    Log.w(TAG, "[$correlationId] Sports channel directory failed: ${it.message}")
                    errors.add("Sports channel directory unavailable (${it.message ?: "offline"})")
                }

            val bundle = broadcastRes.getOrNull()
            if (bundle != null) {
                if (bundle.remoteSportsChannels.isNotEmpty()) {
                    val refs = bundle.remoteSportsChannels.map { ChannelCategoryCrossRef(it.channelKey, "sports") }
                    liveTvDao.mergeSportsCatalog(
                        namespace = "supabase_sports",
                        channels = bundle.remoteSportsChannels,
                        streams = bundle.remoteSportsStreams,
                        categories = listOf(CategoryEntity("sports", "Sports")),
                        crossRefs = refs
                    )
                    sportsCount += bundle.remoteSportsChannels.size
                }
                if (bundle.healthReports.isNotEmpty()) {
                    footballDao.insertChannelHealth(bundle.healthReports)
                }
            } else {
                broadcastRes.exceptionOrNull()?.let {
                    Log.w(TAG, "[$correlationId] Broadcast backend error: ${it.message}")
                    errors.add("Broadcast backend unavailable (${it.message ?: "error"})")
                }
            }

            val combinedMatches = ArrayList<FootballMatchEntity>()
            fixturesRes
                .onSuccess { snapshot ->
                    httpStatus = snapshot.httpStatusCode
                    retryAfterSec = snapshot.retryAfterSeconds
                    combinedMatches.addAll(snapshot.matches)
                    if (bundle?.edgeMatches?.isNotEmpty() == true) {
                        combinedMatches.addAll(bundle.edgeMatches)
                    }
                    val merged = FootballCanonicalMerger.mergeMatches(combinedMatches)
                    matchCount = merged.size
                    footballDao.replaceFixturesSnapshot(
                        competitions = snapshot.competitions,
                        matches = merged,
                        streams = bundle?.streams ?: emptyList(),
                        highlights = bundle?.highlights ?: emptyList()
                    )
                    footballDao.upsertSyncState(
                        FootballSyncStateEntity(
                            scopeKey = "all_matches",
                            providerName = snapshot.providerName,
                            correlationId = correlationId,
                            lastAttemptAt = now,
                            lastSuccessAt = now,
                            matchCount = merged.size,
                            lastStatusCode = snapshot.httpStatusCode,
                            lastError = null,
                            isRateLimited = false,
                            retryAfterEpochMs = 0L
                        )
                    )
                }
                .onFailure { err ->
                    val httpEx = err as? FootballProviderHttpException
                    httpStatus = httpEx?.statusCode
                    retryAfterSec = httpEx?.retryAfterSeconds
                    val isRateLimited = httpStatus == 429
                    val retryEpoch = if (isRateLimited) now + (retryAfterSec ?: 60) * 1000L else 0L
                    Log.w(TAG, "[$correlationId] Fixture fetch failed status=$httpStatus: ${err.message}")
                    errors.add(err.message ?: "Live fixtures unavailable")

                    footballDao.upsertSyncState(
                        FootballSyncStateEntity(
                            scopeKey = "all_matches",
                            providerName = prevState?.providerName ?: "espn",
                            correlationId = correlationId,
                            lastAttemptAt = now,
                            lastSuccessAt = prevState?.lastSuccessAt ?: 0L,
                            matchCount = footballDao.getAllMatchesSnapshot().size,
                            lastStatusCode = httpStatus,
                            lastError = err.message,
                            isRateLimited = isRateLimited,
                            retryAfterEpochMs = retryEpoch
                        )
                    )
                }

            val cachedCount = footballDao.getAllMatchesSnapshot().size
            if (errors.isEmpty()) {
                FootballSyncResult.Success(matchCount, sportsCount)
            } else {
                FootballSyncResult.PartialOrError(
                    message = errors.joinToString(" • "),
                    httpStatusCode = httpStatus,
                    retryAfterSeconds = retryAfterSec,
                    hasCachedMatches = cachedCount > 0
                )
            }
        }
    }

    suspend fun getOrFetchMatchDetails(match: FootballMatchEntity): MatchDetailPayload? = withContext(Dispatchers.IO) {
        MatchDetailParser.fromStoredJson(match.detailJson)?.let { return@withContext it }
        val fetched = fixtureProvider.fetchMatchDetail(match).getOrNull()
        if (fetched != null) {
            val serialized = MatchDetailParser.toStoredJson(fetched)
            val summary = fetched.broadcasters.takeIf { it.isNotEmpty() }?.joinToString(", ")
            footballDao.updateMatchDetails(match.matchId, serialized, summary)
        }
        fetched
    }

    suspend fun refreshStandings(competitionCode: String): Result<Unit> {
        if (competitionCode == "ALL") return Result.success(Unit)
        return fixtureProvider.fetchStandings(competitionCode).mapCatching { rows ->
            footballDao.replaceStandings(competitionCode, rows)
        }
    }

    suspend fun toggleFavoriteTeam(teamId: String, teamName: String, badgeUrl: String?) {
        if (footballDao.isFavoriteTeam(teamId)) {
            footballDao.removeFavoriteTeam(teamId)
        } else {
            footballDao.upsertFavoriteTeam(
                FavoriteTeamEntity(
                    teamId = teamId,
                    teamName = teamName,
                    badgeUrl = badgeUrl,
                    addedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun toggleMatchReminder(match: FootballMatchEntity, minutesBefore: Int = 15) {
        val title = "${match.homeTeamName} vs ${match.awayTeamName}"
        val existing = footballDao.observeReminders().firstOrNull()
            ?.firstOrNull { it.matchId == match.matchId }

        if (existing != null) {
            MatchReminderScheduler.cancelReminder(context, match.matchId)
            footballDao.removeReminder(match.matchId)
        } else {
            val notifyAt = MatchReminderScheduler.scheduleReminder(
                context = context,
                matchId = match.matchId,
                matchTitle = title,
                competitionName = match.competitionName,
                kickoffEpochMs = match.kickoffEpochMs,
                minutesBefore = minutesBefore
            )
            footballDao.upsertReminder(
                MatchReminderEntity(
                    matchId = match.matchId,
                    matchTitle = title,
                    competitionName = match.competitionName,
                    kickoffEpochMs = match.kickoffEpochMs,
                    notifyAtEpochMs = notifyAt,
                    minutesBefore = minutesBefore,
                    isEnabled = true
                )
            )
        }
    }
}
