package com.simpleopen.music.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.StorageSummary
import com.simpleopen.music.domain.model.StreamingQuality
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class StorageViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val downloadRepository: DownloadRepository,
) : ViewModel() {

    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppPreferences(),
        )

    val activeDownloads: StateFlow<List<Track>> = downloadRepository.observeActiveDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _storageSummary = MutableStateFlow(StorageSummary())
    val storageSummary: StateFlow<StorageSummary> = _storageSummary.asStateFlow()

    init {
        refreshSummary()
        viewModelScope.launch {
            downloadRepository.observeDownloadedTracks().collectLatest {
                refreshSummary()
            }
        }
    }

    fun refreshSummary() {
        viewModelScope.launch {
            _storageSummary.value = downloadRepository.getStorageSummary()
        }
    }

    fun setWifiStreamQuality(quality: StreamingQuality) {
        viewModelScope.launch {
            preferencesRepository.setWifiStreamQuality(quality)
        }
    }

    fun setCellularStreamQuality(quality: StreamingQuality) {
        viewModelScope.launch {
            preferencesRepository.setCellularStreamQuality(quality)
        }
    }

    fun setStreamCacheLimitMb(limitMb: Int) {
        viewModelScope.launch {
            preferencesRepository.setStreamCacheLimitMb(limitMb)
        }
    }

    fun setCustomDownloadFolderUri(uri: String?) {
        viewModelScope.launch {
            preferencesRepository.setCustomDownloadFolderUri(uri)
        }
    }

    fun clearStreamCache(onDone: () -> Unit) {
        viewModelScope.launch {
            downloadRepository.clearStreamCache()
            refreshSummary()
            onDone()
        }
    }

    fun clearArtworkCache(onDone: () -> Unit) {
        viewModelScope.launch {
            downloadRepository.clearArtworkCache()
            refreshSummary()
            onDone()
        }
    }

    fun clearAllDownloads(onDone: () -> Unit) {
        viewModelScope.launch {
            downloadRepository.clearAllDownloads()
            refreshSummary()
            onDone()
        }
    }
}
