package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.PlaylistEntity
import com.simpleopen.music.data.local.db.entity.PlaylistTrackEntity
import com.simpleopen.music.data.local.db.entity.PlaylistWithCounts
import com.simpleopen.music.data.local.db.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun create(playlist: PlaylistEntity): Long

    @Update
    suspend fun update(playlist: PlaylistEntity)

    @Upsert
    suspend fun upsert(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun delete(playlistId: Long)

    @Query("UPDATE playlists SET name = :name, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :playlistId")
    suspend fun rename(
        playlistId: Long,
        name: String,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    )

    @Query(
        """
        UPDATE playlists
        SET subsonicServerId = :serverId,
            subsonicPlaylistId = :subsonicPlaylistId,
            isSyncedToSubsonic = :isSynced,
            updatedAtEpochMs = :updatedAtEpochMs
        WHERE id = :playlistId
        """,
    )
    suspend fun updateSyncState(
        playlistId: Long,
        serverId: Long?,
        subsonicPlaylistId: String?,
        isSynced: Boolean,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE playlists SET updatedAtEpochMs = :updatedAtEpochMs WHERE id = :playlistId")
    suspend fun touchUpdatedAt(
        playlistId: Long,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    )

    @Query("SELECT * FROM playlists WHERE id = :playlistId")
    suspend fun getById(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE id = :playlistId")
    fun observeById(playlistId: Long): Flow<PlaylistEntity?>

    @Query(
        """
        SELECT * FROM playlists
        WHERE subsonicServerId = :serverId AND subsonicPlaylistId = :subsonicPlaylistId
        LIMIT 1
        """,
    )
    suspend fun getBySubsonicId(serverId: Long, subsonicPlaylistId: String): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE subsonicServerId = :serverId ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllByServer(serverId: Long): List<PlaylistEntity>

    @Query("SELECT * FROM playlists ORDER BY createdAtEpochMs ASC, id ASC")
    suspend fun getAll(): List<PlaylistEntity>

    @Query(
        """
        UPDATE playlists
        SET subsonicServerId = NULL,
            subsonicPlaylistId = NULL,
            isSyncedToSubsonic = 0
        WHERE subsonicServerId = :serverId
        """,
    )
    suspend fun detachServerFromPlaylists(serverId: Long)

    @Query(
        """
        SELECT
            p.id AS id,
            p.name AS name,
            p.description AS description,
            p.artworkUri AS artworkUri,
            p.subsonicServerId AS subsonicServerId,
            p.subsonicPlaylistId AS subsonicPlaylistId,
            p.isSyncedToSubsonic AS isSyncedToSubsonic,
            p.updatedAtEpochMs AS updatedAtEpochMs,
            COUNT(t.id) AS trackCount,
            COALESCE(SUM(t.durationMs), 0) AS totalDurationMs,
            COALESCE(SUM(CASE WHEN t.id IS NOT NULL AND t.subsonicSongId IS NULL THEN 1 ELSE 0 END), 0) AS localOnlyTrackCount,
            (
                SELECT t2.artworkUri
                FROM playlist_tracks pt2
                INNER JOIN tracks t2 ON t2.id = pt2.trackId
                WHERE pt2.playlistId = p.id AND t2.artworkUri IS NOT NULL
                ORDER BY pt2.position ASC
                LIMIT 1
            ) AS firstTrackArtworkUri
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON pt.playlistId = p.id
        LEFT JOIN tracks t ON t.id = pt.trackId
        GROUP BY p.id
        ORDER BY p.updatedAtEpochMs DESC, p.name COLLATE NOCASE ASC
        """,
    )
    fun observePlaylistsWithCounts(): Flow<List<PlaylistWithCounts>>

    @Query(
        """
        SELECT
            p.id AS id,
            p.name AS name,
            p.description AS description,
            p.artworkUri AS artworkUri,
            p.subsonicServerId AS subsonicServerId,
            p.subsonicPlaylistId AS subsonicPlaylistId,
            p.isSyncedToSubsonic AS isSyncedToSubsonic,
            p.updatedAtEpochMs AS updatedAtEpochMs,
            COUNT(t.id) AS trackCount,
            COALESCE(SUM(t.durationMs), 0) AS totalDurationMs,
            COALESCE(SUM(CASE WHEN t.id IS NOT NULL AND t.subsonicSongId IS NULL THEN 1 ELSE 0 END), 0) AS localOnlyTrackCount,
            (
                SELECT t2.artworkUri
                FROM playlist_tracks pt2
                INNER JOIN tracks t2 ON t2.id = pt2.trackId
                WHERE pt2.playlistId = p.id AND t2.artworkUri IS NOT NULL
                ORDER BY pt2.position ASC
                LIMIT 1
            ) AS firstTrackArtworkUri
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON pt.playlistId = p.id
        LEFT JOIN tracks t ON t.id = pt.trackId
        WHERE p.name LIKE '%' || :query || '%'
           OR COALESCE(p.description, '') LIKE '%' || :query || '%'
        GROUP BY p.id
        ORDER BY p.updatedAtEpochMs DESC, p.name COLLATE NOCASE ASC
        """,
    )
    fun searchPlaylistsWithCounts(query: String): Flow<List<PlaylistWithCounts>>

    @Query(
        """
        SELECT
            p.id AS id,
            p.name AS name,
            p.description AS description,
            p.artworkUri AS artworkUri,
            p.subsonicServerId AS subsonicServerId,
            p.subsonicPlaylistId AS subsonicPlaylistId,
            p.isSyncedToSubsonic AS isSyncedToSubsonic,
            p.updatedAtEpochMs AS updatedAtEpochMs,
            COUNT(t.id) AS trackCount,
            COALESCE(SUM(t.durationMs), 0) AS totalDurationMs,
            COALESCE(SUM(CASE WHEN t.id IS NOT NULL AND t.subsonicSongId IS NULL THEN 1 ELSE 0 END), 0) AS localOnlyTrackCount,
            (
                SELECT t2.artworkUri
                FROM playlist_tracks pt2
                INNER JOIN tracks t2 ON t2.id = pt2.trackId
                WHERE pt2.playlistId = p.id AND t2.artworkUri IS NOT NULL
                ORDER BY pt2.position ASC
                LIMIT 1
            ) AS firstTrackArtworkUri
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON pt.playlistId = p.id
        LEFT JOIN tracks t ON t.id = pt.trackId
        WHERE p.id = :playlistId
        GROUP BY p.id
        """,
    )
    fun observePlaylistWithCounts(playlistId: Long): Flow<PlaylistWithCounts?>

    @Query(
        """
        SELECT
            p.id AS id,
            p.name AS name,
            p.description AS description,
            p.artworkUri AS artworkUri,
            p.subsonicServerId AS subsonicServerId,
            p.subsonicPlaylistId AS subsonicPlaylistId,
            p.isSyncedToSubsonic AS isSyncedToSubsonic,
            p.updatedAtEpochMs AS updatedAtEpochMs,
            COUNT(t.id) AS trackCount,
            COALESCE(SUM(t.durationMs), 0) AS totalDurationMs,
            COALESCE(SUM(CASE WHEN t.id IS NOT NULL AND t.subsonicSongId IS NULL THEN 1 ELSE 0 END), 0) AS localOnlyTrackCount,
            (
                SELECT t2.artworkUri
                FROM playlist_tracks pt2
                INNER JOIN tracks t2 ON t2.id = pt2.trackId
                WHERE pt2.playlistId = p.id AND t2.artworkUri IS NOT NULL
                ORDER BY pt2.position ASC
                LIMIT 1
            ) AS firstTrackArtworkUri
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON pt.playlistId = p.id
        LEFT JOIN tracks t ON t.id = pt.trackId
        WHERE p.id = :playlistId
        GROUP BY p.id
        """,
    )
    suspend fun getPlaylistWithCounts(playlistId: Long): PlaylistWithCounts?

    @Query(
        """
        SELECT tracks.* FROM tracks
        INNER JOIN playlist_tracks ON tracks.id = playlist_tracks.trackId
        WHERE playlist_tracks.playlistId = :playlistId
          AND (
              (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
              OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
          )
        ORDER BY playlist_tracks.position ASC, playlist_tracks.id ASC
        """,
    )
    fun observePlaylistTracks(
        playlistId: Long,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT tracks.* FROM tracks
        INNER JOIN playlist_tracks ON tracks.id = playlist_tracks.trackId
        WHERE playlist_tracks.playlistId = :playlistId
          AND (
              :sourceMode = 'BOTH'
              OR (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL)
          )
        ORDER BY playlist_tracks.position ASC, playlist_tracks.id ASC
        """,
    )
    suspend fun getPlaylistTracks(
        playlistId: Long,
        sourceMode: String = "BOTH",
    ): List<TrackEntity>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC, id ASC")
    suspend fun getPlaylistTrackEntries(playlistId: Long): List<PlaylistTrackEntity>

    @Query("SELECT MAX(position) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: Long): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrack(entry: PlaylistTrackEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTracks(entries: List<PlaylistTrackEntity>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND position = :position")
    suspend fun deletePlaylistTrackAt(playlistId: Long, position: Int)

    @Query("UPDATE playlist_tracks SET position = position - 1 WHERE playlistId = :playlistId AND position > :removedPosition")
    suspend fun decrementPositionsAfter(playlistId: Long, removedPosition: Int)

    @Transaction
    suspend fun replacePlaylistTracks(
        playlistId: Long,
        trackIds: List<Long>,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    ) {
        clearPlaylistTracks(playlistId)
        if (trackIds.isNotEmpty()) {
            val entries = trackIds.mapIndexed { index, trackId ->
                PlaylistTrackEntity(
                    playlistId = playlistId,
                    trackId = trackId,
                    position = index,
                    addedAtEpochMs = updatedAtEpochMs,
                )
            }
            insertPlaylistTracks(entries)
        }
        touchUpdatedAt(playlistId, updatedAtEpochMs)
    }

    @Transaction
    suspend fun addTrackToPlaylist(
        playlistId: Long,
        trackId: Long,
        addedAtEpochMs: Long = System.currentTimeMillis(),
    ) {
        val nextPosition = (getMaxPosition(playlistId) ?: -1) + 1
        insertPlaylistTrack(
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackId = trackId,
                position = nextPosition,
                addedAtEpochMs = addedAtEpochMs,
            ),
        )
        touchUpdatedAt(playlistId, addedAtEpochMs)
    }

    @Transaction
    suspend fun addTracksToPlaylist(
        playlistId: Long,
        trackIds: List<Long>,
        addedAtEpochMs: Long = System.currentTimeMillis(),
    ) {
        if (trackIds.isEmpty()) return
        val startPosition = (getMaxPosition(playlistId) ?: -1) + 1
        val entries = trackIds.mapIndexed { offset, trackId ->
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackId = trackId,
                position = startPosition + offset,
                addedAtEpochMs = addedAtEpochMs,
            )
        }
        insertPlaylistTracks(entries)
        touchUpdatedAt(playlistId, addedAtEpochMs)
    }

    @Transaction
    suspend fun removeTrackAt(
        playlistId: Long,
        position: Int,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    ) {
        deletePlaylistTrackAt(playlistId, position)
        decrementPositionsAfter(playlistId, position)
        touchUpdatedAt(playlistId, updatedAtEpochMs)
    }

    @Query("SELECT DISTINCT playlistId FROM playlist_tracks WHERE trackId NOT IN (SELECT id FROM tracks)")
    suspend fun getPlaylistIdsWithOrphanedTracks(): List<Long>

    @Query("DELETE FROM playlist_tracks WHERE trackId NOT IN (SELECT id FROM tracks)")
    suspend fun deleteOrphanedPlaylistTrackRows()

    @Transaction
    suspend fun pruneOrphanedPlaylistTracks() {
        val affectedPlaylistIds = getPlaylistIdsWithOrphanedTracks()
        if (affectedPlaylistIds.isEmpty()) return
        deleteOrphanedPlaylistTrackRows()
        val now = System.currentTimeMillis()
        for (playlistId in affectedPlaylistIds) {
            val remainingTrackIds = getPlaylistTrackEntries(playlistId).map { it.trackId }
            replacePlaylistTracks(
                playlistId = playlistId,
                trackIds = remainingTrackIds,
                updatedAtEpochMs = now,
            )
        }
    }
}
