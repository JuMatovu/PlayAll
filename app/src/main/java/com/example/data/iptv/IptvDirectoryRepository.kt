package com.example.data.iptv

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import com.example.data.local.ChannelCategoryCrossRef
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelWithStreams
import com.example.data.local.CountryOption
import com.example.data.local.DirectorySyncStateEntity
import com.example.data.local.FavoriteChannelEntity
import com.example.data.local.LiveTvDao
import com.example.data.local.UserPlaylistEntity
import com.example.data.local.WatchHistoryEntity
import com.example.data.local.XmltvProgramEntity
import com.example.data.local.XmltvSourceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.TimeUnit

sealed class SyncOutcome {
    data class Success(val channelCount: Int, val fromCacheNotModified: Boolean = false) : SyncOutcome()
    data class Error(val message: String) : SyncOutcome()
}

class IptvDirectoryRepository(
    private val context: Context,
    private val liveTvDao: LiveTvDao
) {
    companion object {
        const val BUILTIN_INDEX_URL = "https://iptv-org.github.io/iptv/index.m3u"
        const val CHANNELS_API_URL = "https://iptv-org.github.io/api/channels.json"
        const val CATEGORIES_API_URL = "https://iptv-org.github.io/api/categories.json"
        const val SOURCE_KEY_BUILTIN = "builtin"
        private const val REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1000L
        private const val MAX_PLAYLIST_BYTES = 16L * 1024L * 1024L
        private const val MIN_VALID_BUILTIN_CHANNELS = 50
    }

    private val syncMutex = Mutex()
    private val enrichedCategories = mutableSetOf<String>()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun observeChannels(
        countryCode: String,
        categoryId: String,
        searchQuery: String,
        preferredCountry: String
    ): Flow<List<ChannelWithStreams>> = liveTvDao.observeFilteredChannels(
        countryCode = countryCode,
        categoryId = categoryId,
        searchQuery = searchQuery,
        preferredCountry = preferredCountry
    )

    fun observeCountries(preferredCountry: String): Flow<List<CountryOption>> =
        liveTvDao.observeCountries(preferredCountry)

    fun observeSyncState(): Flow<DirectorySyncStateEntity?> =
        liveTvDao.observeSyncState(SOURCE_KEY_BUILTIN)

    fun observeFavorites(): Flow<List<FavoriteChannelEntity>> =
        liveTvDao.observeFavorites()

    fun observeFavoriteKeys(): Flow<List<String>> =
        liveTvDao.observeFavoriteKeys()

    fun observeWatchHistory(): Flow<List<WatchHistoryEntity>> =
        liveTvDao.observeWatchHistory()

    fun observeTotalChannelCount(): Flow<Int> =
        liveTvDao.observeTotalChannelCount()

    fun observeUserPlaylists(): Flow<List<UserPlaylistEntity>> =
        liveTvDao.observeUserPlaylists()

    fun observeXmltvSources(): Flow<List<XmltvSourceEntity>> =
        liveTvDao.observeXmltvSources()

    suspend fun searchChannels(query: String): List<ChannelWithStreams> {
        if (query.isBlank()) return emptyList()
        return liveTvDao.searchChannels(query.trim())
    }

    suspend fun toggleFavorite(channel: ChannelEntity) {
        if (liveTvDao.isFavorite(channel.channelKey)) {
            liveTvDao.removeFavorite(channel.channelKey)
        } else {
            liveTvDao.upsertFavorite(
                FavoriteChannelEntity(
                    channelKey = channel.channelKey,
                    addedAt = System.currentTimeMillis(),
                    channelNameSnapshot = channel.name,
                    logoSnapshot = channel.logoUrl,
                    countrySnapshot = channel.countryCode
                )
            )
        }
    }

    suspend fun removeFavoriteByKey(channelKey: String) {
        liveTvDao.removeFavorite(channelKey)
    }

    suspend fun recordWatchHistory(channel: ChannelEntity) {
        liveTvDao.upsertWatchHistory(
            WatchHistoryEntity(
                channelKey = channel.channelKey,
                channelName = channel.name,
                logoUrl = channel.logoUrl,
                countryCode = channel.countryCode,
                watchedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun getChannelByKey(channelKey: String): ChannelWithStreams? =
        liveTvDao.getChannelByKey(channelKey)

    suspend fun getNowAndNextPrograms(tvgId: String?): List<XmltvProgramEntity> {
        if (tvgId.isNullOrBlank()) return emptyList()
        val now = System.currentTimeMillis()
        val exact = liveTvDao.getCurrentAndNextPrograms(tvgId, now)
        if (exact.isNotEmpty()) return exact
        val base = tvgId.substringBefore("@")
        return if (base != tvgId) liveTvDao.getCurrentAndNextPrograms(base, now) else emptyList()
    }

    suspend fun refreshBuiltinIfNeeded(force: Boolean = false): SyncOutcome = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val existingCount = liveTvDao.countChannelsInNamespace(SOURCE_KEY_BUILTIN)
            val syncState = liveTvDao.getSyncState(SOURCE_KEY_BUILTIN)
            val now = System.currentTimeMillis()

            if (!force && existingCount >= MIN_VALID_BUILTIN_CHANNELS && syncState != null &&
                (now - syncState.lastSuccessAt) < REFRESH_INTERVAL_MS
            ) {
                return@withContext SyncOutcome.Success(existingCount, fromCacheNotModified = true)
            }

            try {
                val requestBuilder = Request.Builder()
                    .url(BUILTIN_INDEX_URL)
                    .header("User-Agent", "PlayAll-Android/1.0")
                if (!force && existingCount >= MIN_VALID_BUILTIN_CHANNELS) {
                    syncState?.etag?.let { requestBuilder.header("If-None-Match", it) }
                    syncState?.lastModified?.let { requestBuilder.header("If-Modified-Since", it) }
                }

                val response = httpClient.newCall(requestBuilder.build()).execute()
                response.use { resp ->
                    if (resp.code == 304 && existingCount >= MIN_VALID_BUILTIN_CHANNELS) {
                        liveTvDao.upsertSyncState(
                            DirectorySyncStateEntity(
                                sourceKey = SOURCE_KEY_BUILTIN,
                                lastSuccessAt = now,
                                etag = syncState?.etag,
                                lastModified = syncState?.lastModified,
                                channelCount = existingCount,
                                lastError = null
                            )
                        )
                        return@withContext SyncOutcome.Success(existingCount, fromCacheNotModified = true)
                    }

                    if (!resp.isSuccessful) {
                        val msg = "Directory request returned HTTP ${resp.code}"
                        recordSyncFailure(existingCount, syncState, msg)
                        return@withContext SyncOutcome.Error(msg)
                    }

                    val bodyText = readBoundedText(resp)
                    if (bodyText == null) {
                        val msg = "Directory response exceeded safety size limit"
                        recordSyncFailure(existingCount, syncState, msg)
                        return@withContext SyncOutcome.Error(msg)
                    }

                    // Enrich metadata opportunistically; failures do not block directory refresh
                    val categoryNames = fetchCategoriesMetadataSafe()
                    val channelMeta = fetchChannelsMetadataSafe()

                    val parsed = M3uParser.parse(
                        rawText = bodyText,
                        sourceNamespace = SOURCE_KEY_BUILTIN,
                        enrichmentByChannelId = channelMeta,
                        categoryNamesById = categoryNames
                    )

                    if (parsed.isHlsMediaPlaylist || parsed.isInvalidHtmlOrEmpty) {
                        val msg = "Received invalid or empty playlist snapshot; retained cached channels."
                        recordSyncFailure(existingCount, syncState, msg)
                        return@withContext SyncOutcome.Error(msg)
                    }

                    // Guard against suspiciously truncated responses overwriting a healthy catalog
                    if (parsed.channels.size < MIN_VALID_BUILTIN_CHANNELS && existingCount >= MIN_VALID_BUILTIN_CHANNELS) {
                        val msg = "Snapshot appeared truncated (${parsed.channels.size} stations); retained cached catalog."
                        recordSyncFailure(existingCount, syncState, msg)
                        return@withContext SyncOutcome.Error(msg)
                    }

                    liveTvDao.replaceNamespaceCatalog(
                        namespace = SOURCE_KEY_BUILTIN,
                        channels = parsed.channels,
                        streams = parsed.streams,
                        categories = parsed.categories,
                        crossRefs = parsed.crossRefs
                    )

                    liveTvDao.upsertSyncState(
                        DirectorySyncStateEntity(
                            sourceKey = SOURCE_KEY_BUILTIN,
                            lastSuccessAt = now,
                            etag = resp.header("ETag"),
                            lastModified = resp.header("Last-Modified"),
                            channelCount = parsed.channels.size,
                            lastError = null
                        )
                    )
                    enrichedCategories.clear()
                    SyncOutcome.Success(parsed.channels.size)
                }
            } catch (e: Exception) {
                val msg = "Unable to refresh directory (${e.javaClass.simpleName}). Cached stations remain usable."
                recordSyncFailure(existingCount, syncState, msg)
                SyncOutcome.Error(msg)
            }
        }
    }

    /**
     * On-demand category enrichment: fetches https://iptv-org.github.io/iptv/categories/{id}.m3u
     * only when the user visits an official category whose membership is sparse.
     */
    suspend fun enrichCategoryOnDemandIfNeeded(categoryId: String) {
        if (categoryId !in OfficialCategories.officialIds) return
        if (categoryId in enrichedCategories) return
        withContext(Dispatchers.IO) {
            val count = liveTvDao.countChannelsInCategory(categoryId)
            if (count >= 15) {
                enrichedCategories.add(categoryId)
                return@withContext
            }
            runCatching {
                val url = "https://iptv-org.github.io/iptv/categories/$categoryId.m3u"
                val req = Request.Builder().url(url).header("User-Agent", "PlayAll-Android/1.0").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val text = readBoundedText(resp) ?: return@use
                    val parsed = M3uParser.parse(text, sourceNamespace = SOURCE_KEY_BUILTIN)
                    val refsToAdd = ArrayList<ChannelCategoryCrossRef>()
                    for (ch in parsed.channels) {
                        if (!ch.tvgId.isNullOrBlank()) {
                            liveTvDao.findChannelKeysByTvgId(ch.tvgId).forEach { key ->
                                refsToAdd.add(ChannelCategoryCrossRef(key, categoryId))
                            }
                        }
                    }
                    for (st in parsed.streams) {
                        liveTvDao.findChannelKeysByStreamUrl(st.url).forEach { key ->
                            refsToAdd.add(ChannelCategoryCrossRef(key, categoryId))
                        }
                    }
                    if (refsToAdd.isNotEmpty()) {
                        liveTvDao.insertCategoryCrossRefs(refsToAdd.distinct())
                    }
                    enrichedCategories.add(categoryId)
                }
            }
        }
    }

    suspend fun importCustomPlaylistFromUrl(name: String, httpsUrl: String): SyncOutcome =
        withContext(Dispatchers.IO) {
            if (!httpsUrl.trim().startsWith("https://", ignoreCase = true)) {
                return@withContext SyncOutcome.Error("Only HTTPS playlist URLs are permitted.")
            }
            try {
                val req = Request.Builder().url(httpsUrl.trim()).header("User-Agent", "PlayAll-Android/1.0").build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext SyncOutcome.Error("Custom playlist fetch failed (HTTP ${resp.code}).")
                    }
                    val text = readBoundedText(resp)
                        ?: return@withContext SyncOutcome.Error("Custom playlist exceeded size limit.")
                    val id = "custom_${UUID.randomUUID().toString().take(8)}"
                    val parsed = M3uParser.parse(text, sourceNamespace = id)
                    if (parsed.isHlsMediaPlaylist || parsed.isInvalidHtmlOrEmpty) {
                        return@withContext SyncOutcome.Error("File was not a valid station M3U directory.")
                    }
                    liveTvDao.replaceNamespaceCatalog(
                        namespace = id,
                        channels = parsed.channels,
                        streams = parsed.streams,
                        categories = parsed.categories,
                        crossRefs = parsed.crossRefs
                    )
                    val hostLabel = runCatching { Uri.parse(httpsUrl.trim()).host ?: "HTTPS source" }.getOrDefault("HTTPS source")
                    liveTvDao.upsertUserPlaylist(
                        UserPlaylistEntity(
                            id = id,
                            name = name.ifBlank { hostLabel },
                            sourceType = "https",
                            sourceDisplayLabel = "https://$hostLabel/•••",
                            sourceUriOrUrl = httpsUrl.trim(),
                            lastSyncedAt = System.currentTimeMillis(),
                            channelCount = parsed.channels.size
                        )
                    )
                    SyncOutcome.Success(parsed.channels.size)
                }
            } catch (e: Exception) {
                SyncOutcome.Error("Could not load custom playlist (${e.javaClass.simpleName}).")
            }
        }

    suspend fun importCustomPlaylistFromUri(name: String, uri: Uri): SyncOutcome =
        withContext(Dispatchers.IO) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    val chars = CharArray(MAX_PLAYLIST_BYTES.toInt())
                    val read = reader.read(chars)
                    if (read <= 0) "" else String(chars, 0, read)
                } ?: return@withContext SyncOutcome.Error("Unable to open selected M3U file.")

                val id = "custom_${UUID.randomUUID().toString().take(8)}"
                val parsed = M3uParser.parse(text, sourceNamespace = id)
                if (parsed.isHlsMediaPlaylist || parsed.isInvalidHtmlOrEmpty) {
                    return@withContext SyncOutcome.Error("Selected file contained no valid station entries.")
                }
                liveTvDao.replaceNamespaceCatalog(
                    namespace = id,
                    channels = parsed.channels,
                    streams = parsed.streams,
                    categories = parsed.categories,
                    crossRefs = parsed.crossRefs
                )
                liveTvDao.upsertUserPlaylist(
                    UserPlaylistEntity(
                        id = id,
                        name = name.ifBlank { "Local M3U" },
                        sourceType = "file",
                        sourceDisplayLabel = "Local file",
                        sourceUriOrUrl = uri.toString(),
                        lastSyncedAt = System.currentTimeMillis(),
                        channelCount = parsed.channels.size
                    )
                )
                SyncOutcome.Success(parsed.channels.size)
            } catch (e: Exception) {
                SyncOutcome.Error("Failed to import M3U file (${e.javaClass.simpleName}).")
            }
        }

    suspend fun removeCustomPlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        liveTvDao.deleteCrossRefsByNamespace(playlistId)
        liveTvDao.deleteStreamsByNamespace(playlistId)
        liveTvDao.deleteChannelsByNamespace(playlistId)
        liveTvDao.deleteUserPlaylist(playlistId)
    }

    suspend fun importXmltvGuide(name: String, httpsUrl: String): SyncOutcome = withContext(Dispatchers.IO) {
        if (!httpsUrl.trim().startsWith("https://", ignoreCase = true)) {
            return@withContext SyncOutcome.Error("Only HTTPS XMLTV guide URLs are permitted.")
        }
        try {
            val req = Request.Builder().url(httpsUrl.trim()).header("User-Agent", "PlayAll-Android/1.0").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext SyncOutcome.Error("XMLTV guide request returned HTTP ${resp.code}.")
                }
                val xml = readBoundedText(resp)
                    ?: return@withContext SyncOutcome.Error("XMLTV guide exceeded size limit.")
                val id = "xmltv_${UUID.randomUUID().toString().take(8)}"
                val programs = XmltvParser.parse(xml, sourceId = id)
                if (programs.isEmpty()) {
                    return@withContext SyncOutcome.Error("No valid TV guide programs found in XMLTV file.")
                }
                val hostLabel = runCatching { Uri.parse(httpsUrl.trim()).host ?: "XMLTV Guide" }.getOrDefault("XMLTV Guide")
                liveTvDao.replaceXmltvPrograms(
                    source = XmltvSourceEntity(
                        id = id,
                        name = name.ifBlank { hostLabel },
                        sourceUrl = "https://$hostLabel/•••",
                        lastSyncedAt = System.currentTimeMillis(),
                        programCount = programs.size
                    ),
                    programs = programs
                )
                SyncOutcome.Success(programs.size)
            }
        } catch (e: Exception) {
            SyncOutcome.Error("Unable to load XMLTV guide (${e.javaClass.simpleName}).")
        }
    }

    suspend fun removeXmltvSource(sourceId: String) = withContext(Dispatchers.IO) {
        liveTvDao.deleteProgramsBySource(sourceId)
        liveTvDao.deleteXmltvSource(sourceId)
    }

    suspend fun clearWatchHistory() = withContext(Dispatchers.IO) {
        liveTvDao.clearWatchHistory()
    }

    suspend fun clearAllFavorites() = withContext(Dispatchers.IO) {
        liveTvDao.clearAllFavorites()
    }

    private suspend fun recordSyncFailure(
        existingCount: Int,
        syncState: DirectorySyncStateEntity?,
        message: String
    ) {
        liveTvDao.upsertSyncState(
            DirectorySyncStateEntity(
                sourceKey = SOURCE_KEY_BUILTIN,
                lastSuccessAt = syncState?.lastSuccessAt ?: 0L,
                etag = syncState?.etag,
                lastModified = syncState?.lastModified,
                channelCount = existingCount,
                lastError = message
            )
        )
    }

    private fun readBoundedText(resp: okhttp3.Response): String? {
        val body = resp.body ?: return null
        val contentLength = body.contentLength()
        if (contentLength > MAX_PLAYLIST_BYTES) return null
        val bytes = body.byteStream().use { input ->
            val buffer = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream()
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_PLAYLIST_BYTES) return null
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun fetchCategoriesMetadataSafe(): Map<String, String> {
        val result = OfficialCategories.ordered.toMap().toMutableMap()
        result["other"] = "Other"
        runCatching {
            val req = Request.Builder().url(CATEGORIES_API_URL).header("User-Agent", "PlayAll-Android/1.0").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val stream = resp.body?.byteStream() ?: return@use
                JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    reader.beginArray()
                    while (reader.hasNext()) {
                        var id = ""
                        var name = ""
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "id" -> id = reader.nextString()
                                "name" -> name = reader.nextString()
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        if (id.isNotBlank() && name.isNotBlank()) {
                            result[id.lowercase()] = name
                        }
                    }
                    reader.endArray()
                }
            }
        }
        return result
    }

    private fun fetchChannelsMetadataSafe(): Map<String, ChannelMetadataEnrichment> {
        val map = HashMap<String, ChannelMetadataEnrichment>()
        runCatching {
            val req = Request.Builder().url(CHANNELS_API_URL).header("User-Agent", "PlayAll-Android/1.0").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val stream = resp.body?.byteStream() ?: return@use
                JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    reader.beginArray()
                    while (reader.hasNext()) {
                        var id = ""
                        var name = ""
                        var country = ""
                        var isNsfw = false
                        val categories = ArrayList<String>()
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "id" -> id = reader.nextString()
                                "name" -> name = reader.nextString()
                                "country" -> country = if (reader.peek() == android.util.JsonToken.NULL) {
                                    reader.nextNull(); ""
                                } else reader.nextString()
                                "is_nsfw" -> isNsfw = reader.nextBoolean()
                                "categories" -> {
                                    reader.beginArray()
                                    while (reader.hasNext()) {
                                        categories.add(reader.nextString())
                                    }
                                    reader.endArray()
                                }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        if (id.isNotBlank()) {
                            map[id] = ChannelMetadataEnrichment(
                                channelId = id,
                                name = name,
                                country = country,
                                isNsfw = isNsfw,
                                categories = categories
                            )
                        }
                    }
                    reader.endArray()
                }
            }
        }
        return map
    }
}
