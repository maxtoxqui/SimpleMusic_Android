package com.simpleopen.music.playlists

import com.simpleopen.music.data.local.playlist.M3uEntry
import com.simpleopen.music.data.local.playlist.M3uPlaylistCodec
import com.simpleopen.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uPlaylistCodecTest {

    private fun sampleTrack(
        id: Long,
        title: String,
        artistName: String = "Artist",
        durationMs: Long = 180_000L,
        localPath: String? = null,
        localUri: String? = null,
    ): Track = Track(
        id = id,
        title = title,
        normalizedTitle = title.lowercase(),
        artistId = id,
        artistName = artistName,
        albumId = id,
        albumTitle = "Album",
        durationMs = durationMs,
        localPath = localPath,
        localUri = localUri,
    )

    @Test
    fun exportAndImportRoundTripPreservesOrderAndMetadata() {
        val tracks = listOf(
            sampleTrack(
                id = 1L,
                title = "Teardrop",
                artistName = "Massive Attack",
                durationMs = 329_000L,
                localPath = "/storage/emulated/0/Music/Massive Attack/Mezzanine/03 Teardrop.flac",
            ),
            sampleTrack(
                id = 2L,
                title = "Angel",
                artistName = "Massive Attack",
                durationMs = 379_500L,
                localUri = "content://media/external/audio/media/42",
            ),
            sampleTrack(
                id = 3L,
                title = "Remote Stream Only",
                artistName = "Boards of Canada",
                durationMs = 240_000L,
            ),
        )

        val exported = M3uPlaylistCodec.export("Late Night FLAC", tracks)

        assertTrue(exported.startsWith("#EXTM3U"))
        assertEquals("Late Night FLAC", M3uPlaylistCodec.parsePlaylistName(exported))

        val entries = M3uPlaylistCodec.parse(exported)
        assertEquals(3, entries.size)
        assertEquals(329, entries[0].durationSeconds)
        assertEquals("Massive Attack", entries[0].artist)
        assertEquals("Teardrop", entries[0].title)
        assertEquals("/storage/emulated/0/Music/Massive Attack/Mezzanine/03 Teardrop.flac", entries[0].location)

        assertEquals(379, entries[1].durationSeconds)
        assertEquals("content://media/external/audio/media/42", entries[1].location)

        assertEquals(240, entries[2].durationSeconds)
        assertEquals("Boards of Canada", entries[2].artist)
        assertEquals("Remote Stream Only", entries[2].title)

        val matched = M3uPlaylistCodec.matchEntriesToTracks(entries, tracks)
        assertEquals(listOf(1L, 2L, 3L), matched.map { it.id })
    }

    @Test
    fun parseHandlesBomCommentsBlankLinesCrlfAndMissingExtInf() {
        val raw = "\uFEFF#EXTM3U\r\n" +
            "#PLAYLIST: Road Trip\r\n" +
            "\r\n" +
            "# This is a regular comment\r\n" +
            "#EXT-X-VERSION:3\r\n" +
            "#EXTINF:215.4,Daft Punk - Instant Crush\r\n" +
            "  ../Music/Daft%20Punk/05%20Instant%20Crush.flac  \r\n" +
            "\r\n" +
            "C:\\Users\\Max\\Music\\Radiohead\\Reckoner.flac\r\n" +
            "#EXTINF:-1,Just A Title\r\n" +
            "file:///storage/emulated/0/Music/Just%20A%20Title.opus\r\n"

        assertEquals("Road Trip", M3uPlaylistCodec.parsePlaylistName(raw))
        val entries = M3uPlaylistCodec.parse(raw)
        assertEquals(3, entries.size)

        assertEquals(215, entries[0].durationSeconds)
        assertEquals("Daft Punk", entries[0].artist)
        assertEquals("Instant Crush", entries[0].title)
        assertEquals("../Music/Daft%20Punk/05%20Instant%20Crush.flac", entries[0].location)

        assertNull(entries[1].durationSeconds)
        assertNull(entries[1].artist)
        assertNull(entries[1].title)
        assertEquals("C:\\Users\\Max\\Music\\Radiohead\\Reckoner.flac", entries[1].location)

        assertEquals(-1, entries[2].durationSeconds)
        assertNull(entries[2].artist)
        assertEquals("Just A Title", entries[2].title)
    }

    @Test
    fun matchesByRelativePathWindowsBackslashesUrlEncodingFilenameAndExtInfFallback() {
        val library = listOf(
            sampleTrack(
                id = 10L,
                title = "Instant Crush",
                artistName = "Daft Punk",
                durationMs = 337_000L,
                localPath = "/storage/emulated/0/Music/Daft Punk/RAM/05 Instant Crush.flac",
            ),
            sampleTrack(
                id = 20L,
                title = "Reckoner",
                artistName = "Radiohead",
                durationMs = 290_000L,
                localPath = "/storage/emulated/0/Music/Radiohead/In Rainbows/07 Reckoner.flac",
            ),
            sampleTrack(
                id = 30L,
                title = "Café del Mar",
                artistName = "Energy 52",
                durationMs = 230_000L,
                localPath = "/storage/emulated/0/Music/Trance/Cafe del Mar.mp3",
            ),
            sampleTrack(
                id = 40L,
                title = "Intro",
                artistName = "The xx",
                durationMs = 127_000L,
                localPath = "/storage/emulated/0/Music/The xx/01.flac",
            ),
            sampleTrack(
                id = 41L,
                title = "Intro",
                artistName = "M83",
                durationMs = 322_000L,
                localPath = "/storage/emulated/0/Music/M83/01.flac",
            ),
        )

        val entries = listOf(
            // URL-encoded relative path
            M3uEntry(location = "Daft%20Punk/RAM/05%20Instant%20Crush.flac"),
            // Windows path with different root directory, matched by suffix/filename
            M3uEntry(location = "D:\\Audio\\Radiohead\\In Rainbows\\07 Reckoner.flac"),
            // Unmatched path, falls back to #EXTINF Artist - Title (ignoring diacritics)
            M3uEntry(
                location = "/unknown/server/track_999.flac",
                artist = "Energy 52",
                title = "Cafe del Mar",
                rawDisplayTitle = "Energy 52 - Cafe del Mar",
            ),
            // Ambiguous filename disambiguated by #EXTINF artist/duration
            M3uEntry(
                location = "/other/path/01.flac",
                durationSeconds = 322,
                artist = "M83",
                title = "Intro",
            ),
            // Unknown song that does not exist in library
            M3uEntry(
                location = "/missing/nowhere.flac",
                artist = "Nobody",
                title = "Nonexistent Track",
            ),
        )

        val matched = M3uPlaylistCodec.matchEntriesToTracks(entries, library)
        assertEquals(listOf(10L, 20L, 30L, 41L), matched.map { it.id })
    }

    @Test
    fun percentDecodePreservesLiteralPlusSign() {
        val decoded = M3uPlaylistCodec.percentDecode("Florence%20+%20The%20Machine/Track%201.flac")
        assertEquals("Florence + The Machine/Track 1.flac", decoded)
    }

    @Test
    fun stemFallbackPreservesNumericTitlesAndStripsTrackPrefixes() {
        val library = listOf(
            sampleTrack(id = 1L, title = "21 Guns", artistName = "Green Day"),
            sampleTrack(id = 2L, title = "Teardrop", artistName = "Massive Attack"),
        )
        val entries = listOf(
            M3uEntry(location = "/other/21 Guns.flac"),
            M3uEntry(location = "/other/03 Teardrop.flac"),
        )

        val matched = M3uPlaylistCodec.matchEntriesToTracks(entries, library)
        assertEquals(listOf(1L, 2L), matched.map { it.id })
    }
}
