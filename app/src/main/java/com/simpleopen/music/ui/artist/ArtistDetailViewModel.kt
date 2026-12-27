package com.simpleopen.music.ui.artist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.domain.artist.ArtistProfileResolver
import com.simpleopen.music.domain.artist.FuzzyTrackMatcher
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.ArtistProfileData
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.PersonalStatsWindow
import com.simpleopen.music.domain.model.PersonalTopTrack
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.ResolvedCommunityTrack
import com.simpleopen.music.domain.model.ResolvedSimilarArtist
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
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
    val sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    val personalWindow: PersonalStatsWindow = PersonalStatsWindow.ALL_TIME,
    val personalTopTracks: List<PersonalTopTrack> = emptyList(),
    val profileData: ArtistProfileData? = null,
    val isLoadingProfile: Boolean = false,
    val communityTracks: List<ResolvedCommunityTrack> = emptyList(),
    val showMissingHits: Boolean = false,
    val similarArtists: List<ResolvedSimilarArtist> = emptyList(),
)

private data class BaseArtistData(
    val artist: Artist?,
    val albums: List<Album>,
    val tracks: List<Track>,
    val playlists: List<Playlist>,
    val currentTrackId: Long?,
    val sourceMode: LibrarySourceMode,
)

private data class ProfileResolutionState(
    val profile: ArtistProfileData? = null,
    val isLoading: Boolean = false,
)

private data class ProfileResolutionRequest(
    val artist: Artist?,
    val tracks: List<Track>,
    val serverIds: List<Long>,
    val sourceMode: LibrarySourceMode,
    val refreshCount: Int,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ArtistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    private val artistProfileResolver: ArtistProfileResolver,
    private val playEventDao: PlayEventDao,
    private val serverReachabilityMonitor: com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor,
    preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val artistId: Long = savedStateHandle.get<Long>(Routes.ARG_ARTIST_ID) ?: -1L

    private val sourceModeFlow = preferencesRepository.preferences
        .map { it.librarySourceMode }
        .distinctUntilChanged()

    private val personalWindowFlow = MutableStateFlow(PersonalStatsWindow.ALL_TIME)
    private val showMissingHitsFlow = MutableStateFlow(false)
    private val profileRefreshCounter = MutableStateFlow(0)

    private val artistFlow = libraryRepository.artist(artistId)
    private val allArtistsFlow = sourceModeFlow.flatMapLatest { mode ->
        libraryRepository.artists(sourceMode = mode)
    }

    private val artistAlbumsFlow = sourceModeFlow.flatMapLatest { mode ->
        libraryRepository.artistAlbums(artistId, sourceMode = mode)
    }

    private val artistTracksFlow = sourceModeFlow.flatMapLatest { mode ->
        libraryRepository.artistTracks(artistId, sourceMode = mode)
    }

    private val personalTopTracksFlow = combine(
        personalWindowFlow,
        sourceModeFlow,
        serverReachabilityMonitor.reachableServerIds
            .map(com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor::toSqlArg)
            .distinctUntilChanged(),
    ) { window, mode, reachableIds -> Triple(window, mode, reachableIds) }
        .flatMapLatest { (window, mode, reachableIds) ->
            val nowMs = System.currentTimeMillis()
            val sinceMs = when (window) {
                PersonalStatsWindow.ALL_TIME -> 0L
                PersonalStatsWindow.MONTHLY -> (nowMs - THIRTY_DAYS_MS).coerceAtLeast(0L)
                PersonalStatsWindow.WEEKLY -> (nowMs - SEVEN_DAYS_MS).coerceAtLeast(0L)
            }
            playEventDao.observeArtistTopTracks(
                artistId = artistId,
                sinceEpochMs = sinceMs,
                sourceMode = mode.name,
                limit = PERSONAL_TOP_LIMIT,
                reachableServerIds = reachableIds,
            ).map { rows ->
                rows.mapIndexed { index, row ->
                    PersonalTopTrack(
                        rank = index + 1,
                        track = row.track.toDomain(),
                        playCount = row.playCount,
                    )
                }
            }
        }

    private var lastHandledRefreshCount: Int = 0
    private var latestLoadedProfile: ArtistProfileData? = null

    private val profileResolutionFlow: StateFlow<ProfileResolutionState> = combine(
        artistFlow,
        artistTracksFlow,
        sourceModeFlow,
        profileRefreshCounter,
    ) { artist, tracks, mode, refreshCount ->
        ProfileResolutionRequest(
            artist = artist,
            tracks = tracks,
            serverIds = tracks.mapNotNull { it.subsonicServerId }.distinct().sorted(),
            sourceMode = mode,
            refreshCount = refreshCount,
        )
    }.distinctUntilChangedBy { req ->
        listOf(req.artist?.id, req.artist?.name, req.serverIds, req.sourceMode, req.refreshCount)
    }.flatMapLatest { req ->
        flow {
            val artist = req.artist
            if (artist == null) {
                latestLoadedProfile = null
                emit(ProfileResolutionState())
                return@flow
            }
            val shouldForceRefresh = req.refreshCount > lastHandledRefreshCount
            emit(ProfileResolutionState(profile = latestLoadedProfile, isLoading = true))
            try {
                val profile = artistProfileResolver.resolveProfile(
                    artist = artist,
                    artistTracks = req.tracks,
                    forceRefresh = shouldForceRefresh,
                )
                lastHandledRefreshCount = req.refreshCount
                latestLoadedProfile = profile
                emit(ProfileResolutionState(profile = profile, isLoading = false))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                lastHandledRefreshCount = req.refreshCount
                emit(ProfileResolutionState(profile = latestLoadedProfile, isLoading = false))
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProfileResolutionState(isLoading = true),
    )

    private val baseDataFlow = combine(
        artistFlow,
        artistAlbumsFlow,
        artistTracksFlow,
        playlistRepository.observePlaylists(),
        combine(
            playbackController.playbackState.map { it.currentTrack?.id }.distinctUntilChanged(),
            sourceModeFlow,
        ) { currentTrackId, mode -> currentTrackId to mode },
    ) { artist, albums, tracks, playlists, (currentTrackId, mode) ->
        BaseArtistData(
            artist = artist,
            albums = albums,
            tracks = tracks,
            playlists = playlists,
            currentTrackId = currentTrackId,
            sourceMode = mode,
        )
    }

    val uiState: StateFlow<ArtistDetailUiState> = combine(
        baseDataFlow,
        personalWindowFlow,
        personalTopTracksFlow,
        combine(
            profileResolutionFlow,
            showMissingHitsFlow,
            allArtistsFlow,
        ) { profileRes, showMissing, allArtists -> Triple(profileRes, showMissing, allArtists) },
    ) { base, window, personalTop, (profileRes, showMissing, allArtists) ->
        val profile = profileRes.profile
        val resolvedCommunity = if (profile != null && profile.communityTracks.isNotEmpty()) {
            FuzzyTrackMatcher.matchCommunityTracks(profile.communityTracks, base.tracks)
        } else {
            emptyList()
        }
        val resolvedSimilar = if (profile != null && profile.similarArtists.isNotEmpty()) {
            FuzzyTrackMatcher.matchSimilarArtists(profile.similarArtists, allArtists)
        } else {
            emptyList()
        }

        ArtistDetailUiState(
            artist = base.artist,
            albums = base.albums,
            tracks = base.tracks,
            playlists = base.playlists,
            currentTrackId = base.currentTrackId,
            sourceMode = base.sourceMode,
            personalWindow = window,
            personalTopTracks = personalTop,
            profileData = profile,
            isLoadingProfile = profileRes.isLoading,
            communityTracks = resolvedCommunity,
            showMissingHits = showMissing,
            similarArtists = resolvedSimilar,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ArtistDetailUiState(),
    )

    fun setPersonalWindow(window: PersonalStatsWindow) {
        personalWindowFlow.value = window
    }

    fun toggleShowMissingHits() {
        showMissingHitsFlow.value = !showMissingHitsFlow.value
    }

    fun refreshProfile() {
        profileRefreshCounter.value = profileRefreshCounter.value + 1
    }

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

    fun playPersonalTopAt(index: Int) {
        val list = uiState.value.personalTopTracks.map { it.track }
        if (index in list.indices) {
            playbackController.playTracks(list, index)
        }
    }

    fun playCommunityTrack(track: Track) {
        val playable = uiState.value.communityTracks
            .mapNotNull { it.matchedLibraryTrack }
            .distinctBy { it.id }
        val startIndex = playable.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
        if (playable.isNotEmpty()) {
            playbackController.playTracks(playable, startIndex)
        } else {
            playbackController.playTrack(track)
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

    companion object {
        private const val PERSONAL_TOP_LIMIT = 10
        private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L
        private const val THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
