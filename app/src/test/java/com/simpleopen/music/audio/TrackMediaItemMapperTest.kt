package com.simpleopen.music.audio

import com.simpleopen.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackMediaItemMapperTest {

    @Test
    fun `toMediaItem preserves playable URI in both localConfiguration and requestMetadata for IPC`() {
        val track = sampleTrack(
            id = 42L,
            localUri = "content://media/external/audio/media/42",
            replayGainTrackDb = -6.25f,
            replayGainAlbumDb = -5.10f,
        )

        val item = TrackMediaItemMapper.toMediaItem(track)

        assertEquals("42", item.mediaId)
        assertNotNull(item.localConfiguration)
        assertEquals(
            "content://media/external/audio/media/42",
            item.localConfiguration?.uri?.toString(),
        )
        assertEquals(
            "content://media/external/audio/media/42",
            item.requestMetadata.mediaUri?.toString(),
        )
        assertEquals(42L, TrackMediaItemMapper.extractTrackId(item))
        assertEquals(-6.25f, TrackMediaItemMapper.extractReplayGainTrackDb(item)!!, 0.001f)
        assertEquals(-5.10f, TrackMediaItemMapper.extractReplayGainAlbumDb(item)!!, 0.001f)
    }

    @Test
    fun `toMediaItem falls back to file URI when localUri is absent`() {
        val track = sampleTrack(
            id = 7L,
            localUri = null,
            localPath = "/storage/emulated/0/Music/test.flac",
            replayGainTrackDb = null,
            replayGainAlbumDb = null,
        )

        val item = TrackMediaItemMapper.toMediaItem(track)

        assertEquals(
            "file:///storage/emulated/0/Music/test.flac",
            item.requestMetadata.mediaUri?.toString(),
        )
        assertNull(TrackMediaItemMapper.extractReplayGainTrackDb(item))
        assertNull(TrackMediaItemMapper.extractReplayGainAlbumDb(item))
    }

    @Test
    fun `toMediaItem carries Subsonic extras and preserves local-first URI for downloaded tracks`() {
        val track = sampleTrack(
            id = 99L,
            localUri = "content://media/external/audio/media/99",
            replayGainTrackDb = -4.0f,
            replayGainAlbumDb = null,
            subsonicServerId = 5L,
            subsonicSongId = "song-abc-123",
        )

        val item = TrackMediaItemMapper.toMediaItem(track)

        assertEquals("content://media/external/audio/media/99", item.localConfiguration?.uri?.toString())
        assertEquals("content://media/external/audio/media/99", item.requestMetadata.mediaUri?.toString())
        assertEquals(5L, TrackMediaItemMapper.extractSubsonicServerId(item))
        assertEquals("song-abc-123", TrackMediaItemMapper.extractSubsonicSongId(item))
    }

    @Test
    fun `toMediaItem leaves URI null for remote-only Subsonic track so service resolves stream URL`() {
        val track = sampleTrack(
            id = 100L,
            localUri = null,
            localPath = null,
            replayGainTrackDb = null,
            replayGainAlbumDb = null,
            subsonicServerId = 3L,
            subsonicSongId = "remote-song-77",
        )

        val item = TrackMediaItemMapper.toMediaItem(track)

        assertNull(item.localConfiguration)
        assertNull(item.requestMetadata.mediaUri)
        assertEquals(3L, TrackMediaItemMapper.extractSubsonicServerId(item))
        assertEquals("remote-song-77", TrackMediaItemMapper.extractSubsonicSongId(item))
    }

    private fun sampleTrack(
        id: Long,
        localUri: String?,
        localPath: String? = null,
        replayGainTrackDb: Float?,
        replayGainAlbumDb: Float?,
        subsonicServerId: Long? = null,
        subsonicSongId: String? = null,
    ) = Track(
        id = id,
        title = "Hi-Res Song",
        normalizedTitle = "hi-res song",
        artistId = 1L,
        artistName = "Artist",
        albumId = 2L,
        albumTitle = "Album",
        albumArtist = "Artist",
        trackNumber = 1,
        discNumber = 1,
        year = 2024,
        genre = "Rock",
        durationMs = 210_000L,
        codec = "FLAC",
        bitDepth = 24,
        sampleRateHz = 96_000,
        bitrateKbps = 2800,
        replayGainTrackDb = replayGainTrackDb,
        replayGainAlbumDb = replayGainAlbumDb,
        localUri = localUri,
        localPath = localPath,
        subsonicServerId = subsonicServerId,
        subsonicSongId = subsonicSongId,
    )
}
