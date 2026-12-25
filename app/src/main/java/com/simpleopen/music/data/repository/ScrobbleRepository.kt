package com.simpleopen.music.data.repository

import android.content.Context
import com.simpleopen.music.audio.PlayTracker
import com.simpleopen.music.data.local.db.dao.PendingScrobbleDao
import com.simpleopen.music.data.local.db.dao.PlayEventDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.PendingScrobbleEntity
import com.simpleopen.music.data.local.db.entity.PlayEventEntity
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.data.remote.subsonic.SubsonicApiException
import com.simpleopen.music.data.worker.ScrobbleSyncWorker
import com.simpleopen.music.di.IoDispatcher
import com.simpleopen.music.domain.model.SubsonicServer
import com.simpleopen.music.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class ScrobbleFlushResult(
    val flushed: Int,
    val remaining: Int,
    val skippedOffline: Boolean,
)

/**
 * Persists qualified listening events in Room and queues Subsonic `/rest/scrobble` submissions
 * offline-safely (respecting Offline-Only mode and retrying transient failures via [ScrobbleSyncWorker]).
 */
@Singleton
class ScrobbleRepository internal constructor(
    private val playEventDao: PlayEventDao,
    private val pendingScrobbleDao: PendingScrobbleDao,
    private val trackDao: TrackDao,
    private val serverDao: ServerDao,
    private val subsonicApiClient: SubsonicApiClient,
    private val preferencesRepository: PreferencesRepository,
    private val ioDispatcher: CoroutineDispatcher,
    private val scheduleSyncWorker: () -> Unit,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        playEventDao: PlayEventDao,
        pendingScrobbleDao: PendingScrobbleDao,
        trackDao: TrackDao,
        serverDao: ServerDao,
        subsonicApiClient: SubsonicApiClient,
        preferencesRepository: PreferencesRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(
        playEventDao = playEventDao,
        pendingScrobbleDao = pendingScrobbleDao,
        trackDao = trackDao,
        serverDao = serverDao,
        subsonicApiClient = subsonicApiClient,
        preferencesRepository = preferencesRepository,
        ioDispatcher = ioDispatcher,
        scheduleSyncWorker = {
            try {
                ScrobbleSyncWorker.enqueue(context)
            } catch (_: Throwable) {
                // Ignored when WorkManager is unavailable in tests or restricted contexts.
            }
        },
    )

    private val writeScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val sessionEventIds = ConcurrentHashMap<Long, Deferred<Long?>>()
    private val flushMutex = Mutex()

    fun observePendingScrobbleCount(): Flow<Int> = pendingScrobbleDao.observePendingCount()

    fun onSessionQualified(event: PlayTracker.QualifiedPlayEvent) {
        val deferred = writeScope.async {
            runCatching {
                recordQualifiedPlayByTrackId(
                    trackId = event.trackId,
                    playedAtEpochMs = event.playedAtEpochMs,
                    durationPlayedMs = event.durationPlayedMs,
                )
            }.onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }
        sessionEventIds[event.sessionId] = deferred
        if (sessionEventIds.size > MAX_TRACKED_SESSIONS) {
            val oldestKey = sessionEventIds.keys.minOrNull()
            if (oldestKey != null && oldestKey != event.sessionId) {
                sessionEventIds.remove(oldestKey)
            }
        }
    }

    fun onSessionDurationUpdated(
        event: PlayTracker.DurationUpdateEvent,
        clearSession: Boolean = false,
    ) {
        val deferred = if (clearSession) {
            sessionEventIds.remove(event.sessionId)
        } else {
            sessionEventIds[event.sessionId]
        } ?: return
        writeScope.launch {
            val eventId = deferred.await() ?: return@launch
            runCatching {
                playEventDao.updateDurationPlayed(eventId, event.durationPlayedMs)
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    suspend fun recordQualifiedPlayByTrackId(
        trackId: Long,
        playedAtEpochMs: Long,
        durationPlayedMs: Long,
    ): Long? = withContext(ioDispatcher) {
        val track = trackDao.getById(trackId)?.toDomain() ?: return@withContext null
        recordQualifiedPlay(track, playedAtEpochMs, durationPlayedMs)
    }

    suspend fun recordQualifiedPlay(
        track: Track,
        playedAtEpochMs: Long,
        durationPlayedMs: Long,
    ): Long = withContext(ioDispatcher) {
        val eventId = playEventDao.insert(
            PlayEventEntity(
                trackId = track.id,
                artistId = track.artistId,
                albumId = track.albumId,
                playedAtEpochMs = playedAtEpochMs,
                durationPlayedMs = durationPlayedMs.coerceAtLeast(0L),
            ),
        )

        val serverId = track.subsonicServerId
        val songId = track.subsonicSongId?.takeIf { it.isNotBlank() }
        if (serverId != null && songId != null) {
            pendingScrobbleDao.insert(
                PendingScrobbleEntity(
                    trackId = track.id,
                    serverId = serverId,
                    subsonicSongId = songId,
                    playedAtEpochMs = playedAtEpochMs,
                    attempts = 0,
                ),
            )
            val offlineOnly = preferencesRepository.getCurrentPreferences().offlineOnlyMode
            if (!offlineOnly) {
                scheduleSyncWorker()
            }
        }

        eventId
    }

    suspend fun scheduleSyncIfNeeded() = withContext(ioDispatcher) {
        val offlineOnly = preferencesRepository.getCurrentPreferences().offlineOnlyMode
        if (!offlineOnly && pendingScrobbleDao.count() > 0) {
            scheduleSyncWorker()
        }
    }

    suspend fun flushPendingScrobbles(
        serverIdFilter: Long? = null,
    ): ScrobbleFlushResult = withContext(ioDispatcher) {
        flushMutex.withLock {
            if (preferencesRepository.getCurrentPreferences().offlineOnlyMode) {
                return@withLock ScrobbleFlushResult(
                    flushed = 0,
                    remaining = pendingScrobbleDao.count(),
                    skippedOffline = true,
                )
            }

            val pendingItems = if (serverIdFilter != null) {
                pendingScrobbleDao.getByServer(serverIdFilter)
            } else {
                pendingScrobbleDao.getAll()
            }
            if (pendingItems.isEmpty()) {
                return@withLock ScrobbleFlushResult(
                    flushed = 0,
                    remaining = 0,
                    skippedOffline = false,
                )
            }

            var flushed = 0
            val serverCache = HashMap<Long, SubsonicServer?>()

            for (item in pendingItems) {
                val server = serverCache.getOrPut(item.serverId) {
                    serverDao.getById(item.serverId)?.toDomain()
                }
                if (server == null) {
                    pendingScrobbleDao.deleteById(item.id)
                    continue
                }

                val result = try {
                    subsonicApiClient.scrobble(
                        server = server,
                        songId = item.subsonicSongId,
                        playedAtEpochMs = item.playedAtEpochMs,
                        submission = true,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    Result.failure(t)
                }

                if (result.isSuccess) {
                    pendingScrobbleDao.deleteById(item.id)
                    flushed++
                } else {
                    val err = result.exceptionOrNull()
                    if (err is SubsonicApiException && err.errorCode == SUBSONIC_ERROR_DATA_NOT_FOUND) {
                        pendingScrobbleDao.deleteById(item.id)
                    } else {
                        pendingScrobbleDao.incrementAttempts(item.id)
                    }
                }
            }

            pendingScrobbleDao.deleteExhausted(MAX_SCROBBLE_ATTEMPTS)
            ScrobbleFlushResult(
                flushed = flushed,
                remaining = pendingScrobbleDao.count(),
                skippedOffline = false,
            )
        }
    }

    companion object {
        const val MAX_SCROBBLE_ATTEMPTS = 10
        private const val SUBSONIC_ERROR_DATA_NOT_FOUND = 70
        private const val MAX_TRACKED_SESSIONS = 32
    }
}
