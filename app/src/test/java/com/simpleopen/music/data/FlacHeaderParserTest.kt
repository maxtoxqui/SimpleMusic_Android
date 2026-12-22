package com.simpleopen.music.data

import com.simpleopen.music.data.local.scanner.FlacHeaderParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class FlacHeaderParserTest {

    @Test
    fun parse_hiResFlacWithVorbisComments_extractsExactAudioAndReplayGain() {
        val sampleRate = 96_000
        val channels = 2
        val bitDepth = 24
        val totalSamples = 96_000L * 245L // 245 seconds = 245,000 ms

        val bytes = buildSyntheticFlac(
            sampleRateHz = sampleRate,
            channels = channels,
            bitDepth = bitDepth,
            totalSamples = totalSamples,
            comments = listOf(
                "TITLE=Echoes in Hi-Res",
                "ARTIST=Test Artist",
                "ALBUM=Audiophile Sessions",
                "ALBUMARTIST=Various Masters",
                "GENRE=Progressive Rock",
                "DATE=2024-09-15",
                "TRACKNUMBER=04/12",
                "DISCNUMBER=2/2",
                "REPLAYGAIN_TRACK_GAIN=-7.24 dB",
                "REPLAYGAIN_ALBUM_GAIN=-6.50 dB",
            ),
        )

        val meta = FlacHeaderParser.parse(ByteArrayInputStream(bytes))
        assertNotNull(meta)
        meta!!
        assertEquals(96_000, meta.sampleRateHz)
        assertEquals(24, meta.bitDepth)
        assertEquals(2, meta.channels)
        assertEquals(totalSamples, meta.totalSamples)
        assertEquals(245_000L, meta.durationMs)
        assertEquals(-7.24f, meta.replayGainTrackDb!!, 0.001f)
        assertEquals(-6.50f, meta.replayGainAlbumDb!!, 0.001f)
        assertEquals("Various Masters", meta.albumArtist)
        assertEquals("Progressive Rock", meta.genre)
        assertEquals(2024, meta.year)
        assertEquals(4, meta.trackNumber)
        assertEquals(2, meta.discNumber)
        assertEquals("Echoes in Hi-Res", meta.title)
        assertEquals("Test Artist", meta.artist)
        assertEquals("Audiophile Sessions", meta.album)
    }

    @Test
    fun parse_cdQualityWithPaddingAndPositiveGain_skipsUnknownBlocks() {
        val bytes = buildSyntheticFlac(
            sampleRateHz = 44_100,
            channels = 2,
            bitDepth = 16,
            totalSamples = 44_100L * 180L,
            includePaddingBeforeComments = true,
            comments = listOf(
                "replaygain_track_gain=+1.75 dB",
                "YEAR=1998",
                "TRACK=7",
            ),
        )

        val meta = FlacHeaderParser.parse(ByteArrayInputStream(bytes))
        assertNotNull(meta)
        meta!!
        assertEquals(44_100, meta.sampleRateHz)
        assertEquals(16, meta.bitDepth)
        assertEquals(2, meta.channels)
        assertEquals(180_000L, meta.durationMs)
        assertEquals(1.75f, meta.replayGainTrackDb!!, 0.001f)
        assertNull(meta.replayGainAlbumDb)
        assertEquals(1998, meta.year)
        assertEquals(7, meta.trackNumber)
    }

    @Test
    fun parse_flacPrependedWithId3v2Header_parsesCleanly() {
        val flacBytes = buildSyntheticFlac(
            sampleRateHz = 192_000,
            channels = 2,
            bitDepth = 24,
            totalSamples = 192_000L * 60L,
            comments = listOf("REPLAYGAIN_TRACK_GAIN=-3.5 dB"),
        )
        val out = ByteArrayOutputStream()
        // ID3v2.3 header with 16-byte dummy payload (syncsafe size = 16)
        out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 16))
        out.write(ByteArray(16))
        out.write(flacBytes)

        val meta = FlacHeaderParser.parse(ByteArrayInputStream(out.toByteArray()))
        assertNotNull(meta)
        meta!!
        assertEquals(192_000, meta.sampleRateHz)
        assertEquals(24, meta.bitDepth)
        assertEquals(-3.5f, meta.replayGainTrackDb!!, 0.001f)
    }

    @Test
    fun parse_invalidOrTruncatedStream_returnsNullSafely() {
        assertNull(FlacHeaderParser.parse(ByteArrayInputStream(ByteArray(0))))
        assertNull(FlacHeaderParser.parse(ByteArrayInputStream("NOT_FLAC_DATA".toByteArray())))
        assertNull(FlacHeaderParser.parse(ByteArrayInputStream("fLaC".toByteArray())))
    }

    @Test
    fun parse_oversizedId3v2Header_returnsNullWithoutExcessiveSkip() {
        // Syncsafe size = 0x0FFFFFFF (~268 MiB) exceeds MAX_ID3V2_SKIP_BYTES
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
            3, 0, 0,
            0x7F, 0x7F, 0x7F, 0x7F,
        )
        assertNull(FlacHeaderParser.parse(ByteArrayInputStream(header)))
    }

    @Test
    fun parse_stopsAfterStreamInfoAndVorbisComment_beforeTrailingPictureBlock() {
        val baseFlac = buildSyntheticFlac(
            sampleRateHz = 48_000,
            channels = 2,
            bitDepth = 24,
            totalSamples = 48_000L * 120L,
            comments = listOf("TITLE=Early Exit Test", "REPLAYGAIN_TRACK_GAIN=-4.2 dB"),
            vorbisIsLastBlock = false,
        )
        // Append a huge claimed PICTURE block (type 6, 4 MiB) with NO payload bytes;
        // if the parser stopped early after STREAMINFO + VORBIS_COMMENT, it won't read it.
        val out = ByteArrayOutputStream()
        out.write(baseFlac)
        writeBlockHeader(out, isLast = true, blockType = 6, length = 4 * 1024 * 1024)

        val meta = FlacHeaderParser.parse(ByteArrayInputStream(out.toByteArray()))
        assertNotNull(meta)
        meta!!
        assertEquals(48_000, meta.sampleRateHz)
        assertEquals(24, meta.bitDepth)
        assertEquals("Early Exit Test", meta.title)
        assertEquals(-4.2f, meta.replayGainTrackDb!!, 0.001f)
    }

    private fun buildSyntheticFlac(
        sampleRateHz: Int,
        channels: Int,
        bitDepth: Int,
        totalSamples: Long,
        comments: List<String>,
        includePaddingBeforeComments: Boolean = false,
        vorbisIsLastBlock: Boolean = true,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        // Magic
        out.write("fLaC".toByteArray(StandardCharsets.US_ASCII))

        // STREAMINFO block (type = 0, length = 34)
        val hasMoreBlocks = comments.isNotEmpty() || includePaddingBeforeComments
        writeBlockHeader(out, isLast = !hasMoreBlocks, blockType = 0, length = 34)
        val streamInfo = ByteArray(34)
        // Min/max block size (4096)
        streamInfo[0] = 0x10
        streamInfo[2] = 0x10
        // Bytes 10..17 packed: 20-bit sampleRate | 3-bit (channels-1) | 5-bit (bitDepth-1) | 36-bit totalSamples
        val chMinus1 = (channels - 1) and 0x07
        val bpsMinus1 = (bitDepth - 1) and 0x1F
        streamInfo[10] = ((sampleRateHz ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((sampleRateHz ushr 4) and 0xFF).toByte()
        streamInfo[12] = (((sampleRateHz and 0x0F) shl 4) or (chMinus1 shl 1) or ((bpsMinus1 ushr 4) and 0x01)).toByte()
        streamInfo[13] = (((bpsMinus1 and 0x0F) shl 4) or ((totalSamples ushr 32).toInt() and 0x0F)).toByte()
        streamInfo[14] = ((totalSamples ushr 24) and 0xFFL).toByte()
        streamInfo[15] = ((totalSamples ushr 16) and 0xFFL).toByte()
        streamInfo[16] = ((totalSamples ushr 8) and 0xFFL).toByte()
        streamInfo[17] = (totalSamples and 0xFFL).toByte()
        out.write(streamInfo)

        if (includePaddingBeforeComments) {
            writeBlockHeader(out, isLast = comments.isEmpty(), blockType = 1, length = 64)
            out.write(ByteArray(64))
        }

        if (comments.isNotEmpty()) {
            val vorbisPayload = ByteArrayOutputStream()
            val vendor = "reference libFLAC 1.4.3".toByteArray(StandardCharsets.UTF_8)
            writeLittleEndianInt(vorbisPayload, vendor.size)
            vorbisPayload.write(vendor)
            writeLittleEndianInt(vorbisPayload, comments.size)
            for (comment in comments) {
                val commentBytes = comment.toByteArray(StandardCharsets.UTF_8)
                writeLittleEndianInt(vorbisPayload, commentBytes.size)
                vorbisPayload.write(commentBytes)
            }
            val payloadBytes = vorbisPayload.toByteArray()
            writeBlockHeader(out, isLast = vorbisIsLastBlock, blockType = 4, length = payloadBytes.size)
            out.write(payloadBytes)
        }

        return out.toByteArray()
    }

    private fun writeBlockHeader(
        out: ByteArrayOutputStream,
        isLast: Boolean,
        blockType: Int,
        length: Int,
    ) {
        val firstByte = (if (isLast) 0x80 else 0x00) or (blockType and 0x7F)
        out.write(firstByte)
        out.write((length ushr 16) and 0xFF)
        out.write((length ushr 8) and 0xFF)
        out.write(length and 0xFF)
    }

    private fun writeLittleEndianInt(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }
}
