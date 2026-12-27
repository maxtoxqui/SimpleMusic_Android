package com.simpleopen.music.lyrics

import com.simpleopen.music.data.local.db.dao.LyricsCacheDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.entity.LyricsCacheEntity
import com.simpleopen.music.data.local.db.entity.ServerEntity
import com.simpleopen.music.data.local.lyrics.EmbeddedLyricsReader
import com.simpleopen.music.data.local.lyrics.SidecarLrcStore
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.network.NetworkStateProvider
import com.simpleopen.music.data.remote.lyrics.LrclibApiClient
import com.simpleopen.music.data.remote.lyrics.LrclibLyricsResult
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.data.remote.subsonic.SubsonicLyricsResult
import com.simpleopen.music.data.repository.LyricsRepository
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.LyricsSource
import com.simpleopen.music.domain.model.MetadataNetworkPolicy
import com.simpleopen.music.domain.model.SidecarWriteResult
import com.simpleopen.music.domain.model.Track
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsWaterfallTest {

    private val testDispatcher = StandardTestDispatcher()

    private fun alwaysAllowNetwork() = mockk<NetworkStateProvider> {
        every { canFetchMetadata(any()) } returns true
        every { isNetworkAvailable() } returns true
        every { isUnmeteredOrWifi() } returns true
    }

    private fun sampleTrack(
        id: Long = 1L,
        localUri: String? = "content://media/external/audio/media/1",
        localPath: String? = "/storage/emulated/0/Music/Artist/Album/01 - Song.flac",
        subsonicServerId: Long? = 7L,
        subsonicSongId: String? = "song-7",
    ) = Track(
        id = id,
        title = "Song",
        normalizedTitle = "song",
        artistId = 1L,
        artistName = "Artist",
        albumId = 1L,
        albumTitle = "Album",
        durationMs = 200_000L,
        localUri = localUri,
        localPath = localPath,
        subsonicServerId = subsonicServerId,
        subsonicSongId = subsonicSongId,
    )

    private fun buildRepo(
        sidecar: SidecarLrcStore = mockk(relaxed = true),
        embedded: EmbeddedLyricsReader = mockk(relaxed = true),
        cacheDao: LyricsCacheDao = mockk(relaxed = true),
        serverDao: ServerDao = mockk(relaxed = true),
        subsonic: SubsonicApiClient = mockk(relaxed = true),
        lrclib: LrclibApiClient = mockk(relaxed = true),
        prefs: PreferencesRepository = mockk(relaxed = true),
        network: NetworkStateProvider = alwaysAllowNetwork(),
        clockMs: () -> Long = { 10_000L },
    ) = LyricsRepository(
        sidecarLrcStore = sidecar,
        embeddedLyricsReader = embedded,
        lyricsCacheDao = cacheDao,
        serverDao = serverDao,
        subsonicApiClient = subsonic,
        lrclibApiClient = lrclib,
        preferencesRepository = prefs,
        networkStateProvider = network,
        metadataCacheManager = null,
        ioDispatcher = testDispatcher,
        clockMs = clockMs,
    )

    @Test
    fun getLyrics_sidecarWinsOverEverythingElse() = runTest(testDispatcher) {
        val sidecar = mockk<SidecarLrcStore>()
        val embedded = mockk<EmbeddedLyricsReader>()
        val cacheDao = mockk<LyricsCacheDao>(relaxed = true)
        val subsonic = mockk<SubsonicApiClient>(relaxed = true)
        val lrclib = mockk<LrclibApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()

        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { sidecar.readSidecarLrc(any()) } returns "[00:01.00]From sidecar"

        val result = buildRepo(sidecar, embedded, cacheDao, subsonic = subsonic, lrclib = lrclib, prefs = prefs)
            .getLyrics(sampleTrack())

        assertEquals(LyricsSource.SIDECAR_LRC, result.source)
        assertTrue(result.parsed.isSynced)
        coVerify(exactly = 0) { embedded.readEmbeddedLyrics(any()) }
        coVerify(exactly = 0) { subsonic.getLyricsBySongId(any(), any()) }
        coVerify(exactly = 0) { lrclib.fetchLyrics(any(), any(), any(), any()) }
    }

    @Test
    fun getLyrics_embeddedWinsWhenNoSidecar() = runTest(testDispatcher) {
        val sidecar = mockk<SidecarLrcStore>()
        val embedded = mockk<EmbeddedLyricsReader>()
        val cacheDao = mockk<LyricsCacheDao>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()

        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { sidecar.readSidecarLrc(any()) } returns null
        coEvery { embedded.readEmbeddedLyrics(any()) } returns "[00:02.00]From FLAC tag"

        val result = buildRepo(sidecar, embedded, cacheDao, prefs = prefs).getLyrics(sampleTrack())

        assertEquals(LyricsSource.EMBEDDED, result.source)
        assertEquals("From FLAC tag", result.parsed.lines.first().text)
        coVerify(exactly = 0) { cacheDao.getByTrackId(any()) }
    }

    @Test
    fun getLyrics_networkPolicyNeverBlocksRemoteCallsAfterLocalAndCacheMiss() = runTest(testDispatcher) {
        val sidecar = mockk<SidecarLrcStore>()
        val embedded = mockk<EmbeddedLyricsReader>()
        val cacheDao = mockk<LyricsCacheDao>(relaxed = true)
        val subsonic = mockk<SubsonicApiClient>(relaxed = true)
        val lrclib = mockk<LrclibApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()
        val network = mockk<NetworkStateProvider> {
            every { canFetchMetadata(MetadataNetworkPolicy.NEVER) } returns false
            every { isNetworkAvailable() } returns true
            every { isUnmeteredOrWifi() } returns true
        }

        coEvery { prefs.getCurrentPreferences() } returns AppPreferences(metadataNetworkPolicy = MetadataNetworkPolicy.NEVER)
        coEvery { sidecar.readSidecarLrc(any()) } returns null
        coEvery { embedded.readEmbeddedLyrics(any()) } returns null
        coEvery { cacheDao.getByTrackId(any()) } returns null

        val result = buildRepo(
            sidecar = sidecar,
            embedded = embedded,
            cacheDao = cacheDao,
            subsonic = subsonic,
            lrclib = lrclib,
            prefs = prefs,
            network = network,
        ).getLyrics(sampleTrack())

        assertEquals(LyricsSource.NONE, result.source)
        assertTrue(result.offlineBlocked)
        coVerify(exactly = 0) { subsonic.getLyricsBySongId(any(), any()) }
        coVerify(exactly = 0) { lrclib.fetchLyrics(any(), any(), any(), any()) }
    }

    @Test
    fun getLyrics_cacheHitReturnsWithoutNetwork() = runTest(testDispatcher) {
        val sidecar = mockk<SidecarLrcStore>()
        val embedded = mockk<EmbeddedLyricsReader>()
        val cacheDao = mockk<LyricsCacheDao>(relaxed = true)
        val lrclib = mockk<LrclibApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()

        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { sidecar.readSidecarLrc(any()) } returns null
        coEvery { embedded.readEmbeddedLyrics(any()) } returns null
        coEvery { cacheDao.getByTrackId(1L) } returns LyricsCacheEntity(
            trackId = 1L,
            rawLrc = "[00:05.00]Cached line",
            plainLyrics = null,
            source = LyricsSource.LRCLIB,
            isSynced = true,
            isInstrumental = false,
            fetchedAtEpochMs = 9_000L,
        )

        val result = buildRepo(sidecar, embedded, cacheDao, lrclib = lrclib, prefs = prefs, clockMs = { 10_000L })
            .getLyrics(sampleTrack())

        assertEquals(LyricsSource.LRCLIB, result.source)
        assertTrue(result.fromCache)
        assertEquals("Cached line", result.parsed.lines.first().text)
        coVerify(exactly = 0) { lrclib.fetchLyrics(any(), any(), any(), any()) }
    }

    @Test
    fun getLyrics_subsonicHitPersistsToCacheBeforeLrclib() = runTest(testDispatcher) {
        val sidecar = mockk<SidecarLrcStore>()
        val embedded = mockk<EmbeddedLyricsReader>()
        val cacheDao = mockk<LyricsCacheDao>(relaxed = true)
        val serverDao = mockk<ServerDao>()
        val subsonic = mockk<SubsonicApiClient>()
        val lrclib = mockk<LrclibApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()
        val savedSlot = slot<LyricsCacheEntity>()

        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { sidecar.readSidecarLrc(any()) } returns null
        coEvery { embedded.readEmbeddedLyrics(any()) } returns null
        coEvery { cacheDao.getByTrackId(any()) } returns null
        coEvery { cacheDao.upsert(capture(savedSlot)) } returns Unit
        coEvery { serverDao.getById(7L) } returns ServerEntity(
            id = 7L,
            name = "Home",
            remoteUrl = "https://sub.example.com",
            username = "u",
        )
        coEvery { subsonic.getLyricsBySongId(any(), "song-7") } returns Result.success(
            SubsonicLyricsResult(syncedLrc = "[00:03.00]From Subsonic", plainLyrics = null),
        )

        val result = buildRepo(sidecar, embedded, cacheDao, serverDao, subsonic, lrclib, prefs)
            .getLyrics(sampleTrack())

        assertEquals(LyricsSource.SUBSONIC, result.source)
        assertFalse(result.fromCache)
        assertEquals(LyricsSource.SUBSONIC, savedSlot.captured.source)
        coVerify(exactly = 0) { lrclib.fetchLyrics(any(), any(), any(), any()) }
    }

    @Test
    fun getLyrics_forceRefreshSkipsCacheAndQueriesLrclib() = runTest(testDispatcher) {
        val sidecar = mockk<SidecarLrcStore>(relaxed = true)
        val embedded = mockk<EmbeddedLyricsReader>(relaxed = true)
        val cacheDao = mockk<LyricsCacheDao>(relaxed = true)
        val serverDao = mockk<ServerDao>()
        val subsonic = mockk<SubsonicApiClient>()
        val lrclib = mockk<LrclibApiClient>()
        val prefs = mockk<PreferencesRepository>()

        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { serverDao.getById(7L) } returns ServerEntity(
            id = 7L,
            name = "Home",
            remoteUrl = "https://sub.example.com",
            username = "u",
        )
        coEvery { subsonic.getLyricsBySongId(any(), any()) } returns Result.success(null)
        coEvery { subsonic.getLegacyLyrics(any(), any(), any()) } returns Result.success(null)
        coEvery { lrclib.fetchLyrics("Song", "Artist", "Album", 200_000L) } returns Result.success(
            LrclibLyricsResult(syncedLyrics = "[00:08.00]Fresh LRCLIB", plainLyrics = null, isInstrumental = false),
        )

        val result = buildRepo(sidecar, embedded, cacheDao, serverDao, subsonic, lrclib, prefs)
            .getLyrics(sampleTrack(), forceRefresh = true)

        assertEquals(LyricsSource.LRCLIB, result.source)
        assertEquals("Fresh LRCLIB", result.parsed.lines.first().text)
        coVerify(exactly = 0) { cacheDao.deleteByTrackId(1L) }
        coVerify(exactly = 1) {
            cacheDao.upsert(match { it.trackId == 1L && it.source == LyricsSource.LRCLIB && it.rawLrc == "[00:08.00]Fresh LRCLIB" })
        }
    }

    @Test
    fun exportSidecarLrc_formatsAndDelegatesToStore() = runTest(testDispatcher) {
        val sidecar = mockk<SidecarLrcStore>()
        val contentSlot = slot<String>()
        coEvery { sidecar.writeSidecarLrc(any(), capture(contentSlot)) } returns SidecarWriteResult.Success("01 - Song.lrc")

        val repo = buildRepo(sidecar = sidecar)
        val parsed = com.simpleopen.music.domain.lyrics.LrcParser.parse("[00:01.00]Hello")
        val writeRes = repo.exportSidecarLrc(
            sampleTrack(),
            com.simpleopen.music.domain.model.LyricsResult(
                source = LyricsSource.LRCLIB,
                parsed = parsed,
                rawLrc = "[00:01.00]Hello",
            ),
        )

        assertEquals(SidecarWriteResult.Success("01 - Song.lrc"), writeRes)
        assertTrue(contentSlot.captured.contains("[00:01.00]Hello"))
        assertEquals("01 - Song.lrc", repo.suggestedLrcFilename(sampleTrack()))
    }
}
