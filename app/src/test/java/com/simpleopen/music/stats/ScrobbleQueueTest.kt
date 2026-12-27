package com.simpleopen.music.stats

import com.simpleopen.music.data.local.db.dao.PendingScrobbleDao
import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.PendingScrobbleEntity
import com.simpleopen.music.data.local.db.entity.PlayEventEntity
import com.simpleopen.music.data.local.db.entity.ServerEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.data.remote.subsonic.SubsonicApiException
import com.simpleopen.music.data.repository.ScrobbleRepository
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.Track
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ScrobbleQueueTest {

    private val testDispatcher = StandardTestDispatcher()

    private fun buildRepository(
        playEventDao: PlayEventDao = mockk(relaxed = true),
        pendingScrobbleDao: PendingScrobbleDao = mockk(relaxed = true),
        trackDao: TrackDao = mockk(relaxed = true),
        serverDao: ServerDao = mockk(relaxed = true),
        subsonicApiClient: SubsonicApiClient = mockk(relaxed = true),
        preferencesRepository: PreferencesRepository = mockk(relaxed = true),
        onSchedule: () -> Unit = {},
    ) = ScrobbleRepository(
        playEventDao = playEventDao,
        pendingScrobbleDao = pendingScrobbleDao,
        trackDao = trackDao,
        serverDao = serverDao,
        subsonicApiClient = subsonicApiClient,
        preferencesRepository = preferencesRepository,
        ioDispatcher = testDispatcher,
        scheduleSyncWorker = onSchedule,
    )

    private fun sampleTrack(
        id: Long,
        subsonicServerId: Long? = null,
        subsonicSongId: String? = null,
    ) = Track(
        id = id,
        title = "Track $id",
        normalizedTitle = "track $id",
        artistId = 10L,
        artistName = "Artist",
        albumId = 20L,
        albumTitle = "Album",
        subsonicServerId = subsonicServerId,
        subsonicSongId = subsonicSongId,
    )

    @Test
    fun recordQualifiedPlay_localTrackOnlyInsertsPlayEvent() = runTest(testDispatcher) {
        val playEventDao = mockk<PlayEventDao>()
        val pendingDao = mockk<PendingScrobbleDao>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()
        var scheduledCount = 0

        coEvery { playEventDao.insert(any<PlayEventEntity>()) } returns 99L
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()

        val repo = buildRepository(
            playEventDao = playEventDao,
            pendingScrobbleDao = pendingDao,
            preferencesRepository = prefs,
            onSchedule = { scheduledCount++ },
        )

        val id = repo.recordQualifiedPlay(sampleTrack(id = 1L), playedAtEpochMs = 5_000L, durationPlayedMs = 30_000L)
        assertEquals(99L, id)
        assertEquals(0, scheduledCount)
        coVerify(exactly = 0) { pendingDao.insert(any()) }
    }

    @Test
    fun recordQualifiedPlay_subsonicTrackQueuesScrobbleAndSchedulesSync() = runTest(testDispatcher) {
        val playEventDao = mockk<PlayEventDao>()
        val pendingDao = mockk<PendingScrobbleDao>()
        val prefs = mockk<PreferencesRepository>()
        val savedScrobble = slot<PendingScrobbleEntity>()
        var scheduledCount = 0

        coEvery { playEventDao.insert(any()) } returns 1L
        coEvery { pendingDao.insert(capture(savedScrobble)) } returns 10L
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()

        val repo = buildRepository(
            playEventDao = playEventDao,
            pendingScrobbleDao = pendingDao,
            preferencesRepository = prefs,
            onSchedule = { scheduledCount++ },
        )

        repo.recordQualifiedPlay(
            track = sampleTrack(id = 2L, subsonicServerId = 7L, subsonicSongId = "song-7"),
            playedAtEpochMs = 123_456L,
            durationPlayedMs = 45_000L,
        )

        assertEquals(7L, savedScrobble.captured.serverId)
        assertEquals("song-7", savedScrobble.captured.subsonicSongId)
        assertEquals(123_456L, savedScrobble.captured.playedAtEpochMs)
        assertEquals(1, scheduledCount)
    }

    @Test
    fun flushPendingScrobbles_deletesSucceededAndError70AndRetriesTransientFailures() = runTest(testDispatcher) {
        val pendingDao = mockk<PendingScrobbleDao>(relaxed = true)
        val serverDao = mockk<ServerDao>()
        val apiClient = mockk<SubsonicApiClient>()
        val prefs = mockk<PreferencesRepository>()

        val serverEntity = ServerEntity(id = 5L, name = "Nav", remoteUrl = "https://nav.test", username = "u")
        val server = serverEntity.toDomain()

        val rows = listOf(
            PendingScrobbleEntity(id = 1L, trackId = 10L, serverId = 5L, subsonicSongId = "ok-1", playedAtEpochMs = 1_000L),
            PendingScrobbleEntity(id = 2L, trackId = 11L, serverId = 5L, subsonicSongId = "gone-2", playedAtEpochMs = 2_000L),
            PendingScrobbleEntity(id = 3L, trackId = 12L, serverId = 5L, subsonicSongId = "retry-3", playedAtEpochMs = 3_000L),
        )

        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { pendingDao.getAll() } returns rows
        coEvery { pendingDao.count() } returns 1
        coEvery { serverDao.getById(5L) } returns serverEntity
        coEvery { apiClient.scrobble(server, "ok-1", 1_000L, true) } returns Result.success(Unit)
        coEvery { apiClient.scrobble(server, "gone-2", 2_000L, true) } returns Result.failure(
            SubsonicApiException(70, "Song not found"),
        )
        coEvery { apiClient.scrobble(server, "retry-3", 3_000L, true) } returns Result.failure(
            IOException("timeout"),
        )

        val result = buildRepository(
            pendingScrobbleDao = pendingDao,
            serverDao = serverDao,
            subsonicApiClient = apiClient,
            preferencesRepository = prefs,
        ).flushPendingScrobbles()

        assertFalse(result.skippedOffline)
        assertEquals(1, result.flushed)
        assertEquals(1, result.remaining)
        coVerify(exactly = 1) { pendingDao.deleteById(1L) }
        coVerify(exactly = 1) { pendingDao.deleteById(2L) }
        coVerify(exactly = 1) { pendingDao.incrementAttempts(3L) }
        coVerify(exactly = 1) { pendingDao.deleteExhausted(ScrobbleRepository.MAX_SCROBBLE_ATTEMPTS) }
    }

    @Test
    fun flushPendingScrobbles_serializesConcurrentCallsWithoutDuplicateSubmissions() = runTest(testDispatcher) {
        val pendingDao = mockk<PendingScrobbleDao>(relaxed = true)
        val serverDao = mockk<ServerDao>()
        val apiClient = mockk<SubsonicApiClient>()
        val prefs = mockk<PreferencesRepository>()

        val serverEntity = ServerEntity(id = 5L, name = "Nav", remoteUrl = "https://nav.test", username = "u")
        val server = serverEntity.toDomain()
        val stored = mutableListOf(
            PendingScrobbleEntity(id = 1L, trackId = 10L, serverId = 5L, subsonicSongId = "song-1", playedAtEpochMs = 1_000L),
        )

        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { pendingDao.getAll() } answers { stored.toList() }
        coEvery { pendingDao.count() } answers { stored.size }
        coEvery { pendingDao.deleteById(any()) } answers {
            val id = firstArg<Long>()
            stored.removeAll { it.id == id }
        }
        coEvery { serverDao.getById(5L) } returns serverEntity
        coEvery { apiClient.scrobble(server, "song-1", 1_000L, true) } coAnswers {
            delay(100L)
            Result.success(Unit)
        }

        val repo = buildRepository(
            pendingScrobbleDao = pendingDao,
            serverDao = serverDao,
            subsonicApiClient = apiClient,
            preferencesRepository = prefs,
        )

        val first = async { repo.flushPendingScrobbles() }
        val second = async { repo.flushPendingScrobbles() }
        val res1 = first.await()
        val res2 = second.await()

        assertEquals(1, res1.flushed + res2.flushed)
        assertEquals(0, res1.remaining)
        assertEquals(0, res2.remaining)
        coVerify(exactly = 1) { apiClient.scrobble(server, "song-1", 1_000L, true) }
    }

    @Test
    fun flushPendingScrobbles_skipsInactiveServerWithoutDeleting() = runTest(testDispatcher) {
        val pendingDao = mockk<PendingScrobbleDao>(relaxed = true)
        val serverDao = mockk<ServerDao>()
        val apiClient = mockk<SubsonicApiClient>(relaxed = true)
        val prefs = mockk<PreferencesRepository>()

        val inactiveServer = ServerEntity(
            id = 9L,
            name = "Disabled",
            remoteUrl = "https://disabled.test",
            username = "u",
            isActive = false,
        )
        val pending = PendingScrobbleEntity(
            id = 1L,
            trackId = 10L,
            serverId = 9L,
            subsonicSongId = "song-9",
            playedAtEpochMs = 1_000L,
        )
        coEvery { prefs.getCurrentPreferences() } returns AppPreferences()
        coEvery { pendingDao.getAll() } returns listOf(pending)
        coEvery { pendingDao.count() } returns 1
        coEvery { serverDao.getById(9L) } returns inactiveServer

        val result = buildRepository(
            pendingScrobbleDao = pendingDao,
            serverDao = serverDao,
            subsonicApiClient = apiClient,
            preferencesRepository = prefs,
        ).flushPendingScrobbles()

        assertEquals(0, result.flushed)
        assertEquals(1, result.remaining)
        coVerify(exactly = 0) { apiClient.scrobble(any(), any(), any(), any()) }
        coVerify(exactly = 0) { pendingDao.deleteById(1L) }
    }
}
