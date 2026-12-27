package com.simpleopen.music.data.local.scanner

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.room.withTransaction
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.PlaylistDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.AlbumEntity
import com.simpleopen.music.data.local.db.entity.ArtistEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.DownloadStatus
import com.simpleopen.music.domain.model.ScanState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalLibraryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: SimpleMusicDatabase,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val playlistDao: PlaylistDao,
    private val preferencesRepository: PreferencesRepository,
) {
    private val scanMutex = Mutex()
    private val _scanProgress = MutableStateFlow<ScanState>(ScanState.Idle)
    val scanProgress: StateFlow<ScanState> = _scanProgress.asStateFlow()

    suspend fun scan(): ScanState = scanMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val prefs = preferencesRepository.getCurrentPreferences()
                _scanProgress.value = ScanState.Scanning(scannedCount = 0, totalCount = 0)

                val existingAllTracks = trackDao.getAllTracks()
                val existingTracksWithLocal = existingAllTracks.filter {
                    !it.localUri.isNullOrBlank() || !it.localPath.isNullOrBlank()
                }
                val existingByUri = existingTracksWithLocal
                    .mapNotNull { track -> track.localUri?.let { it to track } }
                    .toMap()
                val existingByPath = existingTracksWithLocal
                    .mapNotNull { track ->
                        track.localPath?.takeIf { it.isNotBlank() }?.let {
                            ScannerFilter.normalizePath(it) to track
                        }
                    }
                    .toMap()
                val existingById = existingTracksWithLocal.associateBy { it.id }

                val downloadedMediaStoreIds = existingTracksWithLocal
                    .filter { it.downloadStatus == DownloadStatus.DOWNLOADED }
                    .mapNotNull { extractMediaStoreId(it.localUri) }
                    .toSet()

                val rawCandidates = queryMediaStoreAudio(prefs) + querySafFallbackAudio(prefs)
                // Deduplicate by normalized path or URI (MediaStore takes priority over SAF fallback)
                val seenPaths = HashSet<String>()
                val candidates = rawCandidates.filter { candidate ->
                    val dedupeKey = candidate.localPath?.let(ScannerFilter::normalizePath)
                        ?: candidate.localUri
                    seenPaths.add(dedupeKey)
                }

                val total = candidates.size
                val scannedTracks = ArrayList<TrackEntity>(total)

                candidates.forEachIndexed { index, candidate ->
                    _scanProgress.value = ScanState.Scanning(
                        scannedCount = index,
                        totalCount = total,
                        currentFile = candidate.displayName ?: candidate.title,
                    )

                    val normalizedCandidatePath = candidate.localPath
                        ?.takeIf { it.isNotBlank() }
                        ?.let(ScannerFilter::normalizePath)
                    val existing = existingByUri[candidate.localUri]
                        ?: normalizedCandidatePath?.let { existingByPath[it] }
                        ?: existingById[candidate.id]

                    // Do not duplicate Subsonic downloads (stored in Music/SimpleMusic/) as separate local-only tracks
                    val candidateMediaStoreId = extractMediaStoreId(candidate.localUri)
                    if (existing?.downloadStatus == DownloadStatus.DOWNLOADED ||
                        (candidateMediaStoreId != null && candidateMediaStoreId in downloadedMediaStoreIds)
                    ) {
                        return@forEachIndexed
                    }

                    val enriched = enrichCandidate(
                        candidate = candidate,
                        existing = existing,
                    )
                    if (enriched != null) {
                        scannedTracks += enriched
                    }
                }

                val (finalTracks, albums, artists) = buildRelationalEntities(scannedTracks)
                val scannedLocalUris = finalTracks.mapNotNull { it.localUri }.toSet()

                database.withTransaction {
                    val staleMergedIds = trackDao.getAllTracks()
                        .filter { track ->
                            track.subsonicSongId != null &&
                                track.localUri != null &&
                                track.downloadStatus != DownloadStatus.DOWNLOADED &&
                                track.localUri !in scannedLocalUris
                        }
                        .map { it.id }
                    if (staleMergedIds.isNotEmpty()) {
                        staleMergedIds.chunked(SQLITE_IN_CHUNK_SIZE).forEach { chunk ->
                            trackDao.clearLocalFileForTracks(chunk)
                        }
                    }

                    trackDao.deleteAllLocalTracks()
                    if (finalTracks.isNotEmpty()) {
                        trackDao.upsertAll(finalTracks)
                    }
                    // Rebuild albums and artists from full track table so M2 Subsonic tracks stay intact
                    val allTracks = trackDao.getAllTracks()
                    val (normalizedAllTracks, allAlbums, allArtists) = if (allTracks.size == finalTracks.size) {
                        Triple(finalTracks, albums, artists)
                    } else {
                        buildRelationalEntities(allTracks)
                    }
                    if (allTracks.size != finalTracks.size && normalizedAllTracks.isNotEmpty()) {
                        trackDao.upsertAll(normalizedAllTracks)
                    }
                    playlistDao.pruneOrphanedPlaylistTracks()
                    albumDao.replaceAll(allAlbums)
                    artistDao.replaceAll(allArtists)
                }

                val completed = ScanState.Completed(
                    tracksFound = finalTracks.size,
                    albumsFound = albums.size,
                    artistsFound = artists.size,
                )
                _scanProgress.value = completed
                completed
            } catch (e: SecurityException) {
                val error = ScanState.Error(e.message ?: "Missing storage permission")
                _scanProgress.value = error
                error
            } catch (e: Exception) {
                val error = ScanState.Error(e.message ?: "Scan failed")
                _scanProgress.value = error
                error
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryMediaStoreAudio(prefs: AppPreferences): List<AudioCandidate> {
        val candidates = mutableListOf<AudioCandidate>()
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ARTIST_ID)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.YEAR)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.RELATIVE_PATH)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.ALBUM_ARTIST)
                add(MediaStore.Audio.Media.CD_TRACK_NUMBER)
                add(MediaStore.Audio.Media.DISC_NUMBER)
                add(MediaStore.Audio.Media.BITRATE)
                add(MediaStore.Audio.Media.GENRE)
            }
        }.toTypedArray()

        val selection = buildString {
            append("${MediaStore.Audio.Media.IS_RINGTONE} = 0")
            append(" AND ${MediaStore.Audio.Media.IS_ALARM} = 0")
            append(" AND ${MediaStore.Audio.Media.IS_NOTIFICATION} = 0")
        }

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val colId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val colTitle = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val colArtist = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val colArtistId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST_ID)
            val colAlbum = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val colAlbumId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val colTrack = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val colYear = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val colDuration = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val colMime = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val colDateAdded = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val colData = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            val colRelPath = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            val colDisplayName = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)

            val colAlbumArtist = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST)
            } else {
                -1
            }
            val colCdTrack = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.CD_TRACK_NUMBER)
            } else {
                -1
            }
            val colDisc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.DISC_NUMBER)
            } else {
                -1
            }
            val colBitrate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else {
                -1
            }
            val colGenre = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
            } else {
                -1
            }

            while (cursor.moveToNext()) {
                val id = cursor.getLong(colId)
                val durationMs = if (!cursor.isNull(colDuration)) cursor.getLong(colDuration) else 0L
                val dataPath = if (colData >= 0) cursor.getString(colData) else null
                val relPath = if (colRelPath >= 0) cursor.getString(colRelPath) else null
                val displayName = if (colDisplayName >= 0) cursor.getString(colDisplayName) else null
                val effectivePath = dataPath?.takeIf { it.isNotBlank() }
                    ?: listOfNotNull(relPath?.trimEnd('/'), displayName).joinToString("/").takeIf { it.isNotBlank() }

                val deferDurationFilter = durationMs <= 0L
                if (!ScannerFilter.shouldInclude(
                        path = effectivePath,
                        durationMs = durationMs,
                        minDurationSeconds = if (deferDurationFilter) 0 else prefs.minDurationSeconds,
                        whitelistedFolders = prefs.whitelistedFolders,
                        blacklistedFolders = prefs.blacklistedFolders,
                    )
                ) {
                    continue
                }

                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    id,
                )
                val rawTrackNum = cursor.getInt(colTrack)
                val decodedDiscFromTrack = if (rawTrackNum >= 1000) rawTrackNum / 1000 else null
                val decodedTrackFromTrack = (rawTrackNum % 1000).takeIf { it > 0 }
                val cdTrackNum = if (colCdTrack >= 0) {
                    FlacHeaderParser.parseNumberPrefix(cursor.getString(colCdTrack))
                } else {
                    null
                }
                val discNum = if (colDisc >= 0) {
                    FlacHeaderParser.parseNumberPrefix(cursor.getString(colDisc))
                } else {
                    null
                } ?: decodedDiscFromTrack

                val mediaStoreAlbumId = cursor.getLong(colAlbumId)
                val artworkUri = if (mediaStoreAlbumId > 0L) {
                    ContentUris.withAppendedId(ALBUM_ART_CONTENT_URI, mediaStoreAlbumId).toString()
                } else {
                    null
                }

                val bitrateBps = if (colBitrate >= 0 && !cursor.isNull(colBitrate)) {
                    cursor.getInt(colBitrate)
                } else {
                    0
                }

                val mediaStoreTitle = cleanString(cursor.getString(colTitle))
                val fileNameBase = displayName?.substringBeforeLast('.')
                val hasTagTitle = mediaStoreTitle != null && !mediaStoreTitle.equals(fileNameBase, ignoreCase = true)

                candidates += AudioCandidate(
                    id = id,
                    title = mediaStoreTitle
                        ?: fileNameBase
                        ?: UNKNOWN_TITLE,
                    hasTagTitle = hasTagTitle,
                    artistIdHint = cursor.getLong(colArtistId),
                    artistName = cleanArtistOrAlbum(cursor.getString(colArtist)) ?: UNKNOWN_ARTIST,
                    albumIdHint = mediaStoreAlbumId,
                    albumTitle = cleanArtistOrAlbum(cursor.getString(colAlbum)) ?: UNKNOWN_ALBUM,
                    albumArtist = if (colAlbumArtist >= 0) cleanArtistOrAlbum(cursor.getString(colAlbumArtist)) else null,
                    trackNumber = cdTrackNum ?: decodedTrackFromTrack,
                    discNumber = discNum,
                    year = cursor.getInt(colYear).takeIf { it in 1000..2999 },
                    genre = if (colGenre >= 0) cleanString(cursor.getString(colGenre)) else null,
                    durationMs = durationMs,
                    mimeType = cursor.getString(colMime),
                    bitrateKbps = if (bitrateBps > 0) bitrateBps / 1000 else null,
                    localUri = contentUri.toString(),
                    localPath = effectivePath,
                    displayName = displayName,
                    dateAddedEpochMs = cursor.getLong(colDateAdded) * 1000L,
                    artworkUri = artworkUri,
                    needsPostDurationFilter = deferDurationFilter,
                    prefsForPostFilter = if (deferDurationFilter) prefs else null,
                )
            }
        }
        return candidates
    }

    /**
     * Optional SAF fallback: traverses persisted `content://` whitelisted folder trees for audio
     * files that MediaStore may not have indexed (e.g. `.nomedia` directories or non-standard audio).
     */
    private fun querySafFallbackAudio(prefs: AppPreferences): List<AudioCandidate> {
        val safFolders = prefs.whitelistedFolders.filter { it.startsWith("content://", ignoreCase = true) }
        if (safFolders.isEmpty()) return emptyList()

        val results = mutableListOf<AudioCandidate>()
        for (folderUriString in safFolders) {
            runCatching {
                val treeUri = Uri.parse(folderUriString)
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val rootPath = ScannerFilter.resolveCanonicalPath(folderUriString).trimEnd('/')
                if (ScannerFilter.isBlacklisted(rootPath, prefs.blacklistedFolders)) {
                    return@runCatching
                }
                traverseSafDirectory(
                    treeUri = treeUri,
                    parentDocId = rootDocId,
                    currentDirPath = rootPath,
                    prefs = prefs,
                    out = results,
                )
            }
        }
        return results
    }

    private fun traverseSafDirectory(
        treeUri: Uri,
        parentDocId: String,
        currentDirPath: String,
        prefs: AppPreferences,
        out: MutableList<AudioCandidate>,
        depth: Int = 0,
    ) {
        if (depth > 8) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val colDocId = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val colName = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val colMime = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val colModified = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                if (colDocId < 0) continue
                val docId = cursor.getString(colDocId) ?: continue
                val name = if (colName >= 0) cursor.getString(colName) else null
                val mime = if (colMime >= 0) cursor.getString(colMime) else null
                val modified = if (colModified >= 0) cursor.getLong(colModified) else 0L

                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                val resolvedDocPath = ScannerFilter.resolveCanonicalPath(docUri.toString()).trimEnd('/')
                val childPath = when {
                    resolvedDocPath.startsWith("/storage/", ignoreCase = true) -> resolvedDocPath
                    currentDirPath.isNotEmpty() && !name.isNullOrBlank() -> "$currentDirPath/$name"
                    else -> resolvedDocPath
                }

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (ScannerFilter.isBlacklisted(childPath, prefs.blacklistedFolders)) {
                        continue
                    }
                    traverseSafDirectory(treeUri, docId, childPath, prefs, out, depth + 1)
                } else if (isSupportedAudioFile(name, mime)) {
                    if (ScannerFilter.isBlacklisted(childPath, prefs.blacklistedFolders)) {
                        continue
                    }
                    val stableId = stablePositiveId("saf:${docUri}")
                    out += AudioCandidate(
                        id = stableId,
                        title = name?.substringBeforeLast('.') ?: UNKNOWN_TITLE,
                        hasTagTitle = false,
                        artistIdHint = 0L,
                        artistName = UNKNOWN_ARTIST,
                        albumIdHint = 0L,
                        albumTitle = UNKNOWN_ALBUM,
                        albumArtist = null,
                        trackNumber = null,
                        discNumber = null,
                        year = null,
                        genre = null,
                        durationMs = 0L, // Will be populated by FlacHeaderParser / MediaMetadataRetriever
                        mimeType = mime,
                        bitrateKbps = null,
                        localUri = docUri.toString(),
                        localPath = childPath,
                        displayName = name,
                        dateAddedEpochMs = modified,
                        artworkUri = null,
                        needsPostDurationFilter = true,
                        prefsForPostFilter = prefs,
                        fromWhitelistedSafTree = true,
                    )
                }
            }
        }
    }

    private fun enrichCandidate(
        candidate: AudioCandidate,
        existing: TrackEntity?,
    ): TrackEntity? {
        val uri = Uri.parse(candidate.localUri)
        val inferredCodec = inferCodec(candidate.displayName ?: candidate.localPath, candidate.mimeType)

        var bitDepth: Int? = null
        var sampleRateHz: Int? = null
        var bitrateKbps: Int? = candidate.bitrateKbps
        var replayGainTrackDb: Float? = null
        var replayGainAlbumDb: Float? = null
        var albumArtist: String? = candidate.albumArtist
        var genre: String? = candidate.genre
        var year: Int? = candidate.year
        var discNumber: Int? = candidate.discNumber
        var trackNumber: Int? = candidate.trackNumber
        var title: String = candidate.title
        var hasTagTitle: Boolean = candidate.hasTagTitle
        var artistName: String = candidate.artistName
        var albumTitle: String = candidate.albumTitle
        var durationMs: Long = candidate.durationMs

        val isFlac = inferredCodec == "FLAC"
        var parsedFlac = false
        if (isFlac) {
            val flacMeta = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    FlacHeaderParser.parse(stream)
                }
            }.getOrNull()

            if (flacMeta != null) {
                parsedFlac = true
                sampleRateHz = flacMeta.sampleRateHz
                bitDepth = flacMeta.bitDepth
                if (durationMs <= 0L && flacMeta.durationMs > 0L) {
                    durationMs = flacMeta.durationMs
                }
                replayGainTrackDb = flacMeta.replayGainTrackDb
                replayGainAlbumDb = flacMeta.replayGainAlbumDb
                albumArtist = albumArtist ?: flacMeta.albumArtist
                genre = genre ?: flacMeta.genre
                year = year ?: flacMeta.year
                discNumber = discNumber ?: flacMeta.discNumber
                trackNumber = trackNumber ?: flacMeta.trackNumber
                if ((!hasTagTitle || title == UNKNOWN_TITLE) && !flacMeta.title.isNullOrBlank()) {
                    title = flacMeta.title
                    hasTagTitle = true
                }
                if (artistName == UNKNOWN_ARTIST && !flacMeta.artist.isNullOrBlank()) {
                    artistName = flacMeta.artist
                }
                if (albumTitle == UNKNOWN_ALBUM && !flacMeta.album.isNullOrBlank()) {
                    albumTitle = flacMeta.album
                }
            }
        }

        // Skip slow MediaMetadataRetriever on FLAC files already parsed by FlacHeaderParser
        val needsRetriever = if (isFlac && parsedFlac) {
            sampleRateHz == null || bitDepth == null || durationMs <= 0L
        } else {
            !isFlac || sampleRateHz == null || durationMs <= 0L
        }
        if (needsRetriever) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                if (durationMs <= 0L) {
                    durationMs = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: durationMs
                }
                if (bitrateKbps == null) {
                    val bps = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toIntOrNull()
                    if (bps != null && bps > 0) {
                        bitrateKbps = bps / 1000
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (sampleRateHz == null) {
                        sampleRateHz = retriever
                            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                            ?.toIntOrNull()
                            ?.takeIf { it > 0 }
                    }
                    if (bitDepth == null) {
                        bitDepth = retriever
                            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)
                            ?.toIntOrNull()
                            ?.takeIf { it > 0 }
                    }
                }
                if (genre == null) {
                    genre = cleanString(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE))
                }
                if (albumArtist == null) {
                    albumArtist = cleanArtistOrAlbum(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                    )
                }
                if (discNumber == null) {
                    discNumber = FlacHeaderParser.parseNumberPrefix(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER),
                    )
                }
                if (trackNumber == null) {
                    trackNumber = FlacHeaderParser.parseNumberPrefix(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                    )
                }
                if (year == null) {
                    year = FlacHeaderParser.parseYear(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR),
                    )
                }
                if (!hasTagTitle || title == UNKNOWN_TITLE) {
                    cleanString(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE))
                        ?.let {
                            title = it
                            hasTagTitle = true
                        }
                }
                if (artistName == UNKNOWN_ARTIST) {
                    cleanArtistOrAlbum(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST))
                        ?.let { artistName = it }
                }
                if (albumTitle == UNKNOWN_ALBUM) {
                    cleanArtistOrAlbum(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM))
                        ?.let { albumTitle = it }
                }
            } catch (_: Exception) {
                // Keep MediaStore / FLAC metadata if retriever cannot open the file
            } finally {
                runCatching { retriever.release() }
            }
        }

        if (candidate.needsPostDurationFilter && candidate.prefsForPostFilter != null) {
            if (!ScannerFilter.shouldInclude(
                    path = candidate.localPath,
                    durationMs = durationMs,
                    minDurationSeconds = candidate.prefsForPostFilter.minDurationSeconds,
                    whitelistedFolders = if (candidate.fromWhitelistedSafTree) {
                        emptySet()
                    } else {
                        candidate.prefsForPostFilter.whitelistedFolders
                    },
                    blacklistedFolders = candidate.prefsForPostFilter.blacklistedFolders,
                )
            ) {
                return null
            }
        }

        // Preserve user local tag overrides & favorite status from existing DB record
        val overridden = existing?.takeIf { it.hasLocalTagOverrides }
        val finalTitle = if (overridden != null) overridden.title else title
        val finalArtistName = if (overridden != null) overridden.artistName else artistName
        val finalAlbumTitle = if (overridden != null) overridden.albumTitle else albumTitle
        val finalAlbumArtist = if (overridden != null) overridden.albumArtist else albumArtist
        val finalTrackNumber = if (overridden != null) overridden.trackNumber else trackNumber
        val finalDiscNumber = if (overridden != null) overridden.discNumber else discNumber
        val finalYear = if (overridden != null) overridden.year else year
        val finalGenre = if (overridden != null) overridden.genre else genre

        return TrackEntity(
            id = existing?.id ?: candidate.id,
            title = finalTitle,
            normalizedTitle = normalizeSortKey(finalTitle),
            artistId = candidate.artistIdHint,
            artistName = finalArtistName,
            albumId = candidate.albumIdHint,
            albumTitle = finalAlbumTitle,
            albumArtist = finalAlbumArtist,
            trackNumber = finalTrackNumber,
            discNumber = finalDiscNumber,
            year = finalYear,
            genre = finalGenre,
            durationMs = durationMs,
            codec = inferredCodec,
            bitDepth = bitDepth,
            sampleRateHz = sampleRateHz,
            bitrateKbps = bitrateKbps,
            replayGainTrackDb = replayGainTrackDb,
            replayGainAlbumDb = replayGainAlbumDb,
            localUri = candidate.localUri,
            localPath = candidate.localPath,
            subsonicServerId = existing?.subsonicServerId,
            subsonicSongId = existing?.subsonicSongId,
            downloadStatus = existing?.downloadStatus ?: DownloadStatus.NONE,
            isFavorite = existing?.isFavorite ?: false,
            hasLocalTagOverrides = existing?.hasLocalTagOverrides ?: false,
            dateAddedEpochMs = candidate.dateAddedEpochMs,
            artworkUri = if (overridden != null && !overridden.artworkUri.isNullOrBlank()) {
                overridden.artworkUri
            } else {
                candidate.artworkUri ?: existing?.artworkUri
            },
        )
    }

    private fun buildRelationalEntities(
        tracks: List<TrackEntity>,
    ): Triple<List<TrackEntity>, List<AlbumEntity>, List<ArtistEntity>> {
        if (tracks.isEmpty()) return Triple(emptyList(), emptyList(), emptyList())

        // Group artists by normalized artist name (preferring primary track artist)
        val artistIdByKey = LinkedHashMap<String, Long>()
        val artistDisplayNameById = LinkedHashMap<Long, String>()

        fun resolveArtistId(name: String, hint: Long): Long {
            val key = normalizeSortKey(name)
            return artistIdByKey.getOrPut(key) {
                val assigned = if (hint > 0L && !artistDisplayNameById.containsKey(hint)) {
                    hint
                } else {
                    stablePositiveId("artist:$key")
                }
                artistDisplayNameById[assigned] = name
                assigned
            }
        }

        // Group albums by (normalized album title, normalized albumArtist or artistName)
        val albumIdByKey = LinkedHashMap<String, Long>()
        val usedAlbumIds = HashSet<Long>()

        fun resolveAlbumId(albumTitle: String, primaryArtist: String, hint: Long): Long {
            val key = "${normalizeSortKey(albumTitle)}|${normalizeSortKey(primaryArtist)}"
            return albumIdByKey.getOrPut(key) {
                val assigned = if (hint > 0L && usedAlbumIds.add(hint)) {
                    hint
                } else {
                    var candidateId = stablePositiveId("album:$key")
                    while (!usedAlbumIds.add(candidateId)) {
                        candidateId++
                    }
                    candidateId
                }
                assigned
            }
        }

        val normalizedTracks = tracks.map { track ->
            val albumPrimaryArtist = track.albumArtist?.takeIf { it.isNotBlank() } ?: track.artistName
            val resolvedArtistId = resolveArtistId(track.artistName, track.artistId)
            resolveArtistId(albumPrimaryArtist, if (albumPrimaryArtist == track.artistName) resolvedArtistId else 0L)
            val resolvedAlbumId = resolveAlbumId(track.albumTitle, albumPrimaryArtist, track.albumId)

            track.copy(
                artistId = resolvedArtistId,
                albumId = resolvedAlbumId,
            )
        }

        val albums = normalizedTracks
            .groupBy { it.albumId }
            .map { (albumId, albumTracks) ->
                val sample = albumTracks.first()
                val primaryArtistName = sample.albumArtist?.takeIf { it.isNotBlank() } ?: sample.artistName
                val albumArtistId = artistIdByKey[normalizeSortKey(primaryArtistName)] ?: sample.artistId
                AlbumEntity(
                    id = albumId,
                    title = sample.albumTitle,
                    artistId = albumArtistId,
                    artistName = primaryArtistName,
                    year = albumTracks.mapNotNull { it.year }.maxOrNull(),
                    trackCount = albumTracks.size,
                    totalDurationMs = albumTracks.sumOf { it.durationMs },
                    artworkUri = albumTracks.firstNotNullOfOrNull { it.artworkUri },
                    dateAddedEpochMs = albumTracks.maxOfOrNull { it.dateAddedEpochMs } ?: 0L,
                )
            }

        val albumsByArtistId = albums.groupBy { it.artistId }
        val tracksByArtistId = normalizedTracks.groupBy { it.artistId }

        val artists = tracksByArtistId.keys
            .union(albumsByArtistId.keys)
            .map { artistId ->
                val artistTracks = tracksByArtistId[artistId].orEmpty()
                val artistAlbums = albumsByArtistId[artistId].orEmpty()
                val name = artistDisplayNameById[artistId]
                    ?: artistTracks.firstOrNull()?.artistName
                    ?: artistAlbums.firstOrNull()?.artistName
                    ?: UNKNOWN_ARTIST
                val distinctAlbumIds = artistTracks.map { it.albumId }.toSet() +
                    artistAlbums.map { it.id }.toSet()
                ArtistEntity(
                    id = artistId,
                    name = name,
                    albumCount = distinctAlbumIds.size,
                    trackCount = artistTracks.size,
                    artworkUri = artistAlbums.firstNotNullOfOrNull { it.artworkUri }
                        ?: artistTracks.firstNotNullOfOrNull { it.artworkUri },
                )
            }

        return Triple(normalizedTracks, albums, artists)
    }

    private data class AudioCandidate(
        val id: Long,
        val title: String,
        val hasTagTitle: Boolean = true,
        val artistIdHint: Long,
        val artistName: String,
        val albumIdHint: Long,
        val albumTitle: String,
        val albumArtist: String?,
        val trackNumber: Int?,
        val discNumber: Int?,
        val year: Int?,
        val genre: String?,
        val durationMs: Long,
        val mimeType: String?,
        val bitrateKbps: Int?,
        val localUri: String,
        val localPath: String?,
        val displayName: String?,
        val dateAddedEpochMs: Long,
        val artworkUri: String?,
        val needsPostDurationFilter: Boolean = false,
        val prefsForPostFilter: AppPreferences? = null,
        val fromWhitelistedSafTree: Boolean = false,
    )

    companion object {
        private val ALBUM_ART_CONTENT_URI: Uri = Uri.parse("content://media/external/audio/albumart")
        private const val UNKNOWN_TITLE = "Unknown Track"
        private const val UNKNOWN_ARTIST = "Unknown Artist"
        private const val UNKNOWN_ALBUM = "Unknown Album"
        private val COMBINING_DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val SUPPORTED_EXTENSIONS = setOf(
            "flac", "mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "ape", "alac", "wma", "wv", "aiff", "aif", "dsf", "dff",
        )

        internal fun normalizeSortKey(value: String): String {
            val decomposed = Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
            return COMBINING_DIACRITICS.replace(decomposed, "").lowercase(Locale.US)
        }

        internal fun inferCodec(fileNameOrPath: String?, mimeType: String?): String? {
            val ext = fileNameOrPath
                ?.substringAfterLast('.', "")
                ?.lowercase(Locale.US)
                ?.takeIf { it.isNotEmpty() && !it.contains('/') }

            when (ext) {
                "flac" -> return "FLAC"
                "alac" -> return "ALAC"
                "ape" -> return "APE"
                "wav" -> return "WAV"
                "wv" -> return "WV"
                "aiff", "aif" -> return "AIFF"
                "dsf", "dff" -> return "DSD"
                "opus" -> return "OPUS"
                "ogg", "oga" -> return "OGG"
                "mp3" -> return "MP3"
                "aac" -> return "AAC"
                "m4a" -> return "AAC"
                "wma" -> return "WMA"
            }

            val mime = mimeType?.lowercase(Locale.US) ?: return null
            return when {
                mime.contains("flac") -> "FLAC"
                mime.contains("alac") -> "ALAC"
                mime.contains("opus") -> "OPUS"
                mime.contains("ogg") || mime.contains("vorbis") -> "OGG"
                mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
                mime.contains("mp4") || mime.contains("aac") || mime.contains("m4a") -> "AAC"
                mime.contains("wav") || mime.contains("x-wav") -> "WAV"
                mime.contains("x-ms-wma") || mime.contains("wma") -> "WMA"
                mime.contains("ape") || mime.contains("monkeys") -> "APE"
                mime.contains("aiff") -> "AIFF"
                else -> null
            }
        }

        private fun isSupportedAudioFile(displayName: String?, mimeType: String?): Boolean {
            if (mimeType != null && mimeType.startsWith("audio/", ignoreCase = true)) return true
            val ext = displayName?.substringAfterLast('.', "")?.lowercase(Locale.US) ?: return false
            return ext in SUPPORTED_EXTENSIONS
        }

        private fun cleanString(value: String?): String? =
            value?.trim()?.takeIf { it.isNotEmpty() }

        private fun cleanArtistOrAlbum(value: String?): String? {
            val cleaned = cleanString(value) ?: return null
            return cleaned.takeUnless { it.equals("<unknown>", ignoreCase = true) }
        }

        private const val SQLITE_IN_CHUNK_SIZE = 450

        internal fun extractMediaStoreId(uriString: String?): Long? {
            if (uriString.isNullOrBlank()) return null
            if (!uriString.startsWith("content://media/", ignoreCase = true)) return null
            val lastSegment = uriString.substringAfterLast('/').substringBefore('?')
            return lastSegment.toLongOrNull()
        }

        private fun stablePositiveId(key: String): Long {
            var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
            for (ch in key) {
                hash = hash xor ch.code.toLong()
                hash *= 1099511628211L
            }
            val positive = hash and Long.MAX_VALUE
            return if (positive == 0L) 1L else positive
        }
    }
}
