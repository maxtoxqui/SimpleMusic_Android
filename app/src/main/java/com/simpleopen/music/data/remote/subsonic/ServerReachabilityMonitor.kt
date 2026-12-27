package com.simpleopen.music.data.remote.subsonic

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.network.NetworkStateProvider
import com.simpleopen.music.di.IoDispatcher
import com.simpleopen.music.domain.model.SubsonicServer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks live reachability of active Subsonic servers so remote-only tracks from
 * unreachable or disabled servers are hidden from the library while remaining cached
 * locally in Room for instant reappearance when the server comes back online.
 */
@Singleton
class ServerReachabilityMonitor private constructor(
    private val context: Context?,
    private val serverDao: ServerDao,
    private val networkStateProvider: NetworkStateProvider,
    private val pingProbe: ServerPingProbe,
    private val invalidateEndpoints: (Long?) -> Unit,
    ioDispatcher: CoroutineDispatcher,
    private val probeTimeoutMs: Long,
    private val throttleMs: Long,
    private val clockMs: () -> Long,
    autoStart: Boolean,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        serverDao: ServerDao,
        subsonicApiClient: SubsonicApiClient,
        endpointResolver: ServerEndpointResolver,
        networkStateProvider: NetworkStateProvider,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(
        context = context,
        serverDao = serverDao,
        networkStateProvider = networkStateProvider,
        pingProbe = ServerPingProbe { server ->
            subsonicApiClient.ping(server, timeoutMs = PROBE_HTTP_TIMEOUT_MS).isSuccess
        },
        invalidateEndpoints = { serverId ->
            if (serverId == null) {
                endpointResolver.invalidateAll()
            } else {
                endpointResolver.invalidate(serverId)
            }
        },
        ioDispatcher = ioDispatcher,
        probeTimeoutMs = PROBE_TIMEOUT_MS,
        throttleMs = DEFAULT_THROTTLE_MS,
        clockMs = System::currentTimeMillis,
        autoStart = true,
    )

    fun interface ServerPingProbe {
        suspend fun isReachable(server: SubsonicServer): Boolean
    }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val probeMutex = Mutex()
    private val _reachableServerIds = MutableStateFlow<Set<Long>>(emptySet())
    val reachableServerIds: StateFlow<Set<Long>> = _reachableServerIds.asStateFlow()

    @Volatile
    private var lastProbeFinishedMs: Long = 0L

    @Volatile
    private var hasCompletedInitialProbe: Boolean = false

    private var networkReprobeJob: Job? = null

    init {
        if (autoStart) {
            startObserving()
        }
    }

    private fun startObserving() {
        scope.launch {
            serverDao.observeActiveServers()
                .distinctUntilChanged()
                .collect { activeEntities ->
                    val activeIds = activeEntities.mapTo(mutableSetOf()) { it.id }
                    // Immediately prune any disabled or deleted servers
                    _reachableServerIds.update { current -> current.intersect(activeIds) }
                    if (activeIds.isEmpty()) {
                        hasCompletedInitialProbe = true
                        lastProbeFinishedMs = clockMs()
                    } else {
                        refreshReachability(force = true)
                    }
                }
        }
        registerNetworkCallback()
    }

    private fun registerNetworkCallback() {
        val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        invalidateEndpoints(null)
                        scheduleNetworkReprobe()
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) {
                        scheduleNetworkReprobe()
                    }

                    override fun onLost(network: Network) {
                        invalidateEndpoints(null)
                        if (!networkStateProvider.isNetworkAvailable()) {
                            networkReprobeJob?.cancel()
                            _reachableServerIds.value = emptySet()
                        } else {
                            scheduleNetworkReprobe()
                        }
                    }
                },
            )
        }
    }

    private fun scheduleNetworkReprobe() {
        networkReprobeJob?.cancel()
        networkReprobeJob = scope.launch {
            delay(NETWORK_DEBOUNCE_MS)
            refreshReachability(force = true)
        }
    }

    /**
     * Probes all active Subsonic servers in parallel and updates [reachableServerIds].
     * When [force] is false, skips probing if a probe completed within [throttleMs].
     */
    suspend fun refreshReachability(force: Boolean = true) {
        probeMutex.withLock {
            if (!force && hasCompletedInitialProbe && (clockMs() - lastProbeFinishedMs) < throttleMs) {
                return
            }

            val activeServers = serverDao.getActiveServers().map { it.toDomain() }
            if (activeServers.isEmpty() || !networkStateProvider.isNetworkAvailable()) {
                _reachableServerIds.value = emptySet()
                lastProbeFinishedMs = clockMs()
                hasCompletedInitialProbe = true
                return
            }

            val reachable = coroutineScope {
                activeServers.map { server ->
                    async {
                        if (force) {
                            invalidateEndpoints(server.id)
                        }
                        val ok = withTimeoutOrNull(probeTimeoutMs) {
                            runCatching { pingProbe.isReachable(server) }.getOrDefault(false)
                        } == true
                        if (ok) server.id else null
                    }
                }.awaitAll().filterNotNull().toSet()
            }

            // Re-verify against current active servers in case one was disabled mid-probe
            val currentActiveIds = serverDao.getActiveServers().mapTo(mutableSetOf()) { it.id }
            _reachableServerIds.value = reachable.intersect(currentActiveIds)
            lastProbeFinishedMs = clockMs()
            hasCompletedInitialProbe = true
        }
    }

    /**
     * Non-blocking fire-and-forget reachability refresh on the application-scoped IO dispatcher.
     */
    fun refreshReachabilityAsync(force: Boolean = false) {
        scope.launch {
            refreshReachability(force = force)
        }
    }

    /**
     * Marks [serverId] as reachable immediately (e.g. after a successful sync or connection test).
     */
    fun markReachable(serverId: Long) {
        if (serverId <= 0L) return
        _reachableServerIds.update { it + serverId }
    }

    /**
     * Marks [serverId] as unreachable immediately (e.g. on sync connectivity failure, disable, or delete).
     */
    fun markUnreachable(serverId: Long) {
        if (serverId <= 0L) return
        _reachableServerIds.update { it - serverId }
    }

    companion object {
        /**
         * Sentinel list passed to SQL `IN (:reachableServerIds)` clauses when no servers are
         * reachable, since SQLite does not allow an empty `IN ()` list. Real server IDs are > 0.
         */
        val NO_REACHABLE_SERVERS: List<Long> = listOf(-1L)

        fun toSqlArg(ids: Set<Long>): List<Long> =
            if (ids.isEmpty()) NO_REACHABLE_SERVERS else ids.toList()

        const val PROBE_HTTP_TIMEOUT_MS = 3_000L
        const val PROBE_TIMEOUT_MS = 5_000L
        const val DEFAULT_THROTTLE_MS = 10_000L
        const val NETWORK_DEBOUNCE_MS = 600L

        fun createForTesting(
            serverDao: ServerDao,
            networkStateProvider: NetworkStateProvider,
            pingProbe: ServerPingProbe,
            ioDispatcher: CoroutineDispatcher,
            invalidateEndpoints: (Long?) -> Unit = {},
            probeTimeoutMs: Long = PROBE_TIMEOUT_MS,
            throttleMs: Long = DEFAULT_THROTTLE_MS,
            clockMs: () -> Long = System::currentTimeMillis,
            autoStart: Boolean = false,
        ): ServerReachabilityMonitor = ServerReachabilityMonitor(
            context = null,
            serverDao = serverDao,
            networkStateProvider = networkStateProvider,
            pingProbe = pingProbe,
            invalidateEndpoints = invalidateEndpoints,
            ioDispatcher = ioDispatcher,
            probeTimeoutMs = probeTimeoutMs,
            throttleMs = throttleMs,
            clockMs = clockMs,
            autoStart = autoStart,
        )
    }
}
