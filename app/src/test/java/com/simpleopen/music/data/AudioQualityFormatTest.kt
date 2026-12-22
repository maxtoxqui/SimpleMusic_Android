package com.simpleopen.music.data

import com.simpleopen.music.domain.model.AudioQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioQualityFormatTest {

    @Test
    fun formatsHiResFlac() {
        val quality = AudioQuality(
            codec = "flac",
            bitDepth = 24,
            sampleRateHz = 96_000,
            bitrateKbps = 2850,
        )

        assertEquals("FLAC · 24-bit · 96 kHz", quality.formatBadge())
        assertTrue(quality.isLossless)
        assertTrue(quality.isHiRes)
    }

    @Test
    fun formatsCdQualityFlacWithDecimalSampleRate() {
        val quality = AudioQuality(
            codec = "FLAC",
            bitDepth = 16,
            sampleRateHz = 44_100,
            bitrateKbps = 920,
        )

        assertEquals("FLAC · 16-bit · 44.1 kHz", quality.formatBadge())
        assertTrue(quality.isLossless)
        assertFalse(quality.isHiRes)
    }

    @Test
    fun formatsHiResAlacAndSampleRateOnlyHiRes() {
        val alac = AudioQuality(
            codec = "ALAC",
            bitDepth = 24,
            sampleRateHz = 192_000,
            bitrateKbps = null,
        )
        assertEquals("ALAC · 24-bit · 192 kHz", alac.formatBadge())
        assertTrue(alac.isLossless)
        assertTrue(alac.isHiRes)

        val highSampleRate = AudioQuality(
            codec = "FLAC",
            bitDepth = 16,
            sampleRateHz = 88_200,
            bitrateKbps = null,
        )
        assertEquals("FLAC · 16-bit · 88.2 kHz", highSampleRate.formatBadge())
        assertTrue(highSampleRate.isHiRes)
    }

    @Test
    fun formatsLossyCodecsWithBitrateOrSampleRateFallback() {
        val mp3 = AudioQuality(
            codec = "mp3",
            bitDepth = null,
            sampleRateHz = 44_100,
            bitrateKbps = 320,
        )
        assertEquals("MP3 · 320 kbps", mp3.formatBadge())
        assertFalse(mp3.isLossless)
        assertFalse(mp3.isHiRes)

        val opus = AudioQuality(
            codec = "opus",
            bitDepth = null,
            sampleRateHz = 48_000,
            bitrateKbps = null,
        )
        assertEquals("OPUS · 48 kHz", opus.formatBadge())
        assertFalse(opus.isLossless)
        assertFalse(opus.isHiRes)
    }

    @Test
    fun handlesMissingMetadataCleanly() {
        val empty = AudioQuality(
            codec = null,
            bitDepth = null,
            sampleRateHz = null,
            bitrateKbps = null,
        )
        assertEquals("", empty.formatBadge())
        assertFalse(empty.isLossless)
        assertFalse(empty.isHiRes)
    }
}
