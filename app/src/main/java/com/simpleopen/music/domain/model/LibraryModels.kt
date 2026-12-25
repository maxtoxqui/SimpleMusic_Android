package com.simpleopen.music.domain.model

data class LibraryStats(
    val trackCount: Int = 0,
    val albumCount: Int = 0,
    val artistCount: Int = 0,
    val totalDurationMs: Long = 0L,
)

data class SearchResults(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
}

sealed interface ScanState {
    data object Idle : ScanState

    data class Scanning(
        val scannedCount: Int = 0,
        val totalCount: Int = 0,
        val currentFile: String? = null,
    ) : ScanState {
        val progress: Float
            get() = if (totalCount > 0) {
                (scannedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
    }

    data class Completed(
        val tracksFound: Int,
        val albumsFound: Int,
        val artistsFound: Int,
    ) : ScanState

    data class Error(
        val message: String,
    ) : ScanState
}

data class RestoredQueue(
    val tracks: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val positionMs: Long = 0L,
)
