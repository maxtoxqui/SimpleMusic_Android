package com.simpleopen.music.data.repository

import android.content.Context
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.PendingStarDao
import com.simpleopen.music.data.local.db.dao.PlaylistDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.PendingStarEntity
import com.simpleopen.music.data.local.scanner.LocalLibraryScanner
import com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor
import com.simpleopen.music.data.worker.StarSyncWorker
import com.simpleopen.music.di.IoDispatcher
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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class LibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val playlistDao: PlaylistDao,
    private val pendingStarDao: PendingStarDao,
    private val localLibraryScanner: LocalLibraryScanner,
    private val serverReachabilityMonitor: ServerReachabilityMonitor,
    @IoDispatcher ioDispatcher: CoroutineDispatcher,
) {
    private val appScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    val scanProgress: StateFlow<ScanState> = localLibraryScanner.scanProgress

    private val reachableSqlIdsFlow: Flow<List<Long>> =
        serverReachabilityMonitor.reachableServerIds
            .map(ServerReachabilityMonitor::toSqlArg)
            .distinctUntilChanged()

    fun tracks(
        sort: TrackSortOrder = TrackSortOrder.TITLE_ASC,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Track>> {
        val mode = sourceMode.name
        return reachableSqlIdsFlow.flatMapLatest { reachableIds ->
            val source = when (sort) {
                TrackSortOrder.TITLE_ASC -> trackDao.observeAllByTitleAsc(mode, reachableIds)
                TrackSortOrder.TITLE_DESC -> trackDao.observeAllByTitleDesc(mode, reachableIds)
                TrackSortOrder.ARTIST_ASC -> trackDao.observeAllByArtistAsc(mode, reachableIds)
                TrackSortOrder.ALBUM_ASC -> trackDao.observeAllByAlbumAsc(mode, reachableIds)
                TrackSortOrder.YEAR_DESC -> trackDao.observeAllByYearDesc(mode, reachableIds)
                TrackSortOrder.DATE_ADDED_DESC -> trackDao.observeAllByDateAddedDesc(mode, reachableIds)
                TrackSortOrder.DURATION_DESC -> trackDao.observeAllByDurationDesc(mode, reachableIds)
            }
            source.map { list -> list.map { it.toDomain() } }
        }
    }

    fun albums(
        sort: AlbumSortOrder = AlbumSortOrder.TITLE_ASC,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Album>> {
        val mode = sourceMode.name
        return reachableSqlIdsFlow.flatMapLatest { reachableIds ->
            val source = when (sort) {
                AlbumSortOrder.TITLE_ASC -> albumDao.observeAllByTitleAsc(mode, reachableIds)
                AlbumSortOrder.ARTIST_ASC -> albumDao.observeAllByArtistAsc(mode, reachableIds)
                AlbumSortOrder.YEAR_DESC -> albumDao.observeAllByYearDesc(mode, reachableIds)
                AlbumSortOrder.DATE_ADDED_DESC -> albumDao.observeAllByDateAddedDesc(mode, reachableIds)
                AlbumSortOrder.TRACK_COUNT_DESC -> albumDao.observeAllByTrackCountDesc(mode, reachableIds)
            }
            source.map { list -> list.map { it.toDomain() } }
        }
    }

    fun artists(
        sort: ArtistSortOrder = ArtistSortOrder.NAME_ASC,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Artist>> {
        val mode = sourceMode.name
        return reachableSqlIdsFlow.flatMapLatest { reachableIds ->
            val source = when (sort) {
                ArtistSortOrder.NAME_ASC -> artistDao.observeAllByNameAsc(mode, reachableIds)
                ArtistSortOrder.ALBUM_COUNT_DESC -> artistDao.observeAllByAlbumCountDesc(mode, reachableIds)
                ArtistSortOrder.TRACK_COUNT_DESC -> artistDao.observeAllByTrackCountDesc(mode, reachableIds)
            }
            source.map { list -> list.map { it.toDomain() } }
        }
    }

    fun albumArtists(
        sort: ArtistSortOrder = ArtistSortOrder.NAME_ASC,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Artist>> {
        val mode = sourceMode.name
        return reachableSqlIdsFlow.flatMapLatest { reachableIds ->
            val source = when (sort) {
                ArtistSortOrder.NAME_ASC -> artistDao.observeAlbumArtistsByNameAsc(mode, reachableIds)
                ArtistSortOrder.ALBUM_COUNT_DESC -> artistDao.observeAlbumArtistsByAlbumCountDesc(mode, reachableIds)
                ArtistSortOrder.TRACK_COUNT_DESC -> artistDao.observeAlbumArtistsByTrackCountDesc(mode, reachableIds)
            }
            source.map { list -> list.map { it.toDomain() } }
        }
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
    ): Flow<List<Track>> = reachableSqlIdsFlow.flatMapLatest { reachableIds ->
        trackDao.observeByAlbum(albumId, sourceMode.name, reachableIds)
            .map { list -> list.map { it.toDomain() } }
    }

    fun artistAlbums(
        artistId: Long,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Album>> = reachableSqlIdsFlow.flatMapLatest { reachableIds ->
        albumDao.observeByArtist(artistId, sourceMode.name, reachableIds)
            .map { list -> list.map { it.toDomain() } }
    }

    fun artistTracks(
        artistId: Long,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Track>> = reachableSqlIdsFlow.flatMapLatest { reachableIds ->
        trackDao.observeByArtist(artistId, sourceMode.name, reachableIds)
            .map { list -> list.map { it.toDomain() } }
    }

    fun favoriteTracks(sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH): Flow<List<Track>> =
        reachableSqlIdsFlow.flatMapLatest { reachableIds ->
            trackDao.observeFavorites(sourceMode.name, reachableIds)
                .map { list -> list.map { it.toDomain() } }
        }

    fun search(
        query: String,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<SearchResults> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return flowOf(SearchResults())
        }
        val mode = sourceMode.name
        return reachableSqlIdsFlow.flatMapLatest { reachableIds ->
            combine(
                trackDao.search(trimmed, mode, reachableIds).map { list -> list.map { it.toDomain() } },
                albumDao.search(trimmed, mode, reachableIds).map { list -> list.map { it.toDomain() } },
                artistDao.search(trimmed, mode, reachableIds).map { list -> list.map { it.toDomain() } },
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
    }

    fun recentlyAddedTracks(
        limit: Int = 20,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Track>> = reachableSqlIdsFlow.flatMapLatest { reachableIds ->
        trackDao.observeRecentlyAdded(limit, sourceMode.name, reachableIds)
            .map { list -> list.map { it.toDomain() } }
    }

    fun recentlyAddedAlbums(
        limit: Int = 12,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Album>> = reachableSqlIdsFlow.flatMapLatest { reachableIds ->
        albumDao.observeRecentlyAdded(limit, sourceMode.name, reachableIds)
            .map { list -> list.map { it.toDomain() } }
    }

    fun libraryStats(sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH): Flow<LibraryStats> {
        val mode = sourceMode.name
        return reachableSqlIdsFlow.flatMapLatest { reachableIds ->
            combine(
                trackDao.observeTrackCount(mode, reachableIds),
                albumDao.observeAlbumCount(mode, reachableIds),
                artistDao.observeArtistCount(mode, reachableIds),
                trackDao.observeTotalDurationMs(mode, reachableIds),
            ) { trackCount, albumCount, artistCount, totalDurationMs ->
                LibraryStats(
                    trackCount = trackCount,
                    albumCount = albumCount,
                    artistCount = artistCount,
                    totalDurationMs = totalDurationMs,
                )
            }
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

    suspend fun triggerLocalScan(): ScanState {
        serverReachabilityMonitor.refreshReachabilityAsync(force = true)
        return localLibraryScanner.scan()
    }

    /**
     * Launches a local library scan on the application-scoped coroutine so that navigating
     * away from Settings (cancelling a ViewModel scope) does not abort the scan mid-flight.
     */
    fun triggerLocalScanAsync() {
        appScope.launch {
            triggerLocalScan()
        }
    }
}
