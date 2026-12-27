package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.LyricsCacheEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LyricsCacheDao {
    @Query("SELECT * FROM lyrics_cache WHERE trackId = :trackId LIMIT 1")
    suspend fun getByTrackId(trackId: Long): LyricsCacheEntity?

    @Query("SELECT * FROM lyrics_cache WHERE trackId = :trackId LIMIT 1")
    fun observeByTrackId(trackId: Long): Flow<LyricsCacheEntity?>

    @Upsert
    suspend fun upsert(entity: LyricsCacheEntity)

    @Query("DELETE FROM lyrics_cache WHERE trackId = :trackId")
    suspend fun deleteByTrackId(trackId: Long)

    @Query("DELETE FROM lyrics_cache WHERE trackId IN (:trackIds)")
    suspend fun deleteByTrackIds(trackIds: List<Long>)

    @Query("SELECT trackId FROM lyrics_cache ORDER BY fetchedAtEpochMs ASC LIMIT :limit")
    suspend fun getOldestTrackIds(limit: Int): List<Long>

    @Query(
        """
        SELECT COALESCE(SUM(
            LENGTH(COALESCE(rawLrc, '')) +
            LENGTH(COALESCE(plainLyrics, '')) +
            64
        ), 0)
        FROM lyrics_cache
        """,
    )
    suspend fun estimateSizeBytes(): Long

    @Query("DELETE FROM lyrics_cache WHERE fetchedAtEpochMs < :cutoffEpochMs")
    suspend fun deleteOlderThan(cutoffEpochMs: Long)

    @Query("DELETE FROM lyrics_cache")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM lyrics_cache")
    suspend fun count(): Int
}
