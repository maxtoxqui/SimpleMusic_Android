package com.simpleopen.music.artist

import com.simpleopen.music.data.local.db.dao.ArtistProfileCacheDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.entity.ArtistProfileCacheEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.remote.metadata.LastFmApiClient
import com.simpleopen.music.data.remote.metadata.LastFmArtistInfo
import com.simpleopen.music.data.remote.metadata.ListenBrainzApiClient
import com.simpleopen.music.data.remote.metadata.MusicBrainzApiClient
import com.simpleopen.music.data.remote.metadata.MusicBrainzArtistMatch
import com.simpleopen.music.data.remote.metadata.WikipediaApiClient
import com.simpleopen.music.data.remote.metadata.WikipediaBioResult
import com.simpleopen.music.data.remote.subsonic.CredentialVault
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.domain.artist.ArtistProfileResolver
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.ArtistBioSource
import com.simpleopen.music.domain.model.CommunityTopTrack
import com.simpleopen.music.domain.model.SimilarArtistInfo
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistProfileResolverTest {

    private val testDispatcher = StandardTestDispatcher()
    private val json = Json { ignoreUnknownKeys = true }
    private val sampleArtist = Artist(id = 1L, name = "Pink Floyd", albumCount = 2, trackCount = 10)

    private fun buildResolver(
        cacheDao: ArtistProfileCacheDao = mockk(relaxed = true),
        serverDao: ServerDao = mockk(relaxed = true),
        subsonic: SubsonicApiClient = mockk(relaxed = true),
        mb: MusicBrainzApiClient = mockk(relaxed = true),
        wiki: WikipediaApiClient = mockk(relaxed = true),
        lb: ListenBrainzApiClient = mockk(relaxed = true),
        lastFm: LastFmApiClient = mockk(relaxed = true),
        vault: CredentialVault = mockk(relaxed = true),
        prefs: PreferencesRepository = mockk(relaxed = true),
        clockMs: () -> Long = { 100_000L },
    ) = ArtistProfileResolver(
        artistProfileCacheDao = cacheDao,
        serverDao = serverDao,
        subsonicApiClient = subsonic,
        musicBrainzApiClient = mb,
        wikipediaApiClient = wiki,
        listenBrainzApiClient = lb,
        lastFmApiClient = lastFm,
        credentialVault = vault,
        preferencesRepository = prefs,
        json = json,
        ioDispatcher = testDispatcher,
        clockMs = clockMs,
    )

    @Test
    fun resolveProfile_freshCacheReturnsWithoutNetworkCalls() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>()
        val mb = mockk<MusicBrainzApiClient>(relaxed = true)
        val wiki = mockk<WikipediaApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()

        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { cacheDao.getByArtistId(1L) } returns ArtistProfileCacheEntity(
            artistId = 1L,
            normalizedArtistName = "pink floyd",
            musicBrainzId = "mbid-1",
            biography = "Cached bio",
            bioSource = ArtistBioSource.WIKIPEDIA.name,
            bioUrl = "https://en.wikipedia.org/wiki/Pink_Floyd",
            heroImageUrl = null,
            countryOrArea = "United Kingdom",
            activeYears = "1965–2014",
            communityTracksJson = """[{"title":"Time","playCount":1000}]""",
            similarArtistsJson = """[{"name":"King Crimson"}]""",
            fetchedAtEpochMs = 90_000L,
        )

        val result = buildResolver(cacheDao = cacheDao, mb = mb, wiki = wiki, prefs = prefs, clockMs = { 100_000L })
            .resolveProfile(sampleArtist, emptyList())

        assertTrue(result.fromCache)
        assertEquals("Cached bio", result.biography)
        assertEquals(listOf("Time"), result.communityTracks.map { it.title })
        coVerify(exactly = 0) { mb.findArtist(any()) }
        coVerify(exactly = 0) { wiki.fetchArtistBio(any(), any(), any(), any()) }
    }

    @Test
    fun resolveProfile_offlineOnlyBlocksAllRemoteRequests() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>()
        val mb = mockk<MusicBrainzApiClient>(relaxed = true)
        val wiki = mockk<WikipediaApiClient>(relaxed = true)
        val lb = mockk<ListenBrainzApiClient>(relaxed = true)
        val lastFm = mockk<LastFmApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()

        coEvery { cacheDao.getByArtistId(1L) } returns null
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(offlineOnlyMode = true)

        val result = buildResolver(cacheDao, mb = mb, wiki = wiki, lb = lb, lastFm = lastFm, prefs = prefs)
            .resolveProfile(sampleArtist, emptyList())

        assertTrue(result.offlineBlocked)
        coVerify(exactly = 0) { mb.findArtist(any()) }
        coVerify(exactly = 0) { wiki.fetchArtistBio(any(), any(), any(), any()) }
        coVerify(exactly = 0) { lb.getTopRecordingsForArtist(any(), any()) }
        coVerify(exactly = 0) { lastFm.getArtistInfo(any(), any(), any()) }
    }

    @Test
    fun resolveProfile_keylessWaterfallPersistsToCacheAndSkipsLastFmWithoutKey() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>(relaxed = true)
        val mb = mockk<MusicBrainzApiClient>()
        val wiki = mockk<WikipediaApiClient>()
        val lb = mockk<ListenBrainzApiClient>()
        val lastFm = mockk<LastFmApiClient>(relaxed = true)
        val vault = mockk<CredentialVault>()
        val prefs = mockk<PreferencesRepository>()
        val serverDao = mockk<ServerDao>()
        val savedSlot = slot<ArtistProfileCacheEntity>()

        coEvery { cacheDao.getByArtistId(1L) } returns null
        coEvery { cacheDao.upsert(capture(savedSlot)) } returns Unit
        coEvery { serverDao.getActiveServers() } returns emptyList()
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(languageTag = "en")
        every { vault.getLastFmApiKey() } returns null
        coEvery { mb.findArtist("Pink Floyd") } returns Result.success(
            MusicBrainzArtistMatch(
                mbid = "mbid-1",
                name = "Pink Floyd",
                countryOrArea = "UK",
                activeYears = "1965–2014",
                wikidataId = "Q2306",
            ),
        )
        coEvery { wiki.fetchArtistBio("Pink Floyd", "Q2306", null, "en") } returns Result.success(
            WikipediaBioResult("British rock band.", "https://en.wikipedia.org/wiki/Pink_Floyd", "https://img/pf.jpg"),
        )
        coEvery { lb.getTopRecordingsForArtist("mbid-1", 25) } returns Result.success(
            listOf(CommunityTopTrack("Time", playCount = 42_000)),
        )

        val result = buildResolver(cacheDao, serverDao, mb = mb, wiki = wiki, lb = lb, lastFm = lastFm, vault = vault, prefs = prefs)
            .resolveProfile(sampleArtist, emptyList())

        assertFalse(result.fromCache)
        assertEquals(ArtistBioSource.WIKIPEDIA, result.bioSource)
        assertEquals("British rock band.", result.biography)
        assertEquals("https://img/pf.jpg", result.heroImageUrl)
        assertEquals(listOf("Time"), result.communityTracks.map { it.title })
        assertEquals("mbid-1", savedSlot.captured.musicBrainzId)
        coVerify(exactly = 0) { lastFm.getArtistInfo(any(), any(), any()) }
    }

    @Test
    fun resolveProfile_usesLastFmFallbackWhenKeyConfiguredAndWikiMissing() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>(relaxed = true)
        val mb = mockk<MusicBrainzApiClient>()
        val wiki = mockk<WikipediaApiClient>()
        val lb = mockk<ListenBrainzApiClient>()
        val lastFm = mockk<LastFmApiClient>()
        val vault = mockk<CredentialVault>()
        val prefs = mockk<PreferencesRepository>()
        val serverDao = mockk<ServerDao>()

        coEvery { cacheDao.getByArtistId(1L) } returns null
        coEvery { serverDao.getActiveServers() } returns emptyList()
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(languageTag = "en")
        every { vault.getLastFmApiKey() } returns "user-api-key"
        coEvery { mb.findArtist("Pink Floyd") } returns Result.success(null)
        coEvery { wiki.fetchArtistBio("Pink Floyd", null, null, "en") } returns Result.success(null)
        coEvery { lastFm.getArtistInfo("Pink Floyd", "user-api-key", "en") } returns Result.success(
            LastFmArtistInfo(
                biography = "Last.fm bio",
                bioUrl = "https://last.fm/pf",
                similarArtists = listOf(SimilarArtistInfo("Camel")),
            ),
        )
        coEvery { lastFm.getArtistTopTracks("Pink Floyd", "user-api-key", 25) } returns Result.success(
            listOf(CommunityTopTrack("Shine On", playCount = 99_000)),
        )

        val result = buildResolver(cacheDao, serverDao, mb = mb, wiki = wiki, lb = lb, lastFm = lastFm, vault = vault, prefs = prefs)
            .resolveProfile(sampleArtist, emptyList())

        assertEquals(ArtistBioSource.LASTFM, result.bioSource)
        assertEquals("Last.fm bio", result.biography)
        assertEquals(listOf("Shine On"), result.communityTracks.map { it.title })
        assertEquals(listOf("Camel"), result.similarArtists.map { it.name })
    }
}
