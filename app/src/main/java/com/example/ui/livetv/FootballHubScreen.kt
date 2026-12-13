package com.example.ui.livetv

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ChannelEntity
import com.example.data.local.FootballMatchEntity
import com.example.data.local.MatchStreamEntity
import com.example.data.local.MatchWithBroadcasts
import com.example.playback.PlayAllPlaybackController
import com.example.playback.PlaybackUiState
import com.example.ui.components.PlayAllCard
import com.example.ui.theme.LocalPlayAllTokens
import com.example.ui.viewmodel.FootballSectionTab
import com.example.ui.viewmodel.FootballViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FootballHubScreen(
    viewModel: FootballViewModel,
    playbackController: PlayAllPlaybackController,
    playbackState: PlaybackUiState,
    favoriteChannelKeys: Set<String>,
    onToggleFavoriteChannel: (ChannelEntity) -> Unit,
    isFullscreen: Boolean,
    onSetFullscreen: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    bottomContentPadding: Dp
) {
    val tokens = LocalPlayAllTokens.current
    val context = LocalContext.current

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val selectedCompetition by viewModel.selectedCompetition.collectAsStateWithLifecycle()
    val searchQuery by viewModel.sportsSearchQuery.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val isLoadingStandings by viewModel.isLoadingStandings.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val standingsError by viewModel.standingsError.collectAsStateWithLifecycle()
    val competitions by viewModel.competitions.collectAsStateWithLifecycle()
    val matches by viewModel.filteredMatches.collectAsStateWithLifecycle()
    val liveMatchCount by viewModel.liveMatchCount.collectAsStateWithLifecycle()
    val standings by viewModel.standings.collectAsStateWithLifecycle()
    val effectiveStandingsComp by viewModel.effectiveStandingsCompetition.collectAsStateWithLifecycle()
    val highlights by viewModel.highlights.collectAsStateWithLifecycle()
    val sportsChannels by viewModel.sportsChannels.collectAsStateWithLifecycle()
    val channelHealth by viewModel.channelHealthMap.collectAsStateWithLifecycle()
    val favoriteTeams by viewModel.favoriteTeams.collectAsStateWithLifecycle()
    val favoriteTeamIds by viewModel.favoriteTeamIds.collectAsStateWithLifecycle()
    val reminderMatchIds by viewModel.reminderMatchIds.collectAsStateWithLifecycle()
    val activeFootballChannel by viewModel.activeFootballChannel.collectAsStateWithLifecycle()

    var pendingBroadcastMatch by remember { mutableStateOf<MatchWithBroadcasts?>(null) }
    var pendingReminderMatch by remember { mutableStateOf<FootballMatchEntity?>(null) }
    var externalNotice by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingReminderMatch?.let { viewModel.toggleMatchReminder(it) }
        pendingReminderMatch = null
    }

    LaunchedEffect(Unit) {
        viewModel.ensureLoadedOnVisit()
    }

    val launchMatchStream: (FootballMatchEntity, MatchStreamEntity, List<MatchStreamEntity>) -> Unit =
        { match, chosen, allVerified ->
            val matchTitle = "${match.homeTeamName} vs ${match.awayTeamName}"
            val isExternal = chosen.requiresExternalLaunch ||
                chosen.streamType in setOf("YOUTUBE_OFFICIAL", "LICENSED_PARTNER", "EXTERNAL_BROADCASTER")
            if (isExternal) {
                val opened = playbackController.openExternalBroadcastUrl(chosen.streamUrl)
                if (!opened) {
                    externalNotice = "Could not open ${chosen.providerName} broadcast link on this device."
                }
            } else {
                val ordered = listOf(chosen) + allVerified.filter { it.streamId != chosen.streamId }
                val wrapped = playbackController.playMatchBroadcast(
                    matchId = match.matchId,
                    matchTitle = matchTitle,
                    competitionName = match.competitionName,
                    verifiedInAppStreams = ordered
                )
                if (wrapped != null) {
                    viewModel.openFootballChannel(wrapped)
                }
            }
        }

    // Fullscreen player when playing a match stream or sports channel inside Football Hub
    if (isFullscreen && activeFootballChannel != null) {
        BackHandler { onSetFullscreen(false) }
        LiveTvPlayerSection(
            channel = activeFootballChannel!!,
            playbackState = playbackState,
            player = playbackController.getPlayerForView(),
            filteredChannels = sportsChannels,
            nowAndNextPrograms = emptyList(),
            isFullscreen = true,
            onToggleFullscreen = onSetFullscreen,
            onClose = {
                onSetFullscreen(false)
                playbackController.stopPlayback()
                viewModel.closeFootballPlayer()
            },
            onRetry = { playbackController.playLiveChannel(activeFootballChannel!!, bypassMeteredPrompt = true) },
            onTryAnotherStation = {
                val next = sportsChannels.firstOrNull { it.channel.channelKey != activeFootballChannel!!.channel.channelKey }
                if (next != null) {
                    viewModel.openFootballChannel(next)
                    playbackController.playLiveChannel(next)
                }
            },
            onSelectChannel = { next ->
                viewModel.openFootballChannel(next)
                playbackController.playLiveChannel(next)
            },
            onGoLive = { playbackController.goLive() },
            onToggleDataSaver = { playbackController.setDataSaverCap(it) },
            onSelectTrack = { playbackController.selectTrack(it) },
            onResetVideoQualityAuto = { playbackController.clearVideoQualityOverride() },
            onEnterPip = onEnterPip,
            onSelectLiveSource = { playbackController.switchLiveSource(it) }
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Inline Football Live Player
        if (activeFootballChannel != null) {
            LiveTvPlayerSection(
                channel = activeFootballChannel!!,
                playbackState = playbackState,
                player = playbackController.getPlayerForView(),
                filteredChannels = sportsChannels,
                nowAndNextPrograms = emptyList(),
                isFullscreen = false,
                onToggleFullscreen = onSetFullscreen,
                onClose = {
                    playbackController.stopPlayback()
                    viewModel.closeFootballPlayer()
                },
                onRetry = { playbackController.playLiveChannel(activeFootballChannel!!, bypassMeteredPrompt = true) },
                onTryAnotherStation = {
                    val next = sportsChannels.firstOrNull { it.channel.channelKey != activeFootballChannel!!.channel.channelKey }
                    if (next != null) {
                        viewModel.openFootballChannel(next)
                        playbackController.playLiveChannel(next)
                    }
                },
                onSelectChannel = { next ->
                    viewModel.openFootballChannel(next)
                    playbackController.playLiveChannel(next)
                },
                onGoLive = { playbackController.goLive() },
                onToggleDataSaver = { playbackController.setDataSaverCap(it) },
                onSelectTrack = { playbackController.selectTrack(it) },
                onResetVideoQualityAuto = { playbackController.clearVideoQualityOverride() },
                onEnterPip = onEnterPip,
                onSelectLiveSource = { playbackController.switchLiveSource(it) }
            )
        }

        // Sub-navigation Pills: Live, Today, Upcoming, Standings, Highlights, Sports TV, My Teams
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(FootballSectionTab.entries, key = { it.name }) { tab ->
                val isSelected = selectedTab == tab
                val labelText = if (tab == FootballSectionTab.LIVE && liveMatchCount > 0) {
                    "Live ($liveMatchCount)"
                } else {
                    tab.label
                }
                FilterChip(
                    selected = isSelected,
                    onClick = { viewModel.selectTab(tab) },
                    label = { Text(labelText) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = if (tab == FootballSectionTab.LIVE) tokens.liveBadge else tokens.selectionAccent,
                        selectedLabelColor = if (tab == FootballSectionTab.LIVE) tokens.onLiveBadge else tokens.onSelectionAccent,
                        containerColor = tokens.cardSurface,
                        labelColor = tokens.textPrimary
                    ),
                    modifier = Modifier.testTag("football_tab_${tab.name}")
                )
            }
        }

        // Search + Refresh Row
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
                placeholder = { Text("Search teams, matches, sports channels...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                    .testTag("football_search_input")
            )

            IconButton(
                onClick = { viewModel.refreshAll() },
                modifier = Modifier.testTag("football_refresh_button")
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = tokens.playAccent)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh football & sports", tint = tokens.textPrimary)
                }
            }
        }

        // Competition Filter Chips (hidden only on Sports TV / Highlights where irrelevant)
        if (selectedTab != FootballSectionTab.CHANNELS && selectedTab != FootballSectionTab.HIGHLIGHTS) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedTab != FootballSectionTab.STANDINGS) {
                    item(key = "ALL") {
                        FilterChip(
                            selected = selectedCompetition == "ALL",
                            onClick = { viewModel.selectCompetition("ALL") },
                            label = { Text("All Leagues") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = tokens.playAccent,
                                selectedLabelColor = tokens.onPlayAccent,
                                containerColor = tokens.cardSurface,
                                labelColor = tokens.textPrimary
                            ),
                            modifier = Modifier.testTag("football_comp_ALL")
                        )
                    }
                }
                items(competitions, key = { it.code }) { comp ->
                    val activeCode = if (selectedTab == FootballSectionTab.STANDINGS) effectiveStandingsComp else selectedCompetition
                    FilterChip(
                        selected = activeCode == comp.code,
                        onClick = { viewModel.selectCompetition(comp.code) },
                        label = { Text(comp.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = tokens.playAccent,
                            selectedLabelColor = tokens.onPlayAccent,
                            containerColor = tokens.cardSurface,
                            labelColor = tokens.textPrimary
                        ),
                        modifier = Modifier.testTag("football_comp_${comp.code}")
                    )
                }
            }
        }

        // Non-blocking sync status or external link alert
        val activeBanner = externalNotice ?: statusMessage
        if (!activeBanner.isNullOrBlank()) {
            Surface(
                color = tokens.elevatedSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = activeBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        externalNotice = null
                        viewModel.clearStatusMessage()
                    }) {
                        Text("Dismiss", color = tokens.playAccent)
                    }
                }
            }
        }

        // Main Content Region
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 6.dp,
                bottom = bottomContentPadding + 18.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedTab) {
                FootballSectionTab.LIVE,
                FootballSectionTab.TODAY,
                FootballSectionTab.UPCOMING,
                FootballSectionTab.MY_TEAMS -> {
                    if (selectedTab == FootballSectionTab.MY_TEAMS && favoriteTeams.isNotEmpty()) {
                        item(key = "fav_teams_row") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(favoriteTeams, key = { it.teamId }) { team ->
                                    Surface(
                                        color = tokens.cardSurface,
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            TeamBadgeAvatar(name = team.teamName, badgeUrl = team.badgeUrl, sizeDp = 24)
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(team.teamName, style = MaterialTheme.typography.labelMedium, color = tokens.textPrimary)
                                            IconButton(
                                                onClick = { viewModel.toggleFavoriteTeam(team.teamId, team.teamName, team.badgeUrl) },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(Icons.Filled.Close, contentDescription = "Remove favorite team", modifier = Modifier.size(14.dp), tint = tokens.textSecondary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isRefreshing && matches.isEmpty()) {
                        item(key = "loading_matches") {
                            LoadingStateCard("Fetching football fixtures & live scores...")
                        }
                    } else if (matches.isEmpty()) {
                        item(key = "empty_matches") {
                            val (title, subtitle) = when (selectedTab) {
                                FootballSectionTab.LIVE -> "No live matches right now" to "Switch to Today or Upcoming to browse scheduled kickoffs and set reminders."
                                FootballSectionTab.MY_TEAMS -> "No favorite team fixtures" to "Tap the star icon on any team badge in a match card to follow your teams."
                                FootballSectionTab.UPCOMING -> "No upcoming fixtures cached" to "Tap Refresh when online to sync the latest schedule."
                                else -> "No matches found for today" to "Try selecting All Leagues, browsing Upcoming fixtures, or refreshing when connected."
                            }
                            val secondaryLabel = when {
                                selectedCompetition != "ALL" -> "All Leagues"
                                selectedTab == FootballSectionTab.LIVE || selectedTab == FootballSectionTab.TODAY -> "Browse Upcoming"
                                else -> null
                            }
                            val onSecondary: (() -> Unit)? = when {
                                selectedCompetition != "ALL" -> { { viewModel.selectCompetition("ALL") } }
                                selectedTab == FootballSectionTab.LIVE || selectedTab == FootballSectionTab.TODAY -> { { viewModel.selectTab(FootballSectionTab.UPCOMING) } }
                                else -> null
                            }
                            EmptyStateCard(
                                title = title,
                                subtitle = subtitle,
                                actionLabel = "Refresh",
                                onAction = { viewModel.refreshAll() },
                                secondaryActionLabel = secondaryLabel,
                                onSecondaryAction = onSecondary
                            )
                        }
                    } else {
                        items(matches, key = { it.match.matchId }) { item ->
                            FootballMatchCard(
                                item = item,
                                favoriteTeamIds = favoriteTeamIds,
                                isReminderSet = item.match.matchId in reminderMatchIds,
                                onToggleFavoriteTeam = { id, name, badge ->
                                    viewModel.toggleFavoriteTeam(id, name, badge)
                                },
                                onToggleReminder = { match ->
                                    val isAdding = match.matchId !in reminderMatchIds
                                    if (isAdding &&
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        pendingReminderMatch = match
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        viewModel.toggleMatchReminder(match)
                                    }
                                },
                                onWatchLive = { clicked ->
                                    val verified = clicked.verifiedStreams
                                    if (verified.size == 1) {
                                        launchMatchStream(clicked.match, verified.first(), verified)
                                    } else if (verified.size > 1) {
                                        pendingBroadcastMatch = clicked
                                    }
                                },
                                onOpenHighlight = { hl ->
                                    if (!playbackController.openExternalBroadcastUrl(hl.officialUrl)) {
                                        externalNotice = "Could not open official highlight link."
                                    }
                                }
                            )
                        }
                    }
                }

                FootballSectionTab.STANDINGS -> {
                    if (isLoadingStandings && standings.isEmpty()) {
                        item(key = "standings_loading") {
                            LoadingStateCard("Loading league standings...")
                        }
                    } else if (standings.isEmpty()) {
                        item(key = "standings_empty") {
                            EmptyStateCard(
                                title = standingsError ?: "No standings loaded yet",
                                subtitle = "Select a league above or tap Retry when online to load the table.",
                                actionLabel = "Retry",
                                onAction = { viewModel.refreshStandingsFor(effectiveStandingsComp) }
                            )
                        }
                    } else {
                        item(key = "standings_table") {
                            PlayAllCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(tokens.elevatedSurface)
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("#", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary, modifier = Modifier.width(26.dp), textAlign = TextAlign.Center)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Club", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary, modifier = Modifier.weight(1f))
                                        Text("P", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary, modifier = Modifier.width(24.dp), textAlign = TextAlign.End)
                                        Text("GD", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary, modifier = Modifier.width(30.dp), textAlign = TextAlign.End)
                                        Text("PTS", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = tokens.textPrimary, modifier = Modifier.width(30.dp), textAlign = TextAlign.End)
                                    }
                                    standings.forEach { row ->
                                        StandingsRowCard(
                                            row = row,
                                            isFavoriteTeam = row.teamId in favoriteTeamIds
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                FootballSectionTab.HIGHLIGHTS -> {
                    if (highlights.isEmpty()) {
                        item(key = "empty_highlights") {
                            EmptyStateCard(
                                title = "No official highlights available",
                                subtitle = if (viewModel.isSupabaseConfigured) {
                                    "Official licensed match highlights will appear here once published by admins."
                                } else {
                                    "Connect a configured Supabase broadcast backend to publish official match highlights."
                                },
                                actionLabel = "Refresh",
                                onAction = { viewModel.refreshAll() }
                            )
                        }
                    } else {
                        items(highlights, key = { it.highlightId }) { item ->
                            HighlightCard(
                                item = item,
                                onOpen = {
                                    if (!playbackController.openExternalBroadcastUrl(item.officialUrl)) {
                                        externalNotice = "Could not open official highlight link."
                                    }
                                }
                            )
                        }
                    }
                }

                FootballSectionTab.CHANNELS -> {
                    if (isRefreshing && sportsChannels.isEmpty()) {
                        item(key = "loading_sports_tv") {
                            LoadingStateCard("Syncing official iptv-org sports directory...")
                        }
                    } else if (sportsChannels.isEmpty()) {
                        item(key = "empty_sports_tv") {
                            EmptyStateCard(
                                title = "No sports channels cached",
                                subtitle = "Tap Refresh when connected to fetch https://iptv-org.github.io/iptv/categories/sports.m3u",
                                actionLabel = "Refresh Sports TV",
                                onAction = { viewModel.refreshAll() }
                            )
                        }
                    } else {
                        items(sportsChannels, key = { it.channel.channelKey }) { ch ->
                            SportsChannelRowCard(
                                channel = ch,
                                health = channelHealth[ch.channel.channelKey],
                                isFavorite = ch.channel.channelKey in favoriteChannelKeys,
                                isPlaying = activeFootballChannel?.channel?.channelKey == ch.channel.channelKey,
                                onPlay = {
                                    viewModel.openFootballChannel(ch)
                                    playbackController.playLiveChannel(ch)
                                },
                                onToggleFavorite = { onToggleFavoriteChannel(ch.channel) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Multi-provider Authorized Broadcast Chooser Modal
    pendingBroadcastMatch?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { pendingBroadcastMatch = null },
            containerColor = tokens.elevatedSurface,
            contentColor = tokens.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${item.match.homeTeamName} vs ${item.match.awayTeamName}",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Select an authorized broadcast source",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
                item.verifiedStreams.forEach { stream ->
                    val isExternal = stream.requiresExternalLaunch ||
                        stream.streamType in setOf("YOUTUBE_OFFICIAL", "LICENSED_PARTNER", "EXTERNAL_BROADCASTER")
                    Surface(
                        onClick = {
                            pendingBroadcastMatch = null
                            launchMatchStream(item.match, stream, item.verifiedStreams)
                        },
                        color = tokens.cardSurface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isExternal) Icons.AutoMirrored.Filled.OpenInNew else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = tokens.playAccent
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stream.providerName, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                Text(
                                    text = listOfNotNull(streamTypeLabel(stream), stream.qualityLabel, stream.language).joinToString(" • "),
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
}

@Composable
private fun LoadingStateCard(message: String) {
    val tokens = LocalPlayAllTokens.current
    PlayAllCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = tokens.playAccent)
            Spacer(modifier = Modifier.width(12.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
        }
    }
}

@Composable
private fun EmptyStateCard(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    val tokens = LocalPlayAllTokens.current
    PlayAllCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Filled.SportsSoccer, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(32.dp))
            Spacer(modifier = Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.playAccent, contentColor = tokens.onPlayAccent)
                ) {
                    Text(actionLabel)
                }
                if (secondaryActionLabel != null && onSecondaryAction != null) {
                    OutlinedButton(onClick = onSecondaryAction) {
                        Text(secondaryActionLabel)
                    }
                }
            }
        }
    }
}
