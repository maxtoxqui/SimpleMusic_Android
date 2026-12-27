package com.simpleopen.music.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.data.repository.SmartMixRepository
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.QuickExploreData
import com.simpleopen.music.domain.model.SearchResults
import com.simpleopen.music.domain.model.SmartMix
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SearchFilter {
    ALL,
    SONGS,
    ALBUMS,
    ARTISTS,
    PLAYLISTS,
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    private val smartMixRepository: SmartMixRepository,
    playEventDao: PlayEventDao,
    preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filter = MutableStateFlow(SearchFilter.ALL)
    val filter: StateFlow<SearchFilter> = _filter.asStateFlow()

    val sourceMode: StateFlow<LibrarySourceMode> = preferencesRepository.preferences
        .map { it.librarySourceMode }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibrarySourceMode.BOTH)

    val results: StateFlow<SearchResults> = combine(
        _query.debounce(150L),
        sourceMode,
    ) { q, mode -> q to mode }
        .flatMapLatest { (q, mode) ->
            if (q.isBlank()) {
                flowOf(SearchResults())
            } else {
                libraryRepository.search(q, sourceMode = mode)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SearchResults(),
        )

    private val scopedTrackCountFlow = sourceMode.flatMapLatest { mode ->
        libraryRepository.libraryStats(sourceMode = mode)
            .map { mode to it.trackCount }
            .distinctUntilChanged()
    }

    val quickExplore: StateFlow<QuickExploreData> = scopedTrackCountFlow
        .flatMapLatest { (mode, _) ->
            flow {
                val data = try {
                    smartMixRepository.discoverQuickExplore(mode)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    QuickExploreData()
                }
                emit(data)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), QuickExploreData())

    val quickMixes: StateFlow<List<SmartMix>> = combine(
        scopedTrackCountFlow,
        playEventDao.observePlayEventCount().distinctUntilChanged(),
    ) { (mode, _), _ -> mode }
        .flatMapLatest { mode ->
            flow {
                val mixes = try {
                    smartMixRepository.buildHomeMixes(mode).take(6)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    emptyList()
                }
                emit(mixes)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playlists: StateFlow<List<Playlist>> = playlistRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val currentTrackId: StateFlow<Long?> = playbackController.playbackState
        .map { it.currentTrack?.id }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun onQueryChange(newQuery: String) {
        _query.value = newQuery
    }

    fun selectFilter(filter: SearchFilter) {
        _filter.value = filter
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

    fun downloadTrack(trackId: Long) {
        viewModelScope.launch {
            downloadRepository.enqueueTrackDownload(trackId)
        }
    }

    fun removeDownload(trackId: Long) {
        viewModelScope.launch {
            downloadRepository.deleteDownload(trackId)
        }
    }

    fun addTrackToPlaylist(playlistId: Long, trackId: Long) {
        viewModelScope.launch {
            playlistRepository.addTrackToPlaylist(playlistId, trackId)
        }
    }

    fun createPlaylistWithTrack(name: String, description: String?, trackId: Long) {
        viewModelScope.launch {
            playlistRepository.createPlaylist(
                name = name,
                description = description,
                initialTrackIds = listOf(trackId),
            )
        }
    }
}
