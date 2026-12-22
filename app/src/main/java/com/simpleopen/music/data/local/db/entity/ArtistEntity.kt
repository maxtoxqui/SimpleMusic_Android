package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.simpleopen.music.domain.model.Artist

@Entity(
    tableName = "artists",
    indices = [
        Index(value = ["name"]),
    ],
)
data class ArtistEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
    val artworkUri: String?,
) {
    fun toDomain(): Artist = Artist(
        id = id,
        name = name,
        albumCount = albumCount,
        trackCount = trackCount,
        artworkUri = artworkUri,
    )
}

fun Artist.toEntity(): ArtistEntity = ArtistEntity(
    id = id,
    name = name,
    albumCount = albumCount,
    trackCount = trackCount,
    artworkUri = artworkUri,
)
