package com.simpleopen.music.audio

import com.simpleopen.music.domain.model.SleepTimerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manages sleep timer modes:
 * - Countdown timer (preset or custom duration in milliseconds/minutes)
 * - "End of current track" mode triggered on track transition/completion
 *
 * Exposes live [state] via [StateFlow] and invokes the registered expiration callback when the
 * timer elapses.
 */
class SleepTimerManager(
    private val scope: CoroutineScope,
    private val tickIntervalMs: Long = DEFAULT_TICK_INTERVAL_MS,
) {
    private val lock = Any()
    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var countdownJob: Job? = null
    private var onExpireCallback: (() -> Unit)? = null
    private var generation: Long = 0L

    /** Starts a countdown timer for [minutes] minutes. Non-positive values cancel any active timer. */
    fun startMinutes(minutes: Int, onExpired: () -> Unit) {
        if (minutes <= 0) {
            cancel()
            return
        }
        startCountdown(minutes * MILLIS_PER_MINUTE, onExpired)
    }

    /** Starts a countdown timer for [durationMs] milliseconds. Non-positive values cancel any active timer. */
    fun startCountdown(durationMs: Long, onExpired: () -> Unit) {
        if (durationMs <= 0L) {
            cancel()
            return
        }
        val safeTick = tickIntervalMs.coerceAtLeast(1L)
        synchronized(lock) {
            countdownJob?.cancel()
            val token = ++generation
            onExpireCallback = onExpired
            _state.value = SleepTimerState(
                isActive = true,
                remainingMs = durationMs,
                stopAfterCurrentTrack = false,
            )
            countdownJob = scope.launch {
                var remaining = durationMs
                while (remaining > 0L) {
                    val step = minOf(safeTick, remaining)
                    delay(step)
                    remaining -= step
                    if (remaining > 0L) {
                        synchronized(lock) {
                            if (generation != token) return@launch
                            _state.value = SleepTimerState(
                                isActive = true,
                                remainingMs = remaining,
                                stopAfterCurrentTrack = false,
                            )
                        }
                    }
                }
                val callback = synchronized(lock) {
                    if (generation != token) return@launch
                    val cb = onExpireCallback
                    onExpireCallback = null
                    countdownJob = null
                    _state.value = SleepTimerState()
                    cb
                }
                callback?.invoke()
            }
        }
    }

    /** Enables "Stop after current track" mode until [onTrackEnded] is called or [cancel] is invoked. */
    fun startEndOfTrack(onExpired: () -> Unit) {
        synchronized(lock) {
            countdownJob?.cancel()
            countdownJob = null
            generation++
            onExpireCallback = onExpired
            _state.value = SleepTimerState(
                isActive = true,
                remainingMs = 0L,
                stopAfterCurrentTrack = true,
            )
        }
    }

    /**
     * Notifies the manager that the currently playing track finished or auto-transitioned.
     *
     * @return `true` if "End of current track" sleep mode was active and triggered its callback.
     */
    fun onTrackEnded(): Boolean {
        val callback = synchronized(lock) {
            val current = _state.value
            if (!current.isActive || !current.stopAfterCurrentTrack) {
                return false
            }
            val cb = onExpireCallback
            onExpireCallback = null
            countdownJob?.cancel()
            countdownJob = null
            generation++
            _state.value = SleepTimerState()
            cb
        }
        callback?.invoke()
        return true
    }

    /** Cancels any running countdown or end-of-track sleep timer. */
    fun cancel() {
        synchronized(lock) {
            countdownJob?.cancel()
            countdownJob = null
            generation++
            onExpireCallback = null
            _state.value = SleepTimerState()
        }
    }

    companion object {
        const val DEFAULT_TICK_INTERVAL_MS = 1_000L
        private const val MILLIS_PER_MINUTE = 60_000L
    }
}
