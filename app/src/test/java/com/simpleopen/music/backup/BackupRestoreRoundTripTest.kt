package com.simpleopen.music.backup

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simpleopen.music.data.local.backup.BackupRestoreManager
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.entity.PlayEventEntity
import com.simpleopen.music.data.local.db.entity.PlaylistEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.domain.model.ReplayGainMode
import com.simpleopen.music.simpleopen.theme.ThemeMode
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
class BackupRestoreRoundTripTest {

    private lateinit var context: Context
    private lateinit var database: SimpleMusicDatabase
    private lateinit var prefsFile: File
    private lateinit var preferencesRepository: PreferencesRepository
    private lateinit var manager: BackupRestoreManager
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SimpleMusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsFile = File.createTempFile("sm_backup_test_", ".preferences_pb", context.cacheDir)
        val dataStore = PreferenceDataStoreFactory.create(
            produceFile = { prefsFile },
        )
        preferencesRepository = PreferencesRepository(dataStore)
        manager = BackupRestoreManager(
            context = context,
            database = database,
            trackDao = database.trackDao(),
            playlistDao = database.playlistDao(),
            playEventDao = database.playEventDao(),
            preferencesRepository = preferencesRepository,
            json = Json { ignoreUnknownKeys = true; isLenient = true },
            ioDispatcher = testDispatcher,
        )
    }

    @After
    fun tearDown() {
        database.close()
        prefsFile.delete()
    }

    @Test
    fun exportAndRestore_roundTripsViaMetadataKeysAndIsIdempotent() = runTest(testDispatcher) {
        val t1 = TrackEntity(
            id = 1L, title = "Time", normalizedTitle = "time",
            artistId = 10L, artistName = "Pink Floyd", albumId = 20L, albumTitle = "DSOTM",
            albumArtist = "Pink Floyd", trackNumber = 4, discNumber = 1, year = 1973, genre = "Rock",
            durationMs = 425_000L, codec = "FLAC", bitDepth = 24, sampleRateHz = 96_000, bitrateKbps = null,
            replayGainTrackDb = null, replayGainAlbumDb = null, localUri = "content://media/1",
            localPath = "/music/time.flac", subsonicServerId = null, subsonicSongId = null,
            isFavorite = true, dateAddedEpochMs = 1_000L,
        )
        val t2 = t1.copy(
            id = 2L, title = "Money", normalizedTitle = "money", trackNumber = 6,
            durationMs = 382_000L, isFavorite = false,
        )
        database.trackDao().upsertAll(listOf(t1, t2))

        val plId = database.playlistDao().create(
            PlaylistEntity(name = "Late Night", description = "Favorites", createdAtEpochMs = 5_000L, updatedAtEpochMs = 6_000L),
        )
        database.playlistDao().replacePlaylistTracks(plId, listOf(2L, 1L), updatedAtEpochMs = 6_000L)
        database.playEventDao().insert(
            PlayEventEntity(trackId = 1L, artistId = 10L, albumId = 20L, playedAtEpochMs = 10_000L, durationPlayedMs = 60_000L),
        )

        preferencesRepository.setThemeMode(ThemeMode.AMOLED)
        preferencesRepository.setAlbumArtTheme(true)
        preferencesRepository.setCrossfadeSeconds(6)
        preferencesRepository.setReplayGainMode(ReplayGainMode.ALBUM)
        preferencesRepository.setMinDurationSeconds(45)

        val zipBytesOut = ByteArrayOutputStream()
        val manifest = manager.exportBackupToStream(zipBytesOut, appVersion = "0.6.0")
        val zipBytes = zipBytesOut.toByteArray()

        assertEquals(1, manifest.favoriteCount)
        assertEquals(1, manifest.playlistCount)
        assertEquals(1, manifest.playEventCount)

        // Ensure archive contains expected entries and zero secrets
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                entries[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
            }
        }
        assertTrue(entries.containsKey(BackupRestoreManager.ENTRY_MANIFEST))
        assertTrue(entries.containsKey(BackupRestoreManager.ENTRY_BACKUP))
        val backupJson = entries.getValue(BackupRestoreManager.ENTRY_BACKUP)
        assertFalse(backupJson.contains("password", ignoreCase = true))
        assertFalse(backupJson.contains("lastfm", ignoreCase = true))

        // Wipe user data & re-insert tracks with DIFFERENT IDs (simulating fresh rescan)
        database.playlistDao().delete(plId)
        database.playEventDao().deleteAll()
        database.trackDao().deleteAllLocalTracks()
        preferencesRepository.setThemeMode(ThemeMode.LIGHT)
        preferencesRepository.setCrossfadeSeconds(0)

        database.trackDao().upsertAll(
            listOf(
                t1.copy(id = 101L, isFavorite = false),
                t2.copy(id = 102L, isFavorite = false),
            ),
        )

        // First import restores everything matched via metadata keys
        val first = manager.importBackupFromStream(ByteArrayInputStream(zipBytes))
        assertEquals(1, first.restoredFavorites)
        assertEquals(1, first.restoredPlaylists)
        assertEquals(1, first.restoredPlayEvents)
        assertEquals(0, first.unmatchedTracks)

        val restoredPrefs = preferencesRepository.getCurrentPreferences()
        assertEquals(ThemeMode.AMOLED, restoredPrefs.themeMode)
        assertTrue(restoredPrefs.albumArtTheme)
        assertEquals(6, restoredPrefs.crossfadeSeconds)
        assertEquals(ReplayGainMode.ALBUM, restoredPrefs.replayGainMode)
        assertEquals(45, restoredPrefs.minDurationSeconds)

        assertTrue(database.trackDao().getById(101L)!!.isFavorite)
        assertFalse(database.trackDao().getById(102L)!!.isFavorite)
        val restoredPlaylists = database.playlistDao().getAll()
        assertEquals(1, restoredPlaylists.size)
        val restoredTrackOrder = database.playlistDao().getPlaylistTracks(restoredPlaylists.single().id).map { it.id }
        assertEquals(listOf(102L, 101L), restoredTrackOrder)
        assertEquals(1, database.playEventDao().count())

        // Second import is idempotent (no duplicate playlists or play events)
        val second = manager.importBackupFromStream(ByteArrayInputStream(zipBytes))
        assertEquals(0, second.restoredPlaylists)
        assertEquals(0, second.restoredPlayEvents)
        assertEquals(1, database.playlistDao().getAll().size)
        assertEquals(1, database.playEventDao().count())
    }

    @Test
    fun importBackup_rejectsArchiveExceedingEntryCap() = runTest(testDispatcher) {
        val zipOut = ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(zipOut).use { zos ->
            repeat(70) { idx ->
                zos.putNextEntry(java.util.zip.ZipEntry("extra_$idx.txt"))
                zos.write("x".toByteArray())
                zos.closeEntry()
            }
        }
        var thrown: Throwable? = null
        try {
            manager.importBackupFromStream(ByteArrayInputStream(zipOut.toByteArray()))
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(thrown is IllegalArgumentException)
    }
}
