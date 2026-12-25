package com.simpleopen.music.domain.lyrics

import com.simpleopen.music.domain.model.LyricLine
import com.simpleopen.music.domain.model.LyricWord
import com.simpleopen.music.domain.model.ParsedLyrics
import java.util.Locale

/**
 * Pure-Kotlin LRC parser, active-line/word binary search matcher, and `.lrc` serializer.
 *
 * Supports:
 * - Standard line-synced `[mm:ss.xx]`, `[mm:ss.xxx]`, `[mm:ss:xx]`, `[hh:mm:ss.xx]`
 * - Multiple timestamps on a single line (e.g., `[00:10.00][01:20.50]Chorus`)
 * - Enhanced word-level `<mm:ss.xx>` / `<mm:ss.xxx>` timestamps
 * - Metadata tags `[ti:]`, `[ar:]`, `[al:]`, `[offset:+/-ms]` (positive shifts lyrics earlier)
 * - Unsynced plain-text fallback when no line timestamps are present
 */
object LrcParser {

    private val METADATA_TAG_REGEX = Regex("""^\[([a-zA-Z]+):(.*)]$""")
    private val LEADING_TIMESTAMP_REGEX = Regex(
        """\[(?:(\d{1,2}):)?(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""",
    )
    private val WORD_TIMESTAMP_REGEX = Regex(
        """<(?:(\d{1,2}):)?(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""",
    )
    private val ANY_LINE_TIMESTAMP_REGEX = Regex(
        """\[(?:\d{1,2}:)?\d{1,3}:\d{2}(?:[.:]\d{1,3})?]""",
    )
    private val IGNORED_METADATA_KEYS = setOf("by", "re", "ve", "length", "au", "id", "tool", "la")

    fun hasSyncedTimestamps(rawContent: String): Boolean =
        ANY_LINE_TIMESTAMP_REGEX.containsMatchIn(rawContent)

    fun parse(rawContent: String): ParsedLyrics {
        val cleaned = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        if (cleaned.isBlank()) {
            return ParsedLyrics(lines = emptyList(), isSynced = false)
        }

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var offsetMs = 0L

        val rawLines = cleaned.split('\n')

        // First pass: extract metadata tags (including [offset:] which may appear anywhere).
        for (rawLine in rawLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            if (LEADING_TIMESTAMP_REGEX.find(trimmed)?.range?.first == 0) continue

            val metaMatch = METADATA_TAG_REGEX.matchEntire(trimmed) ?: continue
            val key = metaMatch.groupValues[1].lowercase(Locale.US)
            val value = metaMatch.groupValues[2].trim()
            when (key) {
                "ti" -> if (value.isNotEmpty() && title == null) title = value
                "ar" -> if (value.isNotEmpty() && artist == null) artist = value
                "al" -> if (value.isNotEmpty() && album == null) album = value
                "offset" -> value.toLongOrNull()?.let { offsetMs = it }
            }
        }

        val syncedEntries = ArrayList<Pair<Int, LyricLine>>()
        var orderCounter = 0

        for (rawLine in rawLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            // Consume one or more consecutive leading [mm:ss.xx] timestamps.
            var cursor = 0
            val timestamps = ArrayList<Long>()
            while (cursor < trimmed.length) {
                val match = LEADING_TIMESTAMP_REGEX.find(trimmed, cursor) ?: break
                if (match.range.first != cursor) break
                val rawMs = parseTimestampMatch(match)
                if (rawMs != null) {
                    timestamps += rawMs
                }
                cursor = match.range.last + 1
            }

            if (timestamps.isEmpty()) {
                // Skip pure metadata tags during line collection.
                val metaMatch = METADATA_TAG_REGEX.matchEntire(trimmed)
                if (metaMatch != null) {
                    val key = metaMatch.groupValues[1].lowercase(Locale.US)
                    if (key in IGNORED_METADATA_KEYS || key in setOf("ti", "ar", "al", "offset")) {
                        continue
                    }
                }
                continue
            }

            val remainder = trimmed.substring(cursor).trimStart()
            val hasWordTags = WORD_TIMESTAMP_REGEX.containsMatchIn(remainder)

            for (rawLineMs in timestamps) {
                val effectiveLineMs = (rawLineMs - offsetMs).coerceAtLeast(0L)
                if (hasWordTags) {
                    val words = parseWordSyncedLine(
                        remainder = remainder,
                        lineTimestampMs = rawLineMs,
                        offsetMs = offsetMs,
                    )
                    val assembledText = words.joinToString(separator = "") { it.text }.trim()
                    syncedEntries += orderCounter++ to LyricLine(
                        timestampMs = effectiveLineMs,
                        text = assembledText,
                        words = words,
                    )
                } else {
                    syncedEntries += orderCounter++ to LyricLine(
                        timestampMs = effectiveLineMs,
                        text = remainder.trim(),
                    )
                }
            }
        }

        if (syncedEntries.isNotEmpty()) {
            val sortedLines = syncedEntries
                .sortedWith(compareBy<Pair<Int, LyricLine>> { it.second.timestampMs }.thenBy { it.first })
                .map { it.second }
            return ParsedLyrics(
                lines = sortedLines,
                isSynced = true,
                title = title,
                artist = artist,
                album = album,
                offsetMs = offsetMs,
            )
        }

        // Unsynced fallback: keep non-empty, non-metadata lines in order.
        val plainLines = ArrayList<LyricLine>()
        for (rawLine in rawLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val metaMatch = METADATA_TAG_REGEX.matchEntire(trimmed)
            if (metaMatch != null) {
                val key = metaMatch.groupValues[1].lowercase(Locale.US)
                if (key in IGNORED_METADATA_KEYS || key in setOf("ti", "ar", "al", "offset")) {
                    continue
                }
            }
            plainLines += LyricLine(timestampMs = 0L, text = trimmed)
        }

        return ParsedLyrics(
            lines = plainLines,
            isSynced = false,
            title = title,
            artist = artist,
            album = album,
            offsetMs = offsetMs,
        )
    }

    private fun parseWordSyncedLine(
        remainder: String,
        lineTimestampMs: Long,
        offsetMs: Long,
    ): List<LyricWord> {
        val matches = WORD_TIMESTAMP_REGEX.findAll(remainder).toList()
        if (matches.isEmpty()) return emptyList()

        val words = ArrayList<LyricWord>(matches.size + 1)
        val firstStart = matches.first().range.first
        if (firstStart > 0) {
            val leadingText = remainder.substring(0, firstStart)
            if (leadingText.isNotEmpty()) {
                words += LyricWord(
                    timestampMs = (lineTimestampMs - offsetMs).coerceAtLeast(0L),
                    text = leadingText,
                )
            }
        }

        for (i in matches.indices) {
            val current = matches[i]
            val rawWordMs = parseTimestampMatch(current) ?: continue
            val effectiveWordMs = (rawWordMs - offsetMs).coerceAtLeast(0L)
            val textStart = current.range.last + 1
            val textEnd = if (i + 1 < matches.size) matches[i + 1].range.first else remainder.length
            val segment = remainder.substring(textStart, textEnd)
            if (segment.isNotEmpty()) {
                words += LyricWord(
                    timestampMs = effectiveWordMs,
                    text = segment,
                )
            }
        }
        return words
    }

    private fun parseTimestampMatch(match: MatchResult): Long? {
        val hoursGroup = match.groupValues[1]
        val hours = if (hoursGroup.isNotEmpty()) hoursGroup.toLongOrNull() ?: return null else 0L
        val minutes = match.groupValues[2].toLongOrNull() ?: return null
        val seconds = match.groupValues[3].toLongOrNull() ?: return null
        val fractionGroup = match.groupValues[4]
        val millis = when (fractionGroup.length) {
            0 -> 0L
            1 -> (fractionGroup.toLongOrNull() ?: return null) * 100L
            2 -> (fractionGroup.toLongOrNull() ?: return null) * 10L
            else -> fractionGroup.substring(0, 3).toLongOrNull() ?: return null
        }
        return ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis
    }

    /**
     * Binary-searches the index of the currently active lyric line at [positionMs].
     * Returns `-1` for unsynced/empty lyrics or before the first line timestamp.
     */
    fun findActiveLineIndex(lyrics: ParsedLyrics, positionMs: Long): Int {
        val lines = lyrics.lines
        if (!lyrics.isSynced || lines.isEmpty() || positionMs < lines.first().timestampMs) {
            return -1
        }
        var low = 0
        var high = lines.lastIndex
        var result = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timestampMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    /**
     * Returns the index of the active word inside an enhanced word-synced [line],
     * or `-1` if the line has no word timings or [positionMs] precedes the first word.
     */
    fun findActiveWordIndex(line: LyricLine, positionMs: Long): Int {
        val words = line.words
        if (words.isEmpty() || positionMs < words.first().timestampMs) {
            return -1
        }
        var low = 0
        var high = words.lastIndex
        var result = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (words[mid].timestampMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    /**
     * Formats [ms] as standard LRC timestamp `[mm:ss.xx]` using centiseconds.
     */
    fun formatTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val centiseconds = (clamped % 1000L) / 10L
        return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centiseconds)
    }

    private fun formatWordTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val centiseconds = (clamped % 1000L) / 10L
        return String.format(Locale.US, "<%02d:%02d.%02d>", minutes, seconds, centiseconds)
    }

    /**
     * Formats lyrics into a clean `.lrc` file string, preserving valid synced [rawLrc] verbatim
     * (only prepending missing `[ti:]`/`[ar:]`/`[al:]` headers when helpful).
     */
    fun formatLrc(
        lyrics: ParsedLyrics,
        rawLrc: String? = null,
        trackTitle: String? = null,
        trackArtist: String? = null,
        trackAlbum: String? = null,
    ): String {
        val normalizedRaw = rawLrc
            ?.removePrefix("\uFEFF")
            ?.replace("\r\n", "\n")
            ?.replace('\r', '\n')
            ?.trim()

        if (!normalizedRaw.isNullOrEmpty() && parse(normalizedRaw).isSynced) {
            val existingLines = normalizedRaw.lines().map { it.trim() }
            val hasTitle = existingLines.any { it.startsWith("[ti:", ignoreCase = true) }
            val hasArtist = existingLines.any { it.startsWith("[ar:", ignoreCase = true) }
            val hasAlbum = existingLines.any { it.startsWith("[al:", ignoreCase = true) }

            return buildString {
                if (!hasTitle) {
                    val ti = (lyrics.title ?: trackTitle)?.trim()?.takeIf { it.isNotEmpty() }
                    if (ti != null) append("[ti:").append(sanitizeHeader(ti)).appendLine("]")
                }
                if (!hasArtist) {
                    val ar = (lyrics.artist ?: trackArtist)?.trim()?.takeIf { it.isNotEmpty() }
                    if (ar != null) append("[ar:").append(sanitizeHeader(ar)).appendLine("]")
                }
                if (!hasAlbum) {
                    val al = (lyrics.album ?: trackAlbum)?.trim()?.takeIf { it.isNotEmpty() }
                    if (al != null) append("[al:").append(sanitizeHeader(al)).appendLine("]")
                }
                append(normalizedRaw)
                append('\n')
            }
        }

        return buildString {
            val ti = (lyrics.title ?: trackTitle)?.trim()?.takeIf { it.isNotEmpty() }
            val ar = (lyrics.artist ?: trackArtist)?.trim()?.takeIf { it.isNotEmpty() }
            val al = (lyrics.album ?: trackAlbum)?.trim()?.takeIf { it.isNotEmpty() }

            if (ti != null) append("[ti:").append(sanitizeHeader(ti)).appendLine("]")
            if (ar != null) append("[ar:").append(sanitizeHeader(ar)).appendLine("]")
            if (al != null) append("[al:").append(sanitizeHeader(al)).appendLine("]")
            appendLine("[by:Simple Music]")

            for (line in lyrics.lines) {
                if (lyrics.isSynced) {
                    append(formatTimestamp(line.timestampMs))
                    if (line.words.isNotEmpty()) {
                        for (word in line.words) {
                            append(formatWordTimestamp(word.timestampMs))
                            append(word.text)
                        }
                        append('\n')
                    } else {
                        appendLine(line.text)
                    }
                } else {
                    appendLine(line.text)
                }
            }
        }
    }

    private fun sanitizeHeader(value: String): String =
        value.replace("\r", " ").replace("\n", " ").replace("]", ")").trim()
}
