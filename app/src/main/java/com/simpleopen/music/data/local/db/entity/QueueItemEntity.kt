package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "queue_items",
    indices = [
        Index(value = ["position"]),
        Index(value = ["trackId"]),
    ],
)
data class QueueItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val position: Int,
    val trackId: Long,
)
