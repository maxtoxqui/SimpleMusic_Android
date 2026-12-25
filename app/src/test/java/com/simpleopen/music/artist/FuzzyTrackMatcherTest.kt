package com.simpleopen.music.artist

import com.simpleopen.music.domain.artist.FuzzyTrackMatcher
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.CommunityTopTrack
import com.simpleopen.music.domain.model.SimilarArtistInfo
import com.simpleopen.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyTrackMatcherTest {

    private fun track(
        id: Long,
        title: String,
        codec: String = "MP3",
        localUri: String? = "content://media/$id",
        bitDepth: Int? = null,
        sampleRateHz: Int? = null,
        bitrateKbps: Int? = 320,
    ) = Track(
        id = id,
        title = title,
        normalizedTitle = title.lowercase(),
        artistId = 1L,
        artistName = "Artist",
        albumId = 1L,
        albumTitle = "Album",
        codec = codec,
        localUri = localUri,
        bitDepth = bitDepth,
        sampleRateHz = sampleRateHz,
        bitrateKbps = bitrateKbps,
    )

    @Test
    fun normalizeTitle_stripsRemasterDeluxeFeaturingAndDiacritics() {
        assertEquals("time", FuzzyTrackMatcher.normalizeTitle("Time (2011 Remastered)"))
        assertEquals("time", FuzzyTrackMatcher.normalizeTitle("Time (2011 - Remaster)"))
        assertEquals("creep", FuzzyTrackMatcher.normalizeTitle("Creep [Deluxe Edition]"))
        assertEquals("stan", FuzzyTrackMatcher.normalizeTitle("Stan (feat. Dido)"))
        assertEquals("heroes", FuzzyTrackMatcher.normalizeTitle("Heroes - 2017 Remaster"))
        assertEquals("song and dance", FuzzyTrackMatcher.normalizeTitle("Song & Dance (Explicit) (Live)"))
        assertEquals("cancion", FuzzyTrackMatcher.normalizeTitle("Canción"))
    }

    @Test
    fun matchCommunityTrack_prefersLocalLosslessOverRemoteOrLossy() {
        val remoteFlac = track(id = 1L, title = "Wish You Were Here (2011 Remaster)", codec = "FLAC", localUri = null, bitDepth = 24, sampleRateHz = 96_000)
        val localMp3 = track(id = 2L, title = "Wish You Were Here", codec = "MP3", localUri = "content://media/2")
        val localFlac = track(id = 3L, title = "Wish You Were Here [Deluxe Edition]", codec = "FLAC", localUri = "content://media/3", bitDepth = 24, sampleRateHz = 96_000)

        val matched = FuzzyTrackMatcher.matchCommunityTrack(
            communityTitle = "Wish You Were Here",
            candidateTracks = listOf(remoteFlac, localMp3, localFlac),
        )
        assertNotNull(matched)
        assertEquals(3L, matched!!.id)
    }

    @Test
    fun matchCommunityTrack_handlesMinorTypoViaLevenshteinFallback() {
        val library = listOf(track(id = 10L, title = "Paranoid Android"))
        val matched = FuzzyTrackMatcher.matchCommunityTrack("Paranoid Andorid", library)
        assertEquals(10L, matched?.id)

        // Short titles must not match loosely on a typo.
        val shortLibrary = listOf(track(id = 11L, title = "Time"))
        assertNull(FuzzyTrackMatcher.matchCommunityTrack("Tame", shortLibrary))
    }

    @Test
    fun matchCommunityTracks_deduplicatesAndAssignsSequentialRanks() {
        val library = listOf(track(id = 1L, title = "Echoes"))
        val community = listOf(
            CommunityTopTrack("Echoes", playCount = 5000),
            CommunityTopTrack("Echoes (2011 Remaster)", playCount = 2000),
            CommunityTopTrack("Comfortably Numb", playCount = 9000),
        )

        val resolved = FuzzyTrackMatcher.matchCommunityTracks(community, library)
        assertEquals(2, resolved.size)
        assertEquals(1, resolved[0].rank)
        assertTrue(resolved[0].isInLibrary)
        assertEquals(2, resolved[1].rank)
        assertNull(resolved[1].matchedLibraryTrack)
    }

    @Test
    fun matchSimilarArtists_matchesIgnoringLeadingTheAndCase() {
        val libraryArtists = listOf(
            Artist(id = 42L, name = "The Beatles", albumCount = 5, trackCount = 50),
            Artist(id = 43L, name = "Sigur Rós", albumCount = 2, trackCount = 20),
        )
        val similar = listOf(
            SimilarArtistInfo("Beatles"),
            SimilarArtistInfo("Sigur Ros"),
            SimilarArtistInfo("beatles"), // duplicate
            SimilarArtistInfo("Unknown Band"),
        )

        val resolved = FuzzyTrackMatcher.matchSimilarArtists(similar, libraryArtists)
        assertEquals(3, resolved.size)
        assertEquals(42L, resolved[0].libraryArtistId)
        assertEquals(43L, resolved[1].libraryArtistId)
        assertNull(resolved[2].libraryArtistId)
    }
}
