package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "pending_scrobbles",
    indices = [
        Index(value = ["serverId"]),
        Index(value = ["playedAtEpochMs"]),
    ],
)
data class PendingScrobbleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: Long,
    val serverId: Long,
    val subsonicSongId: String,
    val playedAtEpochMs: Long,
    val attempts: Int = 0,
)
