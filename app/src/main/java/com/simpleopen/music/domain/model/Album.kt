package com.simpleopen.music.domain.model

data class Album(
    val id: Long,
    val title: String,
    val artistId: Long,
    val artistName: String,
    val year: Int? = null,
    val trackCount: Int = 0,
    val totalDurationMs: Long = 0L,
    val artworkUri: String? = null,
    val dateAddedEpochMs: Long = 0L,
)
