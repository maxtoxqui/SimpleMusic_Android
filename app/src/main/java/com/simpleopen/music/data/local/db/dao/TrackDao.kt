package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.domain.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY normalizedTitle ASC, id ASC")
    fun observeAllByTitleAsc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY normalizedTitle DESC, id ASC")
    fun observeAllByTitleDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY artistName COLLATE NOCASE ASC, albumTitle COLLATE NOCASE ASC, COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    fun observeAllByArtistAsc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY albumTitle COLLATE NOCASE ASC, COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    fun observeAllByAlbumAsc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY COALESCE(year, 0) DESC, albumTitle COLLATE NOCASE ASC, COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC")
    fun observeAllByYearDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY dateAddedEpochMs DESC, normalizedTitle ASC")
    fun observeAllByDateAddedDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY durationMs DESC, normalizedTitle ASC")
    fun observeAllByDurationDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE albumId = :albumId AND ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    fun observeByAlbum(
        albumId: Long,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE albumId = :albumId ORDER BY COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    suspend fun getByAlbum(albumId: Long): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE (artistId = :artistId OR albumId IN (SELECT id FROM albums WHERE artistId = :artistId)) AND ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY albumTitle COLLATE NOCASE ASC, COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    fun observeByArtist(
        artistId: Long,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1 AND ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY normalizedTitle ASC")
    fun observeFavorites(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1")
    suspend fun getFavorites(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY dateAddedEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecentlyAdded(
        limit: Int,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE (
            (:sourceMode = 'OFFLINE' AND localUri IS NOT NULL)
            OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))
            OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))
        )
          AND (
              title LIKE '%' || :query || '%'
              OR normalizedTitle LIKE '%' || :query || '%'
              OR artistName LIKE '%' || :query || '%'
              OR albumTitle LIKE '%' || :query || '%'
              OR COALESCE(albumArtist, '') LIKE '%' || :query || '%'
              OR COALESCE(genre, '') LIKE '%' || :query || '%'
          )
        ORDER BY normalizedTitle ASC
        """,
    )
    fun search(
        query: String,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    fun observeById(trackId: Long): Flow<TrackEntity?>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    suspend fun getById(trackId: Long): TrackEntity?

    @Query("SELECT * FROM tracks WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE subsonicSongId IS NULL")
    suspend fun getAllLocalTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)))))")
    suspend fun getTracks(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE (artistId = :artistId OR albumId IN (SELECT id FROM albums WHERE artistId = :artistId)) AND ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds))))) ORDER BY albumTitle COLLATE NOCASE ASC, COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    suspend fun getByArtist(
        artistId: Long,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE subsonicServerId = :serverId AND subsonicSongId IN (:songIds) AND ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)))))")
    suspend fun getBySubsonicIds(
        serverId: Long,
        songIds: List<String>,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): List<TrackEntity>

    @Query("SELECT COUNT(*) FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)))))")
    fun observeTrackCount(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<Int>

    @Query("SELECT COALESCE(SUM(durationMs), 0) FROM tracks WHERE ((:sourceMode = 'OFFLINE' AND localUri IS NOT NULL) OR (:sourceMode = 'ONLINE' AND subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)) OR (:sourceMode = 'BOTH' AND (localUri IS NOT NULL OR (subsonicSongId IS NOT NULL AND subsonicServerId IN (:reachableServerIds)))))")
    fun observeTotalDurationMs(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<Long>

    @Upsert
    suspend fun upsert(track: TrackEntity)

    @Upsert
    suspend fun upsertAll(tracks: List<TrackEntity>)

    @Query("UPDATE tracks SET isFavorite = :isFavorite WHERE id = :trackId")
    suspend fun setFavorite(trackId: Long, isFavorite: Boolean)

    @Query("UPDATE tracks SET isFavorite = NOT isFavorite WHERE id = :trackId")
    suspend fun toggleFavorite(trackId: Long)

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteById(trackId: Long)

    @Query("DELETE FROM tracks WHERE subsonicSongId IS NULL")
    suspend fun deleteAllLocalTracks()

    @Query("UPDATE tracks SET localUri = NULL, localPath = NULL WHERE id IN (:ids)")
    suspend fun clearLocalFileForTracks(ids: List<Long>)

    // --- M2 Subsonic & Offline Download Helpers ---

    @Query("SELECT * FROM tracks WHERE subsonicServerId = :serverId AND subsonicSongId = :songId LIMIT 1")
    suspend fun getBySubsonicId(serverId: Long, songId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE subsonicServerId = :serverId")
    suspend fun getAllByServer(serverId: Long): List<TrackEntity>

    @Query("DELETE FROM tracks WHERE subsonicServerId = :serverId AND localUri IS NULL")
    suspend fun deleteRemoteOnlyByServer(serverId: Long)

    @Query(
        """
        UPDATE tracks
        SET subsonicServerId = NULL,
            subsonicSongId = NULL
        WHERE subsonicServerId = :serverId AND localUri IS NOT NULL
        """,
    )
    suspend fun detachServerFromDownloadedTracks(serverId: Long)

    @Query("UPDATE tracks SET downloadStatus = :status WHERE id = :trackId")
    suspend fun updateDownloadStatus(trackId: Long, status: DownloadStatus)

    @Query(
        """
        UPDATE tracks
        SET localUri = :localUri,
            localPath = :localPath,
            downloadStatus = :status
        WHERE id = :trackId
        """,
    )
    suspend fun markDownloaded(
        trackId: Long,
        localUri: String,
        localPath: String?,
        status: DownloadStatus = DownloadStatus.DOWNLOADED,
    )

    @Query(
        """
        UPDATE tracks
        SET localUri = NULL,
            localPath = NULL,
            downloadStatus = 'NONE'
        WHERE id = :trackId
        """,
    )
    suspend fun clearDownload(trackId: Long)

    @Query("SELECT * FROM tracks WHERE downloadStatus = 'DOWNLOADED' ORDER BY dateAddedEpochMs DESC, normalizedTitle ASC")
    fun observeDownloadedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE downloadStatus = 'DOWNLOADED' ORDER BY dateAddedEpochMs DESC, normalizedTitle ASC")
    suspend fun getDownloadedTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE downloadStatus IN ('QUEUED', 'DOWNLOADING', 'FAILED') ORDER BY normalizedTitle ASC")
    fun observeActiveDownloads(): Flow<List<TrackEntity>>

    @Query("UPDATE tracks SET downloadStatus = 'NONE' WHERE downloadStatus IN ('QUEUED', 'DOWNLOADING', 'FAILED')")
    suspend fun resetNonDownloadedStatuses()
}
