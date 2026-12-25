package com.simpleopen.music.ui.artist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ArtistDetailUiState(
    val artist: Artist? = null,
    val albums: List<Album> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val currentTrackId: Long? = null,
    val offlineOnlyMode: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ArtistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val artistId: Long = savedStateHandle.get<Long>(Routes.ARG_ARTIST_ID) ?: -1L

    private val offlineOnlyFlow = preferencesRepository.preferences
        .map { it.offlineOnlyMode }
        .distinctUntilChanged()

    private val artistAlbumsFlow = offlineOnlyFlow.flatMapLatest { offlineOnly ->
        libraryRepository.artistAlbums(artistId, offlineOnly = offlineOnly)
    }

    private val artistTracksFlow = offlineOnlyFlow.flatMapLatest { offlineOnly ->
        libraryRepository.artistTracks(artistId, offlineOnly = offlineOnly)
    }

    val uiState: StateFlow<ArtistDetailUiState> = combine(
        libraryRepository.artist(artistId),
        artistAlbumsFlow,
        artistTracksFlow,
        playlistRepository.observePlaylists(),
        combine(
            playbackController.playbackState.map { it.currentTrack?.id }.distinctUntilChanged(),
            offlineOnlyFlow,
        ) { currentTrackId, offlineOnly -> currentTrackId to offlineOnly },
    ) { artist, albums, tracks, playlists, (currentTrackId, offlineOnly) ->
        ArtistDetailUiState(
            artist = artist,
            albums = albums,
            tracks = tracks,
            playlists = playlists,
            currentTrackId = currentTrackId,
            offlineOnlyMode = offlineOnly,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ArtistDetailUiState(),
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
