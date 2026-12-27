package com.simpleopen.music.audio

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.simpleopen.music.data.repository.QueueRepository
import com.simpleopen.music.domain.model.PlaybackState
import com.simpleopen.music.domain.model.RepeatMode
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Application-wide playback controller bridging UI ViewModels with [SimpleMusicPlaybackService]
 * over a Media3 [MediaController], managing queue persistence, sleep timer, A-B loop enforcement,
 * playback speed/pitch, and smooth 250ms position polling.
 */
@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val queueRepository: QueueRepository,
) {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private val sleepTimerManager = SleepTimerManager(mainScope)
    private val abLoopController = AbLoopController()

    private val connectMutex = Mutex()
    private val queueMutex = Mutex()
    private val queueTracks = mutableListOf<Track>()
    private var mediaController: MediaController? = null
    private var positionPollJob: Job? = null
    private var hasUserMutatedQueue: Boolean = false

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncStateFromPlayer()
            if (isPlaying) {
                startPositionPolling()
            } else {
                stopPositionPolling()
                persistCurrentPosition()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                sleepTimerManager.onTrackEnded()
            }
            syncStateFromPlayer()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            abLoopController.clear()
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            ) {
                val triggered = sleepTimerManager.onTrackEnded()
                if (triggered) {
                    mediaController?.pause()
                }
            }
            syncStateFromPlayer()
            persistCurrentPosition()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            syncStateFromPlayer()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            syncStateFromPlayer()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            syncStateFromPlayer()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            syncStateFromPlayer()
        }
    }

    init {
        observeSubControllers()
        observeQueueMetadataUpdates()
        initializeAndRestore()
    }

    private fun observeSubControllers() {
        mainScope.launch {
            sleepTimerManager.state.collectLatest { timerState ->
                _playbackState.update { it.copy(sleepTimer = timerState) }
            }
        }
        mainScope.launch {
            abLoopController.state.collectLatest { loopState ->
                _playbackState.update { it.copy(abLoop = loopState) }
            }
        }
    }

    private fun observeQueueMetadataUpdates() {
        mainScope.launch {
            queueRepository.observeQueue().collectLatest { dbTracks ->
                if (dbTracks.isEmpty()) return@collectLatest
                queueMutex.withLock {
                    if (queueTracks.isEmpty()) return@withLock
                    val byId = dbTracks.associateBy { it.id }
                    var changed = false
                    for (i in queueTracks.indices) {
                        val updated = byId[queueTracks[i].id]
                        if (updated != null && updated != queueTracks[i]) {
                            queueTracks[i] = updated
                            changed = true
                        }
                    }
                    if (changed) {
                        val snapshot = queueTracks.toList()
                        _playbackState.update { current ->
                            val activeTrack = snapshot.getOrNull(current.currentIndex)
                            current.copy(
                                queue = snapshot,
                                currentTrack = activeTrack,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun initializeAndRestore() {
        mainScope.launch {
            val restored = withContext(Dispatchers.IO) {
                runCatching { queueRepository.restoreQueue() }.getOrNull()
            }

            queueMutex.withLock {
                if (restored != null && restored.tracks.isNotEmpty() && !hasUserMutatedQueue) {
                    queueTracks.clear()
                    queueTracks.addAll(restored.tracks)
                    val activeTrack = restored.tracks.getOrNull(restored.currentIndex)
                    _playbackState.update {
                        it.copy(
                            currentTrack = activeTrack,
                            queue = restored.tracks,
                            currentIndex = restored.currentIndex,
                            positionMs = restored.positionMs,
                            durationMs = activeTrack?.durationMs ?: 0L,
                        )
                    }
                }

                val controller = awaitController() ?: return@launch

                if (controller.mediaItemCount == 0 &&
                    restored != null &&
                    restored.tracks.isNotEmpty() &&
                    !hasUserMutatedQueue
                ) {
                    val items = restored.tracks.map(TrackMediaItemMapper::toMediaItem)
                    controller.setMediaItems(items, restored.currentIndex, restored.positionMs)
                    controller.prepare()
                }

                syncStateFromPlayer()
                if (controller.isPlaying) {
                    startPositionPolling()
                }
            }
        }
    }

    private suspend fun awaitController(): MediaController? {
        mediaController?.let { if (it.isConnected) return it }
        return connectMutex.withLock {
            mediaController?.let { if (it.isConnected) return@withLock it }
            mediaController?.removeListener(playerListener)
            runCatching {
                val sessionToken = SessionToken(
                    context,
                    ComponentName(context, SimpleMusicPlaybackService::class.java),
                )
                val controller = MediaController.Builder(context, sessionToken)
                    .buildAsync()
                    .await()
                controller.addListener(playerListener)
                mediaController = controller
                controller
            }.getOrNull()
        }
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) {
            clearQueue()
            return
        }
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        hasUserMutatedQueue = true
        abLoopController.clear()

        mainScope.launch {
            queueMutex.withLock {
                queueTracks.clear()
                queueTracks.addAll(tracks)
                val snapshot = queueTracks.toList()
                val targetTrack = snapshot[safeIndex]

                _playbackState.update {
                    it.copy(
                        currentTrack = targetTrack,
                        queue = snapshot,
                        currentIndex = safeIndex,
                        positionMs = 0L,
                        durationMs = targetTrack.durationMs,
                    )
                }

                val controller = awaitController()
                if (controller != null) {
                    val items = snapshot.map(TrackMediaItemMapper::toMediaItem)
                    controller.setMediaItems(items, safeIndex, 0L)
                    controller.prepare()
                    controller.play()
                    syncStateFromPlayer()
                }

                persistQueue(snapshot, safeIndex, 0L)
            }
        }
    }

    fun playTrack(track: Track) {
        playTracks(listOf(track), startIndex = 0)
    }

    fun playNext(track: Track) {
        hasUserMutatedQueue = true
        mainScope.launch {
            queueMutex.withLock {
                if (queueTracks.isEmpty()) {
                    queueTracks.add(track)
                    val snapshot = queueTracks.toList()
                    _playbackState.update {
                        it.copy(
                            currentTrack = track,
                            queue = snapshot,
                            currentIndex = 0,
                            positionMs = 0L,
                            durationMs = track.durationMs,
                        )
                    }
                    val controller = awaitController()
                    if (controller != null) {
                        controller.setMediaItems(
                            listOf(TrackMediaItemMapper.toMediaItem(track)),
                            0,
                            0L,
                        )
                        controller.prepare()
                        controller.play()
                        syncStateFromPlayer()
                    }
                    persistQueue(snapshot, 0, 0L)
                    return@withLock
                }
                val controller = awaitController()
                val activeIndex = resolveCurrentIndex(controller)
                val insertIndex = (activeIndex + 1).coerceIn(0, queueTracks.size)

                queueTracks.add(insertIndex, track)
                controller?.addMediaItem(insertIndex, TrackMediaItemMapper.toMediaItem(track))

                val snapshot = queueTracks.toList()
                val updatedIndex = resolveCurrentIndex(controller)
                syncStateFromPlayer()
                persistQueue(snapshot, updatedIndex, controller?.currentPosition ?: 0L)
            }
        }
    }

    fun addToQueue(track: Track) {
        hasUserMutatedQueue = true
        mainScope.launch {
            queueMutex.withLock {
                val controller = awaitController()
                if (queueTracks.isEmpty()) {
                    queueTracks.add(track)
                    val snapshot = queueTracks.toList()
                    if (controller != null) {
                        controller.setMediaItems(
                            listOf(TrackMediaItemMapper.toMediaItem(track)),
                            0,
                            0L,
                        )
                        controller.prepare()
                    }
                    _playbackState.update {
                        it.copy(
                            currentTrack = track,
                            queue = snapshot,
                            currentIndex = 0,
                            positionMs = 0L,
                            durationMs = track.durationMs,
                        )
                    }
                    persistQueue(snapshot, 0, 0L)
                    return@withLock
                }

                queueTracks.add(track)
                controller?.addMediaItem(TrackMediaItemMapper.toMediaItem(track))

                val snapshot = queueTracks.toList()
                val currentIndex = resolveCurrentIndex(controller)
                syncStateFromPlayer()
                persistQueue(snapshot, currentIndex, controller?.currentPosition ?: 0L)
            }
        }
    }

    fun moveQueueItem(from: Int, to: Int) {
        hasUserMutatedQueue = true
        mainScope.launch {
            queueMutex.withLock {
                if (from !in queueTracks.indices || to !in queueTracks.indices || from == to) {
                    return@withLock
                }
                val moved = queueTracks.removeAt(from)
                queueTracks.add(to, moved)

                val controller = awaitController()
                if (controller != null &&
                    from < controller.mediaItemCount &&
                    to < controller.mediaItemCount
                ) {
                    controller.moveMediaItem(from, to)
                }

                val snapshot = queueTracks.toList()
                val currentIndex = resolveCurrentIndex(controller)
                syncStateFromPlayer()
                persistQueue(snapshot, currentIndex, controller?.currentPosition ?: 0L)
            }
        }
    }

    fun removeQueueItem(index: Int) {
        hasUserMutatedQueue = true
        mainScope.launch {
            queueMutex.withLock {
                if (index !in queueTracks.indices) return@withLock
                if (queueTracks.size == 1) {
                    clearQueueLocked()
                    return@withLock
                }
                val controller = awaitController()
                val wasCurrent = index == resolveCurrentIndex(controller)
                if (wasCurrent) {
                    abLoopController.clear()
                }

                queueTracks.removeAt(index)
                if (controller != null && index < controller.mediaItemCount) {
                    controller.removeMediaItem(index)
                }

                val snapshot = queueTracks.toList()
                val currentIndex = resolveCurrentIndex(controller)
                syncStateFromPlayer()
                persistQueue(snapshot, currentIndex, controller?.currentPosition ?: 0L)
            }
        }
    }

    fun clearQueue() {
        hasUserMutatedQueue = true
        mainScope.launch {
            queueMutex.withLock {
                clearQueueLocked()
            }
        }
    }

    private suspend fun clearQueueLocked() {
        abLoopController.clear()
        sleepTimerManager.cancel()
        stopPositionPolling()

        queueTracks.clear()
        val controller = awaitController()
        controller?.stop()
        controller?.clearMediaItems()

        _playbackState.update {
            it.copy(
                currentTrack = null,
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                positionMs = 0L,
                durationMs = 0L,
            )
        }

        withContext(Dispatchers.IO) {
            runCatching { queueRepository.clearQueue() }
        }
    }

    fun togglePlayPause() {
        mainScope.launch {
            queueMutex.withLock {
                val controller = awaitController() ?: return@withLock
                if (controller.isPlaying) {
                    controller.pause()
                    persistCurrentPosition()
                } else if (controller.mediaItemCount > 0) {
                    if (controller.playbackState == Player.STATE_ENDED) {
                        controller.seekTo(0L)
                    }
                    if (controller.playbackState == Player.STATE_IDLE) {
                        controller.prepare()
                    }
                    controller.play()
                } else if (queueTracks.isNotEmpty()) {
                    val state = _playbackState.value
                    val safeIndex = state.currentIndex.coerceIn(0, queueTracks.lastIndex)
                    val items = queueTracks.map(TrackMediaItemMapper::toMediaItem)
                    controller.setMediaItems(items, safeIndex, state.positionMs.coerceAtLeast(0L))
                    controller.prepare()
                    controller.play()
                }
                syncStateFromPlayer()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        _playbackState.update { it.copy(positionMs = safePos) }
        mainScope.launch {
            val controller = awaitController() ?: return@launch
            controller.seekTo(safePos)
            persistCurrentPosition()
        }
    }

    fun skipNext() {
        abLoopController.clear()
        mainScope.launch {
            val controller = awaitController() ?: return@launch
            if (controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem()
                syncStateFromPlayer()
            }
        }
    }

    fun skipPrevious() {
        mainScope.launch {
            val controller = awaitController() ?: return@launch
            if (controller.currentPosition <= SKIP_PREVIOUS_THRESHOLD_MS &&
                controller.hasPreviousMediaItem()
            ) {
                abLoopController.clear()
            }
            controller.seekToPrevious()
            syncStateFromPlayer()
        }
    }

    fun skipToQueueIndex(index: Int) {
        mainScope.launch {
            queueMutex.withLock {
                if (index !in queueTracks.indices) return@withLock
                abLoopController.clear()
                val controller = awaitController() ?: return@withLock
                if (index < controller.mediaItemCount) {
                    controller.seekToDefaultPosition(index)
                    if (controller.playbackState == Player.STATE_IDLE) {
                        controller.prepare()
                    }
                    controller.play()
                    syncStateFromPlayer()
                }
            }
        }
    }

    fun toggleShuffle() {
        mainScope.launch {
            val controller = awaitController() ?: return@launch
            controller.shuffleModeEnabled = !controller.shuffleModeEnabled
            syncStateFromPlayer()
        }
    }

    fun cycleRepeatMode() {
        mainScope.launch {
            val controller = awaitController() ?: return@launch
            val nextMode = when (mapRepeatMode(controller.repeatMode)) {
                RepeatMode.OFF -> Player.REPEAT_MODE_ALL
                RepeatMode.ALL -> Player.REPEAT_MODE_ONE
                RepeatMode.ONE -> Player.REPEAT_MODE_OFF
            }
            controller.repeatMode = nextMode
            syncStateFromPlayer()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clampedSpeed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        mainScope.launch {
            val controller = awaitController()
            val currentPitch = controller?.playbackParameters?.pitch
                ?: _playbackState.value.playbackPitch
            controller?.playbackParameters = PlaybackParameters(clampedSpeed, currentPitch)
            _playbackState.update { it.copy(playbackSpeed = clampedSpeed) }
        }
    }

    fun setPlaybackPitch(pitch: Float) {
        val clampedPitch = pitch.coerceIn(MIN_PITCH, MAX_PITCH)
        mainScope.launch {
            val controller = awaitController()
            val currentSpeed = controller?.playbackParameters?.speed
                ?: _playbackState.value.playbackSpeed
            controller?.playbackParameters = PlaybackParameters(currentSpeed, clampedPitch)
            _playbackState.update { it.copy(playbackPitch = clampedPitch) }
        }
    }

    fun resetSpeedAndPitch() {
        mainScope.launch {
            val controller = awaitController()
            controller?.playbackParameters = PlaybackParameters.DEFAULT
            _playbackState.update { it.copy(playbackSpeed = 1.0f, playbackPitch = 1.0f) }
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerManager.startMinutes(minutes) {
            onSleepTimerExpired()
        }
    }

    fun setSleepTimerEndOfTrack() {
        sleepTimerManager.startEndOfTrack {
            onSleepTimerExpired()
        }
    }

    fun cancelSleepTimer() {
        sleepTimerManager.cancel()
    }

    fun setLoopStart() {
        val currentPos = mediaController?.currentPosition?.coerceAtLeast(0L)
            ?: _playbackState.value.positionMs
        abLoopController.setPointA(currentPos)
    }

    fun setLoopEnd() {
        val currentPos = mediaController?.currentPosition?.coerceAtLeast(0L)
            ?: _playbackState.value.positionMs
        abLoopController.setPointB(currentPos)
    }

    fun clearAbLoop() {
        abLoopController.clear()
    }

    private fun onSleepTimerExpired() {
        mainScope.launch {
            mediaController?.pause()
            persistCurrentPosition()
            syncStateFromPlayer()
        }
    }

    private fun startPositionPolling() {
        if (positionPollJob?.isActive == true) return
        positionPollJob = mainScope.launch {
            var tickCount = 0
            while (isActive) {
                val controller = mediaController
                if (controller == null || !controller.isConnected) {
                    break
                }
                var position = controller.currentPosition.coerceAtLeast(0L)
                val seekBackTarget = abLoopController.checkSeekTarget(position)
                if (seekBackTarget != null) {
                    controller.seekTo(seekBackTarget)
                    position = seekBackTarget
                }

                val duration = resolveDurationMs(controller)
                _playbackState.update {
                    it.copy(
                        positionMs = position,
                        durationMs = duration,
                    )
                }

                tickCount++
                if (tickCount % PERSIST_EVERY_N_TICKS == 0) {
                    persistCurrentPosition()
                }
                delay(POSITION_POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopPositionPolling() {
        positionPollJob?.cancel()
        positionPollJob = null
    }

    private fun syncStateFromPlayer() {
        val controller = mediaController ?: return
        if (!controller.isConnected) return

        val snapshot = queueTracks.toList()
        val index = resolveCurrentIndex(controller)
        val currentTrack = snapshot.getOrNull(index)
        val duration = resolveDurationMs(controller, currentTrack)
        val position = controller.currentPosition.coerceAtLeast(0L)
        val params = controller.playbackParameters

        _playbackState.update { current ->
            current.copy(
                currentTrack = currentTrack,
                queue = snapshot,
                currentIndex = index,
                isPlaying = controller.isPlaying,
                positionMs = position,
                durationMs = duration,
                isShuffleEnabled = controller.shuffleModeEnabled,
                repeatMode = mapRepeatMode(controller.repeatMode),
                playbackSpeed = params.speed,
                playbackPitch = params.pitch,
                sleepTimer = sleepTimerManager.state.value,
                abLoop = abLoopController.state.value,
            )
        }
    }

    private fun resolveCurrentIndex(controller: MediaController?): Int {
        if (queueTracks.isEmpty()) return -1
        val rawIndex = controller?.currentMediaItemIndex ?: _playbackState.value.currentIndex
        return if (rawIndex in queueTracks.indices) rawIndex else 0
    }

    private fun resolveDurationMs(
        controller: MediaController,
        currentTrack: Track? = queueTracks.getOrNull(resolveCurrentIndex(controller)),
    ): Long {
        val playerDuration = controller.duration
        return if (playerDuration != C.TIME_UNSET && playerDuration > 0L) {
            playerDuration
        } else {
            currentTrack?.durationMs ?: 0L
        }
    }

    private fun mapRepeatMode(playerRepeatMode: Int): RepeatMode = when (playerRepeatMode) {
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }

    private val persistMutex = Mutex()

    private fun persistQueue(tracks: List<Track>, currentIndex: Int, positionMs: Long) {
        val snapshot = tracks.toList()
        mainScope.launch(Dispatchers.IO) {
            persistMutex.withLock {
                runCatching {
                    queueRepository.saveQueue(
                        tracks = snapshot,
                        currentIndex = currentIndex,
                        positionMs = positionMs.coerceAtLeast(0L),
                    )
                }
            }
        }
    }

    private fun persistCurrentPosition() {
        val controller = mediaController ?: return
        if (queueTracks.isEmpty()) return
        val index = resolveCurrentIndex(controller)
        val position = controller.currentPosition.coerceAtLeast(0L)
        mainScope.launch(Dispatchers.IO) {
            persistMutex.withLock {
                runCatching {
                    queueRepository.savePosition(index, position)
                }
            }
        }
    }

    companion object {
        private const val POSITION_POLL_INTERVAL_MS = 250L
        private const val PERSIST_EVERY_N_TICKS = 20 // ~5 seconds
        private const val SKIP_PREVIOUS_THRESHOLD_MS = 3_000L
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2.0f
        const val MIN_PITCH = 0.5f
        const val MAX_PITCH = 2.0f
    }
}
