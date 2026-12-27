package com.simpleopen.music.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.simpleopen.music.data.local.db.entity.ArtistEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ArtistDao {
    @Query(
        """
        SELECT * FROM artists
        WHERE EXISTS (
            SELECT 1 FROM tracks
            LEFT JOIN albums ON albums.id = tracks.albumId
            WHERE (tracks.artistId = artists.id OR albums.artistId = artists.id) AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        ORDER BY name COLLATE NOCASE ASC, id ASC
        """,
    )
    fun observeAllByNameAsc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<ArtistEntity>>

    @Query(
        """
        SELECT * FROM artists
        WHERE EXISTS (
            SELECT 1 FROM tracks
            LEFT JOIN albums ON albums.id = tracks.albumId
            WHERE (tracks.artistId = artists.id OR albums.artistId = artists.id) AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        ORDER BY albumCount DESC, name COLLATE NOCASE ASC
        """,
    )
    fun observeAllByAlbumCountDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<ArtistEntity>>

    @Query(
        """
        SELECT * FROM artists
        WHERE EXISTS (
            SELECT 1 FROM tracks
            LEFT JOIN albums ON albums.id = tracks.albumId
            WHERE (tracks.artistId = artists.id OR albums.artistId = artists.id) AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        ORDER BY trackCount DESC, name COLLATE NOCASE ASC
        """,
    )
    fun observeAllByTrackCountDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<ArtistEntity>>

    @Query(
        """
        SELECT * FROM artists
        WHERE EXISTS (
            SELECT 1 FROM albums
            INNER JOIN tracks ON tracks.albumId = albums.id
            WHERE albums.artistId = artists.id
              AND (
                  (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                  OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                  OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
              )
        )
        ORDER BY name COLLATE NOCASE ASC, id ASC
        """,
    )
    fun observeAlbumArtistsByNameAsc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<ArtistEntity>>

    @Query(
        """
        SELECT * FROM artists
        WHERE EXISTS (
            SELECT 1 FROM albums
            INNER JOIN tracks ON tracks.albumId = albums.id
            WHERE albums.artistId = artists.id
              AND (
                  (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                  OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                  OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
              )
        )
        ORDER BY albumCount DESC, name COLLATE NOCASE ASC
        """,
    )
    fun observeAlbumArtistsByAlbumCountDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<ArtistEntity>>

    @Query(
        """
        SELECT * FROM artists
        WHERE EXISTS (
            SELECT 1 FROM albums
            INNER JOIN tracks ON tracks.albumId = albums.id
            WHERE albums.artistId = artists.id
              AND (
                  (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                  OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                  OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
              )
        )
        ORDER BY trackCount DESC, name COLLATE NOCASE ASC
        """,
    )
    fun observeAlbumArtistsByTrackCountDesc(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<ArtistEntity>>

    @Query("SELECT * FROM artists WHERE id = :artistId")
    fun observeById(artistId: Long): Flow<ArtistEntity?>

    @Query("SELECT * FROM artists WHERE id = :artistId LIMIT 1")
    suspend fun getById(artistId: Long): ArtistEntity?

    @Query("SELECT * FROM artists ORDER BY name COLLATE NOCASE ASC, id ASC")
    suspend fun getAll(): List<ArtistEntity>

    @Query(
        """
        SELECT * FROM artists
        WHERE EXISTS (
            SELECT 1 FROM tracks
            LEFT JOIN albums ON albums.id = tracks.albumId
            WHERE (tracks.artistId = artists.id OR albums.artistId = artists.id) AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
          AND name LIKE '%' || :query || '%'
        ORDER BY name COLLATE NOCASE ASC
        """,
    )
    fun search(
        query: String,
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<List<ArtistEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM artists
        WHERE EXISTS (
            SELECT 1 FROM tracks
            LEFT JOIN albums ON albums.id = tracks.albumId
            WHERE (tracks.artistId = artists.id OR albums.artistId = artists.id) AND (
                (:sourceMode = 'OFFLINE' AND tracks.localUri IS NOT NULL)
                OR (:sourceMode = 'ONLINE' AND tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))
                OR (:sourceMode = 'BOTH' AND (tracks.localUri IS NOT NULL OR (tracks.subsonicSongId IS NOT NULL AND tracks.subsonicServerId IN (:reachableServerIds))))
            )
        )
        """,
    )
    fun observeArtistCount(
        sourceMode: String = "BOTH",
        reachableServerIds: List<Long> = listOf(-1L),
    ): Flow<Int>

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
