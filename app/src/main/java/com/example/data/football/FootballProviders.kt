package com.example.data.football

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
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class FixturesSnapshot(
    val competitions: List<FootballCompetitionEntity>,
    val matches: List<FootballMatchEntity>
)

data class RemoteBroadcastBundle(
    val streams: List<MatchStreamEntity>,
    val highlights: List<MatchHighlightEntity>,
    val remoteSportsChannels: List<ChannelEntity>,
    val remoteSportsStreams: List<StreamSourceEntity>,
    val healthReports: List<SportsChannelHealthEntity>
)

/**
 * Fixture Provider abstraction: strictly returns competitions, fixtures, live scores,
 * and league standings. Never synthesizes or attaches playable video streams.
 */
interface FootballFixtureProvider {
    suspend fun fetchCompetitionsAndMatches(): Result<FixturesSnapshot>
    suspend fun fetchStandings(competitionCode: String): Result<List<LeagueStandingEntity>>
}

/**
 * Broadcast Provider abstraction: strictly resolves authorized, verified streams,
 * iptv-org sports channels, official highlights, and channel health metadata.
 */
interface SportsBroadcastProvider {
    suspend fun fetchAuthorizedBroadcasts(): Result<RemoteBroadcastBundle>
}

/**
 * Fetches official iptv-org sports directory:
 * https://iptv-org.github.io/iptv/categories/sports.m3u
 */
class IptvOrgSportsPlaylistClient(
    private val httpClient: OkHttpClient = defaultFootballHttpClient()
) {
    companion object {
        const val SPORTS_M3U_URL = "https://iptv-org.github.io/iptv/categories/sports.m3u"
        private const val MAX_BYTES = 12L * 1024L * 1024L
    }

    suspend fun fetchSportsChannels(): Result<Triple<List<ChannelEntity>, List<StreamSourceEntity>, List<ChannelCategoryCrossRef>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url(SPORTS_M3U_URL)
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

                    // Guarantee every station from sports.m3u carries the "sports" category tag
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
 * Public read-only live football fixture & standings provider backed by real public scoreboard feeds.
 * Produces real schedules, kickoff times, team crests, match minutes, and standings —
 * NEVER generates Watch Live buttons or placeholder streams.
 */
class OpenPublicFootballFixtureProvider(
    private val httpClient: OkHttpClient = defaultFootballHttpClient()
) : FootballFixtureProvider {

    companion object {
        // Real public read-only soccer competition endpoints (no API key, no fake fixtures)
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

    override suspend fun fetchCompetitionsAndMatches(): Result<FixturesSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val competitions = defaultEntities()
            val now = System.currentTimeMillis()
            val dateRange = buildUtcDateWindowParam(now)

            // Fetch all major competitions concurrently to avoid sequential socket delays
            val fetchedBatches = coroutineScope {
                SUPPORTED_COMPETITIONS.map { comp ->
                    async {
                        runCatching {
                            val url = "https://site.api.espn.com/apis/site/v2/sports/soccer/${comp.code}/scoreboard?dates=$dateRange"
                            val req = Request.Builder().url(url).header("User-Agent", "PlayAll-Android/1.0").build()
                            httpClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) emptyList()
                                else {
                                    val raw = resp.body?.string().orEmpty()
                                    if (raw.isBlank()) emptyList()
                                    else parseScoreboardJson(raw, comp.code, comp.name, now)
                                }
                            }
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll()
            }

            val allMatches = fetchedBatches.flatten().toMutableList()
            var globalError: Throwable? = null

            if (allMatches.isEmpty()) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://site.api.espn.com/apis/site/v2/sports/soccer/all/scoreboard?dates=$dateRange")
                        .header("User-Agent", "PlayAll-Android/1.0")
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("Football scoreboard unavailable (HTTP ${resp.code})")
                        val raw = resp.body?.string() ?: error("Empty scoreboard payload")
                        allMatches.addAll(parseScoreboardJson(raw, "INT", "International Football", now))
                    }
                }.onFailure { globalError = it }
            }

            if (allMatches.isEmpty() && globalError != null) {
                throw globalError!!
            }

            FixturesSnapshot(
                competitions = competitions,
                matches = allMatches.distinctBy { it.matchId }
            )
        }
    }

    override suspend fun fetchStandings(competitionCode: String): Result<List<LeagueStandingEntity>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://site.api.espn.com/apis/v2/sports/soccer/$competitionCode/standings"
                val req = Request.Builder().url(url).header("User-Agent", "PlayAll-Android/1.0").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Standings unavailable (HTTP ${resp.code})")
                    val raw = resp.body?.string() ?: error("Empty standings payload")
                    parseStandingsJson(raw, competitionCode)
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
        val leagueLogo = leaguesArr?.optJSONObject(0)
            ?.optJSONArray("logos")?.optJSONObject(0)?.optString("href")
        val leagueName = leaguesArr?.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() } ?: fallbackCompName

        val events = root.optJSONArray("events") ?: return emptyList()
        val list = ArrayList<FootballMatchEntity>()

        for (i in 0 until events.length()) {
            val ev = events.optJSONObject(i) ?: continue
            val matchId = ev.optString("id").ifBlank { continue }
            val dateIso = ev.optString("date")
            val kickoffMs = parseIso8601Utc(dateIso)
            val compObj = ev.optJSONArray("competitions")?.optJSONObject(0) ?: continue
            val venue = compObj.optJSONObject("venue")?.optString("fullName")?.takeIf { it.isNotBlank() }

            val statusObj = compObj.optJSONObject("status")
            val statusType = statusObj?.optJSONObject("type")
            val stateStr = statusType?.optString("state").orEmpty().lowercase(Locale.ROOT)
            val shortDetail = statusType?.optString("shortDetail").orEmpty()
            val displayClock = statusObj?.optString("displayClock").orEmpty()

            val mappedStatus = when {
                shortDetail.equals("HT", ignoreCase = true) -> "HALFTIME"
                stateStr == "in" -> "LIVE"
                stateStr == "post" -> "FINISHED"
                shortDetail.contains("Postp", ignoreCase = true) -> "POSTPONED"
                else -> "SCHEDULED"
            }

            val minuteLabel = when (mappedStatus) {
                "LIVE" -> displayClock.ifBlank { shortDetail.ifBlank { "LIVE" } }
                "HALFTIME" -> "HT"
                "FINISHED" -> "FT"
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

            val homeScore = if (mappedStatus == "SCHEDULED") null else homeObj.optString("score").toIntOrNull()
            val awayScore = if (mappedStatus == "SCHEDULED") null else awayObj.optString("score").toIntOrNull()

            list.add(
                FootballMatchEntity(
                    matchId = "espn_$matchId",
                    competitionCode = fallbackCompCode,
                    competitionName = leagueName,
                    competitionEmblem = leagueLogo,
                    homeTeamId = "team_${homeTeam.optString("id")}",
                    homeTeamName = homeTeam.optString("displayName").ifBlank { homeTeam.optString("name") },
                    homeTeamBadge = homeTeam.optString("logo").takeIf { it.startsWith("https://") },
                    awayTeamId = "team_${awayTeam.optString("id")}",
                    awayTeamName = awayTeam.optString("displayName").ifBlank { awayTeam.optString("name") },
                    awayTeamBadge = awayTeam.optString("logo").takeIf { it.startsWith("https://") },
                    kickoffEpochMs = kickoffMs,
                    status = mappedStatus,
                    matchMinute = minuteLabel,
                    homeScore = homeScore,
                    awayScore = awayScore,
                    venue = venue,
                    updatedAt = nowMs
                )
            )
        }
        return list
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

/**
 * Optional Supabase read-only backend adapter.
 * Uses only the public RLS-protected anon key (`BuildConfig.SUPABASE_ANON_KEY`) when configured;
 * admin writes and service_role keys live strictly on the server.
 */
class SupabaseFootballBackendProvider(
    private val httpClient: OkHttpClient = defaultFootballHttpClient(),
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL.trim().trimEnd('/'),
    private val supabaseAnonKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()
) : SportsBroadcastProvider {

    fun isConfigured(): Boolean =
        supabaseUrl.startsWith("https://") &&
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
                        healthReports = emptyList()
                    )
                )
            }

            runCatching {
                val streams = fetchMatchStreams()
                val highlights = fetchHighlights()
                val (channels, chStreams) = fetchRemoteSportsChannels()
                val health = fetchChannelHealth()
                RemoteBroadcastBundle(
                    streams = streams,
                    highlights = highlights,
                    remoteSportsChannels = channels,
                    remoteSportsStreams = chStreams,
                    healthReports = health
                )
            }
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
    val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    cal.timeInMillis = nowMs
    cal.add(Calendar.DAY_OF_MONTH, -1)
    val start = fmt.format(cal.time)
    cal.timeInMillis = nowMs
    cal.add(Calendar.DAY_OF_MONTH, 5)
    val end = fmt.format(cal.time)
    return "$start-$end"
}

fun parseIso8601Utc(raw: String?): Long {
    if (raw.isNullOrBlank()) return 0L
    var normalized = raw.trim()
    // Strip sub-millisecond precision if present (e.g. .123456Z -> .123Z)
    normalized = normalized.replace(Regex("\\.(\\d{3})\\d+"), ".$1")
    // Convert trailing Z to +0000 and +/-HH:MM to +/-HHMM for Android API 24+ compatibility without 'X'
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
