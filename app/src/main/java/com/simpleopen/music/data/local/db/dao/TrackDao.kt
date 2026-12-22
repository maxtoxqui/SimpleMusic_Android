package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY normalizedTitle ASC, id ASC")
    fun observeAllByTitleAsc(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY normalizedTitle DESC, id ASC")
    fun observeAllByTitleDesc(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY artistName COLLATE NOCASE ASC, albumTitle COLLATE NOCASE ASC, COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    fun observeAllByArtistAsc(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY albumTitle COLLATE NOCASE ASC, COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    fun observeAllByAlbumAsc(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY COALESCE(year, 0) DESC, albumTitle COLLATE NOCASE ASC, COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC")
    fun observeAllByYearDesc(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY dateAddedEpochMs DESC, normalizedTitle ASC")
    fun observeAllByDateAddedDesc(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY durationMs DESC, normalizedTitle ASC")
    fun observeAllByDurationDesc(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE albumId = :albumId ORDER BY COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    fun observeByAlbum(albumId: Long): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE artistId = :artistId ORDER BY albumTitle COLLATE NOCASE ASC, COALESCE(discNumber, 1) ASC, COALESCE(trackNumber, 0) ASC, normalizedTitle ASC")
    fun observeByArtist(artistId: Long): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1 ORDER BY normalizedTitle ASC")
    fun observeFavorites(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY dateAddedEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE title LIKE '%' || :query || '%'
           OR normalizedTitle LIKE '%' || :query || '%'
           OR artistName LIKE '%' || :query || '%'
           OR albumTitle LIKE '%' || :query || '%'
           OR COALESCE(albumArtist, '') LIKE '%' || :query || '%'
           OR COALESCE(genre, '') LIKE '%' || :query || '%'
        ORDER BY normalizedTitle ASC
        """,
    )
    fun search(query: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    fun observeById(trackId: Long): Flow<TrackEntity?>

    @Query("SELECT * FROM tracks WHERE id = :trackId")
    suspend fun getById(trackId: Long): TrackEntity?

    @Query("SELECT * FROM tracks WHERE subsonicSongId IS NULL")
    suspend fun getAllLocalTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracks(): List<TrackEntity>

    @Query("SELECT COUNT(*) FROM tracks")
    fun observeTrackCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(durationMs), 0) FROM tracks")
    fun observeTotalDurationMs(): Flow<Long>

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
}
