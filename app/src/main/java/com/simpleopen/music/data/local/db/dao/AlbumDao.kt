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
        WHERE (:offlineOnly = 0 OR EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND tracks.localUri IS NOT NULL
        ))
        ORDER BY title COLLATE NOCASE ASC, id ASC
        """,
    )
    fun observeAllByTitleAsc(offlineOnly: Boolean = false): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE (:offlineOnly = 0 OR EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND tracks.localUri IS NOT NULL
        ))
        ORDER BY artistName COLLATE NOCASE ASC, title COLLATE NOCASE ASC
        """,
    )
    fun observeAllByArtistAsc(offlineOnly: Boolean = false): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE (:offlineOnly = 0 OR EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND tracks.localUri IS NOT NULL
        ))
        ORDER BY COALESCE(year, 0) DESC, title COLLATE NOCASE ASC
        """,
    )
    fun observeAllByYearDesc(offlineOnly: Boolean = false): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE (:offlineOnly = 0 OR EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND tracks.localUri IS NOT NULL
        ))
        ORDER BY dateAddedEpochMs DESC, title COLLATE NOCASE ASC
        """,
    )
    fun observeAllByDateAddedDesc(offlineOnly: Boolean = false): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE (:offlineOnly = 0 OR EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND tracks.localUri IS NOT NULL
        ))
        ORDER BY trackCount DESC, title COLLATE NOCASE ASC
        """,
    )
    fun observeAllByTrackCountDesc(offlineOnly: Boolean = false): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums WHERE id = :albumId")
    fun observeById(albumId: Long): Flow<AlbumEntity?>

    @Query(
        """
        SELECT * FROM albums
        WHERE artistId = :artistId
          AND (:offlineOnly = 0 OR EXISTS (
              SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND tracks.localUri IS NOT NULL
          ))
        ORDER BY COALESCE(year, 0) DESC, title COLLATE NOCASE ASC
        """,
    )
    fun observeByArtist(artistId: Long, offlineOnly: Boolean = false): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE (:offlineOnly = 0 OR EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND tracks.localUri IS NOT NULL
        ))
        ORDER BY dateAddedEpochMs DESC, id DESC LIMIT :limit
        """,
    )
    fun observeRecentlyAdded(limit: Int, offlineOnly: Boolean = false): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE (:offlineOnly = 0 OR EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND tracks.localUri IS NOT NULL
        ))
          AND (
              title LIKE '%' || :query || '%'
              OR artistName LIKE '%' || :query || '%'
          )
        ORDER BY title COLLATE NOCASE ASC
        """,
    )
    fun search(query: String, offlineOnly: Boolean = false): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM albums
        WHERE (:offlineOnly = 0 OR EXISTS (
            SELECT 1 FROM tracks WHERE tracks.albumId = albums.id AND tracks.localUri IS NOT NULL
        ))
        """,
    )
    fun observeAlbumCount(offlineOnly: Boolean = false): Flow<Int>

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
