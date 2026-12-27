package com.simpleopen.music.data.local.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.simpleopen.music.BuildConfig
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.local.db.dao.PlaylistDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.PlayEventEntity
import com.simpleopen.music.data.local.db.entity.PlaylistEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.remote.subsonic.UnifiedLibraryMerger
import com.simpleopen.music.di.IoDispatcher
import com.simpleopen.music.domain.model.AudioFocusPolicy
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.MetadataNetworkPolicy
import com.simpleopen.music.domain.model.MetadataRefreshInterval
import com.simpleopen.music.domain.model.ReplayGainMode
import com.simpleopen.music.domain.model.StreamingQuality
import com.simpleopen.music.simpleopen.i18n.LocaleManager
import com.simpleopen.music.simpleopen.theme.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Exports and restores non-secret Simple Music state (non-secret preferences, scanner filters,
 * favorites, local playlists, and listening history) as a versioned local `.zip` archive via SAF.
 */
@Singleton
class BackupRestoreManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: SimpleMusicDatabase,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val playEventDao: PlayEventDao,
    private val preferencesRepository: PreferencesRepository,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun exportBackupToUri(uri: Uri): Result<BackupManifest> = withContext(ioDispatcher) {
        runCatching {
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: error("Cannot open backup destination")
            out.use { exportBackupToStream(it) }
        }
    }

    suspend fun exportBackupToStream(
        outputStream: OutputStream,
        appVersion: String = BuildConfig.VERSION_NAME,
    ): BackupManifest = withContext(ioDispatcher) {
        val prefs = preferencesRepository.getCurrentPreferences()
        val allTracksById = trackDao.getAllTracks().associateBy { it.id }
        val favoriteEntities = trackDao.getFavorites()
        val playlistEntities = playlistDao.getAll()
        val playEventEntities = playEventDao.getAll()

        val favorites = favoriteEntities.map { it.toBackupKey() }
        val playlists = playlistEntities.map { pl ->
            val trackEntities = playlistDao.getPlaylistTracks(pl.id, sourceMode = LibrarySourceMode.BOTH.name)
            PlaylistBackup(
                name = pl.name,
                description = pl.description,
                createdAtEpochMs = pl.createdAtEpochMs,
                updatedAtEpochMs = pl.updatedAtEpochMs,
                tracks = trackEntities.map { it.toBackupKey() },
            )
        }
        val playEvents = playEventEntities.mapNotNull { ev ->
            val track = allTracksById[ev.trackId] ?: return@mapNotNull null
            PlayEventBackup(
                track = track.toBackupKey(),
                playedAtEpochMs = ev.playedAtEpochMs,
                durationPlayedMs = ev.durationPlayedMs,
            )
        }

        val prefsBackup = PreferencesBackup(
            themeMode = prefs.themeMode.name,
            dynamicColor = prefs.dynamicColor,
            albumArtTheme = prefs.albumArtTheme,
            languageTag = prefs.languageTag,
            minDurationSeconds = prefs.minDurationSeconds,
            whitelistedFolders = prefs.whitelistedFolders,
            blacklistedFolders = prefs.blacklistedFolders,
            replayGainMode = prefs.replayGainMode.name,
            audioFocusPolicy = prefs.audioFocusPolicy.name,
            autoResumeOnBluetooth = prefs.autoResumeOnBluetooth,
            crossfadeSeconds = prefs.crossfadeSeconds,
            usbBitPerfectEnabled = prefs.usbBitPerfectEnabled,
            wifiStreamQuality = prefs.wifiStreamQuality.name,
            cellularStreamQuality = prefs.cellularStreamQuality.name,
            streamCacheLimitMb = prefs.streamCacheLimitMb,
            librarySourceMode = prefs.librarySourceMode.name,
            metadataNetworkPolicy = prefs.metadataNetworkPolicy.name,
            metadataRefreshInterval = prefs.metadataRefreshInterval.name,
            metadataCacheLimitMb = prefs.metadataCacheLimitMb,
            albumGridColumns = prefs.albumGridColumns,
        )

        val manifest = BackupManifest(
            schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
            appVersion = appVersion,
            exportedAtEpochMs = System.currentTimeMillis(),
            favoriteCount = favorites.size,
            playlistCount = playlists.size,
            playEventCount = playEvents.size,
        )
        val payload = SimpleMusicBackupPayload(
            schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
            preferences = prefsBackup,
            favorites = favorites,
            playlists = playlists,
            playEvents = playEvents,
        )

        val manifestJson = json.encodeToString(manifest)
        val payloadJson = json.encodeToString(payload)

        ZipOutputStream(outputStream).use { zos ->
            zos.putNextEntry(ZipEntry(ENTRY_MANIFEST))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(ENTRY_BACKUP))
            zos.write(payloadJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        manifest
    }

    suspend fun importBackupFromUri(uri: Uri): Result<BackupRestoreResult> = withContext(ioDispatcher) {
        runCatching {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Cannot open backup archive")
            input.use { importBackupFromStream(it) }
        }
    }

    suspend fun importBackupFromStream(inputStream: InputStream): BackupRestoreResult = withContext(ioDispatcher) {
        var backupJsonBytes: ByteArray? = null
        var manifestJsonBytes: ByteArray? = null

        ZipInputStream(inputStream).use { zis ->
            var entryCount = 0
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                require(entryCount <= MAX_ZIP_ENTRIES) {
                    "Backup archive exceeds maximum allowed entry count"
                }
                val name = entry.name.substringAfterLast('/')
                when (name) {
                    ENTRY_MANIFEST -> manifestJsonBytes = readBoundedEntry(zis, MAX_ENTRY_BYTES)
                    ENTRY_BACKUP -> backupJsonBytes = readBoundedEntry(zis, MAX_ENTRY_BYTES)
                }
                zis.closeEntry()
            }
        }

        val payloadBytes = backupJsonBytes ?: error("Missing $ENTRY_BACKUP inside archive")
        manifestJsonBytes?.let { raw ->
            val manifest = json.decodeFromString<BackupManifest>(raw.toString(Charsets.UTF_8))
            require(manifest.schemaVersion in 1..BackupManifest.CURRENT_SCHEMA_VERSION) {
                "Unsupported backup schema version: ${manifest.schemaVersion}"
            }
        }
        val payload = json.decodeFromString<SimpleMusicBackupPayload>(payloadBytes.toString(Charsets.UTF_8))
        require(payload.schemaVersion in 1..BackupManifest.CURRENT_SCHEMA_VERSION) {
            "Unsupported backup schema version: ${payload.schemaVersion}"
        }

        val p = payload.preferences
        preferencesRepository.restorePreferences(
            themeMode = enumValueOrDefault(p.themeMode, ThemeMode.SYSTEM),
            dynamicColor = p.dynamicColor,
            albumArtTheme = p.albumArtTheme,
            languageTag = p.languageTag,
            minDurationSeconds = p.minDurationSeconds,
            whitelistedFolders = p.whitelistedFolders,
            blacklistedFolders = p.blacklistedFolders,
            replayGainMode = enumValueOrDefault(p.replayGainMode, ReplayGainMode.OFF),
            audioFocusPolicy = enumValueOrDefault(p.audioFocusPolicy, AudioFocusPolicy.PAUSE),
            autoResumeOnBluetooth = p.autoResumeOnBluetooth,
            crossfadeSeconds = p.crossfadeSeconds,
            usbBitPerfectEnabled = p.usbBitPerfectEnabled,
            wifiStreamQuality = enumValueOrDefault(p.wifiStreamQuality, StreamingQuality.RAW),
            cellularStreamQuality = enumValueOrDefault(p.cellularStreamQuality, StreamingQuality.OPUS_192),
            streamCacheLimitMb = p.streamCacheLimitMb,
            librarySourceMode = enumValueOrDefault(p.librarySourceMode, LibrarySourceMode.BOTH),
            metadataNetworkPolicy = enumValueOrDefault(p.metadataNetworkPolicy, MetadataNetworkPolicy.WIFI_ONLY),
            metadataRefreshInterval = enumValueOrDefault(p.metadataRefreshInterval, MetadataRefreshInterval.WEEKLY),
            metadataCacheLimitMb = p.metadataCacheLimitMb,
            albumGridColumns = p.albumGridColumns,
        )

        runCatching {
            withContext(Dispatchers.Main.immediate) {
                LocaleManager.applyLanguageTag(p.languageTag)
            }
        }

        var restoredFavorites = 0
        var restoredPlaylists = 0
        var restoredPlayEvents = 0
        var unmatchedTracks = 0

        database.withTransaction {
            val allTracks = trackDao.getAllTracks()
            val resolver = TrackKeyResolver(allTracks)

            // Favorites
            for (key in payload.favorites) {
                val match = resolver.resolve(key)
                if (match != null) {
                    if (!match.isFavorite) {
                        trackDao.setFavorite(match.id, true)
                    }
                    restoredFavorites++
                } else {
                    unmatchedTracks++
                }
            }

            // Playlists (dedupe by name + createdAtEpochMs, or exact name + identical trackIds)
            val existingPlaylists = playlistDao.getAll()
            val existingSignatures = existingPlaylists.associateWith { pl ->
                playlistDao.getPlaylistTracks(pl.id, sourceMode = LibrarySourceMode.BOTH.name).map { it.id }
            }.toMutableMap()
            for (plBackup in payload.playlists) {
                val resolvedIds = mutableListOf<Long>()
                for (tk in plBackup.tracks) {
                    val match = resolver.resolve(tk)
                    if (match != null) {
                        resolvedIds += match.id
                    } else {
                        unmatchedTracks++
                    }
                }
                val alreadyExists = existingSignatures.any { (existingPl, existingTrackIds) ->
                    existingPl.name == plBackup.name &&
                        (existingPl.createdAtEpochMs == plBackup.createdAtEpochMs || existingTrackIds == resolvedIds)
                }
                if (!alreadyExists) {
                    val newEntity = PlaylistEntity(
                        name = plBackup.name,
                        description = plBackup.description,
                        createdAtEpochMs = plBackup.createdAtEpochMs,
                        updatedAtEpochMs = plBackup.updatedAtEpochMs,
                    )
                    val newId = playlistDao.create(newEntity)
                    if (resolvedIds.isNotEmpty()) {
                        playlistDao.replacePlaylistTracks(
                            playlistId = newId,
                            trackIds = resolvedIds,
                            updatedAtEpochMs = plBackup.updatedAtEpochMs,
                        )
                    }
                    existingSignatures[newEntity.copy(id = newId)] = resolvedIds
                    restoredPlaylists++
                }
            }

            // Play events (dedupe by (trackId, playedAtEpochMs))
            val existingEventKeys = playEventDao.getAll()
                .map { it.trackId to it.playedAtEpochMs }
                .toHashSet()
            val newEvents = mutableListOf<PlayEventEntity>()
            for (ev in payload.playEvents) {
                val match = resolver.resolve(ev.track)
                if (match == null) {
                    unmatchedTracks++
                    continue
                }
                val dedupeKey = match.id to ev.playedAtEpochMs
                if (existingEventKeys.add(dedupeKey)) {
                    newEvents += PlayEventEntity(
                        trackId = match.id,
                        artistId = match.artistId,
                        albumId = match.albumId,
                        playedAtEpochMs = ev.playedAtEpochMs,
                        durationPlayedMs = ev.durationPlayedMs.coerceAtLeast(0L),
                    )
                }
            }
            if (newEvents.isNotEmpty()) {
                playEventDao.insertAll(newEvents)
            }
            restoredPlayEvents = newEvents.size
        }

        BackupRestoreResult(
            restoredPreferences = true,
            restoredFavorites = restoredFavorites,
            restoredPlaylists = restoredPlaylists,
            restoredPlayEvents = restoredPlayEvents,
            unmatchedTracks = unmatchedTracks,
        )
    }

    private fun readBoundedEntry(zis: ZipInputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = zis.read(buf)
            if (n < 0) break
            total += n
            require(total <= maxBytes) { "Backup archive entry exceeds maximum allowed size" }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun TrackEntity.toBackupKey() = TrackBackupKey(
        trackId = id,
        subsonicSongId = subsonicSongId,
        title = title,
        artistName = artistName,
        albumTitle = albumTitle,
        trackNumber = trackNumber,
        durationMs = durationMs,
    )

    private class TrackKeyResolver(tracks: List<TrackEntity>) {
        private val byId = tracks.associateBy { it.id }
        private val bySubsonicId = tracks
            .mapNotNull { t -> t.subsonicSongId?.takeIf { it.isNotBlank() }?.let { it to t } }
            .toMap()
        private val byFuzzyKey = tracks.groupBy { fuzzyKey(it.artistName, it.albumTitle, it.title) }

        fun resolve(key: TrackBackupKey): TrackEntity? {
            byId[key.trackId]?.let { return it }
            key.subsonicSongId?.takeIf { it.isNotBlank() }?.let { songId ->
                bySubsonicId[songId]?.let { return it }
            }
            val candidates = byFuzzyKey[fuzzyKey(key.artistName, key.albumTitle, key.title)]
                ?: return null
            if (candidates.size == 1) return candidates.first()
            return candidates.minByOrNull { c ->
                val trackPenalty = if (key.trackNumber != null && c.trackNumber == key.trackNumber) 0L else 100_000L
                val durationDiff = if (key.durationMs > 0L && c.durationMs > 0L) {
                    abs(key.durationMs - c.durationMs)
                } else {
                    0L
                }
                trackPenalty + durationDiff
            }
        }

        private fun fuzzyKey(artist: String, album: String, title: String): String =
            "${UnifiedLibraryMerger.normalizeFuzzyKey(artist)}|" +
                "${UnifiedLibraryMerger.normalizeFuzzyKey(album)}|" +
                UnifiedLibraryMerger.normalizeFuzzyKey(title)
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(raw: String, default: T): T =
        runCatching { enumValueOf<T>(raw) }.getOrDefault(default)

    companion object {
        const val ENTRY_MANIFEST = "manifest.json"
        const val ENTRY_BACKUP = "backup.json"
        private const val MAX_ENTRY_BYTES = 32 * 1024 * 1024 // 32 MiB anti-zip-bomb limit
        private const val MAX_ZIP_ENTRIES = 64
    }
}
