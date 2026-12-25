package com.simpleopen.music.storage

import com.simpleopen.music.data.local.storage.DownloadStorageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadPathSanitizerTest {

    @Test
    fun `buildRelativeDestination formats zero-padded track number and preserves exact flac extension`() {
        val dest = DownloadStorageManager.buildRelativeDestination(
            artist = "Miles Davis",
            album = "Kind of Blue",
            trackNumber = 1,
            title = "So What",
            extension = "flac",
        )

        assertEquals("SimpleMusic/Miles Davis/Kind of Blue/01 - So What.flac", dest)
    }

    @Test
    fun `buildRelativeDestination preserves two-digit and three-digit track numbers`() {
        val track12 = DownloadStorageManager.buildRelativeDestination(
            artist = "Pink Floyd",
            album = "The Wall",
            trackNumber = 12,
            title = "Comfortably Numb",
            extension = ".FLAC",
        )
        val track105 = DownloadStorageManager.buildRelativeDestination(
            artist = "Various",
            album = "Box Set",
            trackNumber = 105,
            title = "Encore",
            extension = "wav",
        )

        assertEquals("SimpleMusic/Pink Floyd/The Wall/12 - Comfortably Numb.flac", track12)
        assertEquals("SimpleMusic/Various/Box Set/105 - Encore.wav", track105)
    }

    @Test
    fun `buildRelativeDestination omits track prefix when track number is null or non-positive`() {
        val noTrackNum = DownloadStorageManager.buildRelativeDestination(
            artist = "Daft Punk",
            album = "Random Access Memories",
            trackNumber = null,
            title = "Giorgio by Moroder",
            extension = "opus",
        )
        val zeroTrackNum = DownloadStorageManager.buildRelativeDestination(
            artist = "Daft Punk",
            album = "Random Access Memories",
            trackNumber = 0,
            title = "Instant Crush",
            extension = "alac",
        )

        assertEquals(
            "SimpleMusic/Daft Punk/Random Access Memories/Giorgio by Moroder.opus",
            noTrackNum,
        )
        assertEquals(
            "SimpleMusic/Daft Punk/Random Access Memories/Instant Crush.alac",
            zeroTrackNum,
        )
    }

    @Test
    fun `buildRelativeDestination strips illegal path characters`() {
        val dest = DownloadStorageManager.buildRelativeDestination(
            artist = "AC/DC: Live?",
            album = "Back*In\"Black<2024>|Remaster",
            trackNumber = 3,
            title = "Hells\\Bells?*",
            extension = "mp3",
        )

        assertEquals(
            "SimpleMusic/AC DC Live/Back In Black 2024 Remaster/03 - Hells Bells.mp3",
            dest,
        )
        val segments = dest.split("/")
        assertEquals(4, segments.size)
        assertFalse(dest.contains(":"))
        assertFalse(dest.contains("*"))
        assertFalse(dest.contains("?"))
        assertFalse(dest.contains("\""))
        assertFalse(dest.contains("<"))
        assertFalse(dest.contains(">"))
        assertFalse(dest.contains("|"))
        assertFalse(dest.contains("\\"))
    }

    @Test
    fun `buildRelativeDestination prevents path traversal sequences`() {
        val dest = DownloadStorageManager.buildRelativeDestination(
            artist = "../../etc",
            album = "..\\..\\Windows\\System32",
            trackNumber = 4,
            title = "../secret..file...",
            extension = "..flac",
        )

        assertFalse(dest.contains(".."))
        val segments = dest.split("/")
        assertEquals(4, segments.size)
        assertEquals("SimpleMusic", segments[0])
        assertEquals("etc", segments[1])
        assertEquals("Windows System32", segments[2])
        assertTrue(segments[3].startsWith("04 - "))
        assertTrue(segments[3].endsWith(".flac"))
    }

    @Test
    fun `buildRelativeDestination uses safe defaults when segments are traversal-only or blank`() {
        val dest = DownloadStorageManager.buildRelativeDestination(
            artist = "../..",
            album = "   ...   ",
            trackNumber = 2,
            title = "",
            extension = null,
        )

        assertEquals("SimpleMusic/Unknown Artist/Unknown Album/02 - Untitled.flac", dest)
    }

    @Test
    fun `inferExtension prioritizes Content-Disposition then Content-Type then codec`() {
        assertEquals(
            "flac",
            DownloadStorageManager.inferExtension(
                contentDisposition = "attachment; filename=\"01 - Track.flac\"",
                contentType = "application/octet-stream",
                trackCodec = "MP3",
            ),
        )
        assertEquals(
            "opus",
            DownloadStorageManager.inferExtension(
                contentDisposition = "attachment; filename*=UTF-8''02%20-%20Song.opus",
                contentType = "audio/ogg",
                trackCodec = null,
            ),
        )
        assertEquals(
            "wav",
            DownloadStorageManager.inferExtension(
                contentDisposition = null,
                contentType = "audio/wav; charset=binary",
                trackCodec = null,
            ),
        )
        assertEquals(
            "alac",
            DownloadStorageManager.inferExtension(
                contentDisposition = null,
                contentType = "audio/mp4",
                trackCodec = "ALAC",
            ),
        )
        assertEquals(
            "flac",
            DownloadStorageManager.inferExtension(
                contentDisposition = null,
                contentType = "application/octet-stream",
                trackCodec = "FLAC",
            ),
        )
    }
}
