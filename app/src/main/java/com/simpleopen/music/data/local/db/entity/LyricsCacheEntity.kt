package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.simpleopen.music.domain.model.LyricsSource

@Entity(
    tableName = "lyrics_cache",
    indices = [
        Index(value = ["fetchedAtEpochMs"]),
    ],
)
data class LyricsCacheEntity(
    @PrimaryKey val trackId: Long,
    val rawLrc: String?,
    val plainLyrics: String?,
    val source: LyricsSource,
    val isSynced: Boolean,
    val isInstrumental: Boolean = false,
    val fetchedAtEpochMs: Long,
)
