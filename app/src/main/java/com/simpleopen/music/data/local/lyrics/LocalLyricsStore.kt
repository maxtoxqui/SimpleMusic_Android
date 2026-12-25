package com.simpleopen.music.data.local.lyrics

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.simpleopen.music.di.IoDispatcher
import com.simpleopen.music.domain.model.SidecarWriteResult
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

interface EmbeddedLyricsReader {
    suspend fun readEmbeddedLyrics(track: Track): String?
}

interface SidecarLrcStore {
    suspend fun readSidecarLrc(track: Track): String?
    suspend fun writeSidecarLrc(track: Track, lrcContent: String): SidecarWriteResult
    suspend fun writeLrcToUri(uri: Uri, lrcContent: String): Result<Unit>
}

@Singleton
class AndroidEmbeddedLyricsReader @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : EmbeddedLyricsReader {

    override suspend fun readEmbeddedLyrics(track: Track): String? = withContext(ioDispatcher) {
        val hintExtension = track.localPath?.substringAfterLast('.', "")
            ?.takeIf { it.isNotBlank() && !it.contains('/') }
            ?: track.codec

        val fromUri = track.localUri?.takeIf { it.isNotBlank() }?.let { rawUri ->
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(rawUri))?.use { stream ->
                    EmbeddedLyricsExtractor.extract(stream, hintExtension)
                }
            }.getOrNull()
        }
        if (!fromUri.isNullOrBlank()) return@withContext fromUri

        val localPath = track.localPath?.takeIf { it.isNotBlank() } ?: return@withContext null
        runCatching {
            val file = File(localPath)
            if (file.isFile && file.canRead()) {
                file.inputStream().use { stream ->
                    EmbeddedLyricsExtractor.extract(stream, file.extension.ifBlank { hintExtension })
                }
            } else {
                null
            }
        }.getOrNull()
    }
}

@Singleton
class AndroidSidecarLrcStore @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : SidecarLrcStore {

    override suspend fun readSidecarLrc(track: Track): String? = withContext(ioDispatcher) {
        // 1. Direct sibling File via localPath (.lrc / .LRC)
        val fromPath = track.localPath?.takeIf { it.isNotBlank() }?.let { path ->
            readSiblingFile(File(path))
        }
        if (!fromPath.isNullOrBlank()) return@withContext fromPath

        val rawUri = track.localUri?.takeIf { it.isNotBlank() } ?: return@withContext null
        val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return@withContext null

        // 2. MediaStore sibling lookup for content://media/... audio URIs
        if (isMediaStoreUri(uri)) {
            val fromMediaStore = readSiblingFromMediaStore(uri)
            if (!fromMediaStore.isNullOrBlank()) return@withContext fromMediaStore
        }

        // 3. Persisted SAF tree sibling lookup for DocumentsContract document URIs
        if (DocumentsContract.isDocumentUri(context, uri)) {
            val fromSaf = readSiblingFromSafTree(uri)
            if (!fromSaf.isNullOrBlank()) return@withContext fromSaf
        }

        null
    }

    override suspend fun writeSidecarLrc(
        track: Track,
        lrcContent: String,
    ): SidecarWriteResult = withContext(ioDispatcher) {
        val rawUri = track.localUri?.takeIf { it.isNotBlank() }
        val uri = rawUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val bytes = lrcContent.toByteArray(StandardCharsets.UTF_8)

        // 1. SAF document URI inside a writable persisted tree
        if (uri != null && DocumentsContract.isDocumentUri(context, uri)) {
            val safResult = writeSiblingToSafTree(uri, bytes)
            if (safResult != null) return@withContext safResult
        }

        // 2. Direct sibling File when parent directory is writable
        val localPath = track.localPath?.takeIf { it.isNotBlank() }
        if (localPath != null) {
            val fileResult = writeSiblingFile(File(localPath), bytes)
            if (fileResult != null) return@withContext fileResult
        }

        // 3. MediaStore Files sibling write (best-effort; falls back cleanly to SAF picker)
        if (uri != null && isMediaStoreUri(uri)) {
            val mediaStoreResult = writeSiblingToMediaStore(uri, bytes)
            if (mediaStoreResult != null) return@withContext mediaStoreResult
        }

        SidecarWriteResult.RequiresSafPicker
    }

    override suspend fun writeLrcToUri(uri: Uri, lrcContent: String): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                val stream = runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")
                }.getOrNull() ?: context.contentResolver.openOutputStream(uri)
                    ?: throw IOException("Unable to open output stream for $uri")
                stream.use { out ->
                    out.write(lrcContent.toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                }
            }
        }

    private fun readSiblingFile(audioFile: File): String? = runCatching {
        val parent = audioFile.parentFile ?: return@runCatching null
        val stem = audioFile.nameWithoutExtension
        if (stem.isBlank()) return@runCatching null

        val candidates = listOf(File(parent, "$stem.lrc"), File(parent, "$stem.LRC"))
        val match = candidates.firstOrNull { it.isFile && it.canRead() && it.length() in 1L..MAX_LRC_BYTES }
            ?: return@runCatching null
        EmbeddedLyricsExtractor.decodeLyricsBytes(match.readBytes()).takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun writeSiblingFile(audioFile: File, bytes: ByteArray): SidecarWriteResult? {
        return runCatching {
            val parent = audioFile.parentFile ?: return@runCatching null
            val stem = audioFile.nameWithoutExtension
            if (stem.isBlank() || !parent.exists() || !parent.canWrite()) return@runCatching null
            val target = File(parent, "$stem.lrc")
            target.writeBytes(bytes)
            SidecarWriteResult.Success(target.name)
        }.getOrNull()
    }

    private fun readSiblingFromMediaStore(audioUri: Uri): String? = runCatching {
        val location = queryMediaStoreLocation(audioUri) ?: return@runCatching null
        val stem = location.displayName.substringBeforeLast('.', location.displayName)
        if (stem.isBlank()) return@runCatching null

        val filesCollection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val normalizedRel = if (location.relativePath.endsWith("/")) {
            location.relativePath
        } else {
            "${location.relativePath}/"
        }
        val selection = "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?) " +
            "AND (${MediaStore.MediaColumns.DISPLAY_NAME} = ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} = ?)"
        val args = arrayOf(location.relativePath, normalizedRel, "$stem.lrc", "$stem.LRC")

        context.contentResolver.query(
            filesCollection,
            arrayOf(MediaStore.MediaColumns._ID),
            selection,
            args,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                val lrcUri = ContentUris.withAppendedId(filesCollection, id)
                context.contentResolver.openInputStream(lrcUri)?.use { stream ->
                    val raw = readBoundedBytes(stream, MAX_LRC_BYTES) ?: return@use
                    return@runCatching EmbeddedLyricsExtractor.decodeLyricsBytes(raw)
                        .takeIf { it.isNotBlank() }
                }
            }
        }
        null
    }.getOrNull()

    private fun writeSiblingToMediaStore(audioUri: Uri, bytes: ByteArray): SidecarWriteResult? {
        return try {
            val location = queryMediaStoreLocation(audioUri) ?: return null
            val stem = location.displayName.substringBeforeLast('.', location.displayName)
            if (stem.isBlank()) return null

            val lrcName = "$stem.lrc"
            val filesCollection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val normalizedRel = if (location.relativePath.endsWith("/")) {
                location.relativePath
            } else {
                "${location.relativePath}/"
            }
            val resolver = context.contentResolver

            // Remove any existing sidecar we own before inserting.
            runCatching {
                val selection = "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?) " +
                    "AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
                val args = arrayOf(location.relativePath, normalizedRel, lrcName)
                resolver.query(filesCollection, arrayOf(MediaStore.MediaColumns._ID), selection, args, null)
                    ?.use { cursor ->
                        while (cursor.moveToNext()) {
                            val existingUri = ContentUris.withAppendedId(filesCollection, cursor.getLong(0))
                            resolver.delete(existingUri, null, null)
                        }
                    }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, lrcName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, location.relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val insertedUri = resolver.insert(filesCollection, values) ?: return null
            try {
                resolver.openOutputStream(insertedUri, "w")?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: error("Null output stream for $insertedUri")
                val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(insertedUri, publish, null, null)
                SidecarWriteResult.Success(lrcName)
            } catch (t: Throwable) {
                runCatching { resolver.delete(insertedUri, null, null) }
                throw t
            }
        } catch (_: SecurityException) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun readSiblingFromSafTree(docUri: Uri): String? = runCatching {
        val docId = DocumentsContract.getDocumentId(docUri)
        val parentDocId = extractParentDocId(docId) ?: return@runCatching null
        val fileName = docId.substringAfterLast('/')
        val stem = fileName.substringBeforeLast('.', fileName)
        if (stem.isBlank()) return@runCatching null

        val persisted = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && it.uri.authority == docUri.authority }

        for (perm in persisted) {
            val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(perm.uri) }.getOrNull()
                ?: continue
            if (!isDocumentInTree(docId, treeDocId)) continue

            for (candidateName in listOf("$stem.lrc", "$stem.LRC")) {
                val siblingDocId = "$parentDocId/$candidateName"
                val siblingUri = DocumentsContract.buildDocumentUriUsingTree(perm.uri, siblingDocId)
                val content = runCatching {
                    context.contentResolver.openInputStream(siblingUri)?.use { stream ->
                        val raw = readBoundedBytes(stream, MAX_LRC_BYTES) ?: return@use null
                        EmbeddedLyricsExtractor.decodeLyricsBytes(raw)
                    }
                }.getOrNull()
                if (!content.isNullOrBlank()) return@runCatching content
            }
        }
        null
    }.getOrNull()

    private fun writeSiblingToSafTree(docUri: Uri, bytes: ByteArray): SidecarWriteResult? {
        return runCatching {
            val docId = DocumentsContract.getDocumentId(docUri)
            val parentDocId = extractParentDocId(docId) ?: return@runCatching null
            val displayName = DocumentFile.fromSingleUri(context, docUri)?.name
                ?: docId.substringAfterLast('/')
            val stem = displayName.substringBeforeLast('.', displayName)
            if (stem.isBlank()) return@runCatching null
            val lrcName = "$stem.lrc"

            val persisted = context.contentResolver.persistedUriPermissions
                .filter { it.isWritePermission && it.uri.authority == docUri.authority }

            for (perm in persisted) {
                val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(perm.uri) }.getOrNull()
                    ?: continue
                if (!isDocumentInTree(docId, treeDocId)) continue

                val parentUri = DocumentsContract.buildDocumentUriUsingTree(perm.uri, parentDocId)
                val parentDoc = DocumentFile.fromTreeUri(context, perm.uri)
                    ?.let { if (parentDocId == treeDocId) it else DocumentFile.fromSingleUri(context, parentUri) }
                if (parentDoc == null || !parentDoc.canWrite()) continue

                // Prefer DocumentFile lookup inside the parent tree directory.
                val existingUri = DocumentsContract.buildDocumentUriUsingTree(
                    perm.uri,
                    "$parentDocId/$lrcName",
                )
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, existingUri) }

                val createdUri = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentUri,
                    "application/octet-stream",
                    lrcName,
                ) ?: continue

                try {
                    val out = context.contentResolver.openOutputStream(createdUri, "wt")
                        ?: context.contentResolver.openOutputStream(createdUri, "w")
                        ?: error("Null output stream for $createdUri")
                    out.use {
                        it.write(bytes)
                        it.flush()
                    }
                    return@runCatching SidecarWriteResult.Success(lrcName)
                } catch (t: Throwable) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, createdUri) }
                    throw t
                }
            }
            null
        }.getOrNull()
    }

    private fun extractParentDocId(docId: String): String? {
        val lastSlash = docId.lastIndexOf('/')
        return if (lastSlash > 0) docId.substring(0, lastSlash) else null
    }

    private fun isDocumentInTree(docId: String, treeDocId: String): Boolean {
        if (docId == treeDocId) return true
        if (treeDocId.endsWith(":")) return docId.startsWith(treeDocId)
        return docId.startsWith("$treeDocId/")
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun isMediaStoreUri(uri: Uri): Boolean =
        uri.scheme.equals("content", ignoreCase = true) &&
            uri.authority.equals(MediaStore.AUTHORITY, ignoreCase = true)

    private data class MediaStoreLocation(
        val relativePath: String,
        val displayName: String,
    )

    private fun queryMediaStoreLocation(uri: Uri): MediaStoreLocation? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val rel = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: return@runCatching null
                val name = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: return@runCatching null
                MediaStoreLocation(relativePath = rel, displayName = name)
            } else {
                null
            }
        }
    }.getOrNull()

    companion object {
        private const val MAX_LRC_BYTES = 2L * 1024L * 1024L
    }
}
