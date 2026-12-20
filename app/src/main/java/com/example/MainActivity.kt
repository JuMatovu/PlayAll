package com.example

import android.app.PictureInPictureParams
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BroadcastOnPersonal
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.BroadcastOnPersonal
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.media.VideoMediaItem
import com.example.data.preferences.UserSettings
import com.example.playback.ActiveMediaKind
import com.example.playback.PlaybackStatus
import com.example.ui.components.PersistentMiniPlayer
import com.example.ui.home.HomeScreen
import com.example.ui.livetv.LiveTvScreen
import com.example.ui.music.MusicScreen
import com.example.ui.music.NowPlayingScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.AlbumGlowPalette
import com.example.ui.theme.LocalPlayAllTokens
import com.example.ui.theme.PlayAllTheme
import com.example.ui.theme.PlayAllThemeMode
import com.example.ui.theme.extractAlbumGlowColors
import com.example.ui.videos.VideosScreen
import com.example.ui.viewmodel.FootballViewModel
import com.example.ui.viewmodel.LiveTvViewModel
import com.example.ui.viewmodel.MusicViewModel
import com.example.ui.viewmodel.VideosViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PlayAllTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("Home", Icons.Filled.Home, Icons.Outlined.Home),
    MUSIC("Music", Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic),
    LIVE_TV("Live TV", Icons.Filled.BroadcastOnPersonal, Icons.Outlined.BroadcastOnPersonal),
    VIDEOS("Videos", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary),
    SETTINGS("Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {

    private val app: PlayAllApplication
        get() = application as PlayAllApplication

    private var isLiveFullscreen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Restore persisted theme choice synchronously before first Compose frame
        val initialSettings = app.settingsRepository.readInitialBlocking()
        app.playbackController.connect()

        setContent {
            val settings by app.settingsRepository.settingsFlow
                .collectAsStateWithLifecycle(initialValue = initialSettings)
            val playbackState by app.playbackController.uiState.collectAsStateWithLifecycle()

            var albumGlowPalette by remember { mutableStateOf<AlbumGlowPalette?>(null) }

            // Extract Album Glow palette dynamically when enabled & local artwork changes
            LaunchedEffect(settings.themeMode, playbackState.artworkUri) {
                if (settings.themeMode != PlayAllThemeMode.ALBUM_GLOW) {
                    albumGlowPalette = null
                    return@LaunchedEffect
                }
                val uriStr = playbackState.artworkUri
                if (uriStr.isNullOrBlank()) {
                    albumGlowPalette = null
                } else {
                    albumGlowPalette = withContext(Dispatchers.IO) {
                        runCatching {
                            val bmp: Bitmap? = if (uriStr.startsWith("content://")) {
                                contentResolver.openInputStream(uriStr.toUri())?.use { BitmapFactory.decodeStream(it) }
                            } else {
                                BitmapFactory.decodeFile(uriStr)
                            }
                            bmp?.let {
                                val res = extractAlbumGlowColors(it)
                                it.recycle()
                                res
                            }
                        }.getOrNull()
                    }
                }
            }

            PlayAllTheme(
                themeMode = settings.themeMode,
                albumGlowPalette = albumGlowPalette,
                reducedTransparency = settings.reducedTransparency
            ) {
                PlayAllAppShell(
                    app = app,
                    settings = settings,
                    isLiveFullscreen = isLiveFullscreen,
                    onSetLiveFullscreen = { isLiveFullscreen = it },
                    onEnterPip = { enterPlayAllPip() }
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        val state = app.playbackController.uiState.value
        val settings = app.settingsRepository.readInitialBlocking()
        if (state.activeKind == ActiveMediaKind.LIVE_TV && !settings.backgroundAudioLiveTv && !isInPictureInPictureMode) {
            app.playbackController.pausePlayback()
        }
    }

    private fun enterPlayAllPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }
}

@Composable
private fun PlayAllAppShell(
    app: PlayAllApplication,
    settings: UserSettings,
    isLiveFullscreen: Boolean,
    onSetLiveFullscreen: (Boolean) -> Unit,
    onEnterPip: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Automatically index accessible device audio/videos & linked folders without popping launch permission prompts
    LaunchedEffect(Unit) {
        app.localMediaRepository.scanAllAccessibleMedia()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    app.localMediaRepository.scanAllAccessibleMedia()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val liveTvViewModel: LiveTvViewModel = viewModel(
        factory = LiveTvViewModel.Factory(app.iptvRepository, app.settingsRepository)
    )
    val footballViewModel: FootballViewModel = viewModel(
        factory = FootballViewModel.Factory(app.footballRepository, app.settingsRepository)
    )
    val musicViewModel: MusicViewModel = viewModel(
        factory = MusicViewModel.Factory(app.localMediaRepository, app.settingsRepository)
    )
    val videosViewModel: VideosViewModel = viewModel(
        factory = VideosViewModel.Factory(app.localMediaRepository, app.settingsRepository)
    )

    val playbackState by app.playbackController.uiState.collectAsStateWithLifecycle()
    val watchHistory by liveTvViewModel.watchHistory.collectAsStateWithLifecycle()
    val favoriteStations by liveTvViewModel.favoritesList.collectAsStateWithLifecycle()
    val continueWatching by videosViewModel.continueWatching.collectAsStateWithLifecycle()
    val recentlyPlayedAudio by musicViewModel.recentlyPlayedStats.collectAsStateWithLifecycle()
    val allAudioTracks by musicViewModel.allTracksRaw.collectAsStateWithLifecycle()
    val allVideos by videosViewModel.videos.collectAsStateWithLifecycle()
    val audioStats by musicViewModel.audioStats.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(PlayAllTab.HOME) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var activeLocalVideo by remember { mutableStateOf<VideoMediaItem?>(null) }

    val showChrome = !isLiveFullscreen && !showNowPlaying && activeLocalVideo == null
    val hasMiniPlayer = showChrome && playbackState.activeKind != ActiveMediaKind.NONE && playbackState.status != PlaybackStatus.IDLE
    val miniPlayerBottomReserve = if (hasMiniPlayer) 86.dp else 0.dp

    if (showNowPlaying && playbackState.activeKind == ActiveMediaKind.AUDIO) {
        val isFav = audioStats.firstOrNull { it.mediaUri == playbackState.activeMediaUri }?.isFavorite ?: false
        NowPlayingScreen(
            playbackState = playbackState,
            playbackController = app.playbackController,
            currentLayout = settings.nowPlayingLayout,
            onSelectLayout = { layout -> scope.launch { app.settingsRepository.setNowPlayingLayout(layout) } },
            isFavorite = isFav,
            reducedMotion = settings.reducedMotion,
            onToggleFavorite = {
                val track = playbackState.queue.getOrNull(playbackState.queueIndex)
                if (track != null) musicViewModel.toggleFavorite(track)
            },
            onImportLyrics = { uri ->
                val track = playbackState.queue.getOrNull(playbackState.queueIndex)
                if (track != null) {
                    scope.launch {
                        app.localMediaRepository.attachLyricsFile(track, uri)
                        app.playbackController.refreshLyricsForCurrentTrack()
                    }
                }
            },
            onDismiss = { showNowPlaying = false }
        )
        return
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = tokens.canvas,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showChrome && !useNavigationRail) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.canvas)
                    ) {
                        if (hasMiniPlayer) {
                            PersistentMiniPlayer(
                                playbackState = playbackState,
                                onExpand = {
                                    when (playbackState.activeKind) {
                                        ActiveMediaKind.AUDIO -> showNowPlaying = true
                                        ActiveMediaKind.LIVE_TV -> currentTab = PlayAllTab.LIVE_TV
                                        ActiveMediaKind.VIDEO -> {
                                            activeLocalVideo = allVideos.firstOrNull { it.uri == playbackState.activeMediaUri }
                                            currentTab = PlayAllTab.VIDEOS
                                        }
                                        ActiveMediaKind.NONE -> Unit
                                    }
                                },
                                onTogglePlayPause = { app.playbackController.togglePlayPause() },
                                onStop = {
                                    app.playbackController.stopPlayback()
                                    liveTvViewModel.closeInlinePlayer()
                                    footballViewModel.closeFootballPlayer()
                                }
                            )
                        }
                        PlayAllBottomNavigationBar(
                            currentTab = currentTab,
                            onSelectTab = { currentTab = it }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showChrome && useNavigationRail) {
                    NavigationRail(
                        containerColor = tokens.cardSurface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.statusBars)
                    ) {
                        PlayAllTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            val isCenterLive = tab == PlayAllTab.LIVE_TV
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                        modifier = if (isCenterLive) Modifier.size(28.dp) else Modifier.size(22.dp)
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = if (isCenterLive) tokens.onPlayAccent else tokens.onSelectionAccent,
                                    selectedTextColor = if (isCenterLive) tokens.playAccent else tokens.selectionAccent,
                                    indicatorColor = if (isCenterLive) tokens.playAccent else tokens.selectionAccent,
                                    unselectedIconColor = tokens.textSecondary,
                                    unselectedTextColor = tokens.textSecondary
                                )
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (showChrome) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)
                ) {
                    when (currentTab) {
                        PlayAllTab.HOME -> HomeScreen(
                            iptvRepository = app.iptvRepository,
                            hasSeenWelcome = settings.hasSeenWelcome,
                            onDismissWelcome = { scope.launch { app.settingsRepository.markWelcomeSeen() } },
                            watchHistory = watchHistory,
                            favorites = favoriteStations,
                            continueWatching = continueWatching,
                            recentlyPlayedAudio = recentlyPlayedAudio,
                            allAudioTracks = allAudioTracks,
                            allVideos = allVideos,
                            onOpenLiveTv = { currentTab = PlayAllTab.LIVE_TV },
                            onWatchStationKey = { key ->
                                currentTab = PlayAllTab.LIVE_TV
                                liveTvViewModel.openChannelByKey(key) { ch ->
                                    app.playbackController.playLiveChannel(ch)
                                }
                            },
                            onOpenChannel = { ch ->
                                currentTab = PlayAllTab.LIVE_TV
                                liveTvViewModel.openChannelPlayer(ch)
                                app.playbackController.playLiveChannel(ch)
                            },
                            onOpenMusicSetup = { currentTab = PlayAllTab.MUSIC },
                            onOpenVideosSetup = { currentTab = PlayAllTab.VIDEOS },
                            onPlayAudioTrack = { track ->
                                val idx = allAudioTracks.indexOfFirst { it.uri == track.uri }.coerceAtLeast(0)
                                app.playbackController.playAudioQueue(allAudioTracks.ifEmpty { listOf(track) }, idx)
                                showNowPlaying = true
                            },
                            onPlayVideoUri = { uri, posMs ->
                                val found = allVideos.firstOrNull { it.uri == uri }
                                if (found != null) {
                                    activeLocalVideo = found
                                    currentTab = PlayAllTab.VIDEOS
                                    app.playbackController.playVideo(found, posMs)
                                }
                            },
                            bottomContentPadding = if (useNavigationRail) miniPlayerBottomReserve else 12.dp
                        )

                        PlayAllTab.MUSIC -> MusicScreen(
                            viewModel = musicViewModel,
                            playbackController = app.playbackController,
                            exploreListMode = settings.exploreListMode || settings.reducedMotion,
                            onOpenNowPlaying = { showNowPlaying = true },
                            bottomContentPadding = if (useNavigationRail) miniPlayerBottomReserve else 12.dp
                        )

                        PlayAllTab.LIVE_TV -> LiveTvScreen(
                            viewModel = liveTvViewModel,
                            footballViewModel = footballViewModel,
                            playbackController = app.playbackController,
                            playbackState = playbackState,
                            compactListMode = settings.compactLiveTvList,
                            onToggleCompactList = { scope.launch { app.settingsRepository.setCompactLiveTvList(it) } },
                            isFullscreen = isLiveFullscreen,
                            onSetFullscreen = onSetLiveFullscreen,
                            onEnterPip = onEnterPip,
                            bottomContentPadding = if (useNavigationRail) miniPlayerBottomReserve else 12.dp
                        )

                        PlayAllTab.VIDEOS -> VideosScreen(
                            viewModel = videosViewModel,
                            playbackController = app.playbackController,
                            playbackState = playbackState,
                            privateVaultPinHash = settings.privateVaultPinHash,
                            activeVideo = activeLocalVideo,
                            onOpenVideoPlayer = { video, startMs ->
                                activeLocalVideo = video
                                app.playbackController.playVideo(video, startMs)
                            },
                            onCloseVideoPlayer = { activeLocalVideo = null },
                            onEnterPip = onEnterPip,
                            bottomContentPadding = if (useNavigationRail) miniPlayerBottomReserve else 12.dp
                        )

                        PlayAllTab.SETTINGS -> SettingsScreen(
                            settings = settings,
                            settingsRepository = app.settingsRepository,
                            iptvRepository = app.iptvRepository,
                            localMediaRepository = app.localMediaRepository,
                            playbackController = app.playbackController,
                            bottomContentPadding = if (useNavigationRail) miniPlayerBottomReserve else 12.dp
                        )
                    }

                    if (useNavigationRail && hasMiniPlayer) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 8.dp)
                        ) {
                            PersistentMiniPlayer(
                                playbackState = playbackState,
                                onExpand = {
                                    when (playbackState.activeKind) {
                                        ActiveMediaKind.AUDIO -> showNowPlaying = true
                                        ActiveMediaKind.LIVE_TV -> currentTab = PlayAllTab.LIVE_TV
                                        ActiveMediaKind.VIDEO -> {
                                            activeLocalVideo = allVideos.firstOrNull { it.uri == playbackState.activeMediaUri }
                                            currentTab = PlayAllTab.VIDEOS
                                        }
                                        ActiveMediaKind.NONE -> Unit
                                    }
                                },
                                onTogglePlayPause = { app.playbackController.togglePlayPause() },
                                onStop = {
                                    app.playbackController.stopPlayback()
                                    liveTvViewModel.closeInlinePlayer()
                                    footballViewModel.closeFootballPlayer()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayAllBottomNavigationBar(
    currentTab: PlayAllTab,
    onSelectTab: (PlayAllTab) -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    NavigationBar(
        containerColor = tokens.cardSurface,
        tonalElevation = 8.dp
    ) {
        PlayAllTab.entries.forEach { tab ->
            val selected = currentTab == tab
            val isCenterLive = tab == PlayAllTab.LIVE_TV
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                modifier = Modifier.testTag("nav_tab_${tab.name}"),
                icon = {
                    if (isCenterLive) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) tokens.playAccent else tokens.selectionAccent.copy(alpha = 0.22f)
                        ) {
                            Icon(
                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label,
                                tint = if (selected) tokens.onPlayAccent else tokens.selectionAccent,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).size(24.dp)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tab.label
                        )
                    }
                },
                label = {
                    Text(
                        text = tab.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = if (isCenterLive) tokens.onPlayAccent else tokens.onSelectionAccent,
                    selectedTextColor = if (isCenterLive) tokens.playAccent else tokens.selectionAccent,
                    indicatorColor = if (isCenterLive) tokens.playAccent.copy(alpha = 0.0f) else tokens.selectionAccent,
                    unselectedIconColor = tokens.textSecondary,
                    unselectedTextColor = tokens.textSecondary
                )
            )
        }
    }
}
