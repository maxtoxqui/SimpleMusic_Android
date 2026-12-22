package com.simpleopen.music.data.repository

import com.simpleopen.music.data.local.db.dao.QueueDao
import com.simpleopen.music.data.local.db.entity.QueueItemEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.domain.model.RestoredQueue
import com.simpleopen.music.domain.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class QueueRepository @Inject constructor(
    private val queueDao: QueueDao,
    private val preferencesRepository: PreferencesRepository,
) {
    fun observeQueue(): Flow<List<Track>> =
        queueDao.observeQueueTracks().map { list -> list.map { it.toDomain() } }

    suspend fun restoreQueue(): RestoredQueue {
        val tracks = queueDao.getQueueTracks().map { it.toDomain() }
        if (tracks.isEmpty()) {
            return RestoredQueue()
        }
        val savedIndex = preferencesRepository.getSavedQueueIndex()
        val safeIndex = savedIndex.coerceIn(0, tracks.lastIndex)
        val savedPositionMs = preferencesRepository.getSavedPositionMs().coerceAtLeast(0L)
        return RestoredQueue(
            tracks = tracks,
            currentIndex = safeIndex,
            positionMs = savedPositionMs,
        )
    }

    suspend fun saveQueue(
        tracks: List<Track>,
        currentIndex: Int,
        positionMs: Long = 0L,
    ) {
        val entities = tracks.mapIndexed { index, track ->
            QueueItemEntity(
                position = index,
                trackId = track.id,
            )
        }
        queueDao.replaceQueue(entities)
        if (tracks.isEmpty()) {
            preferencesRepository.clearPlaybackPosition()
        } else {
            val safeIndex = currentIndex.coerceIn(0, tracks.lastIndex)
            preferencesRepository.savePlaybackPosition(safeIndex, positionMs.coerceAtLeast(0L))
        }
    }

    suspend fun savePosition(currentIndex: Int, positionMs: Long) {
        preferencesRepository.savePlaybackPosition(currentIndex, positionMs.coerceAtLeast(0L))
    }

    suspend fun clearQueue() {
        queueDao.clear()
        preferencesRepository.clearPlaybackPosition()
    }
}
