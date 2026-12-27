package com.simpleopen.music.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.ListeningStatsRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.domain.folder.FolderTreeBuilder
import com.simpleopen.music.domain.folder.FolderViewState
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.AlbumSortOrder
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.ArtistSortOrder
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.LibraryStats
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.StatsPeriod
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.model.TrackSortOrder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
    private val listeningStatsRepository: ListeningStatsRepository,
    private val preferencesRepository: PreferencesRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    private val playbackController: PlaybackController,
    private val serverReachabilityMonitor: com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor,
) : ViewModel() {

    private val _artistSort = MutableStateFlow(ArtistSortOrder.NAME_ASC)
    val artistSort: StateFlow<ArtistSortOrder> = _artistSort.asStateFlow()

    private val _albumArtistSort = MutableStateFlow(ArtistSortOrder.NAME_ASC)
    val albumArtistSort: StateFlow<ArtistSortOrder> = _albumArtistSort.asStateFlow()

    private val _albumSort = MutableStateFlow(AlbumSortOrder.TITLE_ASC)
    val albumSort: StateFlow<AlbumSortOrder> = _albumSort.asStateFlow()

    private val _trackSort = MutableStateFlow(TrackSortOrder.TITLE_ASC)
    val trackSort: StateFlow<TrackSortOrder> = _trackSort.asStateFlow()

    private val _currentFolderPath = MutableStateFlow<String?>(null)

    val sourceMode: StateFlow<LibrarySourceMode> = preferencesRepository.preferences
        .map { it.librarySourceMode }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibrarySourceMode.BOTH)

    val albumGridColumns: StateFlow<Int> = preferencesRepository.preferences
        .map { it.albumGridColumns }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppPreferences.DEFAULT_ALBUM_GRID_COLUMNS)

    val libraryStats: StateFlow<LibraryStats> = sourceMode
        .flatMapLatest { mode -> libraryRepository.libraryStats(sourceMode = mode) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryStats())

    val totalListeningMs: StateFlow<Long> = sourceMode
        .flatMapLatest { mode ->
            listeningStatsRepository.observeStats(period = StatsPeriod.ALL_TIME, sourceMode = mode, topLimit = 1)
                .map { it.totalListeningMs }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val artists: StateFlow<List<Artist>> = combine(_artistSort, sourceMode) { sort, mode ->
        sort to mode
    }.flatMapLatest { (sort, mode) ->
        libraryRepository.artists(sort = sort, sourceMode = mode)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val albumArtists: StateFlow<List<Artist>> = combine(_albumArtistSort, sourceMode) { sort, mode ->
        sort to mode
    }.flatMapLatest { (sort, mode) ->
        libraryRepository.albumArtists(sort = sort, sourceMode = mode)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val albums: StateFlow<List<Album>> = combine(_albumSort, sourceMode) { sort, mode ->
        sort to mode
    }.flatMapLatest { (sort, mode) ->
        libraryRepository.albums(sort = sort, sourceMode = mode)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tracks: StateFlow<List<Track>> = combine(_trackSort, sourceMode) { sort, mode ->
        sort to mode
    }.flatMapLatest { (sort, mode) ->
        libraryRepository.tracks(sort = sort, sourceMode = mode)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folderViewState: StateFlow<FolderViewState> = combine(tracks, _currentFolderPath) { trackList, path ->
        FolderTreeBuilder.build(trackList, path)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        FolderTreeBuilder.build(emptyList(), null),
    )

    val playlists: StateFlow<List<Playlist>> = playlistRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favoritesCount: StateFlow<Int> = sourceMode
        .flatMapLatest { mode ->
            libraryRepository.favoriteTracks(sourceMode = mode).map { it.size }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val scanState: StateFlow<ScanState> = libraryRepository.scanProgress

    val currentTrackId: StateFlow<Long?> = playbackController.playbackState
        .map { it.currentTrack?.id }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setArtistSort(sort: ArtistSortOrder) {
        _artistSort.value = sort
    }

    fun setAlbumArtistSort(sort: ArtistSortOrder) {
        _albumArtistSort.value = sort
    }

    fun setAlbumSort(sort: AlbumSortOrder) {
        _albumSort.value = sort
    }

    fun setTrackSort(sort: TrackSortOrder) {
        _trackSort.value = sort
    }

    fun setSourceMode(mode: LibrarySourceMode) {
        viewModelScope.launch {
            preferencesRepository.setLibrarySourceMode(mode)
        }
        if (mode != LibrarySourceMode.OFFLINE) {
            serverReachabilityMonitor.refreshReachabilityAsync(force = false)
        }
    }

    fun setAlbumGridColumns(columns: Int) {
        viewModelScope.launch {
            preferencesRepository.setAlbumGridColumns(columns)
        }
    }

    fun openFolder(path: String?) {
        _currentFolderPath.value = path
    }

    fun navigateFolderUp() {
        _currentFolderPath.value = FolderTreeBuilder.parentPathOf(folderViewState.value.currentPath)
    }

    fun playFolder(shuffle: Boolean) {
        val list = folderViewState.value.recursiveTracks
        if (list.isEmpty()) return
        val ordered = if (shuffle) list.shuffled() else list
        playbackController.playTracks(ordered, 0)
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

    fun createPlaylist(
        name: String,
        description: String?,
        onCreated: (Long) -> Unit,
    ) {
        viewModelScope.launch {
            val id = playlistRepository.createPlaylist(name = name, description = description)
            onCreated(id)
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

    fun importM3u(
        uri: Uri,
        fallbackName: String,
        onResult: (Result<Long>) -> Unit,
    ) {
        viewModelScope.launch {
            val result = playlistRepository.importM3uFromUri(uri, fallbackName)
            onResult(result)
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
}
