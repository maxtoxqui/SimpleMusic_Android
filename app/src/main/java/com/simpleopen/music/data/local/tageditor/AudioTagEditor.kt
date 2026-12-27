package com.simpleopen.music.data.local.tageditor

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.remote.subsonic.UnifiedLibraryMerger
import com.simpleopen.music.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

sealed interface TagWriteOutcome {
    data class Success(
        val updatedTracks: Int,
        val fileWrittenCount: Int,
        val dbOnlyCount: Int,
    ) : TagWriteOutcome

    data class RequiresWritePermission(
        val pendingIntent: PendingIntent,
        val targetTrackIds: List<Long>,
    ) : TagWriteOutcome

    data class RequiresSafFolder(
        val targetTrackIds: List<Long>,
    ) : TagWriteOutcome

    data class Error(val message: String) : TagWriteOutcome
}

/**
 * Single & batch audio tag + cover-art editor that writes changes directly into local/downloaded
 * files (Direct File -> SAF tree -> MediaStore ContentResolver) with API 30+ `createWriteRequest`
 * and SAF folder permission flows, always marking edited tracks `hasLocalTagOverrides = true`
 * while preserving each track's existing Room ID.
 */
@Singleton
class AudioTagEditor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: SimpleMusicDatabase,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val preferencesRepository: PreferencesRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun loadCoverArtFromUri(uri: Uri): EmbeddedCoverArt? = withContext(ioDispatcher) {
        try {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            val sampleSize = computeSampleSize(maxDim, MAX_COVER_DIMENSION_PX)
            val decoded = BitmapFactory.decodeByteArray(
                rawBytes,
                0,
                rawBytes.size,
                BitmapFactory.Options().apply { inSampleSize = sampleSize },
            ) ?: return@withContext null

            val finalBitmap = if (maxOf(decoded.width, decoded.height) > MAX_COVER_DIMENSION_PX) {
                val scale = MAX_COVER_DIMENSION_PX.toFloat() / maxOf(decoded.width, decoded.height)
                val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            val result = EmbeddedCoverArt(
                mimeType = "image/jpeg",
                bytes = out.toByteArray(),
                width = finalBitmap.width,
                height = finalBitmap.height,
            )
            finalBitmap.recycle()
            result
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun applyTagPatch(
        trackIds: List<Long>,
        patch: TagPatch,
        allowDbOnlyFallback: Boolean = false,
    ): TagWriteOutcome = withContext(ioDispatcher) {
        val uniqueIds = trackIds.distinct()
        if (uniqueIds.isEmpty()) {
            return@withContext TagWriteOutcome.Error("No tracks selected")
        }

        val allEntities = uniqueIds.chunked(450).flatMap { chunk ->
            trackDao.getByIds(chunk)
        }
        val localTracks = allEntities.filter {
            !it.localUri.isNullOrBlank() || !it.localPath.isNullOrBlank()
        }
        if (localTracks.isEmpty()) {
            return@withContext TagWriteOutcome.Error("No local or downloaded files found")
        }

        val prefs = preferencesRepository.getCurrentPreferences()
        val safRoots = listOfNotNull(
            prefs.tagEditorRootUri,
            prefs.customDownloadFolderUri,
        ) + prefs.whitelistedFolders.toList()

        val permissionNeededUris = mutableListOf<Uri>()
        var needsSaf = false
        var fileWrittenCount = 0
        var dbOnlyCount = 0
        val updatedPaths = mutableListOf<String>()
        val writtenTrackIds = mutableSetOf<Long>()

        for (track in localTracks) {
            val outcome = writeTrackFile(track, patch, safRoots)
            when (outcome) {
                is SingleFileWriteResult.Written -> {
                    fileWrittenCount++
                    writtenTrackIds += track.id
                    track.localPath?.takeIf { it.isNotBlank() }?.let(updatedPaths::add)
                }

                is SingleFileWriteResult.PermissionDenied -> {
                    if (allowDbOnlyFallback) {
                        dbOnlyCount++
                    } else if (outcome.mediaStoreUri != null) {
                        permissionNeededUris += outcome.mediaStoreUri
                    } else {
                        needsSaf = true
                    }
                }

                SingleFileWriteResult.UnsupportedFormat -> {
                    dbOnlyCount++
                }

                SingleFileWriteResult.Failed -> {
                    if (allowDbOnlyFallback) {
                        dbOnlyCount++
                    } else {
                        needsSaf = true
                    }
                }
            }
        }

        if (!allowDbOnlyFallback && (permissionNeededUris.isNotEmpty() || needsSaf)) {
            if (permissionNeededUris.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pendingIntent = runCatching {
                    MediaStore.createWriteRequest(context.contentResolver, permissionNeededUris)
                }.getOrNull()
                if (pendingIntent != null) {
                    return@withContext TagWriteOutcome.RequiresWritePermission(
                        pendingIntent = pendingIntent,
                        targetTrackIds = localTracks.map { it.id },
                    )
                }
            }
            return@withContext TagWriteOutcome.RequiresSafFolder(
                targetTrackIds = localTracks.map { it.id },
            )
        }

        val customArtFilePath = when (val cover = patch.coverArt) {
            is CoverArtUpdate.Replace -> persistCustomArtwork(localTracks.first().id, cover.art)
            CoverArtUpdate.Remove -> null
            CoverArtUpdate.Unchanged -> null
        }

        val patchedEntities = localTracks.map { entity ->
            val newTitle = if (patch.title is FieldUpdate.Set) {
                patch.title.value?.trim()?.takeIf { it.isNotEmpty() } ?: entity.title
            } else {
                entity.title
            }
            val newArtist = if (patch.artist is FieldUpdate.Set) {
                patch.artist.value?.trim()?.takeIf { it.isNotEmpty() } ?: entity.artistName
            } else {
                entity.artistName
            }
            val newAlbum = if (patch.album is FieldUpdate.Set) {
                patch.album.value?.trim()?.takeIf { it.isNotEmpty() } ?: entity.albumTitle
            } else {
                entity.albumTitle
            }
            val newAlbumArtist = if (patch.albumArtist is FieldUpdate.Set) {
                patch.albumArtist.value?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                entity.albumArtist
            }
            val newTrackNumber = if (patch.trackNumber is FieldUpdate.Set) {
                patch.trackNumber.value?.takeIf { it > 0 }
            } else {
                entity.trackNumber
            }
            val newDiscNumber = if (patch.discNumber is FieldUpdate.Set) {
                patch.discNumber.value?.takeIf { it > 0 }
            } else {
                entity.discNumber
            }
            val newYear = if (patch.year is FieldUpdate.Set) {
                patch.year.value?.takeIf { it in 1000..2999 }
            } else {
                entity.year
            }
            val newGenre = if (patch.genre is FieldUpdate.Set) {
                patch.genre.value?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                entity.genre
            }
            val newArtworkUri = when (patch.coverArt) {
                is CoverArtUpdate.Replace -> customArtFilePath?.let { Uri.fromFile(File(it)).toString() }
                    ?: entity.artworkUri
                CoverArtUpdate.Remove -> null
                CoverArtUpdate.Unchanged -> entity.artworkUri
            }

            entity.copy(
                title = newTitle,
                normalizedTitle = UnifiedLibraryMerger.normalizeSortKey(newTitle),
                artistName = newArtist,
                albumTitle = newAlbum,
                albumArtist = newAlbumArtist,
                trackNumber = newTrackNumber,
                discNumber = newDiscNumber,
                year = newYear,
                genre = newGenre,
                artworkUri = newArtworkUri,
                hasLocalTagOverrides = true,
            )
        }

        database.withTransaction {
            val patchedById = patchedEntities.associateBy { it.id }
            val mergedCatalog = trackDao.getAllTracks().map { existing ->
                patchedById[existing.id] ?: existing
            }
            val (normalizedTracks, albums, artists) = UnifiedLibraryMerger.buildRelationalEntities(mergedCatalog)
            if (normalizedTracks.isNotEmpty()) {
                trackDao.upsertAll(normalizedTracks)
            }
            albumDao.replaceAll(albums)
            artistDao.replaceAll(artists)
        }

        if (updatedPaths.isNotEmpty()) {
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    updatedPaths.toTypedArray(),
                    null,
                    null,
                )
            }
        }

        TagWriteOutcome.Success(
            updatedTracks = patchedEntities.size,
            fileWrittenCount = fileWrittenCount,
            dbOnlyCount = dbOnlyCount,
        )
    }

    private sealed interface SingleFileWriteResult {
        data object Written : SingleFileWriteResult
        data class PermissionDenied(val mediaStoreUri: Uri?) : SingleFileWriteResult
        data object UnsupportedFormat : SingleFileWriteResult
        data object Failed : SingleFileWriteResult
    }

    private fun writeTrackFile(
        track: TrackEntity,
        patch: TagPatch,
        safRoots: List<String>,
    ): SingleFileWriteResult {
        val ext = inferExtension(track)
        if (!AudioTagCodec.isSupportedExtension(ext)) {
            return SingleFileWriteResult.UnsupportedFormat
        }
        val localUri = track.localUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)

        // 1. Direct File write via sibling temp file
        val localPath = track.localPath?.takeIf { it.isNotBlank() }
        if (localPath != null) {
            val target = File(localPath)
            if (target.exists() && target.canWrite()) {
                val temp = File(target.parentFile, ".${target.name}.smtmp")
                val ok = try {
                    val rewritten = FileInputStream(target).use { input ->
                        FileOutputStream(temp).use { output ->
                            AudioTagCodec.rewriteTags(input, output, patch, ext)
                        }
                    }
                    if (rewritten) {
                        if (!temp.renameTo(target)) {
                            FileInputStream(temp).use { input ->
                                FileOutputStream(target).use { output -> input.copyTo(output) }
                            }
                            temp.delete()
                        }
                        true
                    } else {
                        temp.delete()
                        false
                    }
                } catch (_: Throwable) {
                    temp.delete()
                    false
                }
                if (ok) return SingleFileWriteResult.Written
            }
        }

        // 2. Write via SAF tree permission if available
        if (localPath != null && safRoots.isNotEmpty()) {
            for (rootUriStr in safRoots) {
                val doc = resolveSafDocument(Uri.parse(rootUriStr), localPath) ?: continue
                val temp = File.createTempFile("sm_tag_", ".$ext", context.cacheDir)
                try {
                    val rewritten = context.contentResolver.openInputStream(doc.uri)?.use { input ->
                        FileOutputStream(temp).use { output ->
                            AudioTagCodec.rewriteTags(input, output, patch, ext)
                        }
                    } ?: false
                    if (!rewritten) continue
                    val out = context.contentResolver.openOutputStream(doc.uri, "wt") ?: continue
                    out.use { stream ->
                        FileInputStream(temp).use { it.copyTo(stream) }
                    }
                    return SingleFileWriteResult.Written
                } catch (_: SecurityException) {
                    // Try next root or fallback
                } catch (_: Throwable) {
                    // Try next root or fallback
                } finally {
                    temp.delete()
                }
            }
        }

        // 3. Direct ContentResolver write (MediaStore / SAF document URI)
        if (localUri != null) {
            val temp = File.createTempFile("sm_tag_", ".$ext", context.cacheDir)
            try {
                val rewritten = context.contentResolver.openInputStream(localUri)?.use { input ->
                    FileOutputStream(temp).use { output ->
                        AudioTagCodec.rewriteTags(input, output, patch, ext)
                    }
                } ?: return SingleFileWriteResult.Failed
                if (!rewritten) return SingleFileWriteResult.Failed

                val out = context.contentResolver.openOutputStream(localUri, "wt")
                    ?: return SingleFileWriteResult.PermissionDenied(
                        mediaStoreUri = if (isMediaStoreUri(localUri)) localUri else null,
                    )
                out.use { stream ->
                    FileInputStream(temp).use { it.copyTo(stream) }
                }
                return SingleFileWriteResult.Written
            } catch (_: SecurityException) {
                return SingleFileWriteResult.PermissionDenied(
                    mediaStoreUri = if (isMediaStoreUri(localUri)) localUri else null,
                )
            } catch (_: Throwable) {
                return SingleFileWriteResult.Failed
            } finally {
                temp.delete()
            }
        }

        return SingleFileWriteResult.Failed
    }

    private fun resolveSafDocument(treeUri: Uri, targetPath: String): DocumentFile? {
        return try {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return null
            val targetFile = File(targetPath)
            val targetName = targetFile.name
            val parentName = targetFile.parentFile?.name
            val grandParentName = targetFile.parentFile?.parentFile?.name

            val candidates = mutableListOf<Pair<Int, DocumentFile>>()
            collectMatchingDocuments(
                dir = root,
                currentDirName = root.name,
                parentDirName = null,
                targetName = targetName,
                expectedParent = parentName,
                expectedGrandParent = grandParentName,
                depth = 0,
                out = candidates,
            )
            if (candidates.isEmpty()) return null
            // Prefer exact parent/grandparent suffix matches; avoid overwriting an ambiguous bare-name match.
            val bestScore = candidates.maxOf { it.first }
            val bestMatches = candidates.filter { it.first == bestScore }
            when {
                bestScore >= 1 && bestMatches.size == 1 -> bestMatches.first().second
                bestScore == 0 && candidates.size == 1 -> candidates.first().second
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun collectMatchingDocuments(
        dir: DocumentFile,
        currentDirName: String?,
        parentDirName: String?,
        targetName: String,
        expectedParent: String?,
        expectedGrandParent: String?,
        depth: Int,
        out: MutableList<Pair<Int, DocumentFile>>,
    ) {
        if (depth > 5) return
        for (child in dir.listFiles()) {
            if (child.isFile && child.name.equals(targetName, ignoreCase = true)) {
                var score = 0
                if (expectedParent != null && currentDirName.equals(expectedParent, ignoreCase = true)) {
                    score += 1
                    if (expectedGrandParent != null && parentDirName.equals(expectedGrandParent, ignoreCase = true)) {
                        score += 1
                    }
                }
                out += score to child
            } else if (child.isDirectory) {
                collectMatchingDocuments(
                    dir = child,
                    currentDirName = child.name,
                    parentDirName = currentDirName,
                    targetName = targetName,
                    expectedParent = expectedParent,
                    expectedGrandParent = expectedGrandParent,
                    depth = depth + 1,
                    out = out,
                )
            }
        }
    }

    private fun persistCustomArtwork(seedTrackId: Long, art: EmbeddedCoverArt): String? {
        return try {
            val dir = File(context.filesDir, "custom_artwork")
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, "track_${seedTrackId}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { it.write(art.bytes) }
            outFile.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    private fun isMediaStoreUri(uri: Uri): Boolean =
        uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY

    private fun inferExtension(track: TrackEntity): String {
        val fromPath = track.localPath?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotBlank() }
        if (fromPath != null && fromPath.length <= 5) return fromPath
        return when (val codec = track.codec?.trim()?.uppercase()) {
            "FLAC" -> "flac"
            "MP3" -> "mp3"
            "OPUS" -> "opus"
            "OGG" -> "ogg"
            "ALAC", "AAC" -> "m4a"
            null, "" -> ""
            else -> codec.lowercase()
        }
    }

    private fun computeSampleSize(maxDim: Int, target: Int): Int {
        var sample = 1
        while (maxDim / sample > target * 2) {
            sample *= 2
        }
        return sample
    }

    companion object {
        private const val MAX_COVER_DIMENSION_PX = 1024
    }
}
