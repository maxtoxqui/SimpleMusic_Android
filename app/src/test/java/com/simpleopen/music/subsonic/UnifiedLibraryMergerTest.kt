package com.simpleopen.music.subsonic

import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.data.remote.subsonic.UnifiedLibraryMerger
import com.simpleopen.music.domain.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedLibraryMergerTest {

    private fun localTrack(
        id: Long,
        title: String,
        artist: String = "Pink Floyd",
        album: String = "The Dark Side of the Moon",
        trackNumber: Int? = 1,
        localUri: String? = "content://media/external/audio/media/$id",
        localPath: String? = "/storage/emulated/0/Music/$title.flac",
        downloadStatus: DownloadStatus = DownloadStatus.NONE,
        isFavorite: Boolean = false,
        hasLocalTagOverrides: Boolean = false,
        subsonicServerId: Long? = null,
        subsonicSongId: String? = null,
        durationMs: Long = 240_000L,
    ) = TrackEntity(
        id = id,
        title = title,
        normalizedTitle = UnifiedLibraryMerger.normalizeSortKey(title),
        artistId = 10L,
        artistName = artist,
        albumId = 20L,
        albumTitle = album,
        albumArtist = artist,
        trackNumber = trackNumber,
        discNumber = 1,
        year = 1973,
        genre = "Progressive Rock",
        durationMs = durationMs,
        codec = "FLAC",
        bitDepth = 24,
        sampleRateHz = 96000,
        bitrateKbps = 2800,
        replayGainTrackDb = -6.5f,
        replayGainAlbumDb = -6.1f,
        localUri = localUri,
        localPath = localPath,
        subsonicServerId = subsonicServerId,
        subsonicSongId = subsonicSongId,
        downloadStatus = downloadStatus,
        isFavorite = isFavorite,
        hasLocalTagOverrides = hasLocalTagOverrides,
        dateAddedEpochMs = 1_700_000_000_000L,
        artworkUri = "content://media/external/audio/albumart/20",
    )

    private fun remoteTrack(
        songId: String,
        title: String,
        artist: String = "Pink Floyd",
        album: String = "The Dark Side of the Moon",
        trackNumber: Int? = 1,
        serverId: Long = 1L,
        isFavorite: Boolean = false,
        durationMs: Long = 240_000L,
    ) = TrackEntity(
        id = UnifiedLibraryMerger.stablePositiveId("subsonic:$serverId:$songId"),
        title = title,
        normalizedTitle = UnifiedLibraryMerger.normalizeSortKey(title),
        artistId = 0L,
        artistName = artist,
        albumId = 0L,
        albumTitle = album,
        albumArtist = artist,
        trackNumber = trackNumber,
        discNumber = 1,
        year = 1973,
        genre = "Rock",
        durationMs = durationMs,
        codec = "FLAC",
        bitDepth = 16,
        sampleRateHz = 44100,
        bitrateKbps = 950,
        replayGainTrackDb = null,
        replayGainAlbumDb = null,
        localUri = null,
        localPath = null,
        subsonicServerId = serverId,
        subsonicSongId = songId,
        downloadStatus = DownloadStatus.NONE,
        isFavorite = isFavorite,
        hasLocalTagOverrides = false,
        dateAddedEpochMs = 1_700_000_100_000L,
        artworkUri = "https://music.example.com/rest/getCoverArt?id=al-1",
    )

    @Test
    fun mergeMatchesBySubsonicSongIdWithoutCreatingDuplicates() {
        val existing = listOf(
            localTrack(
                id = 1001L,
                title = "Time",
                trackNumber = 4,
                downloadStatus = DownloadStatus.DOWNLOADED,
                isFavorite = true,
                subsonicServerId = 1L,
                subsonicSongId = "song-time",
            ),
        )
        val incoming = listOf(
            remoteTrack(
                songId = "song-time",
                title = "Time (2011 Remaster)",
                trackNumber = 4,
                isFavorite = false,
            ),
        )

        val result = UnifiedLibraryMerger.merge(
            serverId = 1L,
            existingTracks = existing,
            incomingSubsonicTracks = incoming,
        )

        assertEquals(1, result.mergedTracks.size)
        val track = result.mergedTracks.single()
        assertEquals(1001L, track.id)
        assertEquals("song-time", track.subsonicSongId)
        assertEquals(1L, track.subsonicServerId)
        assertEquals("Time (2011 Remaster)", track.title)
        assertEquals("content://media/external/audio/media/1001", track.localUri)
        assertEquals("/storage/emulated/0/Music/Time.flac", track.localPath)
        assertEquals(DownloadStatus.DOWNLOADED, track.downloadStatus)
        assertTrue(track.isFavorite)
        // Local hi-res technical fields preserved over server metadata
        assertEquals(24, track.bitDepth)
        assertEquals(96000, track.sampleRateHz)
    }

    @Test
    fun mergeLinksPreExistingLocalFlacByNormalizedMetadataWithZeroDuplicates() {
        val existing = listOf(
            localTrack(
                id = 42L,
                title = "Café del Mar",
                artist = "José Padilla",
                album = "Ibiza Sunset",
                trackNumber = 2,
                downloadStatus = DownloadStatus.NONE,
                isFavorite = true,
            ),
        )
        val incoming = listOf(
            remoteTrack(
                songId = "srv-cafe",
                title = "Cafe del Mar",
                artist = "Jose Padilla",
                album = "Ibiza Sunset",
                trackNumber = 2,
            ),
            remoteTrack(
                songId = "srv-new",
                title = "Breathe",
                artist = "Pink Floyd",
                album = "The Dark Side of the Moon",
                trackNumber = 2,
            ),
        )

        val result = UnifiedLibraryMerger.merge(
            serverId = 1L,
            existingTracks = existing,
            incomingSubsonicTracks = incoming,
        )

        assertEquals(2, result.mergedTracks.size)
        val linked = result.mergedTracks.first { it.subsonicSongId == "srv-cafe" }
        assertEquals(42L, linked.id)
        assertNotNull(linked.localUri)
        assertEquals("/storage/emulated/0/Music/Café del Mar.flac", linked.localPath)
        assertTrue(linked.isFavorite)

        val remoteOnly = result.mergedTracks.first { it.subsonicSongId == "srv-new" }
        assertNull(remoteOnly.localUri)
        assertEquals(DownloadStatus.NONE, remoteOnly.downloadStatus)
    }

    @Test
    fun mergeFuzzyFallbackMatchesMissingTrackNumberAndPunctuation() {
        val existing = listOf(
            localTrack(
                id = 77L,
                title = "Us & Them",
                artist = "Pink Floyd",
                album = "The Dark Side of the Moon",
                trackNumber = null,
                durationMs = 469_000L,
            ),
        )
        val incoming = listOf(
            remoteTrack(
                songId = "srv-us-them",
                title = "Us and Them",
                artist = "Pink Floyd",
                album = "The Dark Side of the Moon",
                trackNumber = 7,
                durationMs = 470_000L,
            ),
        )

        val result = UnifiedLibraryMerger.merge(
            serverId = 1L,
            existingTracks = existing,
            incomingSubsonicTracks = incoming,
        )

        assertEquals(1, result.mergedTracks.size)
        val merged = result.mergedTracks.single()
        assertEquals(77L, merged.id)
        assertEquals("srv-us-them", merged.subsonicSongId)
        assertEquals("content://media/external/audio/media/77", merged.localUri)
    }

    @Test
    fun mergePreservesLocalMetadataWhenHasLocalTagOverridesIsTrue() {
        val existing = listOf(
            localTrack(
                id = 55L,
                title = "My Custom Title",
                artist = "My Custom Artist",
                album = "My Custom Album",
                trackNumber = 9,
                isFavorite = true,
                hasLocalTagOverrides = true,
                subsonicServerId = 1L,
                subsonicSongId = "srv-override",
            ),
        )
        val incoming = listOf(
            remoteTrack(
                songId = "srv-override",
                title = "Server Overwrite Title",
                artist = "Server Artist",
                album = "Server Album",
                trackNumber = 1,
                isFavorite = false,
            ),
        )

        val result = UnifiedLibraryMerger.merge(
            serverId = 1L,
            existingTracks = existing,
            incomingSubsonicTracks = incoming,
        )

        assertEquals(1, result.mergedTracks.size)
        val track = result.mergedTracks.single()
        assertEquals("My Custom Title", track.title)
        assertEquals("My Custom Artist", track.artistName)
        assertEquals("My Custom Album", track.albumTitle)
        assertEquals(9, track.trackNumber)
        assertTrue(track.hasLocalTagOverrides)
        assertTrue(track.isFavorite)
        assertNotNull(track.localUri)
    }

    @Test
    fun mergeRemovesDeletedRemoteTracksButDetachesDownloadedLocalFiles() {
        val downloadedDeletedOnServer = localTrack(
            id = 200L,
            title = "Downloaded Song",
            downloadStatus = DownloadStatus.DOWNLOADED,
            subsonicServerId = 1L,
            subsonicSongId = "deleted-downloaded",
        )
        val remoteOnlyDeletedOnServer = remoteTrack(
            songId = "deleted-remote",
            title = "Gone Remote Song",
        )
        val otherServerTrack = remoteTrack(
            songId = "other-srv-song",
            title = "Other Server Song",
            serverId = 2L,
        )

        val result = UnifiedLibraryMerger.merge(
            serverId = 1L,
            existingTracks = listOf(downloadedDeletedOnServer, remoteOnlyDeletedOnServer, otherServerTrack),
            incomingSubsonicTracks = emptyList(),
        )

        assertEquals(listOf(remoteOnlyDeletedOnServer.id), result.removedRemoteTrackIds)
        assertEquals(1, result.detachedLocalTracks.size)
        val detached = result.detachedLocalTracks.single()
        assertEquals(200L, detached.id)
        assertNull(detached.subsonicServerId)
        assertNull(detached.subsonicSongId)
        assertNotNull(detached.localUri)
        assertEquals(DownloadStatus.DOWNLOADED, detached.downloadStatus)

        assertEquals(2, result.mergedTracks.size)
        assertFalse(result.mergedTracks.any { it.id == remoteOnlyDeletedOnServer.id })
        assertTrue(result.mergedTracks.any { it.id == otherServerTrack.id && it.subsonicServerId == 2L })
    }
}
