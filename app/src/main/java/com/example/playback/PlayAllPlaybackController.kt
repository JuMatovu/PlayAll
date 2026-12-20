package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.audiofx.Equalizer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.iptv.IptvDirectoryRepository
import com.example.data.iptv.RankedStreamEndpoint
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelWithStreams
import com.example.data.local.MatchStreamEntity
import com.example.data.local.StreamSourceEntity
import com.example.data.media.AudioTrackItem
import com.example.data.media.LocalMediaRepository
import com.example.data.media.ParsedLyrics
import com.example.data.media.VideoMediaItem
import com.example.data.preferences.SettingsRepository
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class PlaybackStatus {
    IDLE,
    PREPARING,
    BUFFERING,
    PLAYING,
    PAUSED,
    ENDED,
    ERROR
}

enum class ActiveMediaKind {
    NONE,
    LIVE_TV,
    AUDIO,
    VIDEO
}

enum class EqualizerPreset(val label: String) {
    OFF("Flat / Off"),
    BASS_BOOST("Bass Boost"),
    VOCAL_CLARITY("Vocal Clarity"),
    WARM_STUDIO("Warm Studio"),
    TREBLE_CRISP("Crisp Treble")
}

data class TrackChoice(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean,
    val bitrateBps: Int = 0
)

data class PlaybackUiState(
    val requestId: Long = 0L,
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val activeKind: ActiveMediaKind = ActiveMediaKind.NONE,
    val title: String = "",
    val subtitle: String = "",
    val artworkUri: String? = null,
    val activeChannelKey: String? = null,
    val activeMediaUri: String? = null,
    val activeFolderName: String = "",
    val isLive: Boolean = false,
    val liveCapabilityMode: LiveCapabilityMode = LiveCapabilityMode.LIVE_ONLY,
    val isBehindLiveEdge: Boolean = false,
    val liveEdgeLagSeconds: Long = 0L,
    val liveWindowSeekable: Boolean = false,
    val timeShiftBypassReason: String? = null,
    val seekStepSeconds: Int = 10,
    val configuredTimeShiftSeconds: Int = 0,
    val timeShiftBufferedSeconds: Long = 0L,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffleEnabled: Boolean = false,
    val dataSaverEnabled: Boolean = false,
    val audioTracks: List<TrackChoice> = emptyList(),
    val subtitleTracks: List<TrackChoice> = emptyList(),
    val videoQualities: List<TrackChoice> = emptyList(),
    val queue: List<AudioTrackItem> = emptyList(),
    val queueIndex: Int = 0,
    val lyrics: ParsedLyrics = ParsedLyrics(emptyList(), isTimed = false),
    val currentSourceIndex: Int = 0,
    val totalSources: Int = 0,
    val sourceLabels: List<String> = emptyList(),
    val rankedEndpoints: List<RankedStreamEndpoint> = emptyList(),
    val isFailoverInProgress: Boolean = false,
    val hasPreviousChannel: Boolean = false,
    val previousChannelName: String? = null,
    val retryAttempt: Int = 0,
    val errorMessage: String? = null,
    val diagnosticsSummary: String? = null,
    val sleepTimerRemainingMs: Long = 0L,
    val equalizerPreset: EqualizerPreset = EqualizerPreset.OFF,
    val equalizerAvailable: Boolean = false,
    val pendingMeteredChannel: ChannelWithStreams? = null
)

@OptIn(UnstableApi::class)
class PlayAllPlaybackController(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val iptvRepository: IptvDirectoryRepository,
    private val localMediaRepository: LocalMediaRepository
) {
    companion object {
        /**
         * Pure clamped seek computation protecting against seeking before 0 or past VOD end / live edge.
         */
        fun computeClampedSeekTarget(
            currentPosMs: Long,
            deltaMs: Long,
            maxBoundaryMs: Long,
            allowLiveSeek: Boolean,
            isLive: Boolean
        ): Long? {
            if (isLive && !allowLiveSeek) return null
            val raw = currentPosMs + deltaMs
            return if (maxBoundaryMs > 0L) raw.coerceIn(0L, maxBoundaryMs) else raw.coerceAtLeast(0L)
        }

        fun accumulateSeekHud(previousAccumSec: Int, deltaSec: Int): Int =
            previousAccumSec + deltaSec
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private var currentRequestId = 0L
    private var activeLiveChannel: ChannelWithStreams? = null
    private var previousLiveChannel: ChannelWithStreams? = null
    private var activeLiveSources: List<StreamSourceEntity> = emptyList()
    private var rankedLiveEndpoints: List<RankedStreamEndpoint> = emptyList()
    private var retryJob: Job? = null
    private var positionJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var historyRecordedForRequestId: Long = -1L

    private var endpointAttemptStartMs: Long = 0L
    private var endpointSuccessReportedForReq: Long = -1L
    private var endpointBufferEvents: Int = 0
    private var userExplicitlyPaused: Boolean = false
    private var usingLocalTimeShiftForCurrentStream: Boolean = false

    private var equalizer: Equalizer? = null
    private var lastAudioSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var isNetworkCallbackRegistered = false

    init {
        scope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                _uiState.update {
                    it.copy(
                        seekStepSeconds = settings.seekStepSeconds,
                        configuredTimeShiftSeconds = settings.timeShiftSeconds
                    )
                }
                PlaybackService.timeShiftManagerInstance?.configuredWindowSeconds = settings.timeShiftSeconds
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scope.launch {
                val st = _uiState.value
                if (st.activeKind == ActiveMediaKind.LIVE_TV &&
                    st.status == PlaybackStatus.ERROR &&
                    activeLiveSources.isNotEmpty()
                ) {
                    val idx = st.currentSourceIndex.coerceIn(0, activeLiveSources.lastIndex)
                    _uiState.update {
                        it.copy(
                            status = PlaybackStatus.BUFFERING,
                            retryAttempt = 0,
                            isFailoverInProgress = false,
                            errorMessage = null,
                            diagnosticsSummary = "Network restored — reconnecting..."
                        )
                    }
                    playLiveSourceAt(st.requestId, idx)
                }
            }
        }
    }

    private var savedAudioQueue: List<AudioTrackItem> = emptyList()
    private var savedAudioIndex: Int = 0
    private var savedAudioPositionMs: Long = 0L

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val controller = mediaController ?: return
            val st = _uiState.value
            if (playbackState == Player.STATE_BUFFERING && st.activeKind == ActiveMediaKind.LIVE_TV) {
                endpointBufferEvents++
            }
            val status = when (playbackState) {
                Player.STATE_IDLE -> if (st.errorMessage != null) PlaybackStatus.ERROR else PlaybackStatus.IDLE
                Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
                Player.STATE_READY -> {
                    // Strict pause persistence across rotation / PiP / controller reconnect
                    if (userExplicitlyPaused || !controller.playWhenReady) PlaybackStatus.PAUSED else PlaybackStatus.PLAYING
                }
                Player.STATE_ENDED -> PlaybackStatus.ENDED
                else -> PlaybackStatus.IDLE
            }
            _uiState.update {
                it.copy(
                    status = status,
                    durationMs = controller.duration.takeIf { d -> d > 0 && d != C.TIME_UNSET } ?: it.durationMs,
                    errorMessage = if (playbackState == Player.STATE_READY) null else it.errorMessage,
                    isFailoverInProgress = if (playbackState == Player.STATE_READY) false else it.isFailoverInProgress
                )
            }

            if (playbackState == Player.STATE_READY && controller.playWhenReady && !userExplicitlyPaused) {
                onPlaybackConfirmedStarted()
                attachEqualizerIfNeeded()
            }
            if (playbackState == Player.STATE_ENDED && st.activeKind == ActiveMediaKind.VIDEO) {
                val uri = st.activeMediaUri ?: return
                scope.launch {
                    localMediaRepository.saveVideoProgress(
                        uri = uri,
                        title = st.title,
                        folder = st.activeFolderName,
                        positionMs = st.durationMs,
                        durationMs = st.durationMs
                    )
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val controller = mediaController ?: return
            val st = _uiState.value
            if (st.status == PlaybackStatus.ERROR || st.status == PlaybackStatus.IDLE) return
            val newStatus = when {
                isPlaying -> PlaybackStatus.PLAYING
                controller.playbackState == Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
                controller.playbackState == Player.STATE_ENDED -> PlaybackStatus.ENDED
                else -> PlaybackStatus.PAUSED
            }
            _uiState.update {
                it.copy(
                    status = newStatus,
                    isFailoverInProgress = if (isPlaying) false else it.isFailoverInProgress
                )
            }
            if (isPlaying) {
                onPlaybackConfirmedStarted()
            } else {
                persistCurrentMediaPosition()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val controller = mediaController ?: return
            val st = _uiState.value
            if (st.activeKind == ActiveMediaKind.AUDIO && st.queue.isNotEmpty()) {
                val idx = controller.currentMediaItemIndex.coerceIn(0, st.queue.lastIndex)
                val track = st.queue[idx]
                _uiState.update {
                    it.copy(
                        queueIndex = idx,
                        title = track.title,
                        subtitle = "${track.artist} • ${track.album}",
                        artworkUri = track.artworkUri,
                        activeMediaUri = track.uri,
                        durationMs = track.durationMs
                    )
                }
                loadLyricsAsync(track.uri, st.requestId)
                scope.launch { localMediaRepository.recordAudioPlayed(track) }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            extractTrackChoices(tracks)
        }

        override fun onPlayerError(error: PlaybackException) {
            handlePlayerError(error)
        }
    }

    fun connect() {
        if (!isNetworkCallbackRegistered) {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                runCatching {
                    cm.registerDefaultNetworkCallback(networkCallback)
                    isNetworkCallbackRegistered = true
                }
            }
        }
        val tsMgr = PlaybackService.getOrCreateTimeShiftManager(context)
        tsMgr.onEncryptionDetected = { reason ->
            usingLocalTimeShiftForCurrentStream = false
            _uiState.update {
                it.copy(
                    liveCapabilityMode = LiveCapabilityMode.LIVE_ONLY,
                    liveWindowSeekable = false,
                    timeShiftBypassReason = reason
                )
            }
        }
        tsMgr.onBufferLowSpace = { warning ->
            _uiState.update { it.copy(timeShiftBypassReason = warning) }
        }

        if (mediaController != null || controllerFuture != null) return
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val controller = future.get()
                mediaController = controller
                controller.addListener(playerListener)
                // Preserve existing playback / paused state without auto-resuming
                if (controller.mediaItemCount > 0 && controller.playbackState == Player.STATE_READY) {
                    val paused = userExplicitlyPaused || !controller.playWhenReady
                    _uiState.update {
                        it.copy(status = if (paused) PlaybackStatus.PAUSED else PlaybackStatus.PLAYING)
                    }
                }
                startPositionPolling()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun getPlayerForView(): Player? = mediaController

    fun isNetworkMetered(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return !isWifi && cm.isActiveNetworkMetered
    }

    fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun playLiveChannel(channelWithStreams: ChannelWithStreams, bypassMeteredPrompt: Boolean = false) {
        scope.launch {
            val settings = settingsRepository.settingsFlow.first()
            if (!isNetworkConnected()) {
                val reqId = ++currentRequestId
                _uiState.update {
                    it.copy(
                        requestId = reqId,
                        activeKind = ActiveMediaKind.LIVE_TV,
                        status = PlaybackStatus.ERROR,
                        title = channelWithStreams.channel.name,
                        subtitle = channelWithStreams.channel.countryName,
                        artworkUri = channelWithStreams.channel.logoUrl,
                        activeChannelKey = channelWithStreams.channel.channelKey,
                        isLive = true,
                        errorMessage = "You appear to be offline. Live TV requires an internet connection.",
                        diagnosticsSummary = "Network unavailable"
                    )
                }
                return@launch
            }

            if (isNetworkMetered()) {
                if (settings.wifiOnlyStreaming) {
                    val reqId = ++currentRequestId
                    _uiState.update {
                        it.copy(
                            requestId = reqId,
                            activeKind = ActiveMediaKind.LIVE_TV,
                            status = PlaybackStatus.ERROR,
                            title = channelWithStreams.channel.name,
                            subtitle = channelWithStreams.channel.countryName,
                            artworkUri = channelWithStreams.channel.logoUrl,
                            activeChannelKey = channelWithStreams.channel.channelKey,
                            isLive = true,
                            errorMessage = "Wi-Fi-only streaming is enabled in Settings.",
                            diagnosticsSummary = "Blocked by Wi-Fi-only preference"
                        )
                    }
                    return@launch
                }
                if (settings.confirmMobileData && !bypassMeteredPrompt) {
                    _uiState.update { it.copy(pendingMeteredChannel = channelWithStreams) }
                    return@launch
                }
            }

            startLiveChannelInternal(channelWithStreams)
        }
    }

    fun switchToPreviousChannel(): ChannelWithStreams? {
        val prev = previousLiveChannel ?: return null
        playLiveChannel(prev, bypassMeteredPrompt = true)
        return prev
    }

    fun getCurrentLiveChannel(): ChannelWithStreams? = activeLiveChannel

    fun dismissMeteredPrompt() {
        _uiState.update { it.copy(pendingMeteredChannel = null) }
    }

    fun confirmMeteredPlayback() {
        val pending = _uiState.value.pendingMeteredChannel ?: return
        _uiState.update { it.copy(pendingMeteredChannel = null) }
        playLiveChannel(pending, bypassMeteredPrompt = true)
    }

    fun playMatchBroadcast(
        matchId: String,
        matchTitle: String,
        competitionName: String,
        verifiedInAppStreams: List<MatchStreamEntity>,
        bypassMeteredPrompt: Boolean = false
    ): ChannelWithStreams? {
        val playable = verifiedInAppStreams.filter {
            it.isAuthorized && it.isVerified && !it.requiresExternalLaunch &&
                (it.streamUrl.startsWith("https://", true) || it.streamUrl.startsWith("http://", true))
        }.sortedBy { it.priority }

        if (playable.isEmpty()) return null

        val key = "match_$matchId"
        val virtualChannel = ChannelEntity(
            channelKey = key,
            tvgId = null,
            feedId = null,
            name = matchTitle,
            countryCode = "INT",
            countryName = competitionName,
            logoUrl = null,
            primaryGroup = "Football Live",
            sourceNamespace = "match_broadcast"
        )
        val virtualSources = playable.mapIndexed { idx, ms ->
            val fmtLabel = listOfNotNull(ms.providerName, ms.qualityLabel, ms.streamType).joinToString(" • ")
            StreamSourceEntity(
                sourceId = ms.streamId,
                channelKey = key,
                url = ms.streamUrl,
                qualityLabel = fmtLabel.ifBlank { ms.streamType },
                isHls = ms.streamType.equals("HLS", true) || ms.streamType.equals("IPTV_ORG_SPORTS", true),
                sourceNamespace = "match_broadcast",
                priority = idx,
                repoId = "match_broadcast",
                sourceLabel = ms.providerName
            )
        }
        val wrapped = ChannelWithStreams(virtualChannel, virtualSources)
        playLiveChannel(wrapped, bypassMeteredPrompt = bypassMeteredPrompt)
        return wrapped
    }

    fun switchLiveSource(index: Int, rememberChoice: Boolean = false) {
        val reqId = _uiState.value.requestId
        if (index !in activeLiveSources.indices || _uiState.value.activeKind != ActiveMediaKind.LIVE_TV) return
        retryJob?.cancel()
        val chosen = activeLiveSources[index]
        val ch = activeLiveChannel?.channel
        if (ch != null) {
            scope.launch {
                iptvRepository.rememberPreferredEndpoint(ch, chosen, rememberChoice)
                activeLiveChannel?.let {
                    val refreshed = iptvRepository.getRankedEndpointsForChannel(it)
                    if (refreshed.isNotEmpty()) {
                        rankedLiveEndpoints = refreshed
                        _uiState.update { st -> st.copy(rankedEndpoints = refreshed) }
                    }
                }
            }
        }
        userExplicitlyPaused = false
        _uiState.update {
            it.copy(
                status = PlaybackStatus.BUFFERING,
                currentSourceIndex = index,
                retryAttempt = 0,
                isFailoverInProgress = false,
                errorMessage = null,
                diagnosticsSummary = "Switching to ${chosen.sourceLabel}..."
            )
        }
        playLiveSourceAt(reqId, index)
    }

    fun cancelFailover() {
        retryJob?.cancel()
        mediaController?.pause()
        _uiState.update {
            it.copy(
                status = PlaybackStatus.ERROR,
                isFailoverInProgress = false,
                errorMessage = "Source failover cancelled.",
                diagnosticsSummary = "Tap Retry or Change server"
            )
        }
    }

    fun openExternalBroadcastUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private suspend fun startLiveChannelInternal(channelWithStreams: ChannelWithStreams) {
        connect()
        if (_uiState.value.activeKind == ActiveMediaKind.AUDIO) {
            snapshotAudioSession()
            mediaController?.pause()
        }

        activeLiveChannel?.let { current ->
            if (current.channel.channelKey != channelWithStreams.channel.channelKey &&
                !current.channel.channelKey.startsWith("match_")
            ) {
                previousLiveChannel = current
            }
        }

        retryJob?.cancel()
        userExplicitlyPaused = false
        val reqId = ++currentRequestId
        val ranked = runCatching { iptvRepository.getRankedEndpointsForChannel(channelWithStreams) }
            .getOrDefault(emptyList())
        val sources = if (ranked.isNotEmpty()) {
            rankedLiveEndpoints = ranked
            ranked.map { it.stream }
        } else {
            val sorted = channelWithStreams.streams
                .sortedWith(compareByDescending<StreamSourceEntity> { it.url.startsWith("https://", true) }.thenBy { it.priority })
            rankedLiveEndpoints = sorted.map {
                RankedStreamEndpoint(it, 0.7, false, null, it.bandwidthHintKbps ?: 0, 0L)
            }
            sorted
        }

        if (sources.isEmpty()) {
            _uiState.update {
                it.copy(
                    requestId = reqId,
                    activeKind = ActiveMediaKind.LIVE_TV,
                    status = PlaybackStatus.ERROR,
                    title = channelWithStreams.channel.name,
                    subtitle = channelWithStreams.channel.countryName,
                    artworkUri = channelWithStreams.channel.logoUrl,
                    activeChannelKey = channelWithStreams.channel.channelKey,
                    isLive = true,
                    errorMessage = "No stream URLs published for this station.",
                    diagnosticsSummary = "Empty stream list"
                )
            }
            return
        }

        activeLiveChannel = channelWithStreams
        activeLiveSources = sources
        val sourceLabels = sources.mapIndexed { idx, s ->
            val q = s.qualityLabel?.takeIf { it.isNotBlank() }
            val lbl = s.sourceLabel.takeIf { it.isNotBlank() }
            listOfNotNull(lbl, q).joinToString(" • ").ifBlank { "Source ${idx + 1}" }
        }

        _uiState.update {
            it.copy(
                requestId = reqId,
                activeKind = ActiveMediaKind.LIVE_TV,
                status = PlaybackStatus.PREPARING,
                title = channelWithStreams.channel.name,
                subtitle = channelWithStreams.channel.countryName,
                artworkUri = channelWithStreams.channel.logoUrl,
                activeChannelKey = channelWithStreams.channel.channelKey,
                activeMediaUri = null,
                isLive = true,
                liveCapabilityMode = LiveCapabilityMode.LIVE_ONLY,
                isBehindLiveEdge = false,
                liveEdgeLagSeconds = 0L,
                liveWindowSeekable = false,
                timeShiftBypassReason = null,
                timeShiftBufferedSeconds = 0L,
                currentPositionMs = 0L,
                durationMs = 0L,
                currentSourceIndex = 0,
                totalSources = sources.size,
                sourceLabels = sourceLabels,
                rankedEndpoints = rankedLiveEndpoints,
                isFailoverInProgress = false,
                hasPreviousChannel = previousLiveChannel != null,
                previousChannelName = previousLiveChannel?.channel?.name,
                retryAttempt = 0,
                errorMessage = null,
                diagnosticsSummary = null,
                pendingMeteredChannel = null
            )
        }

        playLiveSourceAt(reqId, sourceIndex = 0)
    }

    private fun playLiveSourceAt(reqId: Long, sourceIndex: Int) {
        if (reqId != currentRequestId) return
        val source = activeLiveSources.getOrNull(sourceIndex) ?: return
        val controller = mediaController ?: run {
            scope.launch {
                delay(150)
                if (reqId == currentRequestId) playLiveSourceAt(reqId, sourceIndex)
            }
            return
        }

        val rawUrl = source.url
        val uri = Uri.parse(rawUrl)
        val pathLast = uri.lastPathSegment.orEmpty().lowercase()
        val isDash = rawUrl.contains(".mpd", ignoreCase = true) ||
            pathLast.endsWith(".mpd") ||
            source.qualityLabel?.contains("MPEG_DASH", ignoreCase = true) == true ||
            source.qualityLabel?.contains("DASH", ignoreCase = true) == true
        val isHls = !isDash && (
            source.isHls ||
                pathLast.endsWith(".m3u8") ||
                (!pathLast.endsWith(".mp4") && !pathLast.endsWith(".mp3") && !pathLast.endsWith(".ts"))
            )

        val settingsWindow = _uiState.value.configuredTimeShiftSeconds
        val tsMgr = PlaybackService.getOrCreateTimeShiftManager(context)
        val effectivePlayUrl: String
        if (isHls && settingsWindow > 0 && rawUrl.startsWith("http", ignoreCase = true)) {
            effectivePlayUrl = tsMgr.startSession(
                originalUrl = rawUrl,
                windowSeconds = settingsWindow,
                userAgent = source.userAgent,
                httpReferrer = source.httpReferrer
            )
            usingLocalTimeShiftForCurrentStream = effectivePlayUrl != rawUrl
        } else {
            tsMgr.clearBuffer()
            usingLocalTimeShiftForCurrentStream = false
            effectivePlayUrl = rawUrl
        }

        endpointAttemptStartMs = System.currentTimeMillis()
        endpointSuccessReportedForReq = -1L
        endpointBufferEvents = 0

        val itemBuilder = MediaItem.Builder()
            .setUri(Uri.parse(effectivePlayUrl))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(activeLiveChannel?.channel?.name)
                    .setSubtitle(activeLiveChannel?.channel?.countryName)
                    .build()
            )
        when {
            isDash -> itemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            isHls -> itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        _uiState.update {
            it.copy(
                currentSourceIndex = sourceIndex,
                timeShiftBypassReason = if (!isHls && settingsWindow > 0) "Non-HLS live stream • Live only" else null
            )
        }
        controller.repeatMode = Player.REPEAT_MODE_OFF
        controller.shuffleModeEnabled = false
        controller.setMediaItem(itemBuilder.build())
        controller.prepare()
        controller.playWhenReady = !userExplicitlyPaused
    }

    fun playAudioQueue(
        tracks: List<AudioTrackItem>,
        startIndex: Int = 0,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true
    ) {
        if (tracks.isEmpty()) return
        connect()
        retryJob?.cancel()
        PlaybackService.timeShiftManagerInstance?.clearBuffer()
        usingLocalTimeShiftForCurrentStream = false
        userExplicitlyPaused = !autoPlay
        val reqId = ++currentRequestId
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val firstTrack = tracks[safeIndex]

        _uiState.update {
            it.copy(
                requestId = reqId,
                activeKind = ActiveMediaKind.AUDIO,
                status = if (autoPlay) PlaybackStatus.PREPARING else PlaybackStatus.PAUSED,
                title = firstTrack.title,
                subtitle = "${firstTrack.artist} • ${firstTrack.album}",
                artworkUri = firstTrack.artworkUri,
                activeChannelKey = null,
                activeMediaUri = firstTrack.uri,
                activeFolderName = firstTrack.folderName,
                isLive = false,
                liveCapabilityMode = LiveCapabilityMode.LIVE_ONLY,
                isBehindLiveEdge = false,
                liveWindowSeekable = true,
                currentPositionMs = startPositionMs,
                durationMs = firstTrack.durationMs,
                queue = tracks,
                queueIndex = safeIndex,
                errorMessage = null,
                diagnosticsSummary = null
            )
        }

        loadLyricsAsync(firstTrack.uri, reqId)

        scope.launch {
            val controller = awaitController() ?: return@launch
            if (reqId != currentRequestId) return@launch
            val items = tracks.map { t ->
                MediaItem.Builder()
                    .setUri(t.uri)
                    .setMediaId(t.uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(t.title)
                            .setArtist(t.artist)
                            .setAlbumTitle(t.album)
                            .setArtworkUri(t.artworkUri?.let(Uri::parse))
                            .build()
                    )
                    .build()
            }
            controller.setMediaItems(items, safeIndex, startPositionMs.coerceAtLeast(0L))
            controller.prepare()
            controller.playWhenReady = autoPlay
            if (autoPlay) {
                localMediaRepository.recordAudioPlayed(firstTrack)
            }
        }
    }

    fun playNextInQueue(track: AudioTrackItem) {
        val controller = mediaController ?: return
        val currentState = _uiState.value
        if (currentState.activeKind != ActiveMediaKind.AUDIO || currentState.queue.isEmpty()) {
            playAudioQueue(listOf(track), 0)
            return
        }
        val insertIdx = (controller.currentMediaItemIndex + 1).coerceAtMost(currentState.queue.size)
        val updatedQueue = currentState.queue.toMutableList().apply { add(insertIdx, track) }
        val item = MediaItem.Builder()
            .setUri(track.uri)
            .setMediaId(track.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .build()
            )
            .build()
        controller.addMediaItem(insertIdx, item)
        _uiState.update { it.copy(queue = updatedQueue) }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val controller = mediaController ?: return
        val q = _uiState.value.queue.toMutableList()
        if (fromIndex !in q.indices || toIndex !in q.indices || fromIndex == toIndex) return
        val moved = q.removeAt(fromIndex)
        q.add(toIndex, moved)
        controller.moveMediaItem(fromIndex, toIndex)
        _uiState.update {
            it.copy(
                queue = q,
                queueIndex = controller.currentMediaItemIndex.coerceIn(0, q.lastIndex)
            )
        }
    }

    fun playVideo(video: VideoMediaItem, startPositionMs: Long = 0L) {
        connect()
        retryJob?.cancel()
        PlaybackService.timeShiftManagerInstance?.clearBuffer()
        usingLocalTimeShiftForCurrentStream = false
        userExplicitlyPaused = false
        val reqId = ++currentRequestId

        _uiState.update {
            it.copy(
                requestId = reqId,
                activeKind = ActiveMediaKind.VIDEO,
                status = PlaybackStatus.PREPARING,
                title = video.title,
                subtitle = video.folderName,
                artworkUri = video.thumbnailPath,
                activeChannelKey = null,
                activeMediaUri = video.uri,
                activeFolderName = video.folderName,
                isLive = false,
                liveCapabilityMode = LiveCapabilityMode.LIVE_ONLY,
                isBehindLiveEdge = false,
                liveWindowSeekable = true,
                currentPositionMs = startPositionMs,
                durationMs = video.durationMs,
                errorMessage = null,
                diagnosticsSummary = null
            )
        }

        scope.launch {
            val controller = awaitController() ?: return@launch
            if (reqId != currentRequestId) return@launch
            val item = MediaItem.Builder()
                .setUri(video.uri)
                .setMediaId(video.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(video.title).build())
                .build()
            controller.repeatMode = Player.REPEAT_MODE_OFF
            controller.shuffleModeEnabled = false
            controller.setMediaItem(item, startPositionMs.coerceAtLeast(0L))
            controller.prepare()
            controller.playWhenReady = true
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying || controller.playWhenReady) {
            userExplicitlyPaused = true
            controller.pause()
            _uiState.update { it.copy(status = PlaybackStatus.PAUSED) }
            persistCurrentMediaPosition()
        } else {
            userExplicitlyPaused = false
            if (controller.playbackState == Player.STATE_ENDED) {
                controller.seekTo(0)
            }
            controller.play()
        }
    }

    fun pausePlayback() {
        userExplicitlyPaused = true
        mediaController?.pause()
        _uiState.update {
            if (it.status == PlaybackStatus.PLAYING || it.status == PlaybackStatus.BUFFERING) {
                it.copy(status = PlaybackStatus.PAUSED)
            } else it
        }
        persistCurrentMediaPosition()
    }

    fun stopPlayback() {
        retryJob?.cancel()
        persistCurrentMediaPosition()
        currentRequestId++
        userExplicitlyPaused = false
        activeLiveChannel = null
        activeLiveSources = emptyList()
        rankedLiveEndpoints = emptyList()
        usingLocalTimeShiftForCurrentStream = false
        PlaybackService.timeShiftManagerInstance?.clearBuffer()
        mediaController?.apply {
            stop()
            clearMediaItems()
        }
        _uiState.update {
            PlaybackUiState(
                requestId = currentRequestId,
                equalizerPreset = it.equalizerPreset,
                equalizerAvailable = it.equalizerAvailable,
                dataSaverEnabled = it.dataSaverEnabled,
                seekStepSeconds = it.seekStepSeconds,
                configuredTimeShiftSeconds = it.configuredTimeShiftSeconds,
                hasPreviousChannel = previousLiveChannel != null,
                previousChannelName = previousLiveChannel?.channel?.name
            )
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        val safe = positionMs.coerceAtLeast(0L)
        controller.seekTo(safe)
        _uiState.update { it.copy(currentPositionMs = safe) }
    }

    fun seekRelative(deltaMs: Long) {
        val controller = mediaController ?: return
        val st = _uiState.value
        val maxBoundary = if (st.isLive) {
            val win = Timeline.Window()
            val liveEdge = if (!controller.currentTimeline.isEmpty) {
                controller.currentTimeline.getWindow(controller.currentMediaItemIndex, win)
                win.defaultPositionMs.takeIf { it > 0 && it != C.TIME_UNSET }
                    ?: win.durationMs.takeIf { it > 0 && it != C.TIME_UNSET }
                    ?: controller.duration.coerceAtLeast(0L)
            } else {
                controller.duration.coerceAtLeast(0L)
            }
            liveEdge
        } else {
            controller.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: st.durationMs
        }

        val target = computeClampedSeekTarget(
            currentPosMs = controller.currentPosition.coerceAtLeast(0L),
            deltaMs = deltaMs,
            maxBoundaryMs = maxBoundary,
            allowLiveSeek = st.liveCapabilityMode != LiveCapabilityMode.LIVE_ONLY && st.liveWindowSeekable,
            isLive = st.isLive
        ) ?: return

        seekTo(target)
    }

    fun skipNext() {
        val controller = mediaController ?: return
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
        }
    }

    fun skipPrevious() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3500L) {
            controller.seekTo(0L)
        } else if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
        }
    }

    fun goLive() {
        val controller = mediaController ?: return
        if (_uiState.value.isLive) {
            controller.seekToDefaultPosition()
            if (!userExplicitlyPaused) {
                controller.play()
            }
            _uiState.update { it.copy(isBehindLiveEdge = false, liveEdgeLagSeconds = 0L) }
        }
    }

    fun toggleShuffle() {
        val controller = mediaController ?: return
        val next = !controller.shuffleModeEnabled
        controller.shuffleModeEnabled = next
        _uiState.update { it.copy(shuffleEnabled = next) }
    }

    fun cycleRepeatMode() {
        val controller = mediaController ?: return
        val next = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        controller.repeatMode = next
        _uiState.update { it.copy(repeatMode = next) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val controller = mediaController ?: return
        val clamped = speed.coerceIn(0.5f, 2.0f)
        controller.setPlaybackSpeed(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun setDataSaverCap(enabled: Boolean) {
        val controller = mediaController ?: return
        val params = controller.trackSelectionParameters.buildUpon()
            .setMaxVideoBitrate(if (enabled) 850_000 else Int.MAX_VALUE)
            .build()
        controller.trackSelectionParameters = params
        _uiState.update { it.copy(dataSaverEnabled = enabled) }
    }

    fun selectTrack(choice: TrackChoice) {
        val controller = mediaController ?: return
        val groups = controller.currentTracks.groups
        val group = groups.getOrNull(choice.groupIndex) ?: return
        val params = controller.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, choice.trackIndex))
            .build()
        controller.trackSelectionParameters = params
    }

    fun clearVideoQualityOverride() {
        val controller = mediaController ?: return
        val params = controller.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .build()
        controller.trackSelectionParameters = params
    }

    fun clearTimeShiftCache(): Long {
        val mgr = PlaybackService.timeShiftManagerInstance ?: return 0L
        val before = mgr.currentCacheBytes()
        mgr.clearBuffer()
        _uiState.update { it.copy(timeShiftBufferedSeconds = 0L) }
        return before
    }

    fun getTimeShiftCacheBytes(): Long =
        PlaybackService.timeShiftManagerInstance?.currentCacheBytes() ?: 0L

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingMs = 0L) }
            return
        }
        var remaining = minutes * 60_000L
        _uiState.update { it.copy(sleepTimerRemainingMs = remaining) }
        sleepTimerJob = scope.launch {
            while (remaining > 0 && isActive) {
                delay(1000L)
                remaining -= 1000L
                _uiState.update { it.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L)) }
            }
            if (remaining <= 0L) {
                pausePlayback()
            }
        }
    }

    fun setEqualizerPreset(preset: EqualizerPreset) {
        _uiState.update { it.copy(equalizerPreset = preset) }
        val eq = equalizer ?: return
        runCatching {
            if (preset == EqualizerPreset.OFF) {
                eq.enabled = false
                return@runCatching
            }
            eq.enabled = true
            val bands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val minLv = range[0].toInt()
            val maxLv = range[1].toInt()
            val boost = ((maxLv - minLv) * 0.25).toInt()
            for (b in 0 until bands) {
                val freqHz = eq.getCenterFreq(b.toShort()) / 1000
                val level = when (preset) {
                    EqualizerPreset.BASS_BOOST -> if (freqHz < 250) boost else 0
                    EqualizerPreset.VOCAL_CLARITY -> if (freqHz in 800..3500) boost else -(boost / 3)
                    EqualizerPreset.WARM_STUDIO -> if (freqHz < 400) boost / 2 else if (freqHz > 5000) -(boost / 3) else 0
                    EqualizerPreset.TREBLE_CRISP -> if (freqHz > 3000) boost else 0
                    EqualizerPreset.OFF -> 0
                }
                eq.setBandLevel(b.toShort(), level.coerceIn(minLv, maxLv).toShort())
            }
        }
    }

    fun refreshLyricsForCurrentTrack() {
        val st = _uiState.value
        val uri = st.activeMediaUri ?: return
        loadLyricsAsync(uri, st.requestId)
    }

    private fun loadLyricsAsync(mediaUri: String, reqId: Long) {
        scope.launch {
            val parsed = localMediaRepository.loadLyricsForTrack(mediaUri)
            if (reqId == currentRequestId) {
                _uiState.update { it.copy(lyrics = parsed) }
            }
        }
    }

    private fun handlePlayerError(error: PlaybackException) {
        val st = _uiState.value
        val reqId = st.requestId
        val controller = mediaController
        if (st.activeKind == ActiveMediaKind.LIVE_TV) {
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && controller != null) {
                controller.seekToDefaultPosition()
                controller.prepare()
                controller.playWhenReady = !userExplicitlyPaused
                _uiState.update {
                    it.copy(
                        isBehindLiveEdge = false,
                        liveEdgeLagSeconds = 0L,
                        diagnosticsSummary = "Returned to live edge"
                    )
                }
                return
            }

            if (!isNetworkConnected()) {
                _uiState.update {
                    it.copy(
                        status = PlaybackStatus.ERROR,
                        isFailoverInProgress = false,
                        errorMessage = "Connection lost. Playback paused offline.",
                        diagnosticsSummary = "Offline (${error.errorCodeName})"
                    )
                }
                return
            }

            val failingSource = activeLiveSources.getOrNull(st.currentSourceIndex)
            val failingChannel = activeLiveChannel?.channel
            if (failingSource != null && failingChannel != null && !failingChannel.channelKey.startsWith("match_")) {
                scope.launch {
                    iptvRepository.recordEndpointOutcome(
                        channel = failingChannel,
                        stream = failingSource,
                        succeeded = false,
                        bufferEventsDelta = endpointBufferEvents
                    )
                }
            }

            // Jittered transient retry then automatic failover to next weighted backup endpoint
            retryJob?.cancel()
            retryJob = scope.launch {
                if (st.retryAttempt < 2) {
                    val nextAttempt = st.retryAttempt + 1
                    val jitter = Random.nextLong(350L)
                    val waitMs = (if (nextAttempt == 1) 700L else 1350L) + jitter
                    _uiState.update {
                        it.copy(
                            status = PlaybackStatus.BUFFERING,
                            retryAttempt = nextAttempt,
                            isFailoverInProgress = true,
                            diagnosticsSummary = "Reconnecting ($nextAttempt/2)..."
                        )
                    }
                    delay(waitMs)
                    if (reqId == currentRequestId) {
                        playLiveSourceAt(reqId, st.currentSourceIndex)
                    }
                } else {
                    val nextSourceIdx = st.currentSourceIndex + 1
                    if (nextSourceIdx < activeLiveSources.size) {
                        val nextLabel = activeLiveSources[nextSourceIdx].sourceLabel
                        _uiState.update {
                            it.copy(
                                status = PlaybackStatus.BUFFERING,
                                currentSourceIndex = nextSourceIdx,
                                retryAttempt = 0,
                                isFailoverInProgress = true,
                                diagnosticsSummary = "Trying another source (${nextSourceIdx + 1}/${activeLiveSources.size} • $nextLabel)..."
                            )
                        }
                        playLiveSourceAt(reqId, nextSourceIdx)
                    } else {
                        _uiState.update {
                            it.copy(
                                status = PlaybackStatus.ERROR,
                                isFailoverInProgress = false,
                                errorMessage = classifyPlaybackError(error),
                                diagnosticsSummary = "All ${activeLiveSources.size} source(s) unavailable (${error.errorCodeName})"
                            )
                        }
                    }
                }
            }
        } else {
            _uiState.update {
                it.copy(
                    status = PlaybackStatus.ERROR,
                    errorMessage = "Unable to play this local file (${error.errorCodeName}). It may have been moved or use an unsupported codec.",
                    diagnosticsSummary = error.errorCodeName
                )
            }
        }
    }

    private fun classifyPlaybackError(error: PlaybackException): String {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Station stream timed out or unreachable right now."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "Station stream returned an access or server error (restricted or offline)."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
                "Stream format is not supported on this device."
            else -> "Unable to play this station right now. Try Change server or Next station."
        }
    }

    private fun onPlaybackConfirmedStarted() {
        val st = _uiState.value
        val activeIdx = st.currentSourceIndex
        val activeSrc = activeLiveSources.getOrNull(activeIdx)
        val ch = activeLiveChannel?.channel
        if (st.activeKind == ActiveMediaKind.LIVE_TV &&
            activeSrc != null &&
            ch != null &&
            endpointSuccessReportedForReq != (st.requestId * 100L + activeIdx) &&
            !ch.channelKey.startsWith("match_")
        ) {
            endpointSuccessReportedForReq = st.requestId * 100L + activeIdx
            val startup = (System.currentTimeMillis() - endpointAttemptStartMs).coerceAtLeast(100L)
            val kbps = st.videoQualities.firstOrNull { it.isSelected }?.bitrateBps?.div(1000)
                ?: st.videoQualities.maxOfOrNull { it.bitrateBps }?.div(1000)
                ?: 0
            scope.launch {
                iptvRepository.recordEndpointOutcome(
                    channel = ch,
                    stream = activeSrc,
                    succeeded = true,
                    startupMs = startup,
                    bufferEventsDelta = endpointBufferEvents,
                    bitrateKbps = kbps
                )
            }
        }

        if (historyRecordedForRequestId == st.requestId) return
        historyRecordedForRequestId = st.requestId
        if (st.activeKind == ActiveMediaKind.LIVE_TV && ch != null && !ch.channelKey.startsWith("match_")) {
            scope.launch {
                iptvRepository.recordWatchHistory(ch)
                settingsRepository.setLastLiveChannelKey(ch.channelKey)
            }
        }
    }

    private fun persistCurrentMediaPosition() {
        val controller = mediaController ?: return
        val st = _uiState.value
        val pos = controller.currentPosition.coerceAtLeast(0L)
        val dur = controller.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: st.durationMs
        if (st.activeKind == ActiveMediaKind.VIDEO && st.activeMediaUri != null) {
            scope.launch {
                localMediaRepository.saveVideoProgress(
                    uri = st.activeMediaUri,
                    title = st.title,
                    folder = st.activeFolderName,
                    positionMs = pos,
                    durationMs = dur
                )
            }
        } else if (st.activeKind == ActiveMediaKind.AUDIO && st.activeMediaUri != null) {
            scope.launch {
                settingsRepository.saveLastAudioPosition(st.activeMediaUri, pos)
            }
        }
    }

    private fun snapshotAudioSession() {
        val st = _uiState.value
        val pos = mediaController?.currentPosition ?: st.currentPositionMs
        savedAudioQueue = st.queue
        savedAudioIndex = st.queueIndex
        savedAudioPositionMs = pos
        scope.launch {
            settingsRepository.saveLastAudioPosition(st.activeMediaUri, pos)
        }
    }

    private fun extractTrackChoices(tracks: Tracks) {
        val audio = ArrayList<TrackChoice>()
        val subs = ArrayList<TrackChoice>()
        val video = ArrayList<TrackChoice>()

        tracks.groups.forEachIndexed { gIdx, group ->
            for (tIdx in 0 until group.length) {
                if (!group.isTrackSupported(tIdx)) continue
                val fmt = group.getTrackFormat(tIdx)
                val selected = group.isTrackSelected(tIdx)
                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> {
                        val lang = fmt.language?.uppercase() ?: fmt.label ?: "Audio ${audio.size + 1}"
                        audio.add(TrackChoice(gIdx, tIdx, lang, selected))
                    }
                    C.TRACK_TYPE_TEXT -> {
                        val lang = fmt.label ?: fmt.language?.uppercase() ?: "CC ${subs.size + 1}"
                        subs.add(TrackChoice(gIdx, tIdx, lang, selected))
                    }
                    C.TRACK_TYPE_VIDEO -> {
                        val h = fmt.height
                        if (h > 0) {
                            video.add(
                                TrackChoice(
                                    gIdx,
                                    tIdx,
                                    "${h}p",
                                    selected,
                                    fmt.bitrate.coerceAtLeast(0)
                                )
                            )
                        }
                    }
                }
            }
        }

        _uiState.update {
            it.copy(
                audioTracks = audio,
                subtitleTracks = subs,
                videoQualities = video.distinctBy { q -> q.label }.sortedByDescending { q -> q.bitrateBps }
            )
        }
    }

    private fun attachEqualizerIfNeeded() {
        val sessionId = PlaybackService.activePlayerInstance?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == lastAudioSessionId) return
        runCatching {
            equalizer?.release()
            equalizer = Equalizer(0, sessionId)
            lastAudioSessionId = sessionId
            _uiState.update { it.copy(equalizerAvailable = true) }
            setEqualizerPreset(_uiState.value.equalizerPreset)
        }.onFailure {
            _uiState.update { it.copy(equalizerAvailable = false) }
        }
    }

    private fun startPositionPolling() {
        positionJob?.cancel()
        positionJob = scope.launch {
            val win = Timeline.Window()
            while (isActive) {
                val controller = mediaController
                val st = _uiState.value
                if (controller != null &&
                    (st.status == PlaybackStatus.PLAYING || st.status == PlaybackStatus.BUFFERING || st.status == PlaybackStatus.PAUSED)
                ) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: st.durationMs
                    val tsMgr = PlaybackService.timeShiftManagerInstance
                    val localTsActive = usingLocalTimeShiftForCurrentStream && (tsMgr?.isActiveAndBuffered() == true)
                    val localBufferedSec = if (localTsActive) tsMgr?.currentBufferedSeconds()?.toLong() ?: 0L else 0L

                    var capMode = st.liveCapabilityMode
                    var seekableWindow = st.liveWindowSeekable
                    var lagSec = st.liveEdgeLagSeconds
                    var behindEdge = st.isBehindLiveEdge

                    if (st.isLive) {
                        val timeline = controller.currentTimeline
                        val windowDurMs = if (!timeline.isEmpty) {
                            timeline.getWindow(controller.currentMediaItemIndex, win)
                            win.durationMs.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
                        } else 0L
                        val edgePosMs = if (!timeline.isEmpty) {
                            win.defaultPositionMs.takeIf { it > 0 && it != C.TIME_UNSET } ?: windowDurMs
                        } else dur

                        val playerSeekable = controller.isCurrentMediaItemSeekable && windowDurMs > 12_000L
                        capMode = when {
                            localTsActive && (playerSeekable || localBufferedSec > 10L) -> LiveCapabilityMode.LOCAL_TIMESHIFT
                            playerSeekable -> LiveCapabilityMode.PROVIDER_DVR
                            else -> LiveCapabilityMode.LIVE_ONLY
                        }
                        seekableWindow = capMode != LiveCapabilityMode.LIVE_ONLY
                        val lagMs = if (seekableWindow && edgePosMs > 0L) (edgePosMs - pos).coerceAtLeast(0L) else 0L
                        lagSec = lagMs / 1000L
                        behindEdge = seekableWindow && (lagSec >= 12L || (st.status == PlaybackStatus.PAUSED && lagSec >= 2L))
                    }

                    if (pos != st.currentPositionMs ||
                        dur != st.durationMs ||
                        behindEdge != st.isBehindLiveEdge ||
                        lagSec != st.liveEdgeLagSeconds ||
                        capMode != st.liveCapabilityMode ||
                        seekableWindow != st.liveWindowSeekable ||
                        localBufferedSec != st.timeShiftBufferedSeconds
                    ) {
                        _uiState.update {
                            it.copy(
                                currentPositionMs = pos,
                                durationMs = dur,
                                isBehindLiveEdge = behindEdge,
                                liveEdgeLagSeconds = lagSec,
                                liveCapabilityMode = capMode,
                                liveWindowSeekable = seekableWindow,
                                timeShiftBufferedSeconds = localBufferedSec
                            )
                        }
                    }
                }
                delay(if (st.activeKind == ActiveMediaKind.AUDIO && st.lyrics.isTimed) 200L else 500L)
            }
        }
    }

    private suspend fun awaitController(): MediaController? {
        mediaController?.let { return it }
        connect()
        repeat(25) {
            mediaController?.let { return it }
            delay(100)
        }
        return mediaController
    }

    fun release() {
        retryJob?.cancel()
        positionJob?.cancel()
        sleepTimerJob?.cancel()
        if (isNetworkCallbackRegistered) {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            runCatching { cm?.unregisterNetworkCallback(networkCallback) }
            isNetworkCallbackRegistered = false
        }
        runCatching { equalizer?.release() }
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }
}
