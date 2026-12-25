package com.simpleopen.music.tageditor

import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.data.local.lyrics.EmbeddedLyricsExtractor
import com.simpleopen.music.data.local.scanner.FlacHeaderParser
import com.simpleopen.music.data.local.tageditor.AudioTagCodec
import com.simpleopen.music.data.local.tageditor.CoverArtUpdate
import com.simpleopen.music.data.local.tageditor.EmbeddedCoverArt
import com.simpleopen.music.data.local.tageditor.FieldUpdate
import com.simpleopen.music.data.local.tageditor.TagPatch
import com.simpleopen.music.data.remote.subsonic.UnifiedLibraryMerger
import com.simpleopen.music.domain.model.DownloadStatus
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class TagOverridePreservationTest {

    @Test
    fun flacRewrite_preservesStreamInfoReplayGainLyricsAndAudioFrames() {
        val fakeAudio = byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x11, 0x22, 0x33, 0x44, 0x55)
        val inputBytes = buildSyntheticFlac(
            sampleRateHz = 96_000,
            bitDepth = 24,
            comments = listOf(
                "TITLE" to "Old Title",
                "ARTIST" to "Old Artist",
                "REPLAYGAIN_TRACK_GAIN" to "-6.25 dB",
                "LYRICS" to "[00:01.00]Hello world",
            ),
            audioBytes = fakeAudio,
        )

        val patch = TagPatch(
            title = FieldUpdate.Set("New Title"),
            artist = FieldUpdate.Set("New Artist"),
            album = FieldUpdate.Set("Hi-Res Album"),
            year = FieldUpdate.Set(2025),
            genre = FieldUpdate.Set("Progressive"),
            coverArt = CoverArtUpdate.Replace(
                EmbeddedCoverArt(mimeType = "image/jpeg", bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02), width = 10, height = 10),
            ),
        )

        val output = ByteArrayOutputStream()
        assertTrue(AudioTagCodec.rewriteTags(ByteArrayInputStream(inputBytes), output, patch, "flac"))
        val resultBytes = output.toByteArray()

        val parsed = FlacHeaderParser.parse(ByteArrayInputStream(resultBytes))
        assertNotNull(parsed)
        assertEquals(96_000, parsed!!.sampleRateHz)
        assertEquals(24, parsed.bitDepth)
        assertEquals("New Title", parsed.title)
        assertEquals("New Artist", parsed.artist)
        assertEquals("Hi-Res Album", parsed.album)
        assertEquals(2025, parsed.year)
        assertEquals("Progressive", parsed.genre)
        assertEquals(-6.25f, parsed.replayGainTrackDb)

        val lyrics = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(resultBytes), "flac")
        assertEquals("[00:01.00]Hello world", lyrics)

        val audioTail = resultBytes.copyOfRange(resultBytes.size - fakeAudio.size, resultBytes.size)
        assertArrayEquals(fakeAudio, audioTail)
    }

    @Test
    fun mp3Rewrite_updatesId3v2FramesAndPreservesUsltAndMpegAudio() {
        val fakeMpeg = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64, 0x01, 0x02)
        val inputBytes = buildSyntheticId3v23Mp3(
            title = "Old MP3",
            lyrics = "[00:02.00]Keep my lyrics",
            audioBytes = fakeMpeg,
        )

        val patch = TagPatch(
            title = FieldUpdate.Set("Fresh MP3"),
            artist = FieldUpdate.Set("Synth Artist"),
            coverArt = CoverArtUpdate.Replace(
                EmbeddedCoverArt(mimeType = "image/jpeg", bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x09)),
            ),
        )
        val output = ByteArrayOutputStream()
        assertTrue(AudioTagCodec.rewriteTags(ByteArrayInputStream(inputBytes), output, patch, "mp3"))
        val resultBytes = output.toByteArray()

        assertEquals(4, resultBytes[3].toInt() and 0xFF) // ID3v2.4
        val lyrics = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(resultBytes), "mp3")
        assertEquals("[00:02.00]Keep my lyrics", lyrics)
        val audioTail = resultBytes.copyOfRange(resultBytes.size - fakeMpeg.size, resultBytes.size)
        assertArrayEquals(fakeMpeg, audioTail)
        val asText = String(resultBytes, StandardCharsets.UTF_8)
        assertTrue(asText.contains("Fresh MP3"))
        assertTrue(asText.contains("Synth Artist"))
    }

    @Test
    fun oggOpusRewrite_preservesOpusHeadLyricsValidCrcsAndAudio() {
        val inputBytes = buildSyntheticOggOpus(
            comments = listOf(
                "TITLE" to "Old Opus",
                "LYRICS" to "[00:03.00]Opus lyrics stay",
            ),
        )

        val patch = TagPatch(
            title = FieldUpdate.Set("New Opus"),
            genre = FieldUpdate.Set("Ambient"),
            coverArt = CoverArtUpdate.Replace(
                EmbeddedCoverArt(mimeType = "image/png", bytes = byteArrayOf(1, 2, 3, 4), width = 4, height = 4),
            ),
        )

        val output = ByteArrayOutputStream()
        assertTrue(AudioTagCodec.rewriteTags(ByteArrayInputStream(inputBytes), output, patch, "opus"))
        val resultBytes = output.toByteArray()

        // Verify every Ogg page has a valid CRC-32
        var offset = 0
        var pageCount = 0
        while (offset < resultBytes.size) {
            assertEquals('O', resultBytes[offset].toInt().toChar())
            val segCount = resultBytes[offset + 26].toInt() and 0xFF
            var bodyLen = 0
            for (i in 0 until segCount) {
                bodyLen += resultBytes[offset + 27 + i].toInt() and 0xFF
            }
            val totalLen = 27 + segCount + bodyLen
            val pageCopy = resultBytes.copyOfRange(offset, offset + totalLen)
            val storedCrc = readLeInt(pageCopy, 22)
            pageCopy[22] = 0; pageCopy[23] = 0; pageCopy[24] = 0; pageCopy[25] = 0
            assertEquals("Invalid Ogg CRC on page $pageCount", storedCrc, AudioTagCodec.computeOggCrc(pageCopy))
            offset += totalLen
            pageCount++
        }
        assertTrue(pageCount >= 3)

        val lyrics = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(resultBytes), "opus")
        assertEquals("[00:03.00]Opus lyrics stay", lyrics)
        val text = String(resultBytes, StandardCharsets.ISO_8859_1)
        assertTrue(text.contains("New Opus"))
        assertTrue(text.contains("METADATA_BLOCK_PICTURE="))
    }

    @Test
    fun mp4Rewrite_preservesLyricsAndShiftsStcoOffsetsWhenMoovPrecedesMdat() {
        val originalMdatPayload = byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())
        val inputBytes = buildSyntheticMp4(lyrics = "[00:04.00]MP4 lyrics", mdatPayload = originalMdatPayload)
        val oldStcoOffset = findBoxOffset(inputBytes, "mdat") + 8

        val patch = TagPatch(
            title = FieldUpdate.Set("A Much Longer Updated Track Title For Offset Shift"),
            artist = FieldUpdate.Set("MP4 Artist"),
        )
        val output = ByteArrayOutputStream()
        assertTrue(AudioTagCodec.rewriteTags(ByteArrayInputStream(inputBytes), output, patch, "m4a"))
        val resultBytes = output.toByteArray()

        val newMdatDataOffset = findBoxOffset(resultBytes, "mdat") + 8
        assertTrue("Expected mdat offset to grow after longer title", newMdatDataOffset > oldStcoOffset)

        val stcoPos = indexOfAscii(resultBytes, "stco")
        assertTrue(stcoPos > 0)
        val shiftedOffset = readBeInt(resultBytes, stcoPos + 12)
        assertEquals(newMdatDataOffset, shiftedOffset)

        val lyrics = EmbeddedLyricsExtractor.extract(ByteArrayInputStream(resultBytes), "m4a")
        assertEquals("[00:04.00]MP4 lyrics", lyrics)
    }

    @Test
    fun unifiedLibraryMerger_preservesLocalTagOverridesAndCustomArtworkAcrossSync() {
        val existing = TrackEntity(
            id = 42L,
            title = "Edited Title",
            normalizedTitle = "edited title",
            artistId = 1L,
            artistName = "Edited Artist",
            albumId = 2L,
            albumTitle = "Edited Album",
            albumArtist = "Edited Album Artist",
            trackNumber = 1,
            discNumber = 1,
            year = 2024,
            genre = "Custom Genre",
            durationMs = 200_000L,
            codec = "FLAC",
            bitDepth = 24,
            sampleRateHz = 96_000,
            bitrateKbps = null,
            replayGainTrackDb = -5f,
            replayGainAlbumDb = -6f,
            localUri = "content://media/42",
            localPath = "/music/42.flac",
            subsonicServerId = 7L,
            subsonicSongId = "song-42",
            downloadStatus = DownloadStatus.DOWNLOADED,
            isFavorite = true,
            hasLocalTagOverrides = true,
            dateAddedEpochMs = 1_000L,
            artworkUri = "file:///data/files/custom_artwork/track_42.jpg",
        )
        val incoming = existing.copy(
            title = "Server Title",
            artistName = "Server Artist",
            albumTitle = "Server Album",
            artworkUri = "https://server/cover/42",
            hasLocalTagOverrides = false,
            localUri = null,
            localPath = null,
            downloadStatus = DownloadStatus.NONE,
        )

        val result = UnifiedLibraryMerger.merge(
            serverId = 7L,
            existingTracks = listOf(existing),
            incomingSubsonicTracks = listOf(incoming),
        )
        val merged = result.upsertedServerTracks.single()
        assertEquals("Edited Title", merged.title)
        assertEquals("Edited Artist", merged.artistName)
        assertEquals("Edited Album", merged.albumTitle)
        assertEquals("Custom Genre", merged.genre)
        assertEquals("file:///data/files/custom_artwork/track_42.jpg", merged.artworkUri)
        assertTrue(merged.hasLocalTagOverrides)
        assertTrue(merged.isFavorite)
    }

    @Test
    fun isSupportedExtension_matchesSupportedAudioCodecsOnly() {
        assertTrue(AudioTagCodec.isSupportedExtension("flac"))
        assertTrue(AudioTagCodec.isSupportedExtension(".MP3"))
        assertTrue(AudioTagCodec.isSupportedExtension("opus"))
        assertTrue(AudioTagCodec.isSupportedExtension("m4a"))
        assertTrue(AudioTagCodec.isSupportedExtension("alac"))
        assertFalse(AudioTagCodec.isSupportedExtension("wav"))
        assertFalse(AudioTagCodec.isSupportedExtension("dsf"))
        assertFalse(AudioTagCodec.isSupportedExtension(null))
    }

    // --- Synthetic fixture builders ---

    private fun buildSyntheticFlac(
        sampleRateHz: Int,
        bitDepth: Int,
        comments: List<Pair<String, String>>,
        audioBytes: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(StandardCharsets.US_ASCII))

        // STREAMINFO (type 0, 34 bytes)
        val si = ByteArray(34)
        si[10] = ((sampleRateHz ushr 12) and 0xFF).toByte()
        si[11] = ((sampleRateHz ushr 4) and 0xFF).toByte()
        val bpsMinus1 = bitDepth - 1
        si[12] = (((sampleRateHz and 0x0F) shl 4) or (1 shl 1) or ((bpsMinus1 ushr 4) and 0x01)).toByte()
        si[13] = ((bpsMinus1 and 0x0F) shl 4).toByte()
        si[17] = 0x10 // small non-zero total samples
        out.write(0x00)
        out.write(0); out.write(0); out.write(34)
        out.write(si)

        // VORBIS_COMMENT (type 4, isLast = true)
        val vc = encodeVorbisComment("TestVendor", comments)
        out.write(0x84)
        out.write((vc.size ushr 16) and 0xFF)
        out.write((vc.size ushr 8) and 0xFF)
        out.write(vc.size and 0xFF)
        out.write(vc)
        out.write(audioBytes)
        return out.toByteArray()
    }

    private fun buildSyntheticId3v23Mp3(title: String, lyrics: String, audioBytes: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        // TIT2 (v2.3 big-endian size)
        val tBytes = byteArrayOf(0x03) + title.toByteArray(StandardCharsets.UTF_8)
        body.write("TIT2".toByteArray(StandardCharsets.ISO_8859_1))
        writeBeInt(body, tBytes.size)
        body.write(0); body.write(0)
        body.write(tBytes)

        // USLT
        val uBytes = byteArrayOf(0x03, 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), 0x00) +
            lyrics.toByteArray(StandardCharsets.UTF_8)
        body.write("USLT".toByteArray(StandardCharsets.ISO_8859_1))
        writeBeInt(body, uBytes.size)
        body.write(0); body.write(0)
        body.write(uBytes)

        val bodyArr = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
        writeSyncsafe(out, bodyArr.size)
        out.write(bodyArr)
        out.write(audioBytes)
        return out.toByteArray()
    }

    private fun buildSyntheticOggOpus(comments: List<Pair<String, String>>): ByteArray {
        val out = ByteArrayOutputStream()
        val headPacket = "OpusHead".toByteArray(StandardCharsets.US_ASCII) + ByteArray(11)
        out.write(encodeOggPage(headerType = 0x02, granule = 0L, serial = 77, seq = 0, body = headPacket))
        val commentPacket = "OpusTags".toByteArray(StandardCharsets.US_ASCII) + encodeVorbisComment("TestOpus", comments)
        out.write(encodeOggPage(headerType = 0x00, granule = 0L, serial = 77, seq = 1, body = commentPacket))
        val audioPacket = byteArrayOf(0x48, 0x01, 0x02, 0x03, 0x04)
        out.write(encodeOggPage(headerType = 0x04, granule = 960L, serial = 77, seq = 2, body = audioPacket))
        return out.toByteArray()
    }

    private fun buildSyntheticMp4(lyrics: String, mdatPayload: ByteArray): ByteArray {
        val ftyp = mp4Box("ftyp", "M4A ".toByteArray(StandardCharsets.ISO_8859_1) + ByteArray(4))
        val lyrData = mp4Box(
            "data",
            byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0) + lyrics.toByteArray(StandardCharsets.UTF_8),
        )
        val lyrAtom = mp4Box("\u00A9lyr", lyrData)
        val ilst = mp4Box("ilst", lyrAtom)
        val meta = mp4Box("meta", ByteArray(4) + ilst)
        val udta = mp4Box("udta", meta)

        fun buildMoov(sampleOffset: Int): ByteArray {
            val stcoPayload = ByteArrayOutputStream()
            stcoPayload.write(ByteArray(4)) // version/flags
            writeBeInt(stcoPayload, 1)
            writeBeInt(stcoPayload, sampleOffset)
            val stco = mp4Box("stco", stcoPayload.toByteArray())
            val stbl = mp4Box("stbl", stco)
            val minf = mp4Box("minf", stbl)
            val mdia = mp4Box("mdia", minf)
            val trak = mp4Box("trak", mdia)
            return mp4Box("moov", trak + udta)
        }

        val dummyMoov = buildMoov(0)
        val actualDataOffset = ftyp.size + dummyMoov.size + 8
        val moov = buildMoov(actualDataOffset)
        val mdat = mp4Box("mdat", mdatPayload)
        return ftyp + moov + mdat
    }

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(8 + payload.size)
        writeBeInt(out, 8 + payload.size)
        out.write(type.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    private fun encodeVorbisComment(vendor: String, comments: List<Pair<String, String>>): ByteArray {
        val out = ByteArrayOutputStream()
        val vb = vendor.toByteArray(StandardCharsets.UTF_8)
        writeLeInt(out, vb.size); out.write(vb)
        writeLeInt(out, comments.size)
        for ((k, v) in comments) {
            val b = "$k=$v".toByteArray(StandardCharsets.UTF_8)
            writeLeInt(out, b.size); out.write(b)
        }
        return out.toByteArray()
    }

    private fun encodeOggPage(headerType: Int, granule: Long, serial: Int, seq: Int, body: ByteArray): ByteArray {
        val segs = ByteArrayOutputStream()
        var rem = body.size
        while (rem >= 255) { segs.write(255); rem -= 255 }
        segs.write(rem)
        val segArr = segs.toByteArray()
        val raw = ByteArray(27 + segArr.size + body.size)
        raw[0] = 'O'.code.toByte(); raw[1] = 'g'.code.toByte(); raw[2] = 'g'.code.toByte(); raw[3] = 'S'.code.toByte()
        raw[5] = headerType.toByte()
        for (i in 0 until 8) raw[6 + i] = ((granule ushr (i * 8)) and 0xFFL).toByte()
        for (i in 0 until 4) raw[14 + i] = ((serial ushr (i * 8)) and 0xFF).toByte()
        for (i in 0 until 4) raw[18 + i] = ((seq ushr (i * 8)) and 0xFF).toByte()
        raw[26] = segArr.size.toByte()
        System.arraycopy(segArr, 0, raw, 27, segArr.size)
        System.arraycopy(body, 0, raw, 27 + segArr.size, body.size)
        val crc = AudioTagCodec.computeOggCrc(raw)
        for (i in 0 until 4) raw[22 + i] = ((crc ushr (i * 8)) and 0xFF).toByte()
        return raw
    }

    private fun findBoxOffset(data: ByteArray, type: String): Int {
        var offset = 0
        while (offset + 8 <= data.size) {
            val size = readBeInt(data, offset)
            val t = String(data, offset + 4, 4, StandardCharsets.ISO_8859_1)
            if (t == type) return offset
            offset += size
        }
        return -1
    }

    private fun indexOfAscii(data: ByteArray, target: String): Int {
        val tb = target.toByteArray(StandardCharsets.ISO_8859_1)
        for (i in 0..(data.size - tb.size)) {
            if (tb.indices.all { data[i + it] == tb[it] }) return i
        }
        return -1
    }

    private fun writeBeInt(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF); out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF); out.write(v and 0xFF)
    }

    private fun readBeInt(d: ByteArray, o: Int): Int =
        ((d[o].toInt() and 0xFF) shl 24) or ((d[o + 1].toInt() and 0xFF) shl 16) or
            ((d[o + 2].toInt() and 0xFF) shl 8) or (d[o + 3].toInt() and 0xFF)

    private fun writeLeInt(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF); out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF); out.write((v ushr 24) and 0xFF)
    }

    private fun readLeInt(d: ByteArray, o: Int): Int =
        (d[o].toInt() and 0xFF) or ((d[o + 1].toInt() and 0xFF) shl 8) or
            ((d[o + 2].toInt() and 0xFF) shl 16) or ((d[o + 3].toInt() and 0xFF) shl 24)

    private fun writeSyncsafe(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 21) and 0x7F); out.write((v ushr 14) and 0x7F)
        out.write((v ushr 7) and 0x7F); out.write(v and 0x7F)
    }
}
