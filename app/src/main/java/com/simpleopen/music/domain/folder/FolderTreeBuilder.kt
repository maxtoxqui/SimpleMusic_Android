package com.simpleopen.music.domain.folder

import com.simpleopen.music.data.local.scanner.ScannerFilter
import com.simpleopen.music.domain.model.Track
import java.util.Locale

data class FolderBreadcrumb(
    val label: String,
    val path: String?,
    val isRoot: Boolean = false,
)

data class FolderEntry(
    val name: String,
    val fullPath: String,
    val recursiveTrackCount: Int,
    val directTrackCount: Int,
    val subfolderCount: Int,
)

data class FolderViewState(
    val currentPath: String?,
    val breadcrumbs: List<FolderBreadcrumb>,
    val subfolders: List<FolderEntry>,
    val directTracks: List<Track>,
    val recursiveTracks: List<Track>,
)

/**
 * Pure-Kotlin hierarchical folder tree builder over local and downloaded [Track] entries.
 * Online-only tracks without local storage paths are excluded.
 */
object FolderTreeBuilder {

    private val PRIMARY_ROOT_PREFIXES = listOf("/storage/emulated/0", "/sdcard")

    fun build(
        tracks: List<Track>,
        currentPath: String?,
    ): FolderViewState {
        // Resolve each local/downloaded track into normalized display segments.
        val resolvedTracks = tracks.mapNotNull { track ->
            val rawDir = ScannerFilter.extractDirectoryPath(track.localPath, track.localUri)
                ?: return@mapNotNull null
            val segments = toLogicalSegments(rawDir)
            if (segments.isEmpty()) return@mapNotNull null
            ResolvedTrack(
                track = track,
                segments = segments,
                canonicalPath = segments.joinToString("/"),
            )
        }

        if (resolvedTracks.isEmpty()) {
            return FolderViewState(
                currentPath = null,
                breadcrumbs = listOf(FolderBreadcrumb(label = "", path = null, isRoot = true)),
                subfolders = emptyList(),
                directTracks = emptyList(),
                recursiveTracks = emptyList(),
            )
        }

        val targetSegments = currentPath
            ?.split('/')
            ?.filter { it.isNotBlank() }
            .orEmpty()

        // Gracefully fall back to root if currentPath no longer contains any tracks.
        val effectiveSegments = if (
            targetSegments.isNotEmpty() &&
            resolvedTracks.any { startsWithSegments(it.segments, targetSegments) }
        ) {
            targetSegments
        } else {
            emptyList()
        }

        val effectivePath = effectiveSegments.takeIf { it.isNotEmpty() }?.joinToString("/")

        val breadcrumbs = buildList {
            add(FolderBreadcrumb(label = "", path = null, isRoot = true))
            var running = ""
            effectiveSegments.forEach { seg ->
                running = if (running.isEmpty()) seg else "$running/$seg"
                add(FolderBreadcrumb(label = seg, path = running, isRoot = false))
            }
        }

        val recursive = resolvedTracks.filter { startsWithSegments(it.segments, effectiveSegments) }
        val direct = recursive
            .filter { it.segments.size == effectiveSegments.size }
            .map { it.track }
            .sortedWith(trackComparator)

        val childBuckets = LinkedHashMap<String, MutableList<ResolvedTrack>>()
        val childDisplayNames = LinkedHashMap<String, String>()
        val childSubfolderKeys = LinkedHashMap<String, MutableSet<String>>()

        for (item in recursive) {
            if (item.segments.size > effectiveSegments.size) {
                val childName = item.segments[effectiveSegments.size]
                val childKey = childName.lowercase(Locale.US)
                childDisplayNames.putIfAbsent(childKey, childName)
                childBuckets.getOrPut(childKey) { mutableListOf() }.add(item)
                if (item.segments.size > effectiveSegments.size + 1) {
                    val grandchildKey = item.segments[effectiveSegments.size + 1].lowercase(Locale.US)
                    childSubfolderKeys.getOrPut(childKey) { mutableSetOf() }.add(grandchildKey)
                }
            }
        }

        val subfolders = childBuckets.entries
            .map { (key, bucket) ->
                val displayName = childDisplayNames[key] ?: key
                val fullPath = if (effectivePath == null) displayName else "$effectivePath/$displayName"
                val directCount = bucket.count { it.segments.size == effectiveSegments.size + 1 }
                FolderEntry(
                    name = displayName,
                    fullPath = fullPath,
                    recursiveTrackCount = bucket.size,
                    directTrackCount = directCount,
                    subfolderCount = childSubfolderKeys[key]?.size ?: 0,
                )
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

        val recursiveSorted = recursive
            .sortedWith(
                compareBy<ResolvedTrack, String>(String.CASE_INSENSITIVE_ORDER) { it.canonicalPath }
                    .thenComparing(compareBy(trackComparator) { it.track }),
            )
            .map { it.track }

        return FolderViewState(
            currentPath = effectivePath,
            breadcrumbs = breadcrumbs,
            subfolders = subfolders,
            directTracks = direct,
            recursiveTracks = recursiveSorted,
        )
    }

    fun parentPathOf(currentPath: String?): String? {
        if (currentPath.isNullOrBlank()) return null
        val segments = currentPath.split('/').filter { it.isNotBlank() }
        if (segments.size <= 1) return null
        return segments.dropLast(1).joinToString("/")
    }

    private fun toLogicalSegments(rawDir: String): List<String> {
        val cleaned = rawDir.replace('\\', '/').replace(Regex("/+"), "/").trimEnd('/')
        val lower = cleaned.lowercase(Locale.US)

        for (prefix in PRIMARY_ROOT_PREFIXES) {
            if (lower == prefix) return emptyList()
            if (lower.startsWith("$prefix/")) {
                return cleaned.substring(prefix.length + 1)
                    .split('/')
                    .filter { it.isNotBlank() }
            }
        }

        if (lower.startsWith("/storage/")) {
            val rest = cleaned.substring("/storage/".length)
            val volume = rest.substringBefore('/')
            val rel = rest.substringAfter('/', missingDelimiterValue = "")
            val parts = rel.split('/').filter { it.isNotBlank() }
            return if (volume.isNotBlank()) listOf("SD ($volume)") + parts else parts
        }

        return cleaned.trimStart('/').split('/').filter { it.isNotBlank() }
    }

    private fun startsWithSegments(candidate: List<String>, prefix: List<String>): Boolean {
        if (candidate.size < prefix.size) return false
        for (i in prefix.indices) {
            if (!candidate[i].equals(prefix[i], ignoreCase = true)) return false
        }
        return true
    }

    private data class ResolvedTrack(
        val track: Track,
        val segments: List<String>,
        val canonicalPath: String,
    )

    private val trackComparator: Comparator<Track> = compareBy<Track>(
        { it.discNumber ?: 1 },
        { it.trackNumber ?: Int.MAX_VALUE },
    ).thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
}
