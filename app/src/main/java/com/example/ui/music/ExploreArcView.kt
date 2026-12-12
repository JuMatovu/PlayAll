package com.example.ui.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.data.media.AudioTrackItem
import com.example.ui.components.PlayAllCard
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LocalPlayAllTokens
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Music -> Explore:
 * Circular covers follow a vertical arc; the centered item straightens into a highlighted row
 * with a lime Play pill. Snaps after scroll. Selection previews details without replacing
 * active playback until Play is tapped. Includes an accessible normal list toggle for large
 * text and reduced motion.
 */
@Composable
fun ExploreArcView(
    tracks: List<AudioTrackItem>,
    favoriteUris: Set<String>,
    useNormalList: Boolean,
    onToggleNormalList: (Boolean) -> Unit,
    onPlayTrack: (AudioTrackItem, Int) -> Unit,
    onPlayNext: (AudioTrackItem) -> Unit,
    onToggleFavorite: (AudioTrackItem) -> Unit,
    bottomPadding: Dp
) {
    val tokens = LocalPlayAllTokens.current
    val fontScale = LocalDensity.current.fontScale
    val effectiveListMode = useNormalList || fontScale >= 1.35f

    if (tracks.isEmpty()) return

    var previewIndex by remember(tracks.size) { mutableIntStateOf(0) }
    val safePreviewTrack = tracks.getOrElse(previewIndex) { tracks.first() }

    Column(modifier = Modifier.fillMaxSize()) {
        // Preview & Mode Header (does NOT interrupt active playback!)
        PlayAllCard(
            elevated = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularCoverArt(artworkUri = safePreviewTrack.artworkUri, title = safePreviewTrack.title, size = 46.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PREVIEWING",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.playAccent
                    )
                    Text(
                        text = safePreviewTrack.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${safePreviewTrack.artist} • ${formatDurationMs(safePreviewTrack.durationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { onPlayNext(safePreviewTrack) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                        contentDescription = "Play next",
                        tint = tokens.textPrimary
                    )
                }
                IconButton(onClick = { onToggleFavorite(safePreviewTrack) }) {
                    val fav = safePreviewTrack.uri in favoriteUris
                    Icon(
                        imageVector = if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (fav) tokens.playAccent else tokens.textSecondary
                    )
                }
                IconButton(
                    onClick = { onToggleNormalList(!useNormalList) },
                    modifier = Modifier.testTag("explore_list_mode_toggle")
                ) {
                    Icon(
                        imageVector = if (effectiveListMode) Icons.Filled.ViewAgenda else Icons.Filled.ViewList,
                        contentDescription = if (effectiveListMode) "Arc view" else "Normal list view",
                        tint = tokens.selectionAccent
                    )
                }
            }
        }

        if (effectiveListMode) {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 6.dp,
                    bottom = bottomPadding + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(tracks, key = { _, item -> item.uri }) { idx, track ->
                    val isSelected = idx == previewIndex
                    PlayAllCard(
                        elevated = isSelected,
                        onClick = { previewIndex = idx }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularCoverArt(artworkUri = track.artworkUri, title = track.title, size = 48.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.artist} • ${track.album}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { onPlayTrack(track, idx) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = tokens.playAccent,
                                    contentColor = tokens.onPlayAccent
                                ),
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Play", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        } else {
            val listState = rememberLazyListState()
            val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
            val coroutineScope = rememberCoroutineScope()

            val centeredIndex by remember {
                derivedStateOf {
                    val layout = listState.layoutInfo
                    val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
                    layout.visibleItemsInfo.minByOrNull { item ->
                        abs((item.offset + item.size / 2) - viewportCenter)
                    }?.index ?: 0
                }
            }

            LaunchedEffect(centeredIndex) {
                if (centeredIndex in tracks.indices) {
                    previewIndex = centeredIndex
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val verticalPad = (maxHeight / 2) - 48.dp
                LazyColumn(
                    state = listState,
                    flingBehavior = snapFling,
                    contentPadding = PaddingValues(
                        top = verticalPad.coerceAtLeast(16.dp),
                        bottom = (verticalPad + bottomPadding).coerceAtLeast(90.dp),
                        start = 16.dp,
                        end = 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(tracks, key = { _, t -> t.uri }) { idx, track ->
                        val layoutInfo = listState.layoutInfo
                        val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }
                        val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
                        val normalizedOffset = if (itemInfo != null && layoutInfo.viewportEndOffset > 0) {
                            val itemCenter = itemInfo.offset + itemInfo.size / 2f
                            ((itemCenter - viewportCenter) / (layoutInfo.viewportEndOffset / 2f)).coerceIn(-1.2f, 1.2f)
                        } else {
                            if (idx == centeredIndex) 0f else 0.7f
                        }

                        val isCentered = idx == centeredIndex
                        val arcCurveDp = (1f - (normalizedOffset * normalizedOffset)).coerceIn(0f, 1f) * 34f
                        val itemScale = if (isCentered) 1.0f else (0.94f - abs(normalizedOffset) * 0.08f).coerceIn(0.82f, 0.96f)
                        val itemAlpha = if (isCentered) 1.0f else (0.88f - abs(normalizedOffset) * 0.35f).coerceIn(0.45f, 0.9f)

                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = if (isCentered) tokens.elevatedSurface else tokens.cardSurface.copy(alpha = 0.72f),
                            border = BorderStroke(
                                width = if (isCentered) 1.5.dp else 0.75.dp,
                                color = if (isCentered) tokens.selectionAccent else tokens.glassHighlightBorder.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationX = arcCurveDp * density * 0.55f
                                    scaleX = itemScale
                                    scaleY = itemScale
                                    alpha = itemAlpha
                                }
                                .clickable {
                                    previewIndex = idx
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(idx)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularCoverArt(
                                    artworkUri = track.artworkUri,
                                    title = track.title,
                                    size = if (isCentered) 62.dp else 52.dp,
                                    ringColor = if (isCentered) tokens.playAccent else null
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = if (isCentered) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${track.artist} • ${formatDurationMs(track.durationMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isCentered) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Button(
                                        onClick = { onPlayTrack(track, idx) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = tokens.playAccent,
                                            contentColor = tokens.onPlayAccent
                                        ),
                                        shape = RoundedCornerShape(999.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                        modifier = Modifier.testTag("explore_play_pill")
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Play", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CircularCoverArt(
    artworkUri: String?,
    title: String,
    size: Dp,
    ringColor: androidx.compose.ui.graphics.Color? = null
) {
    val borderMod = if (ringColor != null) {
        Modifier.border(2.dp, ringColor, CircleShape)
    } else {
        Modifier
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .then(borderMod)
            .background(LocalPlayAllTokens.current.elevatedSurface)
    ) {
        if (!artworkUri.isNullOrBlank()) {
            SubcomposeAsyncImage(
                model = artworkUri,
                contentDescription = "$title cover",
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
                contentDescription = "$title cover",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
