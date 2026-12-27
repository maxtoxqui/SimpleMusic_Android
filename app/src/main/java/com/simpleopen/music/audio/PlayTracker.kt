package com.simpleopen.music.audio

/**
 * Pure-Kotlin qualified play tracker implementing the `min(30s, 50% duration)` rule
 * (floored at 1s for ultra-short tracks) and continuous active listening duration tracking.
 */
class PlayTracker(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    data class QualifiedPlayEvent(
        val sessionId: Long,
        val trackId: Long,
        val playedAtEpochMs: Long,
        val durationPlayedMs: Long,
    )

    data class DurationUpdateEvent(
        val sessionId: Long,
        val durationPlayedMs: Long,
    )

    data class PlayTrackerStepResult(
        val qualifiedPlay: QualifiedPlayEvent? = null,
        val durationUpdate: DurationUpdateEvent? = null,
    )

    private var nextSessionId: Long = 1L
    private var activeSessionId: Long = 0L
    private var activeTrackId: Long? = null
    private var activeTrackDurationMs: Long = 0L
    private var accumulatedPlayedMs: Long = 0L
    private var hasRecorded: Boolean = false
    private var lastReportedDurationMs: Long = 0L
    private var isPlaying: Boolean = false
    private var lastTickMs: Long? = null

    val hasActiveSession: Boolean
        get() = activeTrackId != null

    fun onTrackChanged(
        trackId: Long?,
        durationMs: Long,
        isPlaying: Boolean,
        forceNewSession: Boolean = false,
    ): DurationUpdateEvent? {
        if (!forceNewSession && trackId != null && trackId == activeTrackId) {
            if (durationMs > 0L) {
                activeTrackDurationMs = durationMs
            }
            return null
        }

        val finalUpdate = flushActiveSessionUpdate()

        if (trackId == null) {
            activeTrackId = null
            activeSessionId = 0L
            activeTrackDurationMs = 0L
            accumulatedPlayedMs = 0L
            hasRecorded = false
            lastReportedDurationMs = 0L
            this.isPlaying = false
            lastTickMs = null
            return finalUpdate
        }

        activeSessionId = nextSessionId++
        activeTrackId = trackId
        activeTrackDurationMs = durationMs.coerceAtLeast(0L)
        accumulatedPlayedMs = 0L
        hasRecorded = false
        lastReportedDurationMs = 0L
        this.isPlaying = isPlaying
        lastTickMs = if (isPlaying) clockMs() else null
        return finalUpdate
    }

    fun updateTrackDuration(durationMs: Long) {
        if (durationMs > 0L) {
            activeTrackDurationMs = durationMs
        }
    }

    fun onPlayingChanged(isPlaying: Boolean): PlayTrackerStepResult {
        if (this.isPlaying == isPlaying) {
            return PlayTrackerStepResult()
        }
        val now = clockMs()
        if (!isPlaying) {
            accumulateUntil(now)
            this.isPlaying = false
            lastTickMs = null
            return evaluateCurrentState(now, emitDurationUpdate = true)
        } else {
            this.isPlaying = true
            lastTickMs = if (activeTrackId != null) now else null
            return PlayTrackerStepResult()
        }
    }

    fun onTick(currentDurationMs: Long = 0L): PlayTrackerStepResult {
        if (activeTrackId == null || !isPlaying) {
            return PlayTrackerStepResult()
        }
        if (currentDurationMs > 0L) {
            activeTrackDurationMs = currentDurationMs
        }
        val now = clockMs()
        accumulateUntil(now)
        return evaluateCurrentState(now, emitDurationUpdate = false)
    }

    fun onTrackEnded(): PlayTrackerStepResult {
        if (activeTrackId == null) {
            return PlayTrackerStepResult()
        }
        val now = clockMs()
        if (isPlaying) {
            accumulateUntil(now)
        }
        val step = evaluateCurrentState(now, emitDurationUpdate = true)
        activeTrackId = null
        activeSessionId = 0L
        activeTrackDurationMs = 0L
        accumulatedPlayedMs = 0L
        hasRecorded = false
        lastReportedDurationMs = 0L
        isPlaying = false
        lastTickMs = null
        return step
    }

    fun onStopped(): DurationUpdateEvent? {
        val update = flushActiveSessionUpdate()
        isPlaying = false
        lastTickMs = null
        return update
    }

    private fun flushActiveSessionUpdate(): DurationUpdateEvent? {
        if (activeTrackId == null) return null
        if (isPlaying) {
            accumulateUntil(clockMs())
        }
        val effective = effectiveDurationMs()
        return if (hasRecorded && effective > lastReportedDurationMs) {
            lastReportedDurationMs = effective
            DurationUpdateEvent(
                sessionId = activeSessionId,
                durationPlayedMs = effective,
            )
        } else {
            null
        }
    }

    private fun accumulateUntil(nowMs: Long) {
        val previous = lastTickMs
        if (previous != null) {
            val delta = (nowMs - previous).coerceIn(0L, MAX_TICK_DELTA_MS)
            accumulatedPlayedMs += delta
        }
        lastTickMs = nowMs
    }

    private fun evaluateCurrentState(
        nowMs: Long,
        emitDurationUpdate: Boolean,
    ): PlayTrackerStepResult {
        val trackId = activeTrackId ?: return PlayTrackerStepResult()
        val effective = effectiveDurationMs()
        val threshold = qualificationThresholdMs(activeTrackDurationMs)
        return if (!hasRecorded && accumulatedPlayedMs >= threshold) {
            hasRecorded = true
            lastReportedDurationMs = effective
            PlayTrackerStepResult(
                qualifiedPlay = QualifiedPlayEvent(
                    sessionId = activeSessionId,
                    trackId = trackId,
                    playedAtEpochMs = nowMs,
                    durationPlayedMs = effective,
                ),
            )
        } else if (emitDurationUpdate && hasRecorded && effective > lastReportedDurationMs) {
            lastReportedDurationMs = effective
            PlayTrackerStepResult(
                durationUpdate = DurationUpdateEvent(
                    sessionId = activeSessionId,
                    durationPlayedMs = effective,
                ),
            )
        } else {
            PlayTrackerStepResult()
        }
    }

    private fun effectiveDurationMs(): Long =
        if (activeTrackDurationMs > 0L) {
            accumulatedPlayedMs.coerceAtMost(activeTrackDurationMs)
        } else {
            accumulatedPlayedMs
        }

    companion object {
        const val MAX_THRESHOLD_MS = 30_000L
        const val MIN_THRESHOLD_MS = 1_000L
        const val MAX_TICK_DELTA_MS = 5_000L

        fun qualificationThresholdMs(trackDurationMs: Long): Long {
            if (trackDurationMs <= 0L) return MAX_THRESHOLD_MS
            return minOf(MAX_THRESHOLD_MS, trackDurationMs / 2L).coerceAtLeast(MIN_THRESHOLD_MS)
        }
    }
}
