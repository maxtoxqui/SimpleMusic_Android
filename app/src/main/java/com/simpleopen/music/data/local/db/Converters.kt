package com.simpleopen.music.data.local.db

import androidx.room.TypeConverter
import com.simpleopen.music.domain.model.DownloadStatus

class Converters {
    @TypeConverter
    fun fromDownloadStatus(status: DownloadStatus): String = status.name

    @TypeConverter
    fun toDownloadStatus(value: String?): DownloadStatus =
        value?.let { runCatching { DownloadStatus.valueOf(it) }.getOrNull() } ?: DownloadStatus.NONE
}
