package com.simpleopen.music.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.simpleopen.music.R
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.local.storage.DownloadStorageManager
import com.simpleopen.music.data.remote.subsonic.ServerEndpointResolver
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.domain.model.DownloadStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Foreground [CoroutineWorker] that fetches raw, bit-exact original audio bytes via Subsonic's
 * `/rest/download` endpoint and writes them untouched to public `Music/SimpleMusic/` or the user's
 * persisted SAF folder via [DownloadStorageManager].
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val trackDao: TrackDao,
    private val serverDao: ServerDao,
    private val subsonicApiClient: SubsonicApiClient,
    private val endpointResolver: ServerEndpointResolver,
    private val downloadStorageManager: DownloadStorageManager,
    private val preferencesRepository: PreferencesRepository,
    private val okHttpClient: OkHttpClient,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val trackId = inputData.getLong(KEY_TRACK_ID, -1L)
        val title = if (trackId > 0L) {
            runCatching { trackDao.getById(trackId)?.title }.getOrNull()
        } else {
            null
        }
        return createForegroundInfo(
            notificationId = notificationIdFor(trackId),
            trackTitle = title ?: applicationContext.getString(R.string.downloads_title),
            progressPercent = 0,
            indeterminate = true,
        )
    }

    override suspend fun doWork(): Result {
        val trackId = inputData.getLong(KEY_TRACK_ID, -1L)
        if (trackId <= 0L) {
            return Result.failure()
        }
        val notificationId = notificationIdFor(trackId)

        val track = trackDao.getById(trackId) ?: return Result.failure()
        if (!track.localUri.isNullOrBlank() && track.downloadStatus == DownloadStatus.DOWNLOADED) {
            return Result.success()
        }

        val serverId = track.subsonicServerId
        val songId = track.subsonicSongId?.takeIf { it.isNotBlank() }
        if (serverId == null || songId == null) {
            trackDao.updateDownloadStatus(trackId, DownloadStatus.FAILED)
            return Result.failure()
        }

        val server = serverDao.getById(serverId)?.toDomain()
        if (server == null) {
            trackDao.updateDownloadStatus(trackId, DownloadStatus.FAILED)
            return Result.failure()
        }

        trackDao.updateDownloadStatus(trackId, DownloadStatus.DOWNLOADING)
        runCatching {
            setForeground(
                createForegroundInfo(
                    notificationId = notificationId,
                    trackTitle = track.title,
                    progressPercent = 0,
                    indeterminate = true,
                ),
            )
        }

        return try {
            val downloadUrl = subsonicApiClient.buildDownloadUrl(server, songId)
            if (downloadUrl.isNullOrBlank()) {
                trackDao.updateDownloadStatus(trackId, DownloadStatus.FAILED)
                return Result.failure()
            }

            val prefs = preferencesRepository.getCurrentPreferences()
            val downloadClient = okHttpClient.newBuilder()
                .readTimeout(DOWNLOAD_READ_TIMEOUT_MINUTES, TimeUnit.MINUTES)
                .build()

            val request = Request.Builder()
                .url(downloadUrl)
                .get()
                .build()

            var lastReportedPercent = -1

            val savedFile = withContext(Dispatchers.IO) {
                val call = downloadClient.newCall(request)
                val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                    if (cause is CancellationException) {
                        call.cancel()
                    }
                }
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            val code = response.code
                            if (code in 400..499 && code != 408 && code != 429) {
                                throw IllegalStateException("Permanent HTTP $code downloading track $trackId")
                            }
                            throw IOException("HTTP $code downloading track $trackId")
                        }

                        val contentType = response.header("Content-Type")
                        if (isErrorPayloadContentType(contentType)) {
                            throw IllegalStateException("Server returned non-audio payload: $contentType")
                        }

                        val body = response.body
                            ?: throw IOException("Empty response body for track $trackId")
                        val contentLength = body.contentLength()
                        val extension = DownloadStorageManager.inferExtension(
                            contentDisposition = response.header("Content-Disposition"),
                            contentType = contentType,
                            trackCodec = track.codec,
                        )

                        val result = downloadStorageManager.writeDownloadedFile(
                            inputStream = body.byteStream(),
                            artist = track.albumArtist ?: track.artistName,
                            album = track.albumTitle,
                            trackNumber = track.trackNumber,
                            title = track.title,
                            extension = extension,
                            mimeType = contentType,
                            customFolderUri = prefs.customDownloadFolderUri,
                            onBytesWritten = { bytesWritten ->
                                if (isStopped) {
                                    call.cancel()
                                    throw CancellationException("Download cancelled for track $trackId")
                                }
                                if (contentLength > 0L) {
                                    val pct = ((bytesWritten * 100L) / contentLength)
                                        .toInt()
                                        .coerceIn(0, 100)
                                    if (pct - lastReportedPercent >= PROGRESS_STEP_PERCENT || pct == 100) {
                                        lastReportedPercent = pct
                                        setProgressAsync(workDataOf(KEY_PROGRESS_PERCENT to pct))
                                        notifyProgress(notificationId, track.title, pct, indeterminate = false)
                                    }
                                }
                            },
                        )
                        result.getOrThrow()
                    }
                } finally {
                    cancelHandle.dispose()
                }
            }

            if (isStopped) {
                withContext(NonCancellable) {
                    runCatching { downloadStorageManager.deleteDownloadedFile(savedFile.localUri) }
                    runCatching { trackDao.updateDownloadStatus(trackId, DownloadStatus.NONE) }
                }
                return Result.failure()
            }

            trackDao.markDownloaded(
                trackId = trackId,
                localUri = savedFile.localUri,
                localPath = savedFile.localPath,
                status = DownloadStatus.DOWNLOADED,
            )
            Result.success()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                runCatching {
                    val current = trackDao.getById(trackId)
                    if (current != null &&
                        current.localUri.isNullOrBlank() &&
                        current.downloadStatus == DownloadStatus.DOWNLOADING
                    ) {
                        trackDao.updateDownloadStatus(trackId, DownloadStatus.NONE)
                    }
                }
            }
            throw cancelled
        } catch (_: IOException) {
            if (!server.localUrl.isNullOrBlank() && !server.remoteUrl.isNullOrBlank()) {
                endpointResolver.invalidate(server.id)
            }
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                trackDao.updateDownloadStatus(trackId, DownloadStatus.QUEUED)
                Result.retry()
            } else {
                trackDao.updateDownloadStatus(trackId, DownloadStatus.FAILED)
                Result.failure()
            }
        } catch (_: Throwable) {
            trackDao.updateDownloadStatus(trackId, DownloadStatus.FAILED)
            Result.failure()
        }
    }

    private fun isErrorPayloadContentType(contentType: String?): Boolean {
        if (contentType.isNullOrBlank()) return false
        val mime = contentType.substringBefore(';').trim().lowercase(Locale.US)
        return mime.startsWith("application/json") ||
            mime.startsWith("text/xml") ||
            mime.startsWith("application/xml") ||
            mime.startsWith("text/html") ||
            mime.startsWith("text/plain")
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE)
            as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.notification_channel_downloads_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = applicationContext.getString(
                R.string.notification_channel_downloads_description,
            )
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(
        trackTitle: String,
        progressPercent: Int,
        indeterminate: Boolean,
    ) = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(applicationContext.getString(R.string.downloads_title))
        .setContentText(
            applicationContext.getString(R.string.notification_download_progress, trackTitle),
        )
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
        .build()

    private fun createForegroundInfo(
        notificationId: Int,
        trackTitle: String,
        progressPercent: Int,
        indeterminate: Boolean,
    ): ForegroundInfo {
        ensureNotificationChannel()
        val notification = buildNotification(trackTitle, progressPercent, indeterminate)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun notifyProgress(
        notificationId: Int,
        trackTitle: String,
        progressPercent: Int,
        indeterminate: Boolean,
    ) {
        runCatching {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager ?: return
            manager.notify(
                notificationId,
                buildNotification(trackTitle, progressPercent, indeterminate),
            )
        }
    }

    private fun notificationIdFor(trackId: Long): Int {
        if (trackId <= 0L) return DOWNLOAD_NOTIFICATION_ID_BASE
        val offset = ((trackId % NOTIFICATION_ID_SPAN) + NOTIFICATION_ID_SPAN) % NOTIFICATION_ID_SPAN
        return DOWNLOAD_NOTIFICATION_ID_BASE + offset.toInt()
    }

    companion object {
        const val KEY_TRACK_ID = "track_id"
        const val KEY_PROGRESS_PERCENT = "progress_percent"
        const val CHANNEL_ID = "simple_music_downloads"
        private const val DOWNLOAD_NOTIFICATION_ID_BASE = 2001
        private const val NOTIFICATION_ID_SPAN = 10_000L
        private const val DOWNLOAD_READ_TIMEOUT_MINUTES = 5L
        private const val PROGRESS_STEP_PERCENT = 5
        private const val MAX_RETRY_ATTEMPTS = 3
    }
}
