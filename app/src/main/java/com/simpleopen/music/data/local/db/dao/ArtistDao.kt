package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.ArtistEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ArtistDao {
    @Query("SELECT * FROM artists ORDER BY name COLLATE NOCASE ASC, id ASC")
    fun observeAllByNameAsc(): Flow<List<ArtistEntity>>

    @Query("SELECT * FROM artists ORDER BY albumCount DESC, name COLLATE NOCASE ASC")
    fun observeAllByAlbumCountDesc(): Flow<List<ArtistEntity>>

    @Query("SELECT * FROM artists ORDER BY trackCount DESC, name COLLATE NOCASE ASC")
    fun observeAllByTrackCountDesc(): Flow<List<ArtistEntity>>

    @Query("SELECT * FROM artists WHERE id = :artistId")
    fun observeById(artistId: Long): Flow<ArtistEntity?>

    @Query("SELECT * FROM artists WHERE name LIKE '%' || :query || '%' ORDER BY name COLLATE NOCASE ASC")
    fun search(query: String): Flow<List<ArtistEntity>>

    @Query("SELECT COUNT(*) FROM artists")
    fun observeArtistCount(): Flow<Int>

    @Upsert
    suspend fun upsertAll(artists: List<ArtistEntity>)

    @Query("DELETE FROM artists")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(artists: List<ArtistEntity>) {
        deleteAll()
        if (artists.isNotEmpty()) {
            upsertAll(artists)
        }
    }
}
