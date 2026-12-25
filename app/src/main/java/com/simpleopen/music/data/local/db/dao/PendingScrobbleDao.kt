package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.simpleopen.music.data.local.db.entity.PendingScrobbleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingScrobbleDao {
    @Insert
    suspend fun insert(scrobble: PendingScrobbleEntity): Long

    @Query("SELECT * FROM pending_scrobbles ORDER BY playedAtEpochMs ASC, id ASC")
    suspend fun getAll(): List<PendingScrobbleEntity>

    @Query("SELECT * FROM pending_scrobbles WHERE serverId = :serverId ORDER BY playedAtEpochMs ASC, id ASC")
    suspend fun getByServer(serverId: Long): List<PendingScrobbleEntity>

    @Query("SELECT COUNT(*) FROM pending_scrobbles")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_scrobbles")
    suspend fun count(): Int

    @Query("UPDATE pending_scrobbles SET attempts = attempts + 1 WHERE id = :id")
    suspend fun incrementAttempts(id: Long)

    @Query("DELETE FROM pending_scrobbles WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM pending_scrobbles WHERE serverId = :serverId")
    suspend fun deleteByServer(serverId: Long)

    @Query("DELETE FROM pending_scrobbles WHERE attempts >= :maxAttempts")
    suspend fun deleteExhausted(maxAttempts: Int)

    @Query("DELETE FROM pending_scrobbles")
    suspend fun clearAll()
}
