package com.example.ui.settings

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.data.iptv.CountryNames
import com.example.data.iptv.IptvDirectoryRepository
import com.example.data.iptv.SyncOutcome
import com.example.data.media.LocalMediaRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.preferences.UserSettings
import com.example.playback.PlayAllPlaybackController
import com.example.ui.components.PlayAllCard
import com.example.ui.theme.LocalPlayAllTokens
import com.example.ui.theme.NowPlayingLayout
import com.example.ui.theme.PlayAllBlue
import com.example.ui.theme.PlayAllLime
import com.example.ui.theme.PlayAllThemeMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    settingsRepository: SettingsRepository,
    iptvRepository: IptvDirectoryRepository,
    localMediaRepository: LocalMediaRepository,
    playbackController: PlayAllPlaybackController? = null,
    bottomContentPadding: Dp
) {
    val tokens = LocalPlayAllTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val syncState by iptvRepository.observeSyncState().collectAsStateWithLifecycle(initialValue = null)
    val sourceConfigs by iptvRepository.observeSourceConfigs().collectAsStateWithLifecycle(initialValue = emptyList())
    val userPlaylists by iptvRepository.observeUserPlaylists().collectAsStateWithLifecycle(initialValue = emptyList())
    val xmltvSources by iptvRepository.observeXmltvSources().collectAsStateWithLifecycle(initialValue = emptyList())

    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showCountryMenu by remember { mutableStateOf(false) }
    var showAddM3uDialog by remember { mutableStateOf(false) }
    var showAddXmltvDialog by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var confirmAction by remember { mutableStateOf<ConfirmActionType?>(null) }
    var tsCacheBytes by remember { mutableLongStateOf(playbackController?.getTimeShiftCacheBytes() ?: 0L) }

    LaunchedEffect(Unit) {
        iptvRepository.ensureDefaultSourcesSeeded()
        tsCacheBytes = playbackController?.getTimeShiftCacheBytes() ?: 0L
    }

    val m3uFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = iptvRepository.importCustomPlaylistFromUri("Local M3U", uri)
                statusBanner = when (res) {
                    is SyncOutcome.Success -> "Imported ${res.channelCount} stations from file."
                    is SyncOutcome.Error -> res.message
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Settings, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(26.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text("Settings", style = MaterialTheme.typography.headlineSmall, color = tokens.textPrimary)
        }

        if (!statusBanner.isNullOrBlank()) {
            Surface(
                color = tokens.elevatedSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(statusBanner!!, style = MaterialTheme.typography.bodySmall, color = tokens.playAccent, modifier = Modifier.weight(1f))
                    TextButton(onClick = { statusBanner = null }) { Text("OK", color = tokens.textPrimary) }
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomContentPadding + 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Appearance (5 Instant Preview Themes)
            item {
                SectionHeading("Appearance", Icons.Filled.Palette)
                PlayAllCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Theme (instant live preview)", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                        PlayAllThemeMode.entries.forEach { mode ->
                            val selected = settings.themeMode == mode
                            Surface(
                                onClick = { scope.launch { settingsRepository.setThemeMode(mode) } },
                                color = if (selected) tokens.selectionAccent.copy(alpha = 0.22f) else tokens.elevatedSurface,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 0.75.dp,
                                    color = if (selected) tokens.selectionAccent else tokens.glassHighlightBorder.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("theme_option_${mode.name}")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ThemeSwatchDots(mode = mode)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(mode.label, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                        Text(mode.description, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                    }
                                    if (selected) {
                                        Icon(Icons.Filled.Check, contentDescription = "Selected", tint = tokens.playAccent)
                                    }
                                }
                            }
                        }

                        Text("Default Now Playing Layout", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NowPlayingLayout.entries.forEach { layout ->
                                FilterChip(
                                    selected = settings.nowPlayingLayout == layout,
                                    onClick = { scope.launch { settingsRepository.setNowPlayingLayout(layout) } },
                                    label = { Text(layout.label) }
                                )
                            }
                        }

                        SettingsSwitchRow(
                            title = "Reduced Transparency",
                            subtitle = "Uses opaque tinted surfaces for Liquid Glass",
                            checked = settings.reducedTransparency,
                            onCheckedChange = { scope.launch { settingsRepository.setReducedTransparency(it) } }
                        )
                        SettingsSwitchRow(
                            title = "Reduced Motion",
                            subtitle = "Freezes turntable rotation and simplifies transitions",
                            checked = settings.reducedMotion,
                            onCheckedChange = { scope.launch { settingsRepository.setReducedMotion(it) } }
                        )
                    }
                }
            }

            // 2. Playback, Seek Step & Live TV TimeShift
            item {
                SectionHeading("Live TV, Seek & TimeShift", Icons.Filled.Tv)
                PlayAllCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showCountryMenu = true }
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Preferred Country", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                    Text(
                                        if (settings.preferredCountryCode == "ALL") "All countries"
                                        else "${CountryNames.resolveName(settings.preferredCountryCode)} (${settings.preferredCountryCode})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.playAccent
                                    )
                                }
                                Text("Change", style = MaterialTheme.typography.labelLarge, color = tokens.selectionAccent)
                            }
                            DropdownMenu(expanded = showCountryMenu, onDismissRequest = { showCountryMenu = false }) {
                                listOf("UG", "KE", "TZ", "RW", "NG", "ZA", "US", "GB", "ALL").forEach { code ->
                                    DropdownMenuItem(
                                        text = { Text(if (code == "ALL") "All countries" else "${CountryNames.resolveName(code)} ($code)") },
                                        onClick = {
                                            scope.launch { settingsRepository.setPreferredCountry(code) }
                                            showCountryMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        Text("Double-Tap & Button Seek Step", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(5, 10, 15, 30).forEach { sec ->
                                FilterChip(
                                    selected = settings.seekStepSeconds == sec,
                                    onClick = { scope.launch { settingsRepository.setSeekStepSeconds(sec) } },
                                    label = { Text("${sec}s") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = tokens.playAccent,
                                        selectedLabelColor = tokens.onPlayAccent
                                    ),
                                    modifier = Modifier.testTag("settings_seek_${sec}s")
                                )
                            }
                        }

                        Text("Live TV TimeShift Rolling Buffer", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                        Text(
                            "Opt-in app-private rolling rewind buffer for clear, unprotected HLS streams. Encrypted streams stay Live only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                        val tsOptions = listOf(
                            0 to "Off",
                            30 to "30s",
                            60 to "1m",
                            300 to "5m",
                            600 to "10m",
                            900 to "15m",
                            1800 to "30m",
                            3600 to "60m"
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            tsOptions.forEach { (sec, lbl) ->
                                FilterChip(
                                    selected = settings.timeShiftSeconds == sec,
                                    onClick = { scope.launch { settingsRepository.setTimeShiftSeconds(sec) } },
                                    label = { Text(lbl) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = tokens.selectionAccent,
                                        selectedLabelColor = tokens.onSelectionAccent
                                    ),
                                    modifier = Modifier.testTag("settings_timeshift_${sec}s")
                                )
                            }
                        }
                        if (settings.timeShiftSeconds > 0 || tsCacheBytes > 0L) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Rolling cache: ${String.format("%.1f", tsCacheBytes / (1024f * 1024f))} MB",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.textSecondary
                                )
                                TextButton(onClick = {
                                    playbackController?.clearTimeShiftCache()
                                    tsCacheBytes = 0L
                                    statusBanner = "TimeShift rolling buffer cleared."
                                }) {
                                    Text("Clear Buffer", color = tokens.playAccent)
                                }
                            }
                        }

                        SettingsSwitchRow(
                            title = "Wi-Fi-Only Live TV",
                            subtitle = "Block live streaming on metered cellular networks",
                            checked = settings.wifiOnlyStreaming,
                            onCheckedChange = { scope.launch { settingsRepository.setWifiOnlyStreaming(it) } }
                        )
                        SettingsSwitchRow(
                            title = "Confirm Before Mobile Data",
                            subtitle = "Ask before starting Live TV on cellular data",
                            checked = settings.confirmMobileData,
                            onCheckedChange = { scope.launch { settingsRepository.setConfirmMobileData(it) } }
                        )
                        SettingsSwitchRow(
                            title = "Background Audio for Live TV",
                            subtitle = "Continue stream audio when app moves to background",
                            checked = settings.backgroundAudioLiveTv,
                            onCheckedChange = { scope.launch { settingsRepository.setBackgroundAudioLiveTv(it) } }
                        )
                    }
                }
            }

            // 3. Multi-Source IPTV Directories, Custom M3U & XMLTV Guide
            item {
                SectionHeading("Directory Sources, Playlists & TV Guide", Icons.AutoMirrored.Filled.PlaylistAdd)
                PlayAllCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val lastSyncText = syncState?.takeIf { it.lastSuccessAt > 0L }?.let {
                            "Primary sync: ${DateUtils.getRelativeTimeSpanString(it.lastSuccessAt)} (${it.channelCount} stations)"
                        } ?: "Multi-source public IPTV directory + iptv-org JSON enrichment"
                        Text(lastSyncText, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)

                        sourceConfigs.forEach { src ->
                            Surface(
                                color = tokens.elevatedSurface,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(src.displayName, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                                        val ageText = if (src.lastSuccessAt > 0L) {
                                            "${src.lastGoodCount} stations • ${DateUtils.getRelativeTimeSpanString(src.lastSuccessAt)}"
                                        } else {
                                            "Pending sync • ${src.refreshIntervalHours}h refresh"
                                        }
                                        Text(ageText, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                        src.lastError?.let { err ->
                                            Text(err, style = MaterialTheme.typography.labelSmall, color = tokens.liveBadge)
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                val res = iptvRepository.refreshSourceById(src.sourceId)
                                                statusBanner = when (res) {
                                                    is SyncOutcome.Success -> "Updated ${src.displayName} (${res.channelCount} stations)."
                                                    is SyncOutcome.Error -> "${src.displayName}: ${res.message}"
                                                }
                                            }
                                        },
                                        enabled = src.isEnabled
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh ${src.displayName}", tint = tokens.playAccent)
                                    }
                                    Switch(
                                        checked = src.isEnabled,
                                        onCheckedChange = { enabled ->
                                            scope.launch { iptvRepository.setSourceEnabled(src.sourceId, enabled) }
                                        }
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        val res = iptvRepository.refreshBuiltinIfNeeded(force = true)
                                        statusBanner = when (res) {
                                            is SyncOutcome.Success -> "Directories updated (${res.channelCount} stations)."
                                            is SyncOutcome.Error -> res.message
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.playAccent, contentColor = tokens.onPlayAccent)
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Refresh All")
                            }
                            OutlinedButton(onClick = { scope.launch { localMediaRepository.scanAudioLibrary(); statusBanner = "Audio rescan completed." } }) {
                                Text("Rescan Music")
                            }
                        }

                        Text("Custom M3U Sources (${userPlaylists.size})", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { showAddM3uDialog = true }) { Text("Add HTTPS M3U") }
                            OutlinedButton(onClick = { m3uFileLauncher.launch(arrayOf("audio/x-mpegurl", "application/vnd.apple.mpegurl", "*/*")) }) { Text("Import M3U File") }
                        }
                        userPlaylists.forEach { pl ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.name, style = MaterialTheme.typography.bodyMedium, color = tokens.textPrimary)
                                    Text("${pl.sourceDisplayLabel} • ${pl.channelCount} stations", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                }
                                IconButton(onClick = { scope.launch { iptvRepository.removeCustomPlaylist(pl.id) } }) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove playlist", tint = tokens.liveBadge)
                                }
                            }
                        }

                        Text("Optional XMLTV TV Guide (${xmltvSources.size})", style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
                        OutlinedButton(onClick = { showAddXmltvDialog = true }) { Text("Add HTTPS XMLTV Guide") }
                        xmltvSources.forEach { src ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(src.name, style = MaterialTheme.typography.bodyMedium, color = tokens.textPrimary)
                                    Text("${src.programCount} scheduled programs", style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                                }
                                IconButton(onClick = { scope.launch { iptvRepository.removeXmltvSource(src.id) } }) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove guide", tint = tokens.liveBadge)
                                }
                            }
                        }
                    }
                }
            }

            // 4. Storage & Privacy Controls
            item {
                SectionHeading("Storage & Privacy", Icons.Filled.DeleteOutline)
                PlayAllCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { confirmAction = ConfirmActionType.CLEAR_IMAGE_CACHE },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Clear Cached Images & Thumbnails") }

                        OutlinedButton(
                            onClick = { confirmAction = ConfirmActionType.CLEAR_HISTORY },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Clear Watch & Listening History") }

                        OutlinedButton(
                            onClick = { confirmAction = ConfirmActionType.CLEAR_FAVORITES },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Clear Favorite Stations", color = tokens.liveBadge) }

                        if (settings.privateVaultPinHash != null) {
                            OutlinedButton(
                                onClick = { confirmAction = ConfirmActionType.RESET_VAULT_PIN },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Reset Private Vault PIN") }
                        }
                    }
                }
            }

            // 5. About & Disclosures (exact full brand text)
            item {
                SectionHeading("About", Icons.Filled.Info)
                PlayAllCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.brand_full_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.textPrimary,
                            modifier = Modifier.testTag("settings_about_brand")
                        )
                        Text(
                            text = stringResource(R.string.brand_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.playAccent
                        )
                        Text(
                            text = "Version ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                        Text(
                            text = stringResource(R.string.third_party_disclosure),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                        Text(
                            text = stringResource(R.string.country_origin_disclaimer),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                        TextButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/iptv-org/iptv"))
                                context.startActivity(intent)
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("iptv-org Directory Source (GitHub)", color = tokens.selectionAccent)
                        }
                    }
                }
            }
        }
    }

    if (showAddM3uDialog || showAddXmltvDialog) {
        val isXmltv = showAddXmltvDialog
        AlertDialog(
            onDismissRequest = { showAddM3uDialog = false; showAddXmltvDialog = false; customName = ""; customUrl = "" },
            title = { Text(if (isXmltv) "Add XMLTV TV Guide" else "Add Custom HTTPS M3U") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = customName, onValueChange = { customName = it }, label = { Text("Display Name") }, singleLine = true)
                    OutlinedTextField(value = customUrl, onValueChange = { customUrl = it }, label = { Text("HTTPS URL") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val nameSnapshot = customName
                    val urlSnapshot = customUrl
                    showAddM3uDialog = false
                    showAddXmltvDialog = false
                    customName = ""
                    customUrl = ""
                    scope.launch {
                        val res = if (isXmltv) iptvRepository.importXmltvGuide(nameSnapshot, urlSnapshot)
                        else iptvRepository.importCustomPlaylistFromUrl(nameSnapshot, urlSnapshot)
                        statusBanner = when (res) {
                            is SyncOutcome.Success -> "Imported ${res.channelCount} entries."
                            is SyncOutcome.Error -> res.message
                        }
                    }
                }) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showAddM3uDialog = false; showAddXmltvDialog = false }) { Text("Cancel") }
            }
        )
    }

    confirmAction?.let { action ->
        AlertDialog(
            onDismissRequest = { confirmAction = null },
            title = { Text("Confirm Action") },
            text = {
                Text(
                    when (action) {
                        ConfirmActionType.CLEAR_IMAGE_CACHE -> "Clear cached channel logos and video thumbnails? Your favorites and history will stay intact."
                        ConfirmActionType.CLEAR_HISTORY -> "Clear watch and listening history? Favorites and local files are not deleted."
                        ConfirmActionType.CLEAR_FAVORITES -> "Remove all favorite Live TV stations?"
                        ConfirmActionType.RESET_VAULT_PIN -> "Clear the Private Video Vault PIN? Videos remain on your device."
                    }
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmAction = null
                    scope.launch {
                        when (action) {
                            ConfirmActionType.CLEAR_IMAGE_CACHE -> {
                                val bytes = localMediaRepository.clearImageAndThumbnailCache()
                                statusBanner = "Cleared ${bytes / 1024} KB of cached images."
                            }
                            ConfirmActionType.CLEAR_HISTORY -> {
                                iptvRepository.clearWatchHistory()
                                localMediaRepository.clearPlaybackHistoryOnly()
                                statusBanner = "Watch and listening history cleared."
                            }
                            ConfirmActionType.CLEAR_FAVORITES -> {
                                iptvRepository.clearAllFavorites()
                                statusBanner = "All favorite stations removed."
                            }
                            ConfirmActionType.RESET_VAULT_PIN -> {
                                settingsRepository.clearPrivateVaultPin()
                                statusBanner = "Private Vault PIN cleared."
                            }
                        }
                    }
                }) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAction = null }) { Text("Cancel") }
            }
        )
    }
}

private enum class ConfirmActionType {
    CLEAR_IMAGE_CACHE,
    CLEAR_HISTORY,
    CLEAR_FAVORITES,
    RESET_VAULT_PIN
}

@Composable
private fun SectionHeading(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val tokens = LocalPlayAllTokens.current
    Row(
        modifier = Modifier.padding(bottom = 8.dp, start = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tokens.playAccent, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = tokens.textPrimary)
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ThemeSwatchDots(mode: PlayAllThemeMode) {
    val bgColor = when (mode) {
        PlayAllThemeMode.ELECTRIC_NIGHT -> Color(0xFF060E1F)
        PlayAllThemeMode.LIQUID_GLASS -> Color(0xFF182B4D)
        PlayAllThemeMode.OLED_BLACK -> Color(0xFF000000)
        PlayAllThemeMode.DAYLIGHT -> Color(0xFFF3F6FB)
        PlayAllThemeMode.ALBUM_GLOW -> Color(0xFF28183B)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(16.dp).clip(CircleShape).background(bgColor))
        Box(modifier = Modifier.size(16.dp).clip(CircleShape).background(PlayAllBlue))
        Box(modifier = Modifier.size(16.dp).clip(CircleShape).background(PlayAllLime))
    }
}
