package com.simpleopen.music.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.remote.subsonic.CredentialVault
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.ServerRepository
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.AudioFocusPolicy
import com.simpleopen.music.domain.model.ReplayGainMode
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.simpleopen.i18n.AppLanguage
import com.simpleopen.music.simpleopen.i18n.LocaleManager
import com.simpleopen.music.simpleopen.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val libraryRepository: LibraryRepository,
    private val credentialVault: CredentialVault,
    serverRepository: ServerRepository,
) : ViewModel() {

    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppPreferences(),
        )

    val serverCount: StateFlow<Int> = serverRepository.observeServerCount()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 0,
        )

    val scanState: StateFlow<ScanState> = libraryRepository.scanProgress

    private val _hasLastFmApiKey = MutableStateFlow(false)
    val hasLastFmApiKey: StateFlow<Boolean> = _hasLastFmApiKey.asStateFlow()

    init {
        viewModelScope.launch {
            _hasLastFmApiKey.value = withContext(Dispatchers.IO) {
                runCatching { credentialVault.hasLastFmApiKey() }.getOrDefault(false)
            }
        }
    }

    fun saveLastFmApiKey(apiKey: String) {
        viewModelScope.launch {
            val hasKey = withContext(Dispatchers.IO) {
                runCatching {
                    credentialVault.saveLastFmApiKey(apiKey)
                    credentialVault.hasLastFmApiKey()
                }.getOrDefault(_hasLastFmApiKey.value)
            }
            _hasLastFmApiKey.value = hasKey
        }
    }

    fun clearLastFmApiKey() {
        viewModelScope.launch {
            val hasKey = withContext(Dispatchers.IO) {
                runCatching {
                    credentialVault.deleteLastFmApiKey()
                    credentialVault.hasLastFmApiKey()
                }.getOrDefault(_hasLastFmApiKey.value)
            }
            _hasLastFmApiKey.value = hasKey
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            preferencesRepository.setLanguageTag(language.languageTag)
            LocaleManager.applyLanguage(language)
        }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(themeMode)
        }
    }

    fun setMinDurationSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setMinDurationSeconds(seconds)
        }
    }

    fun addWhitelistedFolder(folder: String) {
        viewModelScope.launch {
            preferencesRepository.addWhitelistedFolder(folder)
        }
    }

    fun removeWhitelistedFolder(folder: String) {
        viewModelScope.launch {
            preferencesRepository.removeWhitelistedFolder(folder)
        }
    }

    fun addBlacklistedFolder(folder: String) {
        viewModelScope.launch {
            preferencesRepository.addBlacklistedFolder(folder)
        }
    }

    fun removeBlacklistedFolder(folder: String) {
        viewModelScope.launch {
            preferencesRepository.removeBlacklistedFolder(folder)
        }
    }

    fun setReplayGainMode(mode: ReplayGainMode) {
        viewModelScope.launch {
            preferencesRepository.setReplayGainMode(mode)
        }
    }

    fun setAudioFocusPolicy(policy: AudioFocusPolicy) {
        viewModelScope.launch {
            preferencesRepository.setAudioFocusPolicy(policy)
        }
    }

    fun setAutoResumeOnBluetooth(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoResumeOnBluetooth(enabled)
        }
    }

    fun rescanLibrary() {
        viewModelScope.launch {
            libraryRepository.triggerLocalScan()
        }
    }
}
