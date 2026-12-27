package com.simpleopen.music.ui.playlist

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.data.repository.ServerRepository
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.PlaylistSyncWarning
import com.simpleopen.music.domain.model.SubsonicServer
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

data class PlaylistDetailUiState(
    val playlist: Playlist? = null,
    val tracks: List<Track> = emptyList(),
    val activeServers: List<SubsonicServer> = emptyList(),
    val currentTrackId: Long? = null,
    val sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val playlistRepository: PlaylistRepository,
    private val libraryRepository: LibraryRepository,
    private val downloadRepository: DownloadRepository,
    private val serverRepository: ServerRepository,
    private val preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val playlistId: Long = savedStateHandle.get<Long>(Routes.ARG_PLAYLIST_ID) ?: -1L

    private val sourceModeFlow = preferencesRepository.preferences
        .map { it.librarySourceMode }
        .distinctUntilChanged()

    private val tracksFlow = sourceModeFlow.flatMapLatest { mode ->
        playlistRepository.observePlaylistTracks(playlistId, sourceMode = mode)
    }

    val uiState: StateFlow<PlaylistDetailUiState> = combine(
        playlistRepository.observePlaylist(playlistId),
        tracksFlow,
        serverRepository.observeActiveServers(),
        playbackController.playbackState.map { it.currentTrack?.id }.distinctUntilChanged(),
        sourceModeFlow,
    ) { playlist, tracks, activeServers, currentTrackId, mode ->
        PlaylistDetailUiState(
            playlist = playlist,
            tracks = tracks,
            activeServers = activeServers,
            currentTrackId = currentTrackId,
            sourceMode = mode,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PlaylistDetailUiState(),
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

    fun renamePlaylist(newName: String) {
        viewModelScope.launch {
            playlistRepository.renamePlaylist(playlistId, newName)
        }
    }

    fun deletePlaylist(onDeleted: () -> Unit) {
        viewModelScope.launch {
            val isSynced = uiState.value.playlist?.isSyncedToSubsonic == true
            playlistRepository.deletePlaylist(playlistId, deleteOnServer = isSynced)
            onDeleted()
        }
    }

    fun moveTrack(from: Int, to: Int) {
        viewModelScope.launch {
            playlistRepository.movePlaylistTrack(
                playlistId = playlistId,
                from = from,
                to = to,
                sourceMode = uiState.value.sourceMode,
            )
        }
    }

    fun removeTrack(position: Int) {
        viewModelScope.launch {
            playlistRepository.removeTrackFromPlaylist(
                playlistId = playlistId,
                position = position,
                sourceMode = uiState.value.sourceMode,
            )
        }
    }

    fun setSyncToSubsonic(
        enabled: Boolean,
        serverId: Long?,
        onResult: (Result<PlaylistSyncWarning>) -> Unit,
    ) {
        viewModelScope.launch {
            val result = playlistRepository.setSyncToSubsonic(
                playlistId = playlistId,
                enabled = enabled,
                serverId = serverId,
            )
            onResult(result)
        }
    }

    fun syncNow(onResult: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            val result = playlistRepository.syncPlaylistsWithServers()
            onResult(result)
        }
    }

    fun exportM3u(uri: Uri, onResult: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            val result = playlistRepository.exportM3uToUri(playlistId, uri)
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
