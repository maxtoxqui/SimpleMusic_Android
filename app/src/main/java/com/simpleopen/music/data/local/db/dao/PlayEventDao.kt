package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import com.simpleopen.music.data.local.db.entity.AlbumEntity
import com.simpleopen.music.data.local.db.entity.ArtistEntity
import com.simpleopen.music.data.local.db.entity.PlayEventEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

data class TrackPlayCountRow(
    @Embedded val track: TrackEntity,
    val playCount: Int,
)

data class ArtistPlayCountRow(
    @Embedded val artist: ArtistEntity,
    val playCount: Int,
    val listenedDurationMs: Long,
)

data class AlbumPlayCountRow(
    @Embedded val album: AlbumEntity,
    val playCount: Int,
    val listenedDurationMs: Long,
)

data class TrackPlaySummaryRow(
    val trackId: Long,
    val playCount: Int,
    val lastPlayedAtEpochMs: Long,
)

data class ListeningTotalsRow(
    val playCount: Int,
    val totalDurationMs: Long,
    val uniqueTracks: Int,
    val uniqueArtists: Int,
)

@Dao
interface PlayEventDao {
    @Insert
    suspend fun insert(event: PlayEventEntity): Long

    @Insert
    suspend fun insertAll(events: List<PlayEventEntity>)

    @Query("UPDATE play_events SET durationPlayedMs = :durationPlayedMs WHERE id = :id")
    suspend fun updateDurationPlayed(id: Long, durationPlayedMs: Long)

    @Query(
        """
        SELECT
            COUNT(play_events.id) AS playCount,
            COALESCE(SUM(play_events.durationPlayedMs), 0) AS totalDurationMs,
            COUNT(DISTINCT play_events.trackId) AS uniqueTracks,
            COUNT(DISTINCT play_events.artistId) AS uniqueArtists
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        WHERE play_events.playedAtEpochMs >= :sinceEpochMs
          AND (
              (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
              OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
          )
        """,
    )
    fun observeListeningTotals(
        sinceEpochMs: Long,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<ListeningTotalsRow>

    @Query(
        """
        SELECT tracks.*, COUNT(play_events.id) AS playCount
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        WHERE (tracks.artistId = :artistId OR tracks.albumId IN (SELECT id FROM albums WHERE artistId = :artistId))
          AND play_events.playedAtEpochMs >= :sinceEpochMs
          AND (
              (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
              OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
          )
        GROUP BY tracks.id
        ORDER BY playCount DESC, MAX(play_events.playedAtEpochMs) DESC, tracks.normalizedTitle ASC
        LIMIT :limit
        """,
    )
    fun observeArtistTopTracks(
        artistId: Long,
        sinceEpochMs: Long,
        sourceMode: String = "BOTH",
        limit: Int = 10,
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackPlayCountRow>>

    @Query(
        """
        SELECT tracks.*, COUNT(play_events.id) AS playCount
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        WHERE (tracks.artistId = :artistId OR tracks.albumId IN (SELECT id FROM albums WHERE artistId = :artistId))
          AND play_events.playedAtEpochMs >= :sinceEpochMs
          AND (
              (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
              OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
          )
        GROUP BY tracks.id
        ORDER BY playCount DESC, MAX(play_events.playedAtEpochMs) DESC, tracks.normalizedTitle ASC
        LIMIT :limit
        """,
    )
    suspend fun getArtistTopTracks(
        artistId: Long,
        sinceEpochMs: Long,
        sourceMode: String = "BOTH",
        limit: Int = 10,
        reachableServerIds: List<Long> = listOf(-1L),
    ): List<TrackPlayCountRow>

    @Query(
        """
        SELECT tracks.*, COUNT(play_events.id) AS playCount
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        WHERE play_events.playedAtEpochMs >= :sinceEpochMs
          AND (
              (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
              OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
          )
        GROUP BY tracks.id
        ORDER BY playCount DESC, MAX(play_events.playedAtEpochMs) DESC, tracks.normalizedTitle ASC
        LIMIT :limit
        """,
    )
    fun observeTopTracks(
        sinceEpochMs: Long,
        sourceMode: String = "BOTH",
        limit: Int = 25,
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackPlayCountRow>>

    @Query(
        """
        SELECT tracks.*, COUNT(play_events.id) AS playCount
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        WHERE play_events.playedAtEpochMs >= :sinceEpochMs
          AND (
              (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
              OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
          )
        GROUP BY tracks.id
        ORDER BY playCount DESC, MAX(play_events.playedAtEpochMs) DESC, tracks.normalizedTitle ASC
        LIMIT :limit
        """,
    )
    suspend fun getTopTracks(
        sinceEpochMs: Long,
        sourceMode: String = "BOTH",
        limit: Int = 25,
        reachableServerIds: List<Long> = listOf(-1L),
    ): List<TrackPlayCountRow>

    @Query(
        """
        SELECT
            artists.*,
            COUNT(play_events.id) AS playCount,
            COALESCE(SUM(play_events.durationPlayedMs), 0) AS listenedDurationMs
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        INNER JOIN artists ON artists.id = tracks.artistId
        WHERE play_events.playedAtEpochMs >= :sinceEpochMs
          AND (
              (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
              OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
          )
        GROUP BY artists.id
        ORDER BY playCount DESC, listenedDurationMs DESC, artists.name COLLATE NOCASE ASC
        LIMIT :limit
        """,
    )
    fun observeTopArtists(
        sinceEpochMs: Long,
        sourceMode: String = "BOTH",
        limit: Int = 10,
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<ArtistPlayCountRow>>

    @Query(
        """
        SELECT
            artists.*,
            COUNT(play_events.id) AS playCount,
            COALESCE(SUM(play_events.durationPlayedMs), 0) AS listenedDurationMs
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        INNER JOIN artists ON artists.id = tracks.artistId
        WHERE play_events.playedAtEpochMs >= :sinceEpochMs
          AND (
              (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
              OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
          )
        GROUP BY artists.id
        ORDER BY playCount DESC, listenedDurationMs DESC, artists.name COLLATE NOCASE ASC
        LIMIT :limit
        """,
    )
    suspend fun getTopArtists(
        sinceEpochMs: Long,
        sourceMode: String = "BOTH",
        limit: Int = 10,
        reachableServerIds: List<Long> = listOf(-1L),
    ): List<ArtistPlayCountRow>

    @Query(
        """
        SELECT
            albums.*,
            COUNT(play_events.id) AS playCount,
            COALESCE(SUM(play_events.durationPlayedMs), 0) AS listenedDurationMs
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        INNER JOIN albums ON albums.id = tracks.albumId
        WHERE play_events.playedAtEpochMs >= :sinceEpochMs
          AND (
              (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
              OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
              OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
          )
        GROUP BY albums.id
        ORDER BY playCount DESC, listenedDurationMs DESC, albums.title COLLATE NOCASE ASC
        LIMIT :limit
        """,
    )
    fun observeTopAlbums(
        sinceEpochMs: Long,
        sourceMode: String = "BOTH",
        limit: Int = 10,
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<AlbumPlayCountRow>>

    @Query(
        """
        SELECT tracks.*
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        WHERE (
            (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
            OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
            OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
        )
        GROUP BY tracks.id
        ORDER BY MAX(play_events.playedAtEpochMs) DESC
        LIMIT :limit
        """,
    )
    fun observeRecentlyPlayedTracks(
        sourceMode: String = "BOTH",
        limit: Int = 15,
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT
            trackId,
            COUNT(id) AS playCount,
            MAX(playedAtEpochMs) AS lastPlayedAtEpochMs
        FROM play_events
        GROUP BY trackId
        """,
    )
    suspend fun getAllTrackPlaySummaries(): List<TrackPlaySummaryRow>

    @Query("SELECT COUNT(*) FROM play_events")
    fun observePlayEventCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM play_events")
    suspend fun count(): Int

    @Query("SELECT * FROM play_events ORDER BY playedAtEpochMs ASC, id ASC")
    suspend fun getAll(): List<PlayEventEntity>

    @Query("DELETE FROM play_events")
    suspend fun deleteAll()
}
