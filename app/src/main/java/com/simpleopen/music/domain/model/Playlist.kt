package com.simpleopen.music.domain.model

data class Playlist(
    val id: Long = 0L,
    val name: String,
    val description: String? = null,
    val trackCount: Int = 0,
    val totalDurationMs: Long = 0L,
    val artworkUri: String? = null,
    val subsonicServerId: Long? = null,
    val subsonicPlaylistId: String? = null,
    val isSyncedToSubsonic: Boolean = false,
    val localOnlyTrackCount: Int = 0,
    val updatedAtEpochMs: Long = 0L,
)
