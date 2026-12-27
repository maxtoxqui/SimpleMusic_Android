package com.simpleopen.music.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.ListeningStatsRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.data.repository.SmartMixRepository
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.SmartMix
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val smartMixes: List<SmartMix> = emptyList(),
    val recentlyPlayedTracks: List<Track> = emptyList(),
    val recentlyAddedAlbums: List<Album> = emptyList(),
    val recentlyAddedTracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val scanState: ScanState = ScanState.Idle,
    val currentTrackId: Long? = null,
    val sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
) {
    val isEmpty: Boolean
        get() = smartMixes.isEmpty() &&
            recentlyPlayedTracks.isEmpty() &&
            recentlyAddedAlbums.isEmpty() &&
            recentlyAddedTracks.isEmpty()
}

private data class HomeLibraryData(
    val recentAlbums: List<Album>,
    val recentTracks: List<Track>,
    val playlists: List<Playlist>,
    val scanState: ScanState,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    private val listeningStatsRepository: ListeningStatsRepository,
    private val smartMixRepository: SmartMixRepository,
    private val serverReachabilityMonitor: com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor,
    playEventDao: PlayEventDao,
    private val preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val mixRefreshSeedFlow = MutableStateFlow(SmartMixRepository.defaultDailySeed())

    private val sourceModeFlow = preferencesRepository.preferences
        .map { it.librarySourceMode }
        .distinctUntilChanged()

    private val recentAlbumsFlow = sourceModeFlow.flatMapLatest { mode ->
        libraryRepository.recentlyAddedAlbums(limit = 12, sourceMode = mode)
    }

    private val recentTracksFlow = sourceModeFlow.flatMapLatest { mode ->
        libraryRepository.recentlyAddedTracks(limit = 10, sourceMode = mode)
    }

    private val recentlyPlayedFlow = sourceModeFlow.flatMapLatest { mode ->
        listeningStatsRepository.observeRecentlyPlayed(sourceMode = mode, limit = 10)
    }

    private val trackCountFlow = sourceModeFlow.flatMapLatest { mode ->
        libraryRepository.libraryStats(sourceMode = mode).map { it.trackCount }.distinctUntilChanged()
    }

    private val smartMixesFlow = combine(
        sourceModeFlow,
        mixRefreshSeedFlow,
        playEventDao.observePlayEventCount().distinctUntilChanged(),
        trackCountFlow,
        serverReachabilityMonitor.reachableServerIds,
    ) { mode, seed, playCount, trackCount, reachableIds ->
        MixRequest(
            sourceMode = mode,
            seed = seed,
            playCount = playCount,
            trackCount = trackCount,
            reachableServerIds = reachableIds,
        )
    }.flatMapLatest { req ->
        flow {
            val mixes = try {
                smartMixRepository.buildHomeMixes(sourceMode = req.sourceMode, seed = req.seed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                emptyList()
            }
            emit(mixes)
        }
    }

    private val currentTrackIdFlow = playbackController.playbackState
        .map { it.currentTrack?.id }
        .distinctUntilChanged()

    private val homeLibraryDataFlow = combine(
        recentAlbumsFlow,
        recentTracksFlow,
        playlistRepository.observePlaylists(),
        libraryRepository.scanProgress,
    ) { recentAlbums, recentTracks, playlists, scanState ->
        HomeLibraryData(
            recentAlbums = recentAlbums,
            recentTracks = recentTracks,
            playlists = playlists,
            scanState = scanState,
        )
    }

    val uiState: StateFlow<HomeUiState> = combine(
        homeLibraryDataFlow,
        smartMixesFlow,
        recentlyPlayedFlow,
        currentTrackIdFlow,
        sourceModeFlow,
    ) { lib, smartMixes, recentlyPlayed, currentTrackId, mode ->
        HomeUiState(
            smartMixes = smartMixes,
            recentlyPlayedTracks = recentlyPlayed,
            recentlyAddedAlbums = lib.recentAlbums,
            recentlyAddedTracks = lib.recentTracks,
            playlists = lib.playlists,
            scanState = lib.scanState,
            currentTrackId = currentTrackId,
            sourceMode = mode,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    private data class MixRequest(
        val sourceMode: LibrarySourceMode,
        val seed: Long,
        val playCount: Int,
        val trackCount: Int,
        val reachableServerIds: Set<Long>,
    )

    fun refreshMixes() {
        mixRefreshSeedFlow.value = mixRefreshSeedFlow.value + 1L
    }

    fun playMix(mix: SmartMix) {
        if (mix.tracks.isNotEmpty()) {
            playbackController.playTracks(mix.tracks, 0)
        }
    }

    fun setSourceMode(mode: LibrarySourceMode) {
        viewModelScope.launch {
            preferencesRepository.setLibrarySourceMode(mode)
        }
        if (mode != LibrarySourceMode.OFFLINE) {
            serverReachabilityMonitor.refreshReachabilityAsync(force = false)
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
