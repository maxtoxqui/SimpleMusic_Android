package com.simpleopen.music.data.repository

import android.content.Context
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.PendingStarDao
import com.simpleopen.music.data.local.db.dao.PlaylistDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.PendingStarEntity
import com.simpleopen.music.data.local.scanner.LocalLibraryScanner
import com.simpleopen.music.data.worker.StarSyncWorker
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.AlbumSortOrder
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.ArtistSortOrder
import com.simpleopen.music.domain.model.LibraryStats
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.SearchResults
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.model.TrackSortOrder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val playlistDao: PlaylistDao,
    private val pendingStarDao: PendingStarDao,
    private val localLibraryScanner: LocalLibraryScanner,
) {
    val scanProgress: StateFlow<ScanState> = localLibraryScanner.scanProgress

    fun tracks(
        sort: TrackSortOrder = TrackSortOrder.TITLE_ASC,
        offlineOnly: Boolean = false,
    ): Flow<List<Track>> {
        val source = when (sort) {
            TrackSortOrder.TITLE_ASC -> trackDao.observeAllByTitleAsc(offlineOnly)
            TrackSortOrder.TITLE_DESC -> trackDao.observeAllByTitleDesc(offlineOnly)
            TrackSortOrder.ARTIST_ASC -> trackDao.observeAllByArtistAsc(offlineOnly)
            TrackSortOrder.ALBUM_ASC -> trackDao.observeAllByAlbumAsc(offlineOnly)
            TrackSortOrder.YEAR_DESC -> trackDao.observeAllByYearDesc(offlineOnly)
            TrackSortOrder.DATE_ADDED_DESC -> trackDao.observeAllByDateAddedDesc(offlineOnly)
            TrackSortOrder.DURATION_DESC -> trackDao.observeAllByDurationDesc(offlineOnly)
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    fun albums(
        sort: AlbumSortOrder = AlbumSortOrder.TITLE_ASC,
        offlineOnly: Boolean = false,
    ): Flow<List<Album>> {
        val source = when (sort) {
            AlbumSortOrder.TITLE_ASC -> albumDao.observeAllByTitleAsc(offlineOnly)
            AlbumSortOrder.ARTIST_ASC -> albumDao.observeAllByArtistAsc(offlineOnly)
            AlbumSortOrder.YEAR_DESC -> albumDao.observeAllByYearDesc(offlineOnly)
            AlbumSortOrder.DATE_ADDED_DESC -> albumDao.observeAllByDateAddedDesc(offlineOnly)
            AlbumSortOrder.TRACK_COUNT_DESC -> albumDao.observeAllByTrackCountDesc(offlineOnly)
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    fun artists(
        sort: ArtistSortOrder = ArtistSortOrder.NAME_ASC,
        offlineOnly: Boolean = false,
    ): Flow<List<Artist>> {
        val source = when (sort) {
            ArtistSortOrder.NAME_ASC -> artistDao.observeAllByNameAsc(offlineOnly)
            ArtistSortOrder.ALBUM_COUNT_DESC -> artistDao.observeAllByAlbumCountDesc(offlineOnly)
            ArtistSortOrder.TRACK_COUNT_DESC -> artistDao.observeAllByTrackCountDesc(offlineOnly)
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    fun track(trackId: Long): Flow<Track?> =
        trackDao.observeById(trackId).map { it?.toDomain() }

    fun album(albumId: Long): Flow<Album?> =
        albumDao.observeById(albumId).map { it?.toDomain() }

    fun artist(artistId: Long): Flow<Artist?> =
        artistDao.observeById(artistId).map { it?.toDomain() }

    fun albumTracks(
        albumId: Long,
        offlineOnly: Boolean = false,
    ): Flow<List<Track>> =
        trackDao.observeByAlbum(albumId, offlineOnly).map { list -> list.map { it.toDomain() } }

    fun artistAlbums(
        artistId: Long,
        offlineOnly: Boolean = false,
    ): Flow<List<Album>> =
        albumDao.observeByArtist(artistId, offlineOnly).map { list -> list.map { it.toDomain() } }

    fun artistTracks(
        artistId: Long,
        offlineOnly: Boolean = false,
    ): Flow<List<Track>> =
        trackDao.observeByArtist(artistId, offlineOnly).map { list -> list.map { it.toDomain() } }

    fun favoriteTracks(offlineOnly: Boolean = false): Flow<List<Track>> =
        trackDao.observeFavorites(offlineOnly).map { list -> list.map { it.toDomain() } }

    fun search(
        query: String,
        offlineOnly: Boolean = false,
    ): Flow<SearchResults> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return flowOf(SearchResults())
        }
        return combine(
            trackDao.search(trimmed, offlineOnly).map { list -> list.map { it.toDomain() } },
            albumDao.search(trimmed, offlineOnly).map { list -> list.map { it.toDomain() } },
            artistDao.search(trimmed, offlineOnly).map { list -> list.map { it.toDomain() } },
            playlistDao.searchPlaylistsWithCounts(trimmed).map { list -> list.map { it.toDomain() } },
        ) { tracks, albums, artists, playlists ->
            SearchResults(
                tracks = tracks,
                albums = albums,
                artists = artists,
                playlists = playlists,
            )
        }
    }

    fun recentlyAddedTracks(
        limit: Int = 20,
        offlineOnly: Boolean = false,
    ): Flow<List<Track>> =
        trackDao.observeRecentlyAdded(limit, offlineOnly).map { list -> list.map { it.toDomain() } }

    fun recentlyAddedAlbums(
        limit: Int = 12,
        offlineOnly: Boolean = false,
    ): Flow<List<Album>> =
        albumDao.observeRecentlyAdded(limit, offlineOnly).map { list -> list.map { it.toDomain() } }

    fun libraryStats(offlineOnly: Boolean = false): Flow<LibraryStats> = combine(
        trackDao.observeTrackCount(offlineOnly),
        albumDao.observeAlbumCount(offlineOnly),
        artistDao.observeArtistCount(offlineOnly),
        trackDao.observeTotalDurationMs(offlineOnly),
    ) { trackCount, albumCount, artistCount, totalDurationMs ->
        LibraryStats(
            trackCount = trackCount,
            albumCount = albumCount,
            artistCount = artistCount,
            totalDurationMs = totalDurationMs,
        )
    }

    suspend fun toggleFavorite(trackId: Long) {
        val existing = trackDao.getById(trackId) ?: return
        setFavorite(trackId, !existing.isFavorite)
    }

    suspend fun setFavorite(trackId: Long, isFavorite: Boolean) {
        trackDao.setFavorite(trackId, isFavorite)
        val track = trackDao.getById(trackId) ?: return
        val serverId = track.subsonicServerId
        val songId = track.subsonicSongId?.takeIf { it.isNotBlank() }
        if (serverId != null && songId != null) {
            pendingStarDao.upsert(
                PendingStarEntity(
                    trackId = trackId,
                    serverId = serverId,
                    subsonicSongId = songId,
                    isStarred = isFavorite,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            runCatching { StarSyncWorker.enqueue(context) }
        }
    }

    suspend fun triggerLocalScan(): ScanState = localLibraryScanner.scan()
}
