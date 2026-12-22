package com.simpleopen.music.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.domain.model.SearchResults
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val results: StateFlow<SearchResults> = _query
        .debounce(150L)
        .flatMapLatest { q ->
            if (q.isBlank()) {
                flowOf(SearchResults())
            } else {
                libraryRepository.search(q)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SearchResults(),
        )

    val currentTrackId: StateFlow<Long?> = playbackController.playbackState
        .map { it.currentTrack?.id }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun onQueryChange(newQuery: String) {
        _query.value = newQuery
    }

    fun clearQuery() {
        _query.value = ""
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
