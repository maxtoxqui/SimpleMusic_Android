package com.simpleopen.music.domain.model

enum class SmartMixType {
    WEEKLY_TOP,
    MONTHLY_TOP,
    UNPLAYED_DEEP_CUTS,
    FORGOTTEN_GEMS,
    GENRE_MIX,
    DECADE_MIX,
    ARTIST_RADIO,
    OFFLINE_ONLY,
}

data class TrackPlayHistory(
    val playCount: Int,
    val lastPlayedAtEpochMs: Long,
)

data class SmartMix(
    val id: String,
    val type: SmartMixType,
    val tracks: List<Track>,
    val artworkUris: List<String> = emptyList(),
    val seedGenre: String? = null,
    val seedDecade: Int? = null,
    val seedArtistId: Long? = null,
    val seedArtistName: String? = null,
)

data class QuickExploreData(
    val genres: List<Pair<String, Int>> = emptyList(),
    val decades: List<Pair<Int, Int>> = emptyList(),
)
