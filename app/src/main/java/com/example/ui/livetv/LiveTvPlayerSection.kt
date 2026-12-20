package com.example.ui.livetv

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.local.ChannelWithStreams
import com.example.data.local.XmltvProgramEntity
import com.example.playback.LiveCapabilityMode
import com.example.playback.PlaybackStatus
import com.example.playback.PlaybackUiState
import com.example.playback.TrackChoice
import com.example.ui.components.ChannelLogoBadge
import com.example.ui.theme.LocalPlayAllTokens
import kotlinx.coroutines.delay

enum class AspectResizeOption(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FILL("Fill", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    ORIGINAL("Original", AspectRatioFrameLayout.RESIZE_MODE_FILL)
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun LiveTvPlayerSection(
    channel: ChannelWithStreams,
    playbackState: PlaybackUiState,
    player: Player?,
    filteredChannels: List<ChannelWithStreams>,
    nowAndNextPrograms: List<XmltvProgramEntity>,
    isFullscreen: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onTryAnotherStation: () -> Unit,
    onSelectChannel: (ChannelWithStreams) -> Unit,
    onGoLive: () -> Unit,
    onToggleDataSaver: (Boolean) -> Unit,
    onSelectTrack: (TrackChoice) -> Unit,
    onResetVideoQualityAuto: () -> Unit,
    onEnterPip: () -> Unit,
    onSelectLiveSource: (Int) -> Unit = {},
    onSelectLiveSourceRemember: (Int, Boolean) -> Unit = { idx, _ -> onSelectLiveSource(idx) },
    onSeekRelative: (Long) -> Unit = {},
    onTogglePlayPause: () -> Unit = {
        if (player != null) {
            if (player.isPlaying || player.playWhenReady) player.pause() else player.play()
        }
    },
    onSwitchPreviousChannel: () -> Unit = {},
    onCancelFailover: () -> Unit = {}
) {
    val tokens = LocalPlayAllTokens.current
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    var showOverlay by remember { mutableStateOf(true) }
    var showChannelDrawer by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showChangeServerSheet by remember { mutableStateOf(false) }
    var showChannelEpgSheet by remember { mutableStateOf(false) }
    var rememberServerChoice by remember { mutableStateOf(false) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var showUnlockPill by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(AspectResizeOption.FIT) }
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudMode by remember { mutableStateOf("SEEK") } // BRIGHTNESS, VOLUME, SEEK
    var seekAccumSec by remember { mutableIntStateOf(0) }
    var lastDoubleTapAtMs by remember { mutableLongStateOf(0L) }
    var brightnessFraction by remember {
        val current = (context as? Activity)?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (current in 0f..1f) current else 0.55f)
    }
    var gestureDragAccum by remember { mutableFloatStateOf(0f) }
    var hudGeneration by remember { mutableIntStateOf(0) }

    val seekStepSec = playbackState.seekStepSeconds.coerceIn(5, 30)
    val canSeekBackward = playbackState.liveCapabilityMode != LiveCapabilityMode.LIVE_ONLY &&
        playbackState.liveWindowSeekable
    val canSeekForward = canSeekBackward && playbackState.liveEdgeLagSeconds > 1L

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val initialBrightness = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        onDispose {
            if (window != null) {
                val attrs = window.attributes
                attrs.screenBrightness = initialBrightness
                window.attributes = attrs
            }
        }
    }

    DisposableEffect(isFullscreen) {
        val activity = context as? Activity
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (isFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            if (isFullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } else {
                activity?.requestedOrientation = prevOrientation
            }
        }
    }

    LaunchedEffect(showOverlay, playbackState.status, showChannelDrawer, showSettingsSheet, showChangeServerSheet, showChannelEpgSheet, isScreenLocked) {
        if (showOverlay && playbackState.status == PlaybackStatus.PLAYING &&
            !showChannelDrawer && !showSettingsSheet && !showChangeServerSheet && !showChannelEpgSheet && !isScreenLocked
        ) {
            delay(4000L)
            showOverlay = false
        }
    }

    LaunchedEffect(showUnlockPill) {
        if (showUnlockPill) {
            delay(2500L)
            showUnlockPill = false
        }
    }

    LaunchedEffect(hudGeneration) {
        if (gestureHudLabel != null) {
            delay(1300L)
            gestureHudLabel = null
            seekAccumSec = 0
        }
    }

    BackHandler(enabled = true) {
        when {
            isScreenLocked -> showUnlockPill = true
            showChangeServerSheet -> showChangeServerSheet = false
            showChannelEpgSheet -> showChannelEpgSheet = false
            showSettingsSheet -> showSettingsSheet = false
            showChannelDrawer -> showChannelDrawer = false
            isFullscreen -> onToggleFullscreen(false)
            else -> onClose()
        }
    }

    val containerModifier = if (isFullscreen) {
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black)
    }

    Box(modifier = containerModifier) {
        Box(
            modifier = if (isFullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            }
        ) {
            if (player != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = aspectMode.resizeMode
                            keepScreenOn = true
                            this.player = player
                        }
                    },
                    update = { pv ->
                        pv.resizeMode = aspectMode.resizeMode
                        if (pv.player !== player) pv.player = player
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(isScreenLocked, seekStepSec, canSeekBackward, canSeekForward) {
                            detectTapGestures(
                                onTap = {
                                    if (isScreenLocked) {
                                        showUnlockPill = !showUnlockPill
                                    } else {
                                        showOverlay = !showOverlay
                                    }
                                },
                                onDoubleTap = { offset ->
                                    if (isScreenLocked) return@detectTapGestures
                                    val third = size.width / 3f
                                    val nowMs = System.currentTimeMillis()
                                    val withinBurst = (nowMs - lastDoubleTapAtMs) < 1200L
                                    lastDoubleTapAtMs = nowMs

                                    when {
                                        offset.x < third -> {
                                            if (!canSeekBackward) {
                                                gestureHudMode = "SEEK"
                                                gestureHudLabel = "Live only"
                                                hudGeneration++
                                            } else {
                                                seekAccumSec = if (withinBurst && seekAccumSec < 0) seekAccumSec - seekStepSec else -seekStepSec
                                                onSeekRelative(-seekStepSec * 1000L)
                                                gestureHudMode = "SEEK"
                                                gestureHudLabel = "${seekAccumSec}s"
                                                hudGeneration++
                                            }
                                        }
                                        offset.x > third * 2f -> {
                                            if (!canSeekBackward) {
                                                gestureHudMode = "SEEK"
                                                gestureHudLabel = "Live only"
                                                hudGeneration++
                                            } else if (!canSeekForward) {
                                                gestureHudMode = "SEEK"
                                                gestureHudLabel = "At live edge"
                                                hudGeneration++
                                            } else {
                                                seekAccumSec = if (withinBurst && seekAccumSec > 0) seekAccumSec + seekStepSec else seekStepSec
                                                onSeekRelative(seekStepSec * 1000L)
                                                gestureHudMode = "SEEK"
                                                gestureHudLabel = "+${seekAccumSec}s"
                                                hudGeneration++
                                            }
                                        }
                                        else -> {
                                            onTogglePlayPause()
                                        }
                                    }
                                }
                            )
                        }
                        .pointerInput(isScreenLocked) {
                            if (isScreenLocked) return@pointerInput
                            var isLeftSide = true
                            detectVerticalDragGestures(
                                onDragStart = { offset ->
                                    isLeftSide = offset.x < (size.width / 2f)
                                    gestureDragAccum = 0f
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    val totalH = size.height.coerceAtLeast(1)
                                    if (isLeftSide) {
                                        val delta = (-dragAmount / totalH) * 1.4f
                                        brightnessFraction = (brightnessFraction + delta).coerceIn(0.05f, 1.0f)
                                        val window = (context as? Activity)?.window
                                        if (window != null) {
                                            val attrs = window.attributes
                                            attrs.screenBrightness = brightnessFraction
                                            window.attributes = attrs
                                        }
                                        gestureHudMode = "BRIGHTNESS"
                                        gestureHudLabel = "Brightness ${(brightnessFraction * 100).toInt()}%"
                                        hudGeneration++
                                    } else if (audioManager != null) {
                                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                        gestureDragAccum += (-dragAmount / totalH) * maxVol * 1.5f
                                        val steps = gestureDragAccum.toInt()
                                        if (steps != 0) {
                                            gestureDragAccum -= steps
                                            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                            val nextVol = (curVol + steps).coerceIn(0, maxVol)
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                            gestureHudMode = "VOLUME"
                                            gestureHudLabel = "Volume ${(nextVol * 100 / maxVol)}%"
                                            hudGeneration++
                                        } else {
                                            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                            gestureHudMode = "VOLUME"
                                            gestureHudLabel = "Volume ${(curVol * 100 / maxVol)}%"
                                            hudGeneration++
                                        }
                                    }
                                }
                            )
                        }
                )
            }

            // Gesture HUD feedback pill (Brightness, Volume, or Seek step)
            if (gestureHudLabel != null) {
                Surface(
                    color = Color(0xCC060E1F),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val iconVec = when (gestureHudMode) {
                            "BRIGHTNESS" -> Icons.Filled.BrightnessHigh
                            "VOLUME" -> Icons.AutoMirrored.Filled.VolumeUp
                            else -> Icons.Filled.Schedule
                        }
                        Icon(
                            imageVector = iconVec,
                            contentDescription = null,
                            tint = tokens.playAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = gestureHudLabel!!,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                }
            }

            // Locked-screen unlock trigger pill
            if (isScreenLocked && showUnlockPill) {
                Surface(
                    onClick = {
                        isScreenLocked = false
                        showUnlockPill = false
                        showOverlay = true
                    },
                    color = Color(0xD9060E1F),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 20.dp)
                        .testTag("live_player_unlock")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, tint = tokens.playAccent, modifier = Modifier.size(18.dp))
                        Text("Screen locked • Tap to unlock", style = MaterialTheme.typography.labelLarge, color = Color.White)
                    }
                }
            }

            // Buffering / Failover overlay (non-blocking w/ Cancel, Retry & Change server)
            if (playbackState.status == PlaybackStatus.PREPARING || playbackState.status == PlaybackStatus.BUFFERING) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x99060E1F)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = tokens.playAccent)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = playbackState.diagnosticsSummary ?: "Connecting to live stream...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (playbackState.totalSources > 1) {
                                TextButton(onClick = { showChangeServerSheet = true }) {
                                    Text("Change server", color = tokens.playAccent)
                                }
                            }
                            TextButton(onClick = {
                                if (playbackState.isFailoverInProgress) onCancelFailover() else onClose()
                            }) {
                                Text("Cancel", color = Color.White)
                            }
                        }
                    }
                }
            }

            // Error recovery overlay
            if (playbackState.status == PlaybackStatus.ERROR) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xD9060E1F))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Filled.Tv,
                            contentDescription = null,
                            tint = tokens.liveBadge,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = playbackState.errorMessage ?: "Stream unavailable",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            maxLines = 3
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onRetry,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = tokens.playAccent,
                                    contentColor = tokens.onPlayAccent
                                )
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retry")
                            }
                            if (playbackState.totalSources > 1) {
                                OutlinedButton(onClick = { showChangeServerSheet = true }) {
                                    Text("Change server", color = tokens.playAccent)
                                }
                            } else {
                                OutlinedButton(onClick = onTryAnotherStation) {
                                    Text("Next Station", color = Color.White)
                                }
                            }
                        }
                    }
                }
            }

            // Tap-to-reveal HUD Overlay
            AnimatedVisibility(
                visible = showOverlay && !isScreenLocked && playbackState.status != PlaybackStatus.ERROR,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xB3000000), Color.Transparent, Color(0xCC000000))
                            )
                        )
                        .padding(12.dp)
                ) {
                    // Top bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            val badgeText = when {
                                playbackState.isBehindLiveEdge -> "${playbackState.liveEdgeLagSeconds}s behind"
                                playbackState.liveCapabilityMode == LiveCapabilityMode.LOCAL_TIMESHIFT ->
                                    "LIVE • TS ${playbackState.timeShiftBufferedSeconds}s"
                                playbackState.liveCapabilityMode == LiveCapabilityMode.PROVIDER_DVR -> "LIVE • DVR"
                                playbackState.timeShiftBypassReason != null -> "LIVE ONLY"
                                else -> "LIVE"
                            }
                            val badgeColor = if (playbackState.isBehindLiveEdge) tokens.selectionAccent else tokens.liveBadge
                            Surface(
                                color = badgeColor,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (playbackState.isBehindLiveEdge) tokens.onSelectionAccent else tokens.onLiveBadge,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(
                                modifier = Modifier.clickable(enabled = nowAndNextPrograms.isNotEmpty()) {
                                    showChannelEpgSheet = true
                                }
                            ) {
                                Text(
                                    text = channel.channel.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subLine = nowAndNextPrograms.firstOrNull()?.let { "Now: ${it.title}" }
                                    ?: playbackState.timeShiftBypassReason
                                if (!subLine.isNullOrBlank()) {
                                    Text(
                                        text = subLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.playAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (playbackState.hasPreviousChannel) {
                                IconButton(
                                    onClick = onSwitchPreviousChannel,
                                    modifier = Modifier.testTag("live_player_previous_channel")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.History,
                                        contentDescription = "Previous channel: ${playbackState.previousChannelName}",
                                        tint = tokens.playAccent
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    aspectMode = when (aspectMode) {
                                        AspectResizeOption.FIT -> AspectResizeOption.FILL
                                        AspectResizeOption.FILL -> AspectResizeOption.ORIGINAL
                                        AspectResizeOption.ORIGINAL -> AspectResizeOption.FIT
                                    }
                                    gestureHudMode = "SEEK"
                                    gestureHudLabel = "Aspect: ${aspectMode.label}"
                                    hudGeneration++
                                },
                                modifier = Modifier.testTag("live_player_aspect")
                            ) {
                                Icon(Icons.Filled.AspectRatio, contentDescription = "Aspect ratio (${aspectMode.label})", tint = Color.White)
                            }
                            if (playbackState.totalSources > 1) {
                                IconButton(
                                    onClick = { showChangeServerSheet = true },
                                    modifier = Modifier.testTag("live_player_change_server")
                                ) {
                                    Icon(Icons.Filled.Dns, contentDescription = "Change server", tint = Color.White)
                                }
                            }
                            IconButton(
                                onClick = {
                                    isScreenLocked = true
                                    showOverlay = false
                                    showUnlockPill = true
                                },
                                modifier = Modifier.testTag("live_player_lock")
                            ) {
                                Icon(Icons.Filled.LockOpen, contentDescription = "Lock screen controls", tint = Color.White)
                            }
                            if (isFullscreen) {
                                IconButton(onClick = { showChannelDrawer = !showChannelDrawer }) {
                                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Channel drawer", tint = Color.White)
                                }
                            }
                            IconButton(onClick = onEnterPip) {
                                Icon(Icons.Filled.PictureInPictureAlt, contentDescription = "Picture in picture", tint = Color.White)
                            }
                            IconButton(onClick = { showSettingsSheet = true }) {
                                Icon(Icons.Filled.HighQuality, contentDescription = "Quality, audio and captions", tint = Color.White)
                            }
                            IconButton(
                                onClick = onClose,
                                modifier = Modifier.testTag("live_player_close")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Close live player", tint = Color.White)
                            }
                        }
                    }

                    // Center Transport Row: [-Xs]  [Play/Pause]  [+Xs]
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        if (canSeekBackward) {
                            Surface(
                                onClick = {
                                    onSeekRelative(-seekStepSec * 1000L)
                                    gestureHudMode = "SEEK"
                                    gestureHudLabel = "-${seekStepSec}s"
                                    hudGeneration++
                                },
                                color = Color(0x99060E1F),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.testTag("live_player_seek_back")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.FastRewind, contentDescription = "Rewind $seekStepSec seconds", tint = Color.White, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("${seekStepSec}s", style = MaterialTheme.typography.labelMedium, color = Color.White)
                                }
                            }
                        }

                        Surface(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            color = tokens.playAccent.copy(alpha = 0.92f),
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("live_player_play_pause")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                val playing = playbackState.status == PlaybackStatus.PLAYING
                                Icon(
                                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (playing) "Pause" else "Play",
                                    tint = tokens.onPlayAccent,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        if (canSeekBackward) {
                            Surface(
                                onClick = {
                                    if (canSeekForward) {
                                        onSeekRelative(seekStepSec * 1000L)
                                        gestureHudMode = "SEEK"
                                        gestureHudLabel = "+${seekStepSec}s"
                                        hudGeneration++
                                    }
                                },
                                color = if (canSeekForward) Color(0x99060E1F) else Color(0x44060E1F),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.testTag("live_player_seek_forward")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${seekStepSec}s", style = MaterialTheme.typography.labelMedium, color = if (canSeekForward) Color.White else Color.Gray)
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Icon(Icons.Filled.FastForward, contentDescription = "Forward $seekStepSec seconds", tint = if (canSeekForward) Color.White else Color.Gray, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    // Bottom bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isFullscreen && filteredChannels.size > 1) {
                                val currentIdx = filteredChannels.indexOfFirst { it.channel.channelKey == channel.channel.channelKey }
                                IconButton(
                                    onClick = {
                                        val prev = if (currentIdx > 0) filteredChannels[currentIdx - 1] else filteredChannels.last()
                                        onSelectChannel(prev)
                                    }
                                ) {
                                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous list channel", tint = Color.White)
                                }
                                IconButton(
                                    onClick = {
                                        val next = if (currentIdx in 0 until filteredChannels.lastIndex) filteredChannels[currentIdx + 1] else filteredChannels.first()
                                        onSelectChannel(next)
                                    }
                                ) {
                                    Icon(Icons.Filled.SkipNext, contentDescription = "Next list channel", tint = Color.White)
                                }
                            }
                            if (playbackState.isBehindLiveEdge) {
                                Surface(
                                    onClick = onGoLive,
                                    color = tokens.playAccent,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.testTag("live_player_go_live")
                                ) {
                                    Text(
                                        text = "Go live",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = tokens.onPlayAccent,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = "${channel.channel.countryName} • ${channel.channel.primaryGroup}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFD5E1F5),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (nowAndNextPrograms.isNotEmpty()) {
                                TextButton(onClick = { showChannelEpgSheet = true }) {
                                    Text("EPG", style = MaterialTheme.typography.labelLarge, color = tokens.playAccent)
                                }
                            }
                            IconButton(onClick = onClose) {
                                Icon(Icons.Filled.Stop, contentDescription = "Stop stream", tint = Color.White)
                            }
                            IconButton(
                                onClick = { onToggleFullscreen(!isFullscreen) },
                                modifier = Modifier.testTag("live_player_fullscreen")
                            ) {
                                Icon(
                                    imageVector = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                                    contentDescription = if (isFullscreen) "Exit fullscreen" else "Fullscreen",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }

            // Landscape channel drawer
            if (isFullscreen && showChannelDrawer) {
                Surface(
                    color = tokens.scrim,
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(300.dp)
                        .align(Alignment.CenterEnd)
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Channels", style = MaterialTheme.typography.titleMedium, color = Color.White)
                            IconButton(onClick = { showChannelDrawer = false }) {
                                Icon(Icons.Filled.Close, contentDescription = "Close drawer", tint = Color.White)
                            }
                        }
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            items(filteredChannels, key = { it.channel.channelKey }) { item ->
                                val selected = item.channel.channelKey == channel.channel.channelKey
                                Surface(
                                    onClick = {
                                        onSelectChannel(item)
                                        showChannelDrawer = false
                                    },
                                    color = if (selected) tokens.selectionAccent else Color(0x33FFFFFF),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ChannelLogoBadge(name = item.channel.name, logoUrl = item.channel.logoUrl, size = 38.dp, cornerRadius = 8.dp)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = item.channel.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Dedicated "Change Server" Bottom Sheet with Automatic, Quality & Health Metrics, and Remember selection
    if (showChangeServerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChangeServerSheet = false },
            containerColor = tokens.elevatedSurface,
            contentColor = tokens.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .testTag("change_server_sheet"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Change Server", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Weighted ranking prioritizes fast startup, reliability, and low buffering.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Remember my source for this station", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = rememberServerChoice,
                        onCheckedChange = { rememberServerChoice = it }
                    )
                }

                // Automatic (top ranked)
                Surface(
                    onClick = {
                        onSelectLiveSourceRemember(0, false)
                        showChangeServerSheet = false
                    },
                    color = tokens.cardSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = playbackState.currentSourceIndex == 0 &&
                                playbackState.rankedEndpoints.firstOrNull()?.isUserPreferred != true,
                            onClick = {
                                onSelectLiveSourceRemember(0, false)
                                showChangeServerSheet = false
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Automatic (Recommended)", style = MaterialTheme.typography.titleSmall)
                            Text("Clears pinned server & chooses highest-ranked source", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                        }
                    }
                }

                playbackState.rankedEndpoints.forEachIndexed { idx, ep ->
                    val rateLabel = ep.successRate?.let { "${(it * 100).toInt()}% reliable" } ?: "Untested"
                    val kbpsLabel = ep.measuredBitrateKbps.takeIf { it > 0 }?.let { "${it} kbps" }
                    val protoLabel = if (ep.stream.isHls) "HLS" else "Stream"
                    Surface(
                        onClick = {
                            onSelectLiveSourceRemember(idx, rememberServerChoice)
                            showChangeServerSheet = false
                        },
                        color = tokens.cardSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = idx == playbackState.currentSourceIndex,
                                onClick = {
                                    onSelectLiveSourceRemember(idx, rememberServerChoice)
                                    showChangeServerSheet = false
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = listOfNotNull(
                                        ep.stream.sourceLabel.ifBlank { "Source ${idx + 1}" },
                                        ep.stream.qualityLabel,
                                        if (ep.isUserPreferred) "Pinned" else null
                                    ).joinToString(" • "),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = tokens.textPrimary
                                )
                                Text(
                                    text = listOfNotNull(protoLabel, rateLabel, kbpsLabel).joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.textSecondary
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }

    // Channel Now / Next EPG Sheet
    if (showChannelEpgSheet) {
        ModalBottomSheet(
            onDismissRequest = { showChannelEpgSheet = false },
            containerColor = tokens.elevatedSurface,
            contentColor = tokens.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("${channel.channel.name} Schedule", style = MaterialTheme.typography.titleLarge)
                if (nowAndNextPrograms.isEmpty()) {
                    Text("No EPG schedule available for this channel.", style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
                } else {
                    nowAndNextPrograms.forEachIndexed { idx, prog ->
                        Surface(color = tokens.cardSurface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = if (idx == 0) "NOW • ${formatProgWindow(prog.startEpochMs, prog.endEpochMs)}" else "NEXT • ${formatProgWindow(prog.startEpochMs, prog.endEpochMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.playAccent
                                )
                                Text(prog.title, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                prog.description?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = tokens.elevatedSurface,
            contentColor = tokens.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Stream Options", style = MaterialTheme.typography.titleLarge)

                if (playbackState.videoQualities.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.DataSaverOn, contentDescription = null, tint = tokens.playAccent)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Data-saver cap", style = MaterialTheme.typography.titleSmall)
                                Text("Limits stream bandwidth to ~850 kbps", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                            }
                        }
                        Switch(
                            checked = playbackState.dataSaverEnabled,
                            onCheckedChange = onToggleDataSaver
                        )
                    }

                    Text("Video Quality", style = MaterialTheme.typography.titleSmall)
                    val anySelected = playbackState.videoQualities.any { it.isSelected }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onResetVideoQualityAuto()
                                showSettingsSheet = false
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = !anySelected && !playbackState.dataSaverEnabled, onClick = {
                            onResetVideoQualityAuto()
                            showSettingsSheet = false
                        })
                        Text("Auto (Recommended)", style = MaterialTheme.typography.bodyLarge)
                    }
                    playbackState.videoQualities.forEach { q ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectTrack(q)
                                    showSettingsSheet = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = q.isSelected, onClick = {
                                onSelectTrack(q)
                                showSettingsSheet = false
                            })
                            Text(q.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                } else {
                    Text(
                        "Quality: Auto (single stream variant published)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                }

                if (playbackState.audioTracks.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Audiotrack, contentDescription = null, tint = tokens.selectionAccent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Audio Tracks", style = MaterialTheme.typography.titleSmall)
                    }
                    playbackState.audioTracks.forEach { audio ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectTrack(audio)
                                    showSettingsSheet = false
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = audio.isSelected, onClick = {
                                onSelectTrack(audio)
                                showSettingsSheet = false
                            })
                            Text(audio.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                if (playbackState.subtitleTracks.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ClosedCaption, contentDescription = null, tint = tokens.selectionAccent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Captions", style = MaterialTheme.typography.titleSmall)
                    }
                    playbackState.subtitleTracks.forEach { cc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectTrack(cc)
                                    showSettingsSheet = false
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = cc.isSelected, onClick = {
                                onSelectTrack(cc)
                                showSettingsSheet = false
                            })
                            Text(cc.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                if (playbackState.sourceLabels.size > 1) {
                    OutlinedButton(
                        onClick = {
                            showSettingsSheet = false
                            showChangeServerSheet = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Change Server (${playbackState.sourceLabels.size} sources)")
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
