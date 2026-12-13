package com.example.data.football

import android.content.Context
import com.example.data.local.CategoryEntity
import com.example.data.local.ChannelCategoryCrossRef
import com.example.data.local.ChannelWithStreams
import com.example.data.local.FavoriteTeamEntity
import com.example.data.local.FootballCompetitionEntity
import com.example.data.local.FootballDao
import com.example.data.local.FootballMatchEntity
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

sealed class FootballSyncResult {
    data class Success(val matchCount: Int, val sportsChannelCount: Int) : FootballSyncResult()
    data class PartialOrError(val message: String) : FootballSyncResult()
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

    fun observeCompetitions(): Flow<List<FootballCompetitionEntity>> =
        footballDao.observeCompetitions()

    fun observeMatches(competitionCode: String): Flow<List<MatchWithBroadcasts>> =
        footballDao.observeMatches(competitionCode)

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

    suspend fun refreshAllFootballAndSports(): FootballSyncResult = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            // Ensure league filter chips & standings leagues exist immediately offline or during sync
            footballDao.insertCompetitions(OpenPublicFootballFixtureProvider.defaultEntities())

            val errors = ArrayList<String>()
            var matchCount = 0
            var sportsCount = 0

            val (sportsRes, fixturesRes, broadcastRes) = coroutineScope {
                val sportsDeferred = async { sportsPlaylistClient.fetchSportsChannels() }
                val fixturesDeferred = async { fixtureProvider.fetchCompetitionsAndMatches() }
                val broadcastDeferred = async { broadcastProvider.fetchAuthorizedBroadcasts() }
                Triple(sportsDeferred.await(), fixturesDeferred.await(), broadcastDeferred.await())
            }

            // 1. Official iptv-org sports playlist (https://iptv-org.github.io/iptv/categories/sports.m3u)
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
                    errors.add("Sports channel directory unavailable (${it.message ?: "offline"})")
                }

            // 2. Broadcast provider (remote sports channels, authorized streams, highlights, health)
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
                    errors.add("Broadcast backend unavailable (${it.message ?: "error"})")
                }
            }

            // 3. Fixtures snapshot (strictly separated from streaming sources)
            fixturesRes
                .onSuccess { snapshot ->
                    matchCount = snapshot.matches.size
                    footballDao.replaceFixturesSnapshot(
                        competitions = snapshot.competitions,
                        matches = snapshot.matches,
                        streams = bundle?.streams ?: emptyList(),
                        highlights = bundle?.highlights ?: emptyList()
                    )
                }
                .onFailure {
                    errors.add("Live fixtures unavailable (${it.message ?: "offline"})")
                }

            if (errors.isEmpty()) {
                FootballSyncResult.Success(matchCount, sportsCount)
            } else {
                FootballSyncResult.PartialOrError(errors.joinToString(" • "))
            }
        }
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

    suspend fun toggleMatchReminder(match: FootballMatchEntity) {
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
                kickoffEpochMs = match.kickoffEpochMs
            )
            footballDao.upsertReminder(
                MatchReminderEntity(
                    matchId = match.matchId,
                    matchTitle = title,
                    competitionName = match.competitionName,
                    kickoffEpochMs = match.kickoffEpochMs,
                    notifyAtEpochMs = notifyAt,
                    isEnabled = true
                )
            )
        }
    }
}
