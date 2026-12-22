package com.simpleopen.music.data.repository

import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.scanner.LocalLibraryScanner
import com.simpleopen.music.domain.model.Album
import com.simpleopen.music.domain.model.AlbumSortOrder
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.ArtistSortOrder
import com.simpleopen.music.domain.model.LibraryStats
import com.simpleopen.music.domain.model.ScanState
import com.simpleopen.music.domain.model.SearchResults
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.model.TrackSortOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepository @Inject constructor(
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val localLibraryScanner: LocalLibraryScanner,
) {
    val scanProgress: StateFlow<ScanState> = localLibraryScanner.scanProgress

    fun tracks(sort: TrackSortOrder = TrackSortOrder.TITLE_ASC): Flow<List<Track>> {
        val source = when (sort) {
            TrackSortOrder.TITLE_ASC -> trackDao.observeAllByTitleAsc()
            TrackSortOrder.TITLE_DESC -> trackDao.observeAllByTitleDesc()
            TrackSortOrder.ARTIST_ASC -> trackDao.observeAllByArtistAsc()
            TrackSortOrder.ALBUM_ASC -> trackDao.observeAllByAlbumAsc()
            TrackSortOrder.YEAR_DESC -> trackDao.observeAllByYearDesc()
            TrackSortOrder.DATE_ADDED_DESC -> trackDao.observeAllByDateAddedDesc()
            TrackSortOrder.DURATION_DESC -> trackDao.observeAllByDurationDesc()
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    fun albums(sort: AlbumSortOrder = AlbumSortOrder.TITLE_ASC): Flow<List<Album>> {
        val source = when (sort) {
            AlbumSortOrder.TITLE_ASC -> albumDao.observeAllByTitleAsc()
            AlbumSortOrder.ARTIST_ASC -> albumDao.observeAllByArtistAsc()
            AlbumSortOrder.YEAR_DESC -> albumDao.observeAllByYearDesc()
            AlbumSortOrder.DATE_ADDED_DESC -> albumDao.observeAllByDateAddedDesc()
            AlbumSortOrder.TRACK_COUNT_DESC -> albumDao.observeAllByTrackCountDesc()
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    fun artists(sort: ArtistSortOrder = ArtistSortOrder.NAME_ASC): Flow<List<Artist>> {
        val source = when (sort) {
            ArtistSortOrder.NAME_ASC -> artistDao.observeAllByNameAsc()
            ArtistSortOrder.ALBUM_COUNT_DESC -> artistDao.observeAllByAlbumCountDesc()
            ArtistSortOrder.TRACK_COUNT_DESC -> artistDao.observeAllByTrackCountDesc()
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    fun track(trackId: Long): Flow<Track?> =
        trackDao.observeById(trackId).map { it?.toDomain() }

    fun album(albumId: Long): Flow<Album?> =
        albumDao.observeById(albumId).map { it?.toDomain() }

    fun artist(artistId: Long): Flow<Artist?> =
        artistDao.observeById(artistId).map { it?.toDomain() }

    fun albumTracks(albumId: Long): Flow<List<Track>> =
        trackDao.observeByAlbum(albumId).map { list -> list.map { it.toDomain() } }

    fun artistAlbums(artistId: Long): Flow<List<Album>> =
        albumDao.observeByArtist(artistId).map { list -> list.map { it.toDomain() } }

    fun artistTracks(artistId: Long): Flow<List<Track>> =
        trackDao.observeByArtist(artistId).map { list -> list.map { it.toDomain() } }

    fun favoriteTracks(): Flow<List<Track>> =
        trackDao.observeFavorites().map { list -> list.map { it.toDomain() } }

    fun search(query: String): Flow<SearchResults> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return flowOf(SearchResults())
        }
        return combine(
            trackDao.search(trimmed).map { list -> list.map { it.toDomain() } },
            albumDao.search(trimmed).map { list -> list.map { it.toDomain() } },
            artistDao.search(trimmed).map { list -> list.map { it.toDomain() } },
        ) { tracks, albums, artists ->
            SearchResults(
                tracks = tracks,
                albums = albums,
                artists = artists,
            )
        }
    }

    fun recentlyAddedTracks(limit: Int = 20): Flow<List<Track>> =
        trackDao.observeRecentlyAdded(limit).map { list -> list.map { it.toDomain() } }

    fun recentlyAddedAlbums(limit: Int = 12): Flow<List<Album>> =
        albumDao.observeRecentlyAdded(limit).map { list -> list.map { it.toDomain() } }

    fun libraryStats(): Flow<LibraryStats> = combine(
        trackDao.observeTrackCount(),
        albumDao.observeAlbumCount(),
        artistDao.observeArtistCount(),
        trackDao.observeTotalDurationMs(),
    ) { trackCount, albumCount, artistCount, totalDurationMs ->
        LibraryStats(
            trackCount = trackCount,
            albumCount = albumCount,
            artistCount = artistCount,
            totalDurationMs = totalDurationMs,
        )
    }

    suspend fun toggleFavorite(trackId: Long) {
        trackDao.toggleFavorite(trackId)
    }

    suspend fun setFavorite(trackId: Long, isFavorite: Boolean) {
        trackDao.setFavorite(trackId, isFavorite)
    }

    suspend fun triggerLocalScan(): ScanState = localLibraryScanner.scan()
}
