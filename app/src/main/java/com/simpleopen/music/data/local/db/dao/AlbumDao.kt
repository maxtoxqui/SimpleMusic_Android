package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.AlbumEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AlbumDao {
    @Query(
        """
        SELECT * FROM albums
        WHERE EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        ORDER BY title COLLATE NOCASE ASC, id ASC
        """,
    )
    fun observeAllByTitleAsc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        ORDER BY artistName COLLATE NOCASE ASC, title COLLATE NOCASE ASC
        """,
    )
    fun observeAllByArtistAsc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        ORDER BY COALESCE(year, 0) DESC, title COLLATE NOCASE ASC
        """,
    )
    fun observeAllByYearDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        ORDER BY dateAddedEpochMs DESC, title COLLATE NOCASE ASC
        """,
    )
    fun observeAllByDateAddedDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        ORDER BY trackCount DESC, title COLLATE NOCASE ASC
        """,
    )
    fun observeAllByTrackCountDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums WHERE id = :albumId")
    fun observeById(albumId: Long): Flow<AlbumEntity?>

    @Query(
        """
        SELECT * FROM albums
        WHERE artistId = :artistId
          AND EXISTS (
              SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND (
                  (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                  OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                  OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
              )
          )
        ORDER BY COALESCE(year, 0) DESC, title COLLATE NOCASE ASC
        """,
    )
    fun observeByArtist(
        artistId: Long,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        ORDER BY dateAddedEpochMs DESC, id DESC LIMIT :limit
        """,
    )
    fun observeRecentlyAdded(
        limit: Int,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
          AND (
              title LIKE '%' || :query || '%'
              OR artistName LIKE '%' || :query || '%'
          )
        ORDER BY title COLLATE NOCASE ASC
        """,
    )
    fun search(
        query: String,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM albums
        WHERE EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        """,
    )
    fun observeAlbumCount(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<Int>

    @Upsert
    suspend fun upsertAll(albums: List<AlbumEntity>)

    @Query("DELETE FROM albums")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(albums: List<AlbumEntity>) {
        deleteAll()
        if (albums.isNotEmpty()) {
            upsertAll(albums)
        }
    }
}
