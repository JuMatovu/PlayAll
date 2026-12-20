package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "football_competitions")
data class FootballCompetitionEntity(
    @PrimaryKey val code: String,
    val name: String,
    val countryCode: String = "INT",
    val emblemUrl: String? = null,
    val isFeatured: Boolean = false,
    val sortOrder: Int = 0
)

@Entity(
    tableName = "football_matches",
    indices = [
        Index(value = ["competitionCode"]),
        Index(value = ["kickoffEpochMs"]),
        Index(value = ["status"]),
        Index(value = ["canonicalKey"])
    ]
)
data class FootballMatchEntity(
    @PrimaryKey val matchId: String,
    val competitionCode: String,
    val competitionName: String,
    val competitionEmblem: String? = null,
    val homeTeamId: String,
    val homeTeamName: String,
    val homeTeamBadge: String? = null,
    val awayTeamId: String,
    val awayTeamName: String,
    val awayTeamBadge: String? = null,
    val kickoffEpochMs: Long,
    val status: String, // LIVE, HALFTIME, SCHEDULED, FINISHED, POSTPONED, CANCELLED
    val matchMinute: String? = null,
    val homeScore: Int? = null,
    val awayScore: Int? = null,
    val venue: String? = null,
    val updatedAt: Long,
    val canonicalKey: String = "",
    val providerSource: String = "espn",
    val rawStatus: String = "",
    val kickoffDatePrecision: String = "EXACT", // EXACT or DATE_ONLY
    val broadcasterSummary: String? = null,
    val detailJson: String? = null
)

@Entity(tableName = "football_sync_state")
data class FootballSyncStateEntity(
    @PrimaryKey val scopeKey: String,
    val providerName: String,
    val correlationId: String,
    val lastAttemptAt: Long,
    val lastSuccessAt: Long,
    val matchCount: Int,
    val lastStatusCode: Int? = null,
    val lastError: String? = null,
    val isRateLimited: Boolean = false,
    val retryAfterEpochMs: Long = 0L
)

@Entity(
    tableName = "match_streams",
    indices = [Index(value = ["matchId"])]
)
data class MatchStreamEntity(
    @PrimaryKey val streamId: String,
    val matchId: String,
    val providerName: String,
    val streamType: String, // HLS, MPEG_DASH, IPTV_ORG_SPORTS, YOUTUBE_OFFICIAL, LICENSED_PARTNER, EXTERNAL_BROADCASTER
    val streamUrl: String,
    val qualityLabel: String? = null,
    val language: String? = null,
    val isAuthorized: Boolean = false,
    val isVerified: Boolean = false,
    val requiresExternalLaunch: Boolean = false,
    val priority: Int = 0
)

@Entity(
    tableName = "league_standings",
    indices = [Index(value = ["competitionCode", "position"])]
)
data class LeagueStandingEntity(
    @PrimaryKey val standingId: String,
    val competitionCode: String,
    val competitionName: String,
    val position: Int,
    val teamId: String,
    val teamName: String,
    val teamBadge: String? = null,
    val played: Int,
    val won: Int,
    val drawn: Int,
    val lost: Int,
    val goalDiff: Int,
    val points: Int
)

@Entity(
    tableName = "match_highlights",
    indices = [Index(value = ["matchId"])]
)
data class MatchHighlightEntity(
    @PrimaryKey val highlightId: String,
    val matchId: String,
    val title: String,
    val officialUrl: String,
    val thumbnailUrl: String? = null,
    val providerName: String,
    val durationLabel: String? = null,
    val publishedEpochMs: Long
)

@Entity(tableName = "sports_channel_health")
data class SportsChannelHealthEntity(
    @PrimaryKey val channelKey: String,
    val healthStatus: String, // HEALTHY, DEGRADED, OFFLINE, UNKNOWN
    val latencyMs: Int? = null,
    val lastCheckedAt: Long
)

@Entity(tableName = "favorite_teams")
data class FavoriteTeamEntity(
    @PrimaryKey val teamId: String,
    val teamName: String,
    val badgeUrl: String? = null,
    val addedAt: Long
)

@Entity(tableName = "match_reminders")
data class MatchReminderEntity(
    @PrimaryKey val matchId: String,
    val matchTitle: String,
    val competitionName: String,
    val kickoffEpochMs: Long,
    val notifyAtEpochMs: Long,
    val isEnabled: Boolean = true,
    val minutesBefore: Int = 15
)

data class MatchWithBroadcasts(
    @Embedded val match: FootballMatchEntity,
    @Relation(
        parentColumn = "matchId",
        entityColumn = "matchId"
    )
    val allStreams: List<MatchStreamEntity>,
    @Relation(
        parentColumn = "matchId",
        entityColumn = "matchId"
    )
    val highlights: List<MatchHighlightEntity>
) {
    /**
     * Strict broadcast gating: a fixture NEVER exposes a Watch Live stream unless
     * it is explicitly authorized, verified, and uses a valid HTTPS/HTTP URL.
     */
    val verifiedStreams: List<MatchStreamEntity>
        get() = allStreams
            .filter { it.isAuthorized && it.isVerified && (it.streamUrl.startsWith("https://", true) || it.streamUrl.startsWith("http://", true)) }
            .sortedBy { it.priority }
}
