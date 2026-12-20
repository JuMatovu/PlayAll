package com.example.data.iptv

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import com.example.data.local.ChannelCategoryCrossRef
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelWithStreams
import com.example.data.local.CountryOption
import com.example.data.local.DirectorySyncStateEntity
import com.example.data.local.FavoriteChannelEntity
import com.example.data.local.IptvSourceConfigEntity
import com.example.data.local.LiveTvDao
import com.example.data.local.StreamEndpointMetricEntity
import com.example.data.local.StreamSourceEntity
import com.example.data.local.UserPlaylistEntity
import com.example.data.local.WatchHistoryEntity
import com.example.data.local.XmltvProgramEntity
import com.example.data.local.XmltvProgramReminderEntity
import com.example.data.local.XmltvSourceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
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

data class BuiltinSourceSpec(
    val sourceId: String,
    val displayName: String,
    val playlistUrl: String,
    val refreshIntervalHours: Int,
    val minValidThreshold: Int
)

class IptvDirectoryRepository(
    private val context: Context,
    private val liveTvDao: LiveTvDao,
    private val httpClient: OkHttpClient = defaultIptvHttpClient(),
    private val iptvApiBaseUrl: String = "https://iptv-org.github.io/api"
) {
    companion object {
        private const val TAG = "IptvDirectoryRepo"
        const val BUILTIN_INDEX_URL = "https://iptv-org.github.io/iptv/index.m3u"
        const val SOURCE_KEY_BUILTIN = "builtin"
        const val SOURCE_KEY_ROMAXA55 = "romaxa55"
        const val SOURCE_KEY_FREETV = "freetv"
        const val SOURCE_KEY_SHOVO = "shovo"

        private const val MAX_PLAYLIST_BYTES = 16L * 1024L * 1024L

        val DEFAULT_SOURCES = listOf(
            BuiltinSourceSpec(
                sourceId = SOURCE_KEY_BUILTIN,
                displayName = "IPTV-org Public Directory",
                playlistUrl = BUILTIN_INDEX_URL,
                refreshIntervalHours = 24,
                minValidThreshold = 50
            ),
            BuiltinSourceSpec(
                sourceId = SOURCE_KEY_ROMAXA55,
                displayName = "Romaxa55 World IPTV",
                playlistUrl = "https://romaxa55.github.io/world_ip_tv/output/index.m3u",
                refreshIntervalHours = 6,
                minValidThreshold = 20
            ),
            BuiltinSourceSpec(
                sourceId = SOURCE_KEY_FREETV,
                displayName = "Free-TV Curated",
                playlistUrl = "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8",
                refreshIntervalHours = 24,
                minValidThreshold = 15
            ),
            BuiltinSourceSpec(
                sourceId = SOURCE_KEY_SHOVO,
                displayName = "Shovo World IPTV",
                playlistUrl = "https://shovo127.github.io/IPTV-By-Shovo/index.m3u",
                refreshIntervalHours = 12,
                minValidThreshold = 20
            )
        )

        fun defaultIptvHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val syncMutex = Mutex()
    private val enrichedCategories = mutableSetOf<String>()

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

    fun observeSourceConfigs(): Flow<List<IptvSourceConfigEntity>> =
        liveTvDao.observeIptvSourceConfigs()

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

    fun observeXmltvReminders(): Flow<List<XmltvProgramReminderEntity>> =
        liveTvDao.observeXmltvReminders()

    suspend fun ensureDefaultSourcesSeeded() {
        liveTvDao.insertIptvSourceConfigsIfAbsent(
            DEFAULT_SOURCES.map {
                IptvSourceConfigEntity(
                    sourceId = it.sourceId,
                    displayName = it.displayName,
                    playlistUrl = it.playlistUrl,
                    isEnabled = true,
                    refreshIntervalHours = it.refreshIntervalHours
                )
            }
        )
    }

    suspend fun setSourceEnabled(sourceId: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        ensureDefaultSourcesSeeded()
        val cfg = liveTvDao.getIptvSourceConfig(sourceId) ?: return@withContext
        liveTvDao.upsertIptvSourceConfig(cfg.copy(isEnabled = enabled))
        if (!enabled) {
            liveTvDao.deleteCrossRefsByNamespace(sourceId)
            liveTvDao.deleteStreamsByNamespace(sourceId)
            liveTvDao.deleteChannelsByNamespace(sourceId)
        } else {
            refreshSingleSourceInternal(cfg.copy(isEnabled = true), force = true, categoryNames = OfficialCategories.ordered.toMap(), channelMeta = emptyMap())
        }
    }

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
                    countrySnapshot = channel.countryCode,
                    canonicalStationId = channel.canonicalStationId.ifBlank { null },
                    sourceNamespace = channel.sourceNamespace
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
                watchedAt = System.currentTimeMillis(),
                canonicalStationId = channel.canonicalStationId.ifBlank { null },
                sourceNamespace = channel.sourceNamespace
            )
        )
    }

    suspend fun getChannelByKey(channelKey: String): ChannelWithStreams? =
        liveTvDao.getChannelByKey(channelKey)

    /**
     * Collects stream endpoints from the selected channel AND canonical sibling stations
     * across enabled IPTV repositories, then orders them via StreamEndpointRanker.
     */
    suspend fun getRankedEndpointsForChannel(channelWithStreams: ChannelWithStreams): List<RankedStreamEndpoint> =
        withContext(Dispatchers.IO) {
            val ch = channelWithStreams.channel
            val allStreams = ArrayList(channelWithStreams.streams)
            if (ch.canonicalStationId.isNotBlank()) {
                val siblings = liveTvDao.getChannelsByCanonicalId(ch.canonicalStationId)
                siblings.forEach { sib ->
                    if (sib.channel.channelKey != ch.channelKey) {
                        allStreams.addAll(sib.streams)
                    }
                }
            }
            val metrics = liveTvDao.getEndpointMetrics(ch.channelKey, ch.canonicalStationId)
                .associateBy { it.sourceUrlHash }
            StreamEndpointRanker.rankEndpoints(allStreams, metrics)
        }

    suspend fun recordEndpointOutcome(
        channel: ChannelEntity,
        stream: StreamSourceEntity,
        succeeded: Boolean,
        startupMs: Long = 0L,
        bufferEventsDelta: Int = 0,
        bitrateKbps: Int = 0
    ) = withContext(Dispatchers.IO) {
        val hash = StreamEndpointRanker.urlHash(stream.url)
        val existing = liveTvDao.getEndpointMetricByHash(hash)
        val now = System.currentTimeMillis()
        val prevSuccess = existing?.successCount ?: 0
        val prevFail = existing?.failureCount ?: 0
        val newSuccess = if (succeeded) prevSuccess + 1 else prevSuccess
        val newFail = if (succeeded) prevFail else prevFail + 1
        val newAvgStartup = if (succeeded && startupMs > 0L) {
            if ((existing?.avgStartupMs ?: 0L) <= 0L) startupMs
            else ((existing!!.avgStartupMs * 3L) + startupMs) / 4L
        } else existing?.avgStartupMs ?: 0L
        val stabilityDelta = if (succeeded && bufferEventsDelta == 0) 0.05f else if (!succeeded) -0.15f else -0.05f
        val newStability = ((existing?.stabilityScore ?: 0.8f) + stabilityDelta).coerceIn(0.05f, 1.0f)

        liveTvDao.upsertEndpointMetric(
            StreamEndpointMetricEntity(
                sourceUrlHash = hash,
                channelKey = channel.channelKey,
                canonicalStationId = channel.canonicalStationId,
                url = stream.url,
                successCount = newSuccess,
                failureCount = newFail,
                totalBufferEvents = (existing?.totalBufferEvents ?: 0) + bufferEventsDelta,
                avgStartupMs = newAvgStartup,
                stabilityScore = newStability,
                measuredBitrateKbps = bitrateKbps.takeIf { it > 0 } ?: (existing?.measuredBitrateKbps ?: 0),
                lastSuccessAt = if (succeeded) now else (existing?.lastSuccessAt ?: 0L),
                lastFailureAt = if (!succeeded) now else (existing?.lastFailureAt ?: 0L),
                isUserPreferred = existing?.isUserPreferred ?: false
            )
        )
    }

    suspend fun rememberPreferredEndpoint(channel: ChannelEntity, stream: StreamSourceEntity, remember: Boolean) =
        withContext(Dispatchers.IO) {
            liveTvDao.clearPreferredEndpointForChannel(channel.channelKey)
            if (remember) {
                val hash = StreamEndpointRanker.urlHash(stream.url)
                val existing = liveTvDao.getEndpointMetricByHash(hash)
                liveTvDao.upsertEndpointMetric(
                    (existing ?: StreamEndpointMetricEntity(
                        sourceUrlHash = hash,
                        channelKey = channel.channelKey,
                        canonicalStationId = channel.canonicalStationId,
                        url = stream.url
                    )).copy(isUserPreferred = true)
                )
            }
        }

    suspend fun getNowAndNextPrograms(tvgId: String?): List<XmltvProgramEntity> {
        if (tvgId.isNullOrBlank()) return emptyList()
        val now = System.currentTimeMillis()
        val exact = liveTvDao.getCurrentAndNextPrograms(tvgId, now)
        if (exact.isNotEmpty()) return exact
        val base = tvgId.substringBefore("@")
        return if (base != tvgId) liveTvDao.getCurrentAndNextPrograms(base, now) else emptyList()
    }

    suspend fun getProgramsForRange(rangeStartMs: Long, rangeEndMs: Long): List<XmltvProgramEntity> =
        withContext(Dispatchers.IO) { liveTvDao.getAllProgramsInRange(rangeStartMs, rangeEndMs) }

    suspend fun getTopGuideChannels(limit: Int = 80): List<ChannelWithStreams> =
        withContext(Dispatchers.IO) { liveTvDao.getTopChannels(limit) }

    suspend fun toggleProgramReminder(program: XmltvProgramEntity, channelName: String): Boolean =
        withContext(Dispatchers.IO) {
            val key = "${program.channelId}|${program.startEpochMs}"
            val existing = liveTvDao.getAllProgramsInRange(program.startEpochMs, program.endEpochMs)
            val alreadySet = XmltvProgramReminderScheduler.isScheduled(context, key)
            if (alreadySet) {
                XmltvProgramReminderScheduler.cancel(context, key)
                liveTvDao.removeXmltvReminder(key)
                false
            } else {
                val notifyAt = XmltvProgramReminderScheduler.schedule(
                    context = context,
                    key = key,
                    title = program.title,
                    channelName = channelName,
                    startEpochMs = program.startEpochMs
                )
                liveTvDao.upsertXmltvReminder(
                    XmltvProgramReminderEntity(
                        programReminderKey = key,
                        channelId = program.channelId,
                        channelName = channelName,
                        title = program.title,
                        startEpochMs = program.startEpochMs,
                        notifyAtEpochMs = notifyAt
                    )
                )
                true
            }
        }

    suspend fun refreshBuiltinIfNeeded(force: Boolean = false): SyncOutcome = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            ensureDefaultSourcesSeeded()
            val configs = liveTvDao.getIptvSourceConfigs().filter { it.isEnabled }
            if (configs.isEmpty()) return@withContext SyncOutcome.Success(0, fromCacheNotModified = true)

            val now = System.currentTimeMillis()
            val anyDue = force || configs.any { cfg ->
                val intervalMs = cfg.refreshIntervalHours * 3600_000L
                cfg.lastGoodCount == 0 || (now - cfg.lastSuccessAt) >= intervalMs
            }

            if (!anyDue) {
                val total = liveTvDao.getTopChannels(1).let { liveTvDao.countChannelsInNamespace(SOURCE_KEY_BUILTIN) }
                return@withContext SyncOutcome.Success(total.coerceAtLeast(configs.sumOf { it.lastGoodCount }), fromCacheNotModified = true)
            }

            // Enrich metadata once per multi-source sync cycle; failures never block playlists
            val categoryNames = fetchCategoriesMetadataSafe()
            val channelMeta = fetchFullIptvOrgEnrichmentSafe()

            // Run primary builtin first so cross-source dedupe prefers iptv-org primary entries
            val builtinCfg = configs.firstOrNull { it.sourceId == SOURCE_KEY_BUILTIN }
            var totalChannels = 0
            var anySuccess = false
            val errors = ArrayList<String>()

            if (builtinCfg != null) {
                when (val r = refreshSingleSourceInternal(builtinCfg, force, categoryNames, channelMeta)) {
                    is SyncOutcome.Success -> {
                        anySuccess = true
                        totalChannels += r.channelCount
                    }
                    is SyncOutcome.Error -> errors.add("${builtinCfg.displayName}: ${r.message}")
                }
            }

            // Refresh secondary sources concurrently bounded by Semaphore(2)
            val secondary = configs.filter { it.sourceId != SOURCE_KEY_BUILTIN }
            val sem = Semaphore(2)
            coroutineScope {
                secondary.map { cfg ->
                    async {
                        sem.withPermit {
                            refreshSingleSourceInternal(cfg, force, categoryNames, channelMeta)
                        }
                    }
                }.awaitAll().forEachIndexed { idx, res ->
                    when (res) {
                        is SyncOutcome.Success -> {
                            anySuccess = true
                            totalChannels += res.channelCount
                        }
                        is SyncOutcome.Error -> {
                            errors.add("${secondary[idx].displayName}: ${res.message}")
                        }
                    }
                }
            }

            if (anySuccess) {
                SyncOutcome.Success(totalChannels)
            } else {
                SyncOutcome.Error(errors.firstOrNull() ?: "Unable to refresh station directories.")
            }
        }
    }

    suspend fun refreshSourceById(sourceId: String): SyncOutcome = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            ensureDefaultSourcesSeeded()
            val cfg = liveTvDao.getIptvSourceConfig(sourceId)
                ?: return@withContext SyncOutcome.Error("Unknown IPTV source $sourceId")
            val categoryNames = fetchCategoriesMetadataSafe()
            val channelMeta = if (sourceId == SOURCE_KEY_BUILTIN) fetchFullIptvOrgEnrichmentSafe() else emptyMap()
            refreshSingleSourceInternal(cfg, force = true, categoryNames = categoryNames, channelMeta = channelMeta)
        }
    }

    private suspend fun refreshSingleSourceInternal(
        cfg: IptvSourceConfigEntity,
        force: Boolean,
        categoryNames: Map<String, String>,
        channelMeta: Map<String, ChannelMetadataEnrichment>
    ): SyncOutcome {
        val now = System.currentTimeMillis()
        val existingCount = liveTvDao.countChannelsInNamespace(cfg.sourceId)
        val intervalMs = cfg.refreshIntervalHours * 3600_000L
        val spec = DEFAULT_SOURCES.firstOrNull { it.sourceId == cfg.sourceId }
        val minThreshold = spec?.minValidThreshold ?: 10

        if (!force && existingCount >= minThreshold && (now - cfg.lastSuccessAt) < intervalMs) {
            return SyncOutcome.Success(existingCount, fromCacheNotModified = true)
        }

        try {
            val reqBuilder = Request.Builder()
                .url(cfg.playlistUrl)
                .header("User-Agent", "PlayAll-Android/1.0")
            if (!force && existingCount >= minThreshold) {
                cfg.etag?.let { reqBuilder.header("If-None-Match", it) }
                cfg.lastModified?.let { reqBuilder.header("If-Modified-Since", it) }
            }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 304 && existingCount >= minThreshold) {
                    liveTvDao.upsertIptvSourceConfig(
                        cfg.copy(lastAttemptAt = now, lastSuccessAt = now, lastGoodCount = existingCount, lastError = null)
                    )
                    if (cfg.sourceId == SOURCE_KEY_BUILTIN) {
                        liveTvDao.upsertSyncState(
                            DirectorySyncStateEntity(SOURCE_KEY_BUILTIN, now, cfg.etag, cfg.lastModified, existingCount, null)
                        )
                    }
                    return SyncOutcome.Success(existingCount, fromCacheNotModified = true)
                }

                if (!resp.isSuccessful) {
                    val msg = "HTTP ${resp.code}"
                    recordSourceFailure(cfg, existingCount, now, msg)
                    return SyncOutcome.Error(msg)
                }

                val bodyText = readBoundedText(resp)
                if (bodyText == null) {
                    val msg = "Response exceeded safety size limit"
                    recordSourceFailure(cfg, existingCount, now, msg)
                    return SyncOutcome.Error(msg)
                }

                val otherUrls = liveTvDao.getAllStreamUrlsExcludingNamespace(cfg.sourceId)
                    .map { M3uParser.normalizeStreamUrl(it) }
                    .toSet()

                // Atomic staging parse before mutating DB
                val parsed = M3uParser.parse(
                    rawText = bodyText,
                    sourceNamespace = cfg.sourceId,
                    sourceLabel = cfg.displayName,
                    enrichmentByChannelId = channelMeta,
                    categoryNamesById = categoryNames,
                    existingUrlsToSkip = if (cfg.sourceId == SOURCE_KEY_BUILTIN) emptySet() else otherUrls
                )

                if (parsed.isHlsMediaPlaylist || parsed.isInvalidHtmlOrEmpty) {
                    val msg = "Invalid or HTML payload; kept existing cache"
                    recordSourceFailure(cfg, existingCount, now, msg)
                    return SyncOutcome.Error(msg)
                }

                if (parsed.channels.size < minThreshold && existingCount >= minThreshold) {
                    val msg = "Truncated snapshot (${parsed.channels.size} stations); kept existing cache"
                    recordSourceFailure(cfg, existingCount, now, msg)
                    return SyncOutcome.Error(msg)
                }

                liveTvDao.replaceNamespaceCatalog(
                    namespace = cfg.sourceId,
                    channels = parsed.channels,
                    streams = parsed.streams,
                    categories = parsed.categories,
                    crossRefs = parsed.crossRefs
                )

                val newEtag = resp.header("ETag")
                val newLastMod = resp.header("Last-Modified")
                liveTvDao.upsertIptvSourceConfig(
                    cfg.copy(
                        lastAttemptAt = now,
                        lastSuccessAt = now,
                        lastGoodCount = parsed.channels.size,
                        etag = newEtag,
                        lastModified = newLastMod,
                        lastError = null
                    )
                )
                if (cfg.sourceId == SOURCE_KEY_BUILTIN) {
                    liveTvDao.upsertSyncState(
                        DirectorySyncStateEntity(SOURCE_KEY_BUILTIN, now, newEtag, newLastMod, parsed.channels.size, null)
                    )
                    enrichedCategories.clear()
                }
                return SyncOutcome.Success(parsed.channels.size)
            }
        } catch (e: Exception) {
            val msg = "Network error (${e.javaClass.simpleName})"
            Log.w(TAG, "Source ${cfg.sourceId} failed: ${e.message}")
            recordSourceFailure(cfg, existingCount, now, msg)
            return SyncOutcome.Error(msg)
        }
    }

    private suspend fun recordSourceFailure(
        cfg: IptvSourceConfigEntity,
        existingCount: Int,
        now: Long,
        msg: String
    ) {
        liveTvDao.upsertIptvSourceConfig(
            cfg.copy(lastAttemptAt = now, lastGoodCount = existingCount, lastError = msg)
        )
        if (cfg.sourceId == SOURCE_KEY_BUILTIN) {
            liveTvDao.upsertSyncState(
                DirectorySyncStateEntity(SOURCE_KEY_BUILTIN, cfg.lastSuccessAt, cfg.etag, cfg.lastModified, existingCount, msg)
            )
        }
    }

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
                    val parsed = M3uParser.parse(text, sourceNamespace = id, sourceLabel = name.ifBlank { "Custom" })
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
                val parsed = M3uParser.parse(text, sourceNamespace = id, sourceLabel = name.ifBlank { "Local M3U" })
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
            val req = Request.Builder().url("${iptvApiBaseUrl.trimEnd('/')}/categories.json").header("User-Agent", "PlayAll-Android/1.0").build()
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
                        if (id.isNotBlank() && name.isNotBlank()) result[id.lowercase()] = name
                    }
                    reader.endArray()
                }
            }
        }
        return result
    }

    /**
     * Enriches channels from iptv-org JSON API: channels.json, feeds.json, logos.json, guides.json.
     * Streaming JsonReader keeps memory bounded on phones.
     */
    internal fun fetchFullIptvOrgEnrichmentSafe(): Map<String, ChannelMetadataEnrichment> {
        val base = iptvApiBaseUrl.trimEnd('/')
        val map = HashMap<String, ChannelMetadataEnrichment>()

        // 1. channels.json
        runCatching {
            val req = Request.Builder().url("$base/channels.json").header("User-Agent", "PlayAll-Android/1.0").build()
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
                                "id" -> id = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                "name" -> name = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                "country" -> country = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                "is_nsfw" -> isNsfw = reader.nextBoolean()
                                "categories" -> {
                                    reader.beginArray()
                                    while (reader.hasNext()) categories.add(reader.nextString())
                                    reader.endArray()
                                }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        if (id.isNotBlank()) {
                            map[id] = ChannelMetadataEnrichment(id, name, country, isNsfw, categories)
                        }
                    }
                    reader.endArray()
                }
            }
        }

        // 2. logos.json (first active logo per channel)
        runCatching {
            val req = Request.Builder().url("$base/logos.json").header("User-Agent", "PlayAll-Android/1.0").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val stream = resp.body?.byteStream() ?: return@use
                JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    reader.beginArray()
                    while (reader.hasNext()) {
                        var ch = ""
                        var url = ""
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "channel" -> ch = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                "url" -> url = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        val existing = map[ch]
                        if (existing != null && existing.logoUrl == null && url.startsWith("https://")) {
                            map[ch] = existing.copy(logoUrl = url)
                        }
                    }
                    reader.endArray()
                }
            }
        }

        // 3. feeds.json (feed name & languages per channel@feed)
        runCatching {
            val req = Request.Builder().url("$base/feeds.json").header("User-Agent", "PlayAll-Android/1.0").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val stream = resp.body?.byteStream() ?: return@use
                JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    reader.beginArray()
                    while (reader.hasNext()) {
                        var ch = ""
                        var fid = ""
                        var fname = ""
                        val langs = ArrayList<String>()
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "channel" -> ch = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                "id" -> fid = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                "name" -> fname = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                "languages" -> {
                                    reader.beginArray()
                                    while (reader.hasNext()) langs.add(reader.nextString())
                                    reader.endArray()
                                }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        val baseCh = map[ch]
                        if (baseCh != null) {
                            val langText = langs.takeIf { it.isNotEmpty() }?.joinToString(", ")
                            if (fid.isNotBlank()) {
                                map["$ch@$fid"] = baseCh.copy(feedLabel = fname.ifBlank { fid }, languageNames = langText)
                            }
                            if (baseCh.languageNames == null && langText != null) {
                                map[ch] = baseCh.copy(languageNames = langText, feedLabel = baseCh.feedLabel ?: fname.ifBlank { null })
                            }
                        }
                    }
                    reader.endArray()
                }
            }
        }

        // 4. guides.json (regional EPG mapping without cross-region collision)
        runCatching {
            val req = Request.Builder().url("$base/guides.json").header("User-Agent", "PlayAll-Android/1.0").build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val stream = resp.body?.byteStream() ?: return@use
                JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    reader.beginArray()
                    while (reader.hasNext()) {
                        var ch = ""
                        var feed = ""
                        var siteId = ""
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "channel" -> ch = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                "feed" -> feed = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                "site_id" -> siteId = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        if (ch.isNotBlank() && siteId.isNotBlank()) {
                            val exactFeedKey = if (feed.isNotBlank()) "$ch@$feed" else ch
                            map[exactFeedKey]?.let { if (it.epgChannelId == null) map[exactFeedKey] = it.copy(epgChannelId = siteId) }
                            map[ch]?.let { if (it.epgChannelId == null) map[ch] = it.copy(epgChannelId = siteId) }
                        }
                    }
                    reader.endArray()
                }
            }
        }

        return map
    }
}
