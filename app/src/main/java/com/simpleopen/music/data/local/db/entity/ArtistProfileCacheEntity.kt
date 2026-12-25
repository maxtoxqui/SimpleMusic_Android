package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "artist_profile_cache",
    indices = [
        Index(value = ["normalizedArtistName"]),
        Index(value = ["fetchedAtEpochMs"]),
    ],
)
data class ArtistProfileCacheEntity(
    @PrimaryKey val artistId: Long,
    val normalizedArtistName: String,
    val musicBrainzId: String?,
    val biography: String?,
    val bioSource: String?,
    val bioUrl: String?,
    val heroImageUrl: String?,
    val countryOrArea: String?,
    val activeYears: String?,
    val communityTracksJson: String,
    val similarArtistsJson: String,
    val fetchedAtEpochMs: Long,
)
