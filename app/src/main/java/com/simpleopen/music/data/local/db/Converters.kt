package com.simpleopen.music.data.local.db

import androidx.room.TypeConverter
import com.simpleopen.music.domain.model.DownloadStatus
import com.simpleopen.music.domain.model.LyricsSource

class Converters {
    @TypeConverter
    fun fromDownloadStatus(status: DownloadStatus): String = status.name

    @TypeConverter
    fun toDownloadStatus(value: String?): DownloadStatus =
        value?.let { runCatching { DownloadStatus.valueOf(it) }.getOrNull() } ?: DownloadStatus.NONE

    @TypeConverter
    fun fromLyricsSource(source: LyricsSource): String = source.name

    @TypeConverter
    fun toLyricsSource(value: String?): LyricsSource =
        value?.let { runCatching { LyricsSource.valueOf(it) }.getOrNull() } ?: LyricsSource.NONE
}
