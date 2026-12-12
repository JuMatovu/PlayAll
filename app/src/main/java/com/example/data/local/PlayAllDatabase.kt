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
        UserPlaylistEntity::class,
        XmltvSourceEntity::class,
        XmltvProgramEntity::class,
        VideoProgressEntity::class,
        AudioTrackStatEntity::class,
        UserMusicPlaylistEntity::class,
        UserMusicPlaylistTrackEntity::class,
        PersistedMediaFolderEntity::class,
        // Phase 11 Football & Sports entities
        FootballCompetitionEntity::class,
        FootballMatchEntity::class,
        MatchStreamEntity::class,
        LeagueStandingEntity::class,
        MatchHighlightEntity::class,
        SportsChannelHealthEntity::class,
        FavoriteTeamEntity::class,
        MatchReminderEntity::class
    ],
    version = 2,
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

        fun getInstance(context: Context): PlayAllDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PlayAllDatabase::class.java,
                    "playall_media.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
