package com.simpleopen.music.data.local.playlist

import com.simpleopen.music.domain.model.Track
import java.io.ByteArrayOutputStream
import java.text.Normalizer
import java.util.Locale

data class M3uEntry(
    val location: String,
    val durationSeconds: Int? = null,
    val artist: String? = null,
    val title: String? = null,
    val rawDisplayTitle: String? = null,
)

/**
 * Pure-Kotlin `#EXTM3U` / `.m3u8` exporter, parser, and library track matcher.
 */
object M3uPlaylistCodec {

    private const val HEADER_EXTM3U = "#EXTM3U"
    private const val PREFIX_PLAYLIST = "#PLAYLIST:"
    private const val PREFIX_EXTINF = "#EXTINF:"
    private val TRACK_NUMBER_PREFIX_REGEX = Regex("^\\d{1,3}\\s*[-._)]\\s+")
    private val SPACE_TRACK_NUMBER_PREFIX_REGEX = Regex("^\\d{1,2}\\s+")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val COMBINING_MARKS_REGEX = Regex("\\p{Mn}+")

    fun export(playlistName: String, tracks: List<Track>): String = buildString {
        appendLine(HEADER_EXTM3U)
        val cleanName = sanitizeSingleLine(playlistName)
        if (cleanName.isNotEmpty()) {
            append(PREFIX_PLAYLIST)
            appendLine(cleanName)
        }
        for (track in tracks) {
            val seconds = (track.durationMs / 1_000L).toInt().coerceAtLeast(0)
            val artist = sanitizeSingleLine(track.artistName)
            val title = sanitizeSingleLine(track.title)
            val display = if (artist.isNotEmpty()) "$artist - $title" else title
            append(PREFIX_EXTINF)
            append(seconds)
            append(',')
            appendLine(display)

            val location = track.localPath?.takeIf { it.isNotBlank() }
                ?: track.localUri?.takeIf { it.isNotBlank() }
                ?: title
            appendLine(sanitizeSingleLine(location))
        }
    }

    fun parsePlaylistName(content: String): String? {
        val cleaned = content.removePrefix("\uFEFF")
        for (rawLine in cleaned.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith(PREFIX_PLAYLIST, ignoreCase = true)) {
                return line.substring(PREFIX_PLAYLIST.length).trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    fun parse(content: String): List<M3uEntry> {
        val cleaned = content.removePrefix("\uFEFF")
        val entries = mutableListOf<M3uEntry>()
        var pendingDuration: Int? = null
        var pendingArtist: String? = null
        var pendingTitle: String? = null
        var pendingRawDisplay: String? = null

        for (rawLine in cleaned.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#")) {
                if (line.startsWith(PREFIX_EXTINF, ignoreCase = true)) {
                    val payload = line.substring(PREFIX_EXTINF.length)
                    val commaIdx = payload.indexOf(',')
                    val durationPart = if (commaIdx >= 0) payload.substring(0, commaIdx) else payload
                    val durationToken = durationPart.trim().takeWhile { ch ->
                        ch == '-' || ch == '+' || ch.isDigit() || ch == '.'
                    }
                    pendingDuration = durationToken.toDoubleOrNull()?.toInt()

                    val displayTitle = if (commaIdx >= 0) {
                        payload.substring(commaIdx + 1).trim().takeIf { it.isNotEmpty() }
                    } else {
                        null
                    }
                    pendingRawDisplay = displayTitle
                    if (displayTitle != null) {
                        val sepIdx = displayTitle.indexOf(" - ")
                        if (sepIdx > 0) {
                            pendingArtist = displayTitle.substring(0, sepIdx).trim().takeIf { it.isNotEmpty() }
                            pendingTitle = displayTitle.substring(sepIdx + 3).trim().takeIf { it.isNotEmpty() }
                        } else {
                            pendingArtist = null
                            pendingTitle = displayTitle
                        }
                    } else {
                        pendingArtist = null
                        pendingTitle = null
                    }
                }
                continue
            }

            entries += M3uEntry(
                location = line,
                durationSeconds = pendingDuration,
                artist = pendingArtist,
                title = pendingTitle,
                rawDisplayTitle = pendingRawDisplay,
            )
            pendingDuration = null
            pendingArtist = null
            pendingTitle = null
            pendingRawDisplay = null
        }

        return entries
    }

    fun matchEntriesToTracks(
        entries: List<M3uEntry>,
        libraryTracks: List<Track>,
    ): List<Track> {
        if (entries.isEmpty() || libraryTracks.isEmpty()) return emptyList()

        val tracksByNormalizedPath = LinkedHashMap<String, Track>(libraryTracks.size * 2)
        val tracksByNormalizedUri = LinkedHashMap<String, Track>(libraryTracks.size)
        val tracksByFilename = LinkedHashMap<String, MutableList<Track>>()
        val tracksByArtistTitle = LinkedHashMap<String, MutableList<Track>>()
        val tracksByNormalizedTitle = LinkedHashMap<String, MutableList<Track>>()
        val pathIndex = ArrayList<Pair<String, Track>>(libraryTracks.size)

        for (track in libraryTracks) {
            track.localPath?.takeIf { it.isNotBlank() }?.let { rawPath ->
                val normPath = normalizeLocationPath(rawPath)
                if (normPath.isNotEmpty()) {
                    tracksByNormalizedPath.putIfAbsent(normPath, track)
                    pathIndex += normPath to track
                    val filename = extractFilename(normPath)
                    if (filename.isNotEmpty()) {
                        tracksByFilename.getOrPut(filename) { mutableListOf() }.add(track)
                    }
                }
            }
            track.localUri?.takeIf { it.isNotBlank() }?.let { rawUri ->
                val normUri = normalizeLocationPath(rawUri)
                if (normUri.isNotEmpty()) {
                    tracksByNormalizedUri.putIfAbsent(normUri, track)
                    val filename = extractFilename(normUri)
                    if (filename.isNotEmpty() && track.localPath.isNullOrBlank()) {
                        tracksByFilename.getOrPut(filename) { mutableListOf() }.add(track)
                    }
                }
            }

            val normArtist = normalizeText(track.artistName)
            val normTitle = normalizeText(track.title.ifBlank { track.normalizedTitle })
            if (normTitle.isNotEmpty()) {
                tracksByNormalizedTitle.getOrPut(normTitle) { mutableListOf() }.add(track)
                if (normArtist.isNotEmpty()) {
                    val key = "$normArtist|$normTitle"
                    tracksByArtistTitle.getOrPut(key) { mutableListOf() }.add(track)
                }
            }
        }

        val matched = ArrayList<Track>(entries.size)
        for (entry in entries) {
            val found = matchSingleEntry(
                entry = entry,
                tracksByNormalizedPath = tracksByNormalizedPath,
                tracksByNormalizedUri = tracksByNormalizedUri,
                pathIndex = pathIndex,
                tracksByFilename = tracksByFilename,
                tracksByArtistTitle = tracksByArtistTitle,
                tracksByNormalizedTitle = tracksByNormalizedTitle,
            )
            if (found != null) {
                matched += found
            }
        }
        return matched
    }

    private fun matchSingleEntry(
        entry: M3uEntry,
        tracksByNormalizedPath: Map<String, Track>,
        tracksByNormalizedUri: Map<String, Track>,
        pathIndex: List<Pair<String, Track>>,
        tracksByFilename: Map<String, List<Track>>,
        tracksByArtistTitle: Map<String, List<Track>>,
        tracksByNormalizedTitle: Map<String, List<Track>>,
    ): Track? {
        val normLocation = normalizeLocationPath(entry.location)

        // 1. Exact normalized path or URI match
        if (normLocation.isNotEmpty()) {
            tracksByNormalizedPath[normLocation]?.let { return it }
            tracksByNormalizedUri[normLocation]?.let { return it }

            // 2. Relative path suffix match (e.g. "Artist/Album/01.flac" or "../Album/01.flac")
            val relativeSuffix = stripRelativeSegments(normLocation)
            if (relativeSuffix.contains('/')) {
                val suffixWithSlash = "/$relativeSuffix"
                val suffixMatch = pathIndex.firstOrNull { (trackPath, _) ->
                    trackPath == relativeSuffix || trackPath.endsWith(suffixWithSlash)
                }
                if (suffixMatch != null) return suffixMatch.second
            }

            // 3. Exact filename match (disambiguated by artist/title/duration if multiple)
            val filename = extractFilename(normLocation)
            if (filename.isNotEmpty()) {
                val candidates = tracksByFilename[filename]
                if (!candidates.isNullOrEmpty()) {
                    return disambiguateCandidates(candidates, entry)
                }
            }
        }

        // 4. Parsed #EXTINF "Artist - Title" match
        val normEntryArtist = entry.artist?.let(::normalizeText).orEmpty()
        val normEntryTitle = entry.title?.let(::normalizeText).orEmpty()
        if (normEntryArtist.isNotEmpty() && normEntryTitle.isNotEmpty()) {
            tracksByArtistTitle["$normEntryArtist|$normEntryTitle"]?.let { candidates ->
                return disambiguateCandidates(candidates, entry)
            }
        }

        // 5. Normalized title fallback (#EXTINF title -> rawDisplayTitle -> location stem)
        if (normEntryTitle.isNotEmpty()) {
            tracksByNormalizedTitle[normEntryTitle]?.let { candidates ->
                return disambiguateCandidates(candidates, entry)
            }
        }

        val normRawDisplay = entry.rawDisplayTitle?.let(::normalizeText).orEmpty()
        if (normRawDisplay.isNotEmpty() && normRawDisplay != normEntryTitle) {
            tracksByNormalizedTitle[normRawDisplay]?.let { candidates ->
                return disambiguateCandidates(candidates, entry)
            }
        }

        // 6. Filename stem / bare location title fallback (e.g. "01 - Track Name.flac", "01 Track Name.flac", or bare title)
        val stem = extractFilenameStem(normLocation)
        if (stem.isNotEmpty()) {
            val rawStemNorm = normalizeText(stem)
            if (rawStemNorm.isNotEmpty()) {
                tracksByNormalizedTitle[rawStemNorm]?.let { candidates ->
                    return disambiguateCandidates(candidates, entry)
                }
            }
            val cleanedStem = stem.replace(TRACK_NUMBER_PREFIX_REGEX, "")
            val normStem = normalizeText(cleanedStem)
            if (normStem.isNotEmpty() && normStem != rawStemNorm) {
                tracksByNormalizedTitle[normStem]?.let { candidates ->
                    return disambiguateCandidates(candidates, entry)
                }
            }
            val spaceCleanedStem = stem.replace(SPACE_TRACK_NUMBER_PREFIX_REGEX, "")
            val normSpaceStem = normalizeText(spaceCleanedStem)
            if (normSpaceStem.isNotEmpty() && normSpaceStem != rawStemNorm && normSpaceStem != normStem) {
                tracksByNormalizedTitle[normSpaceStem]?.let { candidates ->
                    return disambiguateCandidates(candidates, entry)
                }
            }
        }

        return null
    }

    private fun disambiguateCandidates(candidates: List<Track>, entry: M3uEntry): Track {
        if (candidates.size == 1) return candidates.first()

        val entryArtist = entry.artist?.let(::normalizeText).orEmpty()
        val entryTitle = entry.title?.let(::normalizeText).orEmpty()
        val entryDuration = entry.durationSeconds

        return candidates.maxBy { track ->
            var score = 0
            if (entryArtist.isNotEmpty() && normalizeText(track.artistName) == entryArtist) {
                score += 4
            }
            if (entryTitle.isNotEmpty() && normalizeText(track.title) == entryTitle) {
                score += 4
            }
            if (entryDuration != null && entryDuration > 0 && track.durationMs > 0L) {
                val trackSec = (track.durationMs / 1_000L).toInt()
                if (kotlin.math.abs(trackSec - entryDuration) <= 2) {
                    score += 2
                }
            }
            score
        }
    }

    internal fun normalizeLocationPath(raw: String): String {
        var value = raw.trim()
        if (value.isEmpty()) return ""

        // Decode percent-encoded sequences (e.g. %20, %C3%A9) while preserving literal '+'
        value = percentDecode(value)

        // Normalize Windows backslashes to forward slashes
        value = value.replace('\\', '/')

        // Strip file:// scheme prefix while keeping path
        if (value.startsWith("file://", ignoreCase = true)) {
            value = value.substring("file://".length)
            // Handle file:///C:/... or file://localhost/...
            if (value.startsWith("localhost/", ignoreCase = true)) {
                value = value.substring("localhost".length)
            }
        }

        // Strip Windows drive prefix like C:/ or /C:/
        value = value.replace(Regex("^/?[a-zA-Z]:/"), "/")

        // Collapse multiple slashes (except content:// or http:// scheme prefixes)
        val schemeIdx = value.indexOf("://")
        value = if (schemeIdx > 0) {
            val scheme = value.substring(0, schemeIdx + 3).lowercase(Locale.ROOT)
            val rest = value.substring(schemeIdx + 3).replace(Regex("/+"), "/")
            scheme + rest
        } else {
            value.replace(Regex("/+"), "/").trimStart('/').trimEnd('/')
        }

        return value.lowercase(Locale.ROOT)
    }

    private fun stripRelativeSegments(normalizedPath: String): String {
        val segments = normalizedPath.split('/').filter { it.isNotEmpty() && it != "." }
        val resolved = ArrayDeque<String>()
        for (segment in segments) {
            if (segment == "..") {
                if (resolved.isNotEmpty()) resolved.removeLast()
            } else {
                resolved.addLast(segment)
            }
        }
        return resolved.joinToString("/")
    }

    private fun extractFilename(normalizedPath: String): String {
        val withoutQuery = normalizedPath.substringBefore('?').substringBefore('#')
        val segment = withoutQuery.substringAfterLast('/')
        // Handle SAF URIs where colon encodes path separator (e.g. primary:Music/01.flac)
        return segment.substringAfterLast(':').trim()
    }

    private fun extractFilenameStem(normalizedPath: String): String {
        val filename = extractFilename(normalizedPath)
        val dotIdx = filename.lastIndexOf('.')
        return if (dotIdx > 0 && filename.length - dotIdx <= 6) {
            filename.substring(0, dotIdx)
        } else {
            filename
        }
    }

    internal fun normalizeText(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val withoutAccents = COMBINING_MARKS_REGEX.replace(decomposed, "")
        return NON_ALNUM_REGEX.replace(withoutAccents.lowercase(Locale.ROOT), " ").trim()
    }

    private fun sanitizeSingleLine(value: String): String =
        value.replace("\r", " ").replace("\n", " ").trim()

    internal fun percentDecode(input: String): String {
        if (!input.contains('%')) return input
        val out = ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hi = hexValue(input[i + 1])
                val lo = hexValue(input[i + 2])
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            val bytes = ch.toString().toByteArray(Charsets.UTF_8)
            out.write(bytes)
            i++
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun hexValue(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
