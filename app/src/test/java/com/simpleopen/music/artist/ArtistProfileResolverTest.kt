package com.simpleopen.music.artist

import com.simpleopen.music.data.local.db.dao.ArtistProfileCacheDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.entity.ArtistProfileCacheEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.network.NetworkStateProvider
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
import com.simpleopen.music.domain.model.MetadataNetworkPolicy
import com.simpleopen.music.domain.model.MetadataRefreshInterval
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

    private fun alwaysAllowNetwork() = mockk<NetworkStateProvider> {
        every { canFetchMetadata(any()) } returns true
        every { isNetworkAvailable() } returns true
        every { isUnmeteredOrWifi() } returns true
    }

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
        network: NetworkStateProvider = alwaysAllowNetwork(),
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
        networkStateProvider = network,
        metadataCacheManager = null,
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
    fun resolveProfile_networkPolicyNeverBlocksAllRemoteRequests() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>(relaxed = true)
        val mb = mockk<MusicBrainzApiClient>(relaxed = true)
        val wiki = mockk<WikipediaApiClient>(relaxed = true)
        val lb = mockk<ListenBrainzApiClient>(relaxed = true)
        val lastFm = mockk<LastFmApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()
        val network = mockk<NetworkStateProvider> {
            every { canFetchMetadata(MetadataNetworkPolicy.NEVER) } returns false
            every { isNetworkAvailable() } returns true
            every { isUnmeteredOrWifi() } returns true
        }

        coEvery { cacheDao.getByArtistId(1L) } returns null
        coEvery { cacheDao.getByNormalizedArtistName("pink floyd") } returns null
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(metadataNetworkPolicy = MetadataNetworkPolicy.NEVER)

        val result = buildResolver(cacheDao, mb = mb, wiki = wiki, lb = lb, lastFm = lastFm, prefs = prefs, network = network)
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
        coEvery { cacheDao.getByNormalizedArtistName(any()) } returns null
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
        coEvery { cacheDao.getByNormalizedArtistName(any()) } returns null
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

    @Test
    fun resolveProfile_usesSubsonicArtistInfo2ForBioSimilarAndMbidFallback() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>(relaxed = true)
        val serverDao = mockk<ServerDao>()
        val subsonic = mockk<SubsonicApiClient>()
        val mb = mockk<MusicBrainzApiClient>()
        val wiki = mockk<WikipediaApiClient>()
        val lb = mockk<ListenBrainzApiClient>()
        val lastFm = mockk<LastFmApiClient>(relaxed = true)
        val vault = mockk<CredentialVault>()
        val prefs = mockk<PreferencesRepository>()

        val serverEntity = com.simpleopen.music.data.local.db.entity.ServerEntity(
            id = 7L,
            name = "Home Navidrome",
            localUrl = "http://192.168.1.5:4533",
            remoteUrl = null,
            username = "max",
            isActive = true,
            useLegacyAuth = false,
            lastSyncedEpochMs = 0L,
        )
        val server = serverEntity.toDomain()

        coEvery { cacheDao.getByArtistId(1L) } returns null
        coEvery { cacheDao.getByNormalizedArtistName(any()) } returns null
        coEvery { serverDao.getActiveServers() } returns listOf(serverEntity)
        coEvery { serverDao.getById(7L) } returns serverEntity
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(languageTag = "en")
        every { vault.getLastFmApiKey() } returns null
        coEvery { subsonic.getTopSongs(server, "Pink Floyd", 25) } returns Result.success(
            listOf(
                com.simpleopen.music.data.remote.subsonic.SubsonicSong(
                    id = "s1",
                    title = "Money",
                    album = "Dark Side",
                    artistId = "sub-artist-9",
                ),
            ),
        )
        coEvery { subsonic.getArtistInfo2(server, "sub-artist-9", 15) } returns Result.success(
            com.simpleopen.music.data.remote.subsonic.SubsonicArtistInfo(
                biography = "Subsonic server biography.",
                musicBrainzId = "sub-mbid-9",
                lastFmUrl = "https://last.fm/pf",
                imageUrl = "https://navidrome/pf.jpg",
                similarArtists = listOf(
                    com.simpleopen.music.data.remote.subsonic.SubsonicArtistSummary(
                        id = "sim-1",
                        name = "Genesis",
                        artistImageUrl = "https://navidrome/genesis.jpg",
                    ),
                ),
            ),
        )
        coEvery { mb.findArtist("Pink Floyd") } returns Result.success(null)
        coEvery { wiki.fetchArtistBio("Pink Floyd", null, null, "en") } returns Result.success(null)
        coEvery { lb.getTopRecordingsForArtist("sub-mbid-9", 25) } returns Result.success(emptyList())

        val result = buildResolver(cacheDao, serverDao, subsonic, mb, wiki, lb, lastFm, vault, prefs)
            .resolveProfile(sampleArtist, emptyList())

        assertEquals(ArtistBioSource.SUBSONIC, result.bioSource)
        assertEquals("Subsonic server biography.", result.biography)
        assertEquals("https://navidrome/pf.jpg", result.heroImageUrl)
        assertEquals("sub-mbid-9", result.musicBrainzId)
        assertEquals(listOf("Money"), result.communityTracks.map { it.title })
        assertEquals(listOf("Genesis"), result.similarArtists.map { it.name })
    }

    @Test
    fun resolveProfile_partialFailureDoesNotOverwriteValidStaleCache() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>(relaxed = true)
        val serverDao = mockk<ServerDao>()
        val mb = mockk<MusicBrainzApiClient>()
        val wiki = mockk<WikipediaApiClient>()
        val vault = mockk<CredentialVault>()
        val prefs = mockk<PreferencesRepository>()

        val staleValid = ArtistProfileCacheEntity(
            artistId = 1L,
            normalizedArtistName = "pink floyd",
            musicBrainzId = "mbid-1",
            biography = "Previous good bio",
            bioSource = ArtistBioSource.WIKIPEDIA.name,
            bioUrl = "https://en.wikipedia.org/wiki/Pink_Floyd",
            heroImageUrl = null,
            countryOrArea = "UK",
            activeYears = "1965–2014",
            communityTracksJson = """[{"title":"Time"}]""",
            similarArtistsJson = "[]",
            fetchedAtEpochMs = 1_000L,
        )
        coEvery { cacheDao.getByArtistId(1L) } returns staleValid
        coEvery { serverDao.getActiveServers() } returns emptyList()
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(languageTag = "en")
        every { vault.getLastFmApiKey() } returns null
        // MusicBrainz succeeds with null, while Wikipedia fails transiently (HTTP 503).
        coEvery { mb.findArtist("Pink Floyd") } returns Result.success(null)
        coEvery { wiki.fetchArtistBio("Pink Floyd", null, null, "en") } returns Result.failure(
            java.io.IOException("HTTP 503"),
        )

        val result = buildResolver(
            cacheDao = cacheDao,
            serverDao = serverDao,
            mb = mb,
            wiki = wiki,
            vault = vault,
            prefs = prefs,
            clockMs = { 1_000L + ArtistProfileResolver.CACHE_TTL_MS + 1_000L },
        ).resolveProfile(sampleArtist, emptyList())

        assertTrue(result.fromCache)
        assertEquals("Previous good bio", result.biography)
        coVerify(exactly = 0) { cacheDao.upsert(any()) }
    }

    @Test
    fun resolveProfile_negativeCacheExpiresAfter24Hours() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>(relaxed = true)
        val serverDao = mockk<ServerDao>()
        val mb = mockk<MusicBrainzApiClient>()
        val wiki = mockk<WikipediaApiClient>()
        val lb = mockk<ListenBrainzApiClient>(relaxed = true)
        val vault = mockk<CredentialVault>()
        val prefs = mockk<PreferencesRepository>()

        val emptyCache = ArtistProfileCacheEntity(
            artistId = 1L,
            normalizedArtistName = "pink floyd",
            musicBrainzId = null,
            biography = null,
            bioSource = ArtistBioSource.NONE.name,
            bioUrl = null,
            heroImageUrl = null,
            countryOrArea = null,
            activeYears = null,
            communityTracksJson = "[]",
            similarArtistsJson = "[]",
            fetchedAtEpochMs = 1_000L,
        )
        coEvery { cacheDao.getByArtistId(1L) } returns emptyCache
        coEvery { serverDao.getActiveServers() } returns emptyList()
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(languageTag = "en")
        every { vault.getLastFmApiKey() } returns null
        coEvery { mb.findArtist("Pink Floyd") } returns Result.success(null)
        coEvery { wiki.fetchArtistBio("Pink Floyd", null, null, "en") } returns Result.success(
            WikipediaBioResult("Fresh bio", "https://en.wikipedia.org/wiki/Pink_Floyd", null),
        )

        // 25 hours later (> 24h negative TTL, < 7d positive TTL): must re-fetch!
        val result = buildResolver(
            cacheDao = cacheDao,
            serverDao = serverDao,
            mb = mb,
            wiki = wiki,
            lb = lb,
            vault = vault,
            prefs = prefs,
            clockMs = { 1_000L + ArtistProfileResolver.NEGATIVE_CACHE_TTL_MS + 3_600_000L },
        ).resolveProfile(sampleArtist, emptyList())

        assertFalse(result.fromCache)
        assertEquals("Fresh bio", result.biography)
        coVerify(exactly = 1) { wiki.fetchArtistBio("Pink Floyd", null, null, "en") }
    }

    @Test
    fun resolveProfile_partialFailureWithMbidPreservesCachedBioAndTracks() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>(relaxed = true)
        val serverDao = mockk<ServerDao>()
        val mb = mockk<MusicBrainzApiClient>()
        val wiki = mockk<WikipediaApiClient>()
        val lb = mockk<ListenBrainzApiClient>()
        val vault = mockk<CredentialVault>()
        val prefs = mockk<PreferencesRepository>()

        val staleValid = ArtistProfileCacheEntity(
            artistId = 1L,
            normalizedArtistName = "pink floyd",
            musicBrainzId = "mbid-1",
            biography = "Previous good bio",
            bioSource = ArtistBioSource.WIKIPEDIA.name,
            bioUrl = "https://en.wikipedia.org/wiki/Pink_Floyd",
            heroImageUrl = "https://img/pf.jpg",
            countryOrArea = "UK",
            activeYears = "1965–2014",
            communityTracksJson = """[{"title":"Time"}]""",
            similarArtistsJson = """[{"name":"Camel"}]""",
            fetchedAtEpochMs = 1_000L,
        )
        coEvery { cacheDao.getByArtistId(1L) } returns staleValid
        coEvery { serverDao.getActiveServers() } returns emptyList()
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(languageTag = "en")
        every { vault.getLastFmApiKey() } returns null
        // MusicBrainz succeeds with MBID, while Wikipedia & ListenBrainz transiently fail.
        coEvery { mb.findArtist("Pink Floyd") } returns Result.success(
            MusicBrainzArtistMatch(mbid = "mbid-1", name = "Pink Floyd", countryOrArea = "UK"),
        )
        coEvery { wiki.fetchArtistBio("Pink Floyd", null, null, "en") } returns Result.failure(
            java.io.IOException("HTTP 503"),
        )
        coEvery { lb.getTopRecordingsForArtist("mbid-1", 25) } returns Result.failure(
            java.io.IOException("HTTP 503"),
        )

        val result = buildResolver(
            cacheDao = cacheDao,
            serverDao = serverDao,
            mb = mb,
            wiki = wiki,
            lb = lb,
            vault = vault,
            prefs = prefs,
            clockMs = { 1_000L + ArtistProfileResolver.CACHE_TTL_MS + 1_000L },
        ).resolveProfile(sampleArtist, emptyList())

        assertTrue(result.fromCache)
        assertEquals("Previous good bio", result.biography)
        assertEquals(listOf("Time"), result.communityTracks.map { it.title })
        assertEquals(listOf("Camel"), result.similarArtists.map { it.name })
        coVerify(exactly = 0) { cacheDao.upsert(any()) }
    }

    @Test
    fun resolveProfile_fallsBackToNormalizedArtistNameWhenArtistIdChanges() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>(relaxed = true)
        val mb = mockk<MusicBrainzApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { cacheDao.getByArtistId(99L) } returns null
        coEvery { cacheDao.getByNormalizedArtistName("pink floyd") } returns ArtistProfileCacheEntity(
            artistId = 1L,
            normalizedArtistName = "pink floyd",
            musicBrainzId = "mbid-1",
            biography = "Orphaned cached bio",
            bioSource = ArtistBioSource.WIKIPEDIA.name,
            bioUrl = "https://en.wikipedia.org/wiki/Pink_Floyd",
            heroImageUrl = null,
            countryOrArea = "UK",
            activeYears = "1965–2014",
            communityTracksJson = "[]",
            similarArtistsJson = "[]",
            fetchedAtEpochMs = 95_000L,
        )

        val result = buildResolver(cacheDao = cacheDao, mb = mb, prefs = prefs, clockMs = { 100_000L })
            .resolveProfile(sampleArtist.copy(id = 99L), emptyList())

        assertTrue(result.fromCache)
        assertEquals("Orphaned cached bio", result.biography)
        coVerify(exactly = 0) { mb.findArtist(any()) }
    }

    @Test
    fun resolveProfile_wifiOnlyBlockedOnMeteredStillServesStaleCache() = runTest(testDispatcher) {
        val cacheDao = mockk<ArtistProfileCacheDao>(relaxed = true)
        val mb = mockk<MusicBrainzApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()
        val network = mockk<NetworkStateProvider> {
            every { canFetchMetadata(MetadataNetworkPolicy.WIFI_ONLY) } returns false
            every { isNetworkAvailable() } returns true
            every { isUnmeteredOrWifi() } returns false
        }
        val stale = ArtistProfileCacheEntity(
            artistId = 1L,
            normalizedArtistName = "pink floyd",
            musicBrainzId = "mbid-1",
            biography = "Cached bio",
            bioSource = ArtistBioSource.WIKIPEDIA.name,
            bioUrl = null,
            heroImageUrl = null,
            countryOrArea = null,
            activeYears = null,
            communityTracksJson = "[]",
            similarArtistsJson = "[]",
            fetchedAtEpochMs = 1_000L,
        )
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(
            metadataNetworkPolicy = MetadataNetworkPolicy.WIFI_ONLY,
            metadataRefreshInterval = MetadataRefreshInterval.DAILY,
        )
        coEvery { cacheDao.getByArtistId(1L) } returns stale

        val result = buildResolver(
            cacheDao = cacheDao,
            mb = mb,
            prefs = prefs,
            network = network,
            clockMs = { 1_000L + 3L * 24L * 60L * 60L * 1000L },
        ).resolveProfile(sampleArtist, emptyList())

        assertTrue(result.fromCache)
        assertTrue(result.offlineBlocked)
        assertEquals("Cached bio", result.biography)
        coVerify(exactly = 0) { mb.findArtist(any()) }
    }

    @Test
    fun resolveProfile_respectsDailyAndManualRefreshIntervals() = runTest(testDispatcher) {
        val dayMs = 24L * 60L * 60L * 1000L
        val cached = ArtistProfileCacheEntity(
            artistId = 1L,
            normalizedArtistName = "pink floyd",
            musicBrainzId = "mbid-1",
            biography = "Existing bio",
            bioSource = ArtistBioSource.WIKIPEDIA.name,
            bioUrl = null,
            heroImageUrl = null,
            countryOrArea = null,
            activeYears = null,
            communityTracksJson = "[]",
            similarArtistsJson = "[]",
            fetchedAtEpochMs = 1_000L,
        )

        // MANUAL: never auto-refreshes even after 365 days
        val cacheDaoManual = mockk<ArtistProfileCacheDao>(relaxed = true)
        val mbManual = mockk<MusicBrainzApiClient>(relaxed = true)
        val prefsManual = mockk<PreferencesRepository>()
        coEvery { cacheDaoManual.getByArtistId(1L) } returns cached
        coEvery { prefsManual.getCurrentPreferences() } returns AppPreferences(
            metadataRefreshInterval = MetadataRefreshInterval.MANUAL,
        )
        val manualResult = buildResolver(
            cacheDao = cacheDaoManual,
            mb = mbManual,
            prefs = prefsManual,
            clockMs = { 1_000L + 365L * dayMs },
        ).resolveProfile(sampleArtist, emptyList())
        assertTrue(manualResult.fromCache)
        coVerify(exactly = 0) { mbManual.findArtist(any()) }

        // DAILY: refreshes after 2 days
        val cacheDaoDaily = mockk<ArtistProfileCacheDao>(relaxed = true)
        val serverDaoDaily = mockk<ServerDao>()
        val mbDaily = mockk<MusicBrainzApiClient>()
        val wikiDaily = mockk<WikipediaApiClient>()
        val vaultDaily = mockk<CredentialVault>()
        val prefsDaily = mockk<PreferencesRepository>()
        coEvery { cacheDaoDaily.getByArtistId(1L) } returns cached
        coEvery { serverDaoDaily.getActiveServers() } returns emptyList()
        every { vaultDaily.getLastFmApiKey() } returns null
        coEvery { prefsDaily.getCurrentPreferences() } returns AppPreferences(
            metadataRefreshInterval = MetadataRefreshInterval.DAILY,
            languageTag = "en",
        )
        coEvery { mbDaily.findArtist("Pink Floyd") } returns Result.success(null)
        coEvery { wikiDaily.fetchArtistBio("Pink Floyd", null, null, "en") } returns Result.success(
            WikipediaBioResult("Updated daily bio", "https://en.wikipedia.org/wiki/Pink_Floyd", null),
        )
        val dailyResult = buildResolver(
            cacheDao = cacheDaoDaily,
            serverDao = serverDaoDaily,
            mb = mbDaily,
            wiki = wikiDaily,
            vault = vaultDaily,
            prefs = prefsDaily,
            clockMs = { 1_000L + 2L * dayMs },
        ).resolveProfile(sampleArtist, emptyList())
        assertFalse(dailyResult.fromCache)
        assertEquals("Updated daily bio", dailyResult.biography)
    }
}
