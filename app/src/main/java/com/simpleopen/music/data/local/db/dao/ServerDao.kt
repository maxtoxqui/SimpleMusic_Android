package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.ServerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY name COLLATE NOCASE ASC, id ASC")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers WHERE isActive = 1 ORDER BY name COLLATE NOCASE ASC, id ASC")
    fun observeActiveServers(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers WHERE id = :serverId")
    fun observeById(serverId: Long): Flow<ServerEntity?>

    @Query("SELECT * FROM servers ORDER BY name COLLATE NOCASE ASC, id ASC")
    suspend fun getAll(): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE isActive = 1 ORDER BY name COLLATE NOCASE ASC, id ASC")
    suspend fun getActiveServers(): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE id = :serverId")
    suspend fun getById(serverId: Long): ServerEntity?

    @Query("SELECT COUNT(*) FROM servers")
    fun observeServerCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(server: ServerEntity): Long

    @Update
    suspend fun update(server: ServerEntity)

    @Upsert
    suspend fun upsert(server: ServerEntity): Long

    @Query("UPDATE servers SET isActive = :isActive WHERE id = :serverId")
    suspend fun setActive(serverId: Long, isActive: Boolean)

    @Query("UPDATE servers SET lastSyncedEpochMs = :timestampMs WHERE id = :serverId")
    suspend fun updateLastSynced(serverId: Long, timestampMs: Long)

    @Query("DELETE FROM servers WHERE id = :serverId")
    suspend fun deleteById(serverId: Long)
}
