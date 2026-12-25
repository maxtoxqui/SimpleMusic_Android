package com.simpleopen.music.domain.model

import kotlinx.serialization.Serializable

enum class PersonalStatsWindow {
    ALL_TIME,
    MONTHLY,
    WEEKLY,
}

enum class ArtistBioSource {
    WIKIPEDIA,
    SUBSONIC,
    LASTFM,
    NONE,
}

@Serializable
data class CommunityTopTrack(
    val title: String,
    val albumName: String? = null,
    val playCount: Long? = null,
    val listenerCount: Long? = null,
    val recordingMbid: String? = null,
)

@Serializable
data class SimilarArtistInfo(
    val name: String,
    val imageUrl: String? = null,
)

data class ResolvedCommunityTrack(
    val rank: Int,
    val communityTrack: CommunityTopTrack,
    val matchedLibraryTrack: Track?,
) {
    val isInLibrary: Boolean
        get() = matchedLibraryTrack != null
}

data class ResolvedSimilarArtist(
    val name: String,
    val imageUrl: String?,
    val libraryArtistId: Long?,
)

data class PersonalTopTrack(
    val rank: Int,
    val track: Track,
    val playCount: Int,
)

data class ArtistProfileData(
    val artistId: Long,
    val musicBrainzId: String? = null,
    val biography: String? = null,
    val bioSource: ArtistBioSource = ArtistBioSource.NONE,
    val bioUrl: String? = null,
    val heroImageUrl: String? = null,
    val countryOrArea: String? = null,
    val activeYears: String? = null,
    val communityTracks: List<CommunityTopTrack> = emptyList(),
    val similarArtists: List<SimilarArtistInfo> = emptyList(),
    val fromCache: Boolean = false,
    val offlineBlocked: Boolean = false,
)
