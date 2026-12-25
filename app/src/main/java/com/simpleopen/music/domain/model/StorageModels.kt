package com.simpleopen.music.domain.model

data class StorageSummary(
    val downloadsBytes: Long = 0L,
    val downloadCount: Int = 0,
    val streamCacheBytes: Long = 0L,
    val artworkCacheBytes: Long = 0L,
) {
    val totalBytes: Long
        get() = downloadsBytes + streamCacheBytes + artworkCacheBytes
}

data class PlaylistSyncWarning(
    val playlistId: Long,
    val syncedTrackCount: Int,
    val skippedLocalTrackCount: Int,
) {
    val hasSkippedTracks: Boolean
        get() = skippedLocalTrackCount > 0
}
