package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "play_events",
    indices = [
        Index(value = ["trackId"]),
        Index(value = ["artistId"]),
        Index(value = ["playedAtEpochMs"]),
    ],
)
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: Long,
    val artistId: Long,
    val albumId: Long,
    val playedAtEpochMs: Long,
    val durationPlayedMs: Long,
)
