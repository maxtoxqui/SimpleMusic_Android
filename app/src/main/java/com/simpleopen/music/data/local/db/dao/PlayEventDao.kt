package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import com.simpleopen.music.data.local.db.entity.PlayEventEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

data class TrackPlayCountRow(
    @Embedded val track: TrackEntity,
    val playCount: Int,
)

@Dao
interface PlayEventDao {
    @Insert
    suspend fun insert(event: PlayEventEntity): Long

    @Insert
    suspend fun insertAll(events: List<PlayEventEntity>)

    @Query(
        """
        SELECT tracks.*, COUNT(play_events.id) AS playCount
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        WHERE tracks.artistId = :artistId
          AND play_events.playedAtEpochMs >= :sinceEpochMs
          AND (:offlineOnly = 0 OR tracks.localUri IS NOT NULL)
        GROUP BY tracks.id
        ORDER BY playCount DESC, MAX(play_events.playedAtEpochMs) DESC, tracks.normalizedTitle ASC
        LIMIT :limit
        """,
    )
    fun observeArtistTopTracks(
        artistId: Long,
        sinceEpochMs: Long,
        offlineOnly: Boolean = false,
        limit: Int = 10,
    ): Flow<List<TrackPlayCountRow>>

    @Query(
        """
        SELECT tracks.*, COUNT(play_events.id) AS playCount
        FROM play_events
        INNER JOIN tracks ON tracks.id = play_events.trackId
        WHERE tracks.artistId = :artistId
          AND play_events.playedAtEpochMs >= :sinceEpochMs
          AND (:offlineOnly = 0 OR tracks.localUri IS NOT NULL)
        GROUP BY tracks.id
        ORDER BY playCount DESC, MAX(play_events.playedAtEpochMs) DESC, tracks.normalizedTitle ASC
        LIMIT :limit
        """,
    )
    suspend fun getArtistTopTracks(
        artistId: Long,
        sinceEpochMs: Long,
        offlineOnly: Boolean = false,
        limit: Int = 10,
    ): List<TrackPlayCountRow>

    @Query("SELECT COUNT(*) FROM play_events")
    suspend fun count(): Int

    @Query("DELETE FROM play_events")
    suspend fun deleteAll()
}
