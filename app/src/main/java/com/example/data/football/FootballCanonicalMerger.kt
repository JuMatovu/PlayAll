package com.example.data.football

import com.example.data.local.FootballMatchEntity
import java.util.Locale

/**
 * Normalizes team names & competition codes across heterogeneous providers
 * (API-Football v3, ESPN Scoreboard, OpenFootball JSON, Open-Matchday CSV)
 * and merges duplicates deterministically without ever letting static/unverified
 * snapshots downgrade verified live/finished scores.
 */
object FootballCanonicalMerger {

    private val commonTokens = setOf(
        "fc", "cf", "afc", "sc", "ac", "as", "ss", "cd", "ud", "sd", "fk", "sk",
        "club", "de", "the", "of", "and"
    )

    private val aliasMap = mapOf(
        "man united" to "manchester united",
        "man utd" to "manchester united",
        "man city" to "manchester city",
        "spurs" to "tottenham hotspur",
        "tottenham" to "tottenham hotspur",
        "wolves" to "wolverhampton wanderers",
        "wolverhampton" to "wolverhampton wanderers",
        "brighton" to "brighton hove albion",
        "nottm forest" to "nottingham forest",
        "nottingham" to "nottingham forest",
        "west ham" to "west ham united",
        "newcastle" to "newcastle united",
        "leeds" to "leeds united",
        "leicester" to "leicester city",
        "psg" to "paris saint germain",
        "paris sg" to "paris saint germain",
        "inter" to "inter milan",
        "internazionale" to "inter milan",
        "ac milan" to "milan",
        "bayern" to "bayern munich",
        "bayern munchen" to "bayern munich",
        "dortmund" to "borussia dortmund",
        "atletico madrid" to "atletico",
        "atlético madrid" to "atletico",
        "athletic bilbao" to "athletic club",
        "real betis" to "betis"
    )

    fun normalizeTeamName(raw: String): String {
        val cleaned = raw.lowercase(Locale.ROOT)
            .replace("&", " and ")
            .replace(Regex("[.'’`-]"), " ")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        aliasMap[cleaned]?.let { return it }
        val filtered = cleaned.split(" ")
            .filter { it.isNotBlank() && it !in commonTokens }
            .joinToString(" ")
            .ifBlank { cleaned }
        return aliasMap[filtered] ?: filtered
    }

    fun normalizeCompetitionCode(raw: String): String {
        val c = raw.trim().lowercase(Locale.ROOT)
        return when {
            c in setOf("eng.1", "en.1", "eng_1_premier-league", "39", "epl", "premier league") -> "eng.1"
            c in setOf("eng.2", "en.2", "40", "championship") -> "eng.2"
            c in setOf("esp.1", "es.1", "esp_1_la-liga", "140", "la liga", "laliga") -> "esp.1"
            c in setOf("ita.1", "it.1", "ita_1_serie-a", "135", "serie a") -> "ita.1"
            c in setOf("ger.1", "de.1", "ger_1_bundesliga", "78", "bundesliga") -> "ger.1"
            c in setOf("fra.1", "fr.1", "fra_1_ligue-1", "61", "ligue 1") -> "fra.1"
            c in setOf("uefa.champions", "cl", "2", "champions league", "uefa champions league") -> "uefa.champions"
            c in setOf("caf.nations", "afcon", "6", "africa cup of nations") -> "caf.nations"
            c in setOf("uga.1", "uganda premier league", "585") -> "uga.1"
            else -> c
        }
    }

    fun canonicalMatchKey(
        competitionCode: String,
        kickoffEpochMs: Long,
        homeTeamName: String,
        awayTeamName: String
    ): String {
        val comp = normalizeCompetitionCode(competitionCode)
        val utcDate = if (kickoffEpochMs > 0L) {
            DateTimeCompat.formatYyyyMmDd(kickoffEpochMs, java.util.TimeZone.getTimeZone("UTC"))
        } else "tbd"
        return "$comp|$utcDate|${normalizeTeamName(homeTeamName)}|${normalizeTeamName(awayTeamName)}"
    }

    fun providerPriority(providerSource: String): Int {
        return when (providerSource.lowercase(Locale.ROOT)) {
            "api_football" -> 100
            "espn" -> 80
            "supabase" -> 70
            "openfootball" -> 40
            "open_matchday" -> 30
            else -> 10
        }
    }

    private fun statusRank(status: String): Int {
        return when (status.uppercase(Locale.ROOT)) {
            "LIVE", "HALFTIME", "INTERRUPTED" -> 4
            "FINISHED" -> 3
            "POSTPONED", "CANCELLED" -> 2
            else -> 1
        }
    }

    /**
     * Deduplicates across multiple football providers using canonicalKey,
     * preserving the highest-priority live/verified state and best metadata/badges.
     */
    fun mergeMatches(rawMatches: List<FootballMatchEntity>): List<FootballMatchEntity> {
        if (rawMatches.isEmpty()) return emptyList()
        val withKeys = rawMatches.map { m ->
            val key = m.canonicalKey.ifBlank {
                canonicalMatchKey(m.competitionCode, m.kickoffEpochMs, m.homeTeamName, m.awayTeamName)
            }
            m.copy(
                canonicalKey = key,
                competitionCode = normalizeCompetitionCode(m.competitionCode)
            )
        }

        val grouped = LinkedHashMap<String, MutableList<FootballMatchEntity>>()
        for (m in withKeys) {
            grouped.getOrPut(m.canonicalKey) { ArrayList() }.add(m)
        }

        return grouped.values.map { candidates ->
            if (candidates.size == 1) {
                candidates.first()
            } else {
                // Highest status authority & provider priority wins status/scores,
                // never allowing OpenFootball/Open-Matchday to downgrade LIVE/FINISHED scores.
                val sorted = candidates.sortedWith(
                    compareByDescending<FootballMatchEntity> { providerPriority(it.providerSource) }
                        .thenByDescending { statusRank(it.status) }
                )
                val primary = sorted.first()
                // Find the most progressed verified status among high-trust providers or any with live score
                val liveOrHigher = sorted.firstOrNull {
                    statusRank(it.status) > statusRank(primary.status) &&
                        providerPriority(it.providerSource) >= 40
                } ?: primary

                val winnerScores = if (statusRank(liveOrHigher.status) >= statusRank(primary.status) &&
                    liveOrHigher.homeScore != null && liveOrHigher.awayScore != null
                ) {
                    liveOrHigher
                } else {
                    sorted.firstOrNull { it.homeScore != null && it.awayScore != null && statusRank(it.status) >= statusRank(primary.status) }
                        ?: primary
                }

                // Prefer exact kickoff timestamp if primary came from a date-only provider
                val bestKickoff = sorted.firstOrNull { it.kickoffDatePrecision == "EXACT" && it.kickoffEpochMs > 0L }
                    ?: primary

                primary.copy(
                    status = winnerScores.status,
                    rawStatus = winnerScores.rawStatus.ifBlank { primary.rawStatus },
                    matchMinute = winnerScores.matchMinute ?: primary.matchMinute,
                    homeScore = winnerScores.homeScore ?: primary.homeScore,
                    awayScore = winnerScores.awayScore ?: primary.awayScore,
                    kickoffEpochMs = bestKickoff.kickoffEpochMs,
                    kickoffDatePrecision = bestKickoff.kickoffDatePrecision,
                    competitionEmblem = sorted.firstNotNullOfOrNull { it.competitionEmblem },
                    homeTeamBadge = sorted.firstNotNullOfOrNull { it.homeTeamBadge },
                    awayTeamBadge = sorted.firstNotNullOfOrNull { it.awayTeamBadge },
                    venue = sorted.firstNotNullOfOrNull { it.venue },
                    broadcasterSummary = sorted.firstNotNullOfOrNull { it.broadcasterSummary },
                    detailJson = sorted.firstNotNullOfOrNull { it.detailJson }
                )
            }
        }
    }
}
