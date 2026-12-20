package com.example.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.NowPlayingLayout
import com.example.ui.theme.PlayAllThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import java.security.MessageDigest

private val Context.playAllDataStore by preferencesDataStore(name = "playall_preferences")

data class UserSettings(
    val themeMode: PlayAllThemeMode = PlayAllThemeMode.ELECTRIC_NIGHT,
    val nowPlayingLayout: NowPlayingLayout = NowPlayingLayout.VINYL,
    val preferredCountryCode: String = "UG",
    val wifiOnlyStreaming: Boolean = false,
    val confirmMobileData: Boolean = true,
    val backgroundAudioLiveTv: Boolean = false,
    val compactLiveTvList: Boolean = false,
    val reducedTransparency: Boolean = false,
    val reducedMotion: Boolean = false,
    val exploreListMode: Boolean = false,
    val hasSeenWelcome: Boolean = false,
    val lastLiveChannelKey: String? = null,
    val privateVaultPinHash: String? = null,
    val musicSortOrder: String = "TITLE_ASC",
    val lastAudioUri: String? = null,
    val lastAudioPositionMs: Long = 0L,
    val hasPromptedAudioPermission: Boolean = false,
    val seekStepSeconds: Int = 10,
    val timeShiftSeconds: Int = 0,
    val preferredFootballTimezone: String = "DEVICE",
    val reminderOffsetMinutes: Int = 15
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val NOW_PLAYING_LAYOUT = stringPreferencesKey("now_playing_layout")
        val PREFERRED_COUNTRY = stringPreferencesKey("preferred_country")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_streaming")
        val CONFIRM_MOBILE_DATA = booleanPreferencesKey("confirm_mobile_data")
        val BACKGROUND_AUDIO_LIVE_TV = booleanPreferencesKey("background_audio_live_tv")
        val COMPACT_LIVE_TV_LIST = booleanPreferencesKey("compact_live_tv_list")
        val REDUCED_TRANSPARENCY = booleanPreferencesKey("reduced_transparency")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val EXPLORE_LIST_MODE = booleanPreferencesKey("explore_list_mode")
        val HAS_SEEN_WELCOME = booleanPreferencesKey("has_seen_welcome")
        val LAST_LIVE_CHANNEL_KEY = stringPreferencesKey("last_live_channel_key")
        val PRIVATE_VAULT_PIN_HASH = stringPreferencesKey("private_vault_pin_hash")
        val MUSIC_SORT_ORDER = stringPreferencesKey("music_sort_order")
        val LAST_AUDIO_URI = stringPreferencesKey("last_audio_uri")
        val LAST_AUDIO_POS_MS = stringPreferencesKey("last_audio_pos_ms")
        val HAS_PROMPTED_AUDIO_PERMISSION = booleanPreferencesKey("has_prompted_audio_permission")
        val SEEK_STEP_SECONDS = intPreferencesKey("seek_step_seconds")
        val TIME_SHIFT_SECONDS = intPreferencesKey("time_shift_seconds")
        val FOOTBALL_TIMEZONE = stringPreferencesKey("football_timezone")
        val REMINDER_OFFSET_MINUTES = intPreferencesKey("reminder_offset_minutes")
    }

    val settingsFlow: Flow<UserSettings> = context.playAllDataStore.data.map { prefs ->
        mapPreferences(prefs)
    }

    /**
     * Synchronously reads the initial theme & settings snapshot before the first Compose frame
     * so theme choice is restored prior to initial paint.
     */
    fun readInitialBlocking(): UserSettings = runBlocking {
        mapPreferences(context.playAllDataStore.data.first())
    }

    private fun mapPreferences(prefs: Preferences): UserSettings {
        val theme = prefs[Keys.THEME_MODE]?.let {
            runCatching { PlayAllThemeMode.valueOf(it) }.getOrNull()
        } ?: PlayAllThemeMode.ELECTRIC_NIGHT

        val layout = prefs[Keys.NOW_PLAYING_LAYOUT]?.let {
            runCatching { NowPlayingLayout.valueOf(it) }.getOrNull()
        } ?: NowPlayingLayout.VINYL

        return UserSettings(
            themeMode = theme,
            nowPlayingLayout = layout,
            preferredCountryCode = prefs[Keys.PREFERRED_COUNTRY] ?: "UG",
            wifiOnlyStreaming = prefs[Keys.WIFI_ONLY] ?: false,
            confirmMobileData = prefs[Keys.CONFIRM_MOBILE_DATA] ?: true,
            backgroundAudioLiveTv = prefs[Keys.BACKGROUND_AUDIO_LIVE_TV] ?: false,
            compactLiveTvList = prefs[Keys.COMPACT_LIVE_TV_LIST] ?: false,
            reducedTransparency = prefs[Keys.REDUCED_TRANSPARENCY] ?: false,
            reducedMotion = prefs[Keys.REDUCED_MOTION] ?: false,
            exploreListMode = prefs[Keys.EXPLORE_LIST_MODE] ?: false,
            hasSeenWelcome = prefs[Keys.HAS_SEEN_WELCOME] ?: false,
            lastLiveChannelKey = prefs[Keys.LAST_LIVE_CHANNEL_KEY],
            privateVaultPinHash = prefs[Keys.PRIVATE_VAULT_PIN_HASH],
            musicSortOrder = prefs[Keys.MUSIC_SORT_ORDER] ?: "TITLE_ASC",
            lastAudioUri = prefs[Keys.LAST_AUDIO_URI],
            lastAudioPositionMs = prefs[Keys.LAST_AUDIO_POS_MS]?.toLongOrNull() ?: 0L,
            hasPromptedAudioPermission = prefs[Keys.HAS_PROMPTED_AUDIO_PERMISSION] ?: false,
            seekStepSeconds = (prefs[Keys.SEEK_STEP_SECONDS] ?: 10).let {
                if (it in listOf(5, 10, 15, 30)) it else 10
            },
            timeShiftSeconds = (prefs[Keys.TIME_SHIFT_SECONDS] ?: 0).let {
                if (it in listOf(0, 30, 60, 300, 600, 900, 1800, 3600)) it else 0
            },
            preferredFootballTimezone = prefs[Keys.FOOTBALL_TIMEZONE] ?: "DEVICE",
            reminderOffsetMinutes = (prefs[Keys.REMINDER_OFFSET_MINUTES] ?: 15).let {
                if (it in listOf(0, 5, 10, 15, 30)) it else 15
            }
        )
    }

    suspend fun setThemeMode(mode: PlayAllThemeMode) {
        context.playAllDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setNowPlayingLayout(layout: NowPlayingLayout) {
        context.playAllDataStore.edit { it[Keys.NOW_PLAYING_LAYOUT] = layout.name }
    }

    suspend fun setPreferredCountry(countryCode: String) {
        context.playAllDataStore.edit { it[Keys.PREFERRED_COUNTRY] = countryCode }
    }

    suspend fun setWifiOnlyStreaming(enabled: Boolean) {
        context.playAllDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setConfirmMobileData(enabled: Boolean) {
        context.playAllDataStore.edit { it[Keys.CONFIRM_MOBILE_DATA] = enabled }
    }

    suspend fun setBackgroundAudioLiveTv(enabled: Boolean) {
        context.playAllDataStore.edit { it[Keys.BACKGROUND_AUDIO_LIVE_TV] = enabled }
    }

    suspend fun setCompactLiveTvList(enabled: Boolean) {
        context.playAllDataStore.edit { it[Keys.COMPACT_LIVE_TV_LIST] = enabled }
    }

    suspend fun setReducedTransparency(enabled: Boolean) {
        context.playAllDataStore.edit { it[Keys.REDUCED_TRANSPARENCY] = enabled }
    }

    suspend fun setReducedMotion(enabled: Boolean) {
        context.playAllDataStore.edit { it[Keys.REDUCED_MOTION] = enabled }
    }

    suspend fun setExploreListMode(enabled: Boolean) {
        context.playAllDataStore.edit { it[Keys.EXPLORE_LIST_MODE] = enabled }
    }

    suspend fun markWelcomeSeen() {
        context.playAllDataStore.edit { it[Keys.HAS_SEEN_WELCOME] = true }
    }

    suspend fun markAudioPermissionPrompted() {
        context.playAllDataStore.edit { it[Keys.HAS_PROMPTED_AUDIO_PERMISSION] = true }
    }

    suspend fun setLastLiveChannelKey(channelKey: String?) {
        context.playAllDataStore.edit {
            if (channelKey == null) it.remove(Keys.LAST_LIVE_CHANNEL_KEY)
            else it[Keys.LAST_LIVE_CHANNEL_KEY] = channelKey
        }
    }

    suspend fun setMusicSortOrder(order: String) {
        context.playAllDataStore.edit { it[Keys.MUSIC_SORT_ORDER] = order }
    }

    suspend fun saveLastAudioPosition(uri: String?, positionMs: Long) {
        context.playAllDataStore.edit {
            if (uri == null) it.remove(Keys.LAST_AUDIO_URI) else it[Keys.LAST_AUDIO_URI] = uri
            it[Keys.LAST_AUDIO_POS_MS] = positionMs.coerceAtLeast(0L).toString()
        }
    }

    suspend fun setSeekStepSeconds(seconds: Int) {
        val valid = if (seconds in listOf(5, 10, 15, 30)) seconds else 10
        context.playAllDataStore.edit { it[Keys.SEEK_STEP_SECONDS] = valid }
    }

    suspend fun setTimeShiftSeconds(seconds: Int) {
        val valid = if (seconds in listOf(0, 30, 60, 300, 600, 900, 1800, 3600)) seconds else 0
        context.playAllDataStore.edit { it[Keys.TIME_SHIFT_SECONDS] = valid }
    }

    suspend fun setPreferredFootballTimezone(tzId: String) {
        context.playAllDataStore.edit { it[Keys.FOOTBALL_TIMEZONE] = tzId }
    }

    suspend fun setReminderOffsetMinutes(minutes: Int) {
        val valid = if (minutes in listOf(0, 5, 10, 15, 30)) minutes else 15
        context.playAllDataStore.edit { it[Keys.REMINDER_OFFSET_MINUTES] = valid }
    }

    suspend fun setPrivateVaultPin(pin: String) {
        val hash = hashPin(pin)
        context.playAllDataStore.edit { it[Keys.PRIVATE_VAULT_PIN_HASH] = hash }
    }

    suspend fun clearPrivateVaultPin() {
        context.playAllDataStore.edit { it.remove(Keys.PRIVATE_VAULT_PIN_HASH) }
    }

    fun verifyPrivateVaultPin(pin: String, storedHash: String?): Boolean {
        if (storedHash == null) return false
        return hashPin(pin) == storedHash
    }

    private fun hashPin(pin: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(("playall_vault_v1:$pin").toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
