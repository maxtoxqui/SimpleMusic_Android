package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.AlbumEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AlbumDao {
    @Query("SELECT * FROM albums ORDER BY title COLLATE NOCASE ASC, id ASC")
    fun observeAllByTitleAsc(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums ORDER BY artistName COLLATE NOCASE ASC, title COLLATE NOCASE ASC")
    fun observeAllByArtistAsc(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums ORDER BY COALESCE(year, 0) DESC, title COLLATE NOCASE ASC")
    fun observeAllByYearDesc(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums ORDER BY dateAddedEpochMs DESC, title COLLATE NOCASE ASC")
    fun observeAllByDateAddedDesc(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums ORDER BY trackCount DESC, title COLLATE NOCASE ASC")
    fun observeAllByTrackCountDesc(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums WHERE id = :albumId")
    fun observeById(albumId: Long): Flow<AlbumEntity?>

    @Query("SELECT * FROM albums WHERE artistId = :artistId ORDER BY COALESCE(year, 0) DESC, title COLLATE NOCASE ASC")
    fun observeByArtist(artistId: Long): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums ORDER BY dateAddedEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int): Flow<List<AlbumEntity>>

    @Query(
        """
        SELECT * FROM albums
        WHERE title LIKE '%' || :query || '%'
           OR artistName LIKE '%' || :query || '%'
        ORDER BY title COLLATE NOCASE ASC
        """,
    )
    fun search(query: String): Flow<List<AlbumEntity>>

    @Query("SELECT COUNT(*) FROM albums")
    fun observeAlbumCount(): Flow<Int>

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
