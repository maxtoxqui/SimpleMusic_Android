package com.simpleopen.music.storage

import com.simpleopen.music.audio.StreamingQualityResolver
import com.simpleopen.music.domain.model.StreamingQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingQualityResolverTest {

    @Test
    fun `unmetered wifi uses wifiQuality defaulting to RAW lossless`() {
        val quality = StreamingQualityResolver.resolve(
            isMeteredOrCellular = false,
            wifiQuality = StreamingQuality.RAW,
            cellularQuality = StreamingQuality.OPUS_192,
        )

        assertEquals(StreamingQuality.RAW, quality)
        assertEquals("raw", quality.formatParam)
        assertNull(quality.maxBitRateKbps)
    }

    @Test
    fun `metered or cellular uses cellularQuality transcode setting`() {
        val opus192 = StreamingQualityResolver.resolve(
            isMeteredOrCellular = true,
            wifiQuality = StreamingQuality.RAW,
            cellularQuality = StreamingQuality.OPUS_192,
        )
        assertEquals(StreamingQuality.OPUS_192, opus192)
        assertEquals("opus", opus192.formatParam)
        assertEquals(192, opus192.maxBitRateKbps)

        val mp3High = StreamingQualityResolver.resolve(
            isMeteredOrCellular = true,
            wifiQuality = StreamingQuality.RAW,
            cellularQuality = StreamingQuality.MP3_320,
        )
        assertEquals(StreamingQuality.MP3_320, mp3High)
        assertEquals("mp3", mp3High.formatParam)
        assertEquals(320, mp3High.maxBitRateKbps)
    }

    @Test
    fun `user can opt into raw lossless on cellular or transcoded on wifi`() {
        assertEquals(
            StreamingQuality.RAW,
            StreamingQualityResolver.resolve(
                isMeteredOrCellular = true,
                wifiQuality = StreamingQuality.RAW,
                cellularQuality = StreamingQuality.RAW,
            ),
        )
        assertEquals(
            StreamingQuality.OPUS_320,
            StreamingQualityResolver.resolve(
                isMeteredOrCellular = false,
                wifiQuality = StreamingQuality.OPUS_320,
                cellularQuality = StreamingQuality.OPUS_128,
            ),
        )
    }

    @Test
    fun `local-first rule prefers localUri or localPath over remote streaming`() {
        assertTrue(
            StreamingQualityResolver.shouldPlayLocal(
                localUri = "content://media/external/audio/media/99",
                localPath = null,
            ),
        )
        assertTrue(
            StreamingQualityResolver.shouldPlayLocal(
                localUri = null,
                localPath = "/storage/emulated/0/Music/SimpleMusic/Artist/Album/01 - Song.flac",
            ),
        )
        assertFalse(
            StreamingQualityResolver.shouldPlayLocal(
                localUri = null,
                localPath = null,
            ),
        )
        assertFalse(
            StreamingQualityResolver.shouldPlayLocal(
                localUri = "   ",
                localPath = "",
            ),
        )
    }
}
