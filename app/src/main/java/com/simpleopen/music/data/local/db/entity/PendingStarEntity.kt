package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "pending_stars",
    indices = [
        Index(value = ["serverId", "subsonicSongId"], unique = true),
        Index(value = ["trackId"]),
    ],
)
data class PendingStarEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: Long,
    val serverId: Long,
    val subsonicSongId: String,
    val isStarred: Boolean,
    val updatedAtEpochMs: Long = 0L,
)
