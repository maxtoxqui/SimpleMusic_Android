package com.simpleopen.music.data.repository

import android.content.Context
import android.net.Uri
import com.simpleopen.music.data.local.db.dao.PlaylistDao
import com.simpleopen.music.data.local.db.dao.TrackDao
import com.simpleopen.music.data.local.db.entity.PlaylistEntity
import com.simpleopen.music.data.local.playlist.M3uPlaylistCodec
import com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor
import com.simpleopen.music.data.remote.subsonic.SubsonicApiClient
import com.simpleopen.music.data.worker.PlaylistSyncWorker
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.Playlist
import com.simpleopen.music.domain.model.PlaylistSyncWarning
import com.simpleopen.music.domain.model.SubsonicServer
import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.playlist.PlaylistSyncPlanner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class PlaylistRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playlistDao: PlaylistDao,
    private val trackDao: TrackDao,
    private val serverRepository: ServerRepository,
    private val subsonicApiClient: SubsonicApiClient,
    private val serverReachabilityMonitor: ServerReachabilityMonitor,
) {
    private val syncMutex = Mutex()

    private val reachableSqlIdsFlow: Flow<List<Long>> =
        serverReachabilityMonitor.reachableServerIds
            .map(ServerReachabilityMonitor::toSqlArg)
            .distinctUntilChanged()

    fun observePlaylists(): Flow<List<Playlist>> =
        playlistDao.observePlaylistsWithCounts().map { list -> list.map { it.toDomain() } }

    fun observePlaylist(playlistId: Long): Flow<Playlist?> =
        playlistDao.observePlaylistWithCounts(playlistId).map { it?.toDomain() }

    fun observePlaylistTracks(
        playlistId: Long,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ): Flow<List<Track>> = reachableSqlIdsFlow.flatMapLatest { reachableIds ->
        playlistDao.observePlaylistTracks(playlistId, sourceMode.name, reachableIds)
            .map { list -> list.map { it.toDomain() } }
    }

    suspend fun createPlaylist(
        name: String,
        description: String? = null,
        initialTrackIds: List<Long> = emptyList(),
    ): Long {
        val now = System.currentTimeMillis()
        val trimmedName = name.trim().ifEmpty { DEFAULT_PLAYLIST_NAME }
        val cleanDescription = description?.trim()?.takeIf { it.isNotEmpty() }
        val entity = PlaylistEntity(
            name = trimmedName,
            description = cleanDescription,
            isSyncedToSubsonic = false,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val playlistId = playlistDao.create(entity)
        if (initialTrackIds.isNotEmpty()) {
            playlistDao.addTracksToPlaylist(
                playlistId = playlistId,
                trackIds = initialTrackIds,
                addedAtEpochMs = now,
            )
        }
        return playlistId
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        playlistDao.rename(playlistId, trimmed, System.currentTimeMillis())
        enqueueSyncIfNeeded(playlistId)
    }

    suspend fun deletePlaylist(playlistId: Long, deleteOnServer: Boolean = false) {
        val existing = playlistDao.getById(playlistId)
        playlistDao.delete(playlistId)

        if (deleteOnServer &&
            existing != null &&
            existing.subsonicServerId != null &&
            !existing.subsonicPlaylistId.isNullOrBlank()
        ) {
            val server = serverRepository.getServerById(existing.subsonicServerId) ?: return
            withContext(Dispatchers.IO) {
                runCatching {
                    subsonicApiClient.deletePlaylist(server, existing.subsonicPlaylistId)
                }
            }
        }
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackId: Long) {
        playlistDao.addTrackToPlaylist(playlistId, trackId)
        enqueueSyncIfNeeded(playlistId)
    }

    suspend fun addTracksToPlaylist(playlistId: Long, trackIds: List<Long>) {
        if (trackIds.isEmpty()) return
        playlistDao.addTracksToPlaylist(playlistId, trackIds)
        enqueueSyncIfNeeded(playlistId)
    }

    suspend fun removeTrackFromPlaylist(
        playlistId: Long,
        position: Int,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ) {
        val targetPosition = resolveVisiblePosition(playlistId, position, sourceMode) ?: return
        playlistDao.removeTrackAt(playlistId, targetPosition)
        enqueueSyncIfNeeded(playlistId)
    }

    suspend fun movePlaylistTrack(
        playlistId: Long,
        from: Int,
        to: Int,
        sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
    ) {
        val entries = playlistDao.getPlaylistTrackEntries(playlistId)
        val visibleEntryIndices = resolveVisibleEntryIndices(entries, sourceMode)
        if (from !in visibleEntryIndices.indices || to !in visibleEntryIndices.indices || from == to) {
            return
        }
        val actualFrom = visibleEntryIndices[from]
        val actualTo = visibleEntryIndices[to]

        val reorderedTrackIds = entries.map { it.trackId }.toMutableList()
        val moved = reorderedTrackIds.removeAt(actualFrom)
        reorderedTrackIds.add(actualTo, moved)
        playlistDao.replacePlaylistTracks(playlistId, reorderedTrackIds)
        enqueueSyncIfNeeded(playlistId)
    }

    private suspend fun resolveVisiblePosition(
        playlistId: Long,
        visibleIndex: Int,
        sourceMode: LibrarySourceMode,
    ): Int? {
        if (visibleIndex < 0) return null
        val entries = playlistDao.getPlaylistTrackEntries(playlistId)
        val visibleIndices = resolveVisibleEntryIndices(entries, sourceMode)
        val entryIndex = visibleIndices.getOrNull(visibleIndex) ?: return null
        return entries[entryIndex].position
    }

    private suspend fun resolveVisibleEntryIndices(
        entries: List<com.simpleopen.music.data.local.db.entity.PlaylistTrackEntity>,
        sourceMode: LibrarySourceMode,
    ): List<Int> {
        if (entries.isEmpty()) return emptyList()
        val reachableIds = serverReachabilityMonitor.reachableServerIds.value
        val tracksById = entries.map { it.trackId }
            .distinct()
            .chunked(SQLITE_IN_CHUNK_SIZE)
            .flatMap { chunk -> trackDao.getByIds(chunk) }
            .associateBy { it.id }
        return entries.indices.filter { idx ->
            val track = tracksById[entries[idx].trackId] ?: return@filter false
            val hasLocal = !track.localUri.isNullOrBlank()
            val hasReachableRemote = !track.subsonicSongId.isNullOrBlank() &&
                track.subsonicServerId != null &&
                track.subsonicServerId in reachableIds
            when (sourceMode) {
                LibrarySourceMode.BOTH -> hasLocal || hasReachableRemote
                LibrarySourceMode.OFFLINE -> hasLocal
                LibrarySourceMode.ONLINE -> hasReachableRemote
            }
        }
    }

    suspend fun setSyncToSubsonic(
        playlistId: Long,
        enabled: Boolean,
        serverId: Long?,
    ): Result<PlaylistSyncWarning> {
        val existing = playlistDao.getById(playlistId)
            ?: return Result.failure(IllegalArgumentException("Playlist $playlistId not found"))

        if (!enabled) {
            playlistDao.updateSyncState(
                playlistId = playlistId,
                serverId = existing.subsonicServerId,
                subsonicPlaylistId = existing.subsonicPlaylistId,
                isSynced = false,
            )
            return Result.success(
                PlaylistSyncWarning(
                    playlistId = playlistId,
                    syncedTrackCount = 0,
                    skippedLocalTrackCount = 0,
                ),
            )
        }

        val resolvedServerId = serverId
            ?: existing.subsonicServerId
            ?: serverRepository.getActiveServers().firstOrNull()?.id
            ?: return Result.failure(IllegalStateException("No Subsonic server available"))

        val tracks = playlistDao.getPlaylistTracks(playlistId, sourceMode = LibrarySourceMode.BOTH.name)
            .map { it.toDomain() }
        val plan = PlaylistSyncPlanner.plan(
            tracks = tracks,
            targetServerId = resolvedServerId,
            syncEnabled = true,
        )

        val nextRemoteId = if (existing.subsonicServerId == resolvedServerId) {
            existing.subsonicPlaylistId
        } else {
            null
        }
        playlistDao.updateSyncState(
            playlistId = playlistId,
            serverId = resolvedServerId,
            subsonicPlaylistId = nextRemoteId,
            isSynced = true,
        )
        runCatching { PlaylistSyncWorker.enqueue(context) }

        return Result.success(
            PlaylistSyncWarning(
                playlistId = playlistId,
                syncedTrackCount = plan.syncableSongIds.size,
                skippedLocalTrackCount = plan.skippedLocalTrackCount,
            ),
        )
    }

    suspend fun syncPlaylistsWithServers(): Result<Int> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val activeServers = serverRepository.getActiveServers()
            if (activeServers.isEmpty()) {
                return@withContext Result.success(0)
            }

            var syncedCount = 0
            var lastError: Throwable? = null

            for (server in activeServers) {
                val result = syncPlaylistsForServer(server)
                result.onSuccess { count ->
                    syncedCount += count
                }.onFailure { err ->
                    lastError = err
                }
            }

            if (syncedCount == 0 && lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(syncedCount)
            }
        }
    }

    private suspend fun syncPlaylistsForServer(server: SubsonicServer): Result<Int> {
        val remoteSummariesResult = subsonicApiClient.getPlaylists(server)
        if (remoteSummariesResult.isFailure) {
            return Result.failure(remoteSummariesResult.exceptionOrNull()!!)
        }
        val remoteSummaries = remoteSummariesResult.getOrThrow()
        val remoteById = remoteSummaries.associateBy { it.id }

        var syncedCount = 0
        val handledRemoteIds = HashSet<String>()

        // 1. Two-way reconcile all locally tracked playlists linked to this server
        val localServerPlaylists = playlistDao.getAllByServer(server.id)
        for (local in localServerPlaylists) {
            if (!local.isSyncedToSubsonic) {
                local.subsonicPlaylistId?.let { handledRemoteIds += it }
                continue
            }

            val localTracks = playlistDao.getPlaylistTracks(local.id, sourceMode = LibrarySourceMode.BOTH.name)
                .map { it.toDomain() }
            val plan = PlaylistSyncPlanner.plan(
                tracks = localTracks,
                targetServerId = server.id,
                syncEnabled = true,
            )

            val remoteId = local.subsonicPlaylistId
            if (remoteId.isNullOrBlank() || !remoteById.containsKey(remoteId)) {
                // Create on Subsonic server (local-only tracks remain intact in Room)
                val createResult = subsonicApiClient.createPlaylist(
                    server = server,
                    name = local.name,
                    songIds = plan.syncableSongIds,
                )
                if (createResult.isSuccess) {
                    val createdId = createResult.getOrNull()?.id
                        ?: resolveNewlyCreatedPlaylistId(server, local.name, handledRemoteIds)
                    if (createdId != null) {
                        handledRemoteIds += createdId
                        playlistDao.updateSyncState(
                            playlistId = local.id,
                            serverId = server.id,
                            subsonicPlaylistId = createdId,
                            isSynced = true,
                            updatedAtEpochMs = local.updatedAtEpochMs,
                        )
                    }
                    syncedCount++
                }
            } else {
                handledRemoteIds += remoteId
                val detailResult = subsonicApiClient.getPlaylist(server, remoteId)
                if (detailResult.isFailure) continue
                val remoteDetail = detailResult.getOrThrow()
                val remoteSongIds = remoteDetail.songs.map { it.id }
                val remoteChangedMs = parseSubsonicTimestamp(remoteDetail.changed)

                val tracksDiffer = remoteSongIds != plan.syncableSongIds
                val nameDiffers = remoteDetail.name.isNotBlank() && remoteDetail.name != local.name

                if (tracksDiffer || nameDiffers) {
                    if (remoteChangedMs != null && remoteChangedMs > local.updatedAtEpochMs) {
                        // Pull remote changes into Room while preserving any local-only tracks
                        val remoteMatchedTrackIds = resolveRemoteSongIdsToLocalTrackIds(
                            serverId = server.id,
                            remoteSongIds = remoteSongIds,
                        )
                        val mergedTrackIds = PlaylistSyncPlanner.mergeRemoteWithPreservedLocalTracks(
                            existingLocalTracks = localTracks,
                            remoteMatchedTrackIds = remoteMatchedTrackIds,
                            targetServerId = server.id,
                        )
                        val coverUrl = remoteDetail.coverArt?.let {
                            subsonicApiClient.buildCoverArtUrl(server, it)
                        }
                        playlistDao.update(
                            local.copy(
                                name = remoteDetail.name.ifBlank { local.name },
                                description = remoteDetail.comment ?: local.description,
                                artworkUri = coverUrl ?: local.artworkUri,
                                updatedAtEpochMs = remoteChangedMs,
                            ),
                        )
                        playlistDao.replacePlaylistTracks(
                            playlistId = local.id,
                            trackIds = mergedTrackIds,
                            updatedAtEpochMs = remoteChangedMs,
                        )
                    } else {
                        // Push local changes to Subsonic without touching local-only tracks in Room
                        val updateResult = subsonicApiClient.updatePlaylist(
                            server = server,
                            playlistId = remoteId,
                            name = if (nameDiffers) local.name else null,
                            songIdsToAdd = if (tracksDiffer) plan.syncableSongIds else emptyList(),
                            songIndexesToRemove = if (tracksDiffer) {
                                remoteSongIds.indices.toList()
                            } else {
                                emptyList()
                            },
                        )
                        if (updateResult.isFailure) continue
                    }
                }
                syncedCount++
            }
        }

        // 2. Pull any new server playlists that do not exist locally yet
        for (summary in remoteSummaries) {
            if (summary.id in handledRemoteIds) continue
            val existing = playlistDao.getBySubsonicId(server.id, summary.id)
            if (existing != null) continue

            val detailResult = subsonicApiClient.getPlaylist(server, summary.id)
            if (detailResult.isFailure) continue
            val detail = detailResult.getOrThrow()

            val matchedTrackIds = resolveRemoteSongIdsToLocalTrackIds(
                serverId = server.id,
                remoteSongIds = detail.songs.map { it.id },
            )
            val coverUrl = detail.coverArt?.let {
                subsonicApiClient.buildCoverArtUrl(server, it)
            }
            val changedMs = parseSubsonicTimestamp(detail.changed) ?: System.currentTimeMillis()
            val newId = playlistDao.create(
                PlaylistEntity(
                    name = detail.name.ifBlank { DEFAULT_PLAYLIST_NAME },
                    description = detail.comment?.takeIf { it.isNotBlank() },
                    artworkUri = coverUrl,
                    subsonicServerId = server.id,
                    subsonicPlaylistId = detail.id,
                    isSyncedToSubsonic = true,
                    createdAtEpochMs = changedMs,
                    updatedAtEpochMs = changedMs,
                ),
            )
            if (matchedTrackIds.isNotEmpty()) {
                playlistDao.replacePlaylistTracks(
                    playlistId = newId,
                    trackIds = matchedTrackIds,
                    updatedAtEpochMs = changedMs,
                )
            }
            syncedCount++
        }

        return Result.success(syncedCount)
    }

    suspend fun importM3uFromUri(uri: Uri, fallbackName: String): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                val content = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?: throw IOException("Unable to open playlist URI: $uri")

                val entries = M3uPlaylistCodec.parse(content)
                val parsedName = M3uPlaylistCodec.parsePlaylistName(content)
                val playlistName = parsedName
                    ?: fallbackName
                        .replace(M3U_EXTENSION_REGEX, "")
                        .trim()
                        .ifEmpty { DEFAULT_PLAYLIST_NAME }

                val libraryTracks = trackDao.getAllTracks().map { it.toDomain() }
                val matchedTracks = M3uPlaylistCodec.matchEntriesToTracks(entries, libraryTracks)
                createPlaylist(
                    name = playlistName,
                    initialTrackIds = matchedTracks.map { it.id },
                )
            }
        }

    suspend fun exportM3uToUri(playlistId: Long, uri: Uri): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val playlist = playlistDao.getById(playlistId)
                    ?: throw IllegalArgumentException("Playlist $playlistId not found")
                val tracks = playlistDao.getPlaylistTracks(playlistId, sourceMode = LibrarySourceMode.BOTH.name)
                    .map { it.toDomain() }
                val m3uContent = M3uPlaylistCodec.export(playlist.name, tracks)

                val outputStream = runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")
                }.getOrNull() ?: context.contentResolver.openOutputStream(uri)
                    ?: throw IOException("Unable to write playlist URI: $uri")

                outputStream.use { stream ->
                    stream.write(m3uContent.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
                tracks.size
            }
        }

    private suspend fun enqueueSyncIfNeeded(playlistId: Long) {
        val playlist = playlistDao.getById(playlistId) ?: return
        if (playlist.isSyncedToSubsonic) {
            runCatching { PlaylistSyncWorker.enqueue(context) }
        }
    }

    private suspend fun resolveRemoteSongIdsToLocalTrackIds(
        serverId: Long,
        remoteSongIds: List<String>,
    ): List<Long> {
        if (remoteSongIds.isEmpty()) return emptyList()
        val result = ArrayList<Long>(remoteSongIds.size)
        for (songId in remoteSongIds) {
            val localTrack = trackDao.getBySubsonicId(serverId, songId)
            if (localTrack != null) {
                result += localTrack.id
            }
        }
        return result
    }

    private suspend fun resolveNewlyCreatedPlaylistId(
        server: SubsonicServer,
        name: String,
        alreadyHandledIds: Set<String>,
    ): String? {
        val refreshed = subsonicApiClient.getPlaylists(server).getOrNull().orEmpty()
        return refreshed.lastOrNull { it.name == name && it.id !in alreadyHandledIds }?.id
    }

    private fun parseSubsonicTimestamp(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
    }

    companion object {
        private const val DEFAULT_PLAYLIST_NAME = "Playlist"
        private const val SQLITE_IN_CHUNK_SIZE = 450
        private val M3U_EXTENSION_REGEX = Regex("\\.m3u8?$", RegexOption.IGNORE_CASE)
    }
}
