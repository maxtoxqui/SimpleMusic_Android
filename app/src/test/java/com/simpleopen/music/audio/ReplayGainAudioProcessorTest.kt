package com.simpleopen.music.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@UnstableApi
class ReplayGainAudioProcessorTest {

    @Test
    fun `dbToLinear converts standard dB values accurately`() {
        assertEquals(1.0f, ReplayGainAudioProcessor.dbToLinear(0.0f), 1e-5f)
        assertEquals(0.5011872f, ReplayGainAudioProcessor.dbToLinear(-6.0f), 1e-4f)
        assertEquals(1.9952623f, ReplayGainAudioProcessor.dbToLinear(6.0f), 1e-4f)
        assertEquals(0.1f, ReplayGainAudioProcessor.dbToLinear(-20.0f), 1e-4f)
        assertEquals(1.0f, ReplayGainAudioProcessor.dbToLinear(Float.NaN), 1e-5f)
    }

    @Test
    fun `zero dB passthrough leaves float PCM samples bit-exact`() {
        val processor = ReplayGainAudioProcessor()
        val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        assertEquals(format, processor.configure(format))
        processor.flush()
        processor.setGainDb(0.0f)

        val samples = floatArrayOf(-0.98f, -0.5f, 0.0f, 0.25f, 0.99f, 1.0f)
        val input = floatBufferOf(*samples)
        processor.queueInput(input)
        val output = processor.output

        assertEquals(samples.size * 4, output.remaining())
        for (expected in samples) {
            assertEquals(expected, output.float, 0.0f)
        }
    }

    @Test
    fun `negative dB gain attenuates float PCM samples accurately`() {
        val processor = ReplayGainAudioProcessor()
        val format = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_FLOAT)
        processor.configure(format)
        processor.flush()
        processor.setGainDb(-6.0f)

        val expectedGain = ReplayGainAudioProcessor.dbToLinear(-6.0f)
        val samples = floatArrayOf(-0.8f, -0.2f, 0.0f, 0.4f, 0.8f)
        processor.queueInput(floatBufferOf(*samples))
        val output = processor.output

        for (sample in samples) {
            assertEquals(sample * expectedGain, output.float, 1e-4f)
        }
    }

    @Test
    fun `positive gain with soft peak limiter prevents clipping above 1_0f`() {
        val processor = ReplayGainAudioProcessor()
        val format = AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_FLOAT)
        processor.configure(format)
        processor.flush()
        processor.setGainDb(12.0f) // ~3.98x gain

        val samples = floatArrayOf(-0.95f, -0.5f, 0.0f, 0.5f, 0.95f)
        processor.queueInput(floatBufferOf(*samples))
        val output = processor.output

        val results = FloatArray(samples.size) { output.float }
        for (value in results) {
            assertTrue("Expected |value| <= 1.0f but was $value", abs(value) <= 1.0f)
        }
        // Preserve polarity and ensure strong signals were compressed above threshold
        assertTrue(results[0] < -ReplayGainAudioProcessor.LIMITER_THRESHOLD)
        assertTrue(results[4] > ReplayGainAudioProcessor.LIMITER_THRESHOLD)
        assertEquals(0.0f, results[2], 1e-6f)
    }

    @Test
    fun `pcm 16-bit fallback applies gain and prevents clipping`() {
        val processor = ReplayGainAudioProcessor()
        val format = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)
        assertEquals(format, processor.configure(format))
        processor.flush()
        processor.setGainDb(-6.0f)

        val samples = shortArrayOf(-16_384, 0, 16_384)
        val input = shortBufferOf(*samples)
        processor.queueInput(input)
        val output = processor.output

        val expectedGain = ReplayGainAudioProcessor.dbToLinear(-6.0f)
        assertEquals(-16_384f * expectedGain, output.short.toFloat(), 2.0f)
        assertEquals(0, output.short.toInt())
        assertEquals(16_384f * expectedGain, output.short.toFloat(), 2.0f)

        // Now push +12 dB and confirm no wrap-around or overflow
        processor.setGainDb(12.0f)
        val loudInput = shortBufferOf(Short.MIN_VALUE, Short.MAX_VALUE)
        processor.queueInput(loudInput)
        val loudOutput = processor.output
        assertTrue(loudOutput.short < -28_000)
        assertTrue(loudOutput.short > 28_000)
    }

    @Test
    fun `unsupported encoding bypasses cleanly without throwing`() {
        val processor = ReplayGainAudioProcessor()
        val unsupported = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_24BIT)
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(unsupported))
        assertFalse(processor.isActive)
    }

    @Test
    fun `null gain resets to unity passthrough`() {
        val processor = ReplayGainAudioProcessor()
        processor.setGainDb(-9.5f)
        assertEquals(-9.5f, processor.currentGainDb, 1e-5f)

        processor.setGainDb(null)
        assertEquals(0.0f, processor.currentGainDb, 1e-5f)
        assertEquals(1.0f, processor.currentLinearGain, 1e-5f)
    }

    private fun floatBufferOf(vararg values: Float): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder())
        values.forEach { buf.putFloat(it) }
        buf.flip()
        return buf
    }

    private fun shortBufferOf(vararg values: Short): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(values.size * 2).order(ByteOrder.nativeOrder())
        values.forEach { buf.putShort(it) }
        buf.flip()
        return buf
    }
}
