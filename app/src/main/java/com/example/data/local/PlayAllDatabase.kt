package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChannelEntity::class,
        StreamSourceEntity::class,
        CategoryEntity::class,
        ChannelCategoryCrossRef::class,
        FavoriteChannelEntity::class,
        WatchHistoryEntity::class,
        DirectorySyncStateEntity::class,
        IptvSourceConfigEntity::class,
        StreamEndpointMetricEntity::class,
        UserPlaylistEntity::class,
        XmltvSourceEntity::class,
        XmltvProgramEntity::class,
        XmltvProgramReminderEntity::class,
        VideoProgressEntity::class,
        AudioTrackStatEntity::class,
        UserMusicPlaylistEntity::class,
        UserMusicPlaylistTrackEntity::class,
        PersistedMediaFolderEntity::class,
        FootballCompetitionEntity::class,
        FootballMatchEntity::class,
        FootballSyncStateEntity::class,
        MatchStreamEntity::class,
        LeagueStandingEntity::class,
        MatchHighlightEntity::class,
        SportsChannelHealthEntity::class,
        FavoriteTeamEntity::class,
        MatchReminderEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class PlayAllDatabase : RoomDatabase() {
    abstract fun liveTvDao(): LiveTvDao
    abstract fun localMediaDao(): LocalMediaDao
    abstract fun footballDao(): FootballDao

    companion object {
        @Volatile
        private var INSTANCE: PlayAllDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS football_competitions (
                        code TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        countryCode TEXT NOT NULL,
                        emblemUrl TEXT,
                        isFeatured INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS football_matches (
                        matchId TEXT NOT NULL PRIMARY KEY,
                        competitionCode TEXT NOT NULL,
                        competitionName TEXT NOT NULL,
                        competitionEmblem TEXT,
                        homeTeamId TEXT NOT NULL,
                        homeTeamName TEXT NOT NULL,
                        homeTeamBadge TEXT,
                        awayTeamId TEXT NOT NULL,
                        awayTeamName TEXT NOT NULL,
                        awayTeamBadge TEXT,
                        kickoffEpochMs INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        matchMinute TEXT,
                        homeScore INTEGER,
                        awayScore INTEGER,
                        venue TEXT,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_football_matches_competitionCode ON football_matches (competitionCode)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_football_matches_kickoffEpochMs ON football_matches (kickoffEpochMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_football_matches_status ON football_matches (status)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS match_streams (
                        streamId TEXT NOT NULL PRIMARY KEY,
                        matchId TEXT NOT NULL,
                        providerName TEXT NOT NULL,
                        streamType TEXT NOT NULL,
                        streamUrl TEXT NOT NULL,
                        qualityLabel TEXT,
                        language TEXT,
                        isAuthorized INTEGER NOT NULL,
                        isVerified INTEGER NOT NULL,
                        requiresExternalLaunch INTEGER NOT NULL,
                        priority INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_match_streams_matchId ON match_streams (matchId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS league_standings (
                        standingId TEXT NOT NULL PRIMARY KEY,
                        competitionCode TEXT NOT NULL,
                        competitionName TEXT NOT NULL,
                        position INTEGER NOT NULL,
                        teamId TEXT NOT NULL,
                        teamName TEXT NOT NULL,
                        teamBadge TEXT,
                        played INTEGER NOT NULL,
                        won INTEGER NOT NULL,
                        drawn INTEGER NOT NULL,
                        lost INTEGER NOT NULL,
                        goalDiff INTEGER NOT NULL,
                        points INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_league_standings_competitionCode_position ON league_standings (competitionCode, position)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS match_highlights (
                        highlightId TEXT NOT NULL PRIMARY KEY,
                        matchId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        officialUrl TEXT NOT NULL,
                        thumbnailUrl TEXT,
                        providerName TEXT NOT NULL,
                        durationLabel TEXT,
                        publishedEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_match_highlights_matchId ON match_highlights (matchId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sports_channel_health (
                        channelKey TEXT NOT NULL PRIMARY KEY,
                        healthStatus TEXT NOT NULL,
                        latencyMs INTEGER,
                        lastCheckedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS favorite_teams (
                        teamId TEXT NOT NULL PRIMARY KEY,
                        teamName TEXT NOT NULL,
                        badgeUrl TEXT,
                        addedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS match_reminders (
                        matchId TEXT NOT NULL PRIMARY KEY,
                        matchTitle TEXT NOT NULL,
                        competitionName TEXT NOT NULL,
                        kickoffEpochMs INTEGER NOT NULL,
                        notifyAtEpochMs INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Channels & stream sources multi-repo + EPG enrichment columns
                db.execSQL("ALTER TABLE channels ADD COLUMN canonicalStationId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE channels ADD COLUMN feedLabel TEXT")
                db.execSQL("ALTER TABLE channels ADD COLUMN languageNames TEXT")
                db.execSQL("ALTER TABLE channels ADD COLUMN epgChannelId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_channels_countryCode ON channels (countryCode)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_channels_name ON channels (name)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_channels_sourceNamespace ON channels (sourceNamespace)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_channels_canonicalStationId ON channels (canonicalStationId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_channels_epgChannelId ON channels (epgChannelId)")

                db.execSQL("ALTER TABLE stream_sources ADD COLUMN repoId TEXT NOT NULL DEFAULT 'builtin'")
                db.execSQL("ALTER TABLE stream_sources ADD COLUMN sourceLabel TEXT NOT NULL DEFAULT 'IPTV-org'")
                db.execSQL("ALTER TABLE stream_sources ADD COLUMN bandwidthHintKbps INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_stream_sources_channelKey ON stream_sources (channelKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_stream_sources_url ON stream_sources (url)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_channel_category_cross_ref_categoryId ON channel_category_cross_ref (categoryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_channel_category_cross_ref_channelKey ON channel_category_cross_ref (channelKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_xmltv_programs_channelId_startEpochMs_endEpochMs ON xmltv_programs (channelId, startEpochMs, endEpochMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_user_music_playlist_tracks_playlistId ON user_music_playlist_tracks (playlistId)")

                // Preserve user favorites & watch history while enabling canonical station reconnection
                db.execSQL("ALTER TABLE favorite_channels ADD COLUMN canonicalStationId TEXT")
                db.execSQL("ALTER TABLE favorite_channels ADD COLUMN sourceNamespace TEXT NOT NULL DEFAULT 'builtin'")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN canonicalStationId TEXT")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN sourceNamespace TEXT NOT NULL DEFAULT 'builtin'")

                db.execSQL("ALTER TABLE xmltv_programs ADD COLUMN category TEXT")

                // Multi-source IPTV config & sync state
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS iptv_source_configs (
                        sourceId TEXT NOT NULL PRIMARY KEY,
                        displayName TEXT NOT NULL,
                        playlistUrl TEXT NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        refreshIntervalHours INTEGER NOT NULL,
                        lastAttemptAt INTEGER NOT NULL,
                        lastSuccessAt INTEGER NOT NULL,
                        lastGoodCount INTEGER NOT NULL,
                        etag TEXT,
                        lastModified TEXT,
                        lastError TEXT
                    )
                    """.trimIndent()
                )

                // Weighted failover endpoint metrics & "Remember this source"
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS stream_endpoint_metrics (
                        sourceUrlHash TEXT NOT NULL PRIMARY KEY,
                        channelKey TEXT NOT NULL,
                        canonicalStationId TEXT NOT NULL,
                        url TEXT NOT NULL,
                        successCount INTEGER NOT NULL,
                        failureCount INTEGER NOT NULL,
                        totalBufferEvents INTEGER NOT NULL,
                        avgStartupMs INTEGER NOT NULL,
                        stabilityScore REAL NOT NULL,
                        measuredBitrateKbps INTEGER NOT NULL,
                        lastSuccessAt INTEGER NOT NULL,
                        lastFailureAt INTEGER NOT NULL,
                        isUserPreferred INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_stream_endpoint_metrics_channelKey ON stream_endpoint_metrics (channelKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_stream_endpoint_metrics_canonicalStationId ON stream_endpoint_metrics (canonicalStationId)")

                // EPG show reminders
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS xmltv_reminders (
                        programReminderKey TEXT NOT NULL PRIMARY KEY,
                        channelId TEXT NOT NULL,
                        channelName TEXT NOT NULL,
                        title TEXT NOT NULL,
                        startEpochMs INTEGER NOT NULL,
                        notifyAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                // Football match provenance, canonical crosswalk, detail cache & sync diagnostics
                db.execSQL("ALTER TABLE football_matches ADD COLUMN canonicalKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE football_matches ADD COLUMN providerSource TEXT NOT NULL DEFAULT 'espn'")
                db.execSQL("ALTER TABLE football_matches ADD COLUMN rawStatus TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE football_matches ADD COLUMN kickoffDatePrecision TEXT NOT NULL DEFAULT 'EXACT'")
                db.execSQL("ALTER TABLE football_matches ADD COLUMN broadcasterSummary TEXT")
                db.execSQL("ALTER TABLE football_matches ADD COLUMN detailJson TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_football_matches_canonicalKey ON football_matches (canonicalKey)")

                db.execSQL("ALTER TABLE match_reminders ADD COLUMN minutesBefore INTEGER NOT NULL DEFAULT 15")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS football_sync_state (
                        scopeKey TEXT NOT NULL PRIMARY KEY,
                        providerName TEXT NOT NULL,
                        correlationId TEXT NOT NULL,
                        lastAttemptAt INTEGER NOT NULL,
                        lastSuccessAt INTEGER NOT NULL,
                        matchCount INTEGER NOT NULL,
                        lastStatusCode INTEGER,
                        lastError TEXT,
                        isRateLimited INTEGER NOT NULL,
                        retryAfterEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): PlayAllDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PlayAllDatabase::class.java,
                    "playall_media.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
