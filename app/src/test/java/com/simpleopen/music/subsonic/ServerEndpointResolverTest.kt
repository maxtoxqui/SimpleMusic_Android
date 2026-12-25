package com.simpleopen.music.subsonic

import com.simpleopen.music.data.remote.subsonic.ServerEndpointResolver
import com.simpleopen.music.domain.model.SubsonicServer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class ServerEndpointResolverTest {

    private fun dualUrlServer(id: Long = 1L) = SubsonicServer(
        id = id,
        name = "Home Navidrome",
        localUrl = "http://192.168.1.50:4533/",
        remoteUrl = "https://music.example.com/",
        username = "max",
    )

    @Test
    fun reachableLanEndpointWinsOverRemote() = runTest {
        var probeCount = 0
        val resolver = ServerEndpointResolver.createForTesting(
            probe = { baseUrl ->
                probeCount++
                baseUrl == "http://192.168.1.50:4533"
            },
        )

        val resolved = resolver.resolveBaseUrl(dualUrlServer())
        assertEquals("http://192.168.1.50:4533", resolved)
        assertEquals(1, probeCount)

        // Second call within TTL uses cache without re-probing
        val cached = resolver.resolveBaseUrl(dualUrlServer())
        assertEquals("http://192.168.1.50:4533", cached)
        assertEquals(1, probeCount)
    }

    @Test
    fun unreachableOrThrowingLanFallsBackAutomaticallyToRemote() = runTest {
        val resolver = ServerEndpointResolver.createForTesting(
            probe = { throw IOException("LAN timeout") },
        )

        val resolved = resolver.resolveBaseUrl(dualUrlServer())
        assertEquals("https://music.example.com", resolved)
    }

    @Test
    fun invalidateAndCacheExpiryTriggerReprobe() = runTest {
        var nowMs = 1_000L
        var lanOnline = false
        var probes = 0

        val resolver = ServerEndpointResolver.createForTesting(
            probe = {
                probes++
                lanOnline
            },
            cacheTtlMs = 30_000L,
            clockMs = { nowMs },
        )

        val server = dualUrlServer(id = 42L)
        assertEquals("https://music.example.com", resolver.resolveBaseUrl(server))
        assertEquals(1, probes)

        // User returns home -> LAN becomes online, but cache still valid until invalidated or expired
        lanOnline = true
        assertEquals("https://music.example.com", resolver.resolveBaseUrl(server))
        assertEquals(1, probes)

        // Explicit invalidate forces re-probe -> switches to LAN
        resolver.invalidate(42L)
        assertEquals("http://192.168.1.50:4533", resolver.resolveBaseUrl(server))
        assertEquals(2, probes)

        // Advance clock past TTL -> re-probes again
        lanOnline = false
        nowMs += 31_000L
        assertEquals("https://music.example.com", resolver.resolveBaseUrl(server))
        assertEquals(3, probes)

        // invalidateAll clears all servers
        lanOnline = true
        resolver.invalidateAll()
        assertEquals("http://192.168.1.50:4533", resolver.resolveBaseUrl(server))
        assertEquals(4, probes)
    }

    @Test
    fun singleUrlServersResolveDirectlyWithoutProbing() = runTest {
        var probes = 0
        val resolver = ServerEndpointResolver.createForTesting(
            probe = {
                probes++
                false
            },
        )

        val localOnly = SubsonicServer(
            id = 2L,
            name = "LAN Only",
            localUrl = "http://10.0.0.5:4533/rest/",
            remoteUrl = null,
            username = "max",
        )
        assertEquals("http://10.0.0.5:4533", resolver.resolveBaseUrl(localOnly))
        assertEquals(0, probes)

        val remoteOnly = SubsonicServer(
            id = 3L,
            name = "Cloud Only",
            localUrl = "   ",
            remoteUrl = "https://subsonic.example.org/",
            username = "max",
        )
        assertEquals("https://subsonic.example.org", resolver.resolveBaseUrl(remoteOnly))
        assertEquals(0, probes)

        val noUrl = SubsonicServer(
            id = 4L,
            name = "Empty",
            localUrl = null,
            remoteUrl = "",
            username = "max",
        )
        assertNull(resolver.resolveBaseUrl(noUrl))
        assertEquals(0, probes)
    }
}
