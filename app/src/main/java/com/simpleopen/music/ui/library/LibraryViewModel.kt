package com.simpleopen.music.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.data.repository.ScrobbleRepository
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.AlbumSortOrder
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.ArtistSortOrder
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.ScanState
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
    private val preferencesRepository: PreferencesRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    private val scrobbleRepository: ScrobbleRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val _artistSort = MutableStateFlow(ArtistSortOrder.NAME_ASC)
    val artistSort: StateFlow<ArtistSortOrder> = _artistSort.asStateFlow()

    private val _albumSort = MutableStateFlow(AlbumSortOrder.TITLE_ASC)
    val albumSort: StateFlow<AlbumSortOrder> = _albumSort.asStateFlow()

    private val _trackSort = MutableStateFlow(TrackSortOrder.TITLE_ASC)
    val trackSort: StateFlow<TrackSortOrder> = _trackSort.asStateFlow()

    val offlineOnlyMode: StateFlow<Boolean> = preferencesRepository.preferences
        .map { it.offlineOnlyMode }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val artists: StateFlow<List<Artist>> = combine(_artistSort, offlineOnlyMode) { sort, offlineOnly ->
        sort to offlineOnly
    }.flatMapLatest { (sort, offlineOnly) ->
        libraryRepository.artists(sort = sort, offlineOnly = offlineOnly)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val albums: StateFlow<List<Album>> = combine(_albumSort, offlineOnlyMode) { sort, offlineOnly ->
        sort to offlineOnly
    }.flatMapLatest { (sort, offlineOnly) ->
        libraryRepository.albums(sort = sort, offlineOnly = offlineOnly)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tracks: StateFlow<List<Track>> = combine(_trackSort, offlineOnlyMode) { sort, offlineOnly ->
        sort to offlineOnly
    }.flatMapLatest { (sort, offlineOnly) ->
        libraryRepository.tracks(sort = sort, offlineOnly = offlineOnly)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playlists: StateFlow<List<Playlist>> = playlistRepository.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favoritesCount: StateFlow<Int> = offlineOnlyMode
        .flatMapLatest { offlineOnly ->
            libraryRepository.favoriteTracks(offlineOnly = offlineOnly).map { it.size }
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

    fun setAlbumSort(sort: AlbumSortOrder) {
        _albumSort.value = sort
    }

    fun setTrackSort(sort: TrackSortOrder) {
        _trackSort.value = sort
    }

    fun setOfflineOnlyMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setOfflineOnlyMode(enabled)
            if (!enabled) {
                scrobbleRepository.scheduleSyncIfNeeded()
            }
        }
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
