package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.simpleopen.music.data.local.db.entity.PendingStarEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingStarDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pendingStar: PendingStarEntity)

    @Query("SELECT * FROM pending_stars ORDER BY updatedAtEpochMs ASC, id ASC")
    suspend fun getAll(): List<PendingStarEntity>

    @Query("SELECT * FROM pending_stars WHERE serverId = :serverId ORDER BY updatedAtEpochMs ASC, id ASC")
    suspend fun getByServer(serverId: Long): List<PendingStarEntity>

    @Query("SELECT COUNT(*) FROM pending_stars")
    fun observePendingCount(): Flow<Int>

    @Query("DELETE FROM pending_stars WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM pending_stars WHERE serverId = :serverId AND subsonicSongId = :subsonicSongId")
    suspend fun deleteByServerAndSong(serverId: Long, subsonicSongId: String)

    @Query("DELETE FROM pending_stars WHERE serverId = :serverId")
    suspend fun deleteByServer(serverId: Long)

    @Query("DELETE FROM pending_stars")
    suspend fun clearAll()
}
