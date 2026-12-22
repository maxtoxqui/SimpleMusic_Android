package com.simpleopen.music.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.AlbumSortOrder
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.ArtistSortOrder
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.model.TrackSortOrder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val _artistSort = MutableStateFlow(ArtistSortOrder.NAME_ASC)
    val artistSort: StateFlow<ArtistSortOrder> = _artistSort.asStateFlow()

    private val _albumSort = MutableStateFlow(AlbumSortOrder.TITLE_ASC)
    val albumSort: StateFlow<AlbumSortOrder> = _albumSort.asStateFlow()

    private val _trackSort = MutableStateFlow(TrackSortOrder.TITLE_ASC)
    val trackSort: StateFlow<TrackSortOrder> = _trackSort.asStateFlow()

    val artists: StateFlow<List<Artist>> = _artistSort
        .flatMapLatest { sort -> libraryRepository.artists(sort) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val albums: StateFlow<List<Album>> = _albumSort
        .flatMapLatest { sort -> libraryRepository.albums(sort) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tracks: StateFlow<List<Track>> = _trackSort
        .flatMapLatest { sort -> libraryRepository.tracks(sort) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val scanState: StateFlow<ScanState> = libraryRepository.scanProgress

    val currentTrackId: StateFlow<Long?> = playbackController.playbackState
        .map { it.currentTrack?.id }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setArtistSort(sort: ArtistSortOrder) {
        _artistSort.value = sort
    }

    fun setAlbumSort(sort: AlbumSortOrder) {
        _albumSort.value = sort
    }

    fun setTrackSort(sort: TrackSortOrder) {
        _trackSort.value = sort
    }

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

    fun toggleFavorite(trackId: Long) {
        viewModelScope.launch {
            libraryRepository.toggleFavorite(trackId)
        }
    }
}
