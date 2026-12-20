package com.example.ui.livetv

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.BroadcastOnPersonal
import androidx.compose.material.icons.filled.CalendarViewDay
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.iptv.CountryNames
import com.example.data.iptv.OfficialCategories
import com.example.data.local.ChannelWithStreams
import com.example.data.local.XmltvProgramEntity
import com.example.playback.PlayAllPlaybackController
import com.example.playback.PlaybackUiState
import com.example.ui.components.ChannelLogoBadge
import com.example.ui.components.PlayAllCard
import com.example.ui.theme.LocalPlayAllTokens
import com.example.ui.viewmodel.FootballViewModel
import com.example.ui.viewmodel.LiveTvViewModel

private enum class LiveTvMode { CHANNELS, FOOTBALL }

@Composable
fun LiveTvScreen(
    viewModel: LiveTvViewModel,
    footballViewModel: FootballViewModel,
    playbackController: PlayAllPlaybackController,
    playbackState: PlaybackUiState,
    compactListMode: Boolean,
    onToggleCompactList: (Boolean) -> Unit,
    isFullscreen: Boolean,
    onSetFullscreen: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    bottomContentPadding: androidx.compose.ui.unit.Dp
) {
    val tokens = LocalPlayAllTokens.current
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    val countries by viewModel.countries.collectAsStateWithLifecycle()
    val selectedCountry by viewModel.effectiveCountryFilter.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val favoriteKeys by viewModel.favoriteKeys.collectAsStateWithLifecycle()
    val favoritesList by viewModel.favoritesList.collectAsStateWithLifecycle()
    val watchHistory by viewModel.watchHistory.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncMessage.collectAsStateWithLifecycle()
    val totalCount by viewModel.totalChannelCount.collectAsStateWithLifecycle()
    val activeInlineChannel by viewModel.activeInlineChannel.collectAsStateWithLifecycle()
    val nowAndNextPrograms by viewModel.nowAndNextPrograms.collectAsStateWithLifecycle()
    val nowProgramsMap by viewModel.nowProgramsByEpgId.collectAsStateWithLifecycle()
    val guideChannels by viewModel.guideChannels.collectAsStateWithLifecycle()
    val guidePrograms by viewModel.guidePrograms.collectAsStateWithLifecycle()
    val guideDayOffset by viewModel.guideDayOffset.collectAsStateWithLifecycle()
    val reminderKeys by viewModel.xmltvReminderKeys.collectAsStateWithLifecycle()
    val activeFootballChannel by footballViewModel.activeFootballChannel.collectAsStateWithLifecycle()
    val liveMatchCount by footballViewModel.liveMatchCount.collectAsStateWithLifecycle()

    val gridState = rememberLazyGridState()
    var showCountryMenu by remember { mutableStateOf(false) }
    var showGuideSheet by remember { mutableStateOf(false) }
    var liveTvMode by rememberSaveable { mutableStateOf(LiveTvMode.CHANNELS) }

    LaunchedEffect(Unit) {
        viewModel.ensureDirectoryLoadedOnVisit()
    }

    LaunchedEffect(activeFootballChannel) {
        if (activeFootballChannel != null) {
            viewModel.closeInlinePlayer()
        }
    }

    LaunchedEffect(activeInlineChannel) {
        if (activeInlineChannel != null) {
            footballViewModel.closeFootballPlayer()
        }
    }

    // Metered mobile data confirmation dialog
    playbackState.pendingMeteredChannel?.let { pending ->
        AlertDialog(
            onDismissRequest = { playbackController.dismissMeteredPrompt() },
            title = { Text("Watch on Mobile Data?") },
            text = {
                Text("Live TV streams video over your cellular connection. Continue playing ${pending.channel.name}?")
            },
            confirmButton = {
                Button(
                    onClick = { playbackController.confirmMeteredPlayback() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.playAccent,
                        contentColor = tokens.onPlayAccent
                    )
                ) {
                    Text("Watch Live")
                }
            },
            dismissButton = {
                TextButton(onClick = { playbackController.dismissMeteredPrompt() }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showGuideSheet) {
        TvGuideSheet(
            channels = guideChannels.ifEmpty { channels },
            programs = guidePrograms,
            dayOffset = guideDayOffset,
            reminderKeys = reminderKeys,
            onSelectDayOffset = { viewModel.loadTvGuide(it) },
            onPlayChannel = { ch ->
                liveTvMode = LiveTvMode.CHANNELS
                viewModel.openChannelPlayer(ch)
                playbackController.playLiveChannel(ch)
            },
            onToggleProgramReminder = { prog, chName ->
                viewModel.toggleProgramReminder(prog, chName)
            },
            onDismiss = { showGuideSheet = false }
        )
    }

    if (isFullscreen && liveTvMode == LiveTvMode.FOOTBALL && activeFootballChannel != null) {
        FootballHubScreen(
            viewModel = footballViewModel,
            playbackController = playbackController,
            playbackState = playbackState,
            favoriteChannelKeys = favoriteKeys,
            onToggleFavoriteChannel = { viewModel.toggleFavorite(it) },
            isFullscreen = true,
            onSetFullscreen = onSetFullscreen,
            onEnterPip = onEnterPip,
            bottomContentPadding = bottomContentPadding
        )
        return
    }

    if (isFullscreen && activeInlineChannel != null) {
        LiveTvPlayerSection(
            channel = activeInlineChannel!!,
            playbackState = playbackState,
            player = playbackController.getPlayerForView(),
            filteredChannels = channels,
            nowAndNextPrograms = nowAndNextPrograms,
            isFullscreen = true,
            onToggleFullscreen = onSetFullscreen,
            onClose = {
                onSetFullscreen(false)
                playbackController.stopPlayback()
                viewModel.closeInlinePlayer()
            },
            onRetry = { playbackController.playLiveChannel(activeInlineChannel!!, bypassMeteredPrompt = true) },
            onTryAnotherStation = {
                val next = channels.firstOrNull { it.channel.channelKey != activeInlineChannel!!.channel.channelKey }
                if (next != null) {
                    viewModel.openChannelPlayer(next)
                    playbackController.playLiveChannel(next)
                }
            },
            onSelectChannel = { next ->
                viewModel.openChannelPlayer(next)
                playbackController.playLiveChannel(next)
            },
            onGoLive = { playbackController.goLive() },
            onToggleDataSaver = { playbackController.setDataSaverCap(it) },
            onSelectTrack = { playbackController.selectTrack(it) },
            onResetVideoQualityAuto = { playbackController.clearVideoQualityOverride() },
            onEnterPip = onEnterPip,
            onSelectLiveSource = { playbackController.switchLiveSource(it) },
            onSelectLiveSourceRemember = { idx, remember -> playbackController.switchLiveSource(idx, remember) },
            onSeekRelative = { playbackController.seekRelative(it) },
            onTogglePlayPause = { playbackController.togglePlayPause() },
            onSwitchPreviousChannel = {
                playbackController.switchToPreviousChannel()?.let { viewModel.openChannelPlayer(it) }
            },
            onCancelFailover = { playbackController.cancelFailover() }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        // Compact Live TV Heading + Actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Filled.BroadcastOnPersonal,
                    contentDescription = null,
                    tint = tokens.selectionAccent,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Live TV",
                        style = MaterialTheme.typography.headlineSmall,
                        color = tokens.textPrimary
                    )
                    val syncSummary = when {
                        isRefreshing -> "Refreshing directories..."
                        syncState != null && syncState!!.lastSuccessAt > 0L -> {
                            val rel = DateUtils.getRelativeTimeSpanString(syncState!!.lastSuccessAt)
                            "${totalCount} stations • Updated $rel"
                        }
                        else -> "Multi-source public TV directory"
                    }
                    Text(
                        text = syncSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (liveTvMode == LiveTvMode.CHANNELS) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            viewModel.loadTvGuide(0)
                            showGuideSheet = true
                        },
                        modifier = Modifier.testTag("livetv_open_guide")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CalendarViewDay,
                            contentDescription = "Open TV Guide",
                            tint = tokens.playAccent
                        )
                    }
                    IconButton(
                        onClick = { onToggleCompactList(!compactListMode) },
                        modifier = Modifier.testTag("livetv_toggle_layout")
                    ) {
                        Icon(
                            imageVector = if (compactListMode) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList,
                            contentDescription = if (compactListMode) "Grid view" else "Compact list view",
                            tint = tokens.textPrimary
                        )
                    }
                    IconButton(
                        onClick = { viewModel.refreshDirectory(force = true) },
                        modifier = Modifier.testTag("livetv_refresh_button")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = tokens.playAccent)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Refresh directory",
                                tint = tokens.textPrimary
                            )
                        }
                    }
                }
            }
        }

        // Flagship Live TV Mode Switcher: Channels | Football
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val isChannels = liveTvMode == LiveTvMode.CHANNELS
            val isFootball = liveTvMode == LiveTvMode.FOOTBALL
            Surface(
                onClick = { liveTvMode = LiveTvMode.CHANNELS },
                shape = RoundedCornerShape(14.dp),
                color = if (isChannels) tokens.selectionAccent else tokens.cardSurface,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("livetv_mode_channels")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.BroadcastOnPersonal,
                        contentDescription = null,
                        tint = if (isChannels) tokens.onSelectionAccent else tokens.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Channels",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isChannels) tokens.onSelectionAccent else tokens.textPrimary
                    )
                }
            }
            Surface(
                onClick = { liveTvMode = LiveTvMode.FOOTBALL },
                shape = RoundedCornerShape(14.dp),
                color = if (isFootball) tokens.playAccent else tokens.cardSurface,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("livetv_mode_football")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.SportsSoccer,
                        contentDescription = null,
                        tint = if (isFootball) tokens.onPlayAccent else tokens.playAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (liveMatchCount > 0) "Football • $liveMatchCount LIVE" else "Football",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isFootball) tokens.onPlayAccent else tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (liveTvMode == LiveTvMode.FOOTBALL) {
            FootballHubScreen(
                viewModel = footballViewModel,
                playbackController = playbackController,
                playbackState = playbackState,
                favoriteChannelKeys = favoriteKeys,
                onToggleFavoriteChannel = { viewModel.toggleFavorite(it) },
                isFullscreen = false,
                onSetFullscreen = onSetFullscreen,
                onEnterPip = onEnterPip,
                bottomContentPadding = bottomContentPadding
            )
        } else {
            // Inline 16:9 Live Player
            if (activeInlineChannel != null) {
                LiveTvPlayerSection(
                    channel = activeInlineChannel!!,
                    playbackState = playbackState,
                    player = playbackController.getPlayerForView(),
                    filteredChannels = channels,
                    nowAndNextPrograms = nowAndNextPrograms,
                    isFullscreen = false,
                    onToggleFullscreen = onSetFullscreen,
                    onClose = {
                        playbackController.stopPlayback()
                        viewModel.closeInlinePlayer()
                    },
                    onRetry = { playbackController.playLiveChannel(activeInlineChannel!!, bypassMeteredPrompt = true) },
                    onTryAnotherStation = {
                        val next = channels.firstOrNull { it.channel.channelKey != activeInlineChannel!!.channel.channelKey }
                        if (next != null) {
                            viewModel.openChannelPlayer(next)
                            playbackController.playLiveChannel(next)
                        }
                    },
                    onSelectChannel = { next ->
                        viewModel.openChannelPlayer(next)
                        playbackController.playLiveChannel(next)
                    },
                    onGoLive = { playbackController.goLive() },
                    onToggleDataSaver = { playbackController.setDataSaverCap(it) },
                    onSelectTrack = { playbackController.selectTrack(it) },
                    onResetVideoQualityAuto = { playbackController.clearVideoQualityOverride() },
                    onEnterPip = onEnterPip,
                    onSelectLiveSource = { playbackController.switchLiveSource(it) },
                    onSelectLiveSourceRemember = { idx, remember -> playbackController.switchLiveSource(idx, remember) },
                    onSeekRelative = { playbackController.seekRelative(it) },
                    onTogglePlayPause = { playbackController.togglePlayPause() },
                    onSwitchPreviousChannel = {
                        playbackController.switchToPreviousChannel()?.let { viewModel.openChannelPlayer(it) }
                    },
                    onCancelFailover = { playbackController.cancelFailover() }
                )
            }

            // Visible Search + Country Picker + Guide Trigger
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.updateSearchQuery(it) },
                    placeholder = { Text("Search stations...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("livetv_search_input")
                )

                Box {
                    val countryLabel = if (selectedCountry == "ALL") "All" else selectedCountry
                    Surface(
                        onClick = { showCountryMenu = true },
                        shape = RoundedCornerShape(14.dp),
                        color = tokens.elevatedSurface,
                        border = BorderStroke(1.dp, tokens.glassHighlightBorder.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("livetv_country_picker")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Public, contentDescription = "Country filter", tint = tokens.selectionAccent, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(countryLabel, style = MaterialTheme.typography.labelLarge, color = tokens.textPrimary)
                        }
                    }

                    DropdownMenu(
                        expanded = showCountryMenu,
                        onDismissRequest = { showCountryMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("From Uganda (UG)") },
                            onClick = {
                                viewModel.selectCountry("UG")
                                showCountryMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("All countries") },
                            onClick = {
                                viewModel.selectCountry("ALL")
                                showCountryMenu = false
                            }
                        )
                        countries.filter { it.countryCode != "UG" }.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text("${opt.countryName} (${opt.channelCount})") },
                                onClick = {
                                    viewModel.selectCountry(opt.countryCode)
                                    showCountryMenu = false
                                }
                            )
                        }
                    }
                }
            }

            // Category Filter Chips
            val filterChips = remember {
                listOf("ALL" to "All", "FAVORITES" to "Favorites", "TV_GUIDE" to "TV Guide") + OfficialCategories.ordered + ("other" to "Other")
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filterChips, key = { it.first }) { (id, label) ->
                    val isSelected = selectedCategory == id
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            if (id == "TV_GUIDE") {
                                viewModel.loadTvGuide(0)
                                showGuideSheet = true
                            } else {
                                viewModel.selectCategory(id)
                            }
                        },
                        label = { Text(label) },
                        leadingIcon = when (id) {
                            "FAVORITES" -> {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = if (isSelected) tokens.onSelectionAccent else tokens.playAccent
                                    )
                                }
                            }
                            "TV_GUIDE" -> {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.CalendarViewDay,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = tokens.playAccent
                                    )
                                }
                            }
                            else -> null
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = tokens.selectionAccent,
                            selectedLabelColor = tokens.onSelectionAccent,
                            containerColor = tokens.cardSurface,
                            labelColor = tokens.textPrimary
                        ),
                        modifier = Modifier.testTag("livetv_cat_$id")
                    )
                }
            }

            if (!syncMessage.isNullOrBlank()) {
                Surface(
                    color = tokens.elevatedSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = syncMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.clearSyncMessage() }) {
                            Text("Dismiss", color = tokens.playAccent)
                        }
                    }
                }
            }

            if (selectedCategory == "kids") {
                Text(
                    text = stringResource(R.string.kids_genre_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp)
                )
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val cols = when {
                    compactListMode -> 1
                    maxWidth >= 840.dp -> 4
                    maxWidth >= 600.dp -> 3
                    else -> 2
                }

                if (isRefreshing && totalCount == 0) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = tokens.playAccent)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Loading Live TV directory...", style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
                            Text("Syncing public IPTV station directories", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                        }
                    }
                } else if (channels.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (selectedCategory == "FAVORITES" && favoritesList.isNotEmpty()) {
                                Text(
                                    text = "Favorite stations stored (${favoritesList.size}), none match active country/search.",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = tokens.textPrimary
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                favoritesList.take(5).forEach { fav ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("${fav.channelNameSnapshot} (${fav.countrySnapshot})", color = tokens.textSecondary)
                                        TextButton(onClick = { viewModel.removeFavorite(fav.channelKey) }) {
                                            Text("Remove", color = tokens.liveBadge)
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = if (totalCount == 0) "No cached channels available offline yet." else "No stations match these filters.",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = tokens.textPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (totalCount == 0) "Connect to the internet and tap Retry to load stations." else "Try clearing your country, genre, or search filters.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.textSecondary
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (totalCount > 0) {
                                        Button(
                                            onClick = { viewModel.clearFilters() },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = tokens.selectionAccent,
                                                contentColor = tokens.onSelectionAccent
                                            ),
                                            modifier = Modifier.testTag("livetv_clear_filters")
                                        ) {
                                            Text("Clear filters")
                                        }
                                    }
                                    OutlinedButton(onClick = { viewModel.refreshDirectory(force = true) }) {
                                        Text("Retry")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val recentEntry = watchHistory.firstOrNull()
                    val featuredFallback = remember(channels, selectedCountry) {
                        channels.firstOrNull { it.channel.countryCode == selectedCountry } ?: channels.firstOrNull()
                    }

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(cols),
                        state = gridState,
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 6.dp,
                            bottom = bottomContentPadding + 16.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (activeInlineChannel == null && (recentEntry != null || featuredFallback != null)) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                WatchAgainStrip(
                                    title = if (recentEntry != null) "Watch again" else "From ${CountryNames.resolveName(selectedCountry)}",
                                    stationName = recentEntry?.channelName ?: featuredFallback!!.channel.name,
                                    countryCode = recentEntry?.countryCode ?: featuredFallback!!.channel.countryCode,
                                    logoUrl = recentEntry?.logoUrl ?: featuredFallback!!.channel.logoUrl,
                                    onWatchLive = {
                                        if (recentEntry != null) {
                                            viewModel.openChannelByKey(recentEntry.channelKey) { found ->
                                                playbackController.playLiveChannel(found)
                                            }
                                        } else if (featuredFallback != null) {
                                            viewModel.openChannelPlayer(featuredFallback)
                                            playbackController.playLiveChannel(featuredFallback)
                                        }
                                    }
                                )
                            }
                        }

                        if (selectedCountry != "ALL") {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = "From ${CountryNames.resolveName(selectedCountry)} • ${stringResource(R.string.country_origin_disclaimer)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.textSecondary
                                )
                            }
                        }

                        items(channels, key = { it.channel.channelKey }) { item ->
                            val isFav = item.channel.channelKey in favoriteKeys
                            val isPlayingThis = activeInlineChannel?.channel?.channelKey == item.channel.channelKey
                            val epgLookup = (item.channel.epgChannelId?.takeIf { it.isNotBlank() } ?: item.channel.tvgId)?.lowercase()
                            val nowNext = epgLookup?.let { nowProgramsMap[it] ?: nowProgramsMap[it.substringBefore("@")] }.orEmpty()

                            if (compactListMode) {
                                ChannelCompactRow(
                                    item = item,
                                    nowAndNext = nowNext,
                                    isFavorite = isFav,
                                    isSelected = isPlayingThis,
                                    onPlay = {
                                        viewModel.openChannelPlayer(item)
                                        playbackController.playLiveChannel(item)
                                    },
                                    onToggleFavorite = { viewModel.toggleFavorite(item.channel) }
                                )
                            } else {
                                ChannelGridCard(
                                    item = item,
                                    nowAndNext = nowNext,
                                    isFavorite = isFav,
                                    isSelected = isPlayingThis,
                                    onPlay = {
                                        viewModel.openChannelPlayer(item)
                                        playbackController.playLiveChannel(item)
                                    },
                                    onToggleFavorite = { viewModel.toggleFavorite(item.channel) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchAgainStrip(
    title: String,
    stationName: String,
    countryCode: String,
    logoUrl: String?,
    onWatchLive: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(tokens.cardSurface)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_tv_broadcast_hero),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.28f,
            modifier = Modifier.matchParentSize()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(tokens.cardSurface.copy(alpha = 0.92f), tokens.cardSurface.copy(alpha = 0.65f))
                    )
                )
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelLogoBadge(name = stationName, logoUrl = logoUrl, size = 54.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = tokens.playAccent)
                Text(stationName, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(CountryNames.resolveName(countryCode), style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
            }
            Button(
                onClick = onWatchLive,
                colors = ButtonDefaults.buttonColors(containerColor = tokens.playAccent, contentColor = tokens.onPlayAccent),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier.testTag("livetv_watch_again_button")
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Watch live", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ChannelGridCard(
    item: ChannelWithStreams,
    nowAndNext: List<XmltvProgramEntity>,
    isFavorite: Boolean,
    isSelected: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val nowProg = nowAndNext.firstOrNull()
    val remMins = nowProg?.let { ((it.endEpochMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1L) }

    PlayAllCard(
        elevated = isSelected,
        onClick = onPlay,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("channel_card_${item.channel.channelKey}")
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                ChannelLogoBadge(name = item.channel.name, logoUrl = item.channel.logoUrl, size = 56.dp)
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("fav_btn_${item.channel.channelKey}")
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (isFavorite) "Remove ${item.channel.name} from favorites" else "Add ${item.channel.name} to favorites",
                        tint = if (isFavorite) tokens.playAccent else tokens.textSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(item.channel.name, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = listOfNotNull(item.channel.countryCode, item.channel.primaryGroup, item.channel.languageNames).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = if (isSelected) tokens.playAccent else tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (nowProg != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Now: ${nowProg.title} (${remMins}m left)",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.playAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ChannelCompactRow(
    item: ChannelWithStreams,
    nowAndNext: List<XmltvProgramEntity>,
    isFavorite: Boolean,
    isSelected: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val nowProg = nowAndNext.firstOrNull()
    val nextProg = nowAndNext.getOrNull(1)

    PlayAllCard(
        elevated = isSelected,
        onClick = onPlay,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelLogoBadge(name = item.channel.name, logoUrl = item.channel.logoUrl, size = 46.dp, cornerRadius = 10.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.channel.name, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${item.channel.countryName} • ${item.channel.primaryGroup}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSelected) tokens.playAccent else tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (nowProg != null) {
                    Text(
                        text = buildString {
                            append("Now: ${nowProg.title}")
                            if (nextProg != null) append(" • Next: ${nextProg.title}")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.playAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = "Favorite",
                    tint = if (isFavorite) tokens.playAccent else tokens.textSecondary
                )
            }
        }
    }
}
