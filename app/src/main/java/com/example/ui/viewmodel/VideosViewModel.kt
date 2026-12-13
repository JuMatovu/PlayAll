package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.PersistedMediaFolderEntity
import com.example.data.local.VideoProgressEntity
import com.example.data.media.LocalMediaRepository
import com.example.data.media.VideoMediaItem
import com.example.data.preferences.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VideosViewModel(
    private val localMediaRepository: LocalMediaRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val videos: StateFlow<List<VideoMediaItem>> = localMediaRepository.videoItems
    val isLoading: StateFlow<Boolean> = localMediaRepository.isScanningVideos

    val linkedVideoFolders: StateFlow<List<PersistedMediaFolderEntity>> = localMediaRepository.observePersistedFolders()
        .map { list -> list.filter { it.mediaKind == "VIDEO" || it.mediaKind == "ALL" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val continueWatching: StateFlow<List<VideoProgressEntity>> = localMediaRepository.observeContinueWatching()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allProgress: StateFlow<List<VideoProgressEntity>> = localMediaRepository.observeAllVideoProgress()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedFolder = MutableStateFlow("ALL")
    val selectedFolder: StateFlow<String> = _selectedFolder.asStateFlow()

    private val _vaultUnlocked = MutableStateFlow(false)
    val vaultUnlocked: StateFlow<Boolean> = _vaultUnlocked.asStateFlow()

    init {
        viewModelScope.launch {
            localMediaRepository.scanVideoLibrary()
        }
    }

    fun refreshVideos() {
        viewModelScope.launch {
            localMediaRepository.scanVideoLibrary()
        }
    }

    fun linkVideoFolder(treeUri: Uri) {
        viewModelScope.launch {
            localMediaRepository.linkMediaFolder(treeUri, "VIDEO")
        }
    }

    fun removeLinkedFolder(treeUri: String) {
        viewModelScope.launch {
            localMediaRepository.removeLinkedFolder(treeUri)
        }
    }

    fun importPickedVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            localMediaRepository.importPickedVideos(uris)
        }
    }

    fun selectFolder(folder: String) {
        _selectedFolder.value = folder
    }

    fun togglePrivateVault(video: VideoMediaItem, makePrivate: Boolean) {
        viewModelScope.launch {
            localMediaRepository.toggleVideoVault(video.uri, makePrivate)
        }
    }

    fun setVaultPin(pin: String) {
        viewModelScope.launch {
            settingsRepository.setPrivateVaultPin(pin)
            _vaultUnlocked.value = true
        }
    }

    fun unlockVault(pin: String, storedHash: String?): Boolean {
        val ok = settingsRepository.verifyPrivateVaultPin(pin, storedHash)
        if (ok) _vaultUnlocked.value = true
        return ok
    }

    fun lockVault() {
        _vaultUnlocked.value = false
    }

    class Factory(
        private val localMediaRepository: LocalMediaRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VideosViewModel(localMediaRepository, settingsRepository) as T
        }
    }
}
