package com.example.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BroadcastOnPersonal
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.iptv.IptvDirectoryRepository
import com.example.data.local.AudioTrackStatEntity
import com.example.data.local.ChannelWithStreams
import com.example.data.local.FavoriteChannelEntity
import com.example.data.local.VideoProgressEntity
import com.example.data.local.WatchHistoryEntity
import com.example.data.media.AudioTrackItem
import com.example.data.media.VideoMediaItem
import com.example.ui.components.ChannelLogoBadge
import com.example.ui.components.PlayAllCard
import com.example.ui.components.PlayAllCompactHeader
import com.example.ui.components.formatDurationMs
import com.example.ui.music.CircularCoverArt
import com.example.ui.theme.LocalPlayAllTokens

@Composable
fun HomeScreen(
    iptvRepository: IptvDirectoryRepository,
    hasSeenWelcome: Boolean,
    onDismissWelcome: () -> Unit,
    watchHistory: List<WatchHistoryEntity>,
    favorites: List<FavoriteChannelEntity>,
    continueWatching: List<VideoProgressEntity>,
    recentlyPlayedAudio: List<AudioTrackStatEntity>,
    allAudioTracks: List<AudioTrackItem>,
    allVideos: List<VideoMediaItem>,
    onOpenLiveTv: () -> Unit,
    onWatchStationKey: (String) -> Unit,
    onOpenChannel: (ChannelWithStreams) -> Unit,
    onOpenMusicSetup: () -> Unit,
    onOpenVideosSetup: () -> Unit,
    onPlayAudioTrack: (AudioTrackItem) -> Unit,
    onPlayVideoUri: (String, Long) -> Unit,
    bottomContentPadding: Dp
) {
    val tokens = LocalPlayAllTokens.current
    var searchQuery by remember { mutableStateOf("") }
    var matchedChannels by remember { mutableStateOf<List<ChannelWithStreams>>(emptyList()) }

    LaunchedEffect(searchQuery) {
        matchedChannels = if (searchQuery.isBlank()) emptyList() else iptvRepository.searchChannels(searchQuery)
    }

    val matchedAudio = remember(searchQuery, allAudioTracks) {
        if (searchQuery.isBlank()) emptyList()
        else {
            val q = searchQuery.trim().lowercase()
            allAudioTracks.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }.take(10)
        }
    }

    val matchedVideos = remember(searchQuery, allVideos) {
        if (searchQuery.isBlank()) emptyList()
        else {
            val q = searchQuery.trim().lowercase()
            allVideos.filter { !it.isPrivateVault && it.title.lowercase().contains(q) }.take(10)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        PlayAllCompactHeader(title = stringResource(R.string.app_name))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search TV stations, music, videos...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("home_search_input")
        )

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomContentPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (searchQuery.isNotBlank()) {
                if (matchedChannels.isEmpty() && matchedAudio.isEmpty() && matchedVideos.isEmpty()) {
                    item {
                        PlayAllCard {
                            Text(
                                text = "No matching TV stations, songs, or videos found.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textSecondary,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
                if (matchedChannels.isNotEmpty()) {
                    item { Text("Live TV Channels", style = MaterialTheme.typography.titleMedium, color = tokens.playAccent) }
                    items(matchedChannels, key = { it.channel.channelKey }) { ch ->
                        PlayAllCard(onClick = { onOpenChannel(ch) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChannelLogoBadge(name = ch.channel.name, logoUrl = ch.channel.logoUrl, size = 44.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ch.channel.name, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                    Text(ch.channel.countryName, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                }
                                Icon(Icons.Filled.BroadcastOnPersonal, contentDescription = null, tint = tokens.selectionAccent)
                            }
                        }
                    }
                }
                if (matchedAudio.isNotEmpty()) {
                    item { Text("Songs", style = MaterialTheme.typography.titleMedium, color = tokens.playAccent) }
                    items(matchedAudio, key = { it.uri }) { track ->
                        PlayAllCard(onClick = { onPlayAudioTrack(track) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularCoverArt(artworkUri = track.artworkUri, title = track.title, size = 44.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(track.title, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                }
                            }
                        }
                    }
                }
                if (matchedVideos.isNotEmpty()) {
                    item { Text("Videos", style = MaterialTheme.typography.titleMedium, color = tokens.playAccent) }
                    items(matchedVideos, key = { it.uri }) { vid ->
                        PlayAllCard(onClick = { onPlayVideoUri(vid.uri, 0L) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = tokens.selectionAccent)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(vid.title, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                            }
                        }
                    }
                }
            } else {
                // First-launch / Onboarding Welcome Hero (exact full brand & subtitle, wrapping allowed)
                if (!hasSeenWelcome) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(tokens.cardSurface)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_tv_broadcast_hero),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                alpha = 0.35f,
                                modifier = Modifier.matchParentSize()
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(tokens.cardSurface.copy(alpha = 0.72f), tokens.cardSurface.copy(alpha = 0.96f))
                                        )
                                    )
                            )
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text(
                                    text = stringResource(R.string.brand_full_title),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = tokens.textPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.brand_subtitle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.textSecondary
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = {
                                            onDismissWelcome()
                                            onOpenLiveTv()
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = tokens.playAccent,
                                            contentColor = tokens.onPlayAccent
                                        ),
                                        modifier = Modifier.testTag("home_open_live_tv")
                                    ) {
                                        Icon(Icons.Filled.BroadcastOnPersonal, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Open Live TV")
                                    }
                                    TextButton(onClick = onDismissWelcome) {
                                        Text("Dismiss", color = tokens.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }

                // Priority 1: Watch live / Watch again card
                item {
                    val lastStation = watchHistory.firstOrNull()
                    PlayAllCard(elevated = true) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (lastStation != null) {
                                ChannelLogoBadge(name = lastStation.channelName, logoUrl = lastStation.logoUrl, size = 56.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("WATCH AGAIN", style = MaterialTheme.typography.labelSmall, color = tokens.playAccent)
                                    Text(lastStation.channelName, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Resume live broadcast", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                }
                                Button(
                                    onClick = { onWatchStationKey(lastStation.channelKey) },
                                    colors = ButtonDefaults.buttonColors(containerColor = tokens.playAccent, contentColor = tokens.onPlayAccent),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Watch live")
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(tokens.selectionAccent.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Filled.BroadcastOnPersonal, contentDescription = null, tint = tokens.selectionAccent)
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("LIVE TV", style = MaterialTheme.typography.labelSmall, color = tokens.playAccent)
                                    Text("Watch stations online", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                                    Text("No sign-in or setup needed", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                }
                                Button(
                                    onClick = onOpenLiveTv,
                                    colors = ButtonDefaults.buttonColors(containerColor = tokens.playAccent, contentColor = tokens.onPlayAccent),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Browse")
                                }
                            }
                        }
                    }
                }

                // Device Media Library overview + setup actions
                item {
                    val publicVideoCount = allVideos.count { !it.isPrivateVault }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (allAudioTracks.isNotEmpty()) {
                            PlayAllCard(
                                onClick = onOpenMusicSetup,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.LibraryMusic, contentDescription = null, tint = tokens.playAccent, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text("Music", style = MaterialTheme.typography.labelLarge, color = tokens.textPrimary)
                                        Text("${allAudioTracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                    }
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = onOpenMusicSetup,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Set up Music", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        if (publicVideoCount > 0) {
                            PlayAllCard(
                                onClick = onOpenVideosSetup,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text("Videos", style = MaterialTheme.typography.labelLarge, color = tokens.textPrimary)
                                        Text("$publicVideoCount videos", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                    }
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = onOpenVideosSetup,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Videos", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                // Priority 2: Continue watching videos (hidden when empty)
                if (continueWatching.isNotEmpty()) {
                    item {
                        Text("Continue watching", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                    }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(continueWatching, key = { it.mediaUri }) { vid ->
                                val progress = if (vid.durationMs > 0) (vid.positionMs.toFloat() / vid.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                                PlayAllCard(
                                    onClick = { onPlayVideoUri(vid.mediaUri, vid.positionMs) },
                                    modifier = Modifier.width(200.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(vid.title, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("Resume at ${formatDurationMs(vid.positionMs)}", style = MaterialTheme.typography.bodySmall, color = tokens.playAccent)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        LinearProgressIndicator(
                                            progress = { progress },
                                            modifier = Modifier.fillMaxWidth().height(3.dp),
                                            color = tokens.playAccent
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Priority 3: Recently played music (hidden when empty)
                if (recentlyPlayedAudio.isNotEmpty()) {
                    val trackMap = allAudioTracks.associateBy { it.uri }
                    val recentResolved = recentlyPlayedAudio.mapNotNull { trackMap[it.mediaUri] }
                    if (recentResolved.isNotEmpty()) {
                        item {
                            Text("Recently played music", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                        }
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(recentResolved, key = { it.uri }) { track ->
                                    PlayAllCard(
                                        onClick = { onPlayAudioTrack(track) },
                                        modifier = Modifier.width(160.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            CircularCoverArt(artworkUri = track.artworkUri, title = track.title, size = 64.dp)
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(track.title, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(track.artist, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Priority 4: Favorite TV stations (hidden when empty)
                if (favorites.isNotEmpty()) {
                    item {
                        Text("Favorite stations", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                    }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(favorites, key = { it.channelKey }) { fav ->
                                PlayAllCard(
                                    onClick = { onWatchStationKey(fav.channelKey) },
                                    modifier = Modifier.width(148.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            ChannelLogoBadge(name = fav.channelNameSnapshot, logoUrl = fav.logoSnapshot, size = 44.dp)
                                            Icon(Icons.Filled.Star, contentDescription = null, tint = tokens.playAccent, modifier = Modifier.size(16.dp))
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(fav.channelNameSnapshot, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(fav.countrySnapshot, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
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
