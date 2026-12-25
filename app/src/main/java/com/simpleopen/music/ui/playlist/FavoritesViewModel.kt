package com.simpleopen.music.ui.playlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.Track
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

data class FavoritesUiState(
    val tracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val currentTrackId: Long? = null,
    val offlineOnlyMode: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val offlineOnlyFlow = preferencesRepository.preferences
        .map { it.offlineOnlyMode }
        .distinctUntilChanged()

    private val favoritesFlow = offlineOnlyFlow.flatMapLatest { offlineOnly ->
        libraryRepository.favoriteTracks(offlineOnly = offlineOnly)
    }

    val uiState: StateFlow<FavoritesUiState> = combine(
        favoritesFlow,
        playlistRepository.observePlaylists(),
        playbackController.playbackState.map { it.currentTrack?.id }.distinctUntilChanged(),
        offlineOnlyFlow,
    ) { tracks, playlists, currentTrackId, offlineOnly ->
        FavoritesUiState(
            tracks = tracks,
            playlists = playlists,
            currentTrackId = currentTrackId,
            offlineOnlyMode = offlineOnly,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FavoritesUiState(),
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
