package com.simpleopen.music.ui.settings

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.UsbDacStatus
import com.simpleopen.music.audio.UsbLosslessOffloadHelper
import com.simpleopen.music.data.cache.MetadataCacheManager
import com.simpleopen.music.data.local.backup.BackupManifest
import com.simpleopen.music.data.local.backup.BackupRestoreManager
import com.simpleopen.music.data.local.backup.BackupRestoreResult
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.remote.subsonic.CredentialVault
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.ServerRepository
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.AudioFocusPolicy
import com.simpleopen.music.domain.model.MetadataNetworkPolicy
import com.simpleopen.music.domain.model.MetadataRefreshInterval
import com.simpleopen.music.domain.model.ReplayGainMode
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.simpleopen.i18n.AppLanguage
import com.simpleopen.music.simpleopen.i18n.LocaleManager
import com.simpleopen.music.simpleopen.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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
    @ApplicationContext private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val libraryRepository: LibraryRepository,
    private val credentialVault: CredentialVault,
    private val backupRestoreManager: BackupRestoreManager,
    private val usbLosslessOffloadHelper: UsbLosslessOffloadHelper,
    private val metadataCacheManager: MetadataCacheManager,
    serverRepository: ServerRepository,
) : ViewModel() {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mediaAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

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

    private val _usbDacStatus = MutableStateFlow(UsbDacStatus(isApiSupported = false))
    val usbDacStatus: StateFlow<UsbDacStatus> = _usbDacStatus.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    private val _metadataCacheSizeBytes = MutableStateFlow(0L)
    val metadataCacheSizeBytes: StateFlow<Long> = _metadataCacheSizeBytes.asStateFlow()

    init {
        viewModelScope.launch {
            _hasLastFmApiKey.value = withContext(Dispatchers.IO) {
                runCatching { credentialVault.hasLastFmApiKey() }.getOrDefault(false)
            }
            val currentPrefs = preferencesRepository.getCurrentPreferences()
            refreshUsbStatus(currentPrefs.usbBitPerfectEnabled)
            refreshMetadataCacheSize()
        }
    }

    fun refreshMetadataCacheSize() {
        viewModelScope.launch {
            _metadataCacheSizeBytes.value = metadataCacheManager.getCacheSizeBytes()
        }
    }

    fun setMetadataNetworkPolicy(policy: MetadataNetworkPolicy) {
        viewModelScope.launch {
            preferencesRepository.setMetadataNetworkPolicy(policy)
        }
    }

    fun setMetadataRefreshInterval(interval: MetadataRefreshInterval) {
        viewModelScope.launch {
            preferencesRepository.setMetadataRefreshInterval(interval)
        }
    }

    fun setMetadataCacheLimitMb(limitMb: Int) {
        viewModelScope.launch {
            preferencesRepository.setMetadataCacheLimitMb(limitMb)
            metadataCacheManager.enforceLimitIfNeeded(limitMb)
            _metadataCacheSizeBytes.value = metadataCacheManager.getCacheSizeBytes()
        }
    }

    fun clearMetadataCache(onDone: () -> Unit) {
        viewModelScope.launch {
            metadataCacheManager.clearAllMetadataCache()
            _metadataCacheSizeBytes.value = metadataCacheManager.getCacheSizeBytes()
            onDone()
        }
    }

    fun refreshUsbStatus(enabled: Boolean = preferences.value.usbBitPerfectEnabled) {
        _usbDacStatus.value = usbLosslessOffloadHelper.queryStatus(
            audioManager = audioManager,
            audioAttributes = mediaAttributes,
            enabled = enabled,
        )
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

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDynamicColor(enabled)
        }
    }

    fun setAlbumArtTheme(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAlbumArtTheme(enabled)
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setCrossfadeSeconds(seconds)
        }
    }

    fun setUsbBitPerfectEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUsbBitPerfectEnabled(enabled)
            refreshUsbStatus(enabled)
        }
    }

    fun exportBackup(uri: Uri, onResult: (Result<BackupManifest>) -> Unit) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                onResult(backupRestoreManager.exportBackupToUri(uri))
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    fun importBackup(uri: Uri, onResult: (Result<BackupRestoreResult>) -> Unit) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                val res = backupRestoreManager.importBackupFromUri(uri)
                val prefs = preferencesRepository.getCurrentPreferences()
                refreshUsbStatus(prefs.usbBitPerfectEnabled)
                onResult(res)
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    fun setMinDurationSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setMinDurationSeconds(seconds)
            libraryRepository.triggerLocalScan()
        }
    }

    fun addWhitelistedFolder(folder: String) {
        viewModelScope.launch {
            preferencesRepository.addWhitelistedFolder(folder)
            libraryRepository.triggerLocalScan()
        }
    }

    fun removeWhitelistedFolder(folder: String) {
        viewModelScope.launch {
            preferencesRepository.removeWhitelistedFolder(folder)
            libraryRepository.triggerLocalScan()
        }
    }

    fun addBlacklistedFolder(folder: String) {
        viewModelScope.launch {
            preferencesRepository.addBlacklistedFolder(folder)
            libraryRepository.triggerLocalScan()
        }
    }

    fun removeBlacklistedFolder(folder: String) {
        viewModelScope.launch {
            preferencesRepository.removeBlacklistedFolder(folder)
            libraryRepository.triggerLocalScan()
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
