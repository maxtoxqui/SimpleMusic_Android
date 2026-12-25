package com.simpleopen.music.playlists

import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.playlist.PlaylistSyncPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistSyncPlannerTest {

    private fun track(
        id: Long,
        title: String,
        serverId: Long? = null,
        songId: String? = null,
        localUri: String? = null,
    ): Track = Track(
        id = id,
        title = title,
        normalizedTitle = title.lowercase(),
        artistId = 1L,
        artistName = "Artist",
        albumId = 1L,
        albumTitle = "Album",
        localUri = localUri,
        subsonicServerId = serverId,
        subsonicSongId = songId,
    )

    @Test
    fun localOnlyDefaultProducesEmptySyncPlanAndNoWarning() {
        val tracks = listOf(
            track(id = 1L, title = "Local 1", localUri = "content://media/1"),
            track(id = 2L, title = "Server 1", serverId = 5L, songId = "song-1"),
        )

        val disabledPlan = PlaylistSyncPlanner.plan(
            tracks = tracks,
            targetServerId = 5L,
            syncEnabled = false,
        )
        assertTrue(disabledPlan.syncableSongIds.isEmpty())
        assertEquals(0, disabledPlan.skippedLocalTrackCount)
        assertFalse(disabledPlan.hasLocalOnlyWarning)

        val noServerPlan = PlaylistSyncPlanner.plan(
            tracks = tracks,
            targetServerId = null,
            syncEnabled = true,
        )
        assertTrue(noServerPlan.syncableSongIds.isEmpty())
        assertEquals(0, noServerPlan.skippedLocalTrackCount)
        assertFalse(noServerPlan.hasLocalOnlyWarning)
    }

    @Test
    fun mixedLocalAndServerTracksReportsAccurateSkippedCountAndSubset() {
        val tracks = listOf(
            track(id = 1L, title = "Local Only", localUri = "content://media/1"),
            track(id = 2L, title = "Server A Track 1", serverId = 10L, songId = "s-101"),
            track(id = 3L, title = "Other Server Track", serverId = 20L, songId = "s-201"),
            track(id = 4L, title = "Downloaded Server A Track", serverId = 10L, songId = "s-102", localUri = "content://media/4"),
            track(id = 5L, title = "Another Local", localUri = "content://media/5"),
        )

        val plan = PlaylistSyncPlanner.plan(
            tracks = tracks,
            targetServerId = 10L,
            syncEnabled = true,
        )

        assertEquals(listOf("s-101", "s-102"), plan.syncableSongIds)
        assertEquals(3, plan.skippedLocalTrackCount)
        assertTrue(plan.hasLocalOnlyWarning)
        assertEquals(listOf(1L, 3L, 5L), plan.skippedLocalTracks.map { it.id })
    }

    @Test
    fun allMatchingServerTracksProducesZeroWarning() {
        val tracks = listOf(
            track(id = 1L, title = "One", serverId = 7L, songId = "id-1"),
            track(id = 2L, title = "Two", serverId = 7L, songId = "id-2"),
        )

        val plan = PlaylistSyncPlanner.plan(tracks = tracks, targetServerId = 7L)

        assertEquals(listOf("id-1", "id-2"), plan.syncableSongIds)
        assertEquals(0, plan.skippedLocalTrackCount)
        assertFalse(plan.hasLocalOnlyWarning)
        assertTrue(plan.skippedLocalTracks.isEmpty())
    }

    @Test
    fun mergeRemoteWithPreservedLocalTracksNeverDropsLocalSongs() {
        val existingLocal = listOf(
            track(id = 1L, title = "Local Song", localUri = "content://media/1"),
            track(id = 2L, title = "Old Remote Song", serverId = 10L, songId = "s-1"),
            track(id = 3L, title = "Other Server Song", serverId = 99L, songId = "s-99"),
        )

        val merged = PlaylistSyncPlanner.mergeRemoteWithPreservedLocalTracks(
            existingLocalTracks = existingLocal,
            remoteMatchedTrackIds = listOf(2L, 4L),
            targetServerId = 10L,
        )

        assertEquals(listOf(2L, 4L, 1L, 3L), merged)
    }
}
