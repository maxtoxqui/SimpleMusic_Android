package com.simpleopen.music.lyrics

import com.simpleopen.music.data.local.lyrics.EmbeddedLyricsExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class EmbeddedLyricsExtractorTest {

    @Test
    fun extract_flacVorbisComment_prefersSyncedLyricsTag() {
        val flacBytes = buildFlacWithVorbisComments(
            listOf(
                "TITLE=Track",
                "UNSYNCEDLYRICS=Plain text only",
                "LYRICS=[00:01.00]Synced line one\n[00:04.00]Synced line two",
            ),
        )

        val extracted = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(flacBytes), "flac")
        assertEquals("[00:01.00]Synced line one\n[00:04.00]Synced line two", extracted)
    }

    @Test
    fun extract_id3v23_usltFrameUtf8() {
        val lyricsText = "Line one\nLine two"
        val usltPayload = ByteArrayOutputStream().apply {
            write(3) // UTF-8
            write("eng".toByteArray(StandardCharsets.ISO_8859_1))
            write(0) // Empty descriptor terminator
            write(lyricsText.toByteArray(StandardCharsets.UTF_8))
        }.toByteArray()

        val id3 = buildId3v2(
            majorVersion = 3,
            frames = listOf("USLT" to usltPayload),
        )
        val extracted = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(id3), "mp3")
        assertEquals(lyricsText, extracted)
    }

    @Test
    fun extract_id3v24_syltPreferredOverUslt() {
        val usltPayload = ByteArrayOutputStream().apply {
            write(3) // UTF-8
            write("eng".toByteArray(StandardCharsets.ISO_8859_1))
            write(0)
            write("Plain lyrics".toByteArray(StandardCharsets.UTF_8))
        }.toByteArray()

        val syltPayload = ByteArrayOutputStream().apply {
            write(3) // UTF-8
            write("eng".toByteArray(StandardCharsets.ISO_8859_1))
            write(2) // Milliseconds timestamp format
            write(1) // Content type: lyrics
            write(0) // Empty descriptor terminator
            write("First line".toByteArray(StandardCharsets.UTF_8))
            write(0)
            write(bigEndianInt(1_500))
            write("Second line".toByteArray(StandardCharsets.UTF_8))
            write(0)
            write(bigEndianInt(4_250))
        }.toByteArray()

        val id3 = buildId3v2(
            majorVersion = 4,
            frames = listOf("USLT" to usltPayload, "SYLT" to syltPayload),
        )
        val extracted = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(id3), "mp3")
        assertEquals("[00:01.50]First line\n[00:04.25]Second line", extracted)
    }

    @Test
    fun extract_oggOpusTags_readsLyricsComment() {
        val commentPayload = buildVorbisCommentPayload(
            vendor = "libopus",
            comments = listOf("LYRICS=[00:02.00]Opus synced"),
        )
        val packet = "OpusTags".toByteArray(StandardCharsets.US_ASCII) + commentPayload
        val oggBytes = buildSinglePacketOggPage(packet)

        val extracted = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(oggBytes), "opus")
        assertEquals("[00:02.00]Opus synced", extracted)
    }

    @Test
    fun extract_mp4MoovUdtaMetaIlstLyrics() {
        val lyrics = "[00:03.00]MP4 lyric line"
        val dataBox = buildMp4Box(
            "data",
            bigEndianInt(1) + bigEndianInt(0) + lyrics.toByteArray(StandardCharsets.UTF_8),
        )
        val lyrBox = buildMp4Box("\u00A9lyr", dataBox)
        val ilstBox = buildMp4Box("ilst", lyrBox)
        val metaBox = buildMp4Box("meta", ByteArray(4) + ilstBox)
        val udtaBox = buildMp4Box("udta", metaBox)
        val moovBox = buildMp4Box("moov", udtaBox)
        val ftypBox = buildMp4Box("ftyp", "M4A ".toByteArray(StandardCharsets.ISO_8859_1) + ByteArray(8))

        val extracted = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(ftypBox + moovBox), "m4a")
        assertEquals(lyrics, extracted)
    }

    @Test
    fun extract_mp4MultipleUdtaBoxes_searchesSubsequentSiblings() {
        val lyrics = "[00:05.00]Second udta lyrics"
        val emptyUdta = buildMp4Box("udta", buildMp4Box("free", ByteArray(4)))
        val dataBox = buildMp4Box(
            "data",
            bigEndianInt(1) + bigEndianInt(0) + lyrics.toByteArray(StandardCharsets.UTF_8),
        )
        val lyrBox = buildMp4Box("\u00A9lyr", dataBox)
        val ilstBox = buildMp4Box("ilst", lyrBox)
        val metaBox = buildMp4Box("meta", ByteArray(4) + ilstBox)
        val secondUdta = buildMp4Box("udta", metaBox)
        val moovBox = buildMp4Box("moov", emptyUdta + secondUdta)
        val ftypBox = buildMp4Box("ftyp", "M4A ".toByteArray(StandardCharsets.ISO_8859_1) + ByteArray(8))

        val extracted = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(ftypBox + moovBox), "m4a")
        assertEquals(lyrics, extracted)
    }

    @Test
    fun extract_truncatedOrInvalidStreamReturnsNullSafely() {
        assertNull(EmbeddedLyricsExtractor.extract(ByteArrayInputStream(ByteArray(0)), "flac"))
        assertNull(EmbeddedLyricsExtractor.extract(ByteArrayInputStream("fLaC\u0084\u0000\u0000\u0020".toByteArray(StandardCharsets.ISO_8859_1)), "flac"))
    }

    @Test
    fun decodeLyricsBytes_handlesUtf8AndUtf16Boms() {
        val text = "Canción con acento"
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(StandardCharsets.UTF_8)
        val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(StandardCharsets.UTF_16LE)
        val utf16BeBom = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(StandardCharsets.UTF_16BE)

        assertEquals(text, EmbeddedLyricsExtractor.decodeLyricsBytes(utf8Bom))
        assertEquals(text, EmbeddedLyricsExtractor.decodeLyricsBytes(utf16LeBom))
        assertEquals(text, EmbeddedLyricsExtractor.decodeLyricsBytes(utf16BeBom))
        assertTrue(EmbeddedLyricsExtractor.decodeLyricsBytes(ByteArray(0)).isEmpty())
    }

    private fun buildFlacWithVorbisComments(comments: List<String>): ByteArray {
        val payload = buildVorbisCommentPayload("SimpleMusic", comments)
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(StandardCharsets.US_ASCII))
        // Last block flag (0x80) | VORBIS_COMMENT type (4) = 0x84
        out.write(0x84)
        out.write((payload.size ushr 16) and 0xFF)
        out.write((payload.size ushr 8) and 0xFF)
        out.write(payload.size and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }

    private fun buildVorbisCommentPayload(vendor: String, comments: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        val vendorBytes = vendor.toByteArray(StandardCharsets.UTF_8)
        out.write(littleEndianInt(vendorBytes.size))
        out.write(vendorBytes)
        out.write(littleEndianInt(comments.size))
        for (comment in comments) {
            val bytes = comment.toByteArray(StandardCharsets.UTF_8)
            out.write(littleEndianInt(bytes.size))
            out.write(bytes)
        }
        return out.toByteArray()
    }

    private fun buildId3v2(majorVersion: Int, frames: List<Pair<String, ByteArray>>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((id, payload) in frames) {
            body.write(id.toByteArray(StandardCharsets.ISO_8859_1))
            if (majorVersion == 4) {
                body.write(syncsafeInt(payload.size))
            } else {
                body.write(bigEndianInt(payload.size))
            }
            body.write(byteArrayOf(0, 0)) // flags
            body.write(payload)
        }
        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
        out.write(majorVersion)
        out.write(0) // minor version
        out.write(0) // flags
        out.write(syncsafeInt(bodyBytes.size))
        out.write(bodyBytes)
        return out.toByteArray()
    }

    private fun buildSinglePacketOggPage(packet: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("OggS".toByteArray(StandardCharsets.US_ASCII))
        out.write(0) // version
        out.write(0) // header type
        out.write(ByteArray(8)) // granule pos
        out.write(ByteArray(4)) // serial
        out.write(ByteArray(4)) // seq
        out.write(ByteArray(4)) // crc
        val segCount = (packet.size / 255) + 1
        out.write(segCount)
        var remaining = packet.size
        while (remaining >= 255) {
            out.write(255)
            remaining -= 255
        }
        out.write(remaining)
        out.write(packet)
        return out.toByteArray()
    }

    private fun buildMp4Box(type: String, payload: ByteArray): ByteArray {
        val totalSize = 8 + payload.size
        val out = ByteArrayOutputStream()
        out.write(bigEndianInt(totalSize))
        out.write(type.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    private fun littleEndianInt(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 24) and 0xFF).toByte(),
    )

    private fun bigEndianInt(value: Int): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    private fun syncsafeInt(value: Int): ByteArray = byteArrayOf(
        ((value ushr 21) and 0x7F).toByte(),
        ((value ushr 14) and 0x7F).toByte(),
        ((value ushr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte(),
    )
}
