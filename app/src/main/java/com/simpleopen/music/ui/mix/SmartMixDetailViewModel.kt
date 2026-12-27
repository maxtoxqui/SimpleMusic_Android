package com.simpleopen.music.ui.mix

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.DownloadRepository
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.data.repository.SmartMixRepository
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.SmartMix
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SmartMixDetailUiState(
    val mix: SmartMix? = null,
    val isLoading: Boolean = true,
    val playlists: List<Playlist> = emptyList(),
    val currentTrackId: Long? = null,
    val sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SmartMixDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val smartMixRepository: SmartMixRepository,
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val downloadRepository: DownloadRepository,
    preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val mixId: String = savedStateHandle.get<String>(Routes.ARG_MIX_ID).orEmpty()
    private val refreshSeed = MutableStateFlow(SmartMixRepository.defaultDailySeed())

    private val sourceModeFlow = preferencesRepository.preferences
        .map { it.librarySourceMode }
        .distinctUntilChanged()

    private val mixFlow = combine(
        sourceModeFlow,
        refreshSeed,
    ) { mode, seed -> mode to seed }
        .flatMapLatest { (mode, seed) ->
            flow {
                emit(true to null)
                val loaded = try {
                    smartMixRepository.generateMixById(mixId, sourceMode = mode, seed = seed)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    null
                }
                emit(false to loaded)
            }
        }

    private val liveTracksByIdFlow = libraryRepository.tracks(sourceMode = LibrarySourceMode.BOTH)
        .map { tracks -> tracks.associateBy { it.id } }

    val uiState: StateFlow<SmartMixDetailUiState> = combine(
        mixFlow,
        liveTracksByIdFlow,
        playlistRepository.observePlaylists(),
        playbackController.playbackState.map { it.currentTrack?.id }.distinctUntilChanged(),
        sourceModeFlow,
    ) { (isLoading, mix), liveTracksById, playlists, currentTrackId, mode ->
        val syncedMix = mix?.let { current ->
            val updatedTracks = current.tracks.mapNotNull { track ->
                val live = liveTracksById[track.id] ?: track
                val visible = when (mode) {
                    LibrarySourceMode.BOTH -> true
                    LibrarySourceMode.OFFLINE -> !live.localUri.isNullOrBlank() || !live.localPath.isNullOrBlank()
                    LibrarySourceMode.ONLINE -> !live.subsonicSongId.isNullOrBlank()
                }
                if (visible) live else null
            }
            current.copy(tracks = updatedTracks)
        }
        SmartMixDetailUiState(
            mix = syncedMix,
            isLoading = isLoading,
            playlists = playlists,
            currentTrackId = currentTrackId,
            sourceMode = mode,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SmartMixDetailUiState(),
    )

    fun refreshMix() {
        refreshSeed.value = refreshSeed.value + 1L
    }

    fun playAll() {
        val list = uiState.value.mix?.tracks.orEmpty()
        if (list.isNotEmpty()) {
            playbackController.playTracks(list, 0)
        }
    }

    fun shuffleAll() {
        val list = uiState.value.mix?.tracks.orEmpty()
        if (list.isNotEmpty()) {
            playbackController.playTracks(list.shuffled(), 0)
        }
    }

    fun playTrackAt(index: Int) {
        val list = uiState.value.mix?.tracks.orEmpty()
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

    fun saveMixAsPlaylist(name: String, description: String?) {
        val trackIds = uiState.value.mix?.tracks?.map { it.id }.orEmpty()
        if (trackIds.isEmpty()) return
        viewModelScope.launch {
            playlistRepository.createPlaylist(
                name = name,
                description = description,
                initialTrackIds = trackIds,
            )
        }
    }
}
