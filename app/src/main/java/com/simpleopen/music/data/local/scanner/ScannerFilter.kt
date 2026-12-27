package com.simpleopen.music.data.local.scanner

import com.simpleopen.music.domain.model.AppPreferences
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pure-Kotlin filter applying minimum track duration, folder whitelist, and folder blacklist rules.
 */
object ScannerFilter {

    private val STORAGE_VOLUME_PREFIX_REGEX = Regex("^/storage/[^/]+/")

    fun shouldInclude(
        path: String?,
        durationMs: Long,
        minDurationSeconds: Int = AppPreferences.DEFAULT_MIN_DURATION_SECONDS,
        whitelistedFolders: Set<String> = emptySet(),
        blacklistedFolders: Set<String> = emptySet(),
    ): Boolean {
        if (minDurationSeconds > 0 && durationMs < minDurationSeconds * 1000L) {
            return false
        }

        val normalizedFilePath = path?.takeIf { it.isNotBlank() }?.let(::normalizePath)

        val normalizedBlacklist = blacklistedFolders
            .asSequence()
            .map(::normalizePath)
            .filter { it.isNotEmpty() }
            .toList()

        if (normalizedBlacklist.isNotEmpty() && normalizedFilePath != null) {
            if (normalizedBlacklist.any { folder -> isPathInFolder(normalizedFilePath, folder) }) {
                return false
            }
        }

        val normalizedWhitelist = whitelistedFolders
            .asSequence()
            .map(::normalizePath)
            .filter { it.isNotEmpty() }
            .toList()

        if (normalizedWhitelist.isNotEmpty()) {
            if (normalizedFilePath == null) return false
            return normalizedWhitelist.any { folder -> isPathInFolder(normalizedFilePath, folder) }
        }

        return true
    }

    /**
     * Checks whether [path] falls inside any folder listed in [blacklistedFolders].
     */
    fun isBlacklisted(path: String?, blacklistedFolders: Set<String>): Boolean {
        if (blacklistedFolders.isEmpty() || path.isNullOrBlank()) return false
        val normalizedFilePath = normalizePath(path)
        if (normalizedFilePath.isEmpty()) return false
        return blacklistedFolders
            .asSequence()
            .map(::normalizePath)
            .filter { it.isNotEmpty() }
            .any { folder -> isPathInFolder(normalizedFilePath, folder) }
    }

    /**
     * Normalizes filesystem paths, MediaStore relative paths, and SAF tree URIs into a canonical
     * lowercase forward-slash path for reliable folder boundary matching.
     */
    fun normalizePath(raw: String): String {
        val lower = resolveCanonicalPath(raw)
            .trimEnd('/')
            .lowercase(Locale.US)
        return when {
            lower == "/sdcard" -> "/storage/emulated/0"
            lower.startsWith("/sdcard/") -> "/storage/emulated/0${lower.substring("/sdcard".length)}"
            else -> lower
        }
    }

    /**
     * Resolves a SAF URI or filesystem path into a human-readable forward-slash path
     * preserving original segment casing where possible.
     */
    fun formatDisplayPath(raw: String): String {
        val canonical = resolveCanonicalPath(raw).trimEnd('/')
        if (canonical.isEmpty()) return raw

        val lower = canonical.lowercase(Locale.US)
        return when {
            lower == "/storage/emulated/0" || lower == "/sdcard" -> "Internal Storage"
            lower.startsWith("/storage/emulated/0/") -> {
                val rel = canonical.substring("/storage/emulated/0/".length)
                "Internal Storage / ${rel.replace("/", " / ")}"
            }
            lower.startsWith("/sdcard/") -> {
                val rel = canonical.substring("/sdcard/".length)
                "Internal Storage / ${rel.replace("/", " / ")}"
            }
            lower.startsWith("/storage/") -> {
                val rest = canonical.substring("/storage/".length)
                val volume = rest.substringBefore('/')
                val rel = rest.substringAfter('/', missingDelimiterValue = "")
                if (rel.isEmpty()) "SD Card ($volume)" else "SD Card ($volume) / ${rel.replace("/", " / ")}"
            }
            else -> canonical
        }
    }

    /**
     * Extracts the parent directory path (forward-slash separated, original casing) from a track's
     * [localPath] or [localUri], returning null for remote-only tracks or unresolvable URIs.
     */
    fun extractDirectoryPath(localPath: String?, localUri: String?): String? {
        val candidate = localPath?.takeIf { it.isNotBlank() }
            ?: localUri?.takeIf { it.startsWith("content://", ignoreCase = true) || it.startsWith("file://", ignoreCase = true) }
            ?: return null

        val resolved = resolveCanonicalPath(candidate)
            .trimEnd('/')
        if (resolved.isEmpty()) return null

        // Ignore opaque MediaStore content URIs that don't expose directory hierarchy.
        if (resolved.startsWith("content://", ignoreCase = true)) {
            return null
        }

        val lastSlash = resolved.lastIndexOf('/')
        if (lastSlash < 0) return null
        val parent = resolved.substring(0, lastSlash).trimEnd('/')
        return parent.ifEmpty { "/" }
    }

    internal fun resolveCanonicalPath(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""

        val decoded = when {
            trimmed.startsWith("content://", ignoreCase = true) -> extractPathFromSafUri(trimmed)
            trimmed.startsWith("file://", ignoreCase = true) ->
                decodePercentEncoded(trimmed.substring("file://".length).substringBefore('?'))
            else -> trimmed
        }

        return decoded
            .replace('\\', '/')
            .replace(Regex("/+"), "/")
    }

    /**
     * Percent-decodes UTF-8 `%XX` sequences WITHOUT converting `+` into spaces (unlike `URLDecoder`).
     */
    internal fun decodePercentEncoded(input: String): String {
        if (!input.contains('%')) return input
        val out = ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hi = hexDigit(input[i + 1])
                val lo = hexDigit(input[i + 2])
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            val bytes = ch.toString().toByteArray(StandardCharsets.UTF_8)
            out.write(bytes)
            i++
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun extractPathFromSafUri(uriString: String): String {
        val decoded = decodePercentEncoded(uriString)

        val documentIndex = decoded.indexOf("/document/")
        val treeIndex = decoded.indexOf("/tree/")
        val marker = when {
            documentIndex >= 0 -> decoded.substring(documentIndex + "/document/".length)
            treeIndex >= 0 -> decoded.substring(treeIndex + "/tree/".length)
            else -> return decoded
        }

        val cleanSegment = marker.substringBefore('?').trim()
        if (cleanSegment.isEmpty()) return ""

        // Downloads provider raw path: "raw:/storage/emulated/0/Download/Music"
        if (cleanSegment.startsWith("raw:", ignoreCase = true)) {
            val rawPath = cleanSegment.substring(4).trim()
            return if (rawPath.startsWith("/")) rawPath else "/$rawPath"
        }

        // Downloads provider root: "downloads" (no colon)
        if (cleanSegment.equals("downloads", ignoreCase = true)) {
            return "/storage/emulated/0/Download"
        }

        val colonIndex = cleanSegment.indexOf(':')
        if (colonIndex < 0) return cleanSegment

        val volume = cleanSegment.substring(0, colonIndex)
        val relative = cleanSegment.substring(colonIndex + 1).trimStart('/')
        val base = when {
            volume.equals("primary", ignoreCase = true) -> "/storage/emulated/0"
            volume.equals("home", ignoreCase = true) -> "/storage/emulated/0/Documents"
            else -> "/storage/$volume"
        }
        return if (relative.isEmpty()) base else "$base/$relative"
    }

    internal fun isPathInFolder(normalizedFilePath: String, normalizedFolder: String): Boolean {
        if (normalizedFolder.isEmpty() || normalizedFilePath.isEmpty()) return false

        // Direct match or strict directory boundary prefix match
        if (normalizedFilePath == normalizedFolder ||
            normalizedFilePath.startsWith("$normalizedFolder/")
        ) {
            return true
        }

        // Handle matching when one side is a MediaStore relative path (e.g. "music/rock")
        // and the other side is an absolute storage path (e.g. "/storage/emulated/0/music/rock/song.flac")
        if (!normalizedFolder.startsWith("/") && normalizedFilePath.startsWith("/")) {
            val marker = "/$normalizedFolder/"
            if (normalizedFilePath.contains(marker) || normalizedFilePath.endsWith("/$normalizedFolder")) {
                return true
            }
        }
        if (normalizedFolder.startsWith("/") && !normalizedFilePath.startsWith("/")) {
            // Root internal storage matches any relative MediaStore path
            if (normalizedFolder == "/storage/emulated/0" || normalizedFolder == "/sdcard") {
                return true
            }
            val strippedFolder = stripStoragePrefix(normalizedFolder)
            if (strippedFolder.isNotEmpty() &&
                (normalizedFilePath == strippedFolder || normalizedFilePath.startsWith("$strippedFolder/"))
            ) {
                return true
            }
        }
        return false
    }

    private fun stripStoragePrefix(absolutePath: String): String {
        val emulatedPrefix = "/storage/emulated/0/"
        if (absolutePath.startsWith(emulatedPrefix)) {
            return absolutePath.removePrefix(emulatedPrefix)
        }
        if (absolutePath == "/storage/emulated/0") {
            return ""
        }
        val sdcardPrefix = "/sdcard/"
        if (absolutePath.startsWith(sdcardPrefix)) {
            return absolutePath.removePrefix(sdcardPrefix)
        }
        if (absolutePath == "/sdcard") {
            return ""
        }
        val volumeMatch = STORAGE_VOLUME_PREFIX_REGEX.find(absolutePath)
        if (volumeMatch != null) {
            return absolutePath.removePrefix(volumeMatch.value)
        }
        return ""
    }
}
