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
import android.provider.DocumentsContract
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
import java.util.concurrent.ConcurrentHashMap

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

    private val safAudioCache = ConcurrentHashMap<String, AudioTrackItem>()
    private val safVideoCache = ConcurrentHashMap<String, VideoMediaItem>()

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

    suspend fun scanAllAccessibleMedia() = withContext(Dispatchers.IO) {
        scanAudioLibrary()
        scanVideoLibrary()
    }

    suspend fun linkMediaFolder(treeUri: Uri, mediaKind: String): String = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val displayName = resolveTreeDisplayName(treeUri)
        localMediaDao.upsertPersistedFolder(
            PersistedMediaFolderEntity(
                treeUri = treeUri.toString(),
                displayName = displayName,
                mediaKind = mediaKind,
                addedAt = System.currentTimeMillis()
            )
        )
        when (mediaKind) {
            "AUDIO" -> scanAudioLibrary()
            "VIDEO" -> scanVideoLibrary()
            else -> scanAllAccessibleMedia()
        }
        displayName
    }

    suspend fun removeLinkedFolder(treeUri: String) = withContext(Dispatchers.IO) {
        localMediaDao.deletePersistedFolder(treeUri)
        scanAllAccessibleMedia()
    }

    suspend fun scanAudioLibrary() = withContext(Dispatchers.IO) {
        _isScanningAudio.value = true
        try {
            val found = LinkedHashMap<String, AudioTrackItem>()

            // 1. Scoped MediaStore Audio query when user granted READ_MEDIA_AUDIO (or <=32 READ_EXTERNAL_STORAGE)
            if (hasAudioPermission()) {
                val pathColName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Audio.Media.RELATIVE_PATH
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Audio.Media.DATA
                }
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.ALBUM_ID,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.DATE_ADDED,
                    MediaStore.Audio.Media.SIZE,
                    pathColName
                )
                val selection =
                    "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.MIME_TYPE} LIKE 'audio/%') " +
                        "AND (${MediaStore.Audio.Media.DURATION} IS NULL OR ${MediaStore.Audio.Media.DURATION} = 0 OR ${MediaStore.Audio.Media.DURATION} >= 2000)"
                runCatching {
                    context.contentResolver.query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        projection,
                        selection,
                        null,
                        "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
                    )?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                        val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                        val dispCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                        val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                        val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                        val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                        val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                        val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                        val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                        val pathCol = cursor.getColumnIndex(pathColName)

                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            val contentUri = ContentUris.withAppendedId(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                id
                            ).toString()
                            val albumId = cursor.getLong(albumIdCol)
                            val artUri = if (albumId > 0L) {
                                ContentUris.withAppendedId(
                                    "content://media/external/audio/albumart".toUri(),
                                    albumId
                                ).toString()
                            } else null
                            val rawPath = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                            val folder = resolveFolderFromPath(
                                rawPath = rawPath,
                                isRelativePath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
                                fallback = "Device Audio"
                            )
                            val rawTitle = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                                ?: if (dispCol >= 0) cursor.getString(dispCol)?.substringBeforeLast('.') else null

                            found[contentUri] = AudioTrackItem(
                                uri = contentUri,
                                title = rawTitle?.takeIf { it.isNotBlank() } ?: "Unknown Track",
                                artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Unknown Artist",
                                album = cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Singles",
                                folderName = folder,
                                durationMs = cursor.getLong(durCol).coerceAtLeast(0L),
                                artworkUri = artUri,
                                dateAddedSec = cursor.getLong(dateCol),
                                sizeBytes = cursor.getLong(sizeCol)
                            )
                        }
                    }
                }
            }

            // 2. Scan linked SAF audio folders recursively (works zero-permission & persists across restarts)
            val linkedAudioFolders = localMediaDao.getPersistedFoldersSnapshot()
                .filter { it.mediaKind == "AUDIO" || it.mediaKind == "ALL" }
            for (folder in linkedAudioFolders) {
                val treeUri = folder.treeUri.toUri()
                val scannedFiles = scanDocumentTreeFiles(
                    treeUri = treeUri,
                    rootFolderName = folder.displayName,
                    matchVideo = false
                )
                for (doc in scannedFiles) {
                    val uriStr = doc.uri.toString()
                    if (found.containsKey(uriStr)) continue
                    val cached = safAudioCache[uriStr]
                    val resolved = cached ?: extractAudioMetadata(
                        uri = doc.uri,
                        fallbackFolder = doc.folderName,
                        fallbackTitle = doc.displayName.substringBeforeLast('.'),
                        sizeBytes = doc.sizeBytes
                    )?.also { safAudioCache[uriStr] = it }
                    if (resolved != null) {
                        found[uriStr] = resolved
                    }
                }
            }

            // 3. Also include any individually picked SAF audio URIs persisted in stats
            val stats = localMediaDao.getAudioStatsListSnapshot()
            for (stat in stats) {
                if (!found.containsKey(stat.mediaUri) && stat.mediaUri.startsWith("content://")) {
                    val cached = safAudioCache[stat.mediaUri]
                    if (cached != null) {
                        found[stat.mediaUri] = cached
                    } else if (isUriReadable(stat.mediaUri.toUri())) {
                        extractAudioMetadata(stat.mediaUri.toUri(), "Picked Audio")?.let { item ->
                            safAudioCache[item.uri] = item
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
            safAudioCache[item.uri] = item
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

    suspend fun loadSavedVideos() = scanVideoLibrary()

    suspend fun scanVideoLibrary() = withContext(Dispatchers.IO) {
        _isScanningVideos.value = true
        try {
            val savedProgressList = localMediaDao.getAllVideoProgressSnapshot()
            val savedByUri = savedProgressList.associateBy { it.mediaUri }
            val found = LinkedHashMap<String, VideoMediaItem>()

            // 1. Automatically discover MediaStore videos accessible to the app
            // (On API <= 32 with storage permission this returns all device videos;
            // on API 33+ it returns app-visible MediaStore videos without requesting READ_MEDIA_VIDEO)
            runCatching {
                val pathColName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Video.Media.RELATIVE_PATH
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Video.Media.DATA
                }
                val projection = arrayOf(
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.TITLE,
                    MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.DURATION,
                    MediaStore.Video.Media.WIDTH,
                    MediaStore.Video.Media.HEIGHT,
                    MediaStore.Video.Media.DATE_ADDED,
                    pathColName
                )
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${MediaStore.Video.Media.DATE_ADDED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                    val dispCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                    val heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val pathCol = cursor.getColumnIndex(pathColName)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            id
                        ).toString()
                        val rawPath = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                        val folder = resolveFolderFromPath(
                            rawPath = rawPath,
                            isRelativePath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
                            fallback = "Device Videos"
                        )
                        val rawTitle = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                            ?: if (dispCol >= 0) cursor.getString(dispCol)?.substringBeforeLast('.') else null
                        val saved = savedByUri[contentUri]
                        val thumbPath = getOrEnsureVideoThumbPath(contentUri, generateIfMissing = false)
                        found[contentUri] = VideoMediaItem(
                            uri = contentUri,
                            title = saved?.title ?: rawTitle?.takeIf { it.isNotBlank() } ?: "Video",
                            folderName = folder,
                            durationMs = maxOf(cursor.getLong(durCol).coerceAtLeast(0L), saved?.durationMs ?: 0L),
                            width = if (widthCol >= 0) cursor.getInt(widthCol).takeIf { it > 0 } ?: 1280 else 1280,
                            height = if (heightCol >= 0) cursor.getInt(heightCol).takeIf { it > 0 } ?: 720 else 720,
                            thumbnailPath = thumbPath,
                            dateAddedMs = cursor.getLong(dateCol) * 1000L,
                            isPrivateVault = saved?.isPrivateVault ?: false
                        )
                    }
                }
            }

            // 2. Recursively scan all linked SAF video folders (e.g., Movies, Download, DCIM)
            val linkedVideoFolders = localMediaDao.getPersistedFoldersSnapshot()
                .filter { it.mediaKind == "VIDEO" || it.mediaKind == "ALL" }
            for (folder in linkedVideoFolders) {
                val scannedFiles = scanDocumentTreeFiles(
                    treeUri = folder.treeUri.toUri(),
                    rootFolderName = folder.displayName,
                    matchVideo = true
                )
                for (doc in scannedFiles) {
                    val uriStr = doc.uri.toString()
                    if (found.containsKey(uriStr)) continue
                    val saved = savedByUri[uriStr]
                    val cached = safVideoCache[uriStr]
                    val item = (cached ?: extractVideoMetadata(
                        uri = doc.uri,
                        folderName = doc.folderName,
                        fallbackTitle = doc.displayName.substringBeforeLast('.'),
                        generateThumb = false
                    )?.also { safVideoCache[uriStr] = it }) ?: continue
                    found[uriStr] = item.copy(
                        isPrivateVault = saved?.isPrivateVault ?: item.isPrivateVault
                    )
                }
            }

            // 3. Merge saved Photo Picker / document imports & private vault videos
            for (entry in savedProgressList) {
                if (found.containsKey(entry.mediaUri)) continue
                val uri = entry.mediaUri.toUri()
                if (!isUriReadable(uri)) continue
                val existingThumb = File(thumbDir, "${sha256(entry.mediaUri)}.jpg").takeIf { it.exists() }?.absolutePath
                found[entry.mediaUri] = VideoMediaItem(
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
            }

            val ordered = found.values.sortedByDescending { it.dateAddedMs }
            _videoItems.value = ordered

            // Lazily generate a handful of missing thumbnails in background without delaying library render
            var generatedCount = 0
            val withThumbs = ordered.map { item ->
                if (item.thumbnailPath == null && generatedCount < 12) {
                    generatedCount++
                    val path = getOrEnsureVideoThumbPath(item.uri, generateIfMissing = true)
                    if (path != null) item.copy(thumbnailPath = path) else item
                } else item
            }
            _videoItems.value = withThumbs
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
        val currentItem = _videoItems.value.firstOrNull { it.uri == mediaUri }
        val existing = localMediaDao.getVideoProgress(mediaUri)
        if (existing != null) {
            localMediaDao.upsertVideoProgress(existing.copy(isPrivateVault = isPrivate))
        } else if (currentItem != null) {
            localMediaDao.upsertVideoProgress(
                VideoProgressEntity(
                    mediaUri = currentItem.uri,
                    title = currentItem.title,
                    folderName = currentItem.folderName,
                    durationMs = currentItem.durationMs,
                    positionMs = 0L,
                    updatedAt = System.currentTimeMillis(),
                    isPrivateVault = isPrivate
                )
            )
        }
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

    private fun extractAudioMetadata(
        uri: Uri,
        fallbackFolder: String,
        fallbackTitle: String? = null,
        sizeBytes: Long = 0L
    ): AudioTrackItem? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: fallbackTitle?.takeIf { it.isNotBlank() }
                ?: queryDisplayName(uri)
                ?: "Audio Track"
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() } ?: fallbackFolder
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
                sizeBytes = sizeBytes
            )
        } catch (_: Exception) {
            fallbackTitle?.takeIf { it.isNotBlank() }?.let { safeTitle ->
                AudioTrackItem(
                    uri = uri.toString(),
                    title = safeTitle,
                    artist = "Unknown Artist",
                    album = fallbackFolder,
                    folderName = fallbackFolder,
                    durationMs = 0L,
                    artworkUri = null,
                    dateAddedSec = System.currentTimeMillis() / 1000L,
                    sizeBytes = sizeBytes
                )
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractVideoMetadata(
        uri: Uri,
        folderName: String,
        fallbackTitle: String? = null,
        generateThumb: Boolean = true
    ): VideoMediaItem? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: fallbackTitle?.takeIf { it.isNotBlank() }
                ?: queryDisplayName(uri)
                ?: "Video"
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                ?: 1280
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                ?: 720
            val thumbFile = File(thumbDir, "${sha256(uri.toString())}.jpg")
            if (generateThumb && !thumbFile.exists()) {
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
            fallbackTitle?.takeIf { it.isNotBlank() }?.let { safeTitle ->
                VideoMediaItem(
                    uri = uri.toString(),
                    title = safeTitle,
                    folderName = folderName,
                    durationMs = 0L,
                    width = 1280,
                    height = 720,
                    thumbnailPath = null,
                    dateAddedMs = System.currentTimeMillis()
                )
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun getOrEnsureVideoThumbPath(mediaUri: String, generateIfMissing: Boolean): String? {
        val thumbFile = File(thumbDir, "${sha256(mediaUri)}.jpg")
        if (thumbFile.exists()) return thumbFile.absolutePath
        if (!generateIfMissing) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, mediaUri.toUri())
            val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (frame != null) {
                FileOutputStream(thumbFile).use { out ->
                    frame.compress(Bitmap.CompressFormat.JPEG, 80, out)
                }
                frame.recycle()
            }
            thumbFile.takeIf { it.exists() }?.absolutePath
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private data class ScannedTreeDoc(
        val uri: Uri,
        val displayName: String,
        val folderName: String,
        val sizeBytes: Long
    )

    private fun resolveTreeDisplayName(treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val fromDoc = runCatching {
            if (docId != null) {
                val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                context.contentResolver.query(
                    rootDocUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            } else null
        }.getOrNull()
        return fromDoc?.takeIf { it.isNotBlank() }
            ?: docId?.substringAfter(':')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "Linked Folder"
    }

    private fun scanDocumentTreeFiles(
        treeUri: Uri,
        rootFolderName: String,
        matchVideo: Boolean
    ): List<ScannedTreeDoc> {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
        val results = ArrayList<ScannedTreeDoc>()

        fun walk(parentDocId: String, folderLabel: String, depth: Int) {
            if (depth > 6 || results.size >= 1500) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                    while (cursor.moveToNext()) {
                        val childId = cursor.getString(idCol) ?: continue
                        val name = cursor.getString(nameCol) ?: continue
                        val mime = cursor.getString(mimeCol).orEmpty()
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walk(childId, name, depth + 1)
                        } else if (isMatchingMediaFile(mime, name, matchVideo)) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                            results.add(
                                ScannedTreeDoc(
                                    uri = docUri,
                                    displayName = name,
                                    folderName = folderLabel,
                                    sizeBytes = size
                                )
                            )
                        }
                    }
                }
            }
        }

        walk(rootDocId, rootFolderName, 0)
        return results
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

internal fun resolveFolderFromPath(rawPath: String, isRelativePath: Boolean, fallback: String): String {
    if (rawPath.isBlank()) return fallback
    return if (isRelativePath) {
        rawPath.trimEnd('/').substringAfterLast('/').ifBlank { fallback }
    } else {
        File(rawPath).parentFile?.name?.takeIf { it.isNotBlank() } ?: fallback
    }
}

internal fun isMatchingMediaFile(mimeType: String, fileName: String, isVideo: Boolean): Boolean {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return if (isVideo) {
        mimeType.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts")
    } else {
        mimeType.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma")
    }
}

private suspend fun LocalMediaDao.getAudioStatsListSnapshot(): List<AudioTrackStatEntity> =
    observeAllAudioStats().firstOrNull() ?: emptyList()

private suspend fun LocalMediaDao.getAllVideoProgressSnapshot(): List<VideoProgressEntity> =
    observeAllVideoProgress().firstOrNull() ?: emptyList()

private suspend fun LocalMediaDao.getPersistedFoldersSnapshot(): List<PersistedMediaFolderEntity> =
    observePersistedFolders().firstOrNull() ?: emptyList()
