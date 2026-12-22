package com.simpleopen.music.audio

import androidx.annotation.VisibleForTesting
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.tanh

/**
 * Media3 [BaseAudioProcessor] applying ReplayGain attenuation/amplification with a transparent
 * soft-knee peak limiter to prevent digital clipping above 0 dBFS (`1.0f`).
 *
 * Supports [C.ENCODING_PCM_FLOAT] natively and falls back to [C.ENCODING_PCM_16BIT].
 * Other encodings are bypassed without error.
 */
@UnstableApi
class ReplayGainAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var linearGain: Float = 1.0f

    @Volatile
    private var gainDbValue: Float = 0.0f

    /** Current active ReplayGain value in decibels (0f = passthrough). */
    val currentGainDb: Float
        get() = gainDbValue

    /** Current linear gain multiplier derived from [currentGainDb]. */
    val currentLinearGain: Float
        get() = linearGain

    /**
     * Updates the ReplayGain level in dB in a thread-safe manner (safe to call from the
     * main thread on track transitions while ExoPlayer's audio thread runs [queueInput]).
     *
     * Passing `null`, `0f`, or a non-finite value resets gain to unity passthrough (`1.0f`).
     */
    fun setGainDb(gainDb: Float?) {
        if (gainDb == null || !gainDb.isFinite() || gainDb == 0.0f) {
            gainDbValue = 0.0f
            linearGain = 1.0f
            return
        }
        val clampedDb = gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        gainDbValue = clampedDb
        linearGain = dbToLinear(clampedDb)
    }

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_FLOAT,
            C.ENCODING_PCM_16BIT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val gain = linearGain
        val outputBuffer = replaceOutputBuffer(remaining)

        // Fast bit-exact passthrough when gain is 0 dB (unity).
        if (gain == 1.0f) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_FLOAT -> processPcmFloat(inputBuffer, outputBuffer, gain)
            C.ENCODING_PCM_16BIT -> processPcm16Bit(inputBuffer, outputBuffer, gain)
            else -> outputBuffer.put(inputBuffer)
        }
        outputBuffer.flip()
    }

    private fun processPcmFloat(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        gain: Float
    ) {
        while (inputBuffer.remaining() >= FLOAT_BYTES) {
            val sample = inputBuffer.float
            val scaled = sample * gain
            outputBuffer.putFloat(softLimit(scaled))
        }
        // Preserve any trailing bytes defensively (should not happen for aligned PCM frames).
        if (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer)
        }
    }

    private fun processPcm16Bit(
        inputBuffer: ByteBuffer,
        outputBuffer: ByteBuffer,
        gain: Float
    ) {
        while (inputBuffer.remaining() >= SHORT_BYTES) {
            val rawSample = inputBuffer.short
            val normalized = if (rawSample >= 0) {
                rawSample / PCM_16_MAX_POS
            } else {
                rawSample / PCM_16_MAX_NEG
            }
            val limited = softLimit(normalized * gain)
            val scaledBack = if (limited >= 0.0f) {
                (limited * PCM_16_MAX_POS).roundToInt()
            } else {
                (limited * PCM_16_MAX_NEG).roundToInt()
            }.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outputBuffer.putShort(scaledBack.toShort())
        }
        if (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer)
        }
    }

    companion object {
        private const val FLOAT_BYTES = 4
        private const val SHORT_BYTES = 2
        private const val PCM_16_MAX_POS = 32767.0f
        private const val PCM_16_MAX_NEG = 32768.0f
        private const val MIN_GAIN_DB = -30.0f
        private const val MAX_GAIN_DB = 30.0f

        /** Knee threshold above which soft limiting smoothly compresses peaks toward 1.0f. */
        @VisibleForTesting
        internal const val LIMITER_THRESHOLD = 0.9f

        /** Converts decibels to a linear amplitude multiplier: `10^(dB / 20)`. */
        fun dbToLinear(db: Float): Float {
            if (!db.isFinite() || db == 0.0f) return 1.0f
            return 10.0.pow(db.toDouble() / 20.0).toFloat()
        }

        /**
         * Transparent C1-continuous soft-knee peak limiter.
         * Signals with `|x| <= LIMITER_THRESHOLD` pass untouched; signals above the threshold
         * are asymptotically compressed so output strictly stays within `[-1.0f, 1.0f]`.
         */
        fun softLimit(sample: Float): Float {
            if (!sample.isFinite()) return 0.0f
            val magnitude = abs(sample)
            if (magnitude <= LIMITER_THRESHOLD) return sample
            val headroom = 1.0f - LIMITER_THRESHOLD
            val excess = (magnitude - LIMITER_THRESHOLD) / headroom
            val limitedMagnitude = LIMITER_THRESHOLD + headroom * tanh(excess.toDouble()).toFloat()
            return (sign(sample) * limitedMagnitude).coerceIn(-1.0f, 1.0f)
        }
    }
}
