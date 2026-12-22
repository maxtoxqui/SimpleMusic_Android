package com.simpleopen.music.audio

import com.simpleopen.music.domain.model.AbLoopState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Manages A-B loop bounds and determines when playback should seek back to point A.
 */
class AbLoopController {

    private val _state = MutableStateFlow(AbLoopState())
    val state: StateFlow<AbLoopState> = _state.asStateFlow()

    /**
     * Sets loop start point A (clamped to `>= 0`).
     * If an existing point B is strictly after the new point A, the loop remains valid and enabled;
     * otherwise point B is cleared and the loop waits for a valid point B.
     */
    fun setPointA(positionMs: Long) {
        val safeA = positionMs.coerceAtLeast(0L)
        _state.update { current ->
            val existingB = current.pointBMs
            if (existingB != null && existingB > safeA) {
                AbLoopState(
                    pointAMs = safeA,
                    pointBMs = existingB,
                    isEnabled = true,
                )
            } else {
                AbLoopState(
                    pointAMs = safeA,
                    pointBMs = null,
                    isEnabled = false,
                )
            }
        }
    }

    /**
     * Sets loop end point B. Only succeeds when point A is already set and `positionMs > pointAMs`.
     *
     * @return `true` if point B was accepted and the loop is now active; `false` otherwise.
     */
    fun setPointB(positionMs: Long): Boolean {
        val safeB = positionMs.coerceAtLeast(0L)
        var accepted = false
        _state.update { current ->
            val pointA = current.pointAMs
            if (pointA != null && safeB > pointA) {
                accepted = true
                AbLoopState(
                    pointAMs = pointA,
                    pointBMs = safeB,
                    isEnabled = true,
                )
            } else {
                current
            }
        }
        return accepted
    }

    /** Enables or disables an already-valid A-B loop without discarding points A and B. */
    fun setEnabled(enabled: Boolean) {
        _state.update { current ->
            if (enabled && !current.isValid) {
                current
            } else {
                current.copy(isEnabled = enabled)
            }
        }
    }

    /** Clears both A and B markers and disables looping. */
    fun clear() {
        _state.value = AbLoopState()
    }

    /**
     * Checks whether [currentPositionMs] has reached or passed point B while the loop is active.
     *
     * @return point A in milliseconds if playback should seek back, or `null` if no seek is needed.
     */
    fun checkSeekTarget(currentPositionMs: Long): Long? {
        val current = _state.value
        if (!current.isEnabled || !current.isValid) return null
        val pointA = current.pointAMs ?: return null
        val pointB = current.pointBMs ?: return null
        return if (currentPositionMs >= pointB) pointA else null
    }
}
