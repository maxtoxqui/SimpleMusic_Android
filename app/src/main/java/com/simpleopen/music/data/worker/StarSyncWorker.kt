package com.simpleopen.music.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.simpleopen.music.data.local.db.dao.PendingStarDao
import com.simpleopen.music.data.repository.ServerRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class StarSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val serverRepository: ServerRepository,
    private val pendingStarDao: PendingStarDao,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        serverRepository.flushPendingStars()
        val remaining = pendingStarDao.getAll()
        return if (remaining.isEmpty()) {
            Result.success()
        } else if (runAttemptCount < MAX_RETRIES) {
            Result.retry()
        } else {
            Result.failure()
        }
    }

    companion object {
        const val WORK_NAME = "simple_music_subsonic_star_sync"
        private const val MAX_RETRIES = 5

        fun enqueue(workManager: WorkManager) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<StarSyncWorker>()
                .setConstraints(constraints)
                .build()
            workManager.enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        fun enqueue(context: Context) = enqueue(WorkManager.getInstance(context))
    }
}
