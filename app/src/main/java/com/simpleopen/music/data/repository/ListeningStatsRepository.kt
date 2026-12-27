package com.simpleopen.music.data.repository

import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.ListeningStatsSummary
import com.simpleopen.music.domain.model.StatsPeriod
import com.simpleopen.music.domain.model.TopAlbumStat
import com.simpleopen.music.domain.model.TopArtistStat
import com.simpleopen.music.domain.model.TopTrackStat
import com.simpleopen.music.domain.model.Track
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ListeningStatsRepository @Inject constructor(
    private val playEventDao: PlayEventDao,
    private val serverReachabilityMonitor: ServerReachabilityMonitor,
) {
    private val reachableSqlIdsFlow: Flow<List<Long>> =
        serverReachabilityMonitor.reachableServerIds
            .map(ServerReachabilityMonitor::toSqlArg)
            .distinctUntilChanged()

    fun observeStats(
        period: StatsPeriod,
        sourceMode: LibrarySourceMode,
        topLimit: Int = 10,
    ): Flow<ListeningStatsSummary> {
        val sinceMs = sinceEpochMsFor(period, System.currentTimeMillis())
        val mode = sourceMode.name
        return reachableSqlIdsFlow.flatMapLatest { reachableIds ->
            combine(
                playEventDao.observeListeningTotals(sinceMs, mode, reachableIds),
                playEventDao.observeTopTracks(sinceMs, mode, topLimit, reachableIds),
                playEventDao.observeTopArtists(sinceMs, mode, topLimit, reachableIds),
                playEventDao.observeTopAlbums(sinceMs, mode, topLimit, reachableIds),
            ) { totals, topTrackRows, topArtistRows, topAlbumRows ->
                ListeningStatsSummary(
                    period = period,
                    totalPlays = totals.playCount,
                    totalListeningMs = totals.totalDurationMs,
                    uniqueTracks = totals.uniqueTracks,
                    uniqueArtists = totals.uniqueArtists,
                    topTracks = topTrackRows.mapIndexed { idx, row ->
                        TopTrackStat(
                            rank = idx + 1,
                            track = row.track.toDomain(),
                            playCount = row.playCount,
                        )
                    },
                    topArtists = topArtistRows.mapIndexed { idx, row ->
                        TopArtistStat(
                            rank = idx + 1,
                            artist = row.artist.toDomain(),
                            playCount = row.playCount,
                            totalDurationMs = row.listenedDurationMs,
                        )
                    },
                    topAlbums = topAlbumRows.mapIndexed { idx, row ->
                        TopAlbumStat(
                            rank = idx + 1,
                            album = row.album.toDomain(),
                            playCount = row.playCount,
                            totalDurationMs = row.listenedDurationMs,
                        )
                    },
                )
            }
        }
    }

    fun observeRecentlyPlayed(
        sourceMode: LibrarySourceMode,
        limit: Int = 15,
    ): Flow<List<Track>> = reachableSqlIdsFlow.flatMapLatest { reachableIds ->
        playEventDao.observeRecentlyPlayedTracks(sourceMode.name, limit, reachableIds)
            .map { rows -> rows.map { it.toDomain() } }
    }

    companion object {
        private const val DAY_MS = 24L * 60L * 60L * 1000L

        fun sinceEpochMsFor(period: StatsPeriod, nowMs: Long): Long {
            val days = period.windowDays ?: return 0L
            return (nowMs - days * DAY_MS).coerceAtLeast(0L)
        }
    }
}
