package com.example.data.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.example.data.local.AudioTrackStatEntity
import com.example.data.local.LocalMediaDao
import com.example.data.local.PersistedMediaFolderEntity
import com.example.data.local.UserMusicPlaylistEntity
import com.example.data.local.UserMusicPlaylistTrackEntity
import com.example.data.local.VideoProgressEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class AudioTrackItem(
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val folderName: String,
    val durationMs: Long,
    val artworkUri: String?,
    val dateAddedSec: Long,
    val sizeBytes: Long
)

data class VideoMediaItem(
    val uri: String,
    val title: String,
    val folderName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val thumbnailPath: String?,
    val dateAddedMs: Long,
    val isPrivateVault: Boolean = false
)

enum class MusicSortOrder(val label: String) {
    TITLE_ASC("Title A–Z"),
    ARTIST_ASC("Artist"),
    RECENTLY_ADDED("Recently Added"),
    DURATION_DESC("Longest")
}

class LocalMediaRepository(
    private val context: Context,
    private val localMediaDao: LocalMediaDao
) {
    private val _audioTracks = MutableStateFlow<List<AudioTrackItem>>(emptyList())
    val audioTracks: StateFlow<List<AudioTrackItem>> = _audioTracks.asStateFlow()

    private val _videoItems = MutableStateFlow<List<VideoMediaItem>>(emptyList())
    val videoItems: StateFlow<List<VideoMediaItem>> = _videoItems.asStateFlow()

    private val _isScanningAudio = MutableStateFlow(false)
    val isScanningAudio: StateFlow<Boolean> = _isScanningAudio.asStateFlow()

    private val _isScanningVideos = MutableStateFlow(false)
    val isScanningVideos: StateFlow<Boolean> = _isScanningVideos.asStateFlow()

    private val thumbDir: File by lazy {
        File(context.cacheDir, "video_thumbs").apply { mkdirs() }
    }

    fun hasAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun observeAudioStats(): Flow<List<AudioTrackStatEntity>> = localMediaDao.observeAllAudioStats()
    fun observeRecentlyPlayedAudio(): Flow<List<AudioTrackStatEntity>> = localMediaDao.observeRecentlyPlayedAudio()
    fun observeMostPlayedAudio(): Flow<List<AudioTrackStatEntity>> = localMediaDao.observeMostPlayedAudio()
    fun observeFavoriteAudio(): Flow<List<AudioTrackStatEntity>> = localMediaDao.observeFavoriteAudio()
    fun observeContinueWatching(): Flow<List<VideoProgressEntity>> = localMediaDao.observeContinueWatching()
    fun observeAllVideoProgress(): Flow<List<VideoProgressEntity>> = localMediaDao.observeAllVideoProgress()
    fun observeMusicPlaylists(): Flow<List<UserMusicPlaylistEntity>> = localMediaDao.observeMusicPlaylists()
    fun observePlaylistTracks(playlistId: Long): Flow<List<UserMusicPlaylistTrackEntity>> = localMediaDao.observePlaylistTracks(playlistId)
    fun observePersistedFolders(): Flow<List<PersistedMediaFolderEntity>> = localMediaDao.observePersistedFolders()

    suspend fun scanAudioLibrary() = withContext(Dispatchers.IO) {
        _isScanningAudio.value = true
        try {
            val found = LinkedHashMap<String, AudioTrackItem>()

            // 1. Scoped MediaStore Audio query when user granted READ_MEDIA_AUDIO (or <=32 READ_EXTERNAL_STORAGE)
            if (hasAudioPermission()) {
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.ALBUM_ID,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.DATE_ADDED,
                    MediaStore.Audio.Media.SIZE,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Audio.Media.RELATIVE_PATH
                    } else {
                        MediaStore.Audio.Media.DISPLAY_NAME
                    }
                )
                val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 5000"
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    null,
                    "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                    val pathCol = cursor.getColumnIndex(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Audio.Media.RELATIVE_PATH
                        else MediaStore.Audio.Media.DISPLAY_NAME
                    )

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            id
                        ).toString()
                        val albumId = cursor.getLong(albumIdCol)
                        val artUri = ContentUris.withAppendedId(
                            "content://media/external/audio/albumart".toUri(),
                            albumId
                        ).toString()
                        val rawRel = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                        val folder = rawRel.trimEnd('/').substringAfterLast('/').ifBlank { "Device Audio" }

                        found[contentUri] = AudioTrackItem(
                            uri = contentUri,
                            title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Unknown Track",
                            artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown Artist",
                            album = cursor.getString(albumCol)?.takeIf { it.isNotBlank() } ?: "Singles",
                            folderName = folder,
                            durationMs = cursor.getLong(durCol).coerceAtLeast(0L),
                            artworkUri = artUri,
                            dateAddedSec = cursor.getLong(dateCol),
                            sizeBytes = cursor.getLong(sizeCol)
                        )
                    }
                }
            }

            // 2. Also include any persisted SAF audio URIs / folders (zero-permission fallback!)
            val stats = localMediaDao.getAudioStatsListSnapshot()
            for (stat in stats) {
                if (!found.containsKey(stat.mediaUri) && stat.mediaUri.startsWith("content://")) {
                    if (isUriReadable(stat.mediaUri.toUri())) {
                        extractAudioMetadata(stat.mediaUri.toUri(), "Picked Audio")?.let { item ->
                            found[item.uri] = item
                        }
                    }
                }
            }

            _audioTracks.value = found.values.toList()
        } finally {
            _isScanningAudio.value = false
        }
    }

    suspend fun importPickedAudioUris(uris: List<Uri>) = withContext(Dispatchers.IO) {
        val current = _audioTracks.value.associateBy { it.uri }.toMutableMap()
        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val item = extractAudioMetadata(uri, "Picked Audio") ?: continue
            current[item.uri] = item
            val existingStat = localMediaDao.getAudioStat(item.uri)
            if (existingStat == null) {
                localMediaDao.upsertAudioStat(
                    AudioTrackStatEntity(
                        mediaUri = item.uri,
                        title = item.title,
                        artist = item.artist,
                        album = item.album,
                        artworkUri = item.artworkUri
                    )
                )
            }
        }
        _audioTracks.value = current.values.toList()
    }

    suspend fun loadSavedVideos() = withContext(Dispatchers.IO) {
        _isScanningVideos.value = true
        try {
            val savedProgress = localMediaDao.getAllVideoProgressSnapshot()
            val list = ArrayList<VideoMediaItem>()
            for (entry in savedProgress) {
                val uri = entry.mediaUri.toUri()
                if (!isUriReadable(uri)) continue
                val existingThumb = File(thumbDir, "${sha256(entry.mediaUri)}.jpg").takeIf { it.exists() }?.absolutePath
                list.add(
                    VideoMediaItem(
                        uri = entry.mediaUri,
                        title = entry.title,
                        folderName = entry.folderName,
                        durationMs = entry.durationMs,
                        width = 1280,
                        height = 720,
                        thumbnailPath = existingThumb,
                        dateAddedMs = entry.updatedAt,
                        isPrivateVault = entry.isPrivateVault
                    )
                )
            }
            _videoItems.value = list
        } finally {
            _isScanningVideos.value = false
        }
    }

    suspend fun importPickedVideos(uris: List<Uri>, folderName: String = "Picked Videos") = withContext(Dispatchers.IO) {
        val current = _videoItems.value.associateBy { it.uri }.toMutableMap()
        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val item = extractVideoMetadata(uri, folderName) ?: continue
            current[item.uri] = item
            val existing = localMediaDao.getVideoProgress(item.uri)
            if (existing == null) {
                localMediaDao.upsertVideoProgress(
                    VideoProgressEntity(
                        mediaUri = item.uri,
                        title = item.title,
                        folderName = item.folderName,
                        durationMs = item.durationMs,
                        positionMs = 0L,
                        updatedAt = System.currentTimeMillis(),
                        isPrivateVault = false
                    )
                )
            }
        }
        _videoItems.value = current.values.sortedByDescending { it.dateAddedMs }
    }

    suspend fun toggleVideoVault(mediaUri: String, isPrivate: Boolean) = withContext(Dispatchers.IO) {
        val existing = localMediaDao.getVideoProgress(mediaUri) ?: return@withContext
        localMediaDao.upsertVideoProgress(existing.copy(isPrivateVault = isPrivate))
        _videoItems.value = _videoItems.value.map {
            if (it.uri == mediaUri) it.copy(isPrivateVault = isPrivate) else it
        }
    }

    suspend fun saveVideoProgress(uri: String, title: String, folder: String, positionMs: Long, durationMs: Long) =
        withContext(Dispatchers.IO) {
            val existing = localMediaDao.getVideoProgress(uri)
            val completed = durationMs > 0L && positionMs >= (durationMs * 0.95).toLong()
            localMediaDao.upsertVideoProgress(
                VideoProgressEntity(
                    mediaUri = uri,
                    title = existing?.title ?: title,
                    folderName = existing?.folderName ?: folder,
                    durationMs = maxOf(durationMs, existing?.durationMs ?: 0L),
                    positionMs = if (completed) 0L else positionMs.coerceAtLeast(0L),
                    updatedAt = System.currentTimeMillis(),
                    isPrivateVault = existing?.isPrivateVault ?: false
                )
            )
        }

    suspend fun recordAudioPlayed(track: AudioTrackItem) = withContext(Dispatchers.IO) {
        val existing = localMediaDao.getAudioStat(track.uri)
        localMediaDao.upsertAudioStat(
            AudioTrackStatEntity(
                mediaUri = track.uri,
                title = track.title,
                artist = track.artist,
                album = track.album,
                artworkUri = track.artworkUri,
                playCount = (existing?.playCount ?: 0) + 1,
                lastPlayedAt = System.currentTimeMillis(),
                isFavorite = existing?.isFavorite ?: false,
                lyricsUri = existing?.lyricsUri
            )
        )
    }

    suspend fun toggleAudioFavorite(track: AudioTrackItem) = withContext(Dispatchers.IO) {
        val existing = localMediaDao.getAudioStat(track.uri)
        localMediaDao.upsertAudioStat(
            AudioTrackStatEntity(
                mediaUri = track.uri,
                title = track.title,
                artist = track.artist,
                album = track.album,
                artworkUri = track.artworkUri,
                playCount = existing?.playCount ?: 0,
                lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                isFavorite = !(existing?.isFavorite ?: false),
                lyricsUri = existing?.lyricsUri
            )
        )
    }

    suspend fun attachLyricsFile(track: AudioTrackItem, lyricsUri: Uri): ParsedLyrics = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(lyricsUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val existing = localMediaDao.getAudioStat(track.uri)
        localMediaDao.upsertAudioStat(
            AudioTrackStatEntity(
                mediaUri = track.uri,
                title = track.title,
                artist = track.artist,
                album = track.album,
                artworkUri = track.artworkUri,
                playCount = existing?.playCount ?: 0,
                lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                isFavorite = existing?.isFavorite ?: false,
                lyricsUri = lyricsUri.toString()
            )
        )
        loadLyricsForTrack(track.uri)
    }

    suspend fun loadLyricsForTrack(mediaUri: String): ParsedLyrics = withContext(Dispatchers.IO) {
        val stat = localMediaDao.getAudioStat(mediaUri)
        val lrcUri = stat?.lyricsUri?.toUri()
        if (lrcUri != null) {
            val raw = runCatching {
                context.contentResolver.openInputStream(lrcUri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                return@withContext LrcParser.parse(raw)
            }
        }
        ParsedLyrics(emptyList(), isTimed = false)
    }

    suspend fun createPlaylist(name: String): Long = withContext(Dispatchers.IO) {
        localMediaDao.insertMusicPlaylist(
            UserMusicPlaylistEntity(name = name.trim(), createdAt = System.currentTimeMillis())
        )
    }

    suspend fun addTrackToPlaylist(playlistId: Long, mediaUri: String) = withContext(Dispatchers.IO) {
        localMediaDao.insertPlaylistTrack(
            UserMusicPlaylistTrackEntity(
                playlistId = playlistId,
                mediaUri = mediaUri,
                sortOrder = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
            )
        )
    }

    suspend fun clearImageAndThumbnailCache(): Long = withContext(Dispatchers.IO) {
        var bytesFreed = 0L
        thumbDir.listFiles()?.forEach { file ->
            bytesFreed += file.length()
            file.delete()
        }
        val coilCache = File(context.cacheDir, "image_cache")
        if (coilCache.exists()) {
            coilCache.walkBottomUp().forEach { f ->
                if (f.isFile) bytesFreed += f.length()
                f.delete()
            }
        }
        bytesFreed
    }

    suspend fun clearPlaybackHistoryOnly() = withContext(Dispatchers.IO) {
        localMediaDao.clearPublicVideoProgress()
        localMediaDao.clearAudioHistory()
    }

    fun isUriReadable(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    fun findDuplicateSuggestions(tracks: List<AudioTrackItem>): List<Pair<AudioTrackItem, AudioTrackItem>> {
        val seen = HashMap<String, AudioTrackItem>()
        val pairs = ArrayList<Pair<AudioTrackItem, AudioTrackItem>>()
        for (t in tracks) {
            val key = "${t.title.lowercase().trim()}|${t.artist.lowercase().trim()}"
            val prev = seen[key]
            if (prev != null && prev.uri != t.uri) {
                pairs.add(prev to t)
            } else {
                seen[key] = t
            }
        }
        return pairs
    }

    private fun extractAudioMetadata(uri: Uri, fallbackFolder: String): AudioTrackItem? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: queryDisplayName(uri)
                ?: "Audio Track"
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Unknown Artist"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: "Local Files"
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            AudioTrackItem(
                uri = uri.toString(),
                title = title,
                artist = artist,
                album = album,
                folderName = fallbackFolder,
                durationMs = dur,
                artworkUri = null,
                dateAddedSec = System.currentTimeMillis() / 1000L,
                sizeBytes = 0L
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractVideoMetadata(uri: Uri, folderName: String): VideoMediaItem? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: queryDisplayName(uri)
                ?: "Video"
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
            val thumbFile = File(thumbDir, "${sha256(uri.toString())}.jpg")
            if (!thumbFile.exists()) {
                val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    FileOutputStream(thumbFile).use { out ->
                        frame.compress(Bitmap.CompressFormat.JPEG, 80, out)
                    }
                    frame.recycle()
                }
            }
            VideoMediaItem(
                uri = uri.toString(),
                title = title,
                folderName = folderName,
                durationMs = dur,
                width = w,
                height = h,
                thumbnailPath = thumbFile.takeIf { it.exists() }?.absolutePath,
                dateAddedMs = System.currentTimeMillis()
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
                }
        }.getOrNull()
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

private suspend fun LocalMediaDao.getAudioStatsListSnapshot(): List<AudioTrackStatEntity> =
    observeAllAudioStats().firstOrNull() ?: emptyList()

private suspend fun LocalMediaDao.getAllVideoProgressSnapshot(): List<VideoProgressEntity> =
    observeAllVideoProgress().firstOrNull() ?: emptyList()
