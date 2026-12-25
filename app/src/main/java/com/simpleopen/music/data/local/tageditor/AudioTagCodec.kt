package com.simpleopen.music.data.local.tageditor

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

data class EditableAudioTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
)

data class EmbeddedCoverArt(
    val mimeType: String,
    val bytes: ByteArray,
    val width: Int = 0,
    val height: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EmbeddedCoverArt) return false
        return mimeType == other.mimeType &&
            bytes.contentEquals(other.bytes) &&
            width == other.width &&
            height == other.height
    }

    override fun hashCode(): Int {
        var result = mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + width
        result = 31 * result + height
        return result
    }
}

sealed interface FieldUpdate<out T> {
    data object Unchanged : FieldUpdate<Nothing>
    data class Set<T>(val value: T) : FieldUpdate<T>
}

sealed interface CoverArtUpdate {
    data object Unchanged : CoverArtUpdate
    data class Replace(val art: EmbeddedCoverArt) : CoverArtUpdate
    data object Remove : CoverArtUpdate
}

data class TagPatch(
    val title: FieldUpdate<String?> = FieldUpdate.Unchanged,
    val artist: FieldUpdate<String?> = FieldUpdate.Unchanged,
    val album: FieldUpdate<String?> = FieldUpdate.Unchanged,
    val albumArtist: FieldUpdate<String?> = FieldUpdate.Unchanged,
    val trackNumber: FieldUpdate<Int?> = FieldUpdate.Unchanged,
    val discNumber: FieldUpdate<Int?> = FieldUpdate.Unchanged,
    val year: FieldUpdate<Int?> = FieldUpdate.Unchanged,
    val genre: FieldUpdate<String?> = FieldUpdate.Unchanged,
    val coverArt: CoverArtUpdate = CoverArtUpdate.Unchanged,
) {
    fun hasAnyChange(): Boolean =
        title is FieldUpdate.Set ||
            artist is FieldUpdate.Set ||
            album is FieldUpdate.Set ||
            albumArtist is FieldUpdate.Set ||
            trackNumber is FieldUpdate.Set ||
            discNumber is FieldUpdate.Set ||
            year is FieldUpdate.Set ||
            genre is FieldUpdate.Set ||
            coverArt !is CoverArtUpdate.Unchanged
}

/**
 * Pure-Kotlin, bounds-checked streaming metadata writer supporting:
 * - FLAC (`VORBIS_COMMENT` + `PICTURE` type 3 + 4 KiB `PADDING`, preserving `STREAMINFO`,
 *   `SEEKTABLE`, `APPLICATION`, `CUESHEET`, `REPLAYGAIN_*`, `LYRICS`, and audio frames)
 * - MP3 / ID3v2.3 & v2.4 (rewrites to UTF-8 ID3v2.4 frames + `APIC` type 3 + 1 KiB padding,
 *   preserving `USLT`, `SYLT`, `TXXX`, `COMM`, and MPEG audio frames)
 * - Ogg Vorbis & Ogg Opus (rewrites comment packet + Base64 `METADATA_BLOCK_PICTURE`,
 *   re-segments pages with standard Ogg CRC-32 `0x04C11DB7`, and updates audio page sequences)
 * - MP4 / M4A / ALAC ISO BMFF (updates `moov/udta/meta/ilst`, preserves `©lyr` and unknown atoms,
 *   and shifts `stco`/`co64` chunk offsets when `moov` precedes `mdat`)
 */
object AudioTagCodec {

    private const val MAX_METADATA_BYTES = 24 * 1024 * 1024
    private const val MAX_ID3_BYTES = 24 * 1024 * 1024
    private const val MAX_MOOV_BYTES = 32 * 1024 * 1024
    private const val MAX_METADATA_BLOCKS = 128
    private const val MAX_OGG_HEADER_PAGES = 128
    private const val FLAC_PADDING_BYTES = 4096
    private const val ID3_PADDING_BYTES = 1024

    private const val FLAC_BLOCK_PADDING = 1
    private const val FLAC_BLOCK_VORBIS_COMMENT = 4
    private const val FLAC_BLOCK_PICTURE = 6
    private const val FLAC_BLOCK_INVALID = 127
    private const val PICTURE_TYPE_FRONT_COVER = 3

    private val OGG_CRC_TABLE: IntArray = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) {
            r = if ((r and Int.MIN_VALUE) != 0) {
                (r shl 1) xor 0x04C11DB7
            } else {
                r shl 1
            }
        }
        r
    }

    private val SUPPORTED_EXTENSIONS = setOf("flac", "mp3", "ogg", "oga", "opus", "m4a", "mp4", "alac", "aac")

    fun isSupportedExtension(extension: String?): Boolean {
        val ext = extension?.trim()?.lowercase(Locale.US)?.removePrefix(".") ?: return false
        return ext in SUPPORTED_EXTENSIONS
    }

    fun rewriteTags(
        input: InputStream,
        output: OutputStream,
        patch: TagPatch,
        hintExtension: String? = null,
    ): Boolean {
        return try {
            val buffered = if (input.markSupported()) input else BufferedInputStream(input, 32 * 1024)
            buffered.mark(32)
            val header = ByteArray(12)
            val read = readUpTo(buffered, header)
            buffered.reset()
            if (read < 4) return false

            val ext = hintExtension?.trim()?.lowercase(Locale.US)?.removePrefix(".")
            when {
                isFlacMagic(header, read) -> rewriteFlac(buffered, output, patch, hasPrependedId3 = false)
                isOggMagic(header, read) -> rewriteOgg(buffered, output, patch)
                isId3Magic(header, read) -> {
                    // Distinguish ID3v2-prepended FLAC from MP3.
                    if (ext == "flac") {
                        rewriteFlac(buffered, output, patch, hasPrependedId3 = true)
                    } else {
                        rewriteMp3(buffered, output, patch)
                    }
                }
                isMp4Header(header, read) || ext in setOf("m4a", "mp4", "alac", "aac") ->
                    rewriteMp4(buffered, output, patch)
                ext == "mp3" -> rewriteMp3(buffered, output, patch)
                ext == "flac" -> rewriteFlac(buffered, output, patch, hasPrependedId3 = false)
                ext == "ogg" || ext == "oga" || ext == "opus" -> rewriteOgg(buffered, output, patch)
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    // -------------------------------------------------------------------------
    // FLAC
    // -------------------------------------------------------------------------

    private data class FlacBlock(val type: Int, val data: ByteArray)

    private fun rewriteFlac(
        input: InputStream,
        output: OutputStream,
        patch: TagPatch,
        hasPrependedId3: Boolean,
    ): Boolean {
        var prependedId3 = ByteArray(0)
        if (hasPrependedId3) {
            val id3Header = readExact(input, 10) ?: return false
            if (!isId3Magic(id3Header, 10)) return false
            val tagSize = readSyncsafeInt(id3Header, 6)
            if (tagSize < 0 || tagSize > MAX_ID3_BYTES) return false
            val hasFooter = (id3Header[5].toInt() and 0x10) != 0
            val id3Rest = readExact(input, tagSize + if (hasFooter) 10 else 0) ?: return false
            prependedId3 = ByteArray(id3Header.size + id3Rest.size)
            System.arraycopy(id3Header, 0, prependedId3, 0, id3Header.size)
            System.arraycopy(id3Rest, 0, prependedId3, id3Header.size, id3Rest.size)
        }

        val magic = readExact(input, 4) ?: return false
        if (!isFlacMagic(magic, 4)) return false

        val keptBlocks = mutableListOf<FlacBlock>()
        var vendor = "SimpleMusic"
        val comments = mutableListOf<Pair<String, String>>()
        val pictureBlocks = mutableListOf<ByteArray>()

        var isLast = false
        var blockCount = 0
        while (!isLast && blockCount < MAX_METADATA_BLOCKS) {
            blockCount++
            val header = readExact(input, 4) ?: return false
            val b0 = header[0].toInt() and 0xFF
            isLast = (b0 and 0x80) != 0
            val blockType = b0 and 0x7F
            if (blockType == FLAC_BLOCK_INVALID) return false
            val blockLength = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
            if (blockLength < 0 || blockLength > MAX_METADATA_BYTES) return false

            when (blockType) {
                FLAC_BLOCK_PADDING -> {
                    if (!skipFully(input, blockLength.toLong())) return false
                }
                FLAC_BLOCK_VORBIS_COMMENT -> {
                    val data = readExact(input, blockLength) ?: return false
                    val parsed = parseVorbisCommentBlock(data, offsetStart = 0)
                    vendor = parsed.first.ifEmpty { vendor }
                    comments.clear()
                    comments.addAll(parsed.second)
                }
                FLAC_BLOCK_PICTURE -> {
                    val data = readExact(input, blockLength) ?: return false
                    pictureBlocks += data
                }
                else -> {
                    val data = readExact(input, blockLength) ?: return false
                    keptBlocks += FlacBlock(blockType, data)
                }
            }
        }
        if (!isLast) return false

        val updatedComments = applyVorbisPatch(comments, patch)
        val updatedVorbisBytes = encodeVorbisCommentBlock(vendor, updatedComments)

        val updatedPictures = when (val cover = patch.coverArt) {
            CoverArtUpdate.Unchanged -> pictureBlocks
            CoverArtUpdate.Remove -> pictureBlocks.filterNot { readPictureType(it) == PICTURE_TYPE_FRONT_COVER }
            is CoverArtUpdate.Replace -> {
                val others = pictureBlocks.filterNot { readPictureType(it) == PICTURE_TYPE_FRONT_COVER }
                others + encodeFlacPictureBlock(cover.art)
            }
        }

        val outBlocks = buildList {
            // STREAMINFO must remain the first metadata block.
            val streamInfo = keptBlocks.filter { it.type == 0 }
            val otherBlocks = keptBlocks.filter { it.type != 0 }
            addAll(streamInfo)
            addAll(otherBlocks)
            add(FlacBlock(FLAC_BLOCK_VORBIS_COMMENT, updatedVorbisBytes))
            updatedPictures.forEach { add(FlacBlock(FLAC_BLOCK_PICTURE, it)) }
            add(FlacBlock(FLAC_BLOCK_PADDING, ByteArray(FLAC_PADDING_BYTES)))
        }

        if (outBlocks.isEmpty() || outBlocks.first().type != 0) return false
        if (outBlocks.any { it.data.size > 0xFFFFFF }) return false

        if (prependedId3.isNotEmpty()) output.write(prependedId3)
        output.write(magic)
        outBlocks.forEachIndexed { idx, block ->
            val lastFlag = if (idx == outBlocks.lastIndex) 0x80 else 0x00
            val len = block.data.size
            output.write(lastFlag or (block.type and 0x7F))
            output.write((len ushr 16) and 0xFF)
            output.write((len ushr 8) and 0xFF)
            output.write(len and 0xFF)
            output.write(block.data)
        }
        copyStream(input, output)
        return true
    }

    // -------------------------------------------------------------------------
    // MP3 / ID3v2
    // -------------------------------------------------------------------------

    private data class Id3Frame(val id: String, val flags0: Int, val flags1: Int, val data: ByteArray)

    private fun rewriteMp3(input: InputStream, output: OutputStream, patch: TagPatch): Boolean {
        val buffered = if (input.markSupported()) input else BufferedInputStream(input, 16 * 1024)
        buffered.mark(16)
        val probe = ByteArray(10)
        val read = readUpTo(buffered, probe)
        buffered.reset()

        val keptFrames = mutableListOf<Id3Frame>()
        if (read >= 10 && isId3Magic(probe, 10)) {
            val header = readExact(buffered, 10) ?: return false
            val major = header[3].toInt() and 0xFF
            val flags = header[5].toInt() and 0xFF
            val tagSize = readSyncsafeInt(header, 6)
            if (tagSize < 0 || tagSize > MAX_ID3_BYTES) return false
            val rawBody = readExact(buffered, tagSize) ?: return false
            if ((flags and 0x10) != 0) {
                skipFully(buffered, 10L)
            }
            if (major == 3 || major == 4) {
                val body = if ((flags and 0x80) != 0) removeUnsynchronization(rawBody) else rawBody
                var offset = 0
                if ((flags and 0x40) != 0 && offset + 4 <= body.size) {
                    val extSize = if (major == 4) readSyncsafeInt(body, offset) else readBigEndianInt(body, offset) + 4
                    if (extSize >= 0 && offset.toLong() + extSize <= body.size.toLong()) {
                        offset += extSize
                    }
                }
                while (offset + 10 <= body.size) {
                    if (body[offset] == 0.toByte() && body[offset + 1] == 0.toByte()) break
                    val frameId = String(body, offset, 4, StandardCharsets.ISO_8859_1)
                    val frameSize = if (major == 4) readSyncsafeInt(body, offset + 4) else readBigEndianInt(body, offset + 4)
                    val f0 = body[offset + 8].toInt() and 0xFF
                    val f1 = body[offset + 9].toInt() and 0xFF
                    offset += 10
                    if (frameSize <= 0 || offset.toLong() + frameSize > body.size.toLong()) break
                    val rawFrame = body.copyOfRange(offset, offset + frameSize)
                    offset += frameSize
                    val frameData = if (major == 4 && (f1 and 0x02) != 0) removeUnsynchronization(rawFrame) else rawFrame
                    val cleanF1 = if (major == 4) (f1 and 0x02.inv()) else 0
                    val cleanF0 = if (major == 4) f0 else 0
                    if (!shouldDropId3Frame(frameId, frameData, patch)) {
                        keptFrames += Id3Frame(frameId, cleanF0, cleanF1, frameData)
                    }
                }
            }
        }

        val updatedFrames = ArrayList(keptFrames)
        addId3TextIfSet(updatedFrames, "TIT2", patch.title)
        addId3TextIfSet(updatedFrames, "TPE1", patch.artist)
        addId3TextIfSet(updatedFrames, "TALB", patch.album)
        addId3TextIfSet(updatedFrames, "TPE2", patch.albumArtist)
        addId3IntIfSet(updatedFrames, "TRCK", patch.trackNumber)
        addId3IntIfSet(updatedFrames, "TPOS", patch.discNumber)
        addId3IntIfSet(updatedFrames, "TDRC", patch.year)
        addId3TextIfSet(updatedFrames, "TCON", patch.genre)
        if (patch.coverArt is CoverArtUpdate.Replace) {
            updatedFrames += Id3Frame("APIC", 0, 0, encodeId3ApicFrame(patch.coverArt.art))
        }

        val bodyOut = ByteArrayOutputStream()
        for (frame in updatedFrames) {
            if (frame.id.length != 4) continue
            bodyOut.write(frame.id.toByteArray(StandardCharsets.ISO_8859_1))
            writeSyncsafeInt(bodyOut, frame.data.size)
            bodyOut.write(frame.flags0)
            bodyOut.write(frame.flags1)
            bodyOut.write(frame.data)
        }
        bodyOut.write(ByteArray(ID3_PADDING_BYTES))
        val tagBody = bodyOut.toByteArray()

        output.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0))
        writeSyncsafeInt(output, tagBody.size)
        output.write(tagBody)
        copyStream(buffered, output)
        return true
    }

    private fun shouldDropId3Frame(frameId: String, data: ByteArray, patch: TagPatch): Boolean = when (frameId) {
        "TIT2" -> patch.title is FieldUpdate.Set
        "TPE1" -> patch.artist is FieldUpdate.Set
        "TALB" -> patch.album is FieldUpdate.Set
        "TPE2" -> patch.albumArtist is FieldUpdate.Set
        "TRCK" -> patch.trackNumber is FieldUpdate.Set
        "TPOS" -> patch.discNumber is FieldUpdate.Set
        "TDRC", "TYER" -> patch.year is FieldUpdate.Set
        "TCON" -> patch.genre is FieldUpdate.Set
        "APIC" -> patch.coverArt !is CoverArtUpdate.Unchanged && readId3ApicPictureType(data) == PICTURE_TYPE_FRONT_COVER
        else -> false
    }

    private fun addId3TextIfSet(frames: MutableList<Id3Frame>, frameId: String, update: FieldUpdate<String?>) {
        if (update !is FieldUpdate.Set) return
        val value = update.value?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        val payload = ByteArray(1 + bytes.size)
        payload[0] = 0x03 // UTF-8
        System.arraycopy(bytes, 0, payload, 1, bytes.size)
        frames += Id3Frame(frameId, 0, 0, payload)
    }

    private fun addId3IntIfSet(frames: MutableList<Id3Frame>, frameId: String, update: FieldUpdate<Int?>) {
        if (update !is FieldUpdate.Set) return
        val value = update.value?.takeIf { it > 0 } ?: return
        addId3TextIfSet(frames, frameId, FieldUpdate.Set(value.toString()))
    }

    private fun encodeId3ApicFrame(art: EmbeddedCoverArt): ByteArray {
        val mime = art.mimeType.ifBlank { "image/jpeg" }.toByteArray(StandardCharsets.ISO_8859_1)
        val out = ByteArrayOutputStream(mime.size + art.bytes.size + 8)
        out.write(0x00) // ISO-8859-1 encoding for empty description
        out.write(mime)
        out.write(0x00)
        out.write(PICTURE_TYPE_FRONT_COVER)
        out.write(0x00) // Empty description terminator
        out.write(art.bytes)
        return out.toByteArray()
    }

    private fun readId3ApicPictureType(data: ByteArray): Int {
        if (data.size < 4) return -1
        var idx = 1
        while (idx < data.size && data[idx] != 0.toByte()) idx++
        val typeIdx = idx + 1
        return if (typeIdx < data.size) data[typeIdx].toInt() and 0xFF else -1
    }

    // -------------------------------------------------------------------------
    // Ogg Vorbis / Ogg Opus
    // -------------------------------------------------------------------------

    private data class OggPage(
        val version: Int,
        val headerType: Int,
        val granulePosition: Long,
        val serialNumber: Int,
        val pageSequence: Int,
        val segments: ByteArray,
        val body: ByteArray,
    )

    private fun rewriteOgg(input: InputStream, output: OutputStream, patch: TagPatch): Boolean {
        val firstPage = readOggPage(input) ?: return false
        val serial = firstPage.serialNumber
        val isVorbis = firstPage.body.size >= 7 &&
            firstPage.body[0] == 0x01.toByte() &&
            String(firstPage.body, 1, 6, StandardCharsets.US_ASCII) == "vorbis"
        val isOpus = firstPage.body.size >= 8 &&
            String(firstPage.body, 0, 8, StandardCharsets.US_ASCII) == "OpusHead"
        if (!isVorbis && !isOpus) return false

        // Collect all pages belonging to the comment packet (packet #2).
        val commentPacketStream = ByteArrayOutputStream()
        val trailingPacketsAfterComment = mutableListOf<ByteArray>()
        var currentPartial = ByteArrayOutputStream()
        var commentComplete = false
        var lastCommentGranule = 0L
        var pagesRead = 0

        while (!commentComplete && pagesRead < MAX_OGG_HEADER_PAGES) {
            pagesRead++
            val page = readOggPage(input) ?: return false
            lastCommentGranule = page.granulePosition
            var bodyOffset = 0
            for (seg in page.segments) {
                val len = seg.toInt() and 0xFF
                if (bodyOffset + len > page.body.size) return false
                if (!commentComplete) {
                    commentPacketStream.write(page.body, bodyOffset, len)
                    if (len < 255) {
                        commentComplete = true
                    }
                } else {
                    currentPartial.write(page.body, bodyOffset, len)
                    if (len < 255) {
                        trailingPacketsAfterComment += currentPartial.toByteArray()
                        currentPartial = ByteArrayOutputStream()
                    }
                }
                bodyOffset += len
            }
            if (commentPacketStream.size() > MAX_METADATA_BYTES) return false
        }
        if (!commentComplete) return false

        val oldCommentPacket = commentPacketStream.toByteArray()
        val prefixLen = if (isVorbis) 7 else 8
        if (oldCommentPacket.size < prefixLen) return false
        val expectedPrefix = if (isVorbis) "\u0003vorbis" else "OpusTags"
        if (String(oldCommentPacket, 0, prefixLen, StandardCharsets.ISO_8859_1) != expectedPrefix) {
            return false
        }

        val (vendor, comments) = parseVorbisCommentBlock(oldCommentPacket, offsetStart = prefixLen)
        var updatedComments = applyVorbisPatch(comments, patch)
        updatedComments = when (val cover = patch.coverArt) {
            CoverArtUpdate.Unchanged -> updatedComments
            CoverArtUpdate.Remove -> updatedComments.filterNot {
                it.first.equals("METADATA_BLOCK_PICTURE", ignoreCase = true)
            }
            is CoverArtUpdate.Replace -> {
                val picBlock = encodeFlacPictureBlock(cover.art)
                val b64 = Base64.getEncoder().encodeToString(picBlock)
                updatedComments.filterNot {
                    it.first.equals("METADATA_BLOCK_PICTURE", ignoreCase = true)
                } + ("METADATA_BLOCK_PICTURE" to b64)
            }
        }

        val newCommentBody = encodeVorbisCommentBlock(vendor.ifEmpty { "SimpleMusic" }, updatedComments)
        val newPacket = ByteArrayOutputStream(prefixLen + newCommentBody.size + 1)
        newPacket.write(oldCommentPacket, 0, prefixLen)
        newPacket.write(newCommentBody)
        if (isVorbis) newPacket.write(0x01) // Vorbis framing bit

        // Emit page 0 unchanged.
        writeOggPage(output, firstPage)
        var nextSeq = firstPage.pageSequence + 1

        // Re-segment new comment packet (+ any trailing setup packets originally sharing the comment page).
        val packetsToWrite = mutableListOf(newPacket.toByteArray())
        packetsToWrite.addAll(trailingPacketsAfterComment)
        val commentPages = segmentPacketsIntoOggPages(
            packets = packetsToWrite,
            serialNumber = serial,
            startSequence = nextSeq,
            finalGranulePosition = if (currentPartial.size() == 0) lastCommentGranule else 0L,
        )
        for (p in commentPages) {
            writeOggPage(output, p)
            nextSeq++
        }

        // If a partial packet spilled onto the next page, continue copying seamlessly.
        var residual = currentPartial.toByteArray()
        while (true) {
            val page = readOggPage(input) ?: break
            if (residual.isNotEmpty()) {
                val combinedSegments = ByteArrayOutputStream()
                var rem = residual.size
                while (rem >= 255) {
                    combinedSegments.write(255)
                    rem -= 255
                }
                if (rem > 0) combinedSegments.write(rem)
                val combinedBody = ByteArray(residual.size + page.body.size)
                System.arraycopy(residual, 0, combinedBody, 0, residual.size)
                System.arraycopy(page.body, 0, combinedBody, residual.size, page.body.size)
                residual = ByteArray(0)
                val extraPackets = splitOggPacketsFromPage(combinedSegments.toByteArray() + page.segments, combinedBody)
                val rewritten = segmentPacketsIntoOggPages(
                    packets = extraPackets,
                    serialNumber = page.serialNumber,
                    startSequence = nextSeq,
                    finalGranulePosition = page.granulePosition,
                )
                for (p in rewritten) {
                    writeOggPage(output, p)
                    nextSeq++
                }
            } else {
                writeOggPage(output, page.copy(pageSequence = nextSeq))
                nextSeq++
            }
        }
        return true
    }

    private fun readOggPage(input: InputStream): OggPage? {
        val header = readExact(input, 27) ?: return null
        if (!isOggMagic(header, 4)) return null
        val version = header[4].toInt() and 0xFF
        val headerType = header[5].toInt() and 0xFF
        val granule = readLittleEndianLong(header, 6)
        val serial = readLittleEndianInt(header, 14)
        val seq = readLittleEndianInt(header, 18)
        val segCount = header[26].toInt() and 0xFF
        val segments = readExact(input, segCount) ?: return null
        val bodySize = segments.sumOf { it.toInt() and 0xFF }
        val body = readExact(input, bodySize) ?: return null
        return OggPage(version, headerType, granule, serial, seq, segments, body)
    }

    private fun writeOggPage(output: OutputStream, page: OggPage) {
        val totalLen = 27 + page.segments.size + page.body.size
        val raw = ByteArray(totalLen)
        raw[0] = 'O'.code.toByte()
        raw[1] = 'g'.code.toByte()
        raw[2] = 'g'.code.toByte()
        raw[3] = 'S'.code.toByte()
        raw[4] = page.version.toByte()
        raw[5] = page.headerType.toByte()
        writeLittleEndianLong(raw, 6, page.granulePosition)
        writeLittleEndianInt(raw, 14, page.serialNumber)
        writeLittleEndianInt(raw, 18, page.pageSequence)
        // CRC bytes 22..25 stay 0 during CRC calculation
        raw[26] = page.segments.size.toByte()
        System.arraycopy(page.segments, 0, raw, 27, page.segments.size)
        System.arraycopy(page.body, 0, raw, 27 + page.segments.size, page.body.size)
        val crc = computeOggCrc(raw)
        writeLittleEndianInt(raw, 22, crc)
        output.write(raw)
    }

    private fun segmentPacketsIntoOggPages(
        packets: List<ByteArray>,
        serialNumber: Int,
        startSequence: Int,
        finalGranulePosition: Long,
    ): List<OggPage> {
        val pages = mutableListOf<OggPage>()
        var seq = startSequence
        var segs = ByteArrayOutputStream()
        var body = ByteArrayOutputStream()
        var isContinued = false

        fun flushPage(granule: Long) {
            if (segs.size() == 0) return
            pages += OggPage(
                version = 0,
                headerType = if (isContinued) 0x01 else 0x00,
                granulePosition = granule,
                serialNumber = serialNumber,
                pageSequence = seq++,
                segments = segs.toByteArray(),
                body = body.toByteArray(),
            )
            segs = ByteArrayOutputStream()
            body = ByteArrayOutputStream()
        }

        for (pktIdx in packets.indices) {
            val pkt = packets[pktIdx]
            var offset = 0
            while (true) {
                val remaining = pkt.size - offset
                val segLen = minOf(255, remaining)
                if (segs.size() == 255) {
                    flushPage(granule = -1L)
                    isContinued = true
                }
                segs.write(segLen)
                if (segLen > 0) {
                    body.write(pkt, offset, segLen)
                    offset += segLen
                }
                if (segLen < 255) {
                    isContinued = false
                    break
                }
            }
        }
        flushPage(granule = finalGranulePosition)
        return pages
    }

    private fun splitOggPacketsFromPage(segments: ByteArray, body: ByteArray): List<ByteArray> {
        val result = mutableListOf<ByteArray>()
        var cur = ByteArrayOutputStream()
        var off = 0
        for (seg in segments) {
            val len = seg.toInt() and 0xFF
            if (len > 0 && off + len <= body.size) {
                cur.write(body, off, len)
                off += len
            }
            if (len < 255) {
                result += cur.toByteArray()
                cur = ByteArrayOutputStream()
            }
        }
        if (cur.size() > 0) result += cur.toByteArray()
        return result
    }

    internal fun computeOggCrc(pageBytes: ByteArray): Int {
        var crc = 0
        for (b in pageBytes) {
            val index = ((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF
            crc = (crc shl 8) xor OGG_CRC_TABLE[index]
        }
        return crc
    }

    // -------------------------------------------------------------------------
    // MP4 / M4A / ALAC (ISO BMFF)
    // -------------------------------------------------------------------------

    private data class Mp4Box(val type: String, val payload: ByteArray, val wasLargeSize: Boolean = false) {
        fun encode(): ByteArray {
            val size = 8L + payload.size
            val out = ByteArrayOutputStream(size.toInt())
            writeBigEndianInt(out, size.toInt())
            out.write(type.toByteArray(StandardCharsets.ISO_8859_1))
            out.write(payload)
            return out.toByteArray()
        }
    }

    private fun rewriteMp4(input: InputStream, output: OutputStream, patch: TagPatch): Boolean {
        var sawMoov = false
        var sawMdat = false
        val bufferedBeforeMoov = mutableListOf<Mp4Box>()

        while (true) {
            val header = readExact(input, 8) ?: break
            val size32 = readBigEndianUInt(header, 0)
            val type = String(header, 4, 4, StandardCharsets.ISO_8859_1)
            val (totalSize, headerSize) = when (size32) {
                0L -> return false
                1L -> {
                    val ext = readExact(input, 8) ?: return false
                    val s64 = readBigEndianLong(ext, 0)
                    if (s64 < 16L) return false
                    s64 to 16L
                }
                else -> {
                    if (size32 < 8L) return false
                    size32 to 8L
                }
            }
            val payloadLen = totalSize - headerSize

            if (type == "moov") {
                if (payloadLen < 0L || payloadLen > MAX_MOOV_BYTES) return false
                val moovPayload = readExact(input, payloadLen.toInt()) ?: return false
                val oldMoovTotalSize = totalSize
                val updatedPayload = updateMoovIlst(moovPayload, patch) ?: return false
                val newMoovTotalSize = 8L + updatedPayload.size
                val finalPayload = if (!sawMdat) {
                    val delta = newMoovTotalSize - oldMoovTotalSize
                    if (delta != 0L) shiftMp4ChunkOffsets(updatedPayload, delta) else updatedPayload
                } else {
                    updatedPayload
                }
                bufferedBeforeMoov.forEach { output.write(it.encode()) }
                bufferedBeforeMoov.clear()
                output.write(Mp4Box("moov", finalPayload).encode())
                sawMoov = true
                // Stream remaining file bytes (including mdat) verbatim.
                copyStream(input, output)
                break
            } else if (type == "mdat") {
                sawMdat = true
                bufferedBeforeMoov.forEach { output.write(it.encode()) }
                bufferedBeforeMoov.clear()
                // Write mdat header + stream payload directly so huge lossless ALAC files never OOM.
                output.write(header)
                if (headerSize == 16L) {
                    val ext = ByteArray(8)
                    writeBigEndianLong(ext, 0, totalSize)
                    output.write(ext)
                }
                copyExact(input, output, payloadLen)
            } else {
                if (payloadLen < 0L || payloadLen > MAX_MOOV_BYTES) return false
                val payload = readExact(input, payloadLen.toInt()) ?: return false
                val box = Mp4Box(type, payload)
                if (!sawMdat && !sawMoov) {
                    bufferedBeforeMoov += box
                } else {
                    output.write(box.encode())
                }
            }
        }
        if (!sawMoov) return false
        bufferedBeforeMoov.forEach { output.write(it.encode()) }
        return true
    }

    private fun parseMp4Children(data: ByteArray, start: Int = 0, end: Int = data.size): List<Mp4Box>? {
        val boxes = mutableListOf<Mp4Box>()
        var offset = start
        while (offset + 8 <= end) {
            val size32 = readBigEndianUInt(data, offset)
            val type = String(data, offset + 4, 4, StandardCharsets.ISO_8859_1)
            val headerSize: Int
            val totalSize: Long
            when (size32) {
                0L -> {
                    headerSize = 8
                    totalSize = (end - offset).toLong()
                }
                1L -> {
                    if (offset + 16 > end) return null
                    headerSize = 16
                    totalSize = readBigEndianLong(data, offset + 8)
                }
                else -> {
                    headerSize = 8
                    totalSize = size32
                }
            }
            if (totalSize < headerSize || offset.toLong() + totalSize > end.toLong()) return null
            val childStart = offset + headerSize
            val childEnd = (offset + totalSize).toInt()
            boxes += Mp4Box(type, data.copyOfRange(childStart, childEnd))
            offset = childEnd
        }
        return boxes
    }

    private fun encodeMp4Boxes(boxes: List<Mp4Box>): ByteArray {
        val out = ByteArrayOutputStream()
        for (b in boxes) out.write(b.encode())
        return out.toByteArray()
    }

    private fun updateMoovIlst(moovPayload: ByteArray, patch: TagPatch): ByteArray? {
        val moovChildren = parseMp4Children(moovPayload)?.toMutableList() ?: return null
        val udtaIdx = moovChildren.indexOfFirst { it.type == "udta" }
        val udtaChildren = if (udtaIdx >= 0) {
            parseMp4Children(moovChildren[udtaIdx].payload)?.toMutableList() ?: mutableListOf()
        } else {
            mutableListOf()
        }

        val metaIdx = udtaChildren.indexOfFirst { it.type == "meta" }
        val metaVersionFlags: ByteArray
        val metaChildren: MutableList<Mp4Box>
        if (metaIdx >= 0 && udtaChildren[metaIdx].payload.size >= 4) {
            val mp = udtaChildren[metaIdx].payload
            metaVersionFlags = mp.copyOfRange(0, 4)
            metaChildren = parseMp4Children(mp, 4, mp.size)?.toMutableList() ?: mutableListOf()
        } else {
            metaVersionFlags = ByteArray(4)
            metaChildren = mutableListOf(buildDefaultMp4HdlrBox())
        }

        val ilstIdx = metaChildren.indexOfFirst { it.type == "ilst" }
        val ilstChildren = if (ilstIdx >= 0) {
            parseMp4Children(metaChildren[ilstIdx].payload)?.toMutableList() ?: mutableListOf()
        } else {
            mutableListOf()
        }

        val updatedIlst = applyMp4IlstPatch(ilstChildren, patch)
        val ilstBox = Mp4Box("ilst", encodeMp4Boxes(updatedIlst))
        if (ilstIdx >= 0) {
            metaChildren[ilstIdx] = ilstBox
        } else {
            metaChildren += ilstBox
        }

        val metaPayload = ByteArrayOutputStream()
        metaPayload.write(metaVersionFlags)
        metaPayload.write(encodeMp4Boxes(metaChildren))
        val metaBox = Mp4Box("meta", metaPayload.toByteArray())
        if (metaIdx >= 0) {
            udtaChildren[metaIdx] = metaBox
        } else {
            udtaChildren += metaBox
        }

        val udtaBox = Mp4Box("udta", encodeMp4Boxes(udtaChildren))
        if (udtaIdx >= 0) {
            moovChildren[udtaIdx] = udtaBox
        } else {
            moovChildren += udtaBox
        }

        return encodeMp4Boxes(moovChildren)
    }

    private fun buildDefaultMp4HdlrBox(): Mp4Box {
        val out = ByteArrayOutputStream()
        out.write(ByteArray(8)) // version/flags + pre_defined
        out.write("mdir".toByteArray(StandardCharsets.ISO_8859_1))
        out.write("appl".toByteArray(StandardCharsets.ISO_8859_1))
        out.write(ByteArray(9)) // reserved + empty name terminator
        return Mp4Box("hdlr", out.toByteArray())
    }

    private fun applyMp4IlstPatch(existing: List<Mp4Box>, patch: TagPatch): List<Mp4Box> {
        val dropTypes = mutableSetOf<String>()
        if (patch.title is FieldUpdate.Set) dropTypes += "\u00A9nam"
        if (patch.artist is FieldUpdate.Set) dropTypes += "\u00A9ART"
        if (patch.album is FieldUpdate.Set) dropTypes += "\u00A9alb"
        if (patch.albumArtist is FieldUpdate.Set) dropTypes += "aART"
        if (patch.trackNumber is FieldUpdate.Set) dropTypes += "trkn"
        if (patch.discNumber is FieldUpdate.Set) dropTypes += "disk"
        if (patch.year is FieldUpdate.Set) dropTypes += "\u00A9day"
        if (patch.genre is FieldUpdate.Set) dropTypes += setOf("\u00A9gen", "gnre")
        if (patch.coverArt !is CoverArtUpdate.Unchanged) dropTypes += "covr"

        val result = existing.filterNot { it.type in dropTypes }.toMutableList()

        fun addTextAtom(atomType: String, update: FieldUpdate<String?>) {
            if (update !is FieldUpdate.Set) return
            val value = update.value?.trim()?.takeIf { it.isNotEmpty() } ?: return
            result += Mp4Box(atomType, buildMp4DataBox(typeIndicator = 1, data = value.toByteArray(StandardCharsets.UTF_8)))
        }

        fun addNumberPairAtom(atomType: String, update: FieldUpdate<Int?>) {
            if (update !is FieldUpdate.Set) return
            val value = update.value?.takeIf { it > 0 } ?: return
            val pair = ByteArray(8)
            pair[2] = ((value ushr 8) and 0xFF).toByte()
            pair[3] = (value and 0xFF).toByte()
            result += Mp4Box(atomType, buildMp4DataBox(typeIndicator = 0, data = pair))
        }

        addTextAtom("\u00A9nam", patch.title)
        addTextAtom("\u00A9ART", patch.artist)
        addTextAtom("\u00A9alb", patch.album)
        addTextAtom("aART", patch.albumArtist)
        addNumberPairAtom("trkn", patch.trackNumber)
        addNumberPairAtom("disk", patch.discNumber)
        if (patch.year is FieldUpdate.Set) {
            val y = patch.year.value?.takeIf { it > 0 }
            if (y != null) addTextAtom("\u00A9day", FieldUpdate.Set(y.toString()))
        }
        addTextAtom("\u00A9gen", patch.genre)
        if (patch.coverArt is CoverArtUpdate.Replace) {
            val indicator = if (patch.coverArt.art.mimeType.contains("png", ignoreCase = true)) 14 else 13
            result += Mp4Box("covr", buildMp4DataBox(typeIndicator = indicator, data = patch.coverArt.art.bytes))
        }

        return result
    }

    private fun buildMp4DataBox(typeIndicator: Int, data: ByteArray): ByteArray {
        val dataPayload = ByteArrayOutputStream(8 + data.size)
        writeBigEndianInt(dataPayload, typeIndicator)
        writeBigEndianInt(dataPayload, 0) // locale
        dataPayload.write(data)
        return Mp4Box("data", dataPayload.toByteArray()).encode()
    }

    private fun shiftMp4ChunkOffsets(containerPayload: ByteArray, delta: Long): ByteArray {
        val result = containerPayload.copyOf()
        shiftOffsetsRecursive(result, 0, result.size, delta)
        return result
    }

    private fun shiftOffsetsRecursive(data: ByteArray, start: Int, end: Int, delta: Long) {
        val containerTypes = setOf("trak", "mdia", "minf", "stbl", "edts", "dinf")
        var offset = start
        while (offset + 8 <= end) {
            val size32 = readBigEndianUInt(data, offset)
            val type = String(data, offset + 4, 4, StandardCharsets.ISO_8859_1)
            val headerSize: Int
            val totalSize: Long
            when (size32) {
                0L -> {
                    headerSize = 8
                    totalSize = (end - offset).toLong()
                }
                1L -> {
                    if (offset + 16 > end) return
                    headerSize = 16
                    totalSize = readBigEndianLong(data, offset + 8)
                }
                else -> {
                    headerSize = 8
                    totalSize = size32
                }
            }
            if (totalSize < headerSize || offset.toLong() + totalSize > end.toLong()) return
            val childStart = offset + headerSize
            val childEnd = (offset + totalSize).toInt()
            when (type) {
                in containerTypes -> shiftOffsetsRecursive(data, childStart, childEnd, delta)
                "stco" -> {
                    if (childStart + 8 <= childEnd) {
                        val count = readBigEndianInt(data, childStart + 4)
                        var pos = childStart + 8
                        repeat(count.coerceAtLeast(0)) {
                            if (pos + 4 <= childEnd) {
                                val oldOff = readBigEndianUInt(data, pos)
                                val newOff = (oldOff + delta).coerceIn(0L, 0xFFFFFFFFL)
                                writeBigEndianIntAt(data, pos, newOff.toInt())
                            }
                            pos += 4
                        }
                    }
                }
                "co64" -> {
                    if (childStart + 8 <= childEnd) {
                        val count = readBigEndianInt(data, childStart + 4)
                        var pos = childStart + 8
                        repeat(count.coerceAtLeast(0)) {
                            if (pos + 8 <= childEnd) {
                                val oldOff = readBigEndianLong(data, pos)
                                val newOff = (oldOff + delta).coerceAtLeast(0L)
                                writeBigEndianLong(data, pos, newOff)
                            }
                            pos += 8
                        }
                    }
                }
            }
            offset = childEnd
        }
    }

    // -------------------------------------------------------------------------
    // Shared Vorbis Comment & FLAC Picture helpers
    // -------------------------------------------------------------------------

    private fun parseVorbisCommentBlock(data: ByteArray, offsetStart: Int): Pair<String, MutableList<Pair<String, String>>> {
        var offset = offsetStart
        val comments = mutableListOf<Pair<String, String>>()
        if (offset + 4 > data.size) return "" to comments
        val vendorLen = readLittleEndianInt(data, offset)
        offset += 4
        if (vendorLen < 0 || offset.toLong() + vendorLen > data.size.toLong()) return "" to comments
        val vendor = String(data, offset, vendorLen, StandardCharsets.UTF_8)
        offset += vendorLen

        if (offset + 4 > data.size) return vendor to comments
        val count = readLittleEndianInt(data, offset).coerceIn(0, 4096)
        offset += 4
        repeat(count) {
            if (offset + 4 > data.size) return vendor to comments
            val len = readLittleEndianInt(data, offset)
            offset += 4
            if (len < 0 || offset.toLong() + len > data.size.toLong()) return vendor to comments
            val entry = String(data, offset, len, StandardCharsets.UTF_8)
            offset += len
            val eq = entry.indexOf('=')
            if (eq > 0) {
                comments += entry.substring(0, eq).trim() to entry.substring(eq + 1)
            }
        }
        return vendor to comments
    }

    private fun applyVorbisPatch(
        existing: List<Pair<String, String>>,
        patch: TagPatch,
    ): List<Pair<String, String>> {
        val dropKeys = mutableSetOf<String>()
        if (patch.title is FieldUpdate.Set) dropKeys += "TITLE"
        if (patch.artist is FieldUpdate.Set) dropKeys += "ARTIST"
        if (patch.album is FieldUpdate.Set) dropKeys += "ALBUM"
        if (patch.albumArtist is FieldUpdate.Set) {
            dropKeys += setOf("ALBUMARTIST", "ALBUM_ARTIST", "ALBUM ARTIST")
        }
        if (patch.trackNumber is FieldUpdate.Set) dropKeys += setOf("TRACKNUMBER", "TRACK")
        if (patch.discNumber is FieldUpdate.Set) dropKeys += setOf("DISCNUMBER", "DISC")
        if (patch.year is FieldUpdate.Set) dropKeys += setOf("DATE", "YEAR")
        if (patch.genre is FieldUpdate.Set) dropKeys += "GENRE"

        val result = existing.filterNot { it.first.uppercase(Locale.US) in dropKeys }.toMutableList()

        fun addIfPresent(key: String, update: FieldUpdate<String?>) {
            if (update !is FieldUpdate.Set) return
            val value = update.value?.trim()?.takeIf { it.isNotEmpty() } ?: return
            result += key to value
        }

        fun addIntIfPresent(key: String, update: FieldUpdate<Int?>) {
            if (update !is FieldUpdate.Set) return
            val value = update.value?.takeIf { it > 0 } ?: return
            result += key to value.toString()
        }

        addIfPresent("TITLE", patch.title)
        addIfPresent("ARTIST", patch.artist)
        addIfPresent("ALBUM", patch.album)
        addIfPresent("ALBUMARTIST", patch.albumArtist)
        addIntIfPresent("TRACKNUMBER", patch.trackNumber)
        addIntIfPresent("DISCNUMBER", patch.discNumber)
        addIntIfPresent("DATE", patch.year)
        addIfPresent("GENRE", patch.genre)
        return result
    }

    private fun encodeVorbisCommentBlock(vendor: String, comments: List<Pair<String, String>>): ByteArray {
        val vendorBytes = vendor.toByteArray(StandardCharsets.UTF_8)
        val out = ByteArrayOutputStream()
        writeLittleEndianInt(out, vendorBytes.size)
        out.write(vendorBytes)
        writeLittleEndianInt(out, comments.size)
        for ((k, v) in comments) {
            val raw = "$k=$v".toByteArray(StandardCharsets.UTF_8)
            writeLittleEndianInt(out, raw.size)
            out.write(raw)
        }
        return out.toByteArray()
    }

    internal fun encodeFlacPictureBlock(art: EmbeddedCoverArt): ByteArray {
        val mime = art.mimeType.ifBlank { "image/jpeg" }.toByteArray(StandardCharsets.ISO_8859_1)
        val out = ByteArrayOutputStream(32 + mime.size + art.bytes.size)
        writeBigEndianInt(out, PICTURE_TYPE_FRONT_COVER)
        writeBigEndianInt(out, mime.size)
        out.write(mime)
        writeBigEndianInt(out, 0) // empty description
        writeBigEndianInt(out, art.width.coerceAtLeast(0))
        writeBigEndianInt(out, art.height.coerceAtLeast(0))
        writeBigEndianInt(out, 24) // color depth
        writeBigEndianInt(out, 0) // indexed colors
        writeBigEndianInt(out, art.bytes.size)
        out.write(art.bytes)
        return out.toByteArray()
    }

    private fun readPictureType(block: ByteArray): Int =
        if (block.size >= 4) readBigEndianInt(block, 0) else -1

    // -------------------------------------------------------------------------
    // Binary & stream helpers
    // -------------------------------------------------------------------------

    private fun isFlacMagic(b: ByteArray, len: Int): Boolean =
        len >= 4 && b[0] == 'f'.code.toByte() && b[1] == 'L'.code.toByte() && b[2] == 'a'.code.toByte() && b[3] == 'C'.code.toByte()

    private fun isId3Magic(b: ByteArray, len: Int): Boolean =
        len >= 3 && b[0] == 'I'.code.toByte() && b[1] == 'D'.code.toByte() && b[2] == '3'.code.toByte()

    private fun isOggMagic(b: ByteArray, len: Int): Boolean =
        len >= 4 && b[0] == 'O'.code.toByte() && b[1] == 'g'.code.toByte() && b[2] == 'g'.code.toByte() && b[3] == 'S'.code.toByte()

    private fun isMp4Header(b: ByteArray, len: Int): Boolean =
        len >= 8 && b[4] == 'f'.code.toByte() && b[5] == 't'.code.toByte() && b[6] == 'y'.code.toByte() && b[7] == 'p'.code.toByte()

    private fun removeUnsynchronization(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(input.size)
        var i = 0
        while (i < input.size) {
            val b = input[i]
            out.write(b.toInt())
            if (b == 0xFF.toByte() && i + 1 < input.size && input[i + 1] == 0x00.toByte()) {
                i += 2
            } else {
                i += 1
            }
        }
        return out.toByteArray()
    }

    private fun readSyncsafeInt(d: ByteArray, o: Int): Int =
        ((d[o].toInt() and 0x7F) shl 21) or
            ((d[o + 1].toInt() and 0x7F) shl 14) or
            ((d[o + 2].toInt() and 0x7F) shl 7) or
            (d[o + 3].toInt() and 0x7F)

    private fun writeSyncsafeInt(out: OutputStream, value: Int) {
        out.write((value ushr 21) and 0x7F)
        out.write((value ushr 14) and 0x7F)
        out.write((value ushr 7) and 0x7F)
        out.write(value and 0x7F)
    }

    private fun readLittleEndianInt(d: ByteArray, o: Int): Int =
        (d[o].toInt() and 0xFF) or
            ((d[o + 1].toInt() and 0xFF) shl 8) or
            ((d[o + 2].toInt() and 0xFF) shl 16) or
            ((d[o + 3].toInt() and 0xFF) shl 24)

    private fun writeLittleEndianInt(out: OutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    private fun writeLittleEndianInt(d: ByteArray, o: Int, v: Int) {
        d[o] = (v and 0xFF).toByte()
        d[o + 1] = ((v ushr 8) and 0xFF).toByte()
        d[o + 2] = ((v ushr 16) and 0xFF).toByte()
        d[o + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun readLittleEndianLong(d: ByteArray, o: Int): Long {
        var r = 0L
        for (i in 7 downTo 0) {
            r = (r shl 8) or (d[o + i].toLong() and 0xFFL)
        }
        return r
    }

    private fun writeLittleEndianLong(d: ByteArray, o: Int, v: Long) {
        for (i in 0 until 8) {
            d[o + i] = ((v ushr (i * 8)) and 0xFFL).toByte()
        }
    }

    private fun readBigEndianInt(d: ByteArray, o: Int): Int =
        ((d[o].toInt() and 0xFF) shl 24) or
            ((d[o + 1].toInt() and 0xFF) shl 16) or
            ((d[o + 2].toInt() and 0xFF) shl 8) or
            (d[o + 3].toInt() and 0xFF)

    private fun readBigEndianUInt(d: ByteArray, o: Int): Long =
        readBigEndianInt(d, o).toLong() and 0xFFFFFFFFL

    private fun readBigEndianLong(d: ByteArray, o: Int): Long {
        var r = 0L
        for (i in 0 until 8) {
            r = (r shl 8) or (d[o + i].toLong() and 0xFFL)
        }
        return r
    }

    private fun writeBigEndianInt(out: OutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeBigEndianIntAt(d: ByteArray, o: Int, v: Int) {
        d[o] = ((v ushr 24) and 0xFF).toByte()
        d[o + 1] = ((v ushr 16) and 0xFF).toByte()
        d[o + 2] = ((v ushr 8) and 0xFF).toByte()
        d[o + 3] = (v and 0xFF).toByte()
    }

    private fun writeBigEndianLong(d: ByteArray, o: Int, v: Long) {
        for (i in 0 until 8) {
            d[o + i] = ((v ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }
    }

    private fun readUpTo(stream: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = stream.read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun readExact(stream: InputStream, count: Int): ByteArray? {
        if (count < 0) return null
        val buf = ByteArray(count)
        var total = 0
        while (total < count) {
            val n = stream.read(buf, total, count - total)
            if (n < 0) return null
            total += n
        }
        return buf
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long): Boolean {
        var remaining = bytesToSkip
        val scratch = ByteArray(4096)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val n = stream.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (n < 0) throw EOFException("Unexpected EOF while skipping bytes")
                remaining -= n.toLong()
            }
        }
        return true
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buf = ByteArray(32 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
        }
    }

    private fun copyExact(input: InputStream, output: OutputStream, count: Long) {
        val buf = ByteArray(32 * 1024)
        var remaining = count
        while (remaining > 0L) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            val n = input.read(buf, 0, toRead)
            if (n < 0) throw EOFException("Unexpected EOF copying MP4 mdat")
            output.write(buf, 0, n)
            remaining -= n.toLong()
        }
    }
}
