package com.simpleopen.music.data.repository

import android.content.Context
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.simpleopen.music.audio.StreamCacheManager
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.PlaylistDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.local.storage.DownloadStorageManager
import com.simpleopen.music.data.remote.subsonic.UnifiedLibraryMerger
import com.simpleopen.music.data.worker.DownloadWorker
import com.simpleopen.music.di.IoDispatcher
import com.simpleopen.music.domain.model.DownloadStatus
import com.simpleopen.music.domain.model.StorageSummary
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates offline bit-exact Subsonic downloads via WorkManager, download file lifecycle,
 * and storage/cache accounting for the Storage & Downloads dashboard.
 */
@Singleton
class DownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: SimpleMusicDatabase,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val playlistDao: PlaylistDao,
    private val downloadStorageManager: DownloadStorageManager,
    private val streamCacheManager: StreamCacheManager,
    private val preferencesRepository: PreferencesRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    /**
     * Marks [trackId] as [DownloadStatus.QUEUED] and enqueues a unique WorkManager download task
     * fetching the raw original file from the track's Subsonic server.
     */
    suspend fun enqueueTrackDownload(trackId: Long) = withContext(ioDispatcher) {
        val track = trackDao.getById(trackId) ?: return@withContext
        if (track.subsonicServerId == null || track.subsonicSongId.isNullOrBlank()) {
            return@withContext
        }
        if (!track.localUri.isNullOrBlank() && track.downloadStatus == DownloadStatus.DOWNLOADED) {
            return@withContext
        }

        val existingWorkPolicy = if (track.downloadStatus == DownloadStatus.FAILED) {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }

        trackDao.updateDownloadStatus(trackId, DownloadStatus.QUEUED)

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_TRACK_ID to trackId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                RETRY_BACKOFF_SECONDS,
                TimeUnit.SECONDS,
            )
            .addTag(TAG_ALL_DOWNLOADS)
            .addTag(trackWorkTag(trackId))
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueWorkName(trackId),
            existingWorkPolicy,
            request,
        )
    }

    /**
     * Enqueues bit-exact downloads for every remote-only (not yet downloaded) track in [albumId].
     */
    suspend fun enqueueAlbumDownload(albumId: Long) = withContext(ioDispatcher) {
        val albumTracks = trackDao.getByAlbum(albumId)
        for (track in albumTracks) {
            val isRemote = track.subsonicServerId != null && !track.subsonicSongId.isNullOrBlank()
            val needsDownload = track.localUri.isNullOrBlank() ||
                track.downloadStatus != DownloadStatus.DOWNLOADED
            if (isRemote && needsDownload) {
                enqueueTrackDownload(track.id)
            }
        }
    }

    /**
     * Cancels an active or queued download for [trackId] and resets its status if not yet saved.
     */
    suspend fun cancelDownload(trackId: Long) = withContext(ioDispatcher) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(trackId))
        val track = trackDao.getById(trackId) ?: return@withContext
        if (track.localUri.isNullOrBlank() && track.downloadStatus != DownloadStatus.NONE) {
            trackDao.updateDownloadStatus(trackId, DownloadStatus.NONE)
        }
    }

    /**
     * Deletes the downloaded local file for [trackId]. If the track belongs to a Subsonic server,
     * clears `localUri`/`localPath` and resets `downloadStatus` to [DownloadStatus.NONE] so it
     * remains streamable; otherwise removes the orphaned row.
     */
    suspend fun deleteDownload(trackId: Long) = withContext(ioDispatcher) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(trackId))
        val track = trackDao.getById(trackId) ?: return@withContext

        val localTarget = track.localUri ?: track.localPath
        if (!localTarget.isNullOrBlank() &&
            (track.downloadStatus == DownloadStatus.DOWNLOADED || track.subsonicSongId != null)
        ) {
            downloadStorageManager.deleteDownloadedFile(localTarget)
        }

        if (track.subsonicServerId != null && !track.subsonicSongId.isNullOrBlank()) {
            trackDao.clearDownload(trackId)
        } else if (track.downloadStatus == DownloadStatus.DOWNLOADED) {
            database.withTransaction {
                trackDao.deleteById(trackId)
                playlistDao.pruneOrphanedPlaylistTracks()
                rebuildRelationalTablesLocked()
            }
        }
    }

    fun observeActiveDownloads(): Flow<List<Track>> =
        trackDao.observeActiveDownloads().map { list -> list.map { it.toDomain() } }

    fun observeDownloadedTracks(): Flow<List<Track>> =
        trackDao.observeDownloadedTracks().map { list -> list.map { it.toDomain() } }

    suspend fun getStorageSummary(): StorageSummary = withContext(ioDispatcher) {
        val downloadedTracks = trackDao.getDownloadedTracks()
        val (downloadsBytes, downloadCount) = if (downloadedTracks.isNotEmpty()) {
            val uris = downloadedTracks.mapNotNull { it.localUri ?: it.localPath }
            val (measuredBytes, measuredCount) =
                downloadStorageManager.calculateDownloadsBytesForUris(uris)
            val resolvedCount = if (measuredCount > 0) measuredCount else downloadedTracks.size
            measuredBytes to resolvedCount
        } else {
            val customFolderUri = preferencesRepository.getCurrentPreferences().customDownloadFolderUri
            downloadStorageManager.calculateDownloadsBytes(customFolderUri)
        }

        val streamCacheBytes = streamCacheManager.getCacheSizeBytes()
        val artworkCacheBytes = downloadStorageManager.calculateArtworkCacheBytes()

        StorageSummary(
            downloadsBytes = downloadsBytes,
            downloadCount = downloadCount,
            streamCacheBytes = streamCacheBytes,
            artworkCacheBytes = artworkCacheBytes,
        )
    }

    suspend fun clearStreamCache() = withContext(ioDispatcher) {
        streamCacheManager.clearCache()
    }

    suspend fun clearArtworkCache() = withContext(ioDispatcher) {
        downloadStorageManager.clearArtworkCache()
    }

    suspend fun clearAllDownloads() = withContext(ioDispatcher) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG_ALL_DOWNLOADS)
        trackDao.resetNonDownloadedStatuses()
        val downloadedTracks = trackDao.getDownloadedTracks()
        var deletedAnyTrackRow = false
        for (track in downloadedTracks) {
            val target = track.localUri ?: track.localPath
            if (!target.isNullOrBlank()) {
                downloadStorageManager.deleteDownloadedFile(target)
            }
            if (track.subsonicServerId != null && !track.subsonicSongId.isNullOrBlank()) {
                trackDao.clearDownload(track.id)
            } else {
                trackDao.deleteById(track.id)
                deletedAnyTrackRow = true
            }
        }
        if (deletedAnyTrackRow) {
            database.withTransaction {
                playlistDao.pruneOrphanedPlaylistTracks()
                rebuildRelationalTablesLocked()
            }
        }
    }

    private suspend fun rebuildRelationalTablesLocked() {
        val remaining = trackDao.getAllTracks()
        val (normalizedTracks, albums, artists) = UnifiedLibraryMerger.buildRelationalEntities(remaining)
        if (normalizedTracks.isNotEmpty()) {
            trackDao.upsertAll(normalizedTracks)
        }
        albumDao.replaceAll(albums)
        artistDao.replaceAll(artists)
    }

    companion object {
        const val TAG_ALL_DOWNLOADS = "simple_music_downloads"
        private const val RETRY_BACKOFF_SECONDS = 15L

        fun uniqueWorkName(trackId: Long): String = "download_track_$trackId"
        fun trackWorkTag(trackId: Long): String = "download_track_tag_$trackId"
    }
}
