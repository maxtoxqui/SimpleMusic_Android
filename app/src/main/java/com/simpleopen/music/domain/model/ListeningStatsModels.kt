package com.simpleopen.music.domain.model

enum class StatsPeriod(val windowDays: Int?) {
    WEEKLY(7),
    MONTHLY(30),
    ALL_TIME(null),
}

data class TopTrackStat(
    val rank: Int,
    val track: Track,
    val playCount: Int,
)

data class TopArtistStat(
    val rank: Int,
    val artist: Artist,
    val playCount: Int,
    val totalDurationMs: Long,
)

data class TopAlbumStat(
    val rank: Int,
    val album: Album,
    val playCount: Int,
    val totalDurationMs: Long,
)

data class ListeningStatsSummary(
    val period: StatsPeriod,
    val totalPlays: Int = 0,
    val totalListeningMs: Long = 0L,
    val uniqueTracks: Int = 0,
    val uniqueArtists: Int = 0,
    val topTracks: List<TopTrackStat> = emptyList(),
    val topArtists: List<TopArtistStat> = emptyList(),
    val topAlbums: List<TopAlbumStat> = emptyList(),
)
