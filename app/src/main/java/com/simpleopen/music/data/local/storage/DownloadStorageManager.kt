package com.simpleopen.music.data.local.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import coil3.SingletonImageLoader
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class SavedFile(
    val localUri: String,
    val localPath: String?,
    val relativePath: String,
    val fileName: String,
    val bytesWritten: Long,
)

/**
 * Manages bit-exact audio downloads to either public `Music/SimpleMusic/<Artist>/<Album>/` via
 * MediaStore (API 29+) or a user-selected persisted SAF [DocumentFile] tree, plus storage sizing
 * and artwork cache cleanup. Never transcodes or modifies downloaded bytes.
 */
@Singleton
class DownloadStorageManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * Pure-Kotlin helper generating a sanitized relative destination path of the form:
     * `SimpleMusic/<Artist>/<Album>/<01> - <Title>.<ext>` (or `<Title>.<ext>` when trackNumber
     * is absent or non-positive).
     */
    fun buildRelativeDestination(
        artist: String?,
        album: String?,
        trackNumber: Int?,
        title: String?,
        extension: String?,
    ): String = Companion.buildRelativeDestination(
        artist = artist,
        album = album,
        trackNumber = trackNumber,
        title = title,
        extension = extension,
    )

    /**
     * Streams raw untouched bytes from [inputStream] into either public
     * `Music/SimpleMusic/<Artist>/<Album>/` via MediaStore (`IS_PENDING = 1` -> `0`) when
     * [customFolderUri] is null, or into the user's persisted SAF [DocumentFile] tree when
     * [customFolderUri] is non-null.
     */
    fun writeDownloadedFile(
        inputStream: InputStream,
        artist: String?,
        album: String?,
        trackNumber: Int?,
        title: String?,
        extension: String?,
        mimeType: String?,
        customFolderUri: String? = null,
        onBytesWritten: ((Long) -> Unit)? = null,
    ): Result<SavedFile> = runCatching {
        val parts = buildDestinationParts(
            artist = artist,
            album = album,
            trackNumber = trackNumber,
            title = title,
            extension = extension,
        )
        val resolvedMime = resolveMimeType(parts.extension, mimeType)

        if (!customFolderUri.isNullOrBlank()) {
            writeToSafTree(
                inputStream = inputStream,
                parts = parts,
                mimeType = resolvedMime,
                customFolderUri = customFolderUri,
                onBytesWritten = onBytesWritten,
            )
        } else {
            writeToMediaStore(
                inputStream = inputStream,
                parts = parts,
                rawArtist = artist,
                rawAlbum = album,
                rawTitle = title,
                trackNumber = trackNumber,
                mimeType = resolvedMime,
                onBytesWritten = onBytesWritten,
            )
        }
    }

    private fun writeToMediaStore(
        inputStream: InputStream,
        parts: DestinationParts,
        rawArtist: String?,
        rawAlbum: String?,
        rawTitle: String?,
        trackNumber: Int?,
        mimeType: String,
        onBytesWritten: ((Long) -> Unit)?,
    ): SavedFile {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val mediaStoreRelativePath =
            "${Environment.DIRECTORY_MUSIC}/$ROOT_FOLDER_NAME/${parts.artistDir}/${parts.albumDir}"

        deleteExistingMediaStoreEntry(collection, mediaStoreRelativePath, parts.fileName)

        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, parts.fileName)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, mediaStoreRelativePath)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            rawTitle?.takeIf { it.isNotBlank() }?.let { put(MediaStore.Audio.Media.TITLE, it) }
            rawArtist?.takeIf { it.isNotBlank() }?.let { put(MediaStore.Audio.Media.ARTIST, it) }
            rawAlbum?.takeIf { it.isNotBlank() }?.let { put(MediaStore.Audio.Media.ALBUM, it) }
            if (trackNumber != null && trackNumber > 0) {
                put(MediaStore.Audio.Media.TRACK, trackNumber)
            }
        }

        val itemUri = resolver.insert(collection, values)
            ?: error("MediaStore insert returned null for ${parts.relativePath}")

        var bytesWritten = 0L
        try {
            resolver.openOutputStream(itemUri, "w")?.use { output ->
                bytesWritten = copyRawStream(inputStream, output, onBytesWritten)
            } ?: error("Unable to open MediaStore output stream for $itemUri")

            val publishValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }

        val localPath = queryMediaStorePath(itemUri)
        return SavedFile(
            localUri = itemUri.toString(),
            localPath = localPath,
            relativePath = parts.relativePath,
            fileName = parts.fileName,
            bytesWritten = bytesWritten,
        )
    }

    private fun writeToSafTree(
        inputStream: InputStream,
        parts: DestinationParts,
        mimeType: String,
        customFolderUri: String,
        onBytesWritten: ((Long) -> Unit)?,
    ): SavedFile {
        val treeUri = Uri.parse(customFolderUri)
        val rootDir = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("Custom download folder is not accessible: $customFolderUri")
        check(rootDir.canWrite()) {
            "No write permission for custom download folder: $customFolderUri"
        }

        val artistDir = findOrCreateDirectory(rootDir, parts.artistDir)
        val albumDir = findOrCreateDirectory(artistDir, parts.albumDir)

        // Replace any pre-existing file with the exact same name so SAF does not append "(1)".
        albumDir.findFile(parts.fileName)?.delete()

        // SAF's DocumentsProvider appends a MIME-derived extension if the MIME type's default
        // extension does not match our exact extension (e.g., .alac/.ape/.wv). Use
        // application/octet-stream in that case to preserve the exact filename verbatim.
        val mappedExt = MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(mimeType)
            ?.lowercase(Locale.US)
        val safMime = if (mappedExt == parts.extension) mimeType else OCTET_STREAM_MIME

        val targetDoc = albumDir.createFile(safMime, parts.fileName)
            ?: error("Failed to create SAF file ${parts.fileName} in ${albumDir.uri}")

        var bytesWritten = 0L
        try {
            val outStream = context.contentResolver.openOutputStream(targetDoc.uri, "wt")
                ?: context.contentResolver.openOutputStream(targetDoc.uri, "w")
                ?: error("Unable to open SAF output stream for ${targetDoc.uri}")
            outStream.use { output ->
                bytesWritten = copyRawStream(inputStream, output, onBytesWritten)
            }
        } catch (t: Throwable) {
            runCatching { targetDoc.delete() }
            throw t
        }

        return SavedFile(
            localUri = targetDoc.uri.toString(),
            localPath = null,
            relativePath = parts.relativePath,
            fileName = targetDoc.name ?: parts.fileName,
            bytesWritten = bytesWritten,
        )
    }

    /**
     * Deletes a downloaded file identified by its `content://`, `file://`, or filesystem path.
     * Returns `true` if the file was deleted.
     */
    fun deleteDownloadedFile(localUri: String?): Boolean {
        if (localUri.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(localUri)
            when (uri.scheme?.lowercase(Locale.US)) {
                "content" -> {
                    if (DocumentsContract.isDocumentUri(context, uri)) {
                        DocumentFile.fromSingleUri(context, uri)?.delete() == true
                    } else {
                        context.contentResolver.delete(uri, null, null) > 0
                    }
                }

                "file" -> {
                    val path = uri.path ?: return@runCatching false
                    File(path).delete()
                }

                null -> File(localUri).delete()
                else -> false
            }
        }.getOrDefault(false)
    }

    /**
     * Computes total size in bytes and file count for downloads stored in default
     * `Music/SimpleMusic/` and optionally an active custom SAF folder.
     */
    fun calculateDownloadsBytes(customFolderUri: String? = null): Pair<Long, Int> {
        var totalBytes = 0L
        var count = 0

        val (mediaStoreBytes, mediaStoreCount) = queryMediaStoreDownloadsStats()
        totalBytes += mediaStoreBytes
        count += mediaStoreCount

        if (!customFolderUri.isNullOrBlank()) {
            val (safBytes, safCount) = querySafFolderStats(customFolderUri)
            totalBytes += safBytes
            count += safCount
        }

        return totalBytes to count
    }

    /**
     * Computes total bytes and count for a specific set of downloaded track URIs (e.g. from Room),
     * covering tracks across MediaStore, custom SAF folders, and local paths even if the user
     * later switched download folders.
     */
    fun calculateDownloadsBytesForUris(localUris: Collection<String>): Pair<Long, Int> {
        var totalBytes = 0L
        var count = 0
        for (uriString in localUris) {
            if (uriString.isBlank()) continue
            val size = queryUriSizeBytes(uriString)
            if (size >= 0L) {
                totalBytes += size
                count++
            }
        }
        return totalBytes to count
    }

    fun calculateArtworkCacheBytes(): Long {
        val coilSize = runCatching {
            SingletonImageLoader.get(context).diskCache?.size
        }.getOrNull()
        if (coilSize != null && coilSize > 0L) {
            return coilSize
        }

        var fallbackBytes = 0L
        for (dirName in ARTWORK_CACHE_DIRS) {
            val dir = File(context.cacheDir, dirName)
            if (dir.exists()) {
                fallbackBytes += directorySizeBytes(dir)
            }
        }
        return fallbackBytes
    }

    fun clearArtworkCache() {
        runCatching {
            val loader = SingletonImageLoader.get(context)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        for (dirName in ARTWORK_CACHE_DIRS) {
            val dir = File(context.cacheDir, dirName)
            if (dir.exists()) {
                runCatching { dir.deleteRecursively() }
            }
        }
    }

    private fun queryMediaStoreDownloadsStats(): Pair<Long, Int> {
        var bytes = 0L
        var count = 0
        runCatching {
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(MediaStore.Audio.Media.SIZE)
            val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? AND " +
                "${MediaStore.Audio.Media.IS_PENDING} = 0"
            val selectionArgs = arrayOf("${Environment.DIRECTORY_MUSIC}/$ROOT_FOLDER_NAME/%")
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                null,
            )?.use { cursor ->
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                while (cursor.moveToNext()) {
                    bytes += cursor.getLong(sizeCol).coerceAtLeast(0L)
                    count++
                }
            }
        }
        return bytes to count
    }

    private fun querySafFolderStats(customFolderUri: String): Pair<Long, Int> {
        var bytes = 0L
        var count = 0
        runCatching {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(customFolderUri)) ?: return 0L to 0
            val stack = ArrayDeque<DocumentFile>()
            stack.add(root)
            while (stack.isNotEmpty()) {
                val current = stack.removeFirst()
                for (child in current.listFiles()) {
                    if (child.isDirectory) {
                        stack.add(child)
                    } else if (child.isFile) {
                        bytes += child.length().coerceAtLeast(0L)
                        count++
                    }
                }
            }
        }
        return bytes to count
    }

    private fun queryUriSizeBytes(localUri: String): Long {
        return runCatching {
            val uri = Uri.parse(localUri)
            when (uri.scheme?.lowercase(Locale.US)) {
                "content" -> {
                    if (DocumentsContract.isDocumentUri(context, uri)) {
                        val doc = DocumentFile.fromSingleUri(context, uri)
                        if (doc != null && doc.exists()) doc.length().coerceAtLeast(0L) else -1L
                    } else {
                        context.contentResolver.query(
                            uri,
                            arrayOf(MediaStore.MediaColumns.SIZE),
                            null,
                            null,
                            null,
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                cursor.getLong(0).coerceAtLeast(0L)
                            } else {
                                -1L
                            }
                        } ?: -1L
                    }
                }

                "file" -> {
                    val file = uri.path?.let(::File)
                    if (file != null && file.exists()) file.length() else -1L
                }

                null -> {
                    val file = File(localUri)
                    if (file.exists()) file.length() else -1L
                }

                else -> -1L
            }
        }.getOrDefault(-1L)
    }

    private fun deleteExistingMediaStoreEntry(
        collection: Uri,
        relativePath: String,
        displayName: String,
    ) {
        runCatching {
            val normalizedWithSlash = if (relativePath.endsWith("/")) relativePath else "$relativePath/"
            val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND " +
                "(${MediaStore.Audio.Media.RELATIVE_PATH} = ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} = ?)"
            val args = arrayOf(displayName, relativePath, normalizedWithSlash)
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.Audio.Media._ID),
                selection,
                args,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                while (cursor.moveToNext()) {
                    val existingUri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                    context.contentResolver.delete(existingUri, null, null)
                }
            }
        }
    }

    private fun queryMediaStorePath(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Audio.Media.DATA),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun findOrCreateDirectory(parent: DocumentFile, name: String): DocumentFile {
        val existing = parent.findFile(name)
        if (existing != null && existing.isDirectory) {
            return existing
        }
        return parent.createDirectory(name)
            ?: error("Unable to create SAF directory '$name' under ${parent.uri}")
    }

    private fun copyRawStream(
        input: InputStream,
        output: java.io.OutputStream,
        onBytesWritten: ((Long) -> Unit)?,
    ): Long {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var total = 0L
        var lastReported = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            total += read
            if (onBytesWritten != null && total - lastReported >= PROGRESS_NOTIFY_STEP_BYTES) {
                lastReported = total
                onBytesWritten(total)
            }
        }
        output.flush()
        onBytesWritten?.invoke(total)
        return total
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                total += file.length()
            }
        }
        return total
    }

    internal data class DestinationParts(
        val artistDir: String,
        val albumDir: String,
        val fileName: String,
        val extension: String,
        val relativePath: String,
    )

    companion object {
        const val ROOT_FOLDER_NAME = "SimpleMusic"
        const val DEFAULT_ARTIST = "Unknown Artist"
        const val DEFAULT_ALBUM = "Unknown Album"
        const val DEFAULT_TITLE = "Untitled"
        const val DEFAULT_EXTENSION = "flac"

        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_NOTIFY_STEP_BYTES = 128 * 1024L
        private const val MAX_SEGMENT_LENGTH = 120
        private const val OCTET_STREAM_MIME = "application/octet-stream"

        private val ARTWORK_CACHE_DIRS = listOf(
            "image_cache",
            "coil3_disk_cache",
            "artwork_cache",
        )

        private val ILLEGAL_PATH_CHARS = Regex("""[<>:"/\\|?*\u0000-\u001F\u007F]""")
        private val WHITESPACE_RUN = Regex("""\s+""")
        private val CONTENT_DISPOSITION_FILENAME_STAR =
            Regex("""filename\*\s*=\s*(?:[A-Za-z0-9_-]*'')?([^;\r\n]+)""", RegexOption.IGNORE_CASE)
        private val CONTENT_DISPOSITION_FILENAME =
            Regex("""filename\s*=\s*"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)

        /**
         * Pure-Kotlin helper generating a safe, path-traversal-proof relative destination path:
         * `SimpleMusic/<Artist>/<Album>/<01> - <Title>.<ext>` (zero-padded track number when
         * positive; omits track prefix when null or <= 0).
         */
        fun buildRelativeDestination(
            artist: String?,
            album: String?,
            trackNumber: Int?,
            title: String?,
            extension: String?,
        ): String = buildDestinationParts(
            artist = artist,
            album = album,
            trackNumber = trackNumber,
            title = title,
            extension = extension,
        ).relativePath

        internal fun buildDestinationParts(
            artist: String?,
            album: String?,
            trackNumber: Int?,
            title: String?,
            extension: String?,
        ): DestinationParts {
            val safeArtist = sanitizePathSegment(artist, DEFAULT_ARTIST)
            val safeAlbum = sanitizePathSegment(album, DEFAULT_ALBUM)
            val safeTitle = sanitizePathSegment(title, DEFAULT_TITLE)
            val safeExt = sanitizeExtension(extension)

            val fileName = if (trackNumber != null && trackNumber > 0) {
                "%02d - %s.%s".format(Locale.US, trackNumber, safeTitle, safeExt)
            } else {
                "$safeTitle.$safeExt"
            }

            return DestinationParts(
                artistDir = safeArtist,
                albumDir = safeAlbum,
                fileName = fileName,
                extension = safeExt,
                relativePath = "$ROOT_FOLDER_NAME/$safeArtist/$safeAlbum/$fileName",
            )
        }

        /**
         * Sanitizes a single directory or filename segment, stripping illegal filesystem characters
         * and eliminating path traversal sequences (`..`, `/`, `\`, leading/trailing dots).
         */
        fun sanitizePathSegment(raw: String?, fallback: String): String {
            if (raw.isNullOrBlank()) return fallback
            // Neutralize explicit traversal patterns and path separators first.
            var cleaned = raw
                .replace("..", " ")
                .replace(ILLEGAL_PATH_CHARS, " ")
                .replace(WHITESPACE_RUN, " ")
                .trim()
                .trim('.')
                .trim()

            if (cleaned.length > MAX_SEGMENT_LENGTH) {
                cleaned = cleaned.substring(0, MAX_SEGMENT_LENGTH).trim().trim('.').trim()
            }

            if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
                return fallback
            }
            return cleaned
        }

        /**
         * Sanitizes a file extension to lowercase ASCII alphanumerics without a leading dot,
         * preserving exact audio extensions like `flac`, `alac`, `wav`, `mp3`, `opus`, `m4a`.
         */
        fun sanitizeExtension(raw: String?): String {
            if (raw.isNullOrBlank()) return DEFAULT_EXTENSION
            val cleaned = raw.trim()
                .removePrefix(".")
                .lowercase(Locale.US)
                .filter { it in 'a'..'z' || it in '0'..'9' }
                .take(10)
            return cleaned.ifEmpty { DEFAULT_EXTENSION }
        }

        /**
         * Infers the exact file extension from HTTP `Content-Disposition`, `Content-Type`, and
         * track codec metadata in priority order, defaulting to `flac` for FLAC or lossless tracks.
         */
        fun inferExtension(
            contentDisposition: String?,
            contentType: String?,
            trackCodec: String?,
        ): String {
            extractExtensionFromContentDisposition(contentDisposition)?.let { return it }
            extractExtensionFromContentType(contentType, trackCodec)?.let { return it }
            extractExtensionFromCodec(trackCodec)?.let { return it }
            return DEFAULT_EXTENSION
        }

        fun resolveMimeType(extension: String, contentType: String?): String {
            val cleanContentType = contentType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.US)
                ?.takeIf { it.startsWith("audio/") }
            if (cleanContentType != null && cleanContentType != "audio/*") {
                return cleanContentType
            }
            return when (sanitizeExtension(extension)) {
                "flac" -> "audio/flac"
                "alac", "m4a", "mp4" -> "audio/mp4"
                "wav" -> "audio/wav"
                "mp3" -> "audio/mpeg"
                "opus" -> "audio/opus"
                "ogg", "oga" -> "audio/ogg"
                "aac" -> "audio/aac"
                "aiff", "aif" -> "audio/aiff"
                "ape" -> "audio/x-ape"
                "wma" -> "audio/x-ms-wma"
                "wv" -> "audio/x-wavpack"
                "dsf" -> "audio/x-dsf"
                else -> "audio/*"
            }
        }

        private fun extractExtensionFromContentDisposition(header: String?): String? {
            if (header.isNullOrBlank()) return null
            val rawName = CONTENT_DISPOSITION_FILENAME_STAR.find(header)?.groupValues?.getOrNull(1)
                ?.let { encoded ->
                    runCatching { URLDecoder.decode(encoded.trim().trim('"'), "UTF-8") }
                        .getOrDefault(encoded)
                }
                ?: CONTENT_DISPOSITION_FILENAME.find(header)?.groupValues?.getOrNull(1)
                ?: return null

            val fileNameOnly = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
            val dotIndex = fileNameOnly.lastIndexOf('.')
            if (dotIndex <= 0 || dotIndex >= fileNameOnly.lastIndex) return null
            val ext = fileNameOnly.substring(dotIndex + 1)
                .lowercase(Locale.US)
                .filter { it in 'a'..'z' || it in '0'..'9' }
            return ext.takeIf { it.isNotEmpty() && it.length <= 10 }
        }

        private fun extractExtensionFromContentType(
            contentType: String?,
            trackCodec: String?,
        ): String? {
            if (contentType.isNullOrBlank()) return null
            val mime = contentType.substringBefore(';').trim().lowercase(Locale.US)
            val normalizedCodec = trackCodec?.trim()?.lowercase(Locale.US)
            return when (mime) {
                "audio/flac", "audio/x-flac" -> "flac"
                "audio/alac", "audio/x-alac" -> "alac"
                "audio/mp4", "audio/x-m4a", "audio/m4a" -> {
                    if (normalizedCodec == "alac") "alac" else "m4a"
                }

                "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave" -> "wav"
                "audio/mpeg", "audio/mp3" -> "mp3"
                "audio/opus" -> "opus"
                "audio/ogg", "application/ogg" -> {
                    if (normalizedCodec == "opus") "opus" else "ogg"
                }

                "audio/aac", "audio/aacp" -> "aac"
                "audio/aiff", "audio/x-aiff" -> "aiff"
                "audio/x-ape", "audio/ape" -> "ape"
                "audio/x-ms-wma" -> "wma"
                "audio/x-wavpack" -> "wv"
                "audio/dsf", "audio/x-dsf" -> "dsf"
                else -> null
            }
        }

        private fun extractExtensionFromCodec(trackCodec: String?): String? {
            if (trackCodec.isNullOrBlank()) return null
            return when (val normalized = trackCodec.trim().lowercase(Locale.US)) {
                "flac" -> "flac"
                "alac" -> "alac"
                "wav", "pcm", "lpcm" -> "wav"
                "mp3", "mpeg" -> "mp3"
                "opus" -> "opus"
                "ogg", "vorbis" -> "ogg"
                "aac", "m4a", "mp4" -> "m4a"
                "aiff", "aif" -> "aiff"
                "ape" -> "ape"
                "wma" -> "wma"
                "wv", "wavpack" -> "wv"
                "dsf", "dsd" -> "dsf"
                else -> normalized.filter { it in 'a'..'z' || it in '0'..'9' }
                    .takeIf { it.isNotEmpty() && it.length <= 6 }
            }
        }
    }
}
