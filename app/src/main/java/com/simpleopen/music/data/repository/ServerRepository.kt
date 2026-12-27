package com.simpleopen.music.data.repository

import androidx.room.withTransaction
import com.simpleopen.music.data.local.db.SimpleMusicDatabase
import com.simpleopen.music.data.local.db.dao.AlbumDao
import com.simpleopen.music.data.local.db.dao.ArtistDao
import com.simpleopen.music.data.local.db.dao.PendingScrobbleDao
import com.simpleopen.music.data.local.db.dao.PendingStarDao
import com.simpleopen.music.data.local.db.dao.PlaylistDao
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.ServerEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.data.remote.subsonic.CredentialVault
import com.simpleopen.music.data.remote.subsonic.ServerEndpointResolver
import com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.data.remote.subsonic.SubsonicAuth
import com.simpleopen.music.data.remote.subsonic.UnifiedLibraryMerger
import com.simpleopen.music.domain.model.SubsonicServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages OpenSubsonic/Navidrome server configurations, Keystore credentials,
 * full catalog sync with unified deduplication, and offline pending-star flushing.
 */
@Singleton
class ServerRepository @Inject constructor(
    private val database: SimpleMusicDatabase,
    private val serverDao: ServerDao,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val artistDao: ArtistDao,
    private val playlistDao: PlaylistDao,
    private val pendingStarDao: PendingStarDao,
    private val pendingScrobbleDao: PendingScrobbleDao,
    private val scrobbleRepository: ScrobbleRepository,
    private val credentialVault: CredentialVault,
    private val endpointResolver: ServerEndpointResolver,
    private val apiClient: SubsonicApiClient,
    private val serverReachabilityMonitor: ServerReachabilityMonitor,
) {
    private val syncMutex = Mutex()
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    fun observeServers(): Flow<List<SubsonicServer>> =
        serverDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    fun observeActiveServers(): Flow<List<SubsonicServer>> =
        serverDao.observeActiveServers().map { entities -> entities.map { it.toDomain() } }

    fun observeServerCount(): Flow<Int> = serverDao.observeServerCount()

    suspend fun getServerById(serverId: Long): SubsonicServer? =
        serverDao.getById(serverId)?.toDomain()

    suspend fun getActiveServers(): List<SubsonicServer> =
        serverDao.getActiveServers().map { it.toDomain() }

    suspend fun addServer(
        name: String,
        localUrl: String?,
        remoteUrl: String?,
        username: String,
        password: String,
        useLegacyAuth: Boolean = false,
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val cleanName = name.trim()
            val cleanLocal = normalizeOptionalUrl(localUrl)
            val cleanRemote = normalizeOptionalUrl(remoteUrl)
            val cleanUser = username.trim()

            require(cleanName.isNotEmpty()) { "Server name cannot be empty" }
            require(cleanLocal != null || cleanRemote != null) {
                "At least one of Local URL or Remote URL is required"
            }
            require(cleanUser.isNotEmpty()) { "Username cannot be empty" }
            require(password.isNotEmpty()) { "Password cannot be empty" }

            val serverId = serverDao.insert(
                ServerEntity(
                    name = cleanName,
                    localUrl = cleanLocal,
                    remoteUrl = cleanRemote,
                    username = cleanUser,
                    useLegacyAuth = useLegacyAuth,
                    isActive = true,
                    lastSyncedEpochMs = null,
                    createdAtEpochMs = System.currentTimeMillis(),
                ),
            )
            try {
                credentialVault.savePassword(serverId, password)
            } catch (vaultErr: Throwable) {
                runCatching { serverDao.deleteById(serverId) }
                throw vaultErr
            }
            Result.success(serverId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun updateServer(
        id: Long,
        name: String,
        localUrl: String?,
        remoteUrl: String?,
        username: String,
        newPassword: String? = null,
        useLegacyAuth: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val existing = serverDao.getById(id)
                ?: throw IllegalArgumentException("Server not found: $id")
            val cleanName = name.trim()
            val cleanLocal = normalizeOptionalUrl(localUrl)
            val cleanRemote = normalizeOptionalUrl(remoteUrl)
            val cleanUser = username.trim()

            require(cleanName.isNotEmpty()) { "Server name cannot be empty" }
            require(cleanLocal != null || cleanRemote != null) {
                "At least one of Local URL or Remote URL is required"
            }
            require(cleanUser.isNotEmpty()) { "Username cannot be empty" }

            serverDao.update(
                existing.copy(
                    name = cleanName,
                    localUrl = cleanLocal,
                    remoteUrl = cleanRemote,
                    username = cleanUser,
                    useLegacyAuth = useLegacyAuth,
                ),
            )
            if (!newPassword.isNullOrEmpty()) {
                credentialVault.savePassword(id, newPassword)
            }
            endpointResolver.invalidate(id)
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun setServerActive(serverId: Long, isActive: Boolean) = withContext(Dispatchers.IO) {
        serverDao.setActive(serverId, isActive)
        if (!isActive) {
            serverReachabilityMonitor.markUnreachable(serverId)
        } else {
            serverReachabilityMonitor.refreshReachabilityAsync(force = true)
        }
    }

    /**
     * Deletes a configured server while preserving any already-downloaded local files:
     * - Remote-only tracks for this server are removed from the library.
     * - Downloaded/local tracks linked to this server are detached (`subsonicServerId = null`)
     *   so the user keeps their downloaded FLACs intact.
     * - Relational albums/artists are rebuilt atomically in a Room transaction.
     */
    suspend fun deleteServer(serverId: Long) = withContext(Dispatchers.IO) {
        database.withTransaction {
            trackDao.deleteRemoteOnlyByServer(serverId)
            trackDao.detachServerFromDownloadedTracks(serverId)
            playlistDao.detachServerFromPlaylists(serverId)
            playlistDao.pruneOrphanedPlaylistTracks()
            pendingStarDao.deleteByServer(serverId)
            pendingScrobbleDao.deleteByServer(serverId)
            serverDao.deleteById(serverId)

            val remainingTracks = trackDao.getAllTracks()
            val (normalizedTracks, albums, artists) = UnifiedLibraryMerger.buildRelationalEntities(remainingTracks)
            if (normalizedTracks.isNotEmpty()) {
                trackDao.upsertAll(normalizedTracks)
            }
            albumDao.replaceAll(albums)
            artistDao.replaceAll(artists)
        }
        credentialVault.deletePassword(serverId)
        endpointResolver.invalidate(serverId)
        serverReachabilityMonitor.markUnreachable(serverId)
    }

    suspend fun testConnection(
        localUrl: String?,
        remoteUrl: String?,
        username: String,
        password: String,
        useLegacyAuth: Boolean = false,
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanLocal = normalizeOptionalUrl(localUrl)
        val cleanRemote = normalizeOptionalUrl(remoteUrl)
        val cleanUser = username.trim()

        if (cleanLocal == null && cleanRemote == null) {
            return@withContext Result.failure(
                IllegalArgumentException("At least one of Local URL or Remote URL is required"),
            )
        }
        if (cleanUser.isEmpty() || password.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Username and password are required"),
            )
        }

        val probeServer = SubsonicServer(
            id = 0L,
            name = "ConnectionTest",
            localUrl = cleanLocal,
            remoteUrl = cleanRemote,
            username = cleanUser,
            useLegacyAuth = useLegacyAuth,
        )
        apiClient.ping(probeServer, plainPasswordOverride = password)
    }

    suspend fun testExistingServerConnection(
        serverId: Long,
        localUrl: String?,
        remoteUrl: String?,
        username: String,
        useLegacyAuth: Boolean = false,
    ): Result<String> = withContext(Dispatchers.IO) {
        val storedPassword = credentialVault.getPassword(serverId)
            ?: return@withContext Result.failure(
                IllegalStateException("Missing saved credentials for server"),
            )
        val result = testConnection(
            localUrl = localUrl,
            remoteUrl = remoteUrl,
            username = username,
            password = storedPassword,
            useLegacyAuth = useLegacyAuth,
        )
        result.onSuccess {
            if (serverDao.getById(serverId)?.isActive == true) {
                serverReachabilityMonitor.markReachable(serverId)
            }
        }.onFailure { err ->
            if (err is IOException) {
                serverReachabilityMonitor.markUnreachable(serverId)
            }
        }
        result
    }

    /**
     * Syncs a single server's full catalog (artists -> albums -> songs), merges with existing
     * local/downloaded tracks via [UnifiedLibraryMerger], rebuilds relational albums/artists
     * atomically in a Room transaction, and flushes queued pending stars.
     *
     * @return number of tracks synced from this server.
     */
    suspend fun syncServer(serverId: Long): Result<Int> = syncMutex.withLock {
        _isSyncing.value = true
        try {
            syncServerInternal(serverId)
        } finally {
            _isSyncing.value = false
        }
    }

    /**
     * Syncs all active servers sequentially under the sync lock and flushes pending stars.
     *
     * @return total number of tracks synced across all active servers.
     */
    suspend fun syncAllServers(): Result<Int> = syncMutex.withLock {
        _isSyncing.value = true
        try {
            withContext(Dispatchers.IO) {
                val activeServers = serverDao.getActiveServers()
                if (activeServers.isEmpty()) {
                    return@withContext Result.success(0)
                }

                var totalSynced = 0
                var successCount = 0
                var firstFailure: Throwable? = null

                for (server in activeServers) {
                    val result = syncServerInternal(server.id)
                    result.onSuccess { count ->
                        totalSynced += count
                        successCount++
                    }.onFailure { err ->
                        if (firstFailure == null) firstFailure = err
                    }
                }

                if (successCount == 0 && firstFailure != null) {
                    Result.failure(firstFailure!!)
                } else {
                    Result.success(totalSynced)
                }
            }
        } finally {
            _isSyncing.value = false
        }
    }

    /**
     * Flushes all queued offline favorite star/unstar operations to their respective Subsonic servers.
     *
     * @return number of pending star actions successfully flushed.
     */
    suspend fun flushPendingStars(): Int = withContext(Dispatchers.IO) {
        val pendingItems = pendingStarDao.getAll()
        if (pendingItems.isEmpty()) return@withContext 0

        var flushed = 0
        val serverCache = HashMap<Long, SubsonicServer?>()

        for (item in pendingItems) {
            val server = serverCache.getOrPut(item.serverId) {
                serverDao.getById(item.serverId)?.toDomain()
            }
            if (server == null) {
                // Server no longer exists; clean up orphaned pending entry
                pendingStarDao.deleteById(item.id)
                continue
            }

            val result = if (item.isStarred) {
                apiClient.star(server, item.subsonicSongId)
            } else {
                apiClient.unstar(server, item.subsonicSongId)
            }
            if (result.isSuccess) {
                pendingStarDao.deleteById(item.id)
                flushed++
            }
        }
        flushed
    }

    private suspend fun flushPendingStarsForServer(server: SubsonicServer): Int {
        val pendingItems = pendingStarDao.getByServer(server.id)
        if (pendingItems.isEmpty()) return 0

        var flushed = 0
        for (item in pendingItems) {
            val result = if (item.isStarred) {
                apiClient.star(server, item.subsonicSongId)
            } else {
                apiClient.unstar(server, item.subsonicSongId)
            }
            if (result.isSuccess) {
                pendingStarDao.deleteById(item.id)
                flushed++
            }
        }
        return flushed
    }

    private suspend fun syncServerInternal(serverId: Long): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val serverEntity = serverDao.getById(serverId)
                ?: throw IllegalArgumentException("Server not found: $serverId")
            val server = serverEntity.toDomain()

            // Flush local offline star/unstar and scrobble changes before fetching remote state
            flushPendingStarsForServer(server)
            runCatching { scrobbleRepository.flushPendingScrobbles(serverIdFilter = server.id) }
                .onFailure { if (it is CancellationException) throw it }

            val resolvedBaseUrl = endpointResolver.resolveBaseUrl(server, forceRefresh = true)
                ?: throw IllegalStateException("No reachable URL configured for '${server.name}'")
            val password = credentialVault.getPassword(server.id)
                ?: throw IllegalStateException("Missing credentials for '${server.name}'")

            val artists = apiClient.getArtists(server).getOrThrow()

            val concurrency = Semaphore(MAX_CONCURRENT_REQUESTS)
            val albumIds = LinkedHashSet<String>()

            val artistResults = coroutineScope {
                artists.map { artist ->
                    async {
                        concurrency.withPermit {
                            apiClient.getArtist(server, artist.id)
                        }
                    }
                }.awaitAll()
            }
            var firstArtistError: Throwable? = null
            var artistSuccessCount = 0
            for (artistResult in artistResults) {
                artistResult.fold(
                    onSuccess = { albums ->
                        artistSuccessCount++
                        albums.forEach { album ->
                            if (album.id.isNotBlank()) {
                                albumIds.add(album.id)
                            }
                        }
                    },
                    onFailure = { err ->
                        if (firstArtistError == null) firstArtistError = err
                    },
                )
            }
            if (artists.isNotEmpty() && artistSuccessCount == 0 && firstArtistError != null) {
                throw firstArtistError
            }

            val albumResults = coroutineScope {
                albumIds.map { albumId ->
                    async {
                        concurrency.withPermit {
                            apiClient.getAlbum(server, albumId)
                        }
                    }
                }.awaitAll()
            }
            var firstAlbumError: Throwable? = null
            val albumDetails = ArrayList<com.simpleopen.music.data.remote.subsonic.SubsonicAlbumDetail>(albumResults.size)
            for (albumResult in albumResults) {
                albumResult.fold(
                    onSuccess = { albumDetails += it },
                    onFailure = { err ->
                        if (firstAlbumError == null) firstAlbumError = err
                    },
                )
            }
            if (albumIds.isNotEmpty() && albumDetails.isEmpty() && firstAlbumError != null) {
                throw firstAlbumError
            }

            val nowMs = System.currentTimeMillis()
            val incomingTracks = ArrayList<TrackEntity>()
            for (album in albumDetails) {
                for (song in album.songs) {
                    val coverArtId = song.coverArt ?: album.coverArt
                    val coverArtUrl = coverArtId?.takeIf { it.isNotBlank() }?.let { artId ->
                        SubsonicAuth.buildCoverArtUrl(
                            baseUrl = resolvedBaseUrl,
                            coverArtId = artId,
                            username = server.username,
                            password = password,
                            useLegacyAuth = server.useLegacyAuth,
                            size = DEFAULT_COVER_ART_SIZE,
                        )
                    }
                    incomingTracks += UnifiedLibraryMerger.toIncomingTrackEntity(
                        serverId = serverId,
                        song = song,
                        albumFallbackTitle = album.name,
                        albumFallbackArtist = album.artist,
                        albumFallbackYear = album.year,
                        artworkUri = coverArtUrl,
                        nowEpochMs = nowMs,
                    )
                }
            }

            var syncedCount = 0
            database.withTransaction {
                val existingTracks = trackDao.getAllTracks()
                val mergeResult = UnifiedLibraryMerger.merge(
                    serverId = serverId,
                    existingTracks = existingTracks,
                    incomingSubsonicTracks = incomingTracks,
                )
                syncedCount = mergeResult.upsertedServerTracks.size

                for (removedId in mergeResult.removedRemoteTrackIds) {
                    trackDao.deleteById(removedId)
                }
                if (mergeResult.removedRemoteTrackIds.isNotEmpty()) {
                    playlistDao.pruneOrphanedPlaylistTracks()
                }

                val (normalizedTracks, albums, artistEntities) =
                    UnifiedLibraryMerger.buildRelationalEntities(mergeResult.mergedTracks)

                if (normalizedTracks.isNotEmpty()) {
                    trackDao.upsertAll(normalizedTracks)
                }
                albumDao.replaceAll(albums)
                artistDao.replaceAll(artistEntities)
                serverDao.updateLastSynced(serverId, System.currentTimeMillis())
            }

            // Flush any stars queued while sync was in progress
            flushPendingStarsForServer(server)

            if (server.isActive) {
                serverReachabilityMonitor.markReachable(serverId)
            }
            Result.success(syncedCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            if (t is IOException) {
                serverReachabilityMonitor.markUnreachable(serverId)
            }
            Result.failure(t)
        }
    }

    private fun normalizeOptionalUrl(url: String?): String? =
        url?.trim()?.takeIf { it.isNotEmpty() }?.let(SubsonicAuth::normalizeBaseUrl)

    companion object {
        private const val MAX_CONCURRENT_REQUESTS = 4
        private const val DEFAULT_COVER_ART_SIZE = 600
    }
}
