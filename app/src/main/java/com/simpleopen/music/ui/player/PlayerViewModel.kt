package com.simpleopen.music.ui.player

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.data.repository.LyricsRepository
import com.simpleopen.music.data.repository.PlaylistRepository
import com.simpleopen.music.domain.model.LyricsResult
import com.simpleopen.music.domain.model.PlaybackState
import com.simpleopen.music.domain.model.SidecarWriteResult
import com.simpleopen.music.domain.model.Track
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

sealed interface LyricsUiState {
    data object Idle : LyricsUiState
    data object Loading : LyricsUiState
    data class Loaded(val result: LyricsResult) : LyricsUiState
    data class Empty(val offlineBlocked: Boolean) : LyricsUiState
    data class Error(val message: String) : LyricsUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playbackController: PlaybackController,
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val lyricsRepository: LyricsRepository,
) : ViewModel() {

    val playbackState: StateFlow<PlaybackState> = playbackController.playbackState

    val hasActiveTrack: StateFlow<Boolean> = playbackController.playbackState
        .map { it.currentTrack != null }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val lyricsRefreshTrigger = MutableStateFlow<Pair<Long, Int>?>(null)

    private val currentTrackForLyrics = playbackController.playbackState
        .map { it.currentTrack }
        .distinctUntilChangedBy { track ->
            track?.let { Triple(it.id, it.localUri, it.subsonicSongId) }
        }

    val lyricsUiState: StateFlow<LyricsUiState> = combine(
        currentTrackForLyrics,
        lyricsRefreshTrigger,
    ) { track, refreshEvent ->
        val forceRefresh = track != null && refreshEvent?.first == track.id
        val refreshToken = if (forceRefresh) refreshEvent?.second ?: 0 else 0
        Triple(track, forceRefresh, refreshToken)
    }.distinctUntilChangedBy { (track, forceRefresh, refreshToken) ->
        Triple(track?.let { Triple(it.id, it.localUri, it.subsonicSongId) }, forceRefresh, refreshToken)
    }.flatMapLatest { (track, forceRefresh, _) ->
        flow {
            if (track == null) {
                emit(LyricsUiState.Idle)
                return@flow
            }
            emit(LyricsUiState.Loading)
            try {
                val result = lyricsRepository.getLyrics(track = track, forceRefresh = forceRefresh)
                if (result.hasLyrics || result.isInstrumental) {
                    emit(LyricsUiState.Loaded(result))
                } else {
                    emit(LyricsUiState.Empty(offlineBlocked = result.offlineBlocked))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                emit(LyricsUiState.Error(t.message ?: t.javaClass.simpleName))
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LyricsUiState.Idle,
    )

    fun refreshLyrics() {
        val trackId = playbackState.value.currentTrack?.id ?: return
        val nextCount = (lyricsRefreshTrigger.value?.second ?: 0) + 1
        lyricsRefreshTrigger.value = trackId to nextCount
    }

    fun exportCurrentLyricsToSidecar(onResult: (SidecarWriteResult) -> Unit) {
        val track = playbackState.value.currentTrack ?: return
        val loaded = (lyricsUiState.value as? LyricsUiState.Loaded)?.result ?: return
        viewModelScope.launch {
            val result = lyricsRepository.exportSidecarLrc(track, loaded)
            onResult(result)
        }
    }

    fun exportCurrentLyricsToUri(uri: Uri, onResult: (Result<Unit>) -> Unit) {
        val track = playbackState.value.currentTrack ?: return
        val loaded = (lyricsUiState.value as? LyricsUiState.Loaded)?.result ?: return
        viewModelScope.launch {
            val result = lyricsRepository.exportLrcToUri(uri, track, loaded)
            onResult(result)
        }
    }

    fun suggestedCurrentLrcFilename(): String {
        val track = playbackState.value.currentTrack ?: return "lyrics.lrc"
        return lyricsRepository.suggestedLrcFilename(track)
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0) {
        playbackController.playTracks(tracks, startIndex)
    }

    fun playTrack(track: Track) {
        playbackController.playTrack(track)
    }

    fun playNext(track: Track) {
        playbackController.playNext(track)
    }

    fun addToQueue(track: Track) {
        playbackController.addToQueue(track)
    }

    fun moveQueueItem(from: Int, to: Int) {
        playbackController.moveQueueItem(from, to)
    }

    fun removeQueueItem(index: Int) {
        playbackController.removeQueueItem(index)
    }

    fun clearQueue() {
        playbackController.clearQueue()
    }

    fun togglePlayPause() {
        playbackController.togglePlayPause()
    }

    fun seekTo(positionMs: Long) {
        playbackController.seekTo(positionMs)
    }

    fun skipNext() {
        playbackController.skipNext()
    }

    fun skipPrevious() {
        playbackController.skipPrevious()
    }

    fun skipToQueueIndex(index: Int) {
        playbackController.skipToQueueIndex(index)
    }

    fun toggleShuffle() {
        playbackController.toggleShuffle()
    }

    fun cycleRepeatMode() {
        playbackController.cycleRepeatMode()
    }

    fun setPlaybackSpeed(speed: Float) {
        playbackController.setPlaybackSpeed(speed)
    }

    fun setPlaybackPitch(pitch: Float) {
        playbackController.setPlaybackPitch(pitch)
    }

    fun resetSpeedAndPitch() {
        playbackController.resetSpeedAndPitch()
    }

    fun setSleepTimerMinutes(minutes: Int) {
        playbackController.setSleepTimerMinutes(minutes)
    }

    fun setSleepTimerEndOfTrack() {
        playbackController.setSleepTimerEndOfTrack()
    }

    fun cancelSleepTimer() {
        playbackController.cancelSleepTimer()
    }

    fun setLoopStart() {
        playbackController.setLoopStart()
    }

    fun setLoopEnd() {
        playbackController.setLoopEnd()
    }

    fun clearAbLoop() {
        playbackController.clearAbLoop()
    }

    fun toggleFavorite(trackId: Long) {
        viewModelScope.launch {
            libraryRepository.toggleFavorite(trackId)
        }
    }

    fun saveQueueAsPlaylist(
        name: String,
        description: String?,
        onSaved: () -> Unit = {},
    ) {
        val trackIds = playbackState.value.queue.map { it.id }
        if (trackIds.isEmpty()) return
        viewModelScope.launch {
            playlistRepository.createPlaylist(
                name = name,
                description = description,
                initialTrackIds = trackIds,
            )
            onSaved()
        }
    }
}
