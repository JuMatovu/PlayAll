package com.example.ui.music

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.data.media.LrcParser
import com.example.playback.EqualizerPreset
import com.example.playback.PlayAllPlaybackController
import com.example.playback.PlaybackStatus
import com.example.playback.PlaybackUiState
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LocalPlayAllTokens
import com.example.ui.theme.NowPlayingLayout
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playbackState: PlaybackUiState,
    playbackController: PlayAllPlaybackController,
    currentLayout: NowPlayingLayout,
    onSelectLayout: (NowPlayingLayout) -> Unit,
    isFavorite: Boolean,
    reducedMotion: Boolean,
    onToggleFavorite: () -> Unit,
    onImportLyrics: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    var showQueueSheet by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }

    val lrcPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportLyrics(uri)
    }

    BackHandler(enabled = true) {
        when {
            showQueueSheet -> showQueueSheet = false
            showToolsSheet -> showToolsSheet = false
            else -> onDismiss()
        }
    }

    Surface(
        color = tokens.canvas,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar with Dismiss, Layout Switcher (Vinyl / Immersive / Lyrics), Tools, Queue
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("now_playing_dismiss")
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Close Now Playing", tint = tokens.textPrimary)
                }

                SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    NowPlayingLayout.entries.forEachIndexed { idx, layout ->
                        SegmentedButton(
                            selected = currentLayout == layout,
                            onClick = { onSelectLayout(layout) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = NowPlayingLayout.entries.size),
                            label = { Text(layout.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("layout_tab_${layout.name}")
                        )
                    }
                }

                IconButton(onClick = { showToolsSheet = true }) {
                    Icon(Icons.Filled.Equalizer, contentDescription = "Equalizer and Sleep Timer", tint = tokens.textPrimary)
                }

                IconButton(onClick = { showQueueSheet = true }) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Playback Queue", tint = tokens.textPrimary)
                }
            }

            when (currentLayout) {
                NowPlayingLayout.VINYL -> {
                    VinylNowPlayingContent(
                        playbackState = playbackState,
                        playbackController = playbackController,
                        isFavorite = isFavorite,
                        reducedMotion = reducedMotion,
                        onToggleFavorite = onToggleFavorite,
                        modifier = Modifier.weight(1f)
                    )
                }
                NowPlayingLayout.IMMERSIVE -> {
                    ImmersiveNowPlayingContent(
                        playbackState = playbackState,
                        playbackController = playbackController,
                        isFavorite = isFavorite,
                        onToggleFavorite = onToggleFavorite,
                        modifier = Modifier.weight(1f)
                    )
                }
                NowPlayingLayout.LYRICS -> {
                    LyricsNowPlayingContent(
                        playbackState = playbackState,
                        playbackController = playbackController,
                        onImportLyrics = {
                            lrcPicker.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = tokens.elevatedSurface,
            contentColor = tokens.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text("Up Next (${playbackState.queue.size})", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(playbackState.queue) { idx, item ->
                        val active = idx == playbackState.queueIndex
                        Surface(
                            color = if (active) tokens.selectionAccent.copy(alpha = 0.25f) else tokens.cardSurface,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playbackController.playAudioQueue(playbackState.queue, startIndex = idx)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (active) tokens.playAccent else tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (idx > 0) {
                                    IconButton(onClick = { playbackController.moveQueueItem(idx, idx - 1) }) {
                                        Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up", tint = tokens.textSecondary)
                                    }
                                }
                                if (idx < playbackState.queue.lastIndex) {
                                    IconButton(onClick = { playbackController.moveQueueItem(idx, idx + 1) }) {
                                        Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down", tint = tokens.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showToolsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showToolsSheet = false },
            containerColor = tokens.elevatedSurface,
            contentColor = tokens.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Bedtime, contentDescription = null, tint = tokens.playAccent)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (playbackState.sleepTimerRemainingMs > 0) {
                            "Sleep Timer (${formatDurationMs(playbackState.sleepTimerRemainingMs)} left)"
                        } else "Sleep Timer",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Off", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (mins, label) ->
                        FilterChip(
                            selected = (mins == 0 && playbackState.sleepTimerRemainingMs == 0L),
                            onClick = { playbackController.setSleepTimerMinutes(mins) },
                            label = { Text(label) }
                        )
                    }
                }

                if (playbackState.equalizerAvailable) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Equalizer, contentDescription = null, tint = tokens.selectionAccent)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Equalizer Presets", style = MaterialTheme.typography.titleMedium)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EqualizerPreset.entries.take(3).forEach { preset ->
                            FilterChip(
                                selected = playbackState.equalizerPreset == preset,
                                onClick = { playbackController.setEqualizerPreset(preset) },
                                label = { Text(preset.label, maxLines = 1) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EqualizerPreset.entries.drop(3).forEach { preset ->
                            FilterChip(
                                selected = playbackState.equalizerPreset == preset,
                                onClick = { playbackController.setEqualizerPreset(preset) },
                                label = { Text(preset.label, maxLines = 1) }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

/**
 * Vinyl Layout (Music disc reference):
 * Black grooved disc, circular artwork label, smooth rotation while playing, freezes at exact
 * angle when paused, stops frame work offscreen, and animated tonearm on play/pause.
 */
@Composable
private fun VinylNowPlayingContent(
    playbackState: PlaybackUiState,
    playbackController: PlayAllPlaybackController,
    isFavorite: Boolean,
    reducedMotion: Boolean,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalPlayAllTokens.current
    val isPlaying = playbackState.status == PlaybackStatus.PLAYING
    var rotationAngle by remember { mutableFloatStateOf(0f) }
    var isResumed by remember { mutableStateOf(true) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            isResumed = event.targetState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(isPlaying, isResumed, reducedMotion) {
        if (!isPlaying || !isResumed || reducedMotion) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val deltaSec = (nanos - lastNanos) / 1_000_000_000f
                    rotationAngle = (rotationAngle + deltaSec * 24f) % 360f
                }
                lastNanos = nanos
            }
        }
    }

    val tonearmAngle by animateFloatAsState(
        targetValue = if (isPlaying) 24f else 4f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 420),
        label = "tonearm"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(4.dp))

        // Vinyl Turntable + Tonearm
        Box(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .aspectRatio(1f),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = rotationAngle }
            ) {
                val radius = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                // Outer vinyl rim
                drawCircle(color = Color(0xFF0A0B0E), radius = radius, center = center)
                // Concentric grooves
                for (i in 1..14) {
                    val grooveR = radius * (0.44f + i * 0.037f)
                    drawCircle(
                        color = if (i % 3 == 0) Color(0xFF232732) else Color(0xFF151820),
                        radius = grooveR,
                        center = center,
                        style = Stroke(width = 1.4f)
                    )
                }
                // Subtle specular sheen
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(Color.Transparent, Color(0x28FFFFFF), Color.Transparent, Color(0x1EFFFFFF), Color.Transparent)
                    ),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = radius * 0.45f),
                    topLeft = Offset(center.x - radius * 0.72f, center.y - radius * 0.72f),
                    size = Size(radius * 1.44f, radius * 1.44f)
                )
            }

            // Rotating center artwork label
            Box(
                modifier = Modifier
                    .fillMaxSize(0.42f)
                    .clip(CircleShape)
                    .graphicsLayer { rotationZ = rotationAngle },
                contentAlignment = Alignment.Center
            ) {
                CircularCoverArt(
                    artworkUri = playbackState.artworkUri,
                    title = playbackState.title,
                    size = 140.dp,
                    ringColor = tokens.playAccent
                )
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(tokens.canvas)
                )
            }

            // Tonearm Pivot & Needle
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pivot = Offset(size.width * 0.90f, size.height * 0.12f)
                drawCircle(color = Color(0xFFB5C4DF), radius = 14f, center = pivot)
                rotate(degrees = tonearmAngle, pivot = pivot) {
                    drawLine(
                        color = Color(0xFFDCE7FA),
                        start = pivot,
                        end = Offset(pivot.x - size.width * 0.14f, pivot.y + size.height * 0.46f),
                        strokeWidth = 9f,
                        cap = StrokeCap.Round
                    )
                    drawRect(
                        color = tokens.playAccent,
                        topLeft = Offset(pivot.x - size.width * 0.165f, pivot.y + size.height * 0.44f),
                        size = Size(22f, 34f)
                    )
                }
            }
        }

        // Metadata + Linear Scrubber + Transport Controls
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = playbackState.title.ifBlank { "No track selected" },
                style = MaterialTheme.typography.headlineSmall,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = playbackState.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(14.dp))

            LinearTrackSlider(
                positionMs = playbackState.currentPositionMs,
                durationMs = playbackState.durationMs,
                onSeek = { playbackController.seekTo(it) }
            )

            Spacer(modifier = Modifier.height(12.dp))

            TransportControlsRow(
                playbackState = playbackState,
                playbackController = playbackController,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite
            )
        }
    }
}

/**
 * Immersive Layout (Player buttons reference):
 * Artwork fills upper area, fading into tinted lower control surface, with curved scrubber
 * (+ accessible linear alternative), elapsed/remaining times, large central lime play/pause.
 */
@Composable
private fun ImmersiveNowPlayingContent(
    playbackState: PlaybackUiState,
    playbackController: PlayAllPlaybackController,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalPlayAllTokens.current
    var useLinearScrubber by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        // Upper Artwork fading into canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxSize(0.58f)
                .align(Alignment.TopCenter)
        ) {
            if (!playbackState.artworkUri.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = playbackState.artworkUri,
                    contentDescription = playbackState.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    error = {
                        Image(
                            painter = painterResource(id = R.drawable.img_default_album),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.img_default_album),
                    contentDescription = playbackState.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, tokens.canvas.copy(alpha = 0.65f), tokens.canvas)
                        )
                    )
            )
        }

        // Lower Tinted Control Surface
        Surface(
            color = tokens.cardSurface.copy(alpha = 0.92f),
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            border = BorderStroke(1.dp, tokens.glassHighlightBorder.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playbackState.title.ifBlank { "No track selected" },
                            style = MaterialTheme.typography.headlineSmall,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = playbackState.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { useLinearScrubber = !useLinearScrubber }) {
                        Icon(
                            imageVector = Icons.Filled.LinearScale,
                            contentDescription = "Toggle linear scrubber",
                            tint = tokens.selectionAccent
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (useLinearScrubber) {
                    LinearTrackSlider(
                        positionMs = playbackState.currentPositionMs,
                        durationMs = playbackState.durationMs,
                        onSeek = { playbackController.seekTo(it) }
                    )
                } else {
                    CurvedArcScrubber(
                        positionMs = playbackState.currentPositionMs,
                        durationMs = playbackState.durationMs,
                        onSeek = { playbackController.seekTo(it) }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                TransportControlsRow(
                    playbackState = playbackState,
                    playbackController = playbackController,
                    isFavorite = isFavorite,
                    onToggleFavorite = onToggleFavorite
                )
            }
        }
    }
}

@Composable
private fun CurvedArcScrubber(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val remaining = (durationMs - positionMs).coerceAtLeast(0L)

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        if (durationMs > 0L) {
                            val ratio = (offset.x / size.width).coerceIn(0f, 1f)
                            onSeek((ratio * durationMs).toLong())
                        }
                    }
                }
                .pointerInput(durationMs) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        if (durationMs > 0L) {
                            val ratio = (change.position.x / size.width).coerceIn(0f, 1f)
                            onSeek((ratio * durationMs).toLong())
                        }
                    }
                }
        ) {
            val arcWidth = size.width - 24.dp.toPx()
            val left = 12.dp.toPx()
            val arcHeight = size.height * 1.45f
            val top = 8.dp.toPx()

            drawArc(
                color = tokens.glassHighlightBorder.copy(alpha = 0.35f),
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(left, top),
                size = Size(arcWidth, arcHeight),
                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = tokens.playAccent,
                startAngle = 200f,
                sweepAngle = 140f * progress,
                useCenter = false,
                topLeft = Offset(left, top),
                size = Size(arcWidth, arcHeight),
                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
            )

            // Knob position along elliptical arc
            val angleDeg = 200f + 140f * progress
            val rad = angleDeg * (PI / 180.0)
            val cx = left + arcWidth / 2f + (arcWidth / 2f) * cos(rad).toFloat()
            val cy = top + arcHeight / 2f + (arcHeight / 2f) * sin(rad).toFloat()
            drawCircle(color = tokens.playAccent, radius = 9.dp.toPx(), center = Offset(cx, cy))
            drawCircle(color = tokens.onPlayAccent, radius = 3.5.dp.toPx(), center = Offset(cx, cy))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatDurationMs(positionMs), style = MaterialTheme.typography.labelMedium, color = tokens.textSecondary)
            Text("-${formatDurationMs(remaining)}", style = MaterialTheme.typography.labelMedium, color = tokens.textSecondary)
        }
    }
}

@Composable
private fun LinearTrackSlider(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val maxVal = durationMs.coerceAtLeast(1L).toFloat()
    val remaining = (durationMs - positionMs).coerceAtLeast(0L)

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = positionMs.coerceIn(0L, durationMs.coerceAtLeast(1L)).toFloat(),
            onValueChange = { onSeek(it.toLong()) },
            valueRange = 0f..maxVal,
            colors = SliderDefaults.colors(
                thumbColor = tokens.playAccent,
                activeTrackColor = tokens.playAccent,
                inactiveTrackColor = tokens.glassHighlightBorder.copy(alpha = 0.3f)
            )
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatDurationMs(positionMs), style = MaterialTheme.typography.labelMedium, color = tokens.textSecondary)
            Text("-${formatDurationMs(remaining)}", style = MaterialTheme.typography.labelMedium, color = tokens.textSecondary)
        }
    }
}

@Composable
private fun TransportControlsRow(
    playbackState: PlaybackUiState,
    playbackController: PlayAllPlaybackController,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val isPlaying = playbackState.status == PlaybackStatus.PLAYING

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = "Favorite",
                tint = if (isFavorite) tokens.playAccent else tokens.textSecondary
            )
        }
        IconButton(onClick = { playbackController.toggleShuffle() }) {
            Icon(
                imageVector = Icons.Filled.Shuffle,
                contentDescription = "Shuffle",
                tint = if (playbackState.shuffleEnabled) tokens.selectionAccent else tokens.textSecondary
            )
        }
        IconButton(onClick = { playbackController.skipPrevious() }) {
            Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = tokens.textPrimary, modifier = Modifier.size(34.dp))
        }
        Surface(
            onClick = { playbackController.togglePlayPause() },
            shape = CircleShape,
            color = tokens.playAccent,
            modifier = Modifier
                .size(68.dp)
                .testTag("now_playing_play_pause")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = tokens.onPlayAccent,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
        IconButton(onClick = { playbackController.skipNext() }) {
            Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = tokens.textPrimary, modifier = Modifier.size(34.dp))
        }
        IconButton(onClick = { playbackController.cycleRepeatMode() }) {
            val icon = if (playbackState.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat
            val active = playbackState.repeatMode != Player.REPEAT_MODE_OFF
            Icon(
                imageVector = icon,
                contentDescription = "Repeat mode",
                tint = if (active) tokens.selectionAccent else tokens.textSecondary
            )
        }
    }
}

/**
 * Lyrics UI (Lyrics UI reference):
 * Compact artwork, track, artist and pause above a rounded lyric panel.
 * Emphasizes active line, softens surrounding lines, allows manual scroll with
 * "Return to current line", binary-searches active line after seek, tap-to-seek,
 * and supports local .lrc import.
 */
@Composable
private fun LyricsNowPlayingContent(
    playbackState: PlaybackUiState,
    playbackController: PlayAllPlaybackController,
    onImportLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalPlayAllTokens.current
    val lyrics = playbackState.lyrics
    val activeIdx = remember(lyrics, playbackState.currentPositionMs) {
        if (lyrics.isTimed) LrcParser.binarySearchActiveLineIndex(lyrics.lines, playbackState.currentPositionMs)
        else -1
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var manualScrollActive by remember { mutableStateOf(false) }

    val isActiveLineVisible by remember {
        derivedStateOf {
            if (activeIdx < 0) true
            else listState.layoutInfo.visibleItemsInfo.any { it.index == activeIdx }
        }
    }

    LaunchedEffect(activeIdx, manualScrollActive) {
        if (activeIdx >= 0 && !manualScrollActive && lyrics.isTimed) {
            listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            manualScrollActive = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // Compact header bar above rounded lyric panel
        Surface(
            color = tokens.cardSurface,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, tokens.glassHighlightBorder.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularCoverArt(artworkUri = playbackState.artworkUri, title = playbackState.title, size = 46.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playbackState.title.ifBlank { "No Track" },
                        style = MaterialTheme.typography.titleSmall,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = playbackState.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onImportLyrics) {
                    Icon(Icons.Filled.UploadFile, contentDescription = "Import LRC lyrics", tint = tokens.selectionAccent)
                }
                Surface(
                    onClick = { playbackController.togglePlayPause() },
                    shape = CircleShape,
                    color = tokens.playAccent,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        val isPlaying = playbackState.status == PlaybackStatus.PLAYING
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = tokens.onPlayAccent
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Rounded Lyric Panel
        Surface(
            color = tokens.elevatedSurface,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, tokens.glassHighlightBorder.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (lyrics.lines.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Filled.Lyrics, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(40.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("No lyrics loaded for this track", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Import a local .lrc or .txt lyrics file. Imported lyrics stay private on your device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedButton(onClick = onImportLyrics) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import lyrics")
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(lyrics.lines) { idx, line ->
                            val isActive = lyrics.isTimed && idx == activeIdx
                            Text(
                                text = line.text,
                                style = if (isActive) {
                                    MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                                } else {
                                    MaterialTheme.typography.titleMedium
                                },
                                color = when {
                                    isActive -> tokens.playAccent
                                    !lyrics.isTimed -> tokens.textPrimary
                                    else -> tokens.textSecondary.copy(alpha = 0.55f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = line.timeMs != null) {
                                        line.timeMs?.let {
                                            manualScrollActive = false
                                            playbackController.seekTo(it)
                                        }
                                    }
                                    .padding(vertical = 4.dp)
                            )
                        }
                    }
                }

                if (lyrics.isTimed && manualScrollActive && activeIdx >= 0 && !isActiveLineVisible) {
                    Button(
                        onClick = {
                            manualScrollActive = false
                            scope.launch {
                                listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.selectionAccent,
                            contentColor = tokens.onSelectionAccent
                        ),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 16.dp)
                    ) {
                        Text("Return to current line")
                    }
                }
            }
        }
    }
}
