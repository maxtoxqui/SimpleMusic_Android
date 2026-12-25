package com.simpleopen.music.audio

import android.media.AudioFormat
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossfadeEnvelopeTest {

    @Test
    fun overlapGains_maintainEqualPowerPropertyAndBounds() {
        for (step in 0..10) {
            val p = step / 10f
            val (outGain, inGain) = CrossfadeController.computeOverlapGains(p)
            val power = outGain * outGain + inGain * inGain
            assertEquals("Expected equal power at p=$p", 1.0f, power, 0.001f)
            assertTrue(outGain in 0f..1f)
            assertTrue(inGain in 0f..1f)
        }
        assertEquals(1f, CrossfadeController.computeOutgoingGain(10_000L, 4_000L), 0.001f)
        assertEquals(0f, CrossfadeController.computeOutgoingGain(0L, 4_000L), 0.001f)
        assertEquals(0f, CrossfadeController.computeIncomingGain(0L, 4_000L), 0.001f)
        assertEquals(1f, CrossfadeController.computeIncomingGain(4_000L, 4_000L), 0.001f)
        assertEquals(0.2f, CrossfadeController.effectivePlayerVolume(0.8f, isDucked = true), 0.001f)
        assertEquals(0.1f, CrossfadeController.effectivePlayerVolume(0.1f, isDucked = true), 0.001f)
    }

    @Test
    fun shouldApplyCrossfade_preservesGaplessAlbumsAndRespectsGuards() {
        // Disabled (0s)
        assertFalse(CrossfadeController.shouldApplyCrossfade(0, 1L, 2L, 200_000L, 200_000L, false, Player.REPEAT_MODE_OFF))
        // Repeat One
        assertFalse(CrossfadeController.shouldApplyCrossfade(6, 1L, 2L, 200_000L, 200_000L, false, Player.REPEAT_MODE_ONE))
        // Sequential same album -> gapless preserved!
        assertFalse(CrossfadeController.shouldApplyCrossfade(6, 42L, 42L, 200_000L, 200_000L, false, Player.REPEAT_MODE_OFF))
        // Shuffled same album -> crossfade applies
        assertTrue(CrossfadeController.shouldApplyCrossfade(6, 42L, 42L, 200_000L, 200_000L, true, Player.REPEAT_MODE_OFF))
        // Different albums (mix/playlist) -> crossfade applies
        assertTrue(CrossfadeController.shouldApplyCrossfade(6, 1L, 2L, 200_000L, 200_000L, false, Player.REPEAT_MODE_OFF))
        // Track too short (< 2 * crossfadeMs) -> skipped
        assertFalse(CrossfadeController.shouldApplyCrossfade(6, 1L, 2L, 10_000L, 200_000L, false, Player.REPEAT_MODE_OFF))
        // No next track -> skipped
        assertFalse(CrossfadeController.shouldApplyCrossfade(6, 1L, null, 200_000L, 0L, false, Player.REPEAT_MODE_OFF))
    }

    @Test
    fun usbMixerFormatSelector_prefersExactBitPerfectSampleRateAndBitDepth() {
        val candidates = listOf(
            MixerFormatCandidate(48_000, AudioFormat.ENCODING_PCM_16BIT, bitPerfect = false),
            MixerFormatCandidate(44_100, AudioFormat.ENCODING_PCM_16BIT, bitPerfect = true),
            MixerFormatCandidate(96_000, AudioFormat.ENCODING_PCM_24BIT_PACKED, bitPerfect = true),
            MixerFormatCandidate(96_000, AudioFormat.ENCODING_PCM_16BIT, bitPerfect = true),
        )
        assertEquals(2, UsbLosslessOffloadHelper.selectBestMixerFormatIndex(candidates, 96_000, 24))
        assertEquals(1, UsbLosslessOffloadHelper.selectBestMixerFormatIndex(candidates, 44_100, 16))
        // Unknown target rate picks highest bit-perfect rate (96 kHz / 24-bit)
        assertEquals(2, UsbLosslessOffloadHelper.selectBestMixerFormatIndex(candidates, 192_000, 24))
        // No bit-perfect candidates -> -1
        assertEquals(-1, UsbLosslessOffloadHelper.selectBestMixerFormatIndex(listOf(candidates.first()), 48_000, 16))
    }
}
