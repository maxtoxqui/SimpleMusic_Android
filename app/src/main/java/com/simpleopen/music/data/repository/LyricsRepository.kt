package com.simpleopen.music.data.repository

import android.net.Uri
import com.simpleopen.music.data.cache.MetadataCacheManager
import com.simpleopen.music.data.local.db.dao.LyricsCacheDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.entity.LyricsCacheEntity
import com.simpleopen.music.data.local.lyrics.EmbeddedLyricsReader
import com.simpleopen.music.data.local.lyrics.SidecarLrcStore
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.network.NetworkStateProvider
import com.simpleopen.music.data.remote.lyrics.LrclibApiClient
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.di.IoDispatcher
import com.simpleopen.music.domain.lyrics.LrcParser
import com.simpleopen.music.domain.model.LyricsResult
import com.simpleopen.music.domain.model.LyricsSource
import com.simpleopen.music.domain.model.MetadataRefreshInterval
import com.simpleopen.music.domain.model.ParsedLyrics
import com.simpleopen.music.domain.model.SidecarWriteResult
import com.simpleopen.music.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates the 5-tier lyrics lookup waterfall:
 * 1. Sidecar `.lrc` file (alongside local/downloaded audio)
 * 2. Embedded audio tag (`FLAC` Vorbis comment, `ID3v2 SYLT/USLT`, `Ogg/Opus`, `MP4 ©lyr`)
 * 3. Room `lyrics_cache` table (configurable refresh interval, default 7-day positive / 24-hour negative TTL)
 * 4. OpenSubsonic `getLyricsBySongId` / legacy `getLyrics` (respects metadata network policy)
 * 5. Keyless LRCLIB `/api/get` + `/api/search` (respects metadata network policy)
 */
@Singleton
class LyricsRepository internal constructor(
    private val sidecarLrcStore: SidecarLrcStore,
    private val embeddedLyricsReader: EmbeddedLyricsReader,
    private val lyricsCacheDao: LyricsCacheDao,
    private val serverDao: ServerDao,
    private val subsonicApiClient: SubsonicApiClient,
    private val lrclibApiClient: LrclibApiClient,
    private val preferencesRepository: PreferencesRepository,
    private val networkStateProvider: NetworkStateProvider,
    private val metadataCacheManager: MetadataCacheManager?,
    private val ioDispatcher: CoroutineDispatcher,
    private val clockMs: () -> Long,
) {
    @Inject
    constructor(
        sidecarLrcStore: SidecarLrcStore,
        embeddedLyricsReader: EmbeddedLyricsReader,
        lyricsCacheDao: LyricsCacheDao,
        serverDao: ServerDao,
        subsonicApiClient: SubsonicApiClient,
        lrclibApiClient: LrclibApiClient,
        preferencesRepository: PreferencesRepository,
        networkStateProvider: NetworkStateProvider,
        metadataCacheManager: MetadataCacheManager,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(
        sidecarLrcStore = sidecarLrcStore,
        embeddedLyricsReader = embeddedLyricsReader,
        lyricsCacheDao = lyricsCacheDao,
        serverDao = serverDao,
        subsonicApiClient = subsonicApiClient,
        lrclibApiClient = lrclibApiClient,
        preferencesRepository = preferencesRepository,
        networkStateProvider = networkStateProvider,
        metadataCacheManager = metadataCacheManager,
        ioDispatcher = ioDispatcher,
        clockMs = System::currentTimeMillis,
    )

    suspend fun getLyrics(
        track: Track,
        forceRefresh: Boolean = false,
    ): LyricsResult = withContext(ioDispatcher) {
        val hasLocalFile = !track.localUri.isNullOrBlank() || !track.localPath.isNullOrBlank()
        val prefs = preferencesRepository.getCurrentPreferences()
        val canFetchRemote = networkStateProvider.canFetchMetadata(prefs.metadataNetworkPolicy)

        if (forceRefresh) {
            val cached = lyricsCacheDao.getByTrackId(track.id)
            if (!canFetchRemote) {
                if (cached != null && cached.source != LyricsSource.NONE) {
                    return@withContext cached.toLyricsResult(offlineBlocked = true)
                }
                return@withContext resolveLocalOnly(track, hasLocalFile, offlineBlocked = true)
            }
            val remote = fetchRemoteAndCache(track, previousCache = cached)
            if (remote != null) {
                return@withContext remote
            }
            if (cached != null && cached.source != LyricsSource.NONE) {
                return@withContext cached.toLyricsResult(offlineBlocked = false)
            }
            return@withContext resolveLocalOnly(track, hasLocalFile, offlineBlocked = false)
        }

        // 1. Sidecar .lrc
        if (hasLocalFile) {
            val sidecar = readSidecarResult(track)
            if (sidecar != null) return@withContext sidecar

            // 2. Embedded lyrics tag
            val embedded = readEmbeddedResult(track)
            if (embedded != null) return@withContext embedded
        }

        // 3. Room cache (configurable positive TTL, 24h negative TTL)
        val cached = lyricsCacheDao.getByTrackId(track.id)
        if (cached != null) {
            val ageMs = (clockMs() - cached.fetchedAtEpochMs).coerceAtLeast(0L)
            val isManual = prefs.metadataRefreshInterval == MetadataRefreshInterval.MANUAL
            val positiveTtlMs = prefs.metadataRefreshInterval.days?.let {
                TimeUnit.DAYS.toMillis(it.toLong())
            } ?: POSITIVE_CACHE_TTL_MS
            val isFresh = when {
                cached.source == LyricsSource.NONE -> ageMs < NEGATIVE_CACHE_TTL_MS
                isManual -> true
                else -> ageMs < positiveTtlMs
            }
            if (isFresh) {
                return@withContext cached.toLyricsResult(offlineBlocked = false)
            }
        }

        // 4. Metadata network policy guard
        if (!canFetchRemote) {
            if (cached != null && cached.source != LyricsSource.NONE) {
                return@withContext cached.toLyricsResult(offlineBlocked = true)
            }
            return@withContext LyricsResult(
                source = LyricsSource.NONE,
                parsed = ParsedLyrics(lines = emptyList(), isSynced = false),
                rawLrc = null,
                offlineBlocked = true,
            )
        }

        // 5. Subsonic -> 6. LRCLIB -> 7. Optional negative cache (keep non-empty cache if nothing new found)
        fetchRemoteAndCache(track, previousCache = cached)
            ?: cached?.takeIf { it.source != LyricsSource.NONE }?.toLyricsResult(offlineBlocked = false)
            ?: LyricsResult(
                source = LyricsSource.NONE,
                parsed = ParsedLyrics(lines = emptyList(), isSynced = false),
                rawLrc = null,
                offlineBlocked = false,
            )
    }

    suspend fun exportSidecarLrc(
        track: Track,
        result: LyricsResult,
    ): SidecarWriteResult = withContext(ioDispatcher) {
        val content = LrcParser.formatLrc(
            lyrics = result.parsed,
            rawLrc = result.rawLrc,
            trackTitle = track.title,
            trackArtist = track.artistName,
            trackAlbum = track.albumTitle,
        )
        sidecarLrcStore.writeSidecarLrc(track, content)
    }

    suspend fun exportLrcToUri(
        uri: Uri,
        track: Track,
        result: LyricsResult,
    ): Result<Unit> = withContext(ioDispatcher) {
        val content = LrcParser.formatLrc(
            lyrics = result.parsed,
            rawLrc = result.rawLrc,
            trackTitle = track.title,
            trackArtist = track.artistName,
            trackAlbum = track.albumTitle,
        )
        sidecarLrcStore.writeLrcToUri(uri, content)
    }

    fun suggestedLrcFilename(track: Track): String {
        val rawStem = track.localPath
            ?.substringAfterLast('/')
            ?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() }
            ?: listOfNotNull(
                track.artistName.takeIf { it.isNotBlank() },
                track.title.takeIf { it.isNotBlank() },
            ).joinToString(" - ").ifBlank { "lyrics" }

        val sanitized = rawStem
            .replace(ILLEGAL_FILENAME_CHARS, "_")
            .trim()
            .trim('.')
            .ifEmpty { "lyrics" }
        return "$sanitized.lrc"
    }

    private suspend fun resolveLocalOnly(
        track: Track,
        hasLocalFile: Boolean,
        offlineBlocked: Boolean,
    ): LyricsResult {
        if (hasLocalFile) {
            readSidecarResult(track)?.let { return it }
            readEmbeddedResult(track)?.let { return it }
        }
        return LyricsResult(
            source = LyricsSource.NONE,
            parsed = ParsedLyrics(lines = emptyList(), isSynced = false),
            rawLrc = null,
            offlineBlocked = offlineBlocked,
        )
    }

    private suspend fun readSidecarResult(track: Track): LyricsResult? {
        val raw = sidecarLrcStore.readSidecarLrc(track)?.takeIf { it.isNotBlank() } ?: return null
        val parsed = LrcParser.parse(raw)
        if (parsed.lines.isEmpty()) return null
        return LyricsResult(
            source = LyricsSource.SIDECAR_LRC,
            parsed = parsed,
            rawLrc = if (parsed.isSynced) raw else null,
        )
    }

    private suspend fun readEmbeddedResult(track: Track): LyricsResult? {
        val raw = embeddedLyricsReader.readEmbeddedLyrics(track)?.takeIf { it.isNotBlank() } ?: return null
        val parsed = LrcParser.parse(raw)
        if (parsed.lines.isEmpty()) return null
        return LyricsResult(
            source = LyricsSource.EMBEDDED,
            parsed = parsed,
            rawLrc = if (parsed.isSynced) raw else null,
        )
    }

    private suspend fun fetchRemoteAndCache(
        track: Track,
        previousCache: LyricsCacheEntity? = null,
    ): LyricsResult? {
        var anyNetworkError = false

        // Subsonic OpenSubsonic structured lyrics -> legacy lyrics
        val serverId = track.subsonicServerId
        val songId = track.subsonicSongId?.takeIf { it.isNotBlank() }
        if (serverId != null && songId != null) {
            val server = try {
                serverDao.getById(serverId)?.toDomain()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                anyNetworkError = true
                null
            }

            if (server != null) {
                val structuredResult = try {
                    subsonicApiClient.getLyricsBySongId(server, songId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                if (structuredResult.isFailure) {
                    val err = structuredResult.exceptionOrNull()
                    if (err is CancellationException) throw err
                    anyNetworkError = true
                } else {
                    val subLyrics = structuredResult.getOrNull()
                    val candidateText = subLyrics?.syncedLrc?.takeIf { it.isNotBlank() }
                        ?: subLyrics?.plainLyrics?.takeIf { it.isNotBlank() }
                    if (candidateText != null) {
                        val parsed = LrcParser.parse(candidateText)
                        if (parsed.lines.isNotEmpty()) {
                            val entity = LyricsCacheEntity(
                                trackId = track.id,
                                rawLrc = if (parsed.isSynced) candidateText else null,
                                plainLyrics = if (parsed.isSynced) null else candidateText,
                                source = LyricsSource.SUBSONIC,
                                isSynced = parsed.isSynced,
                                isInstrumental = false,
                                fetchedAtEpochMs = clockMs(),
                            )
                            lyricsCacheDao.upsert(entity)
                            metadataCacheManager?.enforceLimitIfNeeded()
                            return LyricsResult(
                                source = LyricsSource.SUBSONIC,
                                parsed = parsed,
                                rawLrc = entity.rawLrc,
                            )
                        }
                    }
                }

                val legacyResult = try {
                    subsonicApiClient.getLegacyLyrics(server, track.artistName, track.title)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                if (legacyResult.isFailure) {
                    val err = legacyResult.exceptionOrNull()
                    if (err is CancellationException) throw err
                    anyNetworkError = true
                } else {
                    val subLyrics = legacyResult.getOrNull()
                    val candidateText = subLyrics?.syncedLrc?.takeIf { it.isNotBlank() }
                        ?: subLyrics?.plainLyrics?.takeIf { it.isNotBlank() }
                    if (candidateText != null) {
                        val parsed = LrcParser.parse(candidateText)
                        if (parsed.lines.isNotEmpty()) {
                            val entity = LyricsCacheEntity(
                                trackId = track.id,
                                rawLrc = if (parsed.isSynced) candidateText else null,
                                plainLyrics = if (parsed.isSynced) null else candidateText,
                                source = LyricsSource.SUBSONIC,
                                isSynced = parsed.isSynced,
                                isInstrumental = false,
                                fetchedAtEpochMs = clockMs(),
                            )
                            lyricsCacheDao.upsert(entity)
                            metadataCacheManager?.enforceLimitIfNeeded()
                            return LyricsResult(
                                source = LyricsSource.SUBSONIC,
                                parsed = parsed,
                                rawLrc = entity.rawLrc,
                            )
                        }
                    }
                }
            }
        }

        // LRCLIB keyless online lookup
        val lrclibResult = try {
            lrclibApiClient.fetchLyrics(
                title = track.title,
                artist = track.artistName,
                album = track.albumTitle,
                durationMs = track.durationMs,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }

        if (lrclibResult.isFailure) {
            val err = lrclibResult.exceptionOrNull()
            if (err is CancellationException) throw err
            anyNetworkError = true
        } else {
            val payload = lrclibResult.getOrNull()
            if (payload != null) {
                val syncedText = payload.syncedLyrics?.takeIf { it.isNotBlank() }
                val plainText = payload.plainLyrics?.takeIf { it.isNotBlank() }
                when {
                    syncedText != null -> {
                        val parsed = LrcParser.parse(syncedText)
                        if (parsed.lines.isNotEmpty()) {
                            val entity = LyricsCacheEntity(
                                trackId = track.id,
                                rawLrc = if (parsed.isSynced) syncedText else null,
                                plainLyrics = if (parsed.isSynced) plainText else syncedText,
                                source = LyricsSource.LRCLIB,
                                isSynced = parsed.isSynced,
                                isInstrumental = false,
                                fetchedAtEpochMs = clockMs(),
                            )
                            lyricsCacheDao.upsert(entity)
                            metadataCacheManager?.enforceLimitIfNeeded()
                            return LyricsResult(
                                source = LyricsSource.LRCLIB,
                                parsed = parsed,
                                rawLrc = entity.rawLrc,
                            )
                        }
                    }

                    plainText != null -> {
                        val parsed = LrcParser.parse(plainText)
                        if (parsed.lines.isNotEmpty()) {
                            val entity = LyricsCacheEntity(
                                trackId = track.id,
                                rawLrc = if (parsed.isSynced) plainText else null,
                                plainLyrics = if (parsed.isSynced) null else plainText,
                                source = LyricsSource.LRCLIB,
                                isSynced = parsed.isSynced,
                                isInstrumental = false,
                                fetchedAtEpochMs = clockMs(),
                            )
                            lyricsCacheDao.upsert(entity)
                            metadataCacheManager?.enforceLimitIfNeeded()
                            return LyricsResult(
                                source = LyricsSource.LRCLIB,
                                parsed = parsed,
                                rawLrc = entity.rawLrc,
                            )
                        }
                    }

                    payload.isInstrumental -> {
                        val entity = LyricsCacheEntity(
                            trackId = track.id,
                            rawLrc = null,
                            plainLyrics = null,
                            source = LyricsSource.LRCLIB,
                            isSynced = false,
                            isInstrumental = true,
                            fetchedAtEpochMs = clockMs(),
                        )
                        lyricsCacheDao.upsert(entity)
                        metadataCacheManager?.enforceLimitIfNeeded()
                        return LyricsResult(
                            source = LyricsSource.LRCLIB,
                            parsed = ParsedLyrics(lines = emptyList(), isSynced = false),
                            rawLrc = null,
                            isInstrumental = true,
                        )
                    }
                }
            }
        }

        // Only store a negative cache entry when remote sources responded cleanly with no match
        // and no positive cached lyrics exist; otherwise refresh the existing positive entry's timestamp.
        if (!anyNetworkError) {
            if (previousCache != null && previousCache.source != LyricsSource.NONE) {
                lyricsCacheDao.upsert(previousCache.copy(fetchedAtEpochMs = clockMs()))
            } else {
                lyricsCacheDao.upsert(
                    LyricsCacheEntity(
                        trackId = track.id,
                        rawLrc = null,
                        plainLyrics = null,
                        source = LyricsSource.NONE,
                        isSynced = false,
                        isInstrumental = false,
                        fetchedAtEpochMs = clockMs(),
                    ),
                )
            }
        }
        return null
    }

    private fun LyricsCacheEntity.toLyricsResult(offlineBlocked: Boolean): LyricsResult {
        if (source == LyricsSource.NONE) {
            return LyricsResult(
                source = LyricsSource.NONE,
                parsed = ParsedLyrics(lines = emptyList(), isSynced = false),
                rawLrc = null,
                fromCache = true,
                offlineBlocked = offlineBlocked,
            )
        }
        if (isInstrumental) {
            return LyricsResult(
                source = source,
                parsed = ParsedLyrics(lines = emptyList(), isSynced = false),
                rawLrc = null,
                isInstrumental = true,
                fromCache = true,
                offlineBlocked = offlineBlocked,
            )
        }
        val content = if (isSynced && !rawLrc.isNullOrBlank()) {
            rawLrc
        } else {
            plainLyrics ?: rawLrc.orEmpty()
        }
        val parsed = LrcParser.parse(content)
        return LyricsResult(
            source = source,
            parsed = parsed,
            rawLrc = if (parsed.isSynced) rawLrc ?: content else null,
            fromCache = true,
            offlineBlocked = offlineBlocked,
        )
    }

    companion object {
        const val POSITIVE_CACHE_TTL_MS: Long = 30L * 24L * 60L * 60L * 1000L
        const val NEGATIVE_CACHE_TTL_MS: Long = 24L * 60L * 60L * 1000L
        private val ILLEGAL_FILENAME_CHARS = Regex("""[<>:"/\\|?*\u0000-\u001F\u007F]""")
    }
}
