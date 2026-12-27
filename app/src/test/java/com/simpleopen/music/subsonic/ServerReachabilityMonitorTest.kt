package com.simpleopen.music.subsonic

import com.simpleopen.music.data.local.db.dao.ServerDao
import com.simpleopen.music.data.local.db.entity.ServerEntity
import com.simpleopen.music.data.network.NetworkStateProvider
import com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor
import com.simpleopen.music.domain.model.MetadataNetworkPolicy
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServerReachabilityMonitorTest {

    private fun server(id: Long, isActive: Boolean = true) = ServerEntity(
        id = id,
        name = "Server $id",
        localUrl = "http://192.168.1.$id:4533",
        remoteUrl = null,
        username = "user",
        isActive = isActive,
    )

    private fun fakeNetwork(available: () -> Boolean) = object : NetworkStateProvider {
        override fun isNetworkAvailable(): Boolean = available()
        override fun isUnmeteredOrWifi(): Boolean = available()
        override fun canFetchMetadata(policy: MetadataNetworkPolicy): Boolean = available()
    }

    @Test
    fun refreshReachability_onlyIncludesReachableActiveServers() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val serverDao = mockk<ServerDao>(relaxed = true)
        val activeServers = listOf(server(1L), server(2L))
        every { serverDao.observeActiveServers() } returns MutableStateFlow(activeServers)
        coEvery { serverDao.getActiveServers() } returns activeServers

        val monitor = ServerReachabilityMonitor.createForTesting(
            serverDao = serverDao,
            networkStateProvider = fakeNetwork { true },
            pingProbe = { s -> s.id == 1L },
            ioDispatcher = dispatcher,
            autoStart = false,
        )

        monitor.refreshReachability(force = true)

        assertEquals(setOf(1L), monitor.reachableServerIds.value)
        assertEquals(listOf(1L), ServerReachabilityMonitor.toSqlArg(monitor.reachableServerIds.value))
    }

    @Test
    fun refreshReachability_clearsReachableIdsWhenNoNetwork() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val serverDao = mockk<ServerDao>(relaxed = true)
        val activeServers = listOf(server(1L))
        every { serverDao.observeActiveServers() } returns MutableStateFlow(activeServers)
        coEvery { serverDao.getActiveServers() } returns activeServers

        var online = true
        val monitor = ServerReachabilityMonitor.createForTesting(
            serverDao = serverDao,
            networkStateProvider = fakeNetwork { online },
            pingProbe = { true },
            ioDispatcher = dispatcher,
            autoStart = false,
        )

        monitor.refreshReachability(force = true)
        assertEquals(setOf(1L), monitor.reachableServerIds.value)

        online = false
        monitor.refreshReachability(force = true)
        assertEquals(emptySet<Long>(), monitor.reachableServerIds.value)
        assertEquals(ServerReachabilityMonitor.NO_REACHABLE_SERVERS, ServerReachabilityMonitor.toSqlArg(monitor.reachableServerIds.value))
    }

    @Test
    fun refreshReachability_throttlesWhenForceIsFalse() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val serverDao = mockk<ServerDao>(relaxed = true)
        val activeServers = listOf(server(1L))
        every { serverDao.observeActiveServers() } returns MutableStateFlow(activeServers)
        coEvery { serverDao.getActiveServers() } returns activeServers

        var nowMs = 1_000L
        var probeCount = 0
        val monitor = ServerReachabilityMonitor.createForTesting(
            serverDao = serverDao,
            networkStateProvider = fakeNetwork { true },
            pingProbe = {
                probeCount++
                true
            },
            ioDispatcher = dispatcher,
            throttleMs = 10_000L,
            clockMs = { nowMs },
            autoStart = false,
        )

        monitor.refreshReachability(force = false)
        assertEquals(1, probeCount)

        // Within throttle window — should skip
        nowMs = 5_000L
        monitor.refreshReachability(force = false)
        assertEquals(1, probeCount)

        // Forced refresh bypasses throttle
        monitor.refreshReachability(force = true)
        assertEquals(2, probeCount)

        // Past throttle window — runs again
        nowMs = 20_000L
        monitor.refreshReachability(force = false)
        assertEquals(3, probeCount)
    }

    @Test
    fun markReachableAndUnreachable_updateStateImmediately() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val serverDao = mockk<ServerDao>(relaxed = true)
        val monitor = ServerReachabilityMonitor.createForTesting(
            serverDao = serverDao,
            networkStateProvider = fakeNetwork { true },
            pingProbe = { false },
            ioDispatcher = dispatcher,
            autoStart = false,
        )

        monitor.markReachable(5L)
        assertEquals(setOf(5L), monitor.reachableServerIds.value)

        monitor.markUnreachable(5L)
        assertEquals(emptySet<Long>(), monitor.reachableServerIds.value)
    }
}
