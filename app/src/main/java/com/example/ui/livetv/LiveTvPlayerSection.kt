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
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Refresh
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
import com.example.playback.PlaybackStatus
import com.example.playback.PlaybackUiState
import com.example.playback.TrackChoice
import com.example.ui.components.ChannelLogoBadge
import com.example.ui.theme.LocalPlayAllTokens
import kotlinx.coroutines.delay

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
    onSelectLiveSource: (Int) -> Unit = {}
) {
    val tokens = LocalPlayAllTokens.current
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    var showOverlay by remember { mutableStateOf(true) }
    var showChannelDrawer by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var showUnlockPill by remember { mutableStateOf(false) }
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudIsBrightness by remember { mutableStateOf(true) }
    var brightnessFraction by remember {
        val current = (context as? Activity)?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (current in 0f..1f) current else 0.55f)
    }
    var gestureDragAccum by remember { mutableFloatStateOf(0f) }
    var hudGeneration by remember { mutableIntStateOf(0) }

    // Restore original window brightness override when player unmounts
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

    // Manage orientation cleanly on fullscreen toggle and restore on exit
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

    // Auto-hide controls during smooth playback
    LaunchedEffect(showOverlay, playbackState.status, showChannelDrawer, showSettingsSheet, isScreenLocked) {
        if (showOverlay && playbackState.status == PlaybackStatus.PLAYING && !showChannelDrawer && !showSettingsSheet && !isScreenLocked) {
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
        }
    }

    // Back key hierarchy: Lock -> Drawer -> Fullscreen -> Inline Player
    BackHandler(enabled = true) {
        when {
            isScreenLocked -> showUnlockPill = true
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
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            keepScreenOn = true
                            this.player = player
                        }
                    },
                    update = { pv ->
                        if (pv.player !== player) pv.player = player
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (isScreenLocked) {
                                showUnlockPill = !showUnlockPill
                            } else {
                                showOverlay = !showOverlay
                            }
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
                                        gestureHudIsBrightness = true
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
                                            gestureHudIsBrightness = false
                                            gestureHudLabel = "Volume ${(nextVol * 100 / maxVol)}%"
                                            hudGeneration++
                                        } else {
                                            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                            gestureHudIsBrightness = false
                                            gestureHudLabel = "Volume ${(curVol * 100 / maxVol)}%"
                                            hudGeneration++
                                        }
                                    }
                                }
                            )
                        }
                )
            }

            // Brightness / Volume gesture HUD feedback pill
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
                        Icon(
                            imageVector = if (gestureHudIsBrightness) Icons.Filled.BrightnessHigh else Icons.AutoMirrored.Filled.VolumeUp,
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

            // Buffering / Preparing overlay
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
                        TextButton(onClick = onClose) {
                            Text("Cancel", color = tokens.playAccent)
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
                            OutlinedButton(onClick = onTryAnotherStation) {
                                Text("Next Station", color = Color.White)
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
                            if (playbackState.status == PlaybackStatus.PLAYING) {
                                Surface(
                                    color = tokens.liveBadge,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "LIVE",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = tokens.onLiveBadge,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Column {
                                Text(
                                    text = channel.channel.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (nowAndNextPrograms.isNotEmpty()) {
                                    Text(
                                        text = "Now: ${nowAndNextPrograms.first().title}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.playAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    isScreenLocked = true
                                    showOverlay = false
                                    showUnlockPill = true
                                },
                                modifier = Modifier.testTag("live_player_lock")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LockOpen,
                                    contentDescription = "Lock screen controls",
                                    tint = Color.White
                                )
                            }
                            if (isFullscreen) {
                                IconButton(onClick = { showChannelDrawer = !showChannelDrawer }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.List,
                                        contentDescription = "Channel drawer",
                                        tint = Color.White
                                    )
                                }
                            }
                            IconButton(onClick = onEnterPip) {
                                Icon(
                                    imageVector = Icons.Filled.PictureInPictureAlt,
                                    contentDescription = "Picture in picture",
                                    tint = Color.White
                                )
                            }
                            IconButton(onClick = { showSettingsSheet = true }) {
                                Icon(
                                    imageVector = Icons.Filled.HighQuality,
                                    contentDescription = "Quality, audio and captions",
                                    tint = Color.White
                                )
                            }
                            IconButton(
                                onClick = onClose,
                                modifier = Modifier.testTag("live_player_close")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Close live player",
                                    tint = Color.White
                                )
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
                                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous channel", tint = Color.White)
                                }
                                IconButton(
                                    onClick = {
                                        val next = if (currentIdx in 0 until filteredChannels.lastIndex) filteredChannels[currentIdx + 1] else filteredChannels.first()
                                        onSelectChannel(next)
                                    }
                                ) {
                                    Icon(Icons.Filled.SkipNext, contentDescription = "Next channel", tint = Color.White)
                                }
                            }
                            if (playbackState.isBehindLiveEdge) {
                                Surface(
                                    onClick = onGoLive,
                                    color = tokens.playAccent,
                                    shape = RoundedCornerShape(999.dp)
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
                                    color = Color(0xFFD5E1F5)
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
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
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ChannelLogoBadge(
                                            name = item.channel.name,
                                            logoUrl = item.channel.logoUrl,
                                            size = 38.dp,
                                            cornerRadius = 8.dp
                                        )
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
                    Text("Alternative Authorized Sources", style = MaterialTheme.typography.titleSmall)
                    playbackState.sourceLabels.forEachIndexed { idx, label ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectLiveSource(idx)
                                    showSettingsSheet = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = idx == playbackState.currentSourceIndex,
                                onClick = {
                                    onSelectLiveSource(idx)
                                    showSettingsSheet = false
                                }
                            )
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
