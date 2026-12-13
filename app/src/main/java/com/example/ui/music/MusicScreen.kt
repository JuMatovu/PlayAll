package com.example.ui.music

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
    val lifecycleOwner = LocalLifecycleOwner.current
    val selectedSubTab by viewModel.selectedSubTab.collectAsStateWithLifecycle()
    val selectedCollectionKey by viewModel.selectedCollectionKey.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val hasPermission by viewModel.hasPermission.collectAsStateWithLifecycle()
    val hasPromptedAudioPermission by viewModel.hasPromptedAudioPermission.collectAsStateWithLifecycle()
    val linkedAudioFolders by viewModel.linkedAudioFolders.collectAsStateWithLifecycle()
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

    val folderTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.linkAudioFolder(treeUri)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.importPickedAudio(uris)
    }

    // Automatically scan accessible library on visit & resume; ask scoped audio permission once on first Music visit
    LaunchedEffect(Unit) {
        viewModel.refreshPermissionAndScan()
    }

    LaunchedEffect(hasPermission, hasPromptedAudioPermission) {
        if (!hasPermission && hasPromptedAudioPermission == false) {
            viewModel.markAudioPermissionPrompted()
            permissionLauncher.launch(audioPermission)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionAndScan()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = selectedCollectionKey != null) {
        viewModel.closeCollection()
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
                        text = if (isScanning) "Scanning audio folders..." else "${allTracksRaw.size} offline tracks",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { viewModel.refreshPermissionAndScan() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Rescan music", tint = tokens.textPrimary)
                }
                IconButton(onClick = { folderTreeLauncher.launch(null) }) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = "Link music folder", tint = tokens.textPrimary)
                }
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

        // Scoped Audio Permission / Bulk Folder Link Card when permission not granted
        if (!hasPermission) {
            PlayAllCard(
                elevated = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Access Offline Music Automatically", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Allow audio access to auto-organize all phone songs into Songs, Albums, Artists, and Folders, or link a Music folder.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        OutlinedButton(onClick = { folderTreeLauncher.launch(null) }) {
                            Text("Link Folder")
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
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { folderTreeLauncher.launch(null) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.playAccent,
                                contentColor = tokens.onPlayAccent
                            )
                        ) {
                            Text("Link Music Folder")
                        }
                        OutlinedButton(onClick = { filePickerLauncher.launch(arrayOf("audio/*")) }) {
                            Text("Pick Files")
                        }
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
                    val albums = remember(tracks) { tracks.groupBy { it.album }.entries.sortedBy { it.key.lowercase() } }
                    val openAlbum = selectedCollectionKey?.let { key -> albums.firstOrNull { it.key == key } }
                    if (openAlbum != null) {
                        StructuredCollectionTrackList(
                            collectionTitle = openAlbum.key,
                            subtitle = "${openAlbum.value.firstOrNull()?.artist ?: "Various Artists"} • ${openAlbum.value.size} tracks",
                            tracks = openAlbum.value,
                            favoriteUris = favoriteUris,
                            onBack = { viewModel.closeCollection() },
                            onPlayAll = {
                                playbackController.playAudioQueue(openAlbum.value, 0)
                                onOpenNowPlaying()
                            },
                            onPlayTrack = { idx ->
                                playbackController.playAudioQueue(openAlbum.value, idx)
                                onOpenNowPlaying()
                            },
                            onPlayNext = { playbackController.playNextInQueue(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            bottomPadding = bottomContentPadding
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding + 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(albums, key = { it.key }) { (album, albumTracks) ->
                                PlayAllCard(onClick = { viewModel.openCollection(album) }) {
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
                                        IconButton(onClick = {
                                            playbackController.playAudioQueue(albumTracks, 0)
                                            onOpenNowPlaying()
                                        }) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = "Play album $album", tint = tokens.playAccent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                MusicSubTab.ARTISTS -> {
                    val artists = remember(tracks) { tracks.groupBy { it.artist }.entries.sortedBy { it.key.lowercase() } }
                    val openArtist = selectedCollectionKey?.let { key -> artists.firstOrNull { it.key == key } }
                    if (openArtist != null) {
                        StructuredCollectionTrackList(
                            collectionTitle = openArtist.key,
                            subtitle = "${openArtist.value.size} tracks",
                            tracks = openArtist.value,
                            favoriteUris = favoriteUris,
                            onBack = { viewModel.closeCollection() },
                            onPlayAll = {
                                playbackController.playAudioQueue(openArtist.value, 0)
                                onOpenNowPlaying()
                            },
                            onPlayTrack = { idx ->
                                playbackController.playAudioQueue(openArtist.value, idx)
                                onOpenNowPlaying()
                            },
                            onPlayNext = { playbackController.playNextInQueue(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            bottomPadding = bottomContentPadding
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding + 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(artists, key = { it.key }) { (artist, artistTracks) ->
                                PlayAllCard(onClick = { viewModel.openCollection(artist) }) {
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
                                        IconButton(onClick = {
                                            playbackController.playAudioQueue(artistTracks, 0)
                                            onOpenNowPlaying()
                                        }) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = "Play artist $artist", tint = tokens.playAccent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                MusicSubTab.FOLDERS -> {
                    val folders = remember(tracks) { tracks.groupBy { it.folderName }.entries.sortedBy { it.key.lowercase() } }
                    val openFolder = selectedCollectionKey?.let { key -> folders.firstOrNull { it.key == key } }
                    if (openFolder != null) {
                        StructuredCollectionTrackList(
                            collectionTitle = openFolder.key,
                            subtitle = "${openFolder.value.size} audio files",
                            tracks = openFolder.value,
                            favoriteUris = favoriteUris,
                            onBack = { viewModel.closeCollection() },
                            onPlayAll = {
                                playbackController.playAudioQueue(openFolder.value, 0)
                                onOpenNowPlaying()
                            },
                            onPlayTrack = { idx ->
                                playbackController.playAudioQueue(openFolder.value, idx)
                                onOpenNowPlaying()
                            },
                            onPlayNext = { playbackController.playNextInQueue(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            bottomPadding = bottomContentPadding
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding + 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item(key = "link_audio_folder_bar") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Music Folders (${folders.size})", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                    OutlinedButton(onClick = { folderTreeLauncher.launch(null) }) {
                                        Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Link Folder")
                                    }
                                }
                            }
                            if (linkedAudioFolders.isNotEmpty()) {
                                item(key = "linked_audio_folders_chips") {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(linkedAudioFolders, key = { it.treeUri }) { lf ->
                                            Surface(
                                                color = tokens.elevatedSurface,
                                                shape = RoundedCornerShape(999.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text("Linked: ${lf.displayName}", style = MaterialTheme.typography.labelMedium, color = tokens.textSecondary)
                                                    IconButton(
                                                        onClick = { viewModel.removeLinkedFolder(lf.treeUri) },
                                                        modifier = Modifier.size(28.dp)
                                                    ) {
                                                        Icon(Icons.Filled.Close, contentDescription = "Unlink folder", modifier = Modifier.size(14.dp), tint = tokens.textSecondary)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            items(folders, key = { it.key }) { (folder, folderTracks) ->
                                PlayAllCard(onClick = { viewModel.openCollection(folder) }) {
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
                                        IconButton(onClick = {
                                            playbackController.playAudioQueue(folderTracks, 0)
                                            onOpenNowPlaying()
                                        }) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = "Play folder $folder", tint = tokens.playAccent)
                                        }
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

@Composable
private fun StructuredCollectionTrackList(
    collectionTitle: String,
    subtitle: String,
    tracks: List<AudioTrackItem>,
    favoriteUris: Set<String>,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onPlayNext: (AudioTrackItem) -> Unit,
    onToggleFavorite: (AudioTrackItem) -> Unit,
    bottomPadding: Dp
) {
    val tokens = LocalPlayAllTokens.current
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "collection_header") {
            PlayAllCard(elevated = true) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = tokens.textPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(collectionTitle, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                    }
                    Button(
                        onClick = onPlayAll,
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.playAccent, contentColor = tokens.onPlayAccent)
                    ) {
                        Text("Play All")
                    }
                }
            }
        }
        itemsIndexed(tracks, key = { _, t -> t.uri }) { idx, track ->
            AudioTrackRow(
                track = track,
                isFavorite = track.uri in favoriteUris,
                onPlay = { onPlayTrack(idx) },
                onPlayNext = { onPlayNext(track) },
                onToggleFavorite = { onToggleFavorite(track) }
            )
        }
    }
}
