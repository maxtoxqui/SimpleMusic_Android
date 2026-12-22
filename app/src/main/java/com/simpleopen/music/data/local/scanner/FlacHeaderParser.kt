package com.simpleopen.music.data.local.scanner

import java.io.EOFException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

data class FlacMetadata(
    val sampleRateHz: Int,
    val bitDepth: Int,
    val channels: Int,
    val totalSamples: Long,
    val durationMs: Long,
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    val discNumber: Int? = null,
    val trackNumber: Int? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
)

/**
 * Pure-Kotlin binary parser for FLAC STREAMINFO and VORBIS_COMMENT metadata blocks.
 * Reads directly from an [InputStream] with strict bounds checks and zero native dependencies.
 */
object FlacHeaderParser {
    private const val BLOCK_TYPE_STREAMINFO = 0
    private const val BLOCK_TYPE_VORBIS_COMMENT = 4
    private const val BLOCK_TYPE_INVALID = 127
    private const val STREAMINFO_MIN_LENGTH = 34
    private const val MAX_VORBIS_COMMENT_BYTES = 2 * 1024 * 1024 // 2 MiB safety cap
    private const val MAX_ID3V2_SKIP_BYTES = 16L * 1024 * 1024 // 16 MiB safety cap
    private const val MAX_METADATA_BLOCKS = 128

    private val YEAR_REGEX = Regex("""\b(\d{4})\b""")
    private val GAIN_REGEX = Regex("""([+-]?\d+(?:[.,]\d+)?)""")

    fun parse(inputStream: InputStream): FlacMetadata? {
        return try {
            val magic = readExact(inputStream, 4) ?: return null
            val flacMagic = if (magic[0] == 'I'.code.toByte() &&
                magic[1] == 'D'.code.toByte() &&
                magic[2] == '3'.code.toByte()
            ) {
                // Skip optional prepended ID3v2 header (10 bytes total; we already read 4)
                val restOfId3Header = readExact(inputStream, 6) ?: return null
                // Syncsafe 28-bit size is in ID3 header bytes 6..9 (indices 2..5 of restOfId3Header)
                val id3Size = ((restOfId3Header[2].toInt() and 0x7F) shl 21) or
                    ((restOfId3Header[3].toInt() and 0x7F) shl 14) or
                    ((restOfId3Header[4].toInt() and 0x7F) shl 7) or
                    (restOfId3Header[5].toInt() and 0x7F)
                val hasFooter = (restOfId3Header[1].toInt() and 0x10) != 0
                val totalSkip = id3Size.toLong() + if (hasFooter) 10L else 0L
                if (totalSkip < 0L || totalSkip > MAX_ID3V2_SKIP_BYTES) return null
                if (!skipFully(inputStream, totalSkip)) return null
                readExact(inputStream, 4) ?: return null
            } else {
                magic
            }

            if (flacMagic[0] != 'f'.code.toByte() ||
                flacMagic[1] != 'L'.code.toByte() ||
                flacMagic[2] != 'a'.code.toByte() ||
                flacMagic[3] != 'C'.code.toByte()
            ) {
                return null
            }

            var streamInfo: StreamInfo? = null
            var vorbisTags: Map<String, String> = emptyMap()
            var foundVorbisComment = false
            var isLastBlock = false
            var blockCount = 0

            while (!isLastBlock && blockCount < MAX_METADATA_BLOCKS) {
                blockCount++
                val header = readExact(inputStream, 4) ?: break
                val firstByte = header[0].toInt() and 0xFF
                isLastBlock = (firstByte and 0x80) != 0
                val blockType = firstByte and 0x7F
                if (blockType == BLOCK_TYPE_INVALID) break

                val blockLength = ((header[1].toInt() and 0xFF) shl 16) or
                    ((header[2].toInt() and 0xFF) shl 8) or
                    (header[3].toInt() and 0xFF)

                when (blockType) {
                    BLOCK_TYPE_STREAMINFO -> {
                        if (blockLength < STREAMINFO_MIN_LENGTH) return null
                        val data = readExact(inputStream, blockLength) ?: return null
                        streamInfo = parseStreamInfo(data)
                    }

                    BLOCK_TYPE_VORBIS_COMMENT -> {
                        if (blockLength in 8..MAX_VORBIS_COMMENT_BYTES) {
                            val data = readExact(inputStream, blockLength) ?: break
                            vorbisTags = parseVorbisComment(data)
                        } else {
                            if (!skipFully(inputStream, blockLength.toLong())) break
                        }
                        foundVorbisComment = true
                    }

                    else -> {
                        if (!skipFully(inputStream, blockLength.toLong())) break
                    }
                }

                // Stop before skipping large trailing PICTURE / PADDING blocks once we have what we need
                if (streamInfo != null && foundVorbisComment) {
                    break
                }
            }

            val info = streamInfo ?: return null
            val durationMs = if (info.sampleRateHz > 0 && info.totalSamples > 0L) {
                (info.totalSamples * 1000L) / info.sampleRateHz.toLong()
            } else {
                0L
            }

            FlacMetadata(
                sampleRateHz = info.sampleRateHz,
                bitDepth = info.bitDepth,
                channels = info.channels,
                totalSamples = info.totalSamples,
                durationMs = durationMs,
                replayGainTrackDb = parseReplayGainDb(vorbisTags["REPLAYGAIN_TRACK_GAIN"]),
                replayGainAlbumDb = parseReplayGainDb(vorbisTags["REPLAYGAIN_ALBUM_GAIN"]),
                albumArtist = vorbisTags["ALBUMARTIST"]
                    ?: vorbisTags["ALBUM_ARTIST"]
                    ?: vorbisTags["ALBUM ARTIST"],
                genre = vorbisTags["GENRE"],
                year = parseYear(vorbisTags["DATE"] ?: vorbisTags["YEAR"]),
                discNumber = parseNumberPrefix(vorbisTags["DISCNUMBER"] ?: vorbisTags["DISC"]),
                trackNumber = parseNumberPrefix(vorbisTags["TRACKNUMBER"] ?: vorbisTags["TRACK"]),
                title = vorbisTags["TITLE"],
                artist = vorbisTags["ARTIST"],
                album = vorbisTags["ALBUM"],
            )
        } catch (_: Exception) {
            null
        }
    }

    private data class StreamInfo(
        val sampleRateHz: Int,
        val channels: Int,
        val bitDepth: Int,
        val totalSamples: Long,
    )

    private fun parseStreamInfo(data: ByteArray): StreamInfo? {
        if (data.size < STREAMINFO_MIN_LENGTH) return null
        val b10 = data[10].toInt() and 0xFF
        val b11 = data[11].toInt() and 0xFF
        val b12 = data[12].toInt() and 0xFF
        val b13 = data[13].toInt() and 0xFF
        val b14 = data[14].toInt() and 0xFF
        val b15 = data[15].toInt() and 0xFF
        val b16 = data[16].toInt() and 0xFF
        val b17 = data[17].toInt() and 0xFF

        val sampleRateHz = (b10 shl 12) or (b11 shl 4) or (b12 ushr 4)
        val channels = ((b12 and 0x0E) ushr 1) + 1
        val bitDepth = (((b12 and 0x01) shl 4) or (b13 ushr 4)) + 1
        val totalSamples = ((b13.toLong() and 0x0FL) shl 32) or
            (b14.toLong() shl 24) or
            (b15.toLong() shl 16) or
            (b16.toLong() shl 8) or
            b17.toLong()

        if (sampleRateHz <= 0 || bitDepth <= 0) return null
        return StreamInfo(
            sampleRateHz = sampleRateHz,
            channels = channels,
            bitDepth = bitDepth,
            totalSamples = totalSamples,
        )
    }

    private fun parseVorbisComment(data: ByteArray): Map<String, String> {
        val tags = LinkedHashMap<String, String>()
        var offset = 0

        if (offset + 4 > data.size) return tags
        val vendorLength = readLittleEndianInt(data, offset)
        offset += 4
        if (vendorLength < 0 || offset.toLong() + vendorLength.toLong() > data.size.toLong()) {
            return tags
        }
        offset += vendorLength

        if (offset + 4 > data.size) return tags
        val commentCount = readLittleEndianInt(data, offset)
        offset += 4
        if (commentCount < 0) return tags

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
                if (key.isNotEmpty() && value.isNotEmpty() && !tags.containsKey(key)) {
                    tags[key] = value
                }
            }
        }
        return tags
    }

    private fun readLittleEndianInt(data: ByteArray, offset: Int): Int {
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
    }

    internal fun parseReplayGainDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val match = GAIN_REGEX.find(raw.trim()) ?: return null
        return match.groupValues[1].replace(',', '.').toFloatOrNull()
    }

    internal fun parseYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val match = YEAR_REGEX.find(raw.trim()) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it in 1000..2999 }
    }

    internal fun parseNumberPrefix(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val beforeSlash = raw.trim().substringBefore('/').trim()
        return beforeSlash.toIntOrNull()?.takeIf { it > 0 }
    }

    private fun readExact(inputStream: InputStream, count: Int): ByteArray? {
        if (count < 0) return null
        val buffer = ByteArray(count)
        var readTotal = 0
        while (readTotal < count) {
            val bytesRead = inputStream.read(buffer, readTotal, count - readTotal)
            if (bytesRead < 0) return null
            readTotal += bytesRead
        }
        return buffer
    }

    private fun skipFully(inputStream: InputStream, bytesToSkip: Long): Boolean {
        if (bytesToSkip <= 0L) return true
        var remaining = bytesToSkip
        val scratch = ByteArray(4096)
        while (remaining > 0L) {
            val skipped = inputStream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val toRead = minOf(remaining, scratch.size.toLong()).toInt()
                val read = inputStream.read(scratch, 0, toRead)
                if (read < 0) {
                    throw EOFException("Unexpected EOF while skipping FLAC metadata block")
                }
                remaining -= read.toLong()
            }
        }
        return true
    }
}
