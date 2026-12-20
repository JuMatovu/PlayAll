package com.example.data.football

import android.util.Log
import com.example.BuildConfig
import com.example.data.iptv.M3uParser
import com.example.data.local.ChannelCategoryCrossRef
import com.example.data.local.ChannelEntity
import com.example.data.local.FootballCompetitionEntity
import com.example.data.local.FootballMatchEntity
import com.example.data.local.LeagueStandingEntity
import com.example.data.local.MatchHighlightEntity
import com.example.data.local.MatchStreamEntity
import com.example.data.local.SportsChannelHealthEntity
import com.example.data.local.StreamSourceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class FixturesSnapshot(
    val competitions: List<FootballCompetitionEntity>,
    val matches: List<FootballMatchEntity>,
    val providerName: String = "espn",
    val httpStatusCode: Int? = 200,
    val retryAfterSeconds: Int? = null,
    val warnings: List<String> = emptyList()
)

data class RemoteBroadcastBundle(
    val streams: List<MatchStreamEntity>,
    val highlights: List<MatchHighlightEntity>,
    val remoteSportsChannels: List<ChannelEntity>,
    val remoteSportsStreams: List<StreamSourceEntity>,
    val healthReports: List<SportsChannelHealthEntity>,
    val edgeMatches: List<FootballMatchEntity> = emptyList()
)

class FootballProviderHttpException(
    val statusCode: Int,
    val retryAfterSeconds: Int? = null,
    message: String
) : IllegalStateException(message)

interface FootballFixtureProvider {
    suspend fun fetchCompetitionsAndMatches(targetDateYyyyMmDd: String? = null, timeZone: TimeZone = TimeZone.getDefault()): Result<FixturesSnapshot>
    suspend fun fetchStandings(competitionCode: String): Result<List<LeagueStandingEntity>>
    suspend fun fetchMatchDetail(match: FootballMatchEntity): Result<MatchDetailPayload?> = Result.success(null)
}

interface SportsBroadcastProvider {
    suspend fun fetchAuthorizedBroadcasts(): Result<RemoteBroadcastBundle>
}

class IptvOrgSportsPlaylistClient(
    private val httpClient: OkHttpClient = defaultFootballHttpClient(),
    private val sportsM3uUrl: String = SPORTS_M3U_URL
) {
    companion object {
        const val SPORTS_M3U_URL = "https://iptv-org.github.io/iptv/categories/sports.m3u"
        private const val MAX_BYTES = 12L * 1024L * 1024L
    }

    suspend fun fetchSportsChannels(): Result<Triple<List<ChannelEntity>, List<StreamSourceEntity>, List<ChannelCategoryCrossRef>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url(sportsM3uUrl)
                    .header("User-Agent", "PlayAll-Android/1.0")
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("Sports playlist returned HTTP ${resp.code}")
                    }
                    val body = resp.body?.byteStream()?.use { input ->
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0L
                        while (true) {
                            val r = input.read(buffer)
                            if (r == -1) break
                            total += r
                            if (total > MAX_BYTES) error("Sports playlist exceeded safety cap")
                            out.write(buffer, 0, r)
                        }
                        out.toByteArray().toString(Charsets.UTF_8)
                    } ?: error("Empty sports playlist body")

                    val parsed = M3uParser.parse(body, sourceNamespace = "sports_m3u")
                    if (parsed.isHlsMediaPlaylist || parsed.isInvalidHtmlOrEmpty) {
                        error("Invalid sports M3U playlist payload")
                    }

                    val sportsRefs = parsed.channels.map {
                        ChannelCategoryCrossRef(channelKey = it.channelKey, categoryId = "sports")
                    }
                    Triple(
                        parsed.channels.map { it.copy(primaryGroup = "Sports", sourceNamespace = "sports_m3u") },
                        parsed.streams.map { it.copy(sourceNamespace = "sports_m3u") },
                        (parsed.crossRefs + sportsRefs).distinct()
                    )
                }
            }
        }
}

/**
 * Public read-only live football fixture & standings provider backed by real ESPN single-day
 * scoreboards (`?dates=YYYYMMDD`) merged with OpenFootball JSON and Open-Matchday CSV schedules.
 *
 * IMPORTANT: Multi-day range queries `?dates=YYYYMMDD-YYYYMMDD` return HTTP 400 on ESPN soccer;
 * this provider queries discrete single-day endpoints concurrently and validates envelopes/HTML.
 */
class OpenPublicFootballFixtureProvider(
    private val httpClient: OkHttpClient = defaultFootballHttpClient(),
    private val baseUrl: String = "https://site.api.espn.com",
    private val openFootballProvider: OpenFootballJsonProvider = OpenFootballJsonProvider(httpClient),
    private val openMatchdayProvider: OpenMatchdayCsvProvider = OpenMatchdayCsvProvider(httpClient)
) : FootballFixtureProvider {

    companion object {
        private const val TAG = "PlayAllFootball"

        val SUPPORTED_COMPETITIONS = listOf(
            CompetitionDef("eng.1", "Premier League", "GB", 1),
            CompetitionDef("uefa.champions", "UEFA Champions League", "EU", 2),
            CompetitionDef("esp.1", "La Liga", "ES", 3),
            CompetitionDef("ita.1", "Serie A", "IT", 4),
            CompetitionDef("ger.1", "Bundesliga", "DE", 5),
            CompetitionDef("fra.1", "Ligue 1", "FR", 6),
            CompetitionDef("caf.nations", "Africa Cup of Nations", "CAF", 7),
            CompetitionDef("uga.1", "Uganda Premier League", "UG", 8)
        )

        fun defaultEntities(): List<FootballCompetitionEntity> = SUPPORTED_COMPETITIONS.map {
            FootballCompetitionEntity(
                code = it.code,
                name = it.name,
                countryCode = it.countryCode,
                isFeatured = it.sortOrder <= 4,
                sortOrder = it.sortOrder
            )
        }
    }

    data class CompetitionDef(
        val code: String,
        val name: String,
        val countryCode: String,
        val sortOrder: Int
    )

    override suspend fun fetchCompetitionsAndMatches(
        targetDateYyyyMmDd: String?,
        timeZone: TimeZone
    ): Result<FixturesSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val competitions = defaultEntities()
            val now = System.currentTimeMillis()
            val cleanBase = baseUrl.trimEnd('/')
            val anchorDate = targetDateYyyyMmDd ?: DateTimeCompat.formatYyyyMmDd(now, timeZone)

            // Fetch discrete single-day ESPN params across yesterday..+3 days to cover timezone rollovers
            val dayOffsets = listOf(-1, 0, 1, 2, 3)
            val espnDateParams = dayOffsets.map {
                DateTimeCompat.toEspnDateParam(DateTimeCompat.shiftDate(anchorDate, it, timeZone))
            }.distinct()

            val collectedMatches = ArrayList<FootballMatchEntity>()
            val warnings = ArrayList<String>()
            var lastHttpError: FootballProviderHttpException? = null

            // Primary fast pass: single-day global soccer/all/scoreboard gives all active matches across leagues in 1 call/day
            val allDayBatches = coroutineScope {
                espnDateParams.map { dateParam ->
                    async {
                        fetchScoreboardEndpoint(
                            url = "$cleanBase/apis/site/v2/sports/soccer/all/scoreboard?dates=$dateParam",
                            fallbackCompCode = "INT",
                            fallbackCompName = "Football",
                            nowMs = now
                        )
                    }
                }.awaitAll()
            }

            allDayBatches.forEach { res ->
                res.onSuccess { collectedMatches.addAll(it) }
                    .onFailure { err ->
                        val httpEx = err as? FootballProviderHttpException
                        if (httpEx != null) lastHttpError = httpEx
                        warnings.add(err.message ?: "Scoreboard fetch issue")
                    }
            }

            // Secondary targeted competition pass for anchorDate & +1d to ensure leagues missing from global feed appear
            val anchorParam = DateTimeCompat.toEspnDateParam(anchorDate)
            val nextParam = DateTimeCompat.toEspnDateParam(DateTimeCompat.shiftDate(anchorDate, 1, timeZone))
            val leagueBatches = coroutineScope {
                SUPPORTED_COMPETITIONS.flatMap { comp ->
                    listOf(anchorParam, nextParam).distinct().map { dParam ->
                        async {
                            fetchScoreboardEndpoint(
                                url = "$cleanBase/apis/site/v2/sports/soccer/${comp.code}/scoreboard?dates=$dParam",
                                fallbackCompCode = comp.code,
                                fallbackCompName = comp.name,
                                nowMs = now
                            ).getOrDefault(emptyList())
                        }
                    }
                }.awaitAll()
            }
            collectedMatches.addAll(leagueBatches.flatten())

            // Supplement key-free schedule/results repos for broader fixture coverage across -2d..+5d window
            val (winStart, _) = DateTimeCompat.dayBoundsMs(DateTimeCompat.shiftDate(anchorDate, -2, timeZone), timeZone)
            val (_, winEnd) = DateTimeCompat.dayBoundsMs(DateTimeCompat.shiftDate(anchorDate, 5, timeZone), timeZone)

            val supplemental = coroutineScope {
                val ofDeferred = async {
                    runCatching { openFootballProvider.fetchSeasonMatches(winStart, winEnd) }.getOrDefault(emptyList())
                }
                val omDeferred = async {
                    runCatching { openMatchdayProvider.fetchHealthyLeagues(winStart, winEnd) }.getOrDefault(emptyList())
                }
                ofDeferred.await() + omDeferred.await()
            }
            collectedMatches.addAll(supplemental)

            val merged = FootballCanonicalMerger.mergeMatches(collectedMatches)
            if (merged.isEmpty() && lastHttpError != null) {
                throw lastHttpError!!
            }

            FixturesSnapshot(
                competitions = competitions,
                matches = merged,
                providerName = "espn+open",
                httpStatusCode = lastHttpError?.statusCode ?: 200,
                retryAfterSeconds = lastHttpError?.retryAfterSeconds,
                warnings = warnings.distinct()
            )
        }
    }

    private fun fetchScoreboardEndpoint(
        url: String,
        fallbackCompCode: String,
        fallbackCompName: String,
        nowMs: Long
    ): Result<List<FootballMatchEntity>> = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", "PlayAll-Android/1.0").build()
        httpClient.newCall(req).execute().use { resp ->
            val retryAfter = resp.header("Retry-After")?.toIntOrNull()
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw FootballProviderHttpException(
                    statusCode = resp.code,
                    retryAfterSeconds = retryAfter,
                    message = when (resp.code) {
                        401, 403 -> "Football feed authorization failed (HTTP ${resp.code})"
                        429 -> "Rate limited by upstream feed (HTTP 429)"
                        else -> "Football feed returned HTTP ${resp.code}"
                    }
                )
            }
            val trimmed = body.trimStart()
            if (trimmed.isBlank()) error("Empty football scoreboard response")
            if (trimmed.startsWith("<")) error("Football upstream returned HTML instead of JSON")

            val root = JSONObject(body)
            val errCode = root.optInt("code", 0)
            if (errCode >= 400 || root.has("error") || (root.has("errors") && isNonEmptyErrorField(root.opt("errors")))) {
                val errMsg = root.optString("message").ifBlank { "Upstream JSON error envelope" }
                throw FootballProviderHttpException(
                    statusCode = if (errCode >= 400) errCode else 502,
                    retryAfterSeconds = retryAfter,
                    message = errMsg
                )
            }
            parseScoreboardJson(body, fallbackCompCode, fallbackCompName, nowMs)
        }
    }.onFailure {
        Log.w(TAG, "Scoreboard fetch failed for $fallbackCompCode: ${it.message}")
    }

    override suspend fun fetchStandings(competitionCode: String): Result<List<LeagueStandingEntity>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanBase = baseUrl.trimEnd('/')
                val url = "$cleanBase/apis/v2/sports/soccer/$competitionCode/standings"
                val req = Request.Builder().url(url).header("User-Agent", "PlayAll-Android/1.0").build()
                httpClient.newCall(req).execute().use { resp ->
                    val retryAfter = resp.header("Retry-After")?.toIntOrNull()
                    if (!resp.isSuccessful) {
                        throw FootballProviderHttpException(
                            statusCode = resp.code,
                            retryAfterSeconds = retryAfter,
                            message = "Standings unavailable (HTTP ${resp.code})"
                        )
                    }
                    val raw = resp.body?.string() ?: error("Empty standings payload")
                    if (raw.trimStart().startsWith("<")) error("Standings returned HTML error page")
                    parseStandingsJson(raw, competitionCode)
                }
            }
        }

    override suspend fun fetchMatchDetail(match: FootballMatchEntity): Result<MatchDetailPayload?> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!match.matchId.startsWith("espn_")) return@runCatching MatchDetailParser.fromStoredJson(match.detailJson)
                val eventId = match.matchId.removePrefix("espn_")
                val cleanBase = baseUrl.trimEnd('/')
                val comp = match.competitionCode.takeIf { it.isNotBlank() && it != "INT" } ?: "eng.1"
                val url = "$cleanBase/apis/site/v2/sports/soccer/$comp/summary?event=$eventId"
                val req = Request.Builder().url(url).header("User-Agent", "PlayAll-Android/1.0").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val raw = resp.body?.string().orEmpty()
                    if (raw.trimStart().startsWith("{")) {
                        MatchDetailParser.fromEspnSummaryJson(raw)
                    } else null
                }
            }
        }

    fun parseScoreboardJson(
        jsonText: String,
        fallbackCompCode: String,
        fallbackCompName: String,
        nowMs: Long
    ): List<FootballMatchEntity> {
        val root = JSONObject(jsonText)
        val leaguesArr = root.optJSONArray("leagues")
        val topLeagueObj = leaguesArr?.optJSONObject(0)
        val topLeagueSlug = topLeagueObj?.optString("slug")?.takeIf { it.isNotBlank() }
        val topLeagueLogo = topLeagueObj?.optJSONArray("logos")?.optJSONObject(0)?.optString("href")
        val topLeagueName = topLeagueObj?.optString("name")?.takeIf { it.isNotBlank() } ?: fallbackCompName

        // Build slug -> league map when `all/scoreboard` includes multiple leagues
        val leagueById = HashMap<String, Triple<String, String, String?>>()
        if (leaguesArr != null) {
            for (lIdx in 0 until leaguesArr.length()) {
                val lo = leaguesArr.optJSONObject(lIdx) ?: continue
                val lid = lo.optString("id")
                val slug = lo.optString("slug").takeIf { it.isNotBlank() } ?: fallbackCompCode
                val nm = lo.optString("name").takeIf { it.isNotBlank() } ?: fallbackCompName
                val logo = lo.optJSONArray("logos")?.optJSONObject(0)?.optString("href")
                if (lid.isNotBlank()) leagueById[lid] = Triple(slug, nm, logo)
            }
        }

        val events = root.optJSONArray("events") ?: return emptyList()
        val list = ArrayList<FootballMatchEntity>()

        for (i in 0 until events.length()) {
            val ev = events.optJSONObject(i) ?: continue
            val matchId = ev.optString("id").ifBlank { continue }
            val dateIso = ev.optString("date")
            val kickoffMs = parseIso8601Utc(dateIso)
            val compObj = ev.optJSONArray("competitions")?.optJSONObject(0) ?: continue
            val venue = compObj.optJSONObject("venue")?.optString("fullName")?.takeIf { it.isNotBlank() }

            // Resolve real competition slug from event -> season/league metadata when available
            val evLeagueObj = ev.optJSONObject("league")
            val evLeagueId = evLeagueObj?.optString("id").orEmpty()
            val resolvedLeagueTriple = leagueById[evLeagueId]
            val rawSlug = evLeagueObj?.optString("slug")?.takeIf { it.isNotBlank() }
                ?: resolvedLeagueTriple?.first
                ?: topLeagueSlug
                ?: fallbackCompCode
            val resolvedCompName = evLeagueObj?.optString("name")?.takeIf { it.isNotBlank() }
                ?: resolvedLeagueTriple?.second
                ?: topLeagueName
            val normCompCode = FootballCanonicalMerger.normalizeCompetitionCode(rawSlug)

            val statusObj = compObj.optJSONObject("status")
            val statusType = statusObj?.optJSONObject("type")
            val stateStr = statusType?.optString("state").orEmpty().lowercase(Locale.ROOT)
            val shortDetail = statusType?.optString("shortDetail").orEmpty()
            val statusName = statusType?.optString("name").orEmpty().uppercase(Locale.ROOT)
            val displayClock = statusObj?.optString("displayClock").orEmpty()

            val mappedStatus = mapEspnStatus(stateStr, shortDetail, statusName)
            val minuteLabel = when (mappedStatus) {
                "LIVE" -> displayClock.ifBlank { shortDetail.ifBlank { "LIVE" } }
                "HALFTIME" -> "HT"
                "INTERRUPTED" -> shortDetail.ifBlank { "SUSP" }
                "FINISHED" -> when {
                    shortDetail.contains("AET", true) -> "AET"
                    shortDetail.contains("Pen", true) -> "PEN"
                    else -> "FT"
                }
                "POSTPONED" -> "PST"
                "CANCELLED" -> "CANC"
                else -> null
            }

            val competitors = compObj.optJSONArray("competitors") ?: continue
            var homeObj: JSONObject? = null
            var awayObj: JSONObject? = null
            for (cIdx in 0 until competitors.length()) {
                val c = competitors.optJSONObject(cIdx) ?: continue
                if (c.optString("homeAway") == "home") homeObj = c
                else if (c.optString("homeAway") == "away") awayObj = c
            }
            if (homeObj == null || awayObj == null) continue

            val homeTeam = homeObj.optJSONObject("team") ?: continue
            val awayTeam = awayObj.optJSONObject("team") ?: continue
            val homeName = homeTeam.optString("displayName").ifBlank { homeTeam.optString("name") }
            val awayName = awayTeam.optString("displayName").ifBlank { awayTeam.optString("name") }

            val homeScore = if (mappedStatus == "SCHEDULED" || mappedStatus == "POSTPONED" || mappedStatus == "CANCELLED") {
                null
            } else homeObj.optString("score").toIntOrNull()
            val awayScore = if (mappedStatus == "SCHEDULED" || mappedStatus == "POSTPONED" || mappedStatus == "CANCELLED") {
                null
            } else awayObj.optString("score").toIntOrNull()

            // Broadcaster attribution (text only — never synthesizes a playable URL!)
            val broadcastNames = ArrayList<String>()
            val bcArr = compObj.optJSONArray("broadcasts")
            if (bcArr != null) {
                for (b in 0 until bcArr.length()) {
                    val bo = bcArr.optJSONObject(b) ?: continue
                    val names = bo.optJSONArray("names")
                    if (names != null) {
                        for (n in 0 until names.length()) {
                            names.optString(n).trim().takeIf { it.isNotBlank() }?.let { broadcastNames.add(it) }
                        }
                    }
                    bo.optJSONObject("media")?.optString("shortName")?.trim()?.takeIf { it.isNotBlank() }?.let { broadcastNames.add(it) }
                }
            }
            val broadcasterSummary = broadcastNames.distinct().takeIf { it.isNotEmpty() }?.joinToString(", ")

            val canonicalKey = FootballCanonicalMerger.canonicalMatchKey(
                competitionCode = normCompCode,
                kickoffEpochMs = kickoffMs,
                homeTeamName = homeName,
                awayTeamName = awayName
            )

            list.add(
                FootballMatchEntity(
                    matchId = "espn_$matchId",
                    canonicalKey = canonicalKey,
                    providerSource = "espn",
                    rawStatus = shortDetail.ifBlank { statusName },
                    competitionCode = normCompCode,
                    competitionName = resolvedCompName,
                    competitionEmblem = resolvedLeagueTriple?.third ?: topLeagueLogo,
                    homeTeamId = "team_${homeTeam.optString("id")}",
                    homeTeamName = homeName,
                    homeTeamBadge = homeTeam.optString("logo").takeIf { it.startsWith("https://") },
                    awayTeamId = "team_${awayTeam.optString("id")}",
                    awayTeamName = awayName,
                    awayTeamBadge = awayTeam.optString("logo").takeIf { it.startsWith("https://") },
                    kickoffEpochMs = kickoffMs,
                    kickoffDatePrecision = "EXACT",
                    status = mappedStatus,
                    matchMinute = minuteLabel,
                    homeScore = homeScore,
                    awayScore = awayScore,
                    venue = venue,
                    broadcasterSummary = broadcasterSummary,
                    updatedAt = nowMs
                )
            )
        }
        return list
    }

    private fun mapEspnStatus(stateStr: String, shortDetail: String, statusName: String): String {
        val sd = shortDetail.uppercase(Locale.ROOT)
        return when {
            sd == "HT" || statusName.contains("HALFTIME") -> "HALFTIME"
            sd == "SUSP" || sd == "INT" || statusName.contains("SUSPENDED") || statusName.contains("DELAY") -> "INTERRUPTED"
            sd == "PST" || sd.contains("POSTP") || statusName.contains("POSTPONED") -> "POSTPONED"
            sd == "CANC" || sd.contains("CANC") || statusName.contains("CANCELED") -> "CANCELLED"
            stateStr == "in" -> "LIVE"
            stateStr == "post" || sd in setOf("FT", "AET", "PEN") -> "FINISHED"
            else -> "SCHEDULED"
        }
    }

    fun parseStandingsJson(jsonText: String, competitionCode: String): List<LeagueStandingEntity> {
        val root = JSONObject(jsonText)
        val compName = root.optString("name").ifBlank { competitionCode }
        val children = root.optJSONArray("children") ?: return emptyList()
        val rows = ArrayList<LeagueStandingEntity>()

        for (g in 0 until children.length()) {
            val group = children.optJSONObject(g) ?: continue
            val groupLabel = group.optString("abbreviation").ifBlank { group.optString("name") }
            val entries = group.optJSONObject("standings")?.optJSONArray("entries") ?: continue
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val team = entry.optJSONObject("team") ?: continue
                val teamId = "team_${team.optString("id")}"
                val teamName = team.optString("displayName").ifBlank { team.optString("name") }
                val badge = team.optJSONArray("logos")?.optJSONObject(0)?.optString("href")
                    ?.takeIf { it.startsWith("https://") }

                val stats = entry.optJSONArray("stats") ?: JSONArray()
                val statMap = HashMap<String, Int>()
                for (s in 0 until stats.length()) {
                    val st = stats.optJSONObject(s) ?: continue
                    statMap[st.optString("name")] = st.optDouble("value", 0.0).toInt()
                }
                val pos = statMap["rank"] ?: (i + 1)
                rows.add(
                    LeagueStandingEntity(
                        standingId = "${competitionCode}_${g}_$teamId",
                        competitionCode = competitionCode,
                        competitionName = if (children.length() > 1 && groupLabel.isNotBlank()) "$compName ($groupLabel)" else compName,
                        position = pos,
                        teamId = teamId,
                        teamName = teamName,
                        teamBadge = badge,
                        played = statMap["gamesPlayed"] ?: 0,
                        won = statMap["wins"] ?: 0,
                        drawn = statMap["ties"] ?: 0,
                        lost = statMap["losses"] ?: 0,
                        goalDiff = statMap["pointDifferential"] ?: 0,
                        points = statMap["points"] ?: 0
                    )
                )
            }
        }
        return rows.sortedWith(compareBy<LeagueStandingEntity> { it.position }.thenByDescending { it.points })
    }
}

private fun isNonEmptyErrorField(err: Any?): Boolean = when (err) {
    is JSONArray -> err.length() > 0
    is JSONObject -> err.length() > 0
    is String -> err.isNotBlank()
    else -> err != null && err != JSONObject.NULL
}

/**
 * Optional Supabase read-only backend adapter + football-live-sync Edge Function client.
 * Uses only the public RLS-protected anon key (`BuildConfig.SUPABASE_ANON_KEY`) when configured;
 * API-Football / ScoreBat / service_role keys live strictly on the server.
 */
class SupabaseFootballBackendProvider(
    private val httpClient: OkHttpClient = defaultFootballHttpClient(),
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL.trim().trimEnd('/'),
    private val supabaseAnonKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()
) : SportsBroadcastProvider {

    fun isConfigured(): Boolean =
        (supabaseUrl.startsWith("https://") || supabaseUrl.startsWith("http://localhost") || supabaseUrl.startsWith("http://127.0.0.1")) &&
            supabaseAnonKey.isNotBlank() &&
            !supabaseAnonKey.startsWith("YOUR_")

    override suspend fun fetchAuthorizedBroadcasts(): Result<RemoteBroadcastBundle> =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) {
                return@withContext Result.success(
                    RemoteBroadcastBundle(
                        streams = emptyList(),
                        highlights = emptyList(),
                        remoteSportsChannels = emptyList(),
                        remoteSportsStreams = emptyList(),
                        healthReports = emptyList(),
                        edgeMatches = emptyList()
                    )
                )
            }

            runCatching {
                val streams = fetchMatchStreams()
                val highlights = fetchHighlights()
                val (channels, chStreams) = fetchRemoteSportsChannels()
                val health = fetchChannelHealth()
                val edgeMatches = fetchEdgeMatchesSafe()
                RemoteBroadcastBundle(
                    streams = streams,
                    highlights = highlights,
                    remoteSportsChannels = channels,
                    remoteSportsStreams = chStreams,
                    healthReports = health,
                    edgeMatches = edgeMatches
                )
            }
        }

    private fun fetchEdgeMatchesSafe(): List<FootballMatchEntity> {
        return runCatching {
            val raw = getJson("$supabaseUrl/functions/v1/football-live-sync?mode=live") ?: return emptyList()
            val root = JSONObject(raw)
            val matchesArr = root.optJSONObject("data")?.optJSONArray("matches") ?: return emptyList()
            val now = System.currentTimeMillis()
            val out = ArrayList<FootballMatchEntity>(matchesArr.length())
            for (i in 0 until matchesArr.length()) {
                val o = matchesArr.optJSONObject(i) ?: continue
                val homeName = o.optString("homeTeamName").ifBlank { continue }
                val awayName = o.optString("awayTeamName").ifBlank { continue }
                val compCode = FootballCanonicalMerger.normalizeCompetitionCode(o.optString("competitionName"))
                val kickoffMs = parseIso8601Utc(o.optString("kickoffUtc"))
                val canonical = FootballCanonicalMerger.canonicalMatchKey(compCode, kickoffMs, homeName, awayName)
                out.add(
                    FootballMatchEntity(
                        matchId = o.optString("matchId").ifBlank { "af_$canonical" },
                        canonicalKey = canonical,
                        providerSource = "api_football",
                        rawStatus = o.optString("rawStatus"),
                        competitionCode = compCode,
                        competitionName = o.optString("competitionName"),
                        competitionEmblem = o.optString("competitionEmblem").takeIf { it.startsWith("https://") },
                        homeTeamId = o.optString("homeTeamId"),
                        homeTeamName = homeName,
                        homeTeamBadge = o.optString("homeTeamBadge").takeIf { it.startsWith("https://") },
                        awayTeamId = o.optString("awayTeamId"),
                        awayTeamName = awayName,
                        awayTeamBadge = o.optString("awayTeamBadge").takeIf { it.startsWith("https://") },
                        kickoffEpochMs = kickoffMs,
                        kickoffDatePrecision = "EXACT",
                        status = o.optString("status", "SCHEDULED"),
                        matchMinute = o.optString("matchMinute").takeIf { it.isNotBlank() },
                        homeScore = if (o.isNull("homeScore")) null else o.optInt("homeScore"),
                        awayScore = if (o.isNull("awayScore")) null else o.optInt("awayScore"),
                        venue = o.optString("venue").takeIf { it.isNotBlank() },
                        updatedAt = now
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun fetchMatchStreams(): List<MatchStreamEntity> {
        val url = "$supabaseUrl/rest/v1/match_streams?select=id,match_id,stream_url,stream_type,quality_label,language,is_authorized,is_verified,priority,stream_providers(name,requires_external_launch)&is_authorized=eq.true&is_verified=eq.true"
        val body = getJson(url) ?: return emptyList()
        val arr = JSONArray(body)
        val out = ArrayList<MatchStreamEntity>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val prov = o.optJSONObject("stream_providers")
            val streamUrl = o.optString("stream_url")
            if (!streamUrl.startsWith("https://") && !streamUrl.startsWith("http://")) continue
            out.add(
                MatchStreamEntity(
                    streamId = o.optString("id"),
                    matchId = o.optString("match_id"),
                    providerName = prov?.optString("name").orEmpty().ifBlank { "Authorized Partner" },
                    streamType = o.optString("stream_type").ifBlank { "HLS" },
                    streamUrl = streamUrl,
                    qualityLabel = o.optString("quality_label").takeIf { it.isNotBlank() },
                    language = o.optString("language").takeIf { it.isNotBlank() },
                    isAuthorized = o.optBoolean("is_authorized", false),
                    isVerified = o.optBoolean("is_verified", false),
                    requiresExternalLaunch = prov?.optBoolean("requires_external_launch", false) ?: false,
                    priority = o.optInt("priority", 0)
                )
            )
        }
        return out
    }

    private fun fetchHighlights(): List<MatchHighlightEntity> {
        val url = "$supabaseUrl/rest/v1/match_highlights?select=id,match_id,title,official_url,thumbnail_url,duration_sec,published_at,stream_providers(name)&is_official=eq.true&order=published_at.desc&limit=40"
        val body = getJson(url) ?: return emptyList()
        val arr = JSONArray(body)
        val out = ArrayList<MatchHighlightEntity>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val officialUrl = o.optString("official_url")
            if (!officialUrl.startsWith("https://")) continue
            val durSec = o.optInt("duration_sec", 0)
            out.add(
                MatchHighlightEntity(
                    highlightId = o.optString("id"),
                    matchId = o.optString("match_id"),
                    title = o.optString("title"),
                    officialUrl = officialUrl,
                    thumbnailUrl = o.optString("thumbnail_url").takeIf { it.startsWith("https://") },
                    providerName = o.optJSONObject("stream_providers")?.optString("name").orEmpty().ifBlank { "Official Highlights" },
                    durationLabel = if (durSec > 0) "${durSec / 60}:${"%02d".format(durSec % 60)}" else null,
                    publishedEpochMs = parseIso8601Utc(o.optString("published_at"))
                )
            )
        }
        return out
    }

    private fun fetchRemoteSportsChannels(): Pair<List<ChannelEntity>, List<StreamSourceEntity>> {
        val url = "$supabaseUrl/rest/v1/sports_channels?select=channel_key,tvg_id,name,country_code,logo_url,stream_url,stream_format,sort_order&is_active=eq.true&order=sort_order.asc"
        val body = getJson(url) ?: return emptyList<ChannelEntity>() to emptyList()
        val arr = JSONArray(body)
        val channels = ArrayList<ChannelEntity>()
        val streams = ArrayList<StreamSourceEntity>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("channel_key").ifBlank { continue }
            val streamUrl = o.optString("stream_url").takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: continue
            val format = o.optString("stream_format", "HLS")
            channels.add(
                ChannelEntity(
                    channelKey = key,
                    tvgId = o.optString("tvg_id").takeIf { it.isNotBlank() },
                    feedId = null,
                    name = o.optString("name"),
                    countryCode = o.optString("country_code", "INT"),
                    countryName = com.example.data.iptv.CountryNames.resolveName(o.optString("country_code", "INT")),
                    logoUrl = o.optString("logo_url").takeIf { it.startsWith("https://") },
                    primaryGroup = "Sports",
                    sourceNamespace = "supabase_sports"
                )
            )
            streams.add(
                StreamSourceEntity(
                    sourceId = "sb_$key",
                    channelKey = key,
                    url = streamUrl,
                    qualityLabel = format,
                    isHls = format.equals("HLS", true),
                    sourceNamespace = "supabase_sports",
                    priority = o.optInt("sort_order", i)
                )
            )
        }
        return channels to streams
    }

    private fun fetchChannelHealth(): List<SportsChannelHealthEntity> {
        val url = "$supabaseUrl/rest/v1/channel_health?select=status,latency_ms,last_checked_at,sports_channels(channel_key)"
        val body = getJson(url) ?: return emptyList()
        val arr = JSONArray(body)
        val out = ArrayList<SportsChannelHealthEntity>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optJSONObject("sports_channels")?.optString("channel_key").orEmpty()
            if (key.isBlank()) continue
            out.add(
                SportsChannelHealthEntity(
                    channelKey = key,
                    healthStatus = o.optString("status", "UNKNOWN"),
                    latencyMs = if (o.isNull("latency_ms")) null else o.optInt("latency_ms"),
                    lastCheckedAt = parseIso8601Utc(o.optString("last_checked_at"))
                )
            )
        }
        return out
    }

    private fun getJson(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("apikey", supabaseAnonKey)
            .header("Authorization", "Bearer $supabaseAnonKey")
            .header("Accept", "application/json")
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }
}

fun defaultFootballHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(12, TimeUnit.SECONDS)
    .followRedirects(true)
    .build()

fun buildUtcDateWindowParam(nowMs: Long): String {
    val utc = TimeZone.getTimeZone("UTC")
    return DateTimeCompat.toEspnDateParam(DateTimeCompat.formatYyyyMmDd(nowMs, utc))
}

fun parseIso8601Utc(raw: String?): Long {
    if (raw.isNullOrBlank()) return 0L
    var normalized = raw.trim()
    normalized = normalized.replace(Regex("\\.(\\d{3})\\d+"), ".$1")
    if (normalized.endsWith("Z")) {
        normalized = normalized.dropLast(1) + "+0000"
    } else {
        normalized = normalized.replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
    }

    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
        "yyyy-MM-dd'T'HH:mm:ssZ",
        "yyyy-MM-dd'T'HH:mmZ",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm"
    )
    for (p in patterns) {
        runCatching {
            val sdf = SimpleDateFormat(p, Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            val parsed = sdf.parse(normalized)?.time
            if (parsed != null) return parsed
        }
    }
    return 0L
}
