package com.simpleopen.music.data.local.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.simpleopen.music.domain.model.Playlist

@Entity(
    tableName = "playlists",
    indices = [
        Index(value = ["name"]),
        Index(value = ["subsonicServerId", "subsonicPlaylistId"]),
    ],
)
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String? = null,
    val artworkUri: String? = null,
    val subsonicServerId: Long? = null,
    val subsonicPlaylistId: String? = null,
    val isSyncedToSubsonic: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)

data class PlaylistWithCounts(
    val id: Long,
    val name: String,
    val description: String?,
    val artworkUri: String?,
    val subsonicServerId: Long?,
    val subsonicPlaylistId: String?,
    val isSyncedToSubsonic: Boolean,
    val updatedAtEpochMs: Long,
    val trackCount: Int,
    val totalDurationMs: Long,
    val localOnlyTrackCount: Int,
    val firstTrackArtworkUri: String?,
) {
    fun toDomain(): Playlist = Playlist(
        id = id,
        name = name,
        description = description,
        trackCount = trackCount,
        totalDurationMs = totalDurationMs,
        artworkUri = artworkUri ?: firstTrackArtworkUri,
        subsonicServerId = subsonicServerId,
        subsonicPlaylistId = subsonicPlaylistId,
        isSyncedToSubsonic = isSyncedToSubsonic,
        localOnlyTrackCount = localOnlyTrackCount,
        updatedAtEpochMs = updatedAtEpochMs,
    )
}
