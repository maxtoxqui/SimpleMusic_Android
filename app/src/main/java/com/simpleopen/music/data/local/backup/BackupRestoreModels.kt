package com.simpleopen.music.data.local.backup

import kotlinx.serialization.Serializable

@Serializable
data class BackupManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val appVersion: String,
    val exportedAtEpochMs: Long,
    val favoriteCount: Int,
    val playlistCount: Int,
    val playEventCount: Int,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@Serializable
data class TrackBackupKey(
    val trackId: Long,
    val subsonicSongId: String? = null,
    val title: String,
    val artistName: String,
    val albumTitle: String,
    val trackNumber: Int? = null,
    val durationMs: Long = 0L,
)

@Serializable
data class PlaylistBackup(
    val name: String,
    val description: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val tracks: List<TrackBackupKey>,
)

@Serializable
data class PlayEventBackup(
    val track: TrackBackupKey,
    val playedAtEpochMs: Long,
    val durationPlayedMs: Long,
)

/**
 * Strictly non-secret preferences included in `.zip` backups.
 * Contains zero passwords, zero API keys, and zero server tokens.
 */
@Serializable
data class PreferencesBackup(
    val themeMode: String,
    val dynamicColor: Boolean = false,
    val albumArtTheme: Boolean = false,
    val languageTag: String = "",
    val minDurationSeconds: Int = 30,
    val whitelistedFolders: Set<String> = emptySet(),
    val blacklistedFolders: Set<String> = emptySet(),
    val replayGainMode: String = "OFF",
    val audioFocusPolicy: String = "PAUSE",
    val autoResumeOnBluetooth: Boolean = false,
    val crossfadeSeconds: Int = 0,
    val usbBitPerfectEnabled: Boolean = false,
    val wifiStreamQuality: String = "RAW",
    val cellularStreamQuality: String = "OPUS_192",
    val streamCacheLimitMb: Int = 1024,
    val librarySourceMode: String = "BOTH",
    val metadataNetworkPolicy: String = "WIFI_ONLY",
    val metadataRefreshInterval: String = "WEEKLY",
    val metadataCacheLimitMb: Int = 250,
    val albumGridColumns: Int = 2,
)

@Serializable
data class SimpleMusicBackupPayload(
    val schemaVersion: Int = BackupManifest.CURRENT_SCHEMA_VERSION,
    val preferences: PreferencesBackup,
    val favorites: List<TrackBackupKey>,
    val playlists: List<PlaylistBackup>,
    val playEvents: List<PlayEventBackup>,
)

data class BackupRestoreResult(
    val restoredPreferences: Boolean,
    val restoredFavorites: Int,
    val restoredPlaylists: Int,
    val restoredPlayEvents: Int,
    val unmatchedTracks: Int,
)
