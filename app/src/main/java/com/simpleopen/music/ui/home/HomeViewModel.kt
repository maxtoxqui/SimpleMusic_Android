package com.simpleopen.music.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.LibraryStats
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.ScanState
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

data class HomeUiState(
    val stats: LibraryStats = LibraryStats(),
    val recentlyAddedAlbums: List<Album> = emptyList(),
    val recentlyAddedTracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val scanState: ScanState = ScanState.Idle,
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val offlineOnlyMode: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    private val preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val offlineOnlyFlow = preferencesRepository.preferences
        .map { it.offlineOnlyMode }
        .distinctUntilChanged()

    private val statsFlow = offlineOnlyFlow.flatMapLatest { offlineOnly ->
        libraryRepository.libraryStats(offlineOnly = offlineOnly)
    }

    private val recentAlbumsFlow = offlineOnlyFlow.flatMapLatest { offlineOnly ->
        libraryRepository.recentlyAddedAlbums(limit = 12, offlineOnly = offlineOnly)
    }

    private val recentTracksFlow = offlineOnlyFlow.flatMapLatest { offlineOnly ->
        libraryRepository.recentlyAddedTracks(limit = 15, offlineOnly = offlineOnly)
    }

    private val playbackSummary = playbackController.playbackState
        .map { it.currentTrack to it.isPlaying }
        .distinctUntilChanged()

    val uiState: StateFlow<HomeUiState> = combine(
        combine(statsFlow, recentAlbumsFlow, recentTracksFlow) { stats, albums, tracks ->
            Triple(stats, albums, tracks)
        },
        playlistRepository.observePlaylists(),
        libraryRepository.scanProgress,
        playbackSummary,
        offlineOnlyFlow,
    ) { (stats, recentAlbums, recentTracks), playlists, scanState, (currentTrack, isPlaying), offlineOnly ->
        HomeUiState(
            stats = stats,
            recentlyAddedAlbums = recentAlbums,
            recentlyAddedTracks = recentTracks,
            playlists = playlists,
            scanState = scanState,
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            offlineOnlyMode = offlineOnly,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    fun setOfflineOnlyMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setOfflineOnlyMode(enabled)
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

    fun togglePlayPause() {
        playbackController.togglePlayPause()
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
