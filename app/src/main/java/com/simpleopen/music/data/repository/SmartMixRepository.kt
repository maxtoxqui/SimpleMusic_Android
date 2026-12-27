package com.simpleopen.music.data.repository

import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.ArtistProfileCacheDao
import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.di.IoDispatcher
import com.simpleopen.music.domain.artist.FuzzyTrackMatcher
import com.simpleopen.music.domain.mix.SmartMixGenerator
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.QuickExploreData
import com.simpleopen.music.domain.model.SimilarArtistInfo
import com.simpleopen.music.domain.model.SmartMix
import com.simpleopen.music.domain.model.SmartMixType
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.model.TrackPlayHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

@Singleton
class SmartMixRepository @Inject constructor(
    private val trackDao: TrackDao,
    private val artistDao: ArtistDao,
    private val playEventDao: PlayEventDao,
    private val artistProfileCacheDao: ArtistProfileCacheDao,
    private val serverDao: ServerDao,
    private val subsonicApiClient: SubsonicApiClient,
    private val serverReachabilityMonitor: ServerReachabilityMonitor,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    private fun currentReachableSqlIds(): List<Long> =
        ServerReachabilityMonitor.toSqlArg(serverReachabilityMonitor.reachableServerIds.value)

    suspend fun buildHomeMixes(
        sourceMode: LibrarySourceMode,
        seed: Long = defaultDailySeed(),
    ): List<SmartMix> = withContext(ioDispatcher) {
        val mode = sourceMode.name
        val reachableIds = currentReachableSqlIds()
        val allTracks = trackDao.getTracks(mode, reachableIds).map { it.toDomain() }
        if (allTracks.isEmpty()) return@withContext emptyList()

        val nowMs = System.currentTimeMillis()
        val playHistory = loadPlayHistoryMap()
        val mixes = mutableListOf<SmartMix>()

        // 1. Weekly Top Mix
        val weeklyTop = playEventDao.getTopTracks(
            sinceEpochMs = (nowMs - 7L * SmartMixGenerator.DAY_MS).coerceAtLeast(0L),
            sourceMode = mode,
            limit = 40,
            reachableServerIds = reachableIds,
        ).map { it.track.toDomain() }
        val weeklyMixTracks = SmartMixGenerator.generateWeeklyTopMix(weeklyTop)
        if (weeklyMixTracks.isNotEmpty()) {
            mixes += buildMix(WEEKLY_TOP_ID, SmartMixType.WEEKLY_TOP, weeklyMixTracks)
        }

        // 2. Monthly Top Mix
        val monthlyTop = playEventDao.getTopTracks(
            sinceEpochMs = (nowMs - 30L * SmartMixGenerator.DAY_MS).coerceAtLeast(0L),
            sourceMode = mode,
            limit = 40,
            reachableServerIds = reachableIds,
        ).map { it.track.toDomain() }
        val monthlyMixTracks = SmartMixGenerator.generateMonthlyTopMix(monthlyTop)
        if (monthlyMixTracks.isNotEmpty()) {
            mixes += buildMix(MONTHLY_TOP_ID, SmartMixType.MONTHLY_TOP, monthlyMixTracks)
        }

        // 3. Unplayed / Deep Cuts
        val unplayedTracks = SmartMixGenerator.generateUnplayedDeepCuts(
            allTracks = allTracks,
            playHistory = playHistory,
            random = Random(mixSeed(seed, UNPLAYED_ID)),
        )
        if (unplayedTracks.isNotEmpty()) {
            mixes += buildMix(UNPLAYED_ID, SmartMixType.UNPLAYED_DEEP_CUTS, unplayedTracks)
        }

        // 4. Forgotten Gems
        val forgottenTracks = SmartMixGenerator.generateForgottenGems(
            allTracks = allTracks,
            playHistory = playHistory,
            nowMs = nowMs,
        )
        if (forgottenTracks.isNotEmpty()) {
            mixes += buildMix(FORGOTTEN_GEMS_ID, SmartMixType.FORGOTTEN_GEMS, forgottenTracks)
        }

        // 5. Offline-Only Mix
        val offlineTracks = SmartMixGenerator.generateOfflineOnlyMix(
            allTracks = allTracks,
            playHistory = playHistory,
            random = Random(mixSeed(seed, OFFLINE_ONLY_ID)),
        )
        if (offlineTracks.isNotEmpty()) {
            mixes += buildMix(OFFLINE_ONLY_ID, SmartMixType.OFFLINE_ONLY, offlineTracks)
        }

        // 6. Top Genre Mixes (up to 3)
        val topGenres = SmartMixGenerator.discoverTopGenres(allTracks, minTracks = 3, maxGenres = 3)
        topGenres.forEach { (genre, _) ->
            val genreId = genreMixId(genre)
            val genreTracks = SmartMixGenerator.generateGenreMix(
                allTracks = allTracks,
                genre = genre,
                playHistory = playHistory,
                random = Random(mixSeed(seed, genreId)),
            )
            if (genreTracks.isNotEmpty()) {
                mixes += buildMix(
                    id = genreId,
                    type = SmartMixType.GENRE_MIX,
                    tracks = genreTracks,
                    seedGenre = genre,
                )
            }
        }

        // 7. Top Decade Mixes (up to 2)
        val topDecades = SmartMixGenerator.discoverTopDecades(allTracks, minTracks = 3, maxDecades = 2)
        topDecades.forEach { (decade, _) ->
            val decadeId = decadeMixId(decade)
            val decadeTracks = SmartMixGenerator.generateDecadeMix(
                allTracks = allTracks,
                decadeStartYear = decade,
                playHistory = playHistory,
                random = Random(mixSeed(seed, decadeId)),
            )
            if (decadeTracks.isNotEmpty()) {
                mixes += buildMix(
                    id = decadeId,
                    type = SmartMixType.DECADE_MIX,
                    tracks = decadeTracks,
                    seedDecade = decade,
                )
            }
        }

        // 8. Artist Radio Mixes (up to 2 seeded by top played or largest catalog artists)
        val topPlayedArtists = playEventDao.getTopArtists(
            sinceEpochMs = (nowMs - 30L * SmartMixGenerator.DAY_MS).coerceAtLeast(0L),
            sourceMode = mode,
            limit = 2,
            reachableServerIds = reachableIds,
        ).map { it.artist.toDomain() }

        val seedArtists = if (topPlayedArtists.isNotEmpty()) {
            topPlayedArtists
        } else {
            allTracks
                .groupBy { it.artistId }
                .entries
                .sortedByDescending { it.value.size }
                .take(2)
                .mapNotNull { artistDao.getById(it.key)?.toDomain() }
        }

        seedArtists.forEach { artist ->
            val radioId = artistRadioMixId(artist.id)
            val radioTracks = SmartMixGenerator.generateArtistRadio(
                seedArtistId = artist.id,
                allTracks = allTracks,
                similarArtistIds = loadCachedSimilarArtistIds(artist.id, sourceMode, reachableIds),
                random = Random(mixSeed(seed, radioId)),
            )
            if (radioTracks.isNotEmpty()) {
                mixes += buildMix(
                    id = radioId,
                    type = SmartMixType.ARTIST_RADIO,
                    tracks = radioTracks,
                    seedArtistId = artist.id,
                    seedArtistName = artist.name,
                )
            }
        }

        mixes
    }

    suspend fun generateMixById(
        mixId: String,
        sourceMode: LibrarySourceMode,
        seed: Long = defaultDailySeed(),
    ): SmartMix? = withContext(ioDispatcher) {
        val mode = sourceMode.name
        val reachableIds = currentReachableSqlIds()
        val allTracks = trackDao.getTracks(mode, reachableIds).map { it.toDomain() }
        if (allTracks.isEmpty()) return@withContext null
        val nowMs = System.currentTimeMillis()
        val playHistory = loadPlayHistoryMap()

        when {
            mixId == WEEKLY_TOP_ID -> {
                val top = playEventDao.getTopTracks(
                    sinceEpochMs = (nowMs - 7L * SmartMixGenerator.DAY_MS).coerceAtLeast(0L),
                    sourceMode = mode,
                    limit = 50,
                    reachableServerIds = reachableIds,
                ).map { it.track.toDomain() }
                buildMix(WEEKLY_TOP_ID, SmartMixType.WEEKLY_TOP, SmartMixGenerator.generateWeeklyTopMix(top))
            }

            mixId == MONTHLY_TOP_ID -> {
                val top = playEventDao.getTopTracks(
                    sinceEpochMs = (nowMs - 30L * SmartMixGenerator.DAY_MS).coerceAtLeast(0L),
                    sourceMode = mode,
                    limit = 50,
                    reachableServerIds = reachableIds,
                ).map { it.track.toDomain() }
                buildMix(MONTHLY_TOP_ID, SmartMixType.MONTHLY_TOP, SmartMixGenerator.generateMonthlyTopMix(top))
            }

            mixId == UNPLAYED_ID -> {
                val tracks = SmartMixGenerator.generateUnplayedDeepCuts(
                    allTracks = allTracks,
                    playHistory = playHistory,
                    random = Random(mixSeed(seed, UNPLAYED_ID)),
                )
                buildMix(UNPLAYED_ID, SmartMixType.UNPLAYED_DEEP_CUTS, tracks)
            }

            mixId == FORGOTTEN_GEMS_ID -> {
                val tracks = SmartMixGenerator.generateForgottenGems(
                    allTracks = allTracks,
                    playHistory = playHistory,
                    nowMs = nowMs,
                )
                buildMix(FORGOTTEN_GEMS_ID, SmartMixType.FORGOTTEN_GEMS, tracks)
            }

            mixId == OFFLINE_ONLY_ID -> {
                val tracks = SmartMixGenerator.generateOfflineOnlyMix(
                    allTracks = allTracks,
                    playHistory = playHistory,
                    random = Random(mixSeed(seed, OFFLINE_ONLY_ID)),
                )
                buildMix(OFFLINE_ONLY_ID, SmartMixType.OFFLINE_ONLY, tracks)
            }

            mixId.startsWith(GENRE_PREFIX) -> {
                val genre = decodeGenreFromMixId(mixId) ?: return@withContext null
                val tracks = SmartMixGenerator.generateGenreMix(
                    allTracks = allTracks,
                    genre = genre,
                    playHistory = playHistory,
                    random = Random(mixSeed(seed, mixId)),
                )
                buildMix(mixId, SmartMixType.GENRE_MIX, tracks, seedGenre = genre)
            }

            mixId.startsWith(DECADE_PREFIX) -> {
                val decade = mixId.removePrefix(DECADE_PREFIX).toIntOrNull() ?: return@withContext null
                val tracks = SmartMixGenerator.generateDecadeMix(
                    allTracks = allTracks,
                    decadeStartYear = decade,
                    playHistory = playHistory,
                    random = Random(mixSeed(seed, mixId)),
                )
                buildMix(mixId, SmartMixType.DECADE_MIX, tracks, seedDecade = decade)
            }

            mixId.startsWith(ARTIST_RADIO_PREFIX) -> {
                val artistId = mixId.removePrefix(ARTIST_RADIO_PREFIX).toLongOrNull() ?: return@withContext null
                val artist = artistDao.getById(artistId)?.toDomain() ?: return@withContext null
                val seedTracks = allTracks.filter { it.artistId == artistId }
                val similarIds = loadCachedSimilarArtistIds(artistId, sourceMode, reachableIds)
                val remoteSimilarTracks = if (sourceMode != LibrarySourceMode.OFFLINE) {
                    fetchSubsonicSimilarTracks(artist.name, seedTracks, sourceMode, reachableIds)
                } else {
                    emptyList()
                }
                val tracks = SmartMixGenerator.generateArtistRadio(
                    seedArtistId = artistId,
                    allTracks = allTracks,
                    remoteSimilarTracks = remoteSimilarTracks,
                    similarArtistIds = similarIds,
                    random = Random(mixSeed(seed, mixId)),
                )
                buildMix(
                    id = mixId,
                    type = SmartMixType.ARTIST_RADIO,
                    tracks = tracks,
                    seedArtistId = artistId,
                    seedArtistName = artist.name,
                )
            }

            else -> null
        }
    }

    suspend fun discoverQuickExplore(sourceMode: LibrarySourceMode): QuickExploreData = withContext(ioDispatcher) {
        val allTracks = trackDao.getTracks(sourceMode.name, currentReachableSqlIds()).map { it.toDomain() }
        QuickExploreData(
            genres = SmartMixGenerator.discoverTopGenres(allTracks, minTracks = 2, maxGenres = 6),
            decades = SmartMixGenerator.discoverTopDecades(allTracks, minTracks = 2, maxDecades = 6),
        )
    }

    private suspend fun loadPlayHistoryMap(): Map<Long, TrackPlayHistory> {
        return playEventDao.getAllTrackPlaySummaries().associate { row ->
            row.trackId to TrackPlayHistory(
                playCount = row.playCount,
                lastPlayedAtEpochMs = row.lastPlayedAtEpochMs,
            )
        }
    }

    private suspend fun loadCachedSimilarArtistIds(
        artistId: Long,
        sourceMode: LibrarySourceMode,
        reachableIds: List<Long>,
    ): Set<Long> {
        val cached = artistProfileCacheDao.getByArtistId(artistId) ?: return emptySet()
        val similar = runCatching {
            json.decodeFromString<List<SimilarArtistInfo>>(cached.similarArtistsJson)
        }.getOrDefault(emptyList())
        if (similar.isEmpty()) return emptySet()

        val libraryArtists = artistDao.getAll().map { it.toDomain() }
        val resolved = FuzzyTrackMatcher.matchSimilarArtists(similar, libraryArtists)
        val modeArtistIds = trackDao.getTracks(sourceMode.name, reachableIds).map { it.artistId }.toSet()
        return resolved.mapNotNull { it.libraryArtistId }.filter { it in modeArtistIds }.toSet()
    }

    private suspend fun fetchSubsonicSimilarTracks(
        artistName: String,
        artistTracks: List<Track>,
        sourceMode: LibrarySourceMode,
        reachableIds: List<Long>,
    ): List<Track> {
        val reachableSet = serverReachabilityMonitor.reachableServerIds.value
        val serverId = artistTracks.firstNotNullOfOrNull { it.subsonicServerId?.takeIf { id -> id in reachableSet } }
            ?: runCatching { serverDao.getActiveServers().firstOrNull { it.id in reachableSet }?.id }.getOrNull()
            ?: return emptyList()
        val server = runCatching { serverDao.getById(serverId)?.toDomain() }.getOrNull()
            ?: return emptyList()

        return try {
            val normalizedTarget = FuzzyTrackMatcher.normalizeArtistName(artistName)
            val searchRes = subsonicApiClient.searchArtists(server, artistName, count = 5)
            val subsonicArtistId = searchRes.getOrNull().orEmpty()
                .firstOrNull { FuzzyTrackMatcher.normalizeArtistName(it.name) == normalizedTarget }
                ?.id ?: return emptyList()

            val similarSongs = subsonicApiClient.getSimilarSongs2(server, subsonicArtistId, count = 40)
                .getOrNull()
                .orEmpty()
            val songIds = similarSongs.map { it.id }.filter { it.isNotBlank() }.distinct()
            if (songIds.isEmpty()) return emptyList()

            songIds.chunked(SQLITE_IN_CHUNK_SIZE)
                .flatMap { chunk -> trackDao.getBySubsonicIds(server.id, chunk, sourceMode.name, reachableIds) }
                .map { it.toDomain() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun buildMix(
        id: String,
        type: SmartMixType,
        tracks: List<Track>,
        seedGenre: String? = null,
        seedDecade: Int? = null,
        seedArtistId: Long? = null,
        seedArtistName: String? = null,
    ): SmartMix {
        val artworks = tracks.mapNotNull { it.artworkUri?.takeIf(String::isNotBlank) }
            .distinct()
            .take(4)
        return SmartMix(
            id = id,
            type = type,
            tracks = tracks,
            artworkUris = artworks,
            seedGenre = seedGenre,
            seedDecade = seedDecade,
            seedArtistId = seedArtistId,
            seedArtistName = seedArtistName,
        )
    }

    companion object {
        const val WEEKLY_TOP_ID = "weekly_top"
        const val MONTHLY_TOP_ID = "monthly_top"
        const val UNPLAYED_ID = "unplayed"
        const val FORGOTTEN_GEMS_ID = "forgotten_gems"
        const val OFFLINE_ONLY_ID = "offline_only"

        private const val GENRE_PREFIX = "genre_"
        private const val DECADE_PREFIX = "decade_"
        private const val ARTIST_RADIO_PREFIX = "artist_radio_"
        private const val SQLITE_IN_CHUNK_SIZE = 450

        fun defaultDailySeed(): Long = LocalDate.now().toEpochDay()

        fun mixSeed(baseSeed: Long, mixId: String): Long =
            baseSeed xor (mixId.hashCode().toLong() * 31L)

        fun genreMixId(genre: String): String =
            GENRE_PREFIX + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(genre.toByteArray(Charsets.UTF_8))

        fun decodeGenreFromMixId(mixId: String): String? {
            if (!mixId.startsWith(GENRE_PREFIX)) return null
            val encoded = mixId.removePrefix(GENRE_PREFIX)
            return runCatching {
                String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8).takeIf { it.isNotBlank() }
            }.getOrNull()
        }

        fun decadeMixId(decadeStartYear: Int): String = "$DECADE_PREFIX$decadeStartYear"

        fun artistRadioMixId(artistId: Long): String = "$ARTIST_RADIO_PREFIX$artistId"
    }
}
