package com.example.data.football

import com.example.data.local.FootballMatchEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Reads openfootball/football.json repositories dynamically by inspecting season directories
 * and parsing both modern object scores ({"ft":[2,1]}) and legacy array scores ([2,1]).
 */
class OpenFootballJsonProvider(
    private val httpClient: OkHttpClient = defaultFootballHttpClient(),
    private val baseRawUrl: String = "https://raw.githubusercontent.com/openfootball/football.json/master"
) {
    companion object {
        val SEASON_FALLBACKS = listOf("2026-27", "2025-26", "2024-25")
        val LEAGUE_FILES = listOf(
            Triple("eng.1", "Premier League", "en.1.json"),
            Triple("esp.1", "La Liga", "es.1.json"),
            Triple("ger.1", "Bundesliga", "de.1.json"),
            Triple("ita.1", "Serie A", "it.1.json"),
            Triple("fra.1", "Ligue 1", "fr.1.json"),
            Triple("eng.2", "Championship", "en.2.json")
        )
    }

    suspend fun discoverLatestSeason(nowMs: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = nowMs }
        val year = cal.get(java.util.Calendar.YEAR)
        val month = cal.get(java.util.Calendar.MONTH) + 1
        val startYear = if (month >= 7) year else year - 1
        val dynamicSeason = "$startYear-${(startYear + 1).toString().takeLast(2)}"
        val candidates = (listOf(dynamicSeason) + SEASON_FALLBACKS).distinct()

        for (season in candidates) {
            val probeUrl = "$baseRawUrl/$season/en.1.json"
            val req = Request.Builder().url(probeUrl).head().header("User-Agent", "PlayAll-Android/1.0").build()
            val ok = runCatching { httpClient.newCall(req).execute().use { it.isSuccessful } }.getOrDefault(false)
            if (ok) return season
        }
        return candidates.first()
    }

    suspend fun fetchSeasonMatches(
        windowStartMs: Long,
        windowEndMs: Long
    ): List<FootballMatchEntity> = withContext(Dispatchers.IO) {
        val season = discoverLatestSeason()
        val now = System.currentTimeMillis()
        val all = ArrayList<FootballMatchEntity>()

        for ((compCode, compName, fileName) in LEAGUE_FILES) {
            val url = "$baseRawUrl/$season/$fileName"
            val raw = runCatching {
                val req = Request.Builder().url(url).header("User-Agent", "PlayAll-Android/1.0").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            }.getOrNull() ?: continue

            val trimmed = raw.trimStart()
            if (!trimmed.startsWith("{")) continue
            all.addAll(
                parseOpenFootballJson(
                    jsonText = raw,
                    competitionCode = compCode,
                    fallbackCompetitionName = compName,
                    windowStartMs = windowStartMs,
                    windowEndMs = windowEndMs,
                    nowMs = now
                )
            )
        }
        all
    }

    fun parseOpenFootballJson(
        jsonText: String,
        competitionCode: String,
        fallbackCompetitionName: String,
        windowStartMs: Long,
        windowEndMs: Long,
        nowMs: Long
    ): List<FootballMatchEntity> {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
        val compName = root.optString("name").ifBlank { fallbackCompetitionName }
        val matchesArr = root.optJSONArray("matches") ?: return emptyList()
        val out = ArrayList<FootballMatchEntity>()

        for (i in 0 until matchesArr.length()) {
            val m = matchesArr.optJSONObject(i) ?: continue
            val dateStr = m.optString("date").trim()
            if (dateStr.isBlank()) continue
            val timeStr = m.optString("time").trim()
            val hasExactTime = timeStr.matches(Regex("\\d{1,2}:\\d{2}"))
            val kickoffMs = parseDateAndOptionalTimeUtc(dateStr, if (hasExactTime) timeStr else "15:00")
            if (kickoffMs <= 0L) continue
            if (kickoffMs < windowStartMs || kickoffMs > windowEndMs) continue

            val homeName = m.optString("team1").trim()
            val awayName = m.optString("team2").trim()
            if (homeName.isBlank() || awayName.isBlank()) continue

            val scorePair = extractScorePair(m.opt("score"))
            val status = when {
                scorePair != null -> "FINISHED"
                kickoffMs < nowMs - 4L * 3600_000L -> "FINISHED"
                else -> "SCHEDULED"
            }

            val normComp = FootballCanonicalMerger.normalizeCompetitionCode(competitionCode)
            val canonical = FootballCanonicalMerger.canonicalMatchKey(normComp, kickoffMs, homeName, awayName)

            out.add(
                FootballMatchEntity(
                    matchId = "of_${canonical.hashCode().toUInt()}",
                    canonicalKey = canonical,
                    providerSource = "openfootball",
                    rawStatus = status,
                    competitionCode = normComp,
                    competitionName = compName,
                    homeTeamId = "team_${FootballCanonicalMerger.normalizeTeamName(homeName)}",
                    homeTeamName = homeName,
                    awayTeamId = "team_${FootballCanonicalMerger.normalizeTeamName(awayName)}",
                    awayTeamName = awayName,
                    kickoffEpochMs = kickoffMs,
                    kickoffDatePrecision = if (hasExactTime) "EXACT" else "DATE_ONLY",
                    status = status,
                    matchMinute = if (status == "FINISHED") "FT" else null,
                    homeScore = scorePair?.first,
                    awayScore = scorePair?.second,
                    updatedAt = nowMs
                )
            )
        }
        return out
    }

    private fun extractScorePair(scoreAny: Any?): Pair<Int, Int>? {
        return when (scoreAny) {
            is JSONObject -> {
                val ft = scoreAny.optJSONArray("ft") ?: scoreAny.optJSONArray("et") ?: scoreAny.optJSONArray("p")
                if (ft != null && ft.length() >= 2) ft.optInt(0) to ft.optInt(1) else null
            }
            is JSONArray -> {
                if (scoreAny.length() >= 2) scoreAny.optInt(0) to scoreAny.optInt(1) else null
            }
            else -> null
        }
    }
}

/**
 * Reads L1nu-X/open-matchday after verifying `build_summary.json` so errored/stale league CSVs
 * (where results+fixtures == 0 or errors != empty) are safely skipped instead of blanking out UI.
 */
class OpenMatchdayCsvProvider(
    private val httpClient: OkHttpClient = defaultFootballHttpClient(),
    private val baseRawUrl: String = "https://raw.githubusercontent.com/L1nu-X/open-matchday/main"
) {
    data class LeagueFolderSpec(
        val folder: String,
        val season: String,
        val competitionCode: String,
        val competitionName: String
    )

    suspend fun fetchHealthyLeagues(
        windowStartMs: Long,
        windowEndMs: Long
    ): List<FootballMatchEntity> = withContext(Dispatchers.IO) {
        val summaryUrl = "$baseRawUrl/build_summary.json"
        val summaryJson = runCatching {
            val req = Request.Builder().url(summaryUrl).header("User-Agent", "PlayAll-Android/1.0").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull() ?: return@withContext emptyList()

        val specs = parseHealthySpecsFromSummary(summaryJson)
        val now = System.currentTimeMillis()
        val out = ArrayList<FootballMatchEntity>()

        for (spec in specs) {
            val cleanFolder = spec.folder.trimStart('/')
            val fixturesUrl = "$baseRawUrl/$cleanFolder/fixtures_${spec.season}.csv"
            val resultsUrl = "$baseRawUrl/$cleanFolder/results_${spec.season}.csv"

            val fixturesCsv = getTextSafe(fixturesUrl)
            if (fixturesCsv != null) {
                out.addAll(parseMatchCsv(fixturesCsv, spec, isResultsFile = false, windowStartMs, windowEndMs, now))
            }
            val resultsCsv = getTextSafe(resultsUrl)
            if (resultsCsv != null) {
                out.addAll(parseMatchCsv(resultsCsv, spec, isResultsFile = true, windowStartMs, windowEndMs, now))
            }
        }
        out
    }

    fun parseHealthySpecsFromSummary(summaryJson: String): List<LeagueFolderSpec> {
        val root = runCatching { JSONObject(summaryJson) }.getOrNull() ?: return emptyList()
        val season = root.optString("season").ifBlank { return emptyList() }
        val leaguesArr = root.optJSONArray("leagues") ?: return emptyList()
        val out = ArrayList<LeagueFolderSpec>()
        for (i in 0 until leaguesArr.length()) {
            val obj = leaguesArr.optJSONObject(i) ?: continue
            val errors = obj.optJSONArray("errors")
            val resultsCount = obj.optInt("results", 0)
            val fixturesCount = obj.optInt("fixtures", 0)
            if (errors != null && errors.length() > 0 && (resultsCount + fixturesCount) == 0) {
                continue
            }
            val folder = obj.optString("folder").trim()
            val name = obj.optString("league").trim()
            if (folder.isBlank()) continue
            val normComp = FootballCanonicalMerger.normalizeCompetitionCode(
                folder.substringAfterLast('/').ifBlank { name }
            )
            out.add(LeagueFolderSpec(folder = folder, season = season, competitionCode = normComp, competitionName = name.ifBlank { normComp }))
        }
        return out
    }

    fun parseMatchCsv(
        csvText: String,
        spec: LeagueFolderSpec,
        isResultsFile: Boolean,
        windowStartMs: Long,
        windowEndMs: Long,
        nowMs: Long
    ): List<FootballMatchEntity> {
        val trimmed = csvText.trimStart()
        if (trimmed.isBlank() || trimmed.startsWith("<")) return emptyList()
        val lines = csvText.split(Regex("\r\n|\n|\r")).filter { it.isNotBlank() }
        if (lines.size < 2) return emptyList()

        val headers = parseCsvRow(lines.first()).map { it.trim().lowercase(Locale.ROOT) }
        val dateIdx = headers.indexOfFirst { it == "date" }
        val timeIdx = headers.indexOfFirst { it == "time" }
        val homeIdx = headers.indexOfFirst { it in setOf("home_team", "home", "team1") }
        val awayIdx = headers.indexOfFirst { it in setOf("away_team", "away", "team2") }
        val homeGoalsIdx = headers.indexOfFirst { it in setOf("home_goals", "home_score", "fthg") }
        val awayGoalsIdx = headers.indexOfFirst { it in setOf("away_goals", "away_score", "ftag") }
        val venueIdx = headers.indexOfFirst { it == "venue" }

        if (dateIdx < 0 || homeIdx < 0 || awayIdx < 0) return emptyList()

        val out = ArrayList<FootballMatchEntity>()
        for (i in 1 until lines.size) {
            val cols = parseCsvRow(lines[i])
            if (cols.size <= maxOf(dateIdx, homeIdx, awayIdx)) continue
            val dateStr = cols[dateIdx].trim()
            val rawTime = cols.getOrNull(timeIdx)?.trim().orEmpty()
            val hasExactTime = rawTime.matches(Regex("\\d{1,2}:\\d{2}"))
            val kickoffMs = parseDateAndOptionalTimeUtc(dateStr, if (hasExactTime) rawTime else "15:00")
            if (kickoffMs <= 0L || kickoffMs < windowStartMs || kickoffMs > windowEndMs) continue

            val homeName = cols[homeIdx].trim()
            val awayName = cols[awayIdx].trim()
            if (homeName.isBlank() || awayName.isBlank()) continue

            val hg = cols.getOrNull(homeGoalsIdx)?.trim()?.toIntOrNull()
            val ag = cols.getOrNull(awayGoalsIdx)?.trim()?.toIntOrNull()
            val isFinished = isResultsFile && hg != null && ag != null

            val canonical = FootballCanonicalMerger.canonicalMatchKey(spec.competitionCode, kickoffMs, homeName, awayName)
            out.add(
                FootballMatchEntity(
                    matchId = "om_${canonical.hashCode().toUInt()}",
                    canonicalKey = canonical,
                    providerSource = "open_matchday",
                    rawStatus = if (isFinished) "FT" else "NS",
                    competitionCode = spec.competitionCode,
                    competitionName = spec.competitionName,
                    homeTeamId = "team_${FootballCanonicalMerger.normalizeTeamName(homeName)}",
                    homeTeamName = homeName,
                    awayTeamId = "team_${FootballCanonicalMerger.normalizeTeamName(awayName)}",
                    awayTeamName = awayName,
                    kickoffEpochMs = kickoffMs,
                    kickoffDatePrecision = if (hasExactTime) "EXACT" else "DATE_ONLY",
                    status = if (isFinished) "FINISHED" else "SCHEDULED",
                    matchMinute = if (isFinished) "FT" else null,
                    homeScore = if (isFinished) hg else null,
                    awayScore = if (isFinished) ag else null,
                    venue = cols.getOrNull(venueIdx)?.trim()?.takeIf { it.isNotBlank() },
                    updatedAt = nowMs
                )
            )
        }
        return out
    }

    /**
     * RFC-4180 compliant single-row CSV parser handling quoted commas like `"15,23,49"`.
     */
    fun parseCsvRow(line: String): List<String> {
        val result = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    result.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
            i++
        }
        result.add(sb.toString())
        return result
    }

    private fun getTextSafe(url: String): String? {
        return runCatching {
            val req = Request.Builder().url(url).header("User-Agent", "PlayAll-Android/1.0").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }
}

internal fun parseDateAndOptionalTimeUtc(dateYyyyMmDd: String, hhMm: String): Long {
    val cleanDate = dateYyyyMmDd.trim().take(10)
    val cleanTime = hhMm.trim().take(5).padStart(5, '0')
    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
        isLenient = false
    }
    return runCatching { sdf.parse("$cleanDate $cleanTime")?.time ?: 0L }.getOrDefault(0L)
}
