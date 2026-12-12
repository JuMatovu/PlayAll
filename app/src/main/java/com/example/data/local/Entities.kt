package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "channels",
    indices = [
        Index(value = ["countryCode"]),
        Index(value = ["name"]),
        Index(value = ["sourceNamespace"])
    ]
)
data class ChannelEntity(
    @PrimaryKey val channelKey: String,
    val tvgId: String?,
    val feedId: String?,
    val name: String,
    val countryCode: String,
    val countryName: String,
    val logoUrl: String?,
    val isAdult: Boolean = false,
    val hasExplicitSafetyMetadata: Boolean = false,
    val primaryGroup: String = "Other",
    val sourceNamespace: String = "builtin"
)

@Entity(
    tableName = "stream_sources",
    indices = [
        Index(value = ["channelKey"]),
        Index(value = ["url"])
    ]
)
data class StreamSourceEntity(
    @PrimaryKey val sourceId: String,
    val channelKey: String,
    val url: String,
    val httpReferrer: String? = null,
    val userAgent: String? = null,
    val qualityLabel: String? = null,
    val isHls: Boolean = true,
    val sourceNamespace: String = "builtin",
    val priority: Int = 0
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String
)

@Entity(
    tableName = "channel_category_cross_ref",
    primaryKeys = ["channelKey", "categoryId"],
    indices = [
        Index(value = ["categoryId"]),
        Index(value = ["channelKey"])
    ]
)
data class ChannelCategoryCrossRef(
    val channelKey: String,
    val categoryId: String
)

@Entity(tableName = "favorite_channels")
data class FavoriteChannelEntity(
    @PrimaryKey val channelKey: String,
    val addedAt: Long,
    val channelNameSnapshot: String,
    val logoSnapshot: String?,
    val countrySnapshot: String
)

@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val channelKey: String,
    val channelName: String,
    val logoUrl: String?,
    val countryCode: String,
    val watchedAt: Long
)

@Entity(tableName = "directory_sync_state")
data class DirectorySyncStateEntity(
    @PrimaryKey val sourceKey: String,
    val lastSuccessAt: Long,
    val etag: String?,
    val lastModified: String?,
    val channelCount: Int,
    val lastError: String?
)

@Entity(tableName = "user_playlists")
data class UserPlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sourceType: String, // "file" or "https"
    val sourceDisplayLabel: String, // redacted for https if needed
    val sourceUriOrUrl: String,
    val lastSyncedAt: Long,
    val channelCount: Int
)

@Entity(tableName = "xmltv_sources")
data class XmltvSourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sourceUrl: String,
    val lastSyncedAt: Long,
    val programCount: Int
)

@Entity(
    tableName = "xmltv_programs",
    indices = [
        Index(value = ["channelId", "startEpochMs", "endEpochMs"])
    ]
)
data class XmltvProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val channelId: String,
    val title: String,
    val description: String?,
    val startEpochMs: Long,
    val endEpochMs: Long
)

@Entity(tableName = "video_progress")
data class VideoProgressEntity(
    @PrimaryKey val mediaUri: String,
    val title: String,
    val folderName: String,
    val durationMs: Long,
    val positionMs: Long,
    val updatedAt: Long,
    val isPrivateVault: Boolean = false
)

@Entity(tableName = "audio_track_stats")
data class AudioTrackStatEntity(
    @PrimaryKey val mediaUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUri: String?,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val isFavorite: Boolean = false,
    val lyricsUri: String? = null
)

@Entity(tableName = "user_music_playlists")
data class UserMusicPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long
)

@Entity(
    tableName = "user_music_playlist_tracks",
    primaryKeys = ["playlistId", "mediaUri"],
    indices = [Index(value = ["playlistId"])]
)
data class UserMusicPlaylistTrackEntity(
    val playlistId: Long,
    val mediaUri: String,
    val sortOrder: Int
)

@Entity(tableName = "persisted_media_folders")
data class PersistedMediaFolderEntity(
    @PrimaryKey val treeUri: String,
    val mediaKind: String, // "AUDIO" or "VIDEO"
    val displayName: String,
    val addedAt: Long
)

data class ChannelWithStreams(
    @Embedded val channel: ChannelEntity,
    @Relation(
        parentColumn = "channelKey",
        entityColumn = "channelKey"
    )
    val streams: List<StreamSourceEntity>
)

data class CountryOption(
    val countryCode: String,
    val countryName: String,
    val channelCount: Int
)
