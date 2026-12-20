package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.football.DateChipOption
import com.example.data.football.DateTimeCompat
import com.example.data.football.MatchDetailPayload
import com.example.data.football.FootballRepository
import com.example.data.football.FootballSyncResult
import com.example.data.local.ChannelWithStreams
import com.example.data.local.FavoriteTeamEntity
import com.example.data.local.FootballCompetitionEntity
import com.example.data.local.FootballMatchEntity
import com.example.data.local.FootballSyncStateEntity
import com.example.data.local.LeagueStandingEntity
import com.example.data.local.MatchHighlightEntity
import com.example.data.local.MatchWithBroadcasts
import com.example.data.local.SportsChannelHealthEntity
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
import java.util.TimeZone

enum class FootballSectionTab(val label: String) {
    LIVE("Live now"),
    TODAY("Today"),
    UPCOMING("Upcoming"),
    RESULTS("Results"),
    STANDINGS("Standings"),
    HIGHLIGHTS("Highlights"),
    CHANNELS("Sports TV"),
    MY_TEAMS("My Teams")
}

@OptIn(ExperimentalCoroutinesApi::class)
class FootballViewModel(
    private val footballRepository: FootballRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(FootballSectionTab.TODAY)
    private val _selectedCompetition = MutableStateFlow("ALL")
    private val _sportsSearchQuery = MutableStateFlow("")
    private val _selectedDateYyyyMmDd = MutableStateFlow(
        DateTimeCompat.formatYyyyMmDd(System.currentTimeMillis(), TimeZone.getDefault())
    )
    private val _isRefreshing = MutableStateFlow(false)
    private val _isLoadingStandings = MutableStateFlow(false)
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _standingsError = MutableStateFlow<String?>(null)
    private val _activeFootballChannel = MutableStateFlow<ChannelWithStreams?>(null)
    private val _selectedMatchForDetail = MutableStateFlow<MatchWithBroadcasts?>(null)
    private val _selectedMatchDetail = MutableStateFlow<MatchDetailPayload?>(null)
    private val _isLoadingDetail = MutableStateFlow(false)

    val selectedTab: StateFlow<FootballSectionTab> = _selectedTab.asStateFlow()
    val selectedCompetition: StateFlow<String> = _selectedCompetition.asStateFlow()
    val sportsSearchQuery: StateFlow<String> = _sportsSearchQuery.asStateFlow()
    val selectedDateYyyyMmDd: StateFlow<String> = _selectedDateYyyyMmDd.asStateFlow()
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()
    val isLoadingStandings: StateFlow<Boolean> = _isLoadingStandings.asStateFlow()
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()
    val standingsError: StateFlow<String?> = _standingsError.asStateFlow()
    val activeFootballChannel: StateFlow<ChannelWithStreams?> = _activeFootballChannel.asStateFlow()
    val selectedMatchForDetail: StateFlow<MatchWithBroadcasts?> = _selectedMatchForDetail.asStateFlow()
    val selectedMatchDetail: StateFlow<MatchDetailPayload?> = _selectedMatchDetail.asStateFlow()
    val isLoadingDetail: StateFlow<Boolean> = _isLoadingDetail.asStateFlow()
    val isSupabaseConfigured: Boolean = footballRepository.isSupabaseConfigured()

    val effectiveTimeZone: StateFlow<TimeZone> = settingsRepository.settingsFlow
        .map { DateTimeCompat.resolveTimeZone(it.preferredFootballTimezone) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TimeZone.getDefault())

    val timezonePreference: StateFlow<String> = settingsRepository.settingsFlow
        .map { it.preferredFootballTimezone }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "DEVICE")

    val reminderOffsetMinutes: StateFlow<Int> = settingsRepository.settingsFlow
        .map { it.reminderOffsetMinutes }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 15)

    val dateStrip: StateFlow<List<DateChipOption>> = effectiveTimeZone
        .map { tz -> DateTimeCompat.buildDateStrip(System.currentTimeMillis(), tz) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            DateTimeCompat.buildDateStrip()
        )

    val syncState: StateFlow<FootballSyncStateEntity?> = footballRepository.observeSyncState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val competitions: StateFlow<List<FootballCompetitionEntity>> = footballRepository.observeCompetitions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allMatches: StateFlow<List<MatchWithBroadcasts>> = _selectedCompetition
        .flatMapLatest { comp -> footballRepository.observeMatches(comp) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteTeams: StateFlow<List<FavoriteTeamEntity>> = footballRepository.observeFavoriteTeams()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteTeamIds: StateFlow<Set<String>> = favoriteTeams
        .map { list -> list.map { it.teamId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val reminderMatchIds: StateFlow<Set<String>> = footballRepository.observeReminders()
        .map { list -> list.map { it.matchId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val liveMatchCount: StateFlow<Int> = allMatches
        .map { list -> list.count { it.match.status == "LIVE" || it.match.status == "HALFTIME" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val nextScheduledKickoffMs: StateFlow<Long?> = allMatches
        .map { list ->
            val now = System.currentTimeMillis()
            list.filter { it.match.status == "SCHEDULED" && it.match.kickoffEpochMs > now }
                .minOfOrNull { it.match.kickoffEpochMs }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val filteredMatches: StateFlow<List<MatchWithBroadcasts>> = combine(
        allMatches,
        _selectedTab,
        _selectedDateYyyyMmDd,
        effectiveTimeZone,
        combine(favoriteTeamIds, _sportsSearchQuery) { a, b -> a to b }
    ) { matches, tab, selectedDate, tz, (favIds, query) ->
        val (dayStart, dayEnd) = DateTimeCompat.dayBoundsMs(selectedDate, tz)
        val todayKey = DateTimeCompat.formatYyyyMmDd(System.currentTimeMillis(), tz)
        val isViewingToday = selectedDate == todayKey
        val q = query.trim().lowercase()

        val byTab = when (tab) {
            FootballSectionTab.LIVE -> matches.filter {
                it.match.status == "LIVE" || it.match.status == "HALFTIME" || it.match.status == "INTERRUPTED"
            }
            FootballSectionTab.TODAY -> matches.filter {
                it.match.kickoffEpochMs in dayStart..dayEnd ||
                    (isViewingToday && (it.match.status == "LIVE" || it.match.status == "HALFTIME"))
            }
            FootballSectionTab.UPCOMING -> matches.filter {
                it.match.status == "SCHEDULED" && it.match.kickoffEpochMs >= System.currentTimeMillis() - 600_000L
            }.sortedBy { it.match.kickoffEpochMs }
            FootballSectionTab.RESULTS -> matches.filter {
                it.match.status == "FINISHED" || it.match.status == "CANCELLED" || it.match.status == "POSTPONED"
            }.sortedByDescending { it.match.kickoffEpochMs }
            FootballSectionTab.MY_TEAMS -> matches.filter {
                it.match.homeTeamId in favIds || it.match.awayTeamId in favIds
            }
            else -> matches
        }
        if (q.isBlank()) byTab
        else byTab.filter {
            it.match.homeTeamName.lowercase().contains(q) ||
                it.match.awayTeamName.lowercase().contains(q) ||
                it.match.competitionName.lowercase().contains(q) ||
                (it.match.venue?.lowercase()?.contains(q) == true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val effectiveStandingsCompetition: StateFlow<String> = combine(
        _selectedCompetition,
        competitions
    ) { sel, list ->
        if (sel != "ALL") sel else list.firstOrNull()?.code ?: "eng.1"
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "eng.1")

    val standings: StateFlow<List<LeagueStandingEntity>> = effectiveStandingsCompetition
        .flatMapLatest { code -> footballRepository.observeStandings(code) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val highlights: StateFlow<List<MatchHighlightEntity>> = footballRepository.observeHighlights()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sportsChannels: StateFlow<List<ChannelWithStreams>> = settingsRepository.settingsFlow
        .flatMapLatest { settings ->
            footballRepository.observeSportsChannels(settings.preferredCountryCode)
        }
        .combine(_sportsSearchQuery) { list, query ->
            val q = query.trim().lowercase()
            if (q.isBlank()) list
            else list.filter {
                it.channel.name.lowercase().contains(q) ||
                    it.channel.countryName.lowercase().contains(q)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val channelHealthMap: StateFlow<Map<String, SportsChannelHealthEntity>> = footballRepository.observeChannelHealth()
        .map { list -> list.associateBy { it.channelKey } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private var initialLoaded = false

    fun ensureLoadedOnVisit() {
        if (initialLoaded) return
        initialLoaded = true
        refreshAll()
    }

    fun selectTab(tab: FootballSectionTab) {
        _selectedTab.value = tab
        if (tab == FootballSectionTab.STANDINGS) {
            refreshStandingsFor(effectiveStandingsCompetition.value)
        }
    }

    fun selectCompetition(code: String) {
        _selectedCompetition.value = code
        if (_selectedTab.value == FootballSectionTab.STANDINGS && code != "ALL") {
            refreshStandingsFor(code)
        }
    }

    fun selectDate(yyyyMmDd: String) {
        _selectedDateYyyyMmDd.value = yyyyMmDd
        _selectedTab.value = FootballSectionTab.TODAY
        refreshAll(targetDate = yyyyMmDd)
    }

    fun toggleTimezonePreference() {
        val next = if (timezonePreference.value == "Africa/Kampala") "DEVICE" else "Africa/Kampala"
        viewModelScope.launch {
            settingsRepository.setPreferredFootballTimezone(next)
            val tz = DateTimeCompat.resolveTimeZone(next)
            val todayForTz = DateTimeCompat.formatYyyyMmDd(System.currentTimeMillis(), tz)
            _selectedDateYyyyMmDd.value = todayForTz
        }
    }

    fun resetFilters() {
        _selectedCompetition.value = "ALL"
        _sportsSearchQuery.value = ""
        _selectedDateYyyyMmDd.value = DateTimeCompat.formatYyyyMmDd(System.currentTimeMillis(), effectiveTimeZone.value)
        if (_selectedTab.value == FootballSectionTab.LIVE || _selectedTab.value == FootballSectionTab.MY_TEAMS) {
            _selectedTab.value = FootballSectionTab.TODAY
        }
    }

    fun updateSearchQuery(query: String) {
        _sportsSearchQuery.value = query
    }

    fun refreshAll(targetDate: String? = _selectedDateYyyyMmDd.value) {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            _statusMessage.value = null
            when (val res = footballRepository.refreshAllFootballAndSports(targetDate, effectiveTimeZone.value)) {
                is FootballSyncResult.Success -> {
                    _statusMessage.value = "Synced ${res.matchCount} matches & ${res.sportsChannelCount} sports channels"
                }
                is FootballSyncResult.PartialOrError -> {
                    _statusMessage.value = res.message
                }
            }
            _isRefreshing.value = false
            if (_selectedTab.value == FootballSectionTab.STANDINGS) {
                refreshStandingsFor(effectiveStandingsCompetition.value)
            }
        }
    }

    fun refreshStandingsFor(competitionCode: String) {
        if (competitionCode == "ALL") return
        viewModelScope.launch {
            _isLoadingStandings.value = true
            _standingsError.value = null
            footballRepository.refreshStandings(competitionCode)
                .onFailure {
                    _standingsError.value = it.message ?: "Standings unavailable"
                }
            _isLoadingStandings.value = false
        }
    }

    fun openMatchDetail(item: MatchWithBroadcasts) {
        _selectedMatchForDetail.value = item
        _selectedMatchDetail.value = null
        _isLoadingDetail.value = true
        viewModelScope.launch {
            _selectedMatchDetail.value = footballRepository.getOrFetchMatchDetails(item.match)
            _isLoadingDetail.value = false
        }
    }

    fun closeMatchDetail() {
        _selectedMatchForDetail.value = null
        _selectedMatchDetail.value = null
        _isLoadingDetail.value = false
    }

    fun toggleFavoriteTeam(teamId: String, teamName: String, badgeUrl: String?) {
        viewModelScope.launch {
            footballRepository.toggleFavoriteTeam(teamId, teamName, badgeUrl)
        }
    }

    fun toggleMatchReminder(match: FootballMatchEntity, minutesBefore: Int? = null) {
        val lead = minutesBefore ?: reminderOffsetMinutes.value
        viewModelScope.launch {
            footballRepository.toggleMatchReminder(match, lead)
        }
    }

    fun setDefaultReminderOffset(minutes: Int) {
        viewModelScope.launch {
            settingsRepository.setReminderOffsetMinutes(minutes)
        }
    }

    fun openFootballChannel(channel: ChannelWithStreams) {
        _activeFootballChannel.value = channel
    }

    fun closeFootballPlayer() {
        _activeFootballChannel.value = null
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    class Factory(
        private val footballRepository: FootballRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FootballViewModel(footballRepository, settingsRepository) as T
        }
    }
}
