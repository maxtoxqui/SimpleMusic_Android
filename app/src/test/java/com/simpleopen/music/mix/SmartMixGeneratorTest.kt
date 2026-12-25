package com.simpleopen.music.mix

import com.simpleopen.music.domain.mix.SmartMixGenerator
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.model.TrackPlayHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SmartMixGeneratorTest {

    private fun track(
        id: Long,
        artistId: Long,
        genre: String? = "Rock",
        year: Int? = 1995,
        codec: String? = "FLAC",
        localUri: String? = "content://media/$id",
        isFavorite: Boolean = false,
    ) = Track(
        id = id,
        title = "Track $id",
        normalizedTitle = "track $id",
        artistId = artistId,
        artistName = "Artist $artistId",
        albumId = artistId * 10L,
        albumTitle = "Album $artistId",
        genre = genre,
        year = year,
        codec = codec,
        localUri = localUri,
        isFavorite = isFavorite,
    )

    @Test
    fun spaceByArtist_avoidsConsecutiveIdenticalArtistsWhenAlternativesExist() {
        val input = listOf(
            track(1, artistId = 1),
            track(2, artistId = 1),
            track(3, artistId = 1),
            track(4, artistId = 2),
            track(5, artistId = 2),
            track(6, artistId = 3),
        )
        val spaced = SmartMixGenerator.spaceByArtist(input)
        assertEquals(6, spaced.size)
        for (i in 1 until spaced.size) {
            assertTrue(
                "Back-to-back artist ${spaced[i].artistId} at index $i",
                spaced[i].artistId != spaced[i - 1].artistId,
            )
        }
    }

    @Test
    fun unplayedDeepCuts_onlyIncludesZeroPlayTracksAndStratifiesArtists() {
        val prolificArtist = (1L..20L).map { track(it, artistId = 1L) }
        val artistTwo = (21L..23L).map { track(it, artistId = 2L) }
        val artistThree = (24L..26L).map { track(it, artistId = 3L) }
        val played = track(99L, artistId = 4L)
        val history = mapOf(99L to TrackPlayHistory(playCount = 2, lastPlayedAtEpochMs = 1_000L))

        val mix = SmartMixGenerator.generateUnplayedDeepCuts(
            allTracks = prolificArtist + artistTwo + artistThree + played,
            playHistory = history,
            targetSize = 9,
            random = Random(42),
        )

        assertEquals(9, mix.size)
        assertTrue(mix.none { it.id == 99L })
        // Round-robin stratification should pick 3 tracks each from artists 1, 2, and 3.
        val countsByArtist = mix.groupingBy { it.artistId }.eachCount()
        assertEquals(3, countsByArtist[1L])
        assertEquals(3, countsByArtist[2L])
        assertEquals(3, countsByArtist[3L])
    }

    @Test
    fun forgottenGems_requiresMinPlaysAnd30PlusDaysDormant() {
        val now = 60L * SmartMixGenerator.DAY_MS
        val tracks = listOf(
            track(1, artistId = 1), // 5 plays, 45d ago -> included (#1)
            track(2, artistId = 2), // 3 plays, 31d ago -> included (#2)
            track(3, artistId = 3), // 2 plays, 50d ago -> too few plays
            track(4, artistId = 4), // 6 plays, 10d ago -> too recent
        )
        val history = mapOf(
            1L to TrackPlayHistory(5, now - 45L * SmartMixGenerator.DAY_MS),
            2L to TrackPlayHistory(3, now - 31L * SmartMixGenerator.DAY_MS),
            3L to TrackPlayHistory(2, now - 50L * SmartMixGenerator.DAY_MS),
            4L to TrackPlayHistory(6, now - 10L * SmartMixGenerator.DAY_MS),
        )

        val gems = SmartMixGenerator.generateForgottenGems(tracks, history, nowMs = now)
        assertEquals(listOf(1L, 2L), gems.map { it.id })
    }

    @Test
    fun discoverAndGenerateGenreAndDecadeMixes_groupCaseInsensitively() {
        val all = listOf(
            track(1, 1, genre = "Jazz", year = 1959),
            track(2, 2, genre = "jazz", year = 1958),
            track(3, 3, genre = "Jazz", year = 1964),
            track(4, 4, genre = "Rock", year = 1991),
            track(5, 5, genre = "Rock", year = 1994),
            track(6, 6, genre = "Rock", year = 1998),
        )

        val genres = SmartMixGenerator.discoverTopGenres(all, minTracks = 3)
        assertEquals(setOf("Jazz", "Rock"), genres.map { it.first }.toSet())
        assertEquals(3, SmartMixGenerator.generateGenreMix(all, "JAZZ", random = Random(1)).size)

        val decades = SmartMixGenerator.discoverTopDecades(all, minTracks = 3)
        assertEquals(listOf(1990 to 3), decades)
        assertEquals(setOf(4L, 5L, 6L), SmartMixGenerator.generateDecadeMix(all, 1990, random = Random(1)).map { it.id }.toSet())
    }

    @Test
    fun artistRadio_blendsSeedWithSimilarAndGenreMatches() {
        val all = listOf(
            track(1, artistId = 1, genre = "Prog Rock"),
            track(2, artistId = 1, genre = "Prog Rock"),
            track(3, artistId = 2, genre = "Prog Rock"), // similar artist
            track(4, artistId = 3, genre = "Prog Rock"), // genre fallback
            track(5, artistId = 4, genre = "Country"),   // unrelated
        )
        val remoteSimilar = listOf(track(6, artistId = 5, genre = "Art Rock"))

        val radio = SmartMixGenerator.generateArtistRadio(
            seedArtistId = 1L,
            allTracks = all,
            remoteSimilarTracks = remoteSimilar,
            similarArtistIds = setOf(2L),
            targetSize = 4,
            random = Random(7),
        )
        val ids = radio.map { it.id }.toSet()
        assertTrue(ids.contains(1L) || ids.contains(2L))
        assertTrue(ids.contains(6L)) // remote similar track included
        assertTrue(5L !in ids) // unrelated genre excluded
    }

    @Test
    fun offlineOnlyMix_strictlyExcludesRemoteOnlyTracks() {
        val all = listOf(
            track(1, 1, localUri = "content://media/1", codec = "FLAC"),
            track(2, 2, localUri = null, codec = "FLAC"),
            track(3, 3, localUri = "file:///dl/3.mp3", codec = "MP3"),
            track(4, 4, localUri = null, codec = "MP3"),
        )
        val mix = SmartMixGenerator.generateOfflineOnlyMix(all, random = Random(1))
        assertEquals(setOf(1L, 3L), mix.map { it.id }.toSet())
    }

    @Test
    fun artistRadio_prioritizesFavoriteSeedTracksOverNonFavorites() {
        val all = listOf(
            track(1, artistId = 1, genre = "Jazz", isFavorite = false),
            track(2, artistId = 1, genre = "Jazz", isFavorite = false),
            track(3, artistId = 1, genre = "Jazz", isFavorite = false),
            track(4, artistId = 1, genre = "Jazz", isFavorite = true),
            track(5, artistId = 2, genre = "Jazz", isFavorite = false),
            track(6, artistId = 3, genre = "Jazz", isFavorite = false),
            track(7, artistId = 4, genre = "Jazz", isFavorite = false),
        )
        // targetSize = 4 -> seedQuota = max(1, (4 * 3) / 10) = 1 -> must pick favorite track 4
        val radio = SmartMixGenerator.generateArtistRadio(
            seedArtistId = 1L,
            allTracks = all,
            similarArtistIds = setOf(2L, 3L, 4L),
            targetSize = 4,
            random = Random(99),
        )
        assertTrue("Expected favorite seed track 4 in radio mix", radio.any { it.id == 4L })
    }

    @Test
    fun offlineOnlyMix_prioritizesLosslessAndFavoritesOverLossyNonFavorites() {
        val losslessTracks = (1L..10L).map {
            track(it, artistId = it, localUri = "content://media/$it", codec = "FLAC", isFavorite = false)
        }
        val lossyTracks = (11L..20L).map {
            track(it, artistId = it, localUri = "content://media/$it", codec = "MP3", isFavorite = false)
        }
        val mix = SmartMixGenerator.generateOfflineOnlyMix(
            allTracks = losslessTracks + lossyTracks,
            targetSize = 10,
            random = Random(42),
        )
        assertEquals(10, mix.size)
        val losslessCount = mix.count { it.codec == "FLAC" }
        assertEquals(7, losslessCount)
    }

    @Test
    fun smartMixRepository_genreIdRoundTripAndDeterministicMixSeed() {
        val genre = "R&B / Soul (90's)"
        val mixId = com.simpleopen.music.data.repository.SmartMixRepository.genreMixId(genre)
        assertEquals(genre, com.simpleopen.music.data.repository.SmartMixRepository.decodeGenreFromMixId(mixId))
        val seed1 = com.simpleopen.music.data.repository.SmartMixRepository.mixSeed(20000L, mixId)
        val seed2 = com.simpleopen.music.data.repository.SmartMixRepository.mixSeed(20000L, mixId)
        val seedNext = com.simpleopen.music.data.repository.SmartMixRepository.mixSeed(20001L, mixId)
        assertEquals(seed1, seed2)
        assertTrue(seed1 != seedNext)
    }
}
