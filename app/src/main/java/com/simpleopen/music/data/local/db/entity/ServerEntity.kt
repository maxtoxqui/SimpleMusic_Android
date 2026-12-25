package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.simpleopen.music.domain.model.SubsonicServer

@Entity(
    tableName = "servers",
    indices = [
        Index(value = ["isActive"]),
    ],
)
data class ServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val localUrl: String? = null,
    val remoteUrl: String? = null,
    val username: String,
    val useLegacyAuth: Boolean = false,
    val isActive: Boolean = true,
    val lastSyncedEpochMs: Long? = null,
    val createdAtEpochMs: Long = 0L,
) {
    fun toDomain(): SubsonicServer = SubsonicServer(
        id = id,
        name = name,
        localUrl = localUrl,
        remoteUrl = remoteUrl,
        username = username,
        useLegacyAuth = useLegacyAuth,
        isActive = isActive,
        lastSyncedEpochMs = lastSyncedEpochMs,
    )
}

fun SubsonicServer.toEntity(createdAtEpochMs: Long = 0L): ServerEntity = ServerEntity(
    id = id,
    name = name,
    localUrl = localUrl,
    remoteUrl = remoteUrl,
    username = username,
    useLegacyAuth = useLegacyAuth,
    isActive = isActive,
    lastSyncedEpochMs = lastSyncedEpochMs,
    createdAtEpochMs = createdAtEpochMs,
)
