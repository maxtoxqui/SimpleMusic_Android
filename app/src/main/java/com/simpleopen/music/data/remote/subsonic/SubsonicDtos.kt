package com.simpleopen.music.data.remote.subsonic

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SubsonicResponseEnvelope(
    @SerialName("subsonic-response")
    val response: SubsonicResponseBody,
)

@Serializable
data class SubsonicResponseBody(
    val status: String = "",
    val version: String = "",
    val type: String? = null,
    val serverVersion: String? = null,
    val openSubsonic: Boolean? = null,
    val error: SubsonicErrorDto? = null,
    val artists: SubsonicArtistsContainer? = null,
    val artist: SubsonicArtistDetailDto? = null,
    val album: SubsonicAlbumDetailDto? = null,
    val playlists: SubsonicPlaylistsContainer? = null,
    val playlist: SubsonicPlaylistDetailDto? = null,
    val similarSongs2: SubsonicSimilarSongs2Container? = null,
    val lyricsList: SubsonicLyricsListDto? = null,
    val lyrics: SubsonicLegacyLyricsDto? = null,
    val artistInfo2: SubsonicArtistInfo2Dto? = null,
    val topSongs: SubsonicTopSongsContainer? = null,
    val searchResult3: SubsonicSearchResult3Dto? = null,
) {
    val isOk: Boolean get() = status.equals("ok", ignoreCase = true)
}

@Serializable
data class SubsonicErrorDto(
    val code: Int = 0,
    val message: String = "",
)

@Serializable
data class SubsonicArtistsContainer(
    val ignoredArticles: String? = null,
    val index: List<SubsonicArtistIndexDto> = emptyList(),
)

@Serializable
data class SubsonicArtistIndexDto(
    val name: String = "",
    val artist: List<SubsonicArtistSummaryDto> = emptyList(),
)

@Serializable
data class SubsonicArtistSummaryDto(
    val id: String,
    val name: String = "",
    val coverArt: String? = null,
    val albumCount: Int = 0,
    val artistImageUrl: String? = null,
) {
    fun toModel(): SubsonicArtistSummary = SubsonicArtistSummary(
        id = id,
        name = name,
        coverArt = coverArt,
        albumCount = albumCount,
        artistImageUrl = artistImageUrl?.takeIf { it.isNotBlank() },
    )
}

@Serializable
data class SubsonicArtistDetailDto(
    val id: String,
    val name: String = "",
    val coverArt: String? = null,
    val albumCount: Int = 0,
    val album: List<SubsonicAlbumSummaryDto> = emptyList(),
)

@Serializable
data class SubsonicAlbumSummaryDto(
    val id: String,
    val name: String = "",
    val title: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val duration: Int = 0,
    val year: Int? = null,
    val genre: String? = null,
    val created: String? = null,
) {
    fun toModel(): SubsonicAlbumSummary = SubsonicAlbumSummary(
        id = id,
        name = name.ifBlank { title.orEmpty() },
        artist = artist,
        artistId = artistId,
        coverArt = coverArt,
        songCount = songCount,
        durationSeconds = duration,
        year = year,
        genre = genre,
        created = created,
    )
}

@Serializable
data class SubsonicAlbumDetailDto(
    val id: String,
    val name: String = "",
    val title: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val duration: Int = 0,
    val year: Int? = null,
    val genre: String? = null,
    val created: String? = null,
    val song: List<SubsonicSongDto> = emptyList(),
) {
    fun toModel(): SubsonicAlbumDetail = SubsonicAlbumDetail(
        id = id,
        name = name.ifBlank { title.orEmpty() },
        artist = artist,
        artistId = artistId,
        coverArt = coverArt,
        songCount = songCount,
        durationSeconds = duration,
        year = year,
        genre = genre,
        created = created,
        songs = song.map { it.toModel() },
    )
}

@Serializable
data class SubsonicReplayGainDto(
    val trackGain: Float? = null,
    val albumGain: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
    val baseGain: Float? = null,
    val fallbackGain: Float? = null,
)

@Serializable
data class SubsonicSongDto(
    val id: String,
    val parent: String? = null,
    val title: String = "",
    val album: String? = null,
    val albumId: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val displayArtist: String? = null,
    val displayAlbumArtist: String? = null,
    val track: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val coverArt: String? = null,
    val size: Long? = null,
    val contentType: String? = null,
    val suffix: String? = null,
    val duration: Int? = null,
    val bitRate: Int? = null,
    val bitDepth: Int? = null,
    val samplingRate: Int? = null,
    val channelCount: Int? = null,
    val path: String? = null,
    val starred: String? = null,
    val created: String? = null,
    val replayGain: SubsonicReplayGainDto? = null,
) {
    fun toModel(): SubsonicSong = SubsonicSong(
        id = id,
        title = title,
        album = album,
        albumId = albumId,
        artist = artist ?: displayArtist,
        artistId = artistId,
        albumArtist = displayAlbumArtist,
        trackNumber = track,
        discNumber = discNumber,
        year = year,
        genre = genre,
        coverArt = coverArt,
        sizeBytes = size,
        contentType = contentType,
        suffix = suffix,
        durationSeconds = duration,
        bitrateKbps = bitRate,
        bitDepth = bitDepth,
        sampleRateHz = samplingRate,
        path = path,
        isStarred = !starred.isNullOrBlank(),
        created = created,
        replayGainTrackDb = replayGain?.trackGain,
        replayGainAlbumDb = replayGain?.albumGain,
    )
}

@Serializable
data class SubsonicPlaylistsContainer(
    val playlist: List<SubsonicPlaylistSummaryDto> = emptyList(),
)

@Serializable
data class SubsonicPlaylistSummaryDto(
    val id: String,
    val name: String = "",
    val comment: String? = null,
    val owner: String? = null,
    val public: Boolean? = null,
    val songCount: Int = 0,
    val duration: Int = 0,
    val created: String? = null,
    val changed: String? = null,
    val coverArt: String? = null,
) {
    fun toModel(): SubsonicPlaylistSummary = SubsonicPlaylistSummary(
        id = id,
        name = name,
        comment = comment,
        owner = owner,
        songCount = songCount,
        durationSeconds = duration,
        coverArt = coverArt,
        changed = changed,
    )
}

@Serializable
data class SubsonicPlaylistDetailDto(
    val id: String,
    val name: String = "",
    val comment: String? = null,
    val owner: String? = null,
    val public: Boolean? = null,
    val songCount: Int = 0,
    val duration: Int = 0,
    val created: String? = null,
    val changed: String? = null,
    val coverArt: String? = null,
    val entry: List<SubsonicSongDto> = emptyList(),
) {
    fun toModel(): SubsonicPlaylistDetail = SubsonicPlaylistDetail(
        id = id,
        name = name,
        comment = comment,
        owner = owner,
        songCount = songCount,
        durationSeconds = duration,
        coverArt = coverArt,
        changed = changed,
        songs = entry.map { it.toModel() },
    )
}

@Serializable
data class SubsonicSimilarSongs2Container(
    val song: List<SubsonicSongDto> = emptyList(),
)

// --- Public clean models returned by SubsonicApiClient ---

data class SubsonicArtistSummary(
    val id: String,
    val name: String,
    val coverArt: String? = null,
    val albumCount: Int = 0,
    val artistImageUrl: String? = null,
)

data class SubsonicAlbumSummary(
    val id: String,
    val name: String,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val durationSeconds: Int = 0,
    val year: Int? = null,
    val genre: String? = null,
    val created: String? = null,
)

data class SubsonicAlbumDetail(
    val id: String,
    val name: String,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val durationSeconds: Int = 0,
    val year: Int? = null,
    val genre: String? = null,
    val created: String? = null,
    val songs: List<SubsonicSong> = emptyList(),
)

data class SubsonicSong(
    val id: String,
    val title: String,
    val album: String? = null,
    val albumId: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val albumArtist: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val coverArt: String? = null,
    val sizeBytes: Long? = null,
    val contentType: String? = null,
    val suffix: String? = null,
    val durationSeconds: Int? = null,
    val bitrateKbps: Int? = null,
    val bitDepth: Int? = null,
    val sampleRateHz: Int? = null,
    val path: String? = null,
    val isStarred: Boolean = false,
    val created: String? = null,
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
)

data class SubsonicPlaylistSummary(
    val id: String,
    val name: String,
    val comment: String? = null,
    val owner: String? = null,
    val songCount: Int = 0,
    val durationSeconds: Int = 0,
    val coverArt: String? = null,
    val changed: String? = null,
)

data class SubsonicPlaylistDetail(
    val id: String,
    val name: String,
    val comment: String? = null,
    val owner: String? = null,
    val songCount: Int = 0,
    val durationSeconds: Int = 0,
    val coverArt: String? = null,
    val changed: String? = null,
    val songs: List<SubsonicSong> = emptyList(),
)

@Serializable
data class SubsonicLyricsListDto(
    val structuredLyrics: List<SubsonicStructuredLyricsDto> = emptyList(),
)

@Serializable
data class SubsonicStructuredLyricsDto(
    val displayArtist: String? = null,
    val displayTitle: String? = null,
    val lang: String? = null,
    val offset: Long? = null,
    val synced: Boolean = false,
    val line: List<SubsonicStructuredLyricLineDto> = emptyList(),
)

@Serializable
data class SubsonicStructuredLyricLineDto(
    val start: Long? = null,
    val value: String = "",
)

@Serializable
data class SubsonicLegacyLyricsDto(
    val artist: String? = null,
    val title: String? = null,
    val value: String? = null,
)

data class SubsonicLyricsResult(
    val syncedLrc: String?,
    val plainLyrics: String?,
)

@Serializable
data class SubsonicArtistInfo2Dto(
    val biography: String? = null,
    val musicBrainzId: String? = null,
    val lastFmUrl: String? = null,
    val smallImageUrl: String? = null,
    val mediumImageUrl: String? = null,
    val largeImageUrl: String? = null,
    val similarArtist: List<SubsonicArtistSummaryDto> = emptyList(),
)

@Serializable
data class SubsonicTopSongsContainer(
    val song: List<SubsonicSongDto> = emptyList(),
)

@Serializable
data class SubsonicSearchResult3Dto(
    val artist: List<SubsonicArtistSummaryDto> = emptyList(),
)

data class SubsonicArtistInfo(
    val biography: String? = null,
    val musicBrainzId: String? = null,
    val lastFmUrl: String? = null,
    val imageUrl: String? = null,
    val similarArtists: List<SubsonicArtistSummary> = emptyList(),
)
