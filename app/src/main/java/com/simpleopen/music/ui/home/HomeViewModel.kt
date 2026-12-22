package com.simpleopen.music.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.LibraryStats
import com.simpleopen.music.domain.model.PlaybackState
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val stats: LibraryStats = LibraryStats(),
    val recentlyAddedAlbums: List<Album> = emptyList(),
    val recentlyAddedTracks: List<Track> = emptyList(),
    val scanState: ScanState = ScanState.Idle,
    val playbackState: PlaybackState = PlaybackState(),
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    val uiState: StateFlow<HomeUiState> = combine(
        libraryRepository.libraryStats(),
        libraryRepository.recentlyAddedAlbums(limit = 12),
        libraryRepository.recentlyAddedTracks(limit = 15),
        libraryRepository.scanProgress,
        playbackController.playbackState,
    ) { stats, recentAlbums, recentTracks, scanState, playbackState ->
        HomeUiState(
            stats = stats,
            recentlyAddedAlbums = recentAlbums,
            recentlyAddedTracks = recentTracks,
            scanState = scanState,
            playbackState = playbackState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    fun triggerScan() {
        viewModelScope.launch {
            libraryRepository.triggerLocalScan()
        }
    }

    fun playTracks(tracks: List<Track>, startIndex: Int) {
        playbackController.playTracks(tracks, startIndex)
    }

    fun playNext(track: Track) {
        playbackController.playNext(track)
    }

    fun addToQueue(track: Track) {
        playbackController.addToQueue(track)
    }

    fun togglePlayPause() {
        playbackController.togglePlayPause()
    }

    fun toggleFavorite(trackId: Long) {
        viewModelScope.launch {
            libraryRepository.toggleFavorite(trackId)
        }
    }
}
