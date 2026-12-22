package com.simpleopen.music.domain.model

data class SleepTimerState(
    val isActive: Boolean = false,
    val remainingMs: Long = 0L,
    val stopAfterCurrentTrack: Boolean = false,
)

data class AbLoopState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val isEnabled: Boolean = false,
) {
    val isValid: Boolean
        get() = pointAMs != null && pointBMs != null && pointBMs > pointAMs
}

data class PlaybackState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val sleepTimer: SleepTimerState = SleepTimerState(),
    val abLoop: AbLoopState = AbLoopState(),
)
