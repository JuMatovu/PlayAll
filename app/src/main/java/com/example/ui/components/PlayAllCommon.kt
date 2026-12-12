package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.example.playback.ActiveMediaKind
import com.example.playback.PlaybackStatus
import com.example.playback.PlaybackUiState
import com.example.ui.theme.LocalPlayAllTokens
import java.util.Locale

@Composable
fun PlayAllCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    elevated: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val bg = if (elevated) tokens.elevatedSurface else tokens.cardSurface
    val border = BorderStroke(
        width = if (tokens.useGlassEffect) 1.dp else 0.75.dp,
        color = tokens.glassHighlightBorder.copy(alpha = if (tokens.useGlassEffect) 0.65f else 0.35f)
    )
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = bg,
            contentColor = tokens.textPrimary,
            border = border,
            tonalElevation = if (elevated) 4.dp else 1.dp
        ) {
            content()
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = bg,
            contentColor = tokens.textPrimary,
            border = border,
            tonalElevation = if (elevated) 4.dp else 1.dp
        ) {
            content()
        }
    }
}

@Composable
fun ChannelLogoBadge(
    name: String,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    cornerRadius: Dp = 14.dp
) {
    val tokens = LocalPlayAllTokens.current
    val initials = name.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifEmpty { "TV" }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(tokens.logoBackplate)
            .border(0.75.dp, tokens.glassHighlightBorder.copy(alpha = 0.25f), RoundedCornerShape(cornerRadius))
            .padding(6.dp),
        contentAlignment = Alignment.Center
    ) {
        if (!logoUrl.isNullOrBlank()) {
            SubcomposeAsyncImage(
                model = logoUrl,
                contentDescription = "$name logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                error = {
                    InitialsFallback(initials = initials, accent = tokens.selectionAccent)
                },
                loading = {
                    InitialsFallback(initials = initials, accent = tokens.selectionAccent)
                }
            )
        } else {
            InitialsFallback(initials = initials, accent = tokens.selectionAccent)
        }
    }
}

@Composable
private fun InitialsFallback(initials: String, accent: Color) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = accent
        )
    }
}

@Composable
fun PlayAllCompactHeader(
    title: String = "PlayAll",
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val tokens = LocalPlayAllTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(tokens.selectionAccent, tokens.playAccent)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color(0xFF071021),
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun PersistentMiniPlayer(
    playbackState: PlaybackUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (playbackState.activeKind == ActiveMediaKind.NONE || playbackState.status == PlaybackStatus.IDLE) return

    val tokens = LocalPlayAllTokens.current
    val progress = if (!playbackState.isLive && playbackState.durationMs > 0L) {
        (playbackState.currentPositionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("persistent_mini_player")
            .clickable(onClick = onExpand),
        shape = RoundedCornerShape(18.dp),
        color = tokens.elevatedSurface,
        border = BorderStroke(1.dp, tokens.glassHighlightBorder.copy(alpha = 0.55f)),
        tonalElevation = 6.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.selectionAccent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    val icon = when (playbackState.activeKind) {
                        ActiveMediaKind.LIVE_TV -> Icons.Filled.LiveTv
                        ActiveMediaKind.AUDIO -> Icons.Filled.MusicNote
                        ActiveMediaKind.VIDEO -> Icons.Filled.Videocam
                        ActiveMediaKind.NONE -> Icons.Filled.PlayArrow
                    }
                    if (!playbackState.artworkUri.isNullOrBlank() && playbackState.activeKind != ActiveMediaKind.LIVE_TV) {
                        SubcomposeAsyncImage(
                            model = playbackState.artworkUri,
                            contentDescription = playbackState.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            error = {
                                Icon(icon, contentDescription = null, tint = tokens.playAccent)
                            }
                        )
                    } else {
                        Icon(icon, contentDescription = null, tint = tokens.playAccent)
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (playbackState.isLive) {
                            Surface(
                                color = tokens.liveBadge,
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                Text(
                                    text = "LIVE",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = tokens.onLiveBadge,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            text = playbackState.title.ifBlank { "Playing" },
                            style = MaterialTheme.typography.titleSmall,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = when {
                            playbackState.status == PlaybackStatus.BUFFERING || playbackState.status == PlaybackStatus.PREPARING ->
                                playbackState.diagnosticsSummary ?: "Buffering..."
                            playbackState.status == PlaybackStatus.ERROR ->
                                playbackState.errorMessage ?: "Stream error"
                            else -> playbackState.subtitle.ifBlank { "Tap to open player" }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (playbackState.status == PlaybackStatus.ERROR) tokens.liveBadge else tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (playbackState.status == PlaybackStatus.BUFFERING || playbackState.status == PlaybackStatus.PREPARING) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(20.dp),
                        strokeWidth = 2.dp,
                        color = tokens.playAccent
                    )
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("mini_player_play_pause")
                ) {
                    val isPlaying = playbackState.status == PlaybackStatus.PLAYING
                    Surface(
                        shape = CircleShape,
                        color = tokens.playAccent,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = tokens.onPlayAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onStop,
                    modifier = Modifier.testTag("mini_player_stop")
                ) {
                    Icon(
                        imageVector = if (playbackState.isLive) Icons.Filled.Stop else Icons.Filled.Close,
                        contentDescription = "Stop playback",
                        tint = tokens.textSecondary
                    )
                }
            }

            if (!playbackState.isLive && playbackState.durationMs > 0L) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = tokens.playAccent,
                    trackColor = tokens.glassHighlightBorder.copy(alpha = 0.2f)
                )
            }
        }
    }
}

fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%d:%02d", mins, secs)
    }
}
