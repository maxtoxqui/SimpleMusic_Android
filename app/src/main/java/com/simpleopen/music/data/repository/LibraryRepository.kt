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
import com.simpleopen.music.domain.model.LibrarySourceMode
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
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Track>> {
        val mode = sourceMode.name
        val source = when (sort) {
            TrackSortOrder.TITLE_ASC -> trackDao.observeAllByTitleAsc(mode)
            TrackSortOrder.TITLE_DESC -> trackDao.observeAllByTitleDesc(mode)
            TrackSortOrder.ARTIST_ASC -> trackDao.observeAllByArtistAsc(mode)
            TrackSortOrder.ALBUM_ASC -> trackDao.observeAllByAlbumAsc(mode)
            TrackSortOrder.YEAR_DESC -> trackDao.observeAllByYearDesc(mode)
            TrackSortOrder.DATE_ADDED_DESC -> trackDao.observeAllByDateAddedDesc(mode)
            TrackSortOrder.DURATION_DESC -> trackDao.observeAllByDurationDesc(mode)
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    fun albums(
        sort: AlbumSortOrder = AlbumSortOrder.TITLE_ASC,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Album>> {
        val mode = sourceMode.name
        val source = when (sort) {
            AlbumSortOrder.TITLE_ASC -> albumDao.observeAllByTitleAsc(mode)
            AlbumSortOrder.ARTIST_ASC -> albumDao.observeAllByArtistAsc(mode)
            AlbumSortOrder.YEAR_DESC -> albumDao.observeAllByYearDesc(mode)
            AlbumSortOrder.DATE_ADDED_DESC -> albumDao.observeAllByDateAddedDesc(mode)
            AlbumSortOrder.TRACK_COUNT_DESC -> albumDao.observeAllByTrackCountDesc(mode)
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    fun artists(
        sort: ArtistSortOrder = ArtistSortOrder.NAME_ASC,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Artist>> {
        val mode = sourceMode.name
        val source = when (sort) {
            ArtistSortOrder.NAME_ASC -> artistDao.observeAllByNameAsc(mode)
            ArtistSortOrder.ALBUM_COUNT_DESC -> artistDao.observeAllByAlbumCountDesc(mode)
            ArtistSortOrder.TRACK_COUNT_DESC -> artistDao.observeAllByTrackCountDesc(mode)
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    fun albumArtists(
        sort: ArtistSortOrder = ArtistSortOrder.NAME_ASC,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Artist>> {
        val mode = sourceMode.name
        val source = when (sort) {
            ArtistSortOrder.NAME_ASC -> artistDao.observeAlbumArtistsByNameAsc(mode)
            ArtistSortOrder.ALBUM_COUNT_DESC -> artistDao.observeAlbumArtistsByAlbumCountDesc(mode)
            ArtistSortOrder.TRACK_COUNT_DESC -> artistDao.observeAlbumArtistsByTrackCountDesc(mode)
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
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Track>> =
        trackDao.observeByAlbum(albumId, sourceMode.name).map { list -> list.map { it.toDomain() } }

    fun artistAlbums(
        artistId: Long,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Album>> =
        albumDao.observeByArtist(artistId, sourceMode.name).map { list -> list.map { it.toDomain() } }

    fun artistTracks(
        artistId: Long,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Track>> =
        trackDao.observeByArtist(artistId, sourceMode.name).map { list -> list.map { it.toDomain() } }

    fun favoriteTracks(sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH): Flow<List<Track>> =
        trackDao.observeFavorites(sourceMode.name).map { list -> list.map { it.toDomain() } }

    fun search(
        query: String,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<SearchResults> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return flowOf(SearchResults())
        }
        val mode = sourceMode.name
        return combine(
            trackDao.search(trimmed, mode).map { list -> list.map { it.toDomain() } },
            albumDao.search(trimmed, mode).map { list -> list.map { it.toDomain() } },
            artistDao.search(trimmed, mode).map { list -> list.map { it.toDomain() } },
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
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Track>> =
        trackDao.observeRecentlyAdded(limit, sourceMode.name).map { list -> list.map { it.toDomain() } }

    fun recentlyAddedAlbums(
        limit: Int = 12,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Album>> =
        albumDao.observeRecentlyAdded(limit, sourceMode.name).map { list -> list.map { it.toDomain() } }

    fun libraryStats(sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH): Flow<LibraryStats> {
        val mode = sourceMode.name
        return combine(
            trackDao.observeTrackCount(mode),
            albumDao.observeAlbumCount(mode),
            artistDao.observeArtistCount(mode),
            trackDao.observeTotalDurationMs(mode),
        ) { trackCount, albumCount, artistCount, totalDurationMs ->
            LibraryStats(
                trackCount = trackCount,
                albumCount = albumCount,
                artistCount = artistCount,
                totalDurationMs = totalDurationMs,
            )
        }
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
