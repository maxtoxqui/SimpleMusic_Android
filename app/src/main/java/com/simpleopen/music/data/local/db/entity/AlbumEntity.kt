package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.simpleopen.music.domain.model.Album

@Entity(
    tableName = "albums",
    indices = [
        Index(value = ["artistId"]),
        Index(value = ["title"]),
        Index(value = ["dateAddedEpochMs"]),
    ],
)
data class AlbumEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val artistId: Long,
    val artistName: String,
    val year: Int?,
    val trackCount: Int,
    val totalDurationMs: Long,
    val artworkUri: String?,
    val dateAddedEpochMs: Long,
) {
    fun toDomain(): Album = Album(
        id = id,
        title = title,
        artistId = artistId,
        artistName = artistName,
        year = year,
        trackCount = trackCount,
        totalDurationMs = totalDurationMs,
        artworkUri = artworkUri,
        dateAddedEpochMs = dateAddedEpochMs,
    )
}

fun Album.toEntity(): AlbumEntity = AlbumEntity(
    id = id,
    title = title,
    artistId = artistId,
    artistName = artistName,
    year = year,
    trackCount = trackCount,
    totalDurationMs = totalDurationMs,
    artworkUri = artworkUri,
    dateAddedEpochMs = dateAddedEpochMs,
)
