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
        private val KEY_QUEUE_CURRENT_INDEX = intPreferencesKey("queue_current_index")
        private val KEY_QUEUE_POSITION_MS = longPreferencesKey("queue_position_ms")
    }
}
