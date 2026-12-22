package com.simpleopen.music.ui.album

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.AudioQuality
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AlbumDetailUiState(
    val album: Album? = null,
    val tracks: List<Track> = emptyList(),
    val representativeQuality: AudioQuality? = null,
    val currentTrackId: Long? = null,
)

@HiltViewModel
class AlbumDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val albumId: Long = savedStateHandle.get<Long>(Routes.ARG_ALBUM_ID) ?: -1L

    val uiState: StateFlow<AlbumDetailUiState> = combine(
        libraryRepository.album(albumId),
        libraryRepository.albumTracks(albumId),
        playbackController.playbackState.map { it.currentTrack?.id }.distinctUntilChanged(),
    ) { album, tracks, currentTrackId ->
        val representativeQuality = tracks
            .map { it.audioQuality }
            .firstOrNull { it.formatBadge().isNotBlank() }
        AlbumDetailUiState(
            album = album,
            tracks = tracks,
            representativeQuality = representativeQuality,
            currentTrackId = currentTrackId,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AlbumDetailUiState(),
    )

    fun playAll() {
        val list = uiState.value.tracks
        if (list.isNotEmpty()) {
            playbackController.playTracks(list, 0)
        }
    }

    fun shuffleAll() {
        val list = uiState.value.tracks
        if (list.isNotEmpty()) {
            playbackController.playTracks(list.shuffled(), 0)
        }
    }

    fun playTrackAt(index: Int) {
        val list = uiState.value.tracks
        if (index in list.indices) {
            playbackController.playTracks(list, index)
        }
    }

    fun playNext(track: Track) {
        playbackController.playNext(track)
    }

    fun addToQueue(track: Track) {
        playbackController.addToQueue(track)
    }

    fun toggleFavorite(trackId: Long) {
        viewModelScope.launch {
            libraryRepository.toggleFavorite(trackId)
        }
    }
}
