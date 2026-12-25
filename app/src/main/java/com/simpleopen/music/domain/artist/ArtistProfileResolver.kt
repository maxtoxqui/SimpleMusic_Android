package com.simpleopen.music.domain.artist

import com.simpleopen.music.data.local.db.dao.ArtistProfileCacheDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.entity.ArtistProfileCacheEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.remote.metadata.LastFmApiClient
import com.simpleopen.music.data.remote.metadata.ListenBrainzApiClient
import com.simpleopen.music.data.remote.metadata.MusicBrainzApiClient
import com.simpleopen.music.data.remote.metadata.WikipediaApiClient
import com.simpleopen.music.data.remote.subsonic.CredentialVault
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.di.IoDispatcher
import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.ArtistBioSource
import com.simpleopen.music.domain.model.ArtistProfileData
import com.simpleopen.music.domain.model.CommunityTopTrack
import com.simpleopen.music.domain.model.SimilarArtistInfo
import com.simpleopen.music.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves hybrid Artist Profile data with a 7-day Room cache and Offline-Only guard:
 * - Bio priority: Wikipedia (via MusicBrainz/Wikidata or direct probe) > Last.fm (optional key) > Subsonic
 * - Community top songs priority: ListenBrainz > Last.fm (optional key) > Subsonic `getTopSongs`
 */
@Singleton
class ArtistProfileResolver internal constructor(
    private val artistProfileCacheDao: ArtistProfileCacheDao,
    private val serverDao: ServerDao,
    private val subsonicApiClient: SubsonicApiClient,
    private val musicBrainzApiClient: MusicBrainzApiClient,
    private val wikipediaApiClient: WikipediaApiClient,
    private val listenBrainzApiClient: ListenBrainzApiClient,
    private val lastFmApiClient: LastFmApiClient,
    private val credentialVault: CredentialVault,
    private val preferencesRepository: PreferencesRepository,
    private val json: Json,
    private val ioDispatcher: CoroutineDispatcher,
    private val clockMs: () -> Long,
) {
    @Inject
    constructor(
        artistProfileCacheDao: ArtistProfileCacheDao,
        serverDao: ServerDao,
        subsonicApiClient: SubsonicApiClient,
        musicBrainzApiClient: MusicBrainzApiClient,
        wikipediaApiClient: WikipediaApiClient,
        listenBrainzApiClient: ListenBrainzApiClient,
        lastFmApiClient: LastFmApiClient,
        credentialVault: CredentialVault,
        preferencesRepository: PreferencesRepository,
        json: Json,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(
        artistProfileCacheDao = artistProfileCacheDao,
        serverDao = serverDao,
        subsonicApiClient = subsonicApiClient,
        musicBrainzApiClient = musicBrainzApiClient,
        wikipediaApiClient = wikipediaApiClient,
        listenBrainzApiClient = listenBrainzApiClient,
        lastFmApiClient = lastFmApiClient,
        credentialVault = credentialVault,
        preferencesRepository = preferencesRepository,
        json = json,
        ioDispatcher = ioDispatcher,
        clockMs = System::currentTimeMillis,
    )

    suspend fun resolveProfile(
        artist: Artist,
        artistTracks: List<Track>,
        forceRefresh: Boolean = false,
    ): ArtistProfileData = withContext(ioDispatcher) {
        val cachedEntity = artistProfileCacheDao.getByArtistId(artist.id)
        val now = clockMs()
        if (!forceRefresh && cachedEntity != null) {
            val ageMs = (now - cachedEntity.fetchedAtEpochMs).coerceAtLeast(0L)
            if (ageMs < CACHE_TTL_MS) {
                return@withContext cachedEntity.toProfileData(fromCache = true, offlineBlocked = false)
            }
        }

        val prefs = preferencesRepository.getCurrentPreferences()
        if (prefs.offlineOnlyMode) {
            return@withContext cachedEntity?.toProfileData(fromCache = true, offlineBlocked = true)
                ?: ArtistProfileData(
                    artistId = artist.id,
                    offlineBlocked = true,
                )
        }

        val preferredLang = prefs.languageTag.ifBlank { Locale.getDefault().language }
        var anySourceSucceeded = false

        var musicBrainzId: String? = null
        var countryOrArea: String? = null
        var activeYears: String? = null
        var wikiBio: String? = null
        var wikiUrl: String? = null
        var heroImageUrl: String? = null
        var listenBrainzTracks: List<CommunityTopTrack> = emptyList()
        var subsonicTracks: List<CommunityTopTrack> = emptyList()
        var lastFmBio: String? = null
        var lastFmBioUrl: String? = null
        var lastFmTracks: List<CommunityTopTrack> = emptyList()
        val similarArtists = mutableListOf<SimilarArtistInfo>()

        // 1. Subsonic server top songs (if linked or active server exists)
        val serverId = artistTracks.firstNotNullOfOrNull { it.subsonicServerId }
            ?: runCatching { serverDao.getActiveServers().firstOrNull()?.id }.getOrNull()
        if (serverId != null) {
            val server = runCatching { serverDao.getById(serverId)?.toDomain() }.getOrNull()
            if (server != null) {
                val topSongsResult = try {
                    subsonicApiClient.getTopSongs(server, artist.name, TOP_TRACKS_LIMIT)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                if (topSongsResult.isSuccess) {
                    anySourceSucceeded = true
                    subsonicTracks = topSongsResult.getOrNull().orEmpty().map { song ->
                        CommunityTopTrack(
                            title = song.title,
                            albumName = song.album,
                        )
                    }
                }
            }
        }

        // 2. MusicBrainz -> Wikipedia + ListenBrainz (keyless FOSS metadata stack)
        val mbResult = try {
            musicBrainzApiClient.findArtist(artist.name)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
        val mbMatch = if (mbResult.isSuccess) {
            anySourceSucceeded = true
            mbResult.getOrNull()
        } else {
            null
        }

        if (mbMatch != null) {
            musicBrainzId = mbMatch.mbid
            countryOrArea = mbMatch.countryOrArea
            activeYears = mbMatch.activeYears
        }

        val wikiResult = try {
            wikipediaApiClient.fetchArtistBio(
                artistName = artist.name,
                wikidataId = mbMatch?.wikidataId,
                wikipediaUrl = mbMatch?.wikipediaUrl,
                preferredLang = preferredLang,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
        if (wikiResult.isSuccess) {
            anySourceSucceeded = true
            wikiResult.getOrNull()?.let { bio ->
                wikiBio = bio.extract
                wikiUrl = bio.pageUrl
                heroImageUrl = bio.imageUrl
            }
        }

        if (!musicBrainzId.isNullOrBlank()) {
            val lbResult = try {
                listenBrainzApiClient.getTopRecordingsForArtist(musicBrainzId, TOP_TRACKS_LIMIT)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                Result.failure(t)
            }
            if (lbResult.isSuccess) {
                anySourceSucceeded = true
                listenBrainzTracks = lbResult.getOrNull().orEmpty()
            }
        }

        // 3. Optional Last.fm API key fallback (only when key is configured AND anything is missing)
        val lastFmKey = credentialVault.getLastFmApiKey()
        val missingBio = wikiBio.isNullOrBlank()
        val missingTracks = listenBrainzTracks.isEmpty() && subsonicTracks.isEmpty()
        val missingSimilar = similarArtists.isEmpty()
        if (!lastFmKey.isNullOrBlank() && (missingBio || missingTracks || missingSimilar)) {
            if (missingBio || missingSimilar) {
                val infoRes = try {
                    lastFmApiClient.getArtistInfo(artist.name, lastFmKey, preferredLang)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                if (infoRes.isSuccess) {
                    anySourceSucceeded = true
                    infoRes.getOrNull()?.let { info ->
                        if (missingBio && !info.biography.isNullOrBlank()) {
                            lastFmBio = info.biography
                            lastFmBioUrl = info.bioUrl
                        }
                        similarArtists += info.similarArtists
                    }
                }
            }
            if (missingTracks) {
                val tracksRes = try {
                    lastFmApiClient.getArtistTopTracks(artist.name, lastFmKey, TOP_TRACKS_LIMIT)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                if (tracksRes.isSuccess) {
                    anySourceSucceeded = true
                    lastFmTracks = tracksRes.getOrNull().orEmpty()
                }
            }
        }

        val resolvedBio: String?
        val resolvedBioSource: ArtistBioSource
        val resolvedBioUrl: String?
        when {
            !wikiBio.isNullOrBlank() -> {
                resolvedBio = wikiBio
                resolvedBioSource = ArtistBioSource.WIKIPEDIA
                resolvedBioUrl = wikiUrl
            }
            !lastFmBio.isNullOrBlank() -> {
                resolvedBio = lastFmBio
                resolvedBioSource = ArtistBioSource.LASTFM
                resolvedBioUrl = lastFmBioUrl
            }
            else -> {
                resolvedBio = null
                resolvedBioSource = ArtistBioSource.NONE
                resolvedBioUrl = null
            }
        }

        val resolvedCommunityTracks = when {
            listenBrainzTracks.isNotEmpty() -> listenBrainzTracks
            lastFmTracks.isNotEmpty() -> lastFmTracks
            else -> subsonicTracks
        }

        val dedupedSimilar = similarArtists
            .distinctBy { FuzzyTrackMatcher.normalizeArtistName(it.name) }
            .filter { FuzzyTrackMatcher.normalizeArtistName(it.name) != FuzzyTrackMatcher.normalizeArtistName(artist.name) }
            .take(MAX_SIMILAR_ARTISTS)

        val resolved = ArtistProfileData(
            artistId = artist.id,
            musicBrainzId = musicBrainzId,
            biography = resolvedBio,
            bioSource = resolvedBioSource,
            bioUrl = resolvedBioUrl,
            heroImageUrl = heroImageUrl,
            countryOrArea = countryOrArea,
            activeYears = activeYears,
            communityTracks = resolvedCommunityTracks,
            similarArtists = dedupedSimilar,
            fromCache = false,
            offlineBlocked = false,
        )

        val hasAnyContent = resolvedBio != null ||
            resolvedCommunityTracks.isNotEmpty() ||
            dedupedSimilar.isNotEmpty() ||
            musicBrainzId != null

        if (anySourceSucceeded || hasAnyContent) {
            artistProfileCacheDao.upsert(
                ArtistProfileCacheEntity(
                    artistId = artist.id,
                    normalizedArtistName = FuzzyTrackMatcher.normalizeArtistName(artist.name),
                    musicBrainzId = resolved.musicBrainzId,
                    biography = resolved.biography,
                    bioSource = resolved.bioSource.name,
                    bioUrl = resolved.bioUrl,
                    heroImageUrl = resolved.heroImageUrl,
                    countryOrArea = resolved.countryOrArea,
                    activeYears = resolved.activeYears,
                    communityTracksJson = json.encodeToString(resolved.communityTracks),
                    similarArtistsJson = json.encodeToString(resolved.similarArtists),
                    fetchedAtEpochMs = now,
                ),
            )
            return@withContext resolved
        }

        // All online requests failed: serve stale cache if available rather than blanking UI.
        cachedEntity?.toProfileData(fromCache = true, offlineBlocked = false) ?: resolved
    }

    private fun ArtistProfileCacheEntity.toProfileData(
        fromCache: Boolean,
        offlineBlocked: Boolean,
    ): ArtistProfileData {
        val tracks = runCatching {
            json.decodeFromString<List<CommunityTopTrack>>(communityTracksJson)
        }.getOrDefault(emptyList())
        val similar = runCatching {
            json.decodeFromString<List<SimilarArtistInfo>>(similarArtistsJson)
        }.getOrDefault(emptyList())
        val parsedSource = bioSource
            ?.let { runCatching { ArtistBioSource.valueOf(it) }.getOrNull() }
            ?: ArtistBioSource.NONE
        return ArtistProfileData(
            artistId = artistId,
            musicBrainzId = musicBrainzId,
            biography = biography,
            bioSource = parsedSource,
            bioUrl = bioUrl,
            heroImageUrl = heroImageUrl,
            countryOrArea = countryOrArea,
            activeYears = activeYears,
            communityTracks = tracks,
            similarArtists = similar,
            fromCache = fromCache,
            offlineBlocked = offlineBlocked,
        )
    }

    companion object {
        const val CACHE_TTL_MS: Long = 7L * 24L * 60L * 60L * 1000L
        private const val TOP_TRACKS_LIMIT = 25
        private const val MAX_SIMILAR_ARTISTS = 15
    }
}
