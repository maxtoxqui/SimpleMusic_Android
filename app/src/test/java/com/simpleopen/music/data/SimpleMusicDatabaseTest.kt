package com.simpleopen.music.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.entity.AlbumEntity
import com.simpleopen.music.data.local.db.entity.ArtistEntity
import com.simpleopen.music.data.local.db.entity.ArtistProfileCacheEntity
import com.simpleopen.music.data.local.db.entity.LyricsCacheEntity
import com.simpleopen.music.data.local.db.entity.PendingScrobbleEntity
import com.simpleopen.music.data.local.db.entity.PendingStarEntity
import com.simpleopen.music.data.local.db.entity.PlayEventEntity
import com.simpleopen.music.data.local.db.entity.PlaylistEntity
import com.simpleopen.music.data.local.db.entity.QueueItemEntity
import com.simpleopen.music.data.local.db.entity.ServerEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.domain.model.DownloadStatus
import com.simpleopen.music.domain.model.LyricsSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SimpleMusicDatabaseTest {

    private lateinit var context: Context
    private lateinit var database: SimpleMusicDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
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
            subsonicServerId = 1L,
            subsonicSongId = "sub-123",
        )

        trackDao.upsertAll(listOf(localA, localB, remoteC))

        // Title ASC & Year DESC sorting (with server 1 reachable)
        val reachable = listOf(1L)
        assertEquals(
            listOf(2L, 3L, 1L),
            trackDao.observeAllByTitleAsc(reachableServerIds = reachable).first().map { it.id },
        )
        assertEquals(
            listOf(2L, 1L, 3L),
            trackDao.observeAllByYearDesc(reachableServerIds = reachable).first().map { it.id },
        )
        assertEquals(
            listOf(3L, 2L, 1L),
            trackDao.observeAllByDurationDesc(reachableServerIds = reachable).first().map { it.id },
        )

        // Search
        assertEquals(listOf(3L), trackDao.search("echo", reachableServerIds = reachable).first().map { it.id })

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
        val trackDao = database.trackDao()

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
        trackDao.upsertAll(
            listOf(
                sampleTrack(id = 101L, title = "So What", normalizedTitle = "so what", artistId = 1L, albumId = 10L),
                sampleTrack(id = 201L, title = "Xtal", normalizedTitle = "xtal", artistId = 2L, albumId = 20L),
            ),
        )

        assertEquals(listOf(2L, 1L), artistDao.observeAllByNameAsc().first().map { it.id })
        assertEquals(listOf(1L, 2L), artistDao.observeAllByAlbumCountDesc().first().map { it.id })
        assertEquals(listOf(2L, 1L), artistDao.observeAllByTrackCountDesc().first().map { it.id })
        assertEquals(listOf(1L), artistDao.search("miles").first().map { it.id })

        assertEquals(listOf(20L, 10L), albumDao.observeAllByYearDesc().first().map { it.id })
        assertEquals(listOf(10L), albumDao.search("blue").first().map { it.id })
    }

    @Test
    fun serverDao_crudActiveToggleAndLastSynced() = runTest {
        val serverDao = database.serverDao()

        val id1 = serverDao.insert(
            ServerEntity(
                name = "Home Navidrome",
                localUrl = "http://192.168.1.50:4533",
                remoteUrl = "https://music.example.com",
                username = "max",
                useLegacyAuth = false,
                isActive = true,
                createdAtEpochMs = 1000L,
            ),
        )
        val id2 = serverDao.insert(
            ServerEntity(
                name = "Backup Gonic",
                localUrl = null,
                remoteUrl = "https://backup.example.com",
                username = "max",
                useLegacyAuth = true,
                isActive = false,
                createdAtEpochMs = 2000L,
            ),
        )

        assertEquals(2, serverDao.observeAll().first().size)
        assertEquals(listOf(id1), serverDao.observeActiveServers().first().map { it.id })

        serverDao.updateLastSynced(id1, 9_999_000L)
        assertEquals(9_999_000L, serverDao.getById(id1)?.lastSyncedEpochMs)

        serverDao.setActive(id2, true)
        assertEquals(listOf(id2, id1), serverDao.getActiveServers().map { it.id })

        serverDao.deleteById(id1)
        assertNull(serverDao.getById(id1))
        assertEquals(1, serverDao.getAll().size)
    }

    @Test
    fun playlistDao_crudCountsOfflineOnlyReindexingAndSubsonicLookup() = runTest {
        val trackDao = database.trackDao()
        val playlistDao = database.playlistDao()

        val localTrack = sampleTrack(
            id = 100L,
            title = "Local Song",
            normalizedTitle = "local song",
            durationMs = 180_000L,
            artworkUri = "content://art/100",
        )
        val remoteTrack = sampleTrack(
            id = 101L,
            title = "Remote Song",
            normalizedTitle = "remote song",
            durationMs = 240_000L,
            subsonicServerId = 7L,
            subsonicSongId = "song-101",
            artworkUri = "https://music.example.com/art/101",
        )
        val downloadedSubsonicTrack = sampleTrack(
            id = 102L,
            title = "Downloaded Remote",
            normalizedTitle = "downloaded remote",
            durationMs = 120_000L,
            localUri = "file:///downloads/102.flac",
            localPath = "/downloads/102.flac",
            subsonicServerId = 7L,
            subsonicSongId = "song-102",
            downloadStatus = DownloadStatus.DOWNLOADED,
        )
        trackDao.upsertAll(listOf(localTrack, remoteTrack, downloadedSubsonicTrack))

        val playlistId = playlistDao.create(
            PlaylistEntity(
                name = "Road Trip",
                description = "Mix",
                subsonicServerId = 7L,
                subsonicPlaylistId = "pl-77",
                isSyncedToSubsonic = true,
                createdAtEpochMs = 1000L,
                updatedAtEpochMs = 1000L,
            ),
        )

        // Subsonic lookup
        assertEquals(playlistId, playlistDao.getBySubsonicId(7L, "pl-77")?.id)

        // Add tracks and check counts / localOnlyTrackCount / artwork fallback
        playlistDao.addTrackToPlaylist(playlistId, localTrack.id, addedAtEpochMs = 2000L)
        playlistDao.addTrackToPlaylist(playlistId, remoteTrack.id, addedAtEpochMs = 2001L)
        playlistDao.addTrackToPlaylist(playlistId, downloadedSubsonicTrack.id, addedAtEpochMs = 2002L)

        val stats = playlistDao.observePlaylistsWithCounts().first().single().toDomain()
        assertEquals("Road Trip", stats.name)
        assertEquals(3, stats.trackCount)
        assertEquals(540_000L, stats.totalDurationMs)
        assertEquals(1, stats.localOnlyTrackCount)
        assertEquals("content://art/100", stats.artworkUri)

        // Ordered tracks & sourceMode + reachability filter
        assertEquals(
            listOf(100L, 101L, 102L),
            playlistDao.observePlaylistTracks(playlistId, sourceMode = "BOTH", reachableServerIds = listOf(7L)).first().map { it.id },
        )
        assertEquals(
            listOf(100L, 102L),
            playlistDao.observePlaylistTracks(playlistId, sourceMode = "BOTH", reachableServerIds = listOf(-1L)).first().map { it.id },
        )
        assertEquals(
            listOf(100L, 102L),
            playlistDao.observePlaylistTracks(playlistId, sourceMode = "OFFLINE", reachableServerIds = listOf(-1L)).first().map { it.id },
        )
        assertEquals(
            listOf(101L, 102L),
            playlistDao.observePlaylistTracks(playlistId, sourceMode = "ONLINE", reachableServerIds = listOf(7L)).first().map { it.id },
        )
        assertEquals(
            emptyList<Long>(),
            playlistDao.observePlaylistTracks(playlistId, sourceMode = "ONLINE", reachableServerIds = listOf(-1L)).first().map { it.id },
        )

        // Remove middle track (position 1) and verify contiguous reindexing
        playlistDao.removeTrackAt(playlistId, position = 1, updatedAtEpochMs = 3000L)
        val entriesAfterRemove = playlistDao.getPlaylistTrackEntries(playlistId)
        assertEquals(listOf(0, 1), entriesAfterRemove.map { it.position })
        assertEquals(listOf(100L, 102L), entriesAfterRemove.map { it.trackId })

        // Replace tracks in reversed order
        playlistDao.replacePlaylistTracks(playlistId, listOf(102L, 100L), updatedAtEpochMs = 4000L)
        assertEquals(
            listOf(102L, 100L),
            playlistDao.observePlaylistTracks(playlistId).first().map { it.id },
        )

        // Delete cascades playlist_tracks
        playlistDao.delete(playlistId)
        assertNull(playlistDao.getById(playlistId))
        assertTrue(playlistDao.getPlaylistTrackEntries(playlistId).isEmpty())
    }

    @Test
    fun pendingStarDao_replacesDuplicateServerSongEntry() = runTest {
        val pendingStarDao = database.pendingStarDao()

        pendingStarDao.upsert(
            PendingStarEntity(
                trackId = 50L,
                serverId = 1L,
                subsonicSongId = "song-50",
                isStarred = true,
                updatedAtEpochMs = 100L,
            ),
        )
        pendingStarDao.upsert(
            PendingStarEntity(
                trackId = 50L,
                serverId = 1L,
                subsonicSongId = "song-50",
                isStarred = false,
                updatedAtEpochMs = 200L,
            ),
        )

        val entries = pendingStarDao.getByServer(1L)
        assertEquals(1, entries.size)
        assertFalse(entries.single().isStarred)
        assertEquals(200L, entries.single().updatedAtEpochMs)

        pendingStarDao.deleteByServerAndSong(1L, "song-50")
        assertEquals(0, pendingStarDao.observePendingCount().first())
    }

    @Test
    fun trackAlbumArtistDaos_offlineOnlyAndM2ServerDownloadHelpers() = runTest {
        val trackDao = database.trackDao()
        val albumDao = database.albumDao()
        val artistDao = database.artistDao()

        artistDao.replaceAll(
            listOf(
                ArtistEntity(id = 1L, name = "Offline Artist", albumCount = 1, trackCount = 1, artworkUri = null),
                ArtistEntity(id = 2L, name = "Remote Only Artist", albumCount = 1, trackCount = 1, artworkUri = null),
            ),
        )
        albumDao.replaceAll(
            listOf(
                AlbumEntity(id = 10L, title = "Offline Album", artistId = 1L, artistName = "Offline Artist", year = 2020, trackCount = 1, totalDurationMs = 200_000L, artworkUri = null, dateAddedEpochMs = 100L),
                AlbumEntity(id = 20L, title = "Remote Only Album", artistId = 2L, artistName = "Remote Only Artist", year = 2021, trackCount = 2, totalDurationMs = 400_000L, artworkUri = null, dateAddedEpochMs = 200L),
            ),
        )

        val localTrack = sampleTrack(
            id = 1L,
            title = "Local One",
            normalizedTitle = "local one",
            artistId = 1L,
            albumId = 10L,
        )
        val remoteA = sampleTrack(
            id = 2L,
            title = "Remote A",
            normalizedTitle = "remote a",
            artistId = 2L,
            albumId = 20L,
            subsonicServerId = 5L,
            subsonicSongId = "s-a",
        )
        val remoteB = sampleTrack(
            id = 3L,
            title = "Remote B",
            normalizedTitle = "remote b",
            artistId = 2L,
            albumId = 20L,
            subsonicServerId = 5L,
            subsonicSongId = "s-b",
        )
        trackDao.upsertAll(listOf(localTrack, remoteA, remoteB))

        // sourceMode + reachability filtering across TrackDao, AlbumDao, ArtistDao
        val server5Online = listOf(5L)
        val noServersOnline = listOf(-1L)
        assertEquals(listOf(1L, 2L, 3L), trackDao.observeAllByTitleAsc(sourceMode = "BOTH", reachableServerIds = server5Online).first().map { it.id })
        assertEquals(listOf(1L), trackDao.observeAllByTitleAsc(sourceMode = "BOTH", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(1L), trackDao.observeAllByTitleAsc(sourceMode = "OFFLINE", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(2L, 3L), trackDao.observeAllByTitleAsc(sourceMode = "ONLINE", reachableServerIds = server5Online).first().map { it.id })
        assertEquals(emptyList<Long>(), trackDao.observeAllByTitleAsc(sourceMode = "ONLINE", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(1, trackDao.observeTrackCount(sourceMode = "OFFLINE", reachableServerIds = noServersOnline).first())
        assertEquals(1, trackDao.observeTrackCount(sourceMode = "BOTH", reachableServerIds = noServersOnline).first())
        assertEquals(2, trackDao.observeTrackCount(sourceMode = "ONLINE", reachableServerIds = server5Online).first())
        assertEquals(listOf(10L), albumDao.observeAllByTitleAsc(sourceMode = "OFFLINE", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(10L), albumDao.observeAllByTitleAsc(sourceMode = "BOTH", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(20L), albumDao.observeAllByTitleAsc(sourceMode = "ONLINE", reachableServerIds = server5Online).first().map { it.id })
        assertEquals(emptyList<Long>(), albumDao.observeAllByTitleAsc(sourceMode = "ONLINE", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(1L), artistDao.observeAllByNameAsc(sourceMode = "OFFLINE", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(1L), artistDao.observeAllByNameAsc(sourceMode = "BOTH", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(2L), artistDao.observeAllByNameAsc(sourceMode = "ONLINE", reachableServerIds = server5Online).first().map { it.id })
        assertEquals(1, albumDao.observeAlbumCount(sourceMode = "OFFLINE", reachableServerIds = noServersOnline).first())
        assertEquals(1, artistDao.observeArtistCount(sourceMode = "OFFLINE", reachableServerIds = noServersOnline).first())
        assertEquals(listOf(1L, 2L), artistDao.observeAlbumArtistsByNameAsc(sourceMode = "BOTH", reachableServerIds = server5Online).first().map { it.id })
        assertEquals(listOf(1L), artistDao.observeAlbumArtistsByNameAsc(sourceMode = "BOTH", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(1L), artistDao.observeAlbumArtistsByNameAsc(sourceMode = "OFFLINE", reachableServerIds = noServersOnline).first().map { it.id })

        // Download lifecycle helpers
        assertEquals(2L, trackDao.getBySubsonicId(5L, "s-a")?.id)
        assertEquals(2, trackDao.getAllByServer(5L).size)

        trackDao.updateDownloadStatus(2L, DownloadStatus.DOWNLOADING)
        assertEquals(listOf(2L), trackDao.observeActiveDownloads().first().map { it.id })

        trackDao.markDownloaded(2L, "file:///dl/s-a.flac", "/dl/s-a.flac", DownloadStatus.DOWNLOADED)
        assertEquals(listOf(2L), trackDao.observeDownloadedTracks().first().map { it.id })
        assertTrue(trackDao.observeActiveDownloads().first().isEmpty())
        // Now album 20 & artist 2 appear in OFFLINE and BOTH modes even when server 5 is unreachable because track 2 is downloaded!
        assertEquals(listOf(10L, 20L), albumDao.observeAllByTitleAsc(sourceMode = "OFFLINE", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(10L, 20L), albumDao.observeAllByTitleAsc(sourceMode = "BOTH", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(1L, 2L), artistDao.observeAllByNameAsc(sourceMode = "OFFLINE", reachableServerIds = noServersOnline).first().map { it.id })
        assertEquals(listOf(1L, 2L), trackDao.observeAllByTitleAsc(sourceMode = "BOTH", reachableServerIds = noServersOnline).first().map { it.id })

        // clearLocalFileForTracks detaches local file metadata without deleting the row
        trackDao.clearLocalFileForTracks(listOf(1L))
        val clearedLocal = trackDao.getById(1L)!!
        assertNull(clearedLocal.localUri)
        assertNull(clearedLocal.localPath)

        // Removing server 5: delete remote-only tracks, detach server from downloaded tracks
        trackDao.deleteRemoteOnlyByServer(5L)
        trackDao.detachServerFromDownloadedTracks(5L)
        assertNull(trackDao.getById(3L))
        val detached = trackDao.getById(2L)!!
        assertNull(detached.subsonicServerId)
        assertNull(detached.subsonicSongId)
        assertEquals("file:///dl/s-a.flac", detached.localUri)

        // clearDownload clears local URI & resets status
        trackDao.clearDownload(2L)
        val cleared = trackDao.getById(2L)!!
        assertNull(cleared.localUri)
        assertNull(cleared.localPath)
        assertEquals(DownloadStatus.NONE, cleared.downloadStatus)
    }

    @Test
    fun migration1To2_createsNewTablesAndPreservesExistingData() = runTest {
        val dbName = "migration_1_2_test.db"
        context.deleteDatabase(dbName)
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create a real v1 SQLite database matching schema 1.json
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { v1Db ->
            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `tracks` (`id` INTEGER NOT NULL, `title` TEXT NOT NULL, `normalizedTitle` TEXT NOT NULL, `artistId` INTEGER NOT NULL, `artistName` TEXT NOT NULL, `albumId` INTEGER NOT NULL, `albumTitle` TEXT NOT NULL, `albumArtist` TEXT, `trackNumber` INTEGER, `discNumber` INTEGER, `year` INTEGER, `genre` TEXT, `durationMs` INTEGER NOT NULL, `codec` TEXT, `bitDepth` INTEGER, `sampleRateHz` INTEGER, `bitrateKbps` INTEGER, `replayGainTrackDb` REAL, `replayGainAlbumDb` REAL, `localUri` TEXT, `localPath` TEXT, `subsonicServerId` INTEGER, `subsonicSongId` TEXT, `downloadStatus` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `hasLocalTagOverrides` INTEGER NOT NULL, `dateAddedEpochMs` INTEGER NOT NULL, `artworkUri` TEXT, PRIMARY KEY(`id`))",
            )
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_artistId` ON `tracks` (`artistId`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_albumId` ON `tracks` (`albumId`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_subsonicSongId` ON `tracks` (`subsonicSongId`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_localUri` ON `tracks` (`localUri`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_normalizedTitle` ON `tracks` (`normalizedTitle`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_dateAddedEpochMs` ON `tracks` (`dateAddedEpochMs`)")

            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `albums` (`id` INTEGER NOT NULL, `title` TEXT NOT NULL, `artistId` INTEGER NOT NULL, `artistName` TEXT NOT NULL, `year` INTEGER, `trackCount` INTEGER NOT NULL, `totalDurationMs` INTEGER NOT NULL, `artworkUri` TEXT, `dateAddedEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_albums_artistId` ON `albums` (`artistId`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_albums_title` ON `albums` (`title`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_albums_dateAddedEpochMs` ON `albums` (`dateAddedEpochMs`)")

            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `artists` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `albumCount` INTEGER NOT NULL, `trackCount` INTEGER NOT NULL, `artworkUri` TEXT, PRIMARY KEY(`id`))",
            )
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_artists_name` ON `artists` (`name`)")

            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `queue_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `position` INTEGER NOT NULL, `trackId` INTEGER NOT NULL)",
            )
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_queue_items_position` ON `queue_items` (`position`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_queue_items_trackId` ON `queue_items` (`trackId`)")

            v1Db.execSQL(
                """
                INSERT INTO tracks (
                    id, title, normalizedTitle, artistId, artistName, albumId, albumTitle,
                    durationMs, localUri, downloadStatus, isFavorite, hasLocalTagOverrides, dateAddedEpochMs
                ) VALUES (
                    42, 'Preserved Track', 'preserved track', 1, 'Artist', 1, 'Album',
                    210000, 'content://media/42', 'NONE', 1, 0, 123456
                )
                """.trimIndent(),
            )
            v1Db.version = 1
        }

        // Open with Room v5 + MIGRATION_1_2 + MIGRATION_2_3 + MIGRATION_3_4 + MIGRATION_4_5 — Room validates every table, column, index, and FK!
        val migratedDb = Room.databaseBuilder(context, SimpleMusicDatabase::class.java, dbName)
            .addMigrations(
                SimpleMusicDatabase.MIGRATION_1_2,
                SimpleMusicDatabase.MIGRATION_2_3,
                SimpleMusicDatabase.MIGRATION_3_4,
                SimpleMusicDatabase.MIGRATION_4_5,
            )
            .allowMainThreadQueries()
            .build()

        try {
            val preserved = migratedDb.trackDao().getById(42L)
            assertNotNull(preserved)
            assertEquals("Preserved Track", preserved!!.title)
            assertTrue(preserved.isFavorite)

            val serverId = migratedDb.serverDao().insert(
                ServerEntity(name = "Migrated Server", remoteUrl = "https://sub.example.com", username = "u"),
            )
            assertTrue(serverId > 0L)

            val playlistId = migratedDb.playlistDao().create(PlaylistEntity(name = "Migrated Playlist"))
            migratedDb.playlistDao().addTrackToPlaylist(playlistId, 42L)
            assertEquals(listOf(42L), migratedDb.playlistDao().getPlaylistTracks(playlistId).map { it.id })

            migratedDb.lyricsCacheDao().upsert(
                LyricsCacheEntity(
                    trackId = 42L,
                    rawLrc = "[00:01.00]Migrated",
                    plainLyrics = null,
                    source = LyricsSource.LRCLIB,
                    isSynced = true,
                    isInstrumental = false,
                    fetchedAtEpochMs = 5_000L,
                ),
            )
            assertEquals(1, migratedDb.lyricsCacheDao().count())

            migratedDb.artistProfileCacheDao().upsert(
                ArtistProfileCacheEntity(
                    artistId = 1L,
                    normalizedArtistName = "artist",
                    musicBrainzId = "mbid-1",
                    biography = "Bio",
                    bioSource = "WIKIPEDIA",
                    bioUrl = null,
                    heroImageUrl = null,
                    countryOrArea = "UK",
                    activeYears = "1990–present",
                    communityTracksJson = "[]",
                    similarArtistsJson = "[]",
                    fetchedAtEpochMs = 5_000L,
                ),
            )
            assertEquals(1, migratedDb.artistProfileCacheDao().count())

            migratedDb.playEventDao().insert(
                PlayEventEntity(
                    trackId = 42L,
                    artistId = 1L,
                    albumId = 1L,
                    playedAtEpochMs = 10_000L,
                    durationPlayedMs = 60_000L,
                ),
            )
            assertEquals(1, migratedDb.playEventDao().count())

            migratedDb.pendingScrobbleDao().insert(
                PendingScrobbleEntity(
                    trackId = 42L,
                    serverId = serverId,
                    subsonicSongId = "sub-42",
                    playedAtEpochMs = 10_000L,
                    attempts = 0,
                ),
            )
            assertEquals(1, migratedDb.pendingScrobbleDao().count())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun pendingScrobbleDao_playEventAggregations_andPlaylistSearch() = runTest {
        val playDao = database.playEventDao()
        val scrobbleDao = database.pendingScrobbleDao()

        // Empty DB totals must return zero safely without null issues.
        val emptyTotals = playDao.observeListeningTotals(0L).first()
        assertEquals(0, emptyTotals.playCount)
        assertEquals(0L, emptyTotals.totalDurationMs)
        assertEquals(0, emptyTotals.uniqueTracks)
        assertEquals(0, emptyTotals.uniqueArtists)

        database.artistDao().replaceAll(
            listOf(
                ArtistEntity(id = 1L, name = "Artist A", albumCount = 1, trackCount = 1, artworkUri = null),
                ArtistEntity(id = 2L, name = "Artist B", albumCount = 1, trackCount = 1, artworkUri = null),
            ),
        )
        database.albumDao().replaceAll(
            listOf(
                AlbumEntity(id = 10L, title = "Album A", artistId = 1L, artistName = "Artist A", year = 2020, trackCount = 1, totalDurationMs = 200_000L, artworkUri = null, dateAddedEpochMs = 100L),
                AlbumEntity(id = 20L, title = "Album B", artistId = 2L, artistName = "Artist B", year = 2021, trackCount = 1, totalDurationMs = 200_000L, artworkUri = null, dateAddedEpochMs = 200L),
            ),
        )
        database.trackDao().upsertAll(
            listOf(
                sampleTrack(id = 501L, title = "Local Song", normalizedTitle = "local song", artistId = 1L, albumId = 10L),
                sampleTrack(id = 502L, title = "Remote Song", normalizedTitle = "remote song", artistId = 2L, albumId = 20L, subsonicServerId = 1L, subsonicSongId = "r-502"),
            ),
        )

        val e1 = playDao.insert(PlayEventEntity(trackId = 501L, artistId = 1L, albumId = 10L, playedAtEpochMs = 1_000L, durationPlayedMs = 30_000L))
        playDao.updateDurationPlayed(e1, 120_000L)
        playDao.insert(PlayEventEntity(trackId = 501L, artistId = 1L, albumId = 10L, playedAtEpochMs = 3_000L, durationPlayedMs = 90_000L))
        playDao.insert(PlayEventEntity(trackId = 502L, artistId = 2L, albumId = 20L, playedAtEpochMs = 4_000L, durationPlayedMs = 60_000L))

        val server1Online = listOf(1L)
        val totals = playDao.observeListeningTotals(0L, sourceMode = "BOTH", reachableServerIds = server1Online).first()
        assertEquals(3, totals.playCount)
        assertEquals(270_000L, totals.totalDurationMs)
        assertEquals(2, totals.uniqueTracks)
        assertEquals(2, totals.uniqueArtists)

        val offlineTotals = playDao.observeListeningTotals(0L, sourceMode = "OFFLINE").first()
        assertEquals(2, offlineTotals.playCount)
        assertEquals(210_000L, offlineTotals.totalDurationMs)
        assertEquals(1, offlineTotals.uniqueTracks)

        val onlineTotals = playDao.observeListeningTotals(0L, sourceMode = "ONLINE", reachableServerIds = server1Online).first()
        assertEquals(1, onlineTotals.playCount)
        assertEquals(60_000L, onlineTotals.totalDurationMs)
        assertEquals(1, onlineTotals.uniqueTracks)

        assertEquals(listOf(501L, 502L), playDao.observeTopTracks(0L, sourceMode = "BOTH", reachableServerIds = server1Online).first().map { it.track.id })
        assertEquals(listOf(501L), playDao.observeTopTracks(0L, sourceMode = "BOTH", reachableServerIds = listOf(-1L)).first().map { it.track.id })
        assertEquals(listOf(501L), playDao.observeTopTracks(0L, sourceMode = "OFFLINE").first().map { it.track.id })
        assertEquals(listOf(502L), playDao.observeTopTracks(0L, sourceMode = "ONLINE", reachableServerIds = server1Online).first().map { it.track.id })
        assertEquals(listOf(1L, 2L), playDao.observeTopArtists(0L, sourceMode = "BOTH", reachableServerIds = server1Online).first().map { it.artist.id })
        assertEquals(listOf(10L, 20L), playDao.observeTopAlbums(0L, sourceMode = "BOTH", reachableServerIds = server1Online).first().map { it.album.id })
        assertEquals(listOf(502L, 501L), playDao.observeRecentlyPlayedTracks(sourceMode = "BOTH", reachableServerIds = server1Online).first().map { it.id })
        assertEquals(listOf(501L), playDao.observeRecentlyPlayedTracks(sourceMode = "OFFLINE").first().map { it.id })

        val summaries = playDao.getAllTrackPlaySummaries().associateBy { it.trackId }
        assertEquals(2, summaries[501L]?.playCount)
        assertEquals(3_000L, summaries[501L]?.lastPlayedAtEpochMs)
        assertEquals(1, summaries[502L]?.playCount)

        // PendingScrobbleDao allows multiple distinct plays of the same song
        val s1 = scrobbleDao.insert(PendingScrobbleEntity(trackId = 502L, serverId = 1L, subsonicSongId = "r-502", playedAtEpochMs = 4_000L))
        val s2 = scrobbleDao.insert(PendingScrobbleEntity(trackId = 502L, serverId = 1L, subsonicSongId = "r-502", playedAtEpochMs = 5_000L))
        assertEquals(2, scrobbleDao.count())
        assertEquals(listOf(s1, s2), scrobbleDao.getByServer(1L).map { it.id })
        scrobbleDao.incrementAttempts(s1)
        scrobbleDao.incrementAttempts(s1)
        scrobbleDao.deleteExhausted(maxAttempts = 2)
        assertEquals(listOf(s2), scrobbleDao.getAll().map { it.id })
        scrobbleDao.deleteByServer(1L)
        assertEquals(0, scrobbleDao.count())

        // Playlist search matches name and description
        database.playlistDao().create(PlaylistEntity(name = "Late Night Jazz", description = "Chill vibes"))
        database.playlistDao().create(PlaylistEntity(name = "Morning Run", description = "High BPM rock"))
        assertEquals(1, database.playlistDao().searchPlaylistsWithCounts("chill").first().size)
        assertEquals("Late Night Jazz", database.playlistDao().searchPlaylistsWithCounts("jazz").first().single().name)
        assertEquals("Morning Run", database.playlistDao().searchPlaylistsWithCounts("run").first().single().name)
    }

    @Test
    fun artistProfileCacheDao_andPlayEventDao_windowAndSourceModeQueries() = runTest {
        val tLocal = sampleTrack(id = 301L, title = "Local Hit", normalizedTitle = "local hit", artistId = 9L, localUri = "content://media/301")
        val tRemote = sampleTrack(id = 302L, title = "Remote Hit", normalizedTitle = "remote hit", artistId = 9L, subsonicServerId = 1L, subsonicSongId = "r-302")
        database.trackDao().upsertAll(listOf(tLocal, tRemote))

        val dayMs = 24L * 60L * 60L * 1000L
        val now = 60L * dayMs
        database.playEventDao().insertAll(
            listOf(
                // Remote hit played 3x within last 7 days
                PlayEventEntity(trackId = 302L, artistId = 9L, albumId = 1L, playedAtEpochMs = now - dayMs, durationPlayedMs = 60_000L),
                PlayEventEntity(trackId = 302L, artistId = 9L, albumId = 1L, playedAtEpochMs = now - 2 * dayMs, durationPlayedMs = 60_000L),
                PlayEventEntity(trackId = 302L, artistId = 9L, albumId = 1L, playedAtEpochMs = now - 3 * dayMs, durationPlayedMs = 60_000L),
                // Local hit played 1x 20 days ago and 1x 45 days ago
                PlayEventEntity(trackId = 301L, artistId = 9L, albumId = 1L, playedAtEpochMs = now - 20 * dayMs, durationPlayedMs = 60_000L),
                PlayEventEntity(trackId = 301L, artistId = 9L, albumId = 1L, playedAtEpochMs = now - 45 * dayMs, durationPlayedMs = 60_000L),
            ),
        )

        val server1Online = listOf(1L)
        val allTime = database.playEventDao().getArtistTopTracks(9L, sinceEpochMs = 0L, sourceMode = "BOTH", reachableServerIds = server1Online)
        assertEquals(listOf(302L, 301L), allTime.map { it.track.id })
        assertEquals(listOf(3, 2), allTime.map { it.playCount })

        val monthly = database.playEventDao().getArtistTopTracks(9L, sinceEpochMs = now - 30 * dayMs, sourceMode = "BOTH", reachableServerIds = server1Online)
        assertEquals(listOf(3, 1), monthly.map { it.playCount })

        val weekly = database.playEventDao().getArtistTopTracks(9L, sinceEpochMs = now - 7 * dayMs, sourceMode = "BOTH", reachableServerIds = server1Online)
        assertEquals(listOf(302L), weekly.map { it.track.id })

        val offlineAllTime = database.playEventDao().getArtistTopTracks(9L, sinceEpochMs = 0L, sourceMode = "OFFLINE")
        assertEquals(listOf(301L), offlineAllTime.map { it.track.id })
        assertEquals(2, offlineAllTime.first().playCount)

        val onlineAllTime = database.playEventDao().getArtistTopTracks(9L, sinceEpochMs = 0L, sourceMode = "ONLINE", reachableServerIds = server1Online)
        assertEquals(listOf(302L), onlineAllTime.map { it.track.id })

        // ArtistProfileCache TTL eviction
        database.artistProfileCacheDao().upsert(
            ArtistProfileCacheEntity(
                artistId = 9L,
                normalizedArtistName = "artist nine",
                musicBrainzId = null,
                biography = "Old bio",
                bioSource = "WIKIPEDIA",
                bioUrl = null,
                heroImageUrl = null,
                countryOrArea = null,
                activeYears = null,
                communityTracksJson = "[]",
                similarArtistsJson = "[]",
                fetchedAtEpochMs = 1_000L,
            ),
        )
        assertNotNull(database.artistProfileCacheDao().getByArtistId(9L))
        database.artistProfileCacheDao().deleteOlderThan(5_000L)
        assertNull(database.artistProfileCacheDao().getByArtistId(9L))
    }

    @Test
    fun lyricsCacheDao_upsertObserveAndTtlEviction() = runTest {
        val dao = database.lyricsCacheDao()
        dao.upsert(
            LyricsCacheEntity(
                trackId = 1L,
                rawLrc = "[00:01.00]Old",
                plainLyrics = null,
                source = LyricsSource.LRCLIB,
                isSynced = true,
                fetchedAtEpochMs = 1_000L,
            ),
        )
        dao.upsert(
            LyricsCacheEntity(
                trackId = 2L,
                rawLrc = null,
                plainLyrics = "Fresh plain",
                source = LyricsSource.SUBSONIC,
                isSynced = false,
                fetchedAtEpochMs = 10_000L,
            ),
        )

        assertEquals(2, dao.count())
        assertEquals(LyricsSource.LRCLIB, dao.getByTrackId(1L)?.source)
        assertEquals("Fresh plain", dao.observeByTrackId(2L).first()?.plainLyrics)

        dao.deleteOlderThan(5_000L)
        assertNull(dao.getByTrackId(1L))
        assertNotNull(dao.getByTrackId(2L))

        dao.deleteByTrackId(2L)
        assertEquals(0, dao.count())
    }

    @Test
    fun pruneOrphanedPlaylistTracks_removesDeletedTrackEntriesAndCompactsPositions() = runTest {
        val t1 = sampleTrack(id = 101L, title = "Remote One", normalizedTitle = "remote one", subsonicSongId = "s1")
        val t2 = sampleTrack(id = 102L, title = "Local Two", normalizedTitle = "local two")
        val t3 = sampleTrack(id = 103L, title = "Local Three", normalizedTitle = "local three")
        database.trackDao().upsertAll(listOf(t1, t2, t3))

        val playlistId = database.playlistDao().create(PlaylistEntity(name = "Mixed"))
        database.playlistDao().addTracksToPlaylist(playlistId, listOf(101L, 102L, 103L))

        // Delete remote track 101L (simulating server deletion or sync removal)
        database.trackDao().deleteById(101L)
        database.playlistDao().pruneOrphanedPlaylistTracks()

        val entriesAfterPrune = database.playlistDao().getPlaylistTrackEntries(playlistId)
        assertEquals(listOf(102L, 103L), entriesAfterPrune.map { it.trackId })
        assertEquals(listOf(0, 1), entriesAfterPrune.map { it.position })

        // Removing visible index 0 now deletes 102L cleanly instead of an invisible orphan
        database.playlistDao().removeTrackAt(playlistId, 0)
        assertEquals(listOf(103L), database.playlistDao().getPlaylistTracks(playlistId).map { it.id })
    }

    @Test
    fun resetNonDownloadedStatuses_clearsActiveAndFailedWithoutTouchingDownloaded() = runTest {
        database.trackDao().upsertAll(
            listOf(
                sampleTrack(id = 201L, title = "Queued", normalizedTitle = "queued", subsonicSongId = "q1", downloadStatus = DownloadStatus.QUEUED),
                sampleTrack(id = 202L, title = "Downloading", normalizedTitle = "downloading", subsonicSongId = "d1", downloadStatus = DownloadStatus.DOWNLOADING),
                sampleTrack(id = 203L, title = "Failed", normalizedTitle = "failed", subsonicSongId = "f1", downloadStatus = DownloadStatus.FAILED),
                sampleTrack(id = 204L, title = "Done", normalizedTitle = "done", localUri = "content://media/204", subsonicSongId = "ok1", downloadStatus = DownloadStatus.DOWNLOADED),
            ),
        )

        database.trackDao().resetNonDownloadedStatuses()

        assertEquals(DownloadStatus.NONE, database.trackDao().getById(201L)!!.downloadStatus)
        assertEquals(DownloadStatus.NONE, database.trackDao().getById(202L)!!.downloadStatus)
        assertEquals(DownloadStatus.NONE, database.trackDao().getById(203L)!!.downloadStatus)
        assertEquals(DownloadStatus.DOWNLOADED, database.trackDao().getById(204L)!!.downloadStatus)
    }

    private fun sampleTrack(
        id: Long,
        title: String,
        normalizedTitle: String,
        artistId: Long = 1L,
        albumId: Long = 1L,
        year: Int = 2023,
        durationMs: Long = 200_000L,
        localUri: String? = null,
        localPath: String? = null,
        subsonicServerId: Long? = null,
        subsonicSongId: String? = null,
        downloadStatus: DownloadStatus = DownloadStatus.NONE,
        artworkUri: String? = null,
    ): TrackEntity {
        val resolvedLocalUri = localUri ?: if (subsonicSongId == null) "content://media/external/audio/media/$id" else null
        val resolvedLocalPath = localPath ?: if (subsonicSongId == null) "/storage/emulated/0/Music/$id.flac" else null
        val resolvedServerId = subsonicServerId ?: if (subsonicSongId != null) 1L else null
        return TrackEntity(
            id = id,
            title = title,
            normalizedTitle = normalizedTitle,
            artistId = artistId,
            artistName = "Artist",
            albumId = albumId,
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
            localUri = resolvedLocalUri,
            localPath = resolvedLocalPath,
            subsonicServerId = resolvedServerId,
            subsonicSongId = subsonicSongId,
            downloadStatus = downloadStatus,
            dateAddedEpochMs = id * 1000L,
            artworkUri = artworkUri,
        )
    }
}
