package com.simpleopen.music.data.local.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.AudioFocusPolicy
import com.simpleopen.music.domain.model.ReplayGainMode
import com.simpleopen.music.domain.model.StreamingQuality
import com.simpleopen.music.simpleopen.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private val safeData: Flow<Preferences> = dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    val preferences: Flow<AppPreferences> = safeData.map { prefs ->
        AppPreferences(
            themeMode = prefs[KEY_THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            languageTag = prefs[KEY_LANGUAGE_TAG] ?: "",
            minDurationSeconds = prefs[KEY_MIN_DURATION_SECONDS]
                ?: AppPreferences.DEFAULT_MIN_DURATION_SECONDS,
            whitelistedFolders = prefs[KEY_WHITELISTED_FOLDERS] ?: emptySet(),
            blacklistedFolders = prefs[KEY_BLACKLISTED_FOLDERS] ?: emptySet(),
            replayGainMode = prefs[KEY_REPLAY_GAIN_MODE]
                ?.let { runCatching { ReplayGainMode.valueOf(it) }.getOrNull() }
                ?: ReplayGainMode.OFF,
            audioFocusPolicy = prefs[KEY_AUDIO_FOCUS_POLICY]
                ?.let { runCatching { AudioFocusPolicy.valueOf(it) }.getOrNull() }
                ?: AudioFocusPolicy.PAUSE,
            autoResumeOnBluetooth = prefs[KEY_AUTO_RESUME_BLUETOOTH] ?: false,
            offlineOnlyMode = prefs[KEY_OFFLINE_ONLY_MODE] ?: false,
            wifiStreamQuality = prefs[KEY_WIFI_STREAM_QUALITY]
                ?.let { runCatching { StreamingQuality.valueOf(it) }.getOrNull() }
                ?: StreamingQuality.RAW,
            cellularStreamQuality = prefs[KEY_CELLULAR_STREAM_QUALITY]
                ?.let { runCatching { StreamingQuality.valueOf(it) }.getOrNull() }
                ?: StreamingQuality.OPUS_192,
            streamCacheLimitMb = prefs[KEY_STREAM_CACHE_LIMIT_MB]
                ?: AppPreferences.DEFAULT_STREAM_CACHE_LIMIT_MB,
            customDownloadFolderUri = prefs[KEY_CUSTOM_DOWNLOAD_FOLDER_URI]
                ?.takeIf { it.isNotBlank() },
            dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: false,
            albumArtTheme = prefs[KEY_ALBUM_ART_THEME] ?: false,
            crossfadeSeconds = (prefs[KEY_CROSSFADE_SECONDS] ?: 0)
                .coerceIn(0, AppPreferences.MAX_CROSSFADE_SECONDS),
            usbBitPerfectEnabled = prefs[KEY_USB_BIT_PERFECT_ENABLED] ?: false,
            tagEditorRootUri = prefs[KEY_TAG_EDITOR_ROOT_URI]
                ?.takeIf { it.isNotBlank() },
        )
    }

    suspend fun getCurrentPreferences(): AppPreferences = preferences.first()

    suspend fun setThemeMode(themeMode: ThemeMode) {
        dataStore.edit { it[KEY_THEME_MODE] = themeMode.name }
    }

    suspend fun setLanguageTag(languageTag: String) {
        dataStore.edit { it[KEY_LANGUAGE_TAG] = languageTag }
    }

    suspend fun setMinDurationSeconds(seconds: Int) {
        dataStore.edit { it[KEY_MIN_DURATION_SECONDS] = seconds.coerceAtLeast(0) }
    }

    suspend fun setWhitelistedFolders(folders: Set<String>) {
        dataStore.edit { it[KEY_WHITELISTED_FOLDERS] = folders }
    }

    suspend fun addWhitelistedFolder(folder: String) {
        val cleaned = folder.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[KEY_WHITELISTED_FOLDERS] ?: emptySet()
            prefs[KEY_WHITELISTED_FOLDERS] = current + cleaned
        }
    }

    suspend fun removeWhitelistedFolder(folder: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_WHITELISTED_FOLDERS] ?: emptySet()
            prefs[KEY_WHITELISTED_FOLDERS] = current - folder
        }
    }

    suspend fun setBlacklistedFolders(folders: Set<String>) {
        dataStore.edit { it[KEY_BLACKLISTED_FOLDERS] = folders }
    }

    suspend fun addBlacklistedFolder(folder: String) {
        val cleaned = folder.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[KEY_BLACKLISTED_FOLDERS] ?: emptySet()
            prefs[KEY_BLACKLISTED_FOLDERS] = current + cleaned
        }
    }

    suspend fun removeBlacklistedFolder(folder: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_BLACKLISTED_FOLDERS] ?: emptySet()
            prefs[KEY_BLACKLISTED_FOLDERS] = current - folder
        }
    }

    suspend fun setReplayGainMode(mode: ReplayGainMode) {
        dataStore.edit { it[KEY_REPLAY_GAIN_MODE] = mode.name }
    }

    suspend fun setAudioFocusPolicy(policy: AudioFocusPolicy) {
        dataStore.edit { it[KEY_AUDIO_FOCUS_POLICY] = policy.name }
    }

    suspend fun setAutoResumeOnBluetooth(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_RESUME_BLUETOOTH] = enabled }
    }

    suspend fun setOfflineOnlyMode(enabled: Boolean) {
        dataStore.edit { it[KEY_OFFLINE_ONLY_MODE] = enabled }
    }

    suspend fun setWifiStreamQuality(quality: StreamingQuality) {
        dataStore.edit { it[KEY_WIFI_STREAM_QUALITY] = quality.name }
    }

    suspend fun setCellularStreamQuality(quality: StreamingQuality) {
        dataStore.edit { it[KEY_CELLULAR_STREAM_QUALITY] = quality.name }
    }

    suspend fun setStreamCacheLimitMb(limitMb: Int) {
        dataStore.edit { it[KEY_STREAM_CACHE_LIMIT_MB] = limitMb.coerceAtLeast(128) }
    }

    suspend fun setCustomDownloadFolderUri(uri: String?) {
        val cleaned = uri?.trim()
        dataStore.edit { prefs ->
            if (cleaned.isNullOrEmpty()) {
                prefs.remove(KEY_CUSTOM_DOWNLOAD_FOLDER_URI)
            } else {
                prefs[KEY_CUSTOM_DOWNLOAD_FOLDER_URI] = cleaned
            }
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setAlbumArtTheme(enabled: Boolean) {
        dataStore.edit { it[KEY_ALBUM_ART_THEME] = enabled }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        dataStore.edit {
            it[KEY_CROSSFADE_SECONDS] = seconds.coerceIn(0, AppPreferences.MAX_CROSSFADE_SECONDS)
        }
    }

    suspend fun setUsbBitPerfectEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_USB_BIT_PERFECT_ENABLED] = enabled }
    }

    suspend fun setTagEditorRootUri(uri: String?) {
        val cleaned = uri?.trim()
        dataStore.edit { prefs ->
            if (cleaned.isNullOrEmpty()) {
                prefs.remove(KEY_TAG_EDITOR_ROOT_URI)
            } else {
                prefs[KEY_TAG_EDITOR_ROOT_URI] = cleaned
            }
        }
    }

    suspend fun restorePreferences(
        themeMode: ThemeMode,
        dynamicColor: Boolean,
        albumArtTheme: Boolean,
        languageTag: String,
        minDurationSeconds: Int,
        whitelistedFolders: Set<String>,
        blacklistedFolders: Set<String>,
        replayGainMode: ReplayGainMode,
        audioFocusPolicy: AudioFocusPolicy,
        autoResumeOnBluetooth: Boolean,
        crossfadeSeconds: Int,
        usbBitPerfectEnabled: Boolean,
        wifiStreamQuality: StreamingQuality,
        cellularStreamQuality: StreamingQuality,
        streamCacheLimitMb: Int,
    ) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = themeMode.name
            prefs[KEY_DYNAMIC_COLOR] = dynamicColor
            prefs[KEY_ALBUM_ART_THEME] = albumArtTheme
            prefs[KEY_LANGUAGE_TAG] = languageTag
            prefs[KEY_MIN_DURATION_SECONDS] = minDurationSeconds.coerceAtLeast(0)
            prefs[KEY_WHITELISTED_FOLDERS] = whitelistedFolders
            prefs[KEY_BLACKLISTED_FOLDERS] = blacklistedFolders
            prefs[KEY_REPLAY_GAIN_MODE] = replayGainMode.name
            prefs[KEY_AUDIO_FOCUS_POLICY] = audioFocusPolicy.name
            prefs[KEY_AUTO_RESUME_BLUETOOTH] = autoResumeOnBluetooth
            prefs[KEY_CROSSFADE_SECONDS] = crossfadeSeconds.coerceIn(0, AppPreferences.MAX_CROSSFADE_SECONDS)
            prefs[KEY_USB_BIT_PERFECT_ENABLED] = usbBitPerfectEnabled
            prefs[KEY_WIFI_STREAM_QUALITY] = wifiStreamQuality.name
            prefs[KEY_CELLULAR_STREAM_QUALITY] = cellularStreamQuality.name
            prefs[KEY_STREAM_CACHE_LIMIT_MB] = streamCacheLimitMb.coerceAtLeast(128)
        }
    }

    suspend fun getSavedQueueIndex(): Int =
        safeData.map { it[KEY_QUEUE_CURRENT_INDEX] ?: -1 }.first()

    suspend fun getSavedPositionMs(): Long =
        safeData.map { it[KEY_QUEUE_POSITION_MS] ?: 0L }.first()

    suspend fun savePlaybackPosition(currentIndex: Int, positionMs: Long) {
        dataStore.edit { prefs ->
            prefs[KEY_QUEUE_CURRENT_INDEX] = currentIndex
            prefs[KEY_QUEUE_POSITION_MS] = positionMs.coerceAtLeast(0L)
        }
    }

    suspend fun clearPlaybackPosition() {
        dataStore.edit { prefs ->
            prefs[KEY_QUEUE_CURRENT_INDEX] = -1
            prefs[KEY_QUEUE_POSITION_MS] = 0L
        }
    }

    companion object {
        const val DATASTORE_NAME = "simple_music_preferences"

        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_LANGUAGE_TAG = stringPreferencesKey("language_tag")
        private val KEY_MIN_DURATION_SECONDS = intPreferencesKey("min_duration_seconds")
        private val KEY_WHITELISTED_FOLDERS = stringSetPreferencesKey("whitelisted_folders")
        private val KEY_BLACKLISTED_FOLDERS = stringSetPreferencesKey("blacklisted_folders")
        private val KEY_REPLAY_GAIN_MODE = stringPreferencesKey("replay_gain_mode")
        private val KEY_AUDIO_FOCUS_POLICY = stringPreferencesKey("audio_focus_policy")
        private val KEY_AUTO_RESUME_BLUETOOTH = booleanPreferencesKey("auto_resume_bluetooth")
        private val KEY_OFFLINE_ONLY_MODE = booleanPreferencesKey("offline_only_mode")
        private val KEY_WIFI_STREAM_QUALITY = stringPreferencesKey("wifi_stream_quality")
        private val KEY_CELLULAR_STREAM_QUALITY = stringPreferencesKey("cellular_stream_quality")
        private val KEY_STREAM_CACHE_LIMIT_MB = intPreferencesKey("stream_cache_limit_mb")
        private val KEY_CUSTOM_DOWNLOAD_FOLDER_URI = stringPreferencesKey("custom_download_folder_uri")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_ALBUM_ART_THEME = booleanPreferencesKey("album_art_theme")
        private val KEY_CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        private val KEY_USB_BIT_PERFECT_ENABLED = booleanPreferencesKey("usb_bit_perfect_enabled")
        private val KEY_TAG_EDITOR_ROOT_URI = stringPreferencesKey("tag_editor_root_uri")
        private val KEY_QUEUE_CURRENT_INDEX = intPreferencesKey("queue_current_index")
        private val KEY_QUEUE_POSITION_MS = longPreferencesKey("queue_position_ms")
    }
}
