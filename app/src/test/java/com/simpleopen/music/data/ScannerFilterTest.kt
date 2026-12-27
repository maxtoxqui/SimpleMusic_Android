package com.simpleopen.music.data

import com.simpleopen.music.data.local.scanner.ScannerFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannerFilterTest {

    @Test
    fun excludesShortAudioClipsBelowMinimumDuration() {
        val path = "/storage/emulated/0/Music/Track.flac"

        assertFalse(
            ScannerFilter.shouldInclude(
                path = path,
                durationMs = 29_999L,
                minDurationSeconds = 30,
            ),
        )
        assertTrue(
            ScannerFilter.shouldInclude(
                path = path,
                durationMs = 30_000L,
                minDurationSeconds = 30,
            ),
        )
        assertTrue(
            ScannerFilter.shouldInclude(
                path = path,
                durationMs = 5_000L,
                minDurationSeconds = 0,
            ),
        )
    }

    @Test
    fun blacklistExcludesMatchingFolderAndSubfolders() {
        val blacklist = setOf(
            "/storage/emulated/0/WhatsApp/Media/WhatsApp Audio",
            "/storage/emulated/0/Ringtones",
        )

        assertFalse(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/WhatsApp/Media/WhatsApp Audio/PTT-2026.opus",
                durationMs = 120_000L,
                blacklistedFolders = blacklist,
            ),
        )
        assertFalse(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Ringtones/Custom/alarm.mp3",
                durationMs = 120_000L,
                blacklistedFolders = blacklist,
            ),
        )
        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/Album/01.flac",
                durationMs = 200_000L,
                blacklistedFolders = blacklist,
            ),
        )
    }

    @Test
    fun whitelistRestrictsToSelectedFoldersWithDirectoryBoundary() {
        val whitelist = setOf("/storage/emulated/0/Music/Pop")

        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/Pop/Artist/Song.flac",
                durationMs = 180_000L,
                whitelistedFolders = whitelist,
            ),
        )
        assertFalse(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/Popcorn/Song.mp3",
                durationMs = 180_000L,
                whitelistedFolders = whitelist,
            ),
        )
        assertFalse(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Downloads/podcast.mp3",
                durationMs = 600_000L,
                whitelistedFolders = whitelist,
            ),
        )
    }

    @Test
    fun blacklistTakesPrecedenceOverWhitelist() {
        val whitelist = setOf("/storage/emulated/0/Music")
        val blacklist = setOf("/storage/emulated/0/Music/VoiceMemos")

        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/FLAC/01.flac",
                durationMs = 240_000L,
                whitelistedFolders = whitelist,
                blacklistedFolders = blacklist,
            ),
        )
        assertFalse(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/VoiceMemos/memo.m4a",
                durationMs = 240_000L,
                whitelistedFolders = whitelist,
                blacklistedFolders = blacklist,
            ),
        )
    }

    @Test
    fun normalizesSafTreeUrisAndRelativePaths() {
        val safWhitelist = setOf(
            "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FHiRes",
        )

        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/HiRes/Album/01.flac",
                durationMs = 200_000L,
                whitelistedFolders = safWhitelist,
            ),
        )
        assertTrue(
            ScannerFilter.shouldInclude(
                path = "Music/HiRes/Album/02.flac",
                durationMs = 200_000L,
                whitelistedFolders = safWhitelist,
            ),
        )
        assertFalse(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/Other/03.flac",
                durationMs = 200_000L,
                whitelistedFolders = safWhitelist,
            ),
        )
    }

    @Test
    fun preservesLiteralPlusSignInSafFolderNames() {
        val safWhitelist = setOf(
            "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FRock+Roll",
        )

        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/Rock+Roll/Track.flac",
                durationMs = 180_000L,
                whitelistedFolders = safWhitelist,
            ),
        )
        assertFalse(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/Rock Roll/Track.flac",
                durationMs = 180_000L,
                whitelistedFolders = safWhitelist,
            ),
        )
    }

    @Test
    fun handlesHomeRawDownloadsRootAndSdCardUris() {
        val homeUri = "content://com.android.externalstorage.documents/tree/home%3AMusic"
        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Documents/Music/track.flac",
                durationMs = 180_000L,
                whitelistedFolders = setOf(homeUri),
            ),
        )

        val rawUri = "content://com.android.providers.downloads.documents/tree/raw%3A%2Fstorage%2Femulated%2F0%2FDownload%2FMusic"
        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Download/Music/song.mp3",
                durationMs = 180_000L,
                whitelistedFolders = setOf(rawUri),
            ),
        )

        val downloadsUri = "content://com.android.providers.downloads.documents/tree/downloads"
        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Download/album/01.flac",
                durationMs = 180_000L,
                whitelistedFolders = setOf(downloadsUri),
            ),
        )

        val rootUri = "content://com.android.externalstorage.documents/tree/primary%3A"
        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/01.flac",
                durationMs = 180_000L,
                whitelistedFolders = setOf(rootUri),
            ),
        )
        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/sdcard/Music/01.flac",
                durationMs = 180_000L,
                whitelistedFolders = setOf(rootUri),
            ),
        )

        val sdUri = "content://com.android.externalstorage.documents/tree/1234-5678%3AMusic"
        assertTrue(
            ScannerFilter.shouldInclude(
                path = "/storage/1234-5678/Music/Band/01.flac",
                durationMs = 180_000L,
                whitelistedFolders = setOf(sdUri),
            ),
        )
        assertFalse(
            ScannerFilter.shouldInclude(
                path = "/storage/emulated/0/Music/Band/01.flac",
                durationMs = 180_000L,
                whitelistedFolders = setOf(sdUri),
            ),
        )
    }

    @Test
    fun isBlacklistedAndDisplayPathAndExtractDirectoryWork() {
        val blacklist = setOf(
            "content://com.android.externalstorage.documents/tree/primary%3ARingtones",
        )
        assertTrue(ScannerFilter.isBlacklisted("/storage/emulated/0/Ringtones/Custom", blacklist))
        assertFalse(ScannerFilter.isBlacklisted("/storage/emulated/0/Music", blacklist))

        assertEquals(
            "Internal Storage / Music / Rock+Roll",
            ScannerFilter.formatDisplayPath(
                "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FRock+Roll",
            ),
        )
        assertEquals(
            "SD Card (1234-5678) / Music",
            ScannerFilter.formatDisplayPath(
                "content://com.android.externalstorage.documents/tree/1234-5678%3AMusic",
            ),
        )
        assertEquals(
            "/storage/emulated/0/Music/Album",
            ScannerFilter.extractDirectoryPath("/storage/emulated/0/Music/Album/01.flac", localUri = null),
        )
    }
}
