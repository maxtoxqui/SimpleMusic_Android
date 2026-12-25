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
import com.simpleopen.music.data.repository.ScrobbleRepository
import com.simpleopen.music.data.repository.SmartMixRepository
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.LibraryStats
import com.simpleopen.music.domain.model.ListeningStatsSummary
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.SmartMix
import com.simpleopen.music.domain.model.StatsPeriod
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
    val stats: LibraryStats = LibraryStats(),
    val selectedStatsPeriod: StatsPeriod = StatsPeriod.WEEKLY,
    val listeningStats: ListeningStatsSummary = ListeningStatsSummary(period = StatsPeriod.WEEKLY),
    val smartMixes: List<SmartMix> = emptyList(),
    val recentlyPlayedTracks: List<Track> = emptyList(),
    val recentlyAddedAlbums: List<Album> = emptyList(),
    val recentlyAddedTracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val pendingScrobbleCount: Int = 0,
    val scanState: ScanState = ScanState.Idle,
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val offlineOnlyMode: Boolean = false,
)

private data class HomeLibraryData(
    val stats: LibraryStats,
    val recentAlbums: List<Album>,
    val recentTracks: List<Track>,
    val playlists: List<Playlist>,
    val scanState: ScanState,
)

private data class HomePersonalData(
    val listeningStats: ListeningStatsSummary,
    val smartMixes: List<SmartMix>,
    val recentlyPlayed: List<Track>,
    val pendingScrobbleCount: Int,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    private val listeningStatsRepository: ListeningStatsRepository,
    private val smartMixRepository: SmartMixRepository,
    private val scrobbleRepository: ScrobbleRepository,
    playEventDao: PlayEventDao,
    private val preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val selectedStatsPeriodFlow = MutableStateFlow(StatsPeriod.WEEKLY)
    private val mixRefreshSeedFlow = MutableStateFlow(SmartMixRepository.defaultDailySeed())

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

    private val listeningStatsFlow = combine(
        selectedStatsPeriodFlow,
        offlineOnlyFlow,
    ) { period, offlineOnly -> period to offlineOnly }
        .flatMapLatest { (period, offlineOnly) ->
            listeningStatsRepository.observeStats(period = period, offlineOnly = offlineOnly, topLimit = 5)
        }

    private val recentlyPlayedFlow = offlineOnlyFlow.flatMapLatest { offlineOnly ->
        listeningStatsRepository.observeRecentlyPlayed(offlineOnly = offlineOnly, limit = 10)
    }

    private val smartMixesFlow = combine(
        offlineOnlyFlow,
        mixRefreshSeedFlow,
        playEventDao.observePlayEventCount().distinctUntilChanged(),
        statsFlow.map { it.trackCount }.distinctUntilChanged(),
    ) { offlineOnly, seed, playCount, trackCount ->
        MixRequest(offlineOnly = offlineOnly, seed = seed, playCount = playCount, trackCount = trackCount)
    }.flatMapLatest { req ->
        flow {
            val mixes = try {
                smartMixRepository.buildHomeMixes(offlineOnly = req.offlineOnly, seed = req.seed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                emptyList()
            }
            emit(mixes)
        }
    }

    private val playbackSummary = playbackController.playbackState
        .map { it.currentTrack to it.isPlaying }
        .distinctUntilChanged()

    private val homeLibraryDataFlow = combine(
        statsFlow,
        recentAlbumsFlow,
        recentTracksFlow,
        playlistRepository.observePlaylists(),
        libraryRepository.scanProgress,
    ) { stats, recentAlbums, recentTracks, playlists, scanState ->
        HomeLibraryData(
            stats = stats,
            recentAlbums = recentAlbums,
            recentTracks = recentTracks,
            playlists = playlists,
            scanState = scanState,
        )
    }

    private val homePersonalDataFlow = combine(
        listeningStatsFlow,
        smartMixesFlow,
        recentlyPlayedFlow,
        scrobbleRepository.observePendingScrobbleCount(),
    ) { listeningStats, smartMixes, recentlyPlayed, pendingCount ->
        HomePersonalData(
            listeningStats = listeningStats,
            smartMixes = smartMixes,
            recentlyPlayed = recentlyPlayed,
            pendingScrobbleCount = pendingCount,
        )
    }

    val uiState: StateFlow<HomeUiState> = combine(
        homeLibraryDataFlow,
        homePersonalDataFlow,
        selectedStatsPeriodFlow,
        playbackSummary,
        offlineOnlyFlow,
    ) { lib, personal, period, (currentTrack, isPlaying), offlineOnly ->
        HomeUiState(
            stats = lib.stats,
            selectedStatsPeriod = period,
            listeningStats = personal.listeningStats,
            smartMixes = personal.smartMixes,
            recentlyPlayedTracks = personal.recentlyPlayed,
            recentlyAddedAlbums = lib.recentAlbums,
            recentlyAddedTracks = lib.recentTracks,
            playlists = lib.playlists,
            pendingScrobbleCount = personal.pendingScrobbleCount,
            scanState = lib.scanState,
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            offlineOnlyMode = offlineOnly,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    private data class MixRequest(
        val offlineOnly: Boolean,
        val seed: Long,
        val playCount: Int,
        val trackCount: Int,
    )

    fun selectStatsPeriod(period: StatsPeriod) {
        if (period == StatsPeriod.WEEKLY || period == StatsPeriod.MONTHLY) {
            selectedStatsPeriodFlow.value = period
        }
    }

    fun refreshMixes() {
        mixRefreshSeedFlow.value = mixRefreshSeedFlow.value + 1L
    }

    fun playMix(mix: SmartMix) {
        if (mix.tracks.isNotEmpty()) {
            playbackController.playTracks(mix.tracks, 0)
        }
    }

    fun saveMixAsPlaylist(mix: SmartMix, name: String, description: String?) {
        val trackIds = mix.tracks.map { it.id }
        if (trackIds.isEmpty()) return
        viewModelScope.launch {
            playlistRepository.createPlaylist(
                name = name,
                description = description,
                initialTrackIds = trackIds,
            )
        }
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
