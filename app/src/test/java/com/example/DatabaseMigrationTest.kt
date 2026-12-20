package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PlayAllDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DatabaseMigrationTest {

    @Test
    fun `migrating room v1 through MIGRATION_1_2 and MIGRATION_2_3 preserves all user data zero loss`() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dbName = "playall_migration_test.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // 1. Seed a real SQLite v1 schema + user data before Room opens
        val helper = object : SQLiteOpenHelper(context, dbName, null, 1) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE channels (channelKey TEXT PRIMARY KEY NOT NULL, tvgId TEXT, feedId TEXT, name TEXT NOT NULL, countryCode TEXT NOT NULL, countryName TEXT NOT NULL, logoUrl TEXT, isAdult INTEGER NOT NULL, hasExplicitSafetyMetadata INTEGER NOT NULL, primaryGroup TEXT NOT NULL, sourceNamespace TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE stream_sources (sourceId TEXT PRIMARY KEY NOT NULL, channelKey TEXT NOT NULL, url TEXT NOT NULL, httpReferrer TEXT, userAgent TEXT, qualityLabel TEXT, isHls INTEGER NOT NULL, sourceNamespace TEXT NOT NULL, priority INTEGER NOT NULL)"
                )
                db.execSQL("CREATE TABLE categories (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL)")
                db.execSQL(
                    "CREATE TABLE channel_category_cross_ref (channelKey TEXT NOT NULL, categoryId TEXT NOT NULL, PRIMARY KEY(channelKey, categoryId))"
                )
                db.execSQL(
                    "CREATE TABLE favorite_channels (channelKey TEXT PRIMARY KEY NOT NULL, addedAt INTEGER NOT NULL, channelNameSnapshot TEXT NOT NULL, logoSnapshot TEXT, countrySnapshot TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE watch_history (channelKey TEXT PRIMARY KEY NOT NULL, channelName TEXT NOT NULL, logoUrl TEXT, countryCode TEXT NOT NULL, watchedAt INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE directory_sync_state (sourceKey TEXT PRIMARY KEY NOT NULL, lastSuccessAt INTEGER NOT NULL, etag TEXT, lastModified TEXT, channelCount INTEGER NOT NULL, lastError TEXT)"
                )
                db.execSQL(
                    "CREATE TABLE user_playlists (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, sourceType TEXT NOT NULL, sourceDisplayLabel TEXT NOT NULL, sourceUriOrUrl TEXT NOT NULL, lastSyncedAt INTEGER NOT NULL, channelCount INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE xmltv_sources (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, sourceUrl TEXT NOT NULL, lastSyncedAt INTEGER NOT NULL, programCount INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE xmltv_programs (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sourceId TEXT NOT NULL, channelId TEXT NOT NULL, title TEXT NOT NULL, description TEXT, startEpochMs INTEGER NOT NULL, endEpochMs INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE video_progress (mediaUri TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, folderName TEXT NOT NULL, durationMs INTEGER NOT NULL, positionMs INTEGER NOT NULL, updatedAt INTEGER NOT NULL, isPrivateVault INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE audio_track_stats (mediaUri TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL, artworkUri TEXT, playCount INTEGER NOT NULL, lastPlayedAt INTEGER NOT NULL, isFavorite INTEGER NOT NULL, lyricsUri TEXT)"
                )
                db.execSQL(
                    "CREATE TABLE user_music_playlists (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, createdAt INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE user_music_playlist_tracks (playlistId INTEGER NOT NULL, mediaUri TEXT NOT NULL, sortOrder INTEGER NOT NULL, PRIMARY KEY(playlistId, mediaUri))"
                )
                db.execSQL(
                    "CREATE TABLE persisted_media_folders (treeUri TEXT PRIMARY KEY NOT NULL, mediaKind TEXT NOT NULL, displayName TEXT NOT NULL, addedAt INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX index_channels_countryCode ON channels (countryCode)")
                db.execSQL("CREATE INDEX index_channels_name ON channels (name)")
                db.execSQL("CREATE INDEX index_channels_sourceNamespace ON channels (sourceNamespace)")
                db.execSQL("CREATE INDEX index_stream_sources_channelKey ON stream_sources (channelKey)")
                db.execSQL("CREATE INDEX index_stream_sources_url ON stream_sources (url)")
                db.execSQL("CREATE INDEX index_channel_category_cross_ref_categoryId ON channel_category_cross_ref (categoryId)")
                db.execSQL("CREATE INDEX index_channel_category_cross_ref_channelKey ON channel_category_cross_ref (channelKey)")
                db.execSQL("CREATE INDEX index_xmltv_programs_channelId_startEpochMs_endEpochMs ON xmltv_programs (channelId, startEpochMs, endEpochMs)")
                db.execSQL("CREATE INDEX index_user_music_playlist_tracks_playlistId ON user_music_playlist_tracks (playlistId)")

                // Populate precious user data
                db.execSQL("INSERT INTO favorite_channels VALUES ('ntv_ug', 1000, 'NTV Uganda', NULL, 'UG')")
                db.execSQL("INSERT INTO watch_history VALUES ('ubc_ug', 'UBC TV', NULL, 'UG', 2000)")
                db.execSQL("INSERT INTO user_playlists VALUES ('custom_1', 'My Sports', 'https', 'https://my/pl.m3u', 'https://my/pl.m3u', 3000, 12)")
                db.execSQL("INSERT INTO audio_track_stats VALUES ('content://media/1', 'Kampala Nights', 'Artist A', 'Album 1', NULL, 5, 4000, 1, 'content://lrc/1')")
                db.execSQL("INSERT INTO video_progress VALUES ('content://video/9', 'Holiday.mp4', 'Movies', 600000, 120000, 5000, 1)")
                db.execSQL("INSERT INTO persisted_media_folders VALUES ('content://tree/music', 'AUDIO', 'Music', 6000)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.writableDatabase.close()
        helper.close()

        // 2. Open with Room v3 applying MIGRATION_1_2 + MIGRATION_2_3
        val roomDb = Room.databaseBuilder(context, PlayAllDatabase::class.java, dbName)
            .addMigrations(PlayAllDatabase.MIGRATION_1_2, PlayAllDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        val favs = roomDb.liveTvDao().observeFavorites().first()
        assertEquals(1, favs.size)
        assertEquals("NTV Uganda", favs.first().channelNameSnapshot)

        val hist = roomDb.liveTvDao().observeWatchHistory().first()
        assertEquals(1, hist.size)
        assertEquals("UBC TV", hist.first().channelName)

        val pls = roomDb.liveTvDao().observeUserPlaylists().first()
        assertEquals(1, pls.size)
        assertEquals("My Sports", pls.first().name)

        val audioFavs = roomDb.localMediaDao().observeFavoriteAudio().first()
        assertEquals(1, audioFavs.size)
        assertEquals("Kampala Nights", audioFavs.first().title)

        val prog = roomDb.localMediaDao().observeAllVideoProgress().first()
        assertEquals(1, prog.size)
        assertEquals(120000L, prog.first().positionMs)
        assertTrue(prog.first().isPrivateVault)

        val folders = roomDb.localMediaDao().observePersistedFolders().first()
        assertEquals(1, folders.size)
        assertEquals("Music", folders.first().displayName)

        // Verify new v3 tables and columns are writable cleanly
        roomDb.footballDao().upsertSyncState(
            com.example.data.local.FootballSyncStateEntity(
                scopeKey = "all_matches",
                providerName = "espn",
                correlationId = "test-1",
                lastAttemptAt = 9000L,
                lastSuccessAt = 9000L,
                matchCount = 10
            )
        )
        val syncState = roomDb.footballDao().observeSyncState().first()
        assertEquals(10, syncState?.matchCount)

        roomDb.close()
        dbFile.delete()
        Unit
    }
}
