package com.simpleopen.music.lyrics

import com.simpleopen.music.data.remote.lyrics.LrclibApiClient
import com.simpleopen.music.data.remote.lyrics.LrclibRecordDto
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrclibApiClientTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun fetchLyrics_exactGetHit_returnsSyncedLyrics() = runTest {
        val requests = mutableListOf<String>()
        val client = buildClient { chain ->
            val req = chain.request()
            requests += req.url.toString()
            jsonResponse(
                req = req,
                code = 200,
                body = """
                    {
                      "id": 10,
                      "trackName": "Paranoid Android",
                      "artistName": "Radiohead",
                      "duration": 383.0,
                      "syncedLyrics": "[00:05.00]Please could you stop the noise",
                      "plainLyrics": "Please could you stop the noise"
                    }
                """.trimIndent(),
            )
        }

        val result = client.fetchLyrics(
            title = "Paranoid Android",
            artist = "Radiohead",
            album = "OK Computer",
            durationMs = 383_000L,
        ).getOrThrow()

        assertNotNull(result)
        assertEquals("[00:05.00]Please could you stop the noise", result!!.syncedLyrics)
        assertEquals(1, requests.size)
        assertTrue(requests[0].contains("/api/get"))
        assertTrue(requests[0].contains("duration=383"))
    }

    @Test
    fun fetchLyrics_404FallsBackToSearchAndSelectsBestSyncedDurationMatch() = runTest {
        val requests = mutableListOf<String>()
        val client = buildClient { chain ->
            val req = chain.request()
            val url = req.url.toString()
            requests += url
            when {
                url.contains("/api/get") -> jsonResponse(req, 404, """{"message":"Not found"}""")
                url.contains("/api/search") -> jsonResponse(
                    req,
                    200,
                    """
                    [
                      {
                        "id": 1,
                        "trackName": "Echoes",
                        "artistName": "Pink Floyd",
                        "duration": 300.0,
                        "plainLyrics": "Short wrong edit"
                      },
                      {
                        "id": 2,
                        "trackName": "Echoes (2011 Remaster)",
                        "artistName": "Pink Floyd",
                        "duration": 1412.0,
                        "syncedLyrics": "[02:30.00]Overhead the albatross"
                      }
                    ]
                    """.trimIndent(),
                )
                else -> jsonResponse(req, 404, "{}")
            }
        }

        val result = client.fetchLyrics(
            title = "Echoes",
            artist = "Pink Floyd",
            album = "Meddle",
            durationMs = 1_411_000L,
        ).getOrThrow()

        assertNotNull(result)
        assertEquals("[02:30.00]Overhead the albatross", result!!.syncedLyrics)
        assertTrue(requests.any { it.contains("/api/get") })
        assertTrue(requests.any { it.contains("/api/search") })
    }

    @Test
    fun fetchLyrics_noResultsAfterSearch_returnsNull() = runTest {
        val client = buildClient { chain ->
            val req = chain.request()
            if (req.url.encodedPath.endsWith("/api/get")) {
                jsonResponse(req, 404, "{}")
            } else {
                jsonResponse(req, 200, "[]")
            }
        }

        val result = client.fetchLyrics(
            title = "Unknown Song (Remastered)",
            artist = "Unknown Artist",
            durationMs = 180_000L,
        ).getOrThrow()

        assertNull(result)
    }

    @Test
    fun selectBestCandidate_penalizesWildlyDifferentDuration() {
        val wrongDurationSynced = LrclibRecordDto(
            id = 1,
            trackName = "Song",
            artistName = "Artist",
            duration = 90.0,
            syncedLyrics = "[00:01.00]Wrong",
        )
        val rightDurationPlain = LrclibRecordDto(
            id = 2,
            trackName = "Song",
            artistName = "Artist",
            duration = 210.0,
            plainLyrics = "Right track plain lyrics",
        )

        val picked = LrclibApiClient.selectBestCandidate(
            candidates = listOf(wrongDurationSynced, rightDurationPlain),
            targetTitle = "Song",
            targetArtist = "Artist",
            targetDurationSec = 212,
        )
        assertEquals(2L, picked?.id)
    }

    @Test
    fun stripDecorations_removesRemasterDeluxeAndFeaturing() {
        assertEquals("Time", LrclibApiClient.stripDecorations("Time (2011 Remastered)"))
        assertEquals("Creep", LrclibApiClient.stripDecorations("Creep [Deluxe Edition]"))
        assertEquals("Stan", LrclibApiClient.stripDecorations("Stan feat. Dido"))
        assertEquals("Heroes", LrclibApiClient.stripDecorations("Heroes - 2017 Remaster"))
    }

    private fun buildClient(handler: (Interceptor.Chain) -> Response): LrclibApiClient {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor(handler))
            .build()
        return LrclibApiClient(
            okHttpClient = okHttp,
            json = json,
            baseUrl = "https://lrclib.test",
            userAgent = "SimpleMusicTest/0.3.0",
        )
    }

    private fun jsonResponse(req: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
}
