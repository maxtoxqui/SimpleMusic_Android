package com.simpleopen.music.data.local.scanner

import com.simpleopen.music.domain.model.AppPreferences
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pure-Kotlin filter applying minimum track duration, folder whitelist, and folder blacklist rules.
 */
object ScannerFilter {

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
     * Normalizes filesystem paths, MediaStore relative paths, and SAF tree URIs into a canonical
     * lowercase forward-slash path for reliable folder boundary matching.
     */
    fun normalizePath(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""

        val decoded = if (trimmed.startsWith("content://", ignoreCase = true)) {
            extractPathFromSafUri(trimmed)
        } else {
            trimmed
        }

        return decoded
            .replace('\\', '/')
            .replace(Regex("/+"), "/")
            .trimEnd('/')
            .lowercase(Locale.US)
    }

    private fun extractPathFromSafUri(uriString: String): String {
        val decoded = runCatching {
            URLDecoder.decode(uriString, StandardCharsets.UTF_8.name())
        }.getOrDefault(uriString)

        val treeIndex = decoded.indexOf("/tree/")
        val documentIndex = decoded.indexOf("/document/")
        val marker = when {
            documentIndex >= 0 -> decoded.substring(documentIndex + "/document/".length)
            treeIndex >= 0 -> decoded.substring(treeIndex + "/tree/".length)
            else -> return decoded
        }

        val cleanSegment = marker.substringBefore('?')
        val colonIndex = cleanSegment.indexOf(':')
        if (colonIndex < 0) return cleanSegment

        val volume = cleanSegment.substring(0, colonIndex)
        val relative = cleanSegment.substring(colonIndex + 1).trimStart('/')
        val base = if (volume.equals("primary", ignoreCase = true)) {
            "/storage/emulated/0"
        } else {
            "/storage/$volume"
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
        val sdcardPrefix = "/sdcard/"
        if (absolutePath.startsWith(sdcardPrefix)) {
            return absolutePath.removePrefix(sdcardPrefix)
        }
        return ""
    }
}
