package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.ArtistProfileCacheEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ArtistProfileCacheDao {
    @Query("SELECT * FROM artist_profile_cache WHERE artistId = :artistId LIMIT 1")
    suspend fun getByArtistId(artistId: Long): ArtistProfileCacheEntity?

    @Query("SELECT * FROM artist_profile_cache WHERE artistId = :artistId LIMIT 1")
    fun observeByArtistId(artistId: Long): Flow<ArtistProfileCacheEntity?>

    @Upsert
    suspend fun upsert(entity: ArtistProfileCacheEntity)

    @Query("DELETE FROM artist_profile_cache WHERE artistId = :artistId")
    suspend fun deleteByArtistId(artistId: Long)

    @Query("DELETE FROM artist_profile_cache WHERE fetchedAtEpochMs < :cutoffEpochMs")
    suspend fun deleteOlderThan(cutoffEpochMs: Long)

    @Query("DELETE FROM artist_profile_cache")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM artist_profile_cache")
    suspend fun count(): Int
}
