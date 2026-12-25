package com.simpleopen.music.audio

import androidx.media3.common.Player
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-Kotlin smart crossfade policy and equal-power envelope calculator.
 * Preserves true gapless playback for sequential album listening while enabling smooth
 * volume ramps (0–12s) for mixes, playlists, and shuffled queues.
 */
object CrossfadeController {

    private const val HALF_PI = PI / 2.0

    fun shouldApplyCrossfade(
        crossfadeSeconds: Int,
        currentAlbumId: Long?,
        nextAlbumId: Long?,
        currentDurationMs: Long,
        nextDurationMs: Long,
        isShuffleEnabled: Boolean,
        repeatMode: Int,
    ): Boolean {
        if (crossfadeSeconds <= 0) return false
        if (repeatMode == Player.REPEAT_MODE_ONE) return false
        if (nextAlbumId == null) return false

        val fadeMs = crossfadeSeconds * 1_000L
        if (currentDurationMs > 0L && currentDurationMs < fadeMs * 2L) return false
        if (nextDurationMs > 0L && nextDurationMs < fadeMs * 2L) return false

        // Preserve gapless album playback for sequential tracks from the same album.
        if (!isShuffleEnabled &&
            currentAlbumId != null &&
            currentAlbumId > 0L &&
            currentAlbumId == nextAlbumId
        ) {
            return false
        }

        return true
    }

    /**
     * Equal-power overlap gains `(outgoing, incoming)` for normalized `progress` in `0f..1f`.
     * Satisfies `outgoing^2 + incoming^2 == 1.0`.
     */
    fun computeOverlapGains(progress: Float): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f).toDouble()
        val angle = p * HALF_PI
        val outgoing = cos(angle).toFloat().coerceIn(0f, 1f)
        val incoming = sin(angle).toFloat().coerceIn(0f, 1f)
        return outgoing to incoming
    }

    /**
     * Outgoing track volume gain as `remainingMs` counts down to 0 over `fadeDurationMs`.
     */
    fun computeOutgoingGain(remainingMs: Long, fadeDurationMs: Long): Float {
        if (fadeDurationMs <= 0L) return 1f
        if (remainingMs >= fadeDurationMs) return 1f
        if (remainingMs <= 0L) return 0f
        val progress = 1f - (remainingMs.toFloat() / fadeDurationMs.toFloat())
        return computeOverlapGains(progress).first
    }

    /**
     * Incoming track volume gain as `elapsedMs` advances from 0 to `fadeDurationMs`.
     */
    fun computeIncomingGain(elapsedMs: Long, fadeDurationMs: Long): Float {
        if (fadeDurationMs <= 0L) return 1f
        if (elapsedMs >= fadeDurationMs) return 1f
        if (elapsedMs <= 0L) return 0f
        val progress = elapsedMs.toFloat() / fadeDurationMs.toFloat()
        return computeOverlapGains(progress).second
    }

    fun effectivePlayerVolume(
        envelopeGain: Float,
        isDucked: Boolean,
        duckVolume: Float = 0.2f,
    ): Float {
        val clamped = envelopeGain.coerceIn(0f, 1f)
        return if (isDucked) minOf(clamped, duckVolume) else clamped
    }
}
