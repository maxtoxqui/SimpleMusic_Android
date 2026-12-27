package com.simpleopen.music.data.remote.subsonic

import com.simpleopen.music.domain.lyrics.LrcParser
import com.simpleopen.music.domain.model.StreamingQuality
import com.simpleopen.music.domain.model.SubsonicServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

class SubsonicApiException(
    val errorCode: Int,
    override val message: String,
) : Exception(message)

/**
 * OpenSubsonic / Navidrome v1.16.1 HTTP client with automatic LAN-to-Remote failover
 * and Keystore-backed credentials.
 */
@Singleton
class SubsonicApiClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val credentialVault: CredentialVault,
    private val endpointResolver: ServerEndpointResolver,
) {

    /**
     * Pings the Subsonic server and returns a human-readable server descriptor
     * (e.g. `"Navidrome 0.54.3 (API 1.16.1)"`).
     */
    suspend fun ping(
        server: SubsonicServer,
        plainPasswordOverride: String? = null,
        timeoutMs: Long? = null,
    ): Result<String> = executeRequest(
        server = server,
        endpoint = "ping",
        plainPasswordOverride = plainPasswordOverride,
        timeoutMs = timeoutMs,
    ).map { body ->
        val serverType = body.type?.trim()?.takeIf { it.isNotEmpty() }
            ?.replaceFirstChar { it.uppercaseChar() }
        val serverVer = body.serverVersion?.trim()?.takeIf { it.isNotEmpty() }
        val apiVer = body.version.trim().ifEmpty { SubsonicAuth.API_VERSION }
        when {
            serverType != null && serverVer != null -> "$serverType $serverVer (API $apiVer)"
            serverType != null -> "$serverType (API $apiVer)"
            else -> "OpenSubsonic API $apiVer"
        }
    }

    suspend fun getArtists(
        server: SubsonicServer,
    ): Result<List<SubsonicArtistSummary>> = executeRequest(
        server = server,
        endpoint = "getArtists",
    ).map { body ->
        body.artists?.index.orEmpty()
            .flatMap { it.artist }
            .map { it.toModel() }
    }

    suspend fun getArtist(
        server: SubsonicServer,
        artistId: String,
    ): Result<List<SubsonicAlbumSummary>> = executeRequest(
        server = server,
        endpoint = "getArtist",
        extraParams = listOf("id" to artistId),
    ).map { body ->
        body.artist?.album.orEmpty().map { it.toModel() }
    }

    suspend fun getAlbum(
        server: SubsonicServer,
        albumId: String,
    ): Result<SubsonicAlbumDetail> = executeRequest(
        server = server,
        endpoint = "getAlbum",
        extraParams = listOf("id" to albumId),
    ).mapCatching { body ->
        body.album?.toModel()
            ?: throw SubsonicApiException(-1, "Empty album response for id=$albumId")
    }

    suspend fun getPlaylists(
        server: SubsonicServer,
    ): Result<List<SubsonicPlaylistSummary>> = executeRequest(
        server = server,
        endpoint = "getPlaylists",
    ).map { body ->
        body.playlists?.playlist.orEmpty().map { it.toModel() }
    }

    suspend fun getPlaylist(
        server: SubsonicServer,
        playlistId: String,
    ): Result<SubsonicPlaylistDetail> = executeRequest(
        server = server,
        endpoint = "getPlaylist",
        extraParams = listOf("id" to playlistId),
    ).mapCatching { body ->
        body.playlist?.toModel()
            ?: throw SubsonicApiException(-1, "Empty playlist response for id=$playlistId")
    }

    suspend fun createPlaylist(
        server: SubsonicServer,
        name: String,
        songIds: List<String> = emptyList(),
    ): Result<SubsonicPlaylistDetail?> {
        val params = buildList {
            add("name" to name)
            songIds.forEach { add("songId" to it) }
        }
        return executeRequest(
            server = server,
            endpoint = "createPlaylist",
            extraParams = params,
        ).map { body ->
            body.playlist?.toModel()
        }
    }

    suspend fun updatePlaylist(
        server: SubsonicServer,
        playlistId: String,
        name: String? = null,
        songIdsToAdd: List<String> = emptyList(),
        songIndexesToRemove: List<Int> = emptyList(),
    ): Result<Unit> {
        val params = buildList {
            add("playlistId" to playlistId)
            if (!name.isNullOrBlank()) {
                add("name" to name)
            }
            songIdsToAdd.forEach { add("songIdToAdd" to it) }
            songIndexesToRemove.forEach { add("songIndexToRemove" to it.toString()) }
        }
        return executeRequest(
            server = server,
            endpoint = "updatePlaylist",
            extraParams = params,
        ).map { Unit }
    }

    suspend fun deletePlaylist(
        server: SubsonicServer,
        playlistId: String,
    ): Result<Unit> = executeRequest(
        server = server,
        endpoint = "deletePlaylist",
        extraParams = listOf("id" to playlistId),
    ).map { Unit }

    suspend fun star(
        server: SubsonicServer,
        songId: String,
    ): Result<Unit> = executeRequest(
        server = server,
        endpoint = "star",
        extraParams = listOf("id" to songId),
    ).map { Unit }

    suspend fun unstar(
        server: SubsonicServer,
        songId: String,
    ): Result<Unit> = executeRequest(
        server = server,
        endpoint = "unstar",
        extraParams = listOf("id" to songId),
    ).map { Unit }

    suspend fun scrobble(
        server: SubsonicServer,
        songId: String,
        playedAtEpochMs: Long,
        submission: Boolean = true,
    ): Result<Unit> = executeRequest(
        server = server,
        endpoint = "scrobble",
        extraParams = listOf(
            "id" to songId,
            "time" to playedAtEpochMs.toString(),
            "submission" to submission.toString(),
        ),
    ).map { Unit }

    suspend fun getSimilarSongs2(
        server: SubsonicServer,
        artistId: String,
        count: Int = 50,
    ): Result<List<SubsonicSong>> = executeRequest(
        server = server,
        endpoint = "getSimilarSongs2",
        extraParams = listOf("id" to artistId, "count" to count.toString()),
    ).map { body ->
        body.similarSongs2?.song.orEmpty().map { it.toModel() }
    }

    suspend fun searchArtists(
        server: SubsonicServer,
        query: String,
        count: Int = 5,
    ): Result<List<SubsonicArtistSummary>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())
        return executeRequest(
            server = server,
            endpoint = "search3",
            extraParams = listOf(
                "query" to cleanQuery,
                "artistCount" to count.toString(),
                "albumCount" to "0",
                "songCount" to "0",
            ),
        ).map { body ->
            body.searchResult3?.artist.orEmpty().map { it.toModel() }
        }
    }

    suspend fun getArtistInfo2(
        server: SubsonicServer,
        artistId: String,
        count: Int = 10,
    ): Result<SubsonicArtistInfo?> = executeRequest(
        server = server,
        endpoint = "getArtistInfo2",
        extraParams = listOf("id" to artistId, "count" to count.toString()),
    ).map { body ->
        val dto = body.artistInfo2 ?: return@map null
        val cleanBio = dto.biography?.let(::sanitizeBiography)?.takeIf { it.isNotEmpty() }
        val image = dto.largeImageUrl?.takeIf { it.isNotBlank() }
            ?: dto.mediumImageUrl?.takeIf { it.isNotBlank() }
            ?: dto.smallImageUrl?.takeIf { it.isNotBlank() }
        SubsonicArtistInfo(
            biography = cleanBio,
            musicBrainzId = dto.musicBrainzId?.takeIf { it.isNotBlank() },
            lastFmUrl = dto.lastFmUrl?.takeIf { it.isNotBlank() },
            imageUrl = image,
            similarArtists = dto.similarArtist.map { it.toModel() },
        )
    }

    suspend fun getTopSongs(
        server: SubsonicServer,
        artistName: String,
        count: Int = 25,
    ): Result<List<SubsonicSong>> = executeRequest(
        server = server,
        endpoint = "getTopSongs",
        extraParams = listOf("artist" to artistName, "count" to count.toString()),
    ).map { body ->
        body.topSongs?.song.orEmpty().map { it.toModel() }
    }

    suspend fun getLyricsBySongId(
        server: SubsonicServer,
        songId: String,
    ): Result<SubsonicLyricsResult?> = executeRequest(
        server = server,
        endpoint = "getLyricsBySongId",
        extraParams = listOf("id" to songId),
    ).map { body ->
        val entries = body.lyricsList?.structuredLyrics.orEmpty()
            .filter { it.line.isNotEmpty() }
        if (entries.isEmpty()) return@map null

        val chosen = entries.firstOrNull { entry ->
            entry.synced && entry.line.any { it.value.isNotBlank() }
        } ?: entries.firstOrNull { entry ->
            entry.line.any { it.value.isNotBlank() }
        } ?: return@map null

        if (chosen.synced && chosen.line.any { it.start != null }) {
            val offsetMs = chosen.offset ?: 0L
            val lrc = buildString {
                if (offsetMs != 0L) {
                    append("[offset:").append(offsetMs).appendLine("]")
                }
                for (line in chosen.line) {
                    val startMs = (line.start ?: 0L).coerceAtLeast(0L)
                    append(LrcParser.formatTimestamp(startMs))
                    appendLine(line.value.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' '))
                }
            }.trim()
            SubsonicLyricsResult(syncedLrc = lrc, plainLyrics = null)
        } else {
            val plain = chosen.line.joinToString("\n") { it.value }.trim()
            if (plain.isEmpty()) null else SubsonicLyricsResult(syncedLrc = null, plainLyrics = plain)
        }
    }

    suspend fun getLegacyLyrics(
        server: SubsonicServer,
        artist: String?,
        title: String?,
    ): Result<SubsonicLyricsResult?> {
        val params = buildList {
            if (!artist.isNullOrBlank()) add("artist" to artist)
            if (!title.isNullOrBlank()) add("title" to title)
        }
        if (params.isEmpty()) return Result.success(null)
        return executeRequest(
            server = server,
            endpoint = "getLyrics",
            extraParams = params,
        ).map { body ->
            val raw = body.lyrics?.value?.trim()?.takeIf { it.isNotEmpty() } ?: return@map null
            if (LrcParser.hasSyncedTimestamps(raw)) {
                SubsonicLyricsResult(syncedLrc = raw, plainLyrics = null)
            } else {
                SubsonicLyricsResult(syncedLrc = null, plainLyrics = raw)
            }
        }
    }

    data class ResolvedStreamTarget(
        val server: SubsonicServer,
        val baseUrl: String,
        val password: String,
    ) {
        fun buildStreamUrl(
            songId: String,
            quality: StreamingQuality = StreamingQuality.RAW,
        ): String = SubsonicAuth.buildStreamUrl(
            baseUrl = baseUrl,
            songId = songId,
            username = server.username,
            password = password,
            quality = quality,
            useLegacyAuth = server.useLegacyAuth,
        )
    }

    /**
     * Resolves the active base URL and decrypted password for [server] once so callers building
     * stream URLs for a large queue avoid repeated Keystore decryptions and endpoint lookups.
     */
    suspend fun resolveStreamTarget(server: SubsonicServer): ResolvedStreamTarget? {
        val password = credentialVault.getPassword(server.id) ?: return null
        val baseUrl = endpointResolver.resolveBaseUrl(server) ?: return null
        return ResolvedStreamTarget(
            server = server,
            baseUrl = baseUrl,
            password = password,
        )
    }

    /**
     * Builds an authenticated `/rest/stream` URL for playback using the active endpoint
     * and requested [quality] (e.g. `format=raw` on Wi-Fi or `format=opus&maxBitRate=192` on cellular).
     */
    suspend fun buildStreamUrl(
        server: SubsonicServer,
        songId: String,
        quality: StreamingQuality = StreamingQuality.RAW,
    ): String? {
        return resolveStreamTarget(server)?.buildStreamUrl(songId = songId, quality = quality)
    }

    /**
     * Builds an authenticated `/rest/download` URL which ALWAYS fetches the untouched original file.
     */
    suspend fun buildDownloadUrl(
        server: SubsonicServer,
        songId: String,
    ): String? {
        val password = credentialVault.getPassword(server.id) ?: return null
        val baseUrl = endpointResolver.resolveBaseUrl(server) ?: return null
        return SubsonicAuth.buildDownloadUrl(
            baseUrl = baseUrl,
            songId = songId,
            username = server.username,
            password = password,
            useLegacyAuth = server.useLegacyAuth,
        )
    }

    /**
     * Builds an authenticated `/rest/getCoverArt` URL for [coverArtId].
     */
    suspend fun buildCoverArtUrl(
        server: SubsonicServer,
        coverArtId: String,
        size: Int = 600,
    ): String? {
        val password = credentialVault.getPassword(server.id) ?: return null
        val baseUrl = endpointResolver.resolveBaseUrl(server) ?: return null
        return SubsonicAuth.buildCoverArtUrl(
            baseUrl = baseUrl,
            coverArtId = coverArtId,
            username = server.username,
            password = password,
            useLegacyAuth = server.useLegacyAuth,
            size = size,
        )
    }

    private suspend fun executeRequest(
        server: SubsonicServer,
        endpoint: String,
        extraParams: List<Pair<String, String>> = emptyList(),
        plainPasswordOverride: String? = null,
        timeoutMs: Long? = null,
    ): Result<SubsonicResponseBody> = withContext(Dispatchers.IO) {
        val password = plainPasswordOverride
            ?: credentialVault.getPassword(server.id)
            ?: return@withContext Result.failure(
                IllegalStateException("Missing credentials for server '${server.name}'"),
            )

        val primaryBaseUrl = endpointResolver.resolveBaseUrl(server)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Server '${server.name}' has no valid Local or Remote URL"),
            )

        val firstAttempt = performHttpRequest(
            baseUrl = primaryBaseUrl,
            endpoint = endpoint,
            server = server,
            password = password,
            extraParams = extraParams,
            timeoutMs = timeoutMs,
        )
        if (firstAttempt.isSuccess) {
            return@withContext firstAttempt
        }

        // If a network error occurred and the server has both LAN and Remote URLs,
        // invalidate cached endpoint and retry once against the failover endpoint.
        val exception = firstAttempt.exceptionOrNull()
        val hasDualEndpoints = !server.localUrl.isNullOrBlank() && !server.remoteUrl.isNullOrBlank()
        if (exception is IOException && hasDualEndpoints) {
            if (server.id > 0L) {
                endpointResolver.invalidate(server.id)
            }
            val fallbackBaseUrl = endpointResolver.resolveBaseUrl(server, forceRefresh = true)
            if (fallbackBaseUrl != null && fallbackBaseUrl != primaryBaseUrl) {
                return@withContext performHttpRequest(
                    baseUrl = fallbackBaseUrl,
                    endpoint = endpoint,
                    server = server,
                    password = password,
                    extraParams = extraParams,
                    timeoutMs = timeoutMs,
                )
            }
        }

        firstAttempt
    }

    private fun performHttpRequest(
        baseUrl: String,
        endpoint: String,
        server: SubsonicServer,
        password: String,
        extraParams: List<Pair<String, String>>,
        timeoutMs: Long? = null,
    ): Result<SubsonicResponseBody> {
        val url = SubsonicAuth.buildEndpointUrl(
            baseUrl = baseUrl,
            endpoint = endpoint,
            username = server.username,
            password = password,
            useLegacyAuth = server.useLegacyAuth,
            extraParams = extraParams,
        )
        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        val client = if (timeoutMs != null) {
            okHttpClient.newBuilder()
                .connectTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(false)
                .build()
        } else {
            okHttpClient
        }

        return runCatching {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} from $endpoint")
                }
                val envelope = json.decodeFromString<SubsonicResponseEnvelope>(rawBody)
                val body = envelope.response
                if (!body.isOk) {
                    val err = body.error
                    throw SubsonicApiException(
                        errorCode = err?.code ?: -1,
                        message = err?.message?.takeIf { it.isNotBlank() }
                            ?: "Subsonic API returned status '${body.status}'",
                    )
                }
                body
            }
        }
    }

    companion object {
        private val ANCHOR_TAG_REGEX = Regex(
            """<a\b[^>]*>.*?</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val ANY_HTML_TAG_REGEX = Regex("""<[^>]+>""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")

        internal fun sanitizeBiography(raw: String): String = ANCHOR_TAG_REGEX.replace(raw, "")
            .let { ANY_HTML_TAG_REGEX.replace(it, " ") }
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .let { MULTI_SPACE_REGEX.replace(it, " ") }
            .trim()
    }
}
