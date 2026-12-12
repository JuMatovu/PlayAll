package com.example.ui.music

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.media.AudioTrackItem
import com.example.data.media.MusicSortOrder
import com.example.playback.PlayAllPlaybackController
import com.example.ui.components.PlayAllCard
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LocalPlayAllTokens
import com.example.ui.viewmodel.MusicSubTab
import com.example.ui.viewmodel.MusicViewModel

@Composable
fun MusicScreen(
    viewModel: MusicViewModel,
    playbackController: PlayAllPlaybackController,
    exploreListMode: Boolean,
    onOpenNowPlaying: () -> Unit,
    bottomContentPadding: Dp
) {
    val tokens = LocalPlayAllTokens.current
    val selectedSubTab by viewModel.selectedSubTab.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val hasPermission by viewModel.hasPermission.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val tracks by viewModel.filteredTracks.collectAsStateWithLifecycle()
    val allTracksRaw by viewModel.allTracksRaw.collectAsStateWithLifecycle()
    val favoriteStats by viewModel.favoriteStats.collectAsStateWithLifecycle()
    val mostPlayedStats by viewModel.mostPlayedStats.collectAsStateWithLifecycle()
    val recentlyPlayedStats by viewModel.recentlyPlayedStats.collectAsStateWithLifecycle()
    val userPlaylists by viewModel.userPlaylists.collectAsStateWithLifecycle()

    val favoriteUris = remember(favoriteStats) { favoriteStats.map { it.mediaUri }.toSet() }
    var showSortMenu by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.refreshPermissionAndScan()
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.importPickedAudio(uris)
    }

    // Scan automatically if permission was already granted; never triggers prompt on app launch!
    LaunchedEffect(Unit) {
        viewModel.refreshPermissionAndScan()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LibraryMusic, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(26.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text("Music", style = MaterialTheme.typography.headlineSmall, color = tokens.textPrimary)
                    Text(
                        text = "${allTracksRaw.size} offline tracks",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { filePickerLauncher.launch(arrayOf("audio/*")) }) {
                    Icon(Icons.Filled.Add, contentDescription = "Pick audio files", tint = tokens.textPrimary)
                }
                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort music", tint = tokens.textPrimary)
                    }
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        MusicSortOrder.entries.forEach { order ->
                            DropdownMenuItem(
                                text = { Text(order.label) },
                                onClick = {
                                    viewModel.setSortOrder(order)
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }
        }

        // Scoped Audio Permission / File Picker Card when permission not granted
        if (!hasPermission) {
            PlayAllCard(
                elevated = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Access Offline Music", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Grant audio library access to scan device songs, or pick individual audio files without permissions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { permissionLauncher.launch(audioPermission) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.playAccent,
                                contentColor = tokens.onPlayAccent
                            ),
                            modifier = Modifier.testTag("music_grant_permission")
                        ) {
                            Text("Allow Audio")
                        }
                        OutlinedButton(onClick = { filePickerLauncher.launch(arrayOf("audio/*")) }) {
                            Text("Pick Files")
                        }
                    }
                }
            }
        }

        // Search
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { viewModel.updateSearch(it) },
            placeholder = { Text("Search songs, albums, artists...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { viewModel.updateSearch("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        )

        // Sub-tabs: Explore / Songs / Albums / Artists / Folders / Playlists
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(MusicSubTab.entries, key = { it.name }) { tab ->
                FilterChip(
                    selected = selectedSubTab == tab,
                    onClick = { viewModel.selectSubTab(tab) },
                    label = { Text(tab.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tokens.selectionAccent,
                        selectedLabelColor = tokens.onSelectionAccent,
                        containerColor = tokens.cardSurface,
                        labelColor = tokens.textPrimary
                    ),
                    modifier = Modifier.testTag("music_subtab_${tab.name}")
                )
            }
        }

        if (isScanning && allTracksRaw.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = tokens.playAccent)
            }
        } else if (tracks.isEmpty() && selectedSubTab != MusicSubTab.PLAYLISTS) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(42.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (allTracksRaw.isEmpty()) "No offline music loaded yet" else "No matching tracks",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Scan your audio library or pick audio files directly from device storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(onClick = { filePickerLauncher.launch(arrayOf("audio/*")) }) {
                        Text("Pick Audio Files")
                    }
                }
            }
        } else {
            when (selectedSubTab) {
                MusicSubTab.EXPLORE -> {
                    ExploreArcView(
                        tracks = tracks,
                        favoriteUris = favoriteUris,
                        useNormalList = exploreListMode,
                        onToggleNormalList = { viewModel.toggleExploreListMode(it) },
                        onPlayTrack = { _, idx ->
                            playbackController.playAudioQueue(tracks, startIndex = idx)
                            onOpenNowPlaying()
                        },
                        onPlayNext = { playbackController.playNextInQueue(it) },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        bottomPadding = bottomContentPadding
                    )
                }

                MusicSubTab.SONGS -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(tracks, key = { _, t -> t.uri }) { idx, track ->
                            AudioTrackRow(
                                track = track,
                                isFavorite = track.uri in favoriteUris,
                                onPlay = {
                                    playbackController.playAudioQueue(tracks, startIndex = idx)
                                    onOpenNowPlaying()
                                },
                                onPlayNext = { playbackController.playNextInQueue(track) },
                                onToggleFavorite = { viewModel.toggleFavorite(track) }
                            )
                        }
                    }
                }

                MusicSubTab.ALBUMS -> {
                    val albums = remember(tracks) { tracks.groupBy { it.album }.entries.toList() }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(albums, key = { it.key }) { (album, albumTracks) ->
                            PlayAllCard(
                                onClick = {
                                    playbackController.playAudioQueue(albumTracks, 0)
                                    onOpenNowPlaying()
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularCoverArt(artworkUri = albumTracks.firstOrNull()?.artworkUri, title = album, size = 50.dp)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(album, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${albumTracks.firstOrNull()?.artist} • ${albumTracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                    }
                                    Icon(Icons.Filled.Album, contentDescription = null, tint = tokens.selectionAccent)
                                }
                            }
                        }
                    }
                }

                MusicSubTab.ARTISTS -> {
                    val artists = remember(tracks) { tracks.groupBy { it.artist }.entries.toList() }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(artists, key = { it.key }) { (artist, artistTracks) ->
                            PlayAllCard(
                                onClick = {
                                    playbackController.playAudioQueue(artistTracks, 0)
                                    onOpenNowPlaying()
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Person, contentDescription = null, tint = tokens.playAccent)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(artist, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary, maxLines = 1)
                                        Text("${artistTracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }

                MusicSubTab.FOLDERS -> {
                    val folders = remember(tracks) { tracks.groupBy { it.folderName }.entries.toList() }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(folders, key = { it.key }) { (folder, folderTracks) ->
                            PlayAllCard(
                                onClick = {
                                    playbackController.playAudioQueue(folderTracks, 0)
                                    onOpenNowPlaying()
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Folder, contentDescription = null, tint = tokens.selectionAccent)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(folder, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                        Text("${folderTracks.size} audio files", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }

                MusicSubTab.PLAYLISTS -> {
                    val duplicates = remember(allTracksRaw) { viewModel.getDuplicateSuggestions(allTracksRaw) }
                    val trackMap = remember(allTracksRaw) { allTracksRaw.associateBy { it.uri } }
                    val favTracks = remember(favoriteStats, trackMap) { favoriteStats.mapNotNull { trackMap[it.mediaUri] } }
                    val mostPlayedTracks = remember(mostPlayedStats, trackMap) { mostPlayedStats.mapNotNull { trackMap[it.mediaUri] } }
                    val recentAddedTracks = remember(allTracksRaw) { allTracksRaw.sortedByDescending { it.dateAddedSec }.take(20) }

                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Smart & Custom Playlists", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                                OutlinedButton(onClick = { showCreatePlaylistDialog = true }) {
                                    Text("New Playlist")
                                }
                            }
                        }

                        item {
                            SmartPlaylistCard("Favorites", "${favTracks.size} tracks", enabled = favTracks.isNotEmpty()) {
                                playbackController.playAudioQueue(favTracks, 0)
                                onOpenNowPlaying()
                            }
                        }
                        item {
                            SmartPlaylistCard("Most Played", "${mostPlayedTracks.size} tracks", enabled = mostPlayedTracks.isNotEmpty()) {
                                playbackController.playAudioQueue(mostPlayedTracks, 0)
                                onOpenNowPlaying()
                            }
                        }
                        item {
                            SmartPlaylistCard("Recently Added", "${recentAddedTracks.size} tracks", enabled = recentAddedTracks.isNotEmpty()) {
                                playbackController.playAudioQueue(recentAddedTracks, 0)
                                onOpenNowPlaying()
                            }
                        }

                        items(userPlaylists, key = { it.id }) { pl ->
                            PlayAllCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(pl.name, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                    Text("Custom", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                }
                            }
                        }

                        if (duplicates.isNotEmpty()) {
                            item {
                                Text(
                                    "Duplicate Suggestions (${duplicates.size}) — review only, never auto-deleted",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = tokens.playAccent,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            items(duplicates.take(10)) { (a, b) ->
                                PlayAllCard {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text("${a.title} • ${a.artist}", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                        Text("Folders: ${a.folderName} & ${b.folderName}", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("Create Playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Playlist name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.createPlaylist(newPlaylistName)
                    newPlaylistName = ""
                    showCreatePlaylistDialog = false
                }) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SmartPlaylistCard(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    PlayAllCard(onClick = if (enabled) onClick else null) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
            }
            if (enabled) {
                Text("Play", style = MaterialTheme.typography.labelLarge, color = tokens.playAccent)
            }
        }
    }
}

@Composable
private fun AudioTrackRow(
    track: AudioTrackItem,
    isFavorite: Boolean,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    PlayAllCard(onClick = onPlay) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularCoverArt(artworkUri = track.artworkUri, title = track.title, size = 46.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${track.artist} • ${formatDurationMs(track.durationMs)}", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onPlayNext) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Play next", tint = tokens.textSecondary)
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (isFavorite) tokens.playAccent else tokens.textSecondary
                )
            }
        }
    }
}
