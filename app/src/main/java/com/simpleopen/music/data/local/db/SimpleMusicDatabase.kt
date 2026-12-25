package com.simpleopen.music.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.ArtistProfileCacheDao
import com.simpleopen.music.data.local.db.dao.LyricsCacheDao
import com.simpleopen.music.data.local.db.dao.PendingScrobbleDao
import com.simpleopen.music.data.local.db.dao.PendingStarDao
import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.local.db.dao.PlaylistDao
import com.simpleopen.music.data.local.db.dao.QueueDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.AlbumEntity
import com.simpleopen.music.data.local.db.entity.ArtistEntity
import com.simpleopen.music.data.local.db.entity.ArtistProfileCacheEntity
import com.simpleopen.music.data.local.db.entity.LyricsCacheEntity
import com.simpleopen.music.data.local.db.entity.PendingScrobbleEntity
import com.simpleopen.music.data.local.db.entity.PendingStarEntity
import com.simpleopen.music.data.local.db.entity.PlayEventEntity
import com.simpleopen.music.data.local.db.entity.PlaylistEntity
import com.simpleopen.music.data.local.db.entity.PlaylistTrackEntity
import com.simpleopen.music.data.local.db.entity.QueueItemEntity
import com.simpleopen.music.data.local.db.entity.ServerEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity

@Database(
    entities = [
        TrackEntity::class,
        AlbumEntity::class,
        ArtistEntity::class,
        QueueItemEntity::class,
        ServerEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        PendingStarEntity::class,
        LyricsCacheEntity::class,
        ArtistProfileCacheEntity::class,
        PlayEventEntity::class,
        PendingScrobbleEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class SimpleMusicDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun albumDao(): AlbumDao
    abstract fun artistDao(): ArtistDao
    abstract fun queueDao(): QueueDao
    abstract fun serverDao(): ServerDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun pendingStarDao(): PendingStarDao
    abstract fun lyricsCacheDao(): LyricsCacheDao
    abstract fun artistProfileCacheDao(): ArtistProfileCacheDao
    abstract fun playEventDao(): PlayEventDao
    abstract fun pendingScrobbleDao(): PendingScrobbleDao

    companion object {
        const val DATABASE_NAME = "simple_music.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `servers` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `localUrl` TEXT,
                        `remoteUrl` TEXT,
                        `username` TEXT NOT NULL,
                        `useLegacyAuth` INTEGER NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `lastSyncedEpochMs` INTEGER,
                        `createdAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_servers_isActive` ON `servers` (`isActive`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playlists` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT,
                        `artworkUri` TEXT,
                        `subsonicServerId` INTEGER,
                        `subsonicPlaylistId` TEXT,
                        `isSyncedToSubsonic` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_playlists_name` ON `playlists` (`name`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_playlists_subsonicServerId_subsonicPlaylistId` ON `playlists` (`subsonicServerId`, `subsonicPlaylistId`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playlist_tracks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `playlistId` INTEGER NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL,
                        `addedAtEpochMs` INTEGER NOT NULL,
                        FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId` ON `playlist_tracks` (`playlistId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_playlist_tracks_trackId` ON `playlist_tracks` (`trackId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_playlist_tracks_position` ON `playlist_tracks` (`position`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_stars` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `serverId` INTEGER NOT NULL,
                        `subsonicSongId` TEXT NOT NULL,
                        `isStarred` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_stars_serverId_subsonicSongId` ON `pending_stars` (`serverId`, `subsonicSongId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_stars_trackId` ON `pending_stars` (`trackId`)",
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lyrics_cache` (
                        `trackId` INTEGER NOT NULL,
                        `rawLrc` TEXT,
                        `plainLyrics` TEXT,
                        `source` TEXT NOT NULL,
                        `isSynced` INTEGER NOT NULL,
                        `isInstrumental` INTEGER NOT NULL,
                        `fetchedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`trackId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_lyrics_cache_fetchedAtEpochMs` ON `lyrics_cache` (`fetchedAtEpochMs`)",
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `artist_profile_cache` (
                        `artistId` INTEGER NOT NULL,
                        `normalizedArtistName` TEXT NOT NULL,
                        `musicBrainzId` TEXT,
                        `biography` TEXT,
                        `bioSource` TEXT,
                        `bioUrl` TEXT,
                        `heroImageUrl` TEXT,
                        `countryOrArea` TEXT,
                        `activeYears` TEXT,
                        `communityTracksJson` TEXT NOT NULL,
                        `similarArtistsJson` TEXT NOT NULL,
                        `fetchedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`artistId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_artist_profile_cache_normalizedArtistName` ON `artist_profile_cache` (`normalizedArtistName`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_artist_profile_cache_fetchedAtEpochMs` ON `artist_profile_cache` (`fetchedAtEpochMs`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `play_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `artistId` INTEGER NOT NULL,
                        `albumId` INTEGER NOT NULL,
                        `playedAtEpochMs` INTEGER NOT NULL,
                        `durationPlayedMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_play_events_trackId` ON `play_events` (`trackId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_play_events_artistId` ON `play_events` (`artistId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_play_events_playedAtEpochMs` ON `play_events` (`playedAtEpochMs`)",
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_scrobbles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `serverId` INTEGER NOT NULL,
                        `subsonicSongId` TEXT NOT NULL,
                        `playedAtEpochMs` INTEGER NOT NULL,
                        `attempts` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_scrobbles_serverId` ON `pending_scrobbles` (`serverId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_scrobbles_playedAtEpochMs` ON `pending_scrobbles` (`playedAtEpochMs`)",
                )
            }
        }
    }
}
