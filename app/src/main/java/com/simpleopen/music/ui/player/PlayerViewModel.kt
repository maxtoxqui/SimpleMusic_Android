package com.simpleopen.music.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.repository.LibraryRepository
import com.simpleopen.music.domain.model.PlaybackState
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playbackController: PlaybackController,
    private val libraryRepository: LibraryRepository,
) : ViewModel() {

    val playbackState: StateFlow<PlaybackState> = playbackController.playbackState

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
        playbackController.setPlaybackSpeed(1.0f)
        playbackController.setPlaybackPitch(1.0f)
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
}
