package com.simpleopen.music.data.local.lyrics

import com.simpleopen.music.domain.lyrics.LrcParser
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pure-Kotlin, bounds-checked embedded lyrics extractor supporting:
 * - FLAC (`VORBIS_COMMENT`, with optional prepended ID3v2 header)
 * - MP3 / ID3v2.3 & ID3v2.4 (`SYLT` ms-synced frames and `USLT` unsynced/LRC-text frames)
 * - Ogg Vorbis (`\u0003vorbis`) and Ogg Opus (`OpusTags`) comment headers
 * - MP4 / M4A / ALAC ISO BMFF (`moov/udta/meta/ilst/©lyr/data`)
 *
 * Uses zero native dependencies and strict size caps so malformed files never OOM or hang.
 */
object EmbeddedLyricsExtractor {

    private const val MAX_TAG_BYTES = 4 * 1024 * 1024
    private const val MAX_ID3V2_BYTES = 16 * 1024 * 1024
    private const val MAX_METADATA_BLOCKS = 128
    private const val MAX_OGG_PAGES = 32
    private const val MAX_MP4_BOXES = 512

    private const val FLAC_BLOCK_VORBIS_COMMENT = 4
    private const val FLAC_BLOCK_INVALID = 127

    private val LYRICS_KEY_PRIORITY = listOf(
        "SYNCEDLYRICS",
        "SYNCED_LYRICS",
        "SYNCED LYRICS",
        "LYRICS",
        "UNSYNCEDLYRICS",
        "UNSYNCED_LYRICS",
        "UNSYNCED LYRICS",
    )

    fun extract(inputStream: InputStream, hintExtension: String? = null): String? {
        return try {
            val buffered = if (inputStream.markSupported()) inputStream else BufferedInputStream(inputStream, 16 * 1024)
            buffered.mark(16)
            val header = ByteArray(12)
            val read = readUpTo(buffered, header)
            buffered.reset()
            if (read < 4) return null

            val ext = hintExtension?.trim()?.lowercase(Locale.US)?.removePrefix(".")
            when {
                isFlacMagic(header, read) -> extractFromFlac(buffered)
                isOggMagic(header, read) -> extractFromOgg(buffered)
                isId3Magic(header, read) -> extractFromId3OrFlacAfterId3(buffered)
                isMp4Header(header, read) || ext in setOf("m4a", "mp4", "alac", "aac") ->
                    extractFromMp4(buffered)
                ext == "flac" -> extractFromFlac(buffered)
                ext == "ogg" || ext == "oga" || ext == "opus" -> extractFromOgg(buffered)
                ext == "mp3" -> extractFromId3v2(buffered)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Decodes raw text bytes honoring UTF-8 BOM, UTF-16LE BOM, and UTF-16BE BOM (defaults to UTF-8).
     */
    fun decodeLyricsBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return when {
            bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)

            bytes.size >= 2 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)

            bytes.size >= 2 &&
                bytes[0] == 0xFE.toByte() &&
                bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)

            else -> String(bytes, StandardCharsets.UTF_8)
        }
    }

    private fun extractFromId3OrFlacAfterId3(stream: InputStream): String? {
        val header = readExact(stream, 10) ?: return null
        if (!isId3Magic(header, 10)) return null
        val majorVersion = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = readSyncsafeInt(header, 6)
        if (tagSize < 0 || tagSize > MAX_ID3V2_BYTES) return null

        val id3Body = readExact(stream, tagSize) ?: return null
        val hasFooter = (flags and 0x10) != 0
        if (hasFooter) {
            skipFully(stream, 10L)
        }

        val id3Lyrics = parseId3v2Frames(id3Body, majorVersion, flags)
        if (!id3Lyrics.isNullOrBlank()) {
            return id3Lyrics
        }

        // Some FLAC files prepend an ID3v2 header before `fLaC`.
        val nextMagic = readExact(stream, 4) ?: return null
        return if (isFlacMagic(nextMagic, 4)) {
            extractFlacBlocks(stream)
        } else {
            null
        }
    }

    private fun extractFromId3v2(stream: InputStream): String? {
        val header = readExact(stream, 10) ?: return null
        if (!isId3Magic(header, 10)) return null
        val majorVersion = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = readSyncsafeInt(header, 6)
        if (tagSize < 0 || tagSize > MAX_ID3V2_BYTES) return null
        val body = readExact(stream, tagSize) ?: return null
        return parseId3v2Frames(body, majorVersion, flags)
    }

    private fun parseId3v2Frames(rawBody: ByteArray, majorVersion: Int, headerFlags: Int): String? {
        if (majorVersion != 3 && majorVersion != 4) return null
        val body = if ((headerFlags and 0x80) != 0) {
            removeUnsynchronization(rawBody)
        } else {
            rawBody
        }

        var offset = 0
        // Optional extended header
        if ((headerFlags and 0x40) != 0) {
            if (offset + 4 > body.size) return null
            val extSize = if (majorVersion == 4) {
                readSyncsafeInt(body, offset)
            } else {
                readBigEndianInt(body, offset) + 4
            }
            if (extSize < 0 || offset.toLong() + extSize.toLong() > body.size.toLong()) return null
            offset += extSize
        }

        var bestSylt: String? = null
        var bestSyncedUslt: String? = null
        var bestPlainUslt: String? = null

        while (offset + 10 <= body.size) {
            // Zero padding signals end of frames.
            if (body[offset] == 0.toByte() && body[offset + 1] == 0.toByte()) break

            val frameId = String(body, offset, 4, StandardCharsets.ISO_8859_1)
            val frameSize = if (majorVersion == 4) {
                readSyncsafeInt(body, offset + 4)
            } else {
                readBigEndianInt(body, offset + 4)
            }
            val frameFlagsLow = body[offset + 9].toInt() and 0xFF
            offset += 10

            if (frameSize <= 0 || offset.toLong() + frameSize.toLong() > body.size.toLong()) break
            if (frameSize > MAX_TAG_BYTES) {
                offset += frameSize
                continue
            }

            val rawFrameData = body.copyOfRange(offset, offset + frameSize)
            offset += frameSize

            val frameData = if (majorVersion == 4 && (frameFlagsLow and 0x02) != 0) {
                removeUnsynchronization(rawFrameData)
            } else {
                rawFrameData
            }

            // Skip compressed/encrypted frames we cannot decode safely.
            if ((frameFlagsLow and 0x0C) != 0) continue

            when (frameId) {
                "SYLT" -> {
                    if (bestSylt == null) {
                        val parsed = parseSyltFrame(frameData)
                        if (!parsed.isNullOrBlank()) bestSylt = parsed
                    }
                }

                "USLT" -> {
                    val parsed = parseUsltFrame(frameData)?.trim()
                    if (!parsed.isNullOrEmpty()) {
                        if (LrcParser.hasSyncedTimestamps(parsed)) {
                            if (bestSyncedUslt == null) bestSyncedUslt = parsed
                        } else if (bestPlainUslt == null) {
                            bestPlainUslt = parsed
                        }
                    }
                }
            }
        }

        return bestSylt ?: bestSyncedUslt ?: bestPlainUslt
    }

    private fun parseUsltFrame(data: ByteArray): String? {
        if (data.size < 5) return null
        val encoding = data[0].toInt() and 0xFF
        val charset = id3Charset(encoding) ?: return null
        // Skip encoding (1) + 3-byte language code.
        val descriptorStart = 4
        val terminatorSize = if (encoding == 1 || encoding == 2) 2 else 1
        val terminatorIndex = findTerminator(data, descriptorStart, terminatorSize)
        if (terminatorIndex < 0) return null
        val textStart = terminatorIndex + terminatorSize
        if (textStart >= data.size) return null
        return decodeId3Text(data, textStart, data.size - textStart, encoding, charset)
            .trimEnd('\u0000')
    }

    private fun parseSyltFrame(data: ByteArray): String? {
        if (data.size < 7) return null
        val encoding = data[0].toInt() and 0xFF
        val charset = id3Charset(encoding) ?: return null
        val timestampFormat = data[4].toInt() and 0xFF
        // Format 0x02 = milliseconds (0x01 = MPEG frames, cannot map directly without frame rate).
        if (timestampFormat != 0x02) return null

        val terminatorSize = if (encoding == 1 || encoding == 2) 2 else 1
        val descriptorEnd = findTerminator(data, 6, terminatorSize)
        if (descriptorEnd < 0) return null
        var offset = descriptorEnd + terminatorSize

        val lines = ArrayList<Pair<Long, String>>()
        while (offset < data.size) {
            val textEnd = findTerminator(data, offset, terminatorSize)
            if (textEnd < 0 || textEnd + terminatorSize + 4 > data.size) break
            val rawSegment = decodeId3Text(data, offset, textEnd - offset, encoding, charset)
                .replace("\r\n", " ")
                .replace('\n', ' ')
                .replace('\r', ' ')
                .trim()
            val tsOffset = textEnd + terminatorSize
            val timestampMs = readBigEndianUInt(data, tsOffset)
            offset = tsOffset + 4
            if (rawSegment.isNotEmpty() || lines.isNotEmpty()) {
                lines += timestampMs to rawSegment
            }
        }

        if (lines.isEmpty()) return null
        return buildString {
            for ((tsMs, text) in lines.sortedBy { it.first }) {
                append(LrcParser.formatTimestamp(tsMs))
                appendLine(text)
            }
        }.trim()
    }

    private fun extractFromFlac(stream: InputStream): String? {
        val magic = readExact(stream, 4) ?: return null
        if (!isFlacMagic(magic, 4)) return null
        return extractFlacBlocks(stream)
    }

    private fun extractFlacBlocks(stream: InputStream): String? {
        var isLastBlock = false
        var blockCount = 0
        while (!isLastBlock && blockCount < MAX_METADATA_BLOCKS) {
            blockCount++
            val header = readExact(stream, 4) ?: return null
            val firstByte = header[0].toInt() and 0xFF
            isLastBlock = (firstByte and 0x80) != 0
            val blockType = firstByte and 0x7F
            if (blockType == FLAC_BLOCK_INVALID) return null

            val blockLength = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)

            if (blockType == FLAC_BLOCK_VORBIS_COMMENT) {
                if (blockLength !in 8..MAX_TAG_BYTES) return null
                val data = readExact(stream, blockLength) ?: return null
                return selectBestLyricsFromVorbisComment(data, offsetStart = 0)
            } else {
                if (!skipFully(stream, blockLength.toLong())) return null
            }
        }
        return null
    }

    private fun extractFromOgg(stream: InputStream): String? {
        val packetStream = ByteArrayOutputStream()
        var capturingCommentPacket = false
        var pagesRead = 0

        while (pagesRead < MAX_OGG_PAGES && packetStream.size() <= MAX_TAG_BYTES) {
            pagesRead++
            val header = readExact(stream, 27) ?: break
            if (!isOggMagic(header, 4)) break
            val headerType = header[5].toInt() and 0xFF
            val isContinued = (headerType and 0x01) != 0
            val segmentCount = header[26].toInt() and 0xFF
            val segmentTable = readExact(stream, segmentCount) ?: break

            var packetCursor = 0
            var pageBodyRemaining = segmentTable.sumOf { it.toInt() and 0xFF }
            var currentPacketBytes = ByteArrayOutputStream()
            var segIdx = 0

            while (segIdx < segmentCount) {
                val segLen = segmentTable[segIdx].toInt() and 0xFF
                val chunk = readExact(stream, segLen) ?: return null
                pageBodyRemaining -= segLen
                currentPacketBytes.write(chunk)
                val packetEnds = segLen < 255
                if (packetEnds) {
                    val data = if (packetCursor == 0 && isContinued && capturingCommentPacket) {
                        packetStream.write(currentPacketBytes.toByteArray())
                        packetStream.toByteArray()
                    } else {
                        currentPacketBytes.toByteArray()
                    }
                    capturingCommentPacket = false
                    packetStream.reset()

                    val parsed = parseOggCommentPacket(data)
                    if (parsed != null) {
                        if (pageBodyRemaining > 0) skipFully(stream, pageBodyRemaining.toLong())
                        return parsed
                    }
                    currentPacketBytes = ByteArrayOutputStream()
                    packetCursor++
                }
                segIdx++
            }

            // Packet continues onto the next Ogg page.
            if (currentPacketBytes.size() > 0) {
                val partial = currentPacketBytes.toByteArray()
                if (capturingCommentPacket) {
                    packetStream.write(partial)
                } else if (isOggCommentPacketPrefix(partial)) {
                    capturingCommentPacket = true
                    packetStream.reset()
                    packetStream.write(partial)
                }
            }
        }
        return null
    }

    private fun isOggCommentPacketPrefix(bytes: ByteArray): Boolean {
        if (bytes.size >= 7 && bytes[0] == 0x03.toByte()) {
            val tag = String(bytes, 1, 6, StandardCharsets.US_ASCII)
            if (tag == "vorbis") return true
        }
        if (bytes.size >= 8) {
            val tag = String(bytes, 0, 8, StandardCharsets.US_ASCII)
            if (tag == "OpusTags") return true
        }
        return false
    }

    private fun parseOggCommentPacket(packet: ByteArray): String? {
        return when {
            packet.size >= 7 && packet[0] == 0x03.toByte() &&
                String(packet, 1, 6, StandardCharsets.US_ASCII) == "vorbis" ->
                selectBestLyricsFromVorbisComment(packet, offsetStart = 7)

            packet.size >= 8 &&
                String(packet, 0, 8, StandardCharsets.US_ASCII) == "OpusTags" ->
                selectBestLyricsFromVorbisComment(packet, offsetStart = 8)

            else -> null
        }
    }

    private fun selectBestLyricsFromVorbisComment(data: ByteArray, offsetStart: Int): String? {
        var offset = offsetStart
        if (offset + 4 > data.size) return null
        val vendorLength = readLittleEndianInt(data, offset)
        offset += 4
        if (vendorLength < 0 || offset.toLong() + vendorLength.toLong() > data.size.toLong()) {
            return null
        }
        offset += vendorLength

        if (offset + 4 > data.size) return null
        val commentCount = readLittleEndianInt(data, offset)
        offset += 4
        if (commentCount < 0) return null

        val tags = LinkedHashMap<String, MutableList<String>>()
        val safeCount = commentCount.coerceAtMost(4096)
        for (i in 0 until safeCount) {
            if (offset + 4 > data.size) break
            val commentLength = readLittleEndianInt(data, offset)
            offset += 4
            if (commentLength < 0 || offset.toLong() + commentLength.toLong() > data.size.toLong()) {
                break
            }
            val comment = String(data, offset, commentLength, StandardCharsets.UTF_8)
            offset += commentLength

            val eqIdx = comment.indexOf('=')
            if (eqIdx > 0 && eqIdx < comment.length - 1) {
                val key = comment.substring(0, eqIdx).trim().uppercase(Locale.US)
                val value = comment.substring(eqIdx + 1).trim()
                if (key in LYRICS_KEY_PRIORITY && value.isNotEmpty()) {
                    tags.getOrPut(key) { mutableListOf() }.add(value)
                }
            }
        }

        // First prefer any candidate containing LRC timestamps.
        for (key in LYRICS_KEY_PRIORITY) {
            val synced = tags[key]?.firstOrNull { LrcParser.hasSyncedTimestamps(it) }
            if (synced != null) return synced
        }
        // Fallback to first non-empty lyrics tag by priority.
        for (key in LYRICS_KEY_PRIORITY) {
            val first = tags[key]?.firstOrNull()
            if (first != null) return first
        }
        return null
    }

    private fun extractFromMp4(stream: InputStream): String? {
        var boxCount = 0
        while (boxCount < MAX_MP4_BOXES) {
            boxCount++
            val boxHeader = readMp4BoxHeader(stream) ?: return null
            if (boxHeader.type == "moov") {
                val payloadSize = boxHeader.payloadSize
                if (payloadSize !in 8L..MAX_ID3V2_BYTES.toLong()) return null
                val moovBytes = readExact(stream, payloadSize.toInt()) ?: return null
                return findLyricsInMp4Container(moovBytes, 0, moovBytes.size, "udta")
            } else {
                val skip = boxHeader.payloadSize
                if (skip < 0L || !skipFully(stream, skip)) return null
            }
        }
        return null
    }

    private fun findLyricsInMp4Container(
        data: ByteArray,
        start: Int,
        end: Int,
        targetType: String,
    ): String? {
        var offset = start
        while (offset + 8 <= end) {
            val rawSize = readBigEndianUInt(data, offset)
            val typeBytes = data.copyOfRange(offset + 4, offset + 8)
            val type = String(typeBytes, StandardCharsets.ISO_8859_1)
            var headerSize = 8L
            val totalSize = when (rawSize) {
                0L -> (end - offset).toLong()
                1L -> {
                    if (offset + 16 > end) return null
                    headerSize = 16L
                    readBigEndianLong(data, offset + 8)
                }
                else -> rawSize
            }
            if (totalSize < headerSize || offset.toLong() + totalSize > end.toLong()) return null
            val childStart = (offset + headerSize).toInt()
            val childEnd = (offset + totalSize).toInt()

            val found = when {
                targetType == "udta" && type == "udta" -> {
                    findLyricsInMp4Container(data, childStart, childEnd, "meta")
                }
                targetType == "meta" && type == "meta" -> {
                    // `meta` is a FullBox with 4 bytes of version/flags before its child boxes.
                    val metaChildrenStart = childStart + 4
                    if (metaChildrenStart < childEnd) {
                        findLyricsInMp4Container(data, metaChildrenStart, childEnd, "ilst")
                    } else {
                        null
                    }
                }
                targetType == "ilst" && type == "ilst" -> {
                    findLyricsInMp4Container(data, childStart, childEnd, "\u00A9lyr")
                }
                targetType == "\u00A9lyr" && type == "\u00A9lyr" -> {
                    findMp4DataBoxText(data, childStart, childEnd)
                }
                else -> null
            }
            if (found != null) return found

            offset = childEnd
        }
        return null
    }

    private fun findMp4DataBoxText(data: ByteArray, start: Int, end: Int): String? {
        var offset = start
        while (offset + 8 <= end) {
            val rawSize = readBigEndianUInt(data, offset)
            val type = String(data, offset + 4, 4, StandardCharsets.ISO_8859_1)
            var headerSize = 8L
            val totalSize = when (rawSize) {
                0L -> (end - offset).toLong()
                1L -> {
                    if (offset + 16 > end) return null
                    headerSize = 16L
                    readBigEndianLong(data, offset + 8)
                }
                else -> rawSize
            }
            if (totalSize < headerSize || offset.toLong() + totalSize > end.toLong()) return null
            val payloadStart = (offset + headerSize).toInt()
            val payloadEnd = (offset + totalSize).toInt()
            if (type == "data" && payloadEnd - payloadStart > 8) {
                val dataTypeIndicator = readBigEndianInt(data, payloadStart)
                // Type 1 = UTF-8 text; Type 2 = UTF-16BE text.
                val textStart = payloadStart + 8
                val textLen = payloadEnd - textStart
                val charset = when (dataTypeIndicator and 0xFF) {
                    2 -> StandardCharsets.UTF_16BE
                    else -> StandardCharsets.UTF_8
                }
                val text = String(data, textStart, textLen, charset).trim()
                if (text.isNotEmpty()) return text
            }
            offset = payloadEnd
        }
        return null
    }

    private data class Mp4BoxHeader(val type: String, val payloadSize: Long)

    private fun readMp4BoxHeader(stream: InputStream): Mp4BoxHeader? {
        val header = readExact(stream, 8) ?: return null
        val size32 = readBigEndianUInt(header, 0)
        val type = String(header, 4, 4, StandardCharsets.ISO_8859_1)
        return when (size32) {
            0L -> null
            1L -> {
                val ext = readExact(stream, 8) ?: return null
                val size64 = readBigEndianLong(ext, 0)
                if (size64 < 16L) return null
                Mp4BoxHeader(type, size64 - 16L)
            }
            else -> {
                if (size32 < 8L) return null
                Mp4BoxHeader(type, size32 - 8L)
            }
        }
    }

    private fun isFlacMagic(bytes: ByteArray, length: Int): Boolean =
        length >= 4 &&
            bytes[0] == 'f'.code.toByte() &&
            bytes[1] == 'L'.code.toByte() &&
            bytes[2] == 'a'.code.toByte() &&
            bytes[3] == 'C'.code.toByte()

    private fun isId3Magic(bytes: ByteArray, length: Int): Boolean =
        length >= 3 &&
            bytes[0] == 'I'.code.toByte() &&
            bytes[1] == 'D'.code.toByte() &&
            bytes[2] == '3'.code.toByte()

    private fun isOggMagic(bytes: ByteArray, length: Int): Boolean =
        length >= 4 &&
            bytes[0] == 'O'.code.toByte() &&
            bytes[1] == 'g'.code.toByte() &&
            bytes[2] == 'g'.code.toByte() &&
            bytes[3] == 'S'.code.toByte()

    private fun isMp4Header(bytes: ByteArray, length: Int): Boolean =
        length >= 8 &&
            bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()

    private fun id3Charset(encoding: Int): Charset? = when (encoding) {
        0 -> StandardCharsets.ISO_8859_1
        1 -> StandardCharsets.UTF_16
        2 -> StandardCharsets.UTF_16BE
        3 -> StandardCharsets.UTF_8
        else -> null
    }

    private fun decodeId3Text(
        data: ByteArray,
        offset: Int,
        length: Int,
        encoding: Int,
        charset: Charset,
    ): String {
        if (length <= 0) return ""
        if (encoding == 1 && length >= 2) {
            val b0 = data[offset].toInt() and 0xFF
            val b1 = data[offset + 1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) {
                return String(data, offset + 2, length - 2, StandardCharsets.UTF_16LE)
            }
            if (b0 == 0xFE && b1 == 0xFF) {
                return String(data, offset + 2, length - 2, StandardCharsets.UTF_16BE)
            }
        }
        return String(data, offset, length, charset)
    }

    private fun findTerminator(data: ByteArray, start: Int, terminatorSize: Int): Int {
        if (terminatorSize == 2) {
            var i = start
            while (i + 1 < data.size) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) return i
                i += 2
            }
            return -1
        }
        for (i in start until data.size) {
            if (data[i] == 0.toByte()) return i
        }
        return -1
    }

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

    private fun readSyncsafeInt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0x7F) shl 21) or
            ((data[offset + 1].toInt() and 0x7F) shl 14) or
            ((data[offset + 2].toInt() and 0x7F) shl 7) or
            (data[offset + 3].toInt() and 0x7F)

    private fun readLittleEndianInt(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun readBigEndianInt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    private fun readBigEndianUInt(data: ByteArray, offset: Int): Long =
        readBigEndianInt(data, offset).toLong() and 0xFFFFFFFFL

    private fun readBigEndianLong(data: ByteArray, offset: Int): Long {
        var result = 0L
        for (i in 0 until 8) {
            result = (result shl 8) or (data[offset + i].toLong() and 0xFFL)
        }
        return result
    }

    private fun readUpTo(stream: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val count = stream.read(buffer, total, buffer.size - total)
            if (count < 0) break
            total += count
        }
        return total
    }

    private fun readExact(stream: InputStream, count: Int): ByteArray? {
        if (count < 0) return null
        val buffer = ByteArray(count)
        var total = 0
        while (total < count) {
            val read = stream.read(buffer, total, count - total)
            if (read < 0) return null
            total += read
        }
        return buffer
    }

    private fun skipFully(stream: InputStream, bytesToSkip: Long): Boolean {
        if (bytesToSkip <= 0L) return true
        var remaining = bytesToSkip
        val scratch = ByteArray(4096)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val toRead = minOf(remaining, scratch.size.toLong()).toInt()
                val read = stream.read(scratch, 0, toRead)
                if (read < 0) {
                    throw EOFException("Unexpected EOF while skipping bytes")
                }
                remaining -= read.toLong()
            }
        }
        return true
    }
}
