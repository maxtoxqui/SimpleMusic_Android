package com.simpleopen.music.data.remote.subsonic

import com.simpleopen.music.domain.model.SubsonicServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves the active base URL for a [SubsonicServer] with LAN-first failover to Remote.
 *
 * When both [SubsonicServer.localUrl] and [SubsonicServer.remoteUrl] are configured:
 * - Probes `localUrl/rest/ping` with a short timeout (~1.5s) first.
 * - Falls back automatically to `remoteUrl` if the LAN probe fails or times out.
 * - Caches the resolved endpoint briefly (default 60s) with explicit invalidation support.
 */
@Singleton
class ServerEndpointResolver private constructor(
    private val probe: EndpointProbe,
    private val cacheTtlMs: Long,
    private val clockMs: () -> Long,
) {
    @Inject
    constructor(okHttpClient: OkHttpClient) : this(
        probe = OkHttpPingProbe(okHttpClient),
        cacheTtlMs = DEFAULT_CACHE_TTL_MS,
        clockMs = System::currentTimeMillis,
    )

    private val cache = ConcurrentHashMap<Long, CachedEndpoint>()

    /**
     * Resolves the best reachable base URL for [server].
     */
    suspend fun resolveBaseUrl(
        server: SubsonicServer,
        forceRefresh: Boolean = false,
    ): String? = resolveBaseUrl(
        localUrl = server.localUrl,
        remoteUrl = server.remoteUrl,
        serverId = server.id.takeIf { it > 0L },
        forceRefresh = forceRefresh,
    )

    /**
     * Resolves the best reachable base URL given optional [localUrl] and [remoteUrl].
     * If [serverId] is provided, the resolved endpoint is cached for [cacheTtlMs].
     */
    suspend fun resolveBaseUrl(
        localUrl: String?,
        remoteUrl: String?,
        serverId: Long? = null,
        forceRefresh: Boolean = false,
    ): String? {
        val cleanLocal = localUrl?.trim()?.takeIf { it.isNotEmpty() }?.let(SubsonicAuth::normalizeBaseUrl)
        val cleanRemote = remoteUrl?.trim()?.takeIf { it.isNotEmpty() }?.let(SubsonicAuth::normalizeBaseUrl)

        if (cleanLocal == null && cleanRemote == null) return null
        if (cleanLocal != null && cleanRemote == null) return cleanLocal
        if (cleanLocal == null && cleanRemote != null) return cleanRemote

        // Both local and remote are configured — check TTL cache first
        if (serverId != null && !forceRefresh) {
            val cached = cache[serverId]
            if (cached != null && (clockMs() - cached.resolvedAtMs) < cacheTtlMs) {
                return cached.baseUrl
            }
        }

        val localReachable = runCatching { probe.isReachable(cleanLocal!!) }.getOrDefault(false)
        val selected = if (localReachable) cleanLocal!! else cleanRemote!!

        if (serverId != null) {
            cache[serverId] = CachedEndpoint(baseUrl = selected, resolvedAtMs = clockMs())
        }
        return selected
    }

    /**
     * Returns the currently cached endpoint for [serverId] if valid, or null if not cached/expired.
     */
    fun getCachedBaseUrl(serverId: Long): String? {
        val cached = cache[serverId] ?: return null
        return if ((clockMs() - cached.resolvedAtMs) < cacheTtlMs) cached.baseUrl else null
    }

    /**
     * Invalidates any cached endpoint for [serverId] (e.g. after a request failure or server edit).
     */
    fun invalidate(serverId: Long) {
        cache.remove(serverId)
    }

    /**
     * Clears all cached server endpoints (e.g. on network change).
     */
    fun invalidateAll() {
        cache.clear()
    }

    fun interface EndpointProbe {
        suspend fun isReachable(normalizedBaseUrl: String): Boolean
    }

    private class OkHttpPingProbe(
        baseClient: OkHttpClient,
    ) : EndpointProbe {
        private val probeClient: OkHttpClient = baseClient.newBuilder()
            .connectTimeout(LOCAL_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(LOCAL_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(LOCAL_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(LOCAL_PROBE_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()

        override suspend fun isReachable(normalizedBaseUrl: String): Boolean =
            withContext(Dispatchers.IO) {
                val pingUrl = "$normalizedBaseUrl/rest/ping" +
                    "?v=${SubsonicAuth.API_VERSION}&c=${SubsonicAuth.CLIENT_NAME}&f=${SubsonicAuth.FORMAT_JSON}"
                val request = Request.Builder()
                    .url(pingUrl)
                    .get()
                    .build()
                runCatching {
                    probeClient.newCall(request).execute().use { response ->
                        when {
                            response.isSuccessful -> {
                                val snippet = response.body?.string().orEmpty()
                                snippet.contains("subsonic-response", ignoreCase = true)
                            }
                            response.code == 401 || response.code == 403 -> true
                            else -> false
                        }
                    }
                }.getOrDefault(false)
            }
    }

    private data class CachedEndpoint(
        val baseUrl: String,
        val resolvedAtMs: Long,
    )

    companion object {
        const val LOCAL_PROBE_TIMEOUT_MS = 1_500L
        const val LOCAL_PROBE_CALL_TIMEOUT_MS = 2_000L
        const val DEFAULT_CACHE_TTL_MS = 60_000L

        fun createForTesting(
            probe: EndpointProbe,
            cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
            clockMs: () -> Long = System::currentTimeMillis,
        ): ServerEndpointResolver = ServerEndpointResolver(
            probe = probe,
            cacheTtlMs = cacheTtlMs,
            clockMs = clockMs,
        )
    }
}
