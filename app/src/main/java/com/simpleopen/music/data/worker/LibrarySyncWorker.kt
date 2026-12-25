package com.simpleopen.music.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.simpleopen.music.data.repository.ServerRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class LibrarySyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val serverRepository: ServerRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val serverId = inputData.getLong(KEY_SERVER_ID, ALL_SERVERS_ID)
        val syncResult = if (serverId > 0L) {
            serverRepository.syncServer(serverId)
        } else {
            serverRepository.syncAllServers()
        }

        return if (syncResult.isSuccess) {
            Result.success()
        } else if (runAttemptCount < MAX_RETRIES) {
            Result.retry()
        } else {
            Result.failure()
        }
    }

    companion object {
        const val WORK_NAME_ALL = "simple_music_subsonic_library_sync_all"
        const val WORK_NAME_PERIODIC = "simple_music_subsonic_library_sync_periodic"
        const val KEY_SERVER_ID = "server_id"
        private const val ALL_SERVERS_ID = -1L
        private const val MAX_RETRIES = 3

        private fun networkConstraints(): Constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        fun enqueueSyncAll(workManager: WorkManager) {
            val request = OneTimeWorkRequestBuilder<LibrarySyncWorker>()
                .setConstraints(networkConstraints())
                .build()
            workManager.enqueueUniqueWork(
                WORK_NAME_ALL,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        fun enqueueSyncAll(context: Context) = enqueueSyncAll(WorkManager.getInstance(context))

        fun enqueueSyncServer(workManager: WorkManager, serverId: Long) {
            val data = Data.Builder()
                .putLong(KEY_SERVER_ID, serverId)
                .build()
            val request = OneTimeWorkRequestBuilder<LibrarySyncWorker>()
                .setConstraints(networkConstraints())
                .setInputData(data)
                .build()
            workManager.enqueueUniqueWork(
                "simple_music_subsonic_sync_$serverId",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun enqueueSyncServer(context: Context, serverId: Long) =
            enqueueSyncServer(WorkManager.getInstance(context), serverId)

        fun schedulePeriodicSync(
            workManager: WorkManager,
            repeatIntervalHours: Long = 12L,
        ) {
            val request = PeriodicWorkRequestBuilder<LibrarySyncWorker>(
                repeatIntervalHours,
                TimeUnit.HOURS,
            )
                .setConstraints(networkConstraints())
                .build()
            workManager.enqueueUniquePeriodicWork(
                WORK_NAME_PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
