package com.simpleopen.music.domain.model

data class Track(
    val id: Long,
    val title: String,
    val normalizedTitle: String,
    val artistId: Long,
    val artistName: String,
    val albumId: Long,
    val albumTitle: String,
    val albumArtist: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val durationMs: Long = 0L,
    val codec: String? = null,
    val bitDepth: Int? = null,
    val sampleRateHz: Int? = null,
    val bitrateKbps: Int? = null,
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val localUri: String? = null,
    val localPath: String? = null,
    val subsonicServerId: Long? = null,
    val subsonicSongId: String? = null,
    val downloadStatus: DownloadStatus = DownloadStatus.NONE,
    val isFavorite: Boolean = false,
    val hasLocalTagOverrides: Boolean = false,
    val dateAddedEpochMs: Long = 0L,
    val artworkUri: String? = null,
) {
    val audioQuality: AudioQuality
        get() = AudioQuality.fromTrack(this)

    val audioQualityLabel: String
        get() = audioQuality.formatBadge()

    val sourceType: TrackSourceType
        get() = when {
            (!localUri.isNullOrBlank() || !localPath.isNullOrBlank()) && !subsonicSongId.isNullOrBlank() ->
                TrackSourceType.DOWNLOADED_SUBSONIC
            !localUri.isNullOrBlank() || !localPath.isNullOrBlank() -> TrackSourceType.LOCAL
            else -> TrackSourceType.ONLINE_SUBSONIC
        }
}
