package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.simpleopen.music.data.local.db.entity.QueueItemEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface QueueDao {
    @Query(
        """
        SELECT tracks.* FROM tracks
        INNER JOIN queue_items ON tracks.id = queue_items.trackId
        ORDER BY queue_items.position ASC
        """,
    )
    fun observeQueueTracks(): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT tracks.* FROM tracks
        INNER JOIN queue_items ON tracks.id = queue_items.trackId
        ORDER BY queue_items.position ASC
        """,
    )
    suspend fun getQueueTracks(): List<TrackEntity>

    @Query("SELECT * FROM queue_items ORDER BY position ASC")
    suspend fun getQueueItems(): List<QueueItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<QueueItemEntity>)

    @Query("DELETE FROM queue_items")
    suspend fun clear()

    @Transaction
    suspend fun replaceQueue(items: List<QueueItemEntity>) {
        clear()
        if (items.isNotEmpty()) {
            insertAll(items)
        }
    }
}
