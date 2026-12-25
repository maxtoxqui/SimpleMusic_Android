package com.simpleopen.music.domain.playlist

import com.simpleopen.music.domain.model.Track

data class PlaylistSyncPlan(
    val syncableSongIds: List<String>,
    val skippedLocalTrackCount: Int,
    val hasLocalOnlyWarning: Boolean,
    val skippedLocalTracks: List<Track> = emptyList(),
    val targetServerId: Long? = null,
)

/**
 * Pure-Kotlin planner that splits playlist tracks into Subsonic-syncable song IDs
 * (belonging to the target server) versus local-only / other-server tracks that must be
 * skipped on push while preserved locally.
 */
object PlaylistSyncPlanner {

    fun plan(
        tracks: List<Track>,
        targetServerId: Long?,
        syncEnabled: Boolean = true,
    ): PlaylistSyncPlan {
        if (!syncEnabled || targetServerId == null) {
            return PlaylistSyncPlan(
                syncableSongIds = emptyList(),
                skippedLocalTrackCount = 0,
                hasLocalOnlyWarning = false,
                skippedLocalTracks = emptyList(),
                targetServerId = targetServerId,
            )
        }

        val syncableSongIds = ArrayList<String>(tracks.size)
        val skippedLocalTracks = ArrayList<Track>()

        for (track in tracks) {
            val songId = track.subsonicSongId?.takeIf { it.isNotBlank() }
            if (songId != null && track.subsonicServerId == targetServerId) {
                syncableSongIds += songId
            } else {
                skippedLocalTracks += track
            }
        }

        return PlaylistSyncPlan(
            syncableSongIds = syncableSongIds,
            skippedLocalTrackCount = skippedLocalTracks.size,
            hasLocalOnlyWarning = skippedLocalTracks.isNotEmpty(),
            skippedLocalTracks = skippedLocalTracks,
            targetServerId = targetServerId,
        )
    }

    /**
     * Merges remote server track IDs with any existing local-only (or non-target-server) tracks
     * in a synced playlist so a remote pull never deletes local-only songs from Room.
     */
    fun mergeRemoteWithPreservedLocalTracks(
        existingLocalTracks: List<Track>,
        remoteMatchedTrackIds: List<Long>,
        targetServerId: Long,
    ): List<Long> {
        val result = ArrayList<Long>(remoteMatchedTrackIds.size + existingLocalTracks.size)
        result.addAll(remoteMatchedTrackIds)

        val remoteIdSet = remoteMatchedTrackIds.toHashSet()
        for (track in existingLocalTracks) {
            val isOnTargetServer = track.subsonicServerId == targetServerId &&
                !track.subsonicSongId.isNullOrBlank()
            if (!isOnTargetServer && track.id !in remoteIdSet) {
                result += track.id
            }
        }
        return result
    }
}
