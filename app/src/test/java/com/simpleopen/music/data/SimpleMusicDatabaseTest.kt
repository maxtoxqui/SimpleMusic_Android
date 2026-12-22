package com.simpleopen.music.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.entity.AlbumEntity
import com.simpleopen.music.data.local.db.entity.ArtistEntity
import com.simpleopen.music.data.local.db.entity.QueueItemEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SimpleMusicDatabaseTest {

    private lateinit var database: SimpleMusicDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, SimpleMusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun trackDao_sortingSearchFavoriteAndLocalDeletePreservesSubsonicTracks() = runTest {
        val trackDao = database.trackDao()
        val localA = sampleTrack(id = 1L, title = "Zebra", normalizedTitle = "zebra", year = 2020, durationMs = 180_000L)
        val localB = sampleTrack(id = 2L, title = "Alpha", normalizedTitle = "alpha", year = 2024, durationMs = 300_000L)
        val remoteC = sampleTrack(
            id = 3L,
            title = "Echoes",
            normalizedTitle = "echoes",
            year = 1971,
            durationMs = 600_000L,
            subsonicSongId = "sub-123",
        )

        trackDao.upsertAll(listOf(localA, localB, remoteC))

        // Title ASC & Year DESC sorting
        assertEquals(
            listOf(2L, 3L, 1L),
            trackDao.observeAllByTitleAsc().first().map { it.id },
        )
        assertEquals(
            listOf(2L, 1L, 3L),
            trackDao.observeAllByYearDesc().first().map { it.id },
        )
        assertEquals(
            listOf(3L, 2L, 1L),
            trackDao.observeAllByDurationDesc().first().map { it.id },
        )

        // Search
        assertEquals(listOf(3L), trackDao.search("echo").first().map { it.id })

        // Toggle favorite
        trackDao.toggleFavorite(2L)
        assertTrue(trackDao.getById(2L)!!.isFavorite)
        trackDao.toggleFavorite(2L)
        assertFalse(trackDao.getById(2L)!!.isFavorite)

        // deleteAllLocalTracks must keep Subsonic-linked tracks intact for M2
        trackDao.deleteAllLocalTracks()
        assertEquals(listOf(3L), trackDao.getAllTracks().map { it.id })
    }

    @Test
    fun queueDao_preservesExplicitQueueOrderAcrossJoin() = runTest {
        val trackDao = database.trackDao()
        val queueDao = database.queueDao()
        val t1 = sampleTrack(id = 10L, title = "First", normalizedTitle = "first")
        val t2 = sampleTrack(id = 20L, title = "Second", normalizedTitle = "second")
        val t3 = sampleTrack(id = 30L, title = "Third", normalizedTitle = "third")
        trackDao.upsertAll(listOf(t1, t2, t3))

        queueDao.replaceQueue(
            listOf(
                QueueItemEntity(position = 0, trackId = 30L),
                QueueItemEntity(position = 1, trackId = 10L),
                QueueItemEntity(position = 2, trackId = 20L),
            ),
        )

        assertEquals(listOf(30L, 10L, 20L), queueDao.getQueueTracks().map { it.id })
        assertEquals(listOf(30L, 10L, 20L), queueDao.observeQueueTracks().first().map { it.id })
    }

    @Test
    fun albumAndArtistDaos_sortAndSearchProperly() = runTest {
        val albumDao = database.albumDao()
        val artistDao = database.artistDao()

        artistDao.replaceAll(
            listOf(
                ArtistEntity(id = 1L, name = "Miles Davis", albumCount = 5, trackCount = 30, artworkUri = null),
                ArtistEntity(id = 2L, name = "Aphex Twin", albumCount = 2, trackCount = 45, artworkUri = null),
            ),
        )
        albumDao.replaceAll(
            listOf(
                AlbumEntity(id = 10L, title = "Kind of Blue", artistId = 1L, artistName = "Miles Davis", year = 1959, trackCount = 5, totalDurationMs = 2_700_000L, artworkUri = null, dateAddedEpochMs = 100L),
                AlbumEntity(id = 20L, title = "Selected Ambient Works", artistId = 2L, artistName = "Aphex Twin", year = 1992, trackCount = 13, totalDurationMs = 4_400_000L, artworkUri = null, dateAddedEpochMs = 200L),
            ),
        )

        assertEquals(listOf(2L, 1L), artistDao.observeAllByNameAsc().first().map { it.id })
        assertEquals(listOf(1L, 2L), artistDao.observeAllByAlbumCountDesc().first().map { it.id })
        assertEquals(listOf(2L, 1L), artistDao.observeAllByTrackCountDesc().first().map { it.id })
        assertEquals(listOf(1L), artistDao.search("miles").first().map { it.id })

        assertEquals(listOf(20L, 10L), albumDao.observeAllByYearDesc().first().map { it.id })
        assertEquals(listOf(10L), albumDao.search("blue").first().map { it.id })
    }

    private fun sampleTrack(
        id: Long,
        title: String,
        normalizedTitle: String,
        year: Int = 2023,
        durationMs: Long = 200_000L,
        subsonicSongId: String? = null,
    ) = TrackEntity(
        id = id,
        title = title,
        normalizedTitle = normalizedTitle,
        artistId = 1L,
        artistName = "Artist",
        albumId = 1L,
        albumTitle = "Album",
        albumArtist = "Artist",
        trackNumber = 1,
        discNumber = 1,
        year = year,
        genre = "Jazz",
        durationMs = durationMs,
        codec = "FLAC",
        bitDepth = 24,
        sampleRateHz = 96_000,
        bitrateKbps = 2400,
        replayGainTrackDb = -5.0f,
        replayGainAlbumDb = -4.5f,
        localUri = if (subsonicSongId == null) "content://media/external/audio/media/$id" else null,
        localPath = if (subsonicSongId == null) "/storage/emulated/0/Music/$id.flac" else null,
        subsonicServerId = if (subsonicSongId != null) 1L else null,
        subsonicSongId = subsonicSongId,
        dateAddedEpochMs = id * 1000L,
        artworkUri = null,
    )
}
