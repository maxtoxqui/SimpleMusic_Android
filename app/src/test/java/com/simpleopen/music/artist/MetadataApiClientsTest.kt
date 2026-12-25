package com.simpleopen.music.artist

import com.simpleopen.music.data.remote.metadata.LastFmApiClient
import com.simpleopen.music.data.remote.metadata.ListenBrainzApiClient
import com.simpleopen.music.data.remote.metadata.MusicBrainzApiClient
import com.simpleopen.music.data.remote.metadata.WikipediaApiClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataApiClientsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun musicBrainz_enforcesRateLimitAndExtractsWikidataAndYears() = runTest {
        var fakeTime = 1_000L
        val recordedDelays = mutableListOf<Long>()
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    when {
                        url.contains("/ws/2/artist/?") -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "artists": [
                                {
                                  "id": "mbid-1",
                                  "name": "Pink Floyd",
                                  "score": 100,
                                  "country": "GB",
                                  "area": { "name": "United Kingdom" },
                                  "life-span": { "begin": "1965-01-01", "end": "2014", "ended": true }
                                }
                              ]
                            }
                            """.trimIndent(),
                        )
                        url.contains("/ws/2/artist/mbid-1") -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "id": "mbid-1",
                              "name": "Pink Floyd",
                              "area": { "name": "United Kingdom" },
                              "life-span": { "begin": "1965", "end": "2014", "ended": true },
                              "relations": [
                                { "type": "wikidata", "url": { "resource": "https://www.wikidata.org/wiki/Q2306" } },
                                { "type": "wikipedia", "url": { "resource": "https://en.wikipedia.org/wiki/Pink_Floyd" } }
                              ]
                            }
                            """.trimIndent(),
                        )
                        else -> jsonResponse(req, 404, "{}")
                    }
                },
            )
            .build()

        val client = MusicBrainzApiClient(
            okHttpClient = okHttp,
            json = json,
            baseUrl = "https://mb.test",
            userAgent = "SimpleMusicTest/0.4.0",
            minIntervalMs = 1_000L,
            clockMs = { fakeTime },
            delayFn = { ms ->
                recordedDelays += ms
                fakeTime += ms
            },
        )

        val match = client.findArtist("Pink Floyd").getOrThrow()
        assertNotNull(match)
        assertEquals("mbid-1", match!!.mbid)
        assertEquals("United Kingdom", match.countryOrArea)
        assertEquals("1965–2014", match.activeYears)
        assertEquals("Q2306", match.wikidataId)
        assertEquals("https://en.wikipedia.org/wiki/Pink_Floyd", match.wikipediaUrl)
        // Second call (detail lookup) must wait for the 1 req/sec rate limit.
        assertEquals(listOf(1_000L), recordedDelays)
    }

    @Test
    fun wikipedia_prefersSpanishWikidataSitelinkAndSkipsDisambiguation() = runTest {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    when {
                        url.contains("wikidata.test") -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "entities": {
                                "Q2306": {
                                  "sitelinks": {
                                    "eswiki": { "site": "eswiki", "title": "Pink Floyd" },
                                    "enwiki": { "site": "enwiki", "title": "Pink Floyd" }
                                  }
                                }
                              }
                            }
                            """.trimIndent(),
                        )
                        url.contains("es.wiki.test") -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "type": "standard",
                              "title": "Pink Floyd",
                              "extract": "Pink Floyd fue una banda británica de rock progresivo.",
                              "originalimage": { "source": "https://img.test/pf.jpg" },
                              "content_urls": { "desktop": { "page": "https://es.wikipedia.org/wiki/Pink_Floyd" } }
                            }
                            """.trimIndent(),
                        )
                        else -> jsonResponse(req, 404, "{}")
                    }
                },
            )
            .build()

        val client = WikipediaApiClient(
            okHttpClient = okHttp,
            json = json,
            wikidataBaseUrl = "https://wikidata.test",
            wikipediaBaseUrlForLang = { lang -> "https://$lang.wiki.test" },
            userAgent = "SimpleMusicTest/0.4.0",
        )

        val bio = client.fetchArtistBio(
            artistName = "Pink Floyd",
            wikidataId = "Q2306",
            wikipediaUrl = null,
            preferredLang = "es",
        ).getOrThrow()

        assertNotNull(bio)
        assertTrue(bio!!.extract.contains("británica"))
        assertEquals("https://img.test/pf.jpg", bio.imageUrl)
    }

    @Test
    fun listenBrainz_sortsByListenCountDescending() = runTest {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    jsonResponse(
                        chain.request(),
                        200,
                        """
                        [
                          { "recording_mbid": "r1", "recording_name": "Money", "total_listen_count": 1000, "total_user_count": 200 },
                          { "recording_mbid": "r2", "recording_name": "Time", "total_listen_count": 5000, "total_user_count": 900 }
                        ]
                        """.trimIndent(),
                    )
                },
            )
            .build()

        val client = ListenBrainzApiClient(okHttp, json, "https://lb.test", "SimpleMusicTest/0.4.0")
        val tracks = client.getTopRecordingsForArtist("mbid-1").getOrThrow()
        assertEquals(listOf("Time", "Money"), tracks.map { it.title })
        assertEquals(5000L, tracks.first().playCount)
    }

    @Test
    fun lastFm_sanitizesHtmlAndDetectsApiErrors() = runTest {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    when {
                        url.contains("method=artist.getinfo") -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "artist": {
                                "name": "Radiohead",
                                "url": "https://www.last.fm/music/Radiohead",
                                "bio": { "summary": "English &amp; rock band. <a href=\"https://www.last.fm\">Read more on Last.fm</a>" },
                                "similar": { "artist": [ { "name": "Portishead", "image": [{ "#text": "https://img.test/p.jpg", "size": "large" }] } ] }
                              }
                            }
                            """.trimIndent(),
                        )
                        url.contains("method=artist.gettoptracks") -> jsonResponse(
                            req,
                            200,
                            """{"error": 10, "message": "Invalid API key"}""",
                        )
                        else -> jsonResponse(req, 404, "{}")
                    }
                },
            )
            .build()

        val client = LastFmApiClient(okHttp, json, "https://lastfm.test", "SimpleMusicTest/0.4.0")
        val info = client.getArtistInfo("Radiohead", "key-123").getOrThrow()
        assertEquals("English & rock band.", info?.biography)
        assertEquals(listOf("Portishead"), info?.similarArtists?.map { it.name })

        val errorResult = client.getArtistTopTracks("Radiohead", "bad-key")
        assertTrue(errorResult.isFailure)
    }

    @Test
    fun wikipedia_prefersSpanishWikidataOverEnglishMusicBrainzRelationAndUsesLocalizedProbes() = runTest {
        val requestedUrls = mutableListOf<String>()
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    requestedUrls += url
                    when {
                        url.contains("wikidata.test") -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "entities": {
                                "Q2306": {
                                  "sitelinks": {
                                    "eswiki": { "site": "eswiki", "title": "Pink Floyd" },
                                    "enwiki": { "site": "enwiki", "title": "Pink Floyd" }
                                  }
                                }
                              }
                            }
                            """.trimIndent(),
                        )
                        url.contains("es.wiki.test") && url.contains("Pink_Floyd") -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "type": "standard",
                              "title": "Pink Floyd",
                              "extract": "Banda británica de rock progresivo.",
                              "content_urls": { "desktop": { "page": "https://es.wikipedia.org/wiki/Pink_Floyd" } }
                            }
                            """.trimIndent(),
                        )
                        url.contains("es.wiki.test") && url.contains("(banda)") -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "type": "standard",
                              "title": "Soda Stereo (banda)",
                              "extract": "Banda argentina de rock.",
                              "content_urls": { "desktop": { "page": "https://es.wikipedia.org/wiki/Soda_Stereo" } }
                            }
                            """.trimIndent(),
                        )
                        else -> jsonResponse(req, 404, "{}")
                    }
                },
            )
            .build()

        val client = WikipediaApiClient(
            okHttpClient = okHttp,
            json = json,
            wikidataBaseUrl = "https://wikidata.test",
            wikipediaBaseUrlForLang = { lang -> "https://$lang.wiki.test" },
            userAgent = "SimpleMusicTest/0.4.0",
        )

        // Even when MusicBrainz passes an English Wikipedia URL, Spanish users must get eswiki via Wikidata first.
        val bio = client.fetchArtistBio(
            artistName = "Pink Floyd",
            wikidataId = "Q2306",
            wikipediaUrl = "https://en.wikipedia.org/wiki/Pink_Floyd",
            preferredLang = "es",
        ).getOrThrow()

        assertNotNull(bio)
        assertTrue(bio!!.extract.contains("británica"))
        assertTrue(requestedUrls.none { it.contains("en.wiki.test") })

        // Title probe fallback in Spanish must probe "(banda)" instead of English "(band)".
        val probeBio = client.fetchArtistBio(
            artistName = "Soda Stereo",
            wikidataId = null,
            wikipediaUrl = null,
            preferredLang = "es",
        ).getOrThrow()
        assertNotNull(probeBio)
        assertTrue(probeBio!!.extract.contains("argentina"))
    }

    @Test
    fun lastFm_filtersPlaceholderStarImageAndStripsSpanishFooter() = runTest {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    jsonResponse(
                        chain.request(),
                        200,
                        """
                        {
                          "artist": {
                            "name": "Caifanes",
                            "url": "https://www.last.fm/music/Caifanes",
                            "bio": { "summary": "Banda mexicana de rock. <a href=\"https://www.last.fm/es/music/Caifanes\">Más información en Last.fm</a>." },
                            "similar": {
                              "artist": [
                                {
                                  "name": "Jaguares",
                                  "image": [
                                    { "#text": "https://lastfm.freetls.fastly.net/i/u/300x300/2a96cbd8b46e442fc41c2b86b821562f.png", "size": "extralarge" }
                                  ]
                                }
                              ]
                            }
                          }
                        }
                        """.trimIndent(),
                    )
                },
            )
            .build()

        val client = LastFmApiClient(okHttp, json, "https://lastfm.test", "SimpleMusicTest/0.4.0")
        val info = client.getArtistInfo("Caifanes", "key-123", lang = "es").getOrThrow()
        assertNotNull(info)
        assertEquals("Banda mexicana de rock.", info!!.biography)
        assertEquals(1, info.similarArtists.size)
        assertEquals("Jaguares", info.similarArtists.first().name)
        assertEquals(null, info.similarArtists.first().imageUrl)
    }

    private fun jsonResponse(req: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
}
