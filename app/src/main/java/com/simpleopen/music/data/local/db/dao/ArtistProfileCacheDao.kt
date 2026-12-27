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

    @Query("SELECT * FROM artist_profile_cache WHERE normalizedArtistName = :normalizedName ORDER BY fetchedAtEpochMs DESC LIMIT 1")
    suspend fun getByNormalizedArtistName(normalizedName: String): ArtistProfileCacheEntity?

    @Query("SELECT * FROM artist_profile_cache WHERE artistId = :artistId LIMIT 1")
    fun observeByArtistId(artistId: Long): Flow<ArtistProfileCacheEntity?>

    @Upsert
    suspend fun upsert(entity: ArtistProfileCacheEntity)

    @Query("DELETE FROM artist_profile_cache WHERE artistId = :artistId")
    suspend fun deleteByArtistId(artistId: Long)

    @Query("DELETE FROM artist_profile_cache WHERE artistId IN (:artistIds)")
    suspend fun deleteByArtistIds(artistIds: List<Long>)

    @Query("SELECT artistId FROM artist_profile_cache ORDER BY fetchedAtEpochMs ASC LIMIT :limit")
    suspend fun getOldestArtistIds(limit: Int): List<Long>

    @Query(
        """
        SELECT COALESCE(SUM(
            LENGTH(COALESCE(biography, '')) +
            LENGTH(COALESCE(communityTracksJson, '')) +
            LENGTH(COALESCE(similarArtistsJson, '')) +
            LENGTH(COALESCE(heroImageUrl, '')) +
            LENGTH(COALESCE(bioUrl, '')) +
            LENGTH(normalizedArtistName) +
            128
        ), 0)
        FROM artist_profile_cache
        """,
    )
    suspend fun estimateSizeBytes(): Long

    @Query("DELETE FROM artist_profile_cache WHERE fetchedAtEpochMs < :cutoffEpochMs")
    suspend fun deleteOlderThan(cutoffEpochMs: Long)

    @Query("DELETE FROM artist_profile_cache")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM artist_profile_cache")
    suspend fun count(): Int
}
