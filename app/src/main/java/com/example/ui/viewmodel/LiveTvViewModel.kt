package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.iptv.IptvDirectoryRepository
import com.example.data.iptv.SyncOutcome
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelWithStreams
import com.example.data.local.CountryOption
import com.example.data.local.DirectorySyncStateEntity
import com.example.data.local.FavoriteChannelEntity
import com.example.data.local.IptvSourceConfigEntity
import com.example.data.local.WatchHistoryEntity
import com.example.data.local.XmltvProgramEntity
import com.example.data.local.XmltvProgramReminderEntity
import com.example.data.preferences.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTvViewModel(
    private val iptvRepository: IptvDirectoryRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _selectedCountry = MutableStateFlow<String?>(null)
    private val _selectedCategory = MutableStateFlow("ALL")
    private val _searchQuery = MutableStateFlow("")
    private val _isRefreshing = MutableStateFlow(false)
    private val _syncMessage = MutableStateFlow<String?>(null)
    private val _activeInlineChannel = MutableStateFlow<ChannelWithStreams?>(null)
    private val _nowAndNextPrograms = MutableStateFlow<List<XmltvProgramEntity>>(emptyList())

    // TV Guide EPG state
    private val _guideDayOffset = MutableStateFlow(0)
    private val _guideChannels = MutableStateFlow<List<ChannelWithStreams>>(emptyList())
    private val _guidePrograms = MutableStateFlow<List<XmltvProgramEntity>>(emptyList())
    private val _nowProgramsByEpgId = MutableStateFlow<Map<String, List<XmltvProgramEntity>>>(emptyMap())

    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()
    val activeInlineChannel: StateFlow<ChannelWithStreams?> = _activeInlineChannel.asStateFlow()
    val nowAndNextPrograms: StateFlow<List<XmltvProgramEntity>> = _nowAndNextPrograms.asStateFlow()

    val guideDayOffset: StateFlow<Int> = _guideDayOffset.asStateFlow()
    val guideChannels: StateFlow<List<ChannelWithStreams>> = _guideChannels.asStateFlow()
    val guidePrograms: StateFlow<List<XmltvProgramEntity>> = _guidePrograms.asStateFlow()
    val nowProgramsByEpgId: StateFlow<Map<String, List<XmltvProgramEntity>>> = _nowProgramsByEpgId.asStateFlow()

    val preferredCountry: StateFlow<String> = settingsRepository.settingsFlow
        .combine(_selectedCountry) { settings, override ->
            override ?: settings.preferredCountryCode
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "UG")

    val effectiveCountryFilter: StateFlow<String> = preferredCountry

    val channels: StateFlow<List<ChannelWithStreams>> = combine(
        effectiveCountryFilter,
        _selectedCategory,
        _searchQuery,
        settingsRepository.settingsFlow
    ) { country, category, query, settings ->
        FilterParams(country, category, query.trim(), settings.preferredCountryCode)
    }.flatMapLatest { params ->
        iptvRepository.observeChannels(
            countryCode = params.country,
            categoryId = params.category,
            searchQuery = params.query,
            preferredCountry = params.preferredCountry
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val countries: StateFlow<List<CountryOption>> = settingsRepository.settingsFlow
        .flatMapLatest { settings ->
            iptvRepository.observeCountries(settings.preferredCountryCode)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteKeys: StateFlow<Set<String>> = iptvRepository.observeFavoriteKeys()
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val favoritesList: StateFlow<List<FavoriteChannelEntity>> = iptvRepository.observeFavorites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchHistory: StateFlow<List<WatchHistoryEntity>> = iptvRepository.observeWatchHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncState: StateFlow<DirectorySyncStateEntity?> = iptvRepository.observeSyncState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val sourceConfigs: StateFlow<List<IptvSourceConfigEntity>> = iptvRepository.observeSourceConfigs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val xmltvReminderKeys: StateFlow<Set<String>> = iptvRepository.observeXmltvReminders()
        .map { list -> list.map { it.programReminderKey }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val totalChannelCount: StateFlow<Int> = iptvRepository.observeTotalChannelCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private var initialRefreshTriggered = false

    fun ensureDirectoryLoadedOnVisit() {
        viewModelScope.launch {
            iptvRepository.ensureDefaultSourcesSeeded()
            refreshNowAndNextMap()
        }
        if (initialRefreshTriggered) return
        initialRefreshTriggered = true
        refreshDirectory(force = false)
    }

    fun refreshDirectory(force: Boolean) {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            _syncMessage.value = null
            when (val res = iptvRepository.refreshBuiltinIfNeeded(force = force)) {
                is SyncOutcome.Success -> {
                    if (!res.fromCacheNotModified) {
                        _syncMessage.value = "Loaded ${res.channelCount} channels"
                    }
                    refreshNowAndNextMap()
                }
                is SyncOutcome.Error -> {
                    _syncMessage.value = res.message
                }
            }
            _isRefreshing.value = false
        }
    }

    fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        viewModelScope.launch {
            _isRefreshing.value = true
            iptvRepository.setSourceEnabled(sourceId, enabled)
            _isRefreshing.value = false
        }
    }

    fun refreshSingleSource(sourceId: String) {
        viewModelScope.launch {
            _isRefreshing.value = true
            when (val res = iptvRepository.refreshSourceById(sourceId)) {
                is SyncOutcome.Success -> _syncMessage.value = "Refreshed source (${res.channelCount} stations)"
                is SyncOutcome.Error -> _syncMessage.value = res.message
            }
            _isRefreshing.value = false
        }
    }

    fun loadTvGuide(dayOffset: Int = _guideDayOffset.value) {
        _guideDayOffset.value = dayOffset.coerceIn(-1, 1)
        viewModelScope.launch {
            val chList = channels.value.ifEmpty { iptvRepository.getTopGuideChannels(80) }
            _guideChannels.value = chList
            val (startMs, endMs) = dayWindowBounds(_guideDayOffset.value)
            _guidePrograms.value = iptvRepository.getProgramsForRange(startMs, endMs)
        }
    }

    fun toggleProgramReminder(program: XmltvProgramEntity, channelName: String) {
        viewModelScope.launch {
            val enabled = iptvRepository.toggleProgramReminder(program, channelName)
            _syncMessage.value = if (enabled) {
                "Reminder set for ${program.title}"
            } else {
                "Reminder cancelled for ${program.title}"
            }
        }
    }

    fun refreshNowAndNextMap() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val windowEnd = now + 4L * 3600_000L
            val list = iptvRepository.getProgramsForRange(now - 3600_000L, windowEnd)
            val grouped = HashMap<String, MutableList<XmltvProgramEntity>>()
            list.forEach { prog ->
                grouped.getOrPut(prog.channelId.lowercase()) { ArrayList() }.add(prog)
                val base = prog.channelId.substringBefore("@").lowercase()
                if (base != prog.channelId.lowercase()) {
                    grouped.getOrPut(base) { ArrayList() }.add(prog)
                }
            }
            _nowProgramsByEpgId.value = grouped.mapValues { (_, progs) ->
                progs.filter { it.endEpochMs > now }.sortedBy { it.startEpochMs }.take(2)
            }
        }
    }

    fun selectCountry(countryCode: String) {
        _selectedCountry.value = countryCode
        viewModelScope.launch {
            settingsRepository.setPreferredCountry(countryCode)
        }
    }

    fun selectCategory(categoryId: String) {
        _selectedCategory.value = categoryId
        viewModelScope.launch {
            iptvRepository.enrichCategoryOnDemandIfNeeded(categoryId)
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearFilters() {
        _selectedCountry.value = "ALL"
        _selectedCategory.value = "ALL"
        _searchQuery.value = ""
    }

    fun toggleFavorite(channel: ChannelEntity) {
        viewModelScope.launch {
            iptvRepository.toggleFavorite(channel)
        }
    }

    fun removeFavorite(channelKey: String) {
        viewModelScope.launch {
            iptvRepository.removeFavoriteByKey(channelKey)
        }
    }

    fun openChannelPlayer(channel: ChannelWithStreams) {
        _activeInlineChannel.value = channel
        viewModelScope.launch {
            val epgKey = channel.channel.epgChannelId?.takeIf { it.isNotBlank() } ?: channel.channel.tvgId
            _nowAndNextPrograms.value = iptvRepository.getNowAndNextPrograms(epgKey)
        }
    }

    fun openChannelByKey(channelKey: String, onLoaded: (ChannelWithStreams) -> Unit) {
        viewModelScope.launch {
            val found = iptvRepository.getChannelByKey(channelKey)
            if (found != null) {
                openChannelPlayer(found)
                onLoaded(found)
            }
        }
    }

    fun closeInlinePlayer() {
        _activeInlineChannel.value = null
        _nowAndNextPrograms.value = emptyList()
    }

    fun clearSyncMessage() {
        _syncMessage.value = null
    }

    private fun dayWindowBounds(dayOffset: Int): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val end = cal.timeInMillis
        return start to end
    }

    private data class FilterParams(
        val country: String,
        val category: String,
        val query: String,
        val preferredCountry: String
    )

    class Factory(
        private val iptvRepository: IptvDirectoryRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LiveTvViewModel(iptvRepository, settingsRepository) as T
        }
    }
}
