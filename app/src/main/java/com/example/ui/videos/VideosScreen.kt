package com.example.ui.videos

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.data.media.VideoMediaItem
import com.example.playback.PlayAllPlaybackController
import com.example.playback.PlaybackStatus
import com.example.playback.PlaybackUiState
import com.example.ui.components.PlayAllCard
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LocalPlayAllTokens
import com.example.ui.viewmodel.VideosViewModel
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun VideosScreen(
    viewModel: VideosViewModel,
    playbackController: PlayAllPlaybackController,
    playbackState: PlaybackUiState,
    privateVaultPinHash: String?,
    activeVideo: VideoMediaItem?,
    onOpenVideoPlayer: (VideoMediaItem, Long) -> Unit,
    onCloseVideoPlayer: () -> Unit,
    onEnterPip: () -> Unit,
    bottomContentPadding: Dp
) {
    val tokens = LocalPlayAllTokens.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val linkedVideoFolders by viewModel.linkedVideoFolders.collectAsStateWithLifecycle()
    val allProgress by viewModel.allProgress.collectAsStateWithLifecycle()
    val selectedFolder by viewModel.selectedFolder.collectAsStateWithLifecycle()
    val vaultUnlocked by viewModel.vaultUnlocked.collectAsStateWithLifecycle()

    val progressMap = remember(allProgress) { allProgress.associateBy { it.mediaUri } }

    var pendingResumeVideo by remember { mutableStateOf<Pair<VideoMediaItem, Long>?>(null) }
    var showVaultDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }

    val folderTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.linkVideoFolder(treeUri)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        viewModel.importPickedVideos(uris)
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.importPickedVideos(uris)
    }

    LaunchedEffect(Unit) {
        viewModel.refreshVideos()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshVideos()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (activeVideo != null) {
        LocalVideoPlayerScreen(
            video = activeVideo,
            playbackState = playbackState,
            playbackController = playbackController,
            onClose = onCloseVideoPlayer,
            onEnterPip = onEnterPip
        )
        return
    }

    val visibleVideos = remember(videos, selectedFolder, vaultUnlocked) {
        videos.filter { v ->
            val vaultMatch = if (selectedFolder == "VAULT") v.isPrivateVault && vaultUnlocked else !v.isPrivateVault
            val folderMatch = selectedFolder == "ALL" || selectedFolder == "VAULT" || v.folderName == selectedFolder
            vaultMatch && folderMatch
        }
    }

    val folders = remember(videos) {
        listOf("ALL") + videos.filter { !it.isPrivateVault }.map { it.folderName }.distinct().sorted() + listOf("VAULT")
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
                Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(26.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text("Videos", style = MaterialTheme.typography.headlineSmall, color = tokens.textPrimary)
                    Text(
                        text = if (isLoading) "Scanning video folders..." else "${videos.count { !it.isPrivateVault }} local videos",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                }
            }
            Row {
                IconButton(onClick = { viewModel.refreshVideos() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Rescan videos", tint = tokens.textPrimary)
                }
                IconButton(onClick = { folderTreeLauncher.launch(null) }) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = "Link video folder", tint = tokens.textPrimary)
                }
                IconButton(onClick = {
                    photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }) {
                    Icon(Icons.Filled.Add, contentDescription = "Pick videos", tint = tokens.textPrimary)
                }
                IconButton(onClick = { documentPickerLauncher.launch(arrayOf("video/*")) }) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = "Browse video files", tint = tokens.textPrimary)
                }
            }
        }

        // Linked Video Folders quick strip (zero-permission bulk folder sync)
        if (linkedVideoFolders.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(linkedVideoFolders, key = { it.treeUri }) { lf ->
                    Surface(
                        color = tokens.elevatedSurface,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Synced: ${lf.displayName}", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                            IconButton(
                                onClick = { viewModel.removeLinkedFolder(lf.treeUri) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Unlink folder", modifier = Modifier.size(14.dp), tint = tokens.textSecondary)
                            }
                        }
                    }
                }
            }
        }

        // Folders + Private Vault filter chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(folders) { folder ->
                val isVault = folder == "VAULT"
                val selected = selectedFolder == folder
                FilterChip(
                    selected = selected,
                    onClick = {
                        if (isVault && !vaultUnlocked) {
                            showVaultDialog = true
                        } else {
                            viewModel.selectFolder(folder)
                        }
                    },
                    label = {
                        Text(
                            when (folder) {
                                "ALL" -> "All Videos"
                                "VAULT" -> if (vaultUnlocked) "Private Vault (Open)" else "Private Vault"
                                else -> folder
                            }
                        )
                    },
                    leadingIcon = if (isVault) {
                        {
                            Icon(
                                imageVector = if (vaultUnlocked) Icons.Filled.LockOpen else Icons.Filled.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tokens.selectionAccent,
                        selectedLabelColor = tokens.onSelectionAccent,
                        containerColor = tokens.cardSurface,
                        labelColor = tokens.textPrimary
                    )
                )
            }
        }

        if (isLoading && visibleVideos.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = tokens.playAccent)
            }
        } else if (visibleVideos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.VideoLibrary, contentDescription = null, tint = tokens.selectionAccent, modifier = Modifier.size(44.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (selectedFolder == "VAULT") "Private Vault is empty" else "No offline videos discovered yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Link a folder (like Movies or Downloads) to auto-structure all videos automatically, or pick videos directly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { folderTreeLauncher.launch(null) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.playAccent,
                                contentColor = tokens.onPlayAccent
                            ),
                            modifier = Modifier.testTag("videos_link_folder_button")
                        ) {
                            Text("Link Video Folder")
                        }
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            },
                            modifier = Modifier.testTag("videos_pick_button")
                        ) {
                            Text("Pick Videos")
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomContentPadding + 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(visibleVideos, key = { it.uri }) { video ->
                    val savedPos = progressMap[video.uri]?.positionMs ?: 0L
                    VideoCardRow(
                        video = video,
                        savedPositionMs = savedPos,
                        onPlay = {
                            if (savedPos > 3000L) {
                                pendingResumeVideo = video to savedPos
                            } else {
                                onOpenVideoPlayer(video, 0L)
                            }
                        },
                        onToggleVault = {
                            if (privateVaultPinHash == null && !video.isPrivateVault) {
                                showVaultDialog = true
                            } else {
                                viewModel.togglePrivateVault(video, !video.isPrivateVault)
                            }
                        }
                    )
                }
            }
        }
    }

    // Resume or Start Over dialog
    pendingResumeVideo?.let { (video, posMs) ->
        AlertDialog(
            onDismissRequest = { pendingResumeVideo = null },
            title = { Text("Continue Watching?") },
            text = { Text("Resume ${video.title} from ${formatDurationMs(posMs)} or start over?") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingResumeVideo = null
                        onOpenVideoPlayer(video, posMs)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.playAccent, contentColor = tokens.onPlayAccent)
                ) { Text("Resume") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingResumeVideo = null
                    onOpenVideoPlayer(video, 0L)
                }) { Text("Start Over") }
            }
        )
    }

    // Private Vault PIN Setup / Unlock dialog
    if (showVaultDialog) {
        val isCreating = privateVaultPinHash == null
        AlertDialog(
            onDismissRequest = { showVaultDialog = false; pinError = null; pinInput = "" },
            title = { Text(if (isCreating) "Set Private Vault PIN" else "Unlock Private Vault") },
            text = {
                Column {
                    Text(
                        if (isCreating) "Enter a 4+ digit PIN to protect private videos locally. If forgotten, you can clear the vault lock in Settings (which keeps files intact)."
                        else "Enter your Private Vault PIN.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it; pinError = null },
                        label = { Text("PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    if (pinError != null) {
                        Text(pinError!!, color = tokens.liveBadge, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (isCreating) {
                        if (pinInput.length < 4) {
                            pinError = "PIN must be at least 4 characters"
                        } else {
                            viewModel.setVaultPin(pinInput)
                            pinInput = ""
                            showVaultDialog = false
                            viewModel.selectFolder("VAULT")
                        }
                    } else {
                        if (viewModel.unlockVault(pinInput, privateVaultPinHash)) {
                            pinInput = ""
                            showVaultDialog = false
                            viewModel.selectFolder("VAULT")
                        } else {
                            pinError = "Incorrect PIN"
                        }
                    }
                }) {
                    Text(if (isCreating) "Set PIN" else "Unlock")
                }
            },
            dismissButton = {
                TextButton(onClick = { showVaultDialog = false; pinError = null; pinInput = "" }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun VideoCardRow(
    video: VideoMediaItem,
    savedPositionMs: Long,
    onPlay: () -> Unit,
    onToggleVault: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val progress = if (video.durationMs > 0L) {
        (savedPositionMs.toFloat() / video.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    PlayAllCard(onClick = onPlay) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.elevatedSurface),
                    contentAlignment = Alignment.Center
                ) {
                    if (video.thumbnailPath != null && File(video.thumbnailPath).exists()) {
                        AsyncImage(
                            model = File(video.thumbnailPath),
                            contentDescription = video.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = tokens.playAccent)
                    }
                    Surface(
                        color = Color(0xBF000000),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                    ) {
                        Text(
                            text = formatDurationMs(video.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(video.title, style = MaterialTheme.typography.titleSmall, color = tokens.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (savedPositionMs > 3000L) "Resume at ${formatDurationMs(savedPositionMs)}" else video.folderName,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (savedPositionMs > 3000L) tokens.playAccent else tokens.textSecondary
                    )
                }
                IconButton(onClick = onToggleVault) {
                    Icon(
                        imageVector = if (video.isPrivateVault) Icons.Filled.LockOpen else Icons.Filled.Lock,
                        contentDescription = if (video.isPrivateVault) "Remove from vault" else "Move to Private Vault",
                        tint = tokens.textSecondary
                    )
                }
            }
            if (progress > 0.02f) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = tokens.playAccent,
                    trackColor = tokens.glassHighlightBorder.copy(alpha = 0.2f)
                )
            }
        }
    }
}

private enum class VideoAspectMode(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FILL("Fill", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    ORIGINAL("Original", AspectRatioFrameLayout.RESIZE_MODE_FILL)
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun LocalVideoPlayerScreen(
    video: VideoMediaItem,
    playbackState: PlaybackUiState,
    playbackController: PlayAllPlaybackController,
    onClose: () -> Unit,
    onEnterPip: () -> Unit
) {
    val tokens = LocalPlayAllTokens.current
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    var showControls by remember { mutableStateOf(true) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(VideoAspectMode.FIT) }
    var isLandscape by remember { mutableStateOf(false) }
    var showAudioTrackSheet by remember { mutableStateOf(false) }
    var brightnessLevel by remember { mutableFloatStateOf(activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var hudGeneration by remember { mutableIntStateOf(0) }
    var seekAccumSec by remember { mutableIntStateOf(0) }
    var lastDoubleTapAtMs by remember { mutableLongStateOf(0L) }

    val seekStepSec = playbackState.seekStepSeconds.coerceIn(5, 30)

    DisposableEffect(Unit) {
        val originalBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
        onDispose {
            activity?.window?.let { win ->
                val lp = win.attributes
                lp.screenBrightness = originalBrightness
                win.attributes = lp
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(isLandscape) {
        activity?.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(showControls, playbackState.status, showAudioTrackSheet) {
        if (showControls && playbackState.status == PlaybackStatus.PLAYING && !showAudioTrackSheet) {
            delay(4000L)
            showControls = false
        }
    }

    LaunchedEffect(hudGeneration) {
        if (gestureHudText != null) {
            delay(1300L)
            gestureHudText = null
            seekAccumSec = 0
        }
    }

    BackHandler(enabled = true) {
        when {
            showAudioTrackSheet -> showAudioTrackSheet = false
            isScreenLocked -> isScreenLocked = false
            else -> {
                playbackController.pausePlayback()
                onClose()
            }
        }
    }

    val player = playbackController.getPlayerForView()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isScreenLocked, seekStepSec) {
                detectTapGestures(
                    onTap = { showControls = !showControls },
                    onDoubleTap = { offset ->
                        if (!isScreenLocked) {
                            val third = size.width / 3f
                            val nowMs = System.currentTimeMillis()
                            val withinBurst = (nowMs - lastDoubleTapAtMs) < 1200L
                            lastDoubleTapAtMs = nowMs

                            when {
                                offset.x < third -> {
                                    seekAccumSec = if (withinBurst && seekAccumSec < 0) seekAccumSec - seekStepSec else -seekStepSec
                                    playbackController.seekRelative(-seekStepSec * 1000L)
                                    gestureHudText = "${seekAccumSec}s"
                                    hudGeneration++
                                }
                                offset.x > third * 2f -> {
                                    seekAccumSec = if (withinBurst && seekAccumSec > 0) seekAccumSec + seekStepSec else seekStepSec
                                    playbackController.seekRelative(seekStepSec * 1000L)
                                    gestureHudText = "+${seekAccumSec}s"
                                    hudGeneration++
                                }
                                else -> {
                                    playbackController.togglePlayPause()
                                }
                            }
                        }
                    }
                )
            }
            .pointerInput(isScreenLocked) {
                if (!isScreenLocked) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val delta = -dragAmount / size.height.toFloat()
                            if (change.position.x < size.width / 2f) {
                                brightnessLevel = (brightnessLevel + delta * 1.4f).coerceIn(0.05f, 1.0f)
                                activity?.window?.let { win ->
                                    val lp = win.attributes
                                    lp.screenBrightness = brightnessLevel
                                    win.attributes = lp
                                }
                                gestureHudText = "Brightness ${(brightnessLevel * 100).toInt()}%"
                                hudGeneration++
                            } else if (audioManager != null) {
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                val step = if (dragAmount < 0) 1 else -1
                                if (kotlin.math.abs(dragAmount) > 12f) {
                                    val target = (curVol + step).coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                                    gestureHudText = "Volume ${(target * 100) / maxVol}%"
                                    hudGeneration++
                                }
                            }
                        }
                    )
                }
            }
    ) {
        if (player != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = true
                        this.player = player
                    }
                },
                update = { pv ->
                    pv.resizeMode = aspectMode.resizeMode
                    if (pv.player !== player) pv.player = player
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (gestureHudText != null) {
            Surface(
                color = Color(0xB3000000),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = gestureHudText!!,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.playAccent,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xB3000000), Color.Transparent, Color(0xCC000000))
                        )
                    )
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(14.dp)
            ) {
                if (isScreenLocked) {
                    IconButton(
                        onClick = { isScreenLocked = false },
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Icon(Icons.Filled.LockOpen, contentDescription = "Unlock screen", tint = tokens.playAccent)
                    }
                } else {
                    // Top bar
                    Row(
                        modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            IconButton(onClick = {
                                playbackController.pausePlayback()
                                onClose()
                            }) {
                                Icon(Icons.Filled.Close, contentDescription = "Close video", tint = Color.White)
                            }
                            Text(video.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row {
                            IconButton(onClick = {
                                val nextSpeed = when (playbackState.playbackSpeed) {
                                    1.0f -> 1.25f
                                    1.25f -> 1.5f
                                    1.5f -> 2.0f
                                    else -> 1.0f
                                }
                                playbackController.setPlaybackSpeed(nextSpeed)
                            }) {
                                Text("${playbackState.playbackSpeed}x", style = MaterialTheme.typography.labelLarge, color = tokens.playAccent)
                            }
                            IconButton(onClick = {
                                aspectMode = when (aspectMode) {
                                    VideoAspectMode.FIT -> VideoAspectMode.FILL
                                    VideoAspectMode.FILL -> VideoAspectMode.ORIGINAL
                                    VideoAspectMode.ORIGINAL -> VideoAspectMode.FIT
                                }
                                gestureHudText = "Aspect: ${aspectMode.label}"
                                hudGeneration++
                            }) {
                                Icon(Icons.Filled.AspectRatio, contentDescription = "Aspect ratio (${aspectMode.label})", tint = Color.White)
                            }
                            IconButton(onClick = { isLandscape = !isLandscape }) {
                                Icon(Icons.Filled.ScreenRotation, contentDescription = "Rotate", tint = Color.White)
                            }
                            IconButton(onClick = onEnterPip) {
                                Icon(Icons.Filled.PictureInPictureAlt, contentDescription = "Picture in picture", tint = Color.White)
                            }
                            IconButton(onClick = { isScreenLocked = true }) {
                                Icon(Icons.Filled.Lock, contentDescription = "Lock controls", tint = Color.White)
                            }
                        }
                    }

                    // Center Transport: [-Xs]  [Play/Pause]  [+Xs]
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        Surface(
                            onClick = {
                                playbackController.seekRelative(-seekStepSec * 1000L)
                                gestureHudText = "-${seekStepSec}s"
                                hudGeneration++
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0x99000000),
                            modifier = Modifier.testTag("video_player_seek_back")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.FastRewind, contentDescription = "Rewind $seekStepSec seconds", tint = Color.White, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("${seekStepSec}s", style = MaterialTheme.typography.labelLarge, color = Color.White)
                            }
                        }

                        Surface(
                            onClick = { playbackController.togglePlayPause() },
                            shape = CircleShape,
                            color = tokens.playAccent,
                            modifier = Modifier.size(64.dp).testTag("video_player_play_pause")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                val playing = playbackState.status == PlaybackStatus.PLAYING
                                Icon(
                                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (playing) "Pause" else "Play",
                                    tint = tokens.onPlayAccent,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                playbackController.seekRelative(seekStepSec * 1000L)
                                gestureHudText = "+${seekStepSec}s"
                                hudGeneration++
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0x99000000),
                            modifier = Modifier.testTag("video_player_seek_forward")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${seekStepSec}s", style = MaterialTheme.typography.labelLarge, color = Color.White)
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(Icons.Filled.FastForward, contentDescription = "Forward $seekStepSec seconds", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }

                    // Bottom Scrubber + Accessible Audio/Subtitle/Brightness Controls
                    Column(modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
                        val maxVal = playbackState.durationMs.coerceAtLeast(1L).toFloat()
                        Slider(
                            value = playbackState.currentPositionMs.coerceIn(0L, playbackState.durationMs.coerceAtLeast(1L)).toFloat(),
                            onValueChange = { playbackController.seekTo(it.toLong()) },
                            valueRange = 0f..maxVal,
                            colors = SliderDefaults.colors(
                                thumbColor = tokens.playAccent,
                                activeTrackColor = tokens.playAccent,
                                inactiveTrackColor = Color(0x55FFFFFF)
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${formatDurationMs(playbackState.currentPositionMs)} / ${formatDurationMs(playbackState.durationMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (playbackState.audioTracks.size > 1) {
                                    IconButton(onClick = { showAudioTrackSheet = true }) {
                                        Icon(Icons.Filled.Audiotrack, contentDescription = "Audio tracks", tint = Color.White)
                                    }
                                }
                                IconButton(onClick = {
                                    brightnessLevel = (brightnessLevel + 0.15f).let { if (it > 1.0f) 0.2f else it }
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = brightnessLevel
                                        win.attributes = lp
                                    }
                                    gestureHudText = "Brightness ${(brightnessLevel * 100).toInt()}%"
                                    hudGeneration++
                                }) {
                                    Icon(Icons.Filled.Brightness6, contentDescription = "Adjust brightness", tint = Color.White)
                                }
                                if (playbackState.subtitleTracks.isNotEmpty()) {
                                    IconButton(onClick = {
                                        val nextSub = playbackState.subtitleTracks.firstOrNull { !it.isSelected }
                                            ?: playbackState.subtitleTracks.first()
                                        playbackController.selectTrack(nextSub)
                                    }) {
                                        Icon(Icons.Filled.ClosedCaption, contentDescription = "Subtitles", tint = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAudioTrackSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAudioTrackSheet = false },
            containerColor = tokens.elevatedSurface,
            contentColor = tokens.textPrimary
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Audio Tracks", style = MaterialTheme.typography.titleLarge)
                playbackState.audioTracks.forEach { tr ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = tr.isSelected,
                            onClick = {
                                playbackController.selectTrack(tr)
                                showAudioTrackSheet = false
                            }
                        )
                        Text(tr.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}
