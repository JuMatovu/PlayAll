package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AudioTrackStatEntity
import com.example.data.local.UserMusicPlaylistEntity
import com.example.data.media.AudioTrackItem
import com.example.data.media.LocalMediaRepository
import com.example.data.media.MusicSortOrder
import com.example.data.preferences.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class MusicSubTab(val label: String) {
    EXPLORE("Explore"),
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    FOLDERS("Folders"),
    PLAYLISTS("Playlists")
}

class MusicViewModel(
    private val localMediaRepository: LocalMediaRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _selectedSubTab = MutableStateFlow(MusicSubTab.EXPLORE)
    private val _searchQuery = MutableStateFlow("")
    private val _sortOrder = MutableStateFlow(MusicSortOrder.TITLE_ASC)
    private val _hasPermissionState = MutableStateFlow(localMediaRepository.hasAudioPermission())

    val selectedSubTab: StateFlow<MusicSubTab> = _selectedSubTab.asStateFlow()
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    val sortOrder: StateFlow<MusicSortOrder> = _sortOrder.asStateFlow()
    val hasPermission: StateFlow<Boolean> = _hasPermissionState.asStateFlow()
    val isScanning: StateFlow<Boolean> = localMediaRepository.isScanningAudio

    val filteredTracks: StateFlow<List<AudioTrackItem>> = combine(
        localMediaRepository.audioTracks,
        _searchQuery,
        _sortOrder
    ) { tracks, query, sort ->
        val q = query.trim().lowercase()
        val matched = if (q.isEmpty()) tracks else {
            tracks.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
        }
        when (sort) {
            MusicSortOrder.TITLE_ASC -> matched.sortedBy { it.title.lowercase() }
            MusicSortOrder.ARTIST_ASC -> matched.sortedBy { it.artist.lowercase() }
            MusicSortOrder.RECENTLY_ADDED -> matched.sortedByDescending { it.dateAddedSec }
            MusicSortOrder.DURATION_DESC -> matched.sortedByDescending { it.durationMs }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val audioStats: StateFlow<List<AudioTrackStatEntity>> = localMediaRepository.observeAudioStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteStats: StateFlow<List<AudioTrackStatEntity>> = localMediaRepository.observeFavoriteAudio()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedStats: StateFlow<List<AudioTrackStatEntity>> = localMediaRepository.observeMostPlayedAudio()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyPlayedStats: StateFlow<List<AudioTrackStatEntity>> = localMediaRepository.observeRecentlyPlayedAudio()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userPlaylists: StateFlow<List<UserMusicPlaylistEntity>> = localMediaRepository.observeMusicPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTracksRaw: StateFlow<List<AudioTrackItem>> = localMediaRepository.audioTracks

    fun refreshPermissionAndScan() {
        _hasPermissionState.value = localMediaRepository.hasAudioPermission()
        viewModelScope.launch {
            localMediaRepository.scanAudioLibrary()
        }
    }

    fun importPickedAudio(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            localMediaRepository.importPickedAudioUris(uris)
        }
    }

    fun selectSubTab(tab: MusicSubTab) {
        _selectedSubTab.value = tab
    }

    fun updateSearch(query: String) {
        _searchQuery.value = query
    }

    fun setSortOrder(order: MusicSortOrder) {
        _sortOrder.value = order
        viewModelScope.launch {
            settingsRepository.setMusicSortOrder(order.name)
        }
    }

    fun toggleFavorite(track: AudioTrackItem) {
        viewModelScope.launch {
            localMediaRepository.toggleAudioFavorite(track)
        }
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            localMediaRepository.createPlaylist(name)
        }
    }

    fun addTrackToPlaylist(playlistId: Long, mediaUri: String) {
        viewModelScope.launch {
            localMediaRepository.addTrackToPlaylist(playlistId, mediaUri)
        }
    }

    fun observePlaylistTracks(playlistId: Long) = localMediaRepository.observePlaylistTracks(playlistId)

    fun getDuplicateSuggestions(tracks: List<AudioTrackItem>): List<Pair<AudioTrackItem, AudioTrackItem>> {
        return localMediaRepository.findDuplicateSuggestions(tracks)
    }

    fun toggleExploreListMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setExploreListMode(enabled)
        }
    }

    class Factory(
        private val localMediaRepository: LocalMediaRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MusicViewModel(localMediaRepository, settingsRepository) as T
        }
    }
}
