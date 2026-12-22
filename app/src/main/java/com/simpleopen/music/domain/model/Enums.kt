package com.simpleopen.music.domain.model

enum class DownloadStatus {
    NONE,
    QUEUED,
    DOWNLOADING,
    DOWNLOADED,
    FAILED,
}

enum class TrackSortOrder {
    TITLE_ASC,
    TITLE_DESC,
    ARTIST_ASC,
    ALBUM_ASC,
    YEAR_DESC,
    DATE_ADDED_DESC,
    DURATION_DESC,
}

enum class AlbumSortOrder {
    TITLE_ASC,
    ARTIST_ASC,
    YEAR_DESC,
    DATE_ADDED_DESC,
    TRACK_COUNT_DESC,
}

enum class ArtistSortOrder {
    NAME_ASC,
    ALBUM_COUNT_DESC,
    TRACK_COUNT_DESC,
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
}

enum class ReplayGainMode {
    OFF,
    TRACK,
    ALBUM,
}

enum class AudioFocusPolicy {
    DUCK,
    PAUSE,
}
