package com.simpleopen.music.data.remote.metadata

import com.simpleopen.music.BuildConfig
import com.simpleopen.music.domain.artist.FuzzyTrackMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class MusicBrainzArtistMatch(
    val mbid: String,
    val name: String,
    val countryOrArea: String? = null,
    val activeYears: String? = null,
    val wikidataId: String? = null,
    val wikipediaUrl: String? = null,
)

@Serializable
internal data class MusicBrainzSearchResponseDto(
    val artists: List<MusicBrainzArtistDto> = emptyList(),
)

@Serializable
internal data class MusicBrainzArtistDto(
    val id: String = "",
    val name: String = "",
    val score: Int = 0,
    val country: String? = null,
    val area: MusicBrainzAreaDto? = null,
    @SerialName("life-span")
    val lifeSpan: MusicBrainzLifeSpanDto? = null,
    val relations: List<MusicBrainzRelationDto> = emptyList(),
)

@Serializable
internal data class MusicBrainzAreaDto(
    val name: String? = null,
)

@Serializable
internal data class MusicBrainzLifeSpanDto(
    val begin: String? = null,
    val end: String? = null,
    val ended: Boolean? = null,
)

@Serializable
internal data class MusicBrainzRelationDto(
    val type: String = "",
    val url: MusicBrainzUrlDto? = null,
)

@Serializable
internal data class MusicBrainzUrlDto(
    val resource: String = "",
)

/**
 * Keyless MusicBrainz Web Service v2 client with strict 1 req/sec rate limiting and compliant User-Agent.
 */
@Singleton
class MusicBrainzApiClient internal constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val baseUrl: String,
    private val userAgent: String,
    private val minIntervalMs: Long,
    private val clockMs: () -> Long,
    private val delayFn: suspend (Long) -> Unit,
) {
    @Inject
    constructor(
        okHttpClient: OkHttpClient,
        json: Json,
    ) : this(
        okHttpClient = okHttpClient,
        json = json,
        baseUrl = DEFAULT_BASE_URL,
        userAgent = DEFAULT_USER_AGENT,
        minIntervalMs = MIN_REQUEST_INTERVAL_MS,
        clockMs = System::currentTimeMillis,
        delayFn = { millis -> delay(millis) },
    )

    private val rateLimitMutex = Mutex()
    private var lastRequestAtMs: Long = 0L

    suspend fun findArtist(artistName: String): Result<MusicBrainzArtistMatch?> =
        withContext(Dispatchers.IO) {
            val cleanName = artistName.trim()
            if (cleanName.isEmpty()) return@withContext Result.success(null)

            try {
                val escapedQuery = cleanName.replace("\\", "\\\\").replace("\"", "\\\"")
                val searchUrl = "$baseUrl/ws/2/artist/".toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("query", """artist:"$escapedQuery"""")
                    ?.addQueryParameter("fmt", "json")
                    ?.addQueryParameter("limit", "5")
                    ?.build()
                    ?: return@withContext Result.failure(IllegalArgumentException("Invalid MusicBrainz baseUrl"))

                val searchBody = executeRateLimitedGet(searchUrl.toString())
                    ?: return@withContext Result.success(null)
                val searchResponse = json.decodeFromString<MusicBrainzSearchResponseDto>(searchBody)
                val best = selectBestArtistMatch(cleanName, searchResponse.artists)
                    ?: return@withContext Result.success(null)

                val detailUrl = "$baseUrl/ws/2/artist".toHttpUrlOrNull()?.newBuilder()
                    ?.addPathSegment(best.id)
                    ?.addQueryParameter("inc", "url-rels")
                    ?.addQueryParameter("fmt", "json")
                    ?.build()
                    ?: return@withContext Result.success(best.toMatch(null, null))

                val detailBody = runCatching { executeRateLimitedGet(detailUrl.toString()) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()

                val detail = detailBody?.let {
                    runCatching { json.decodeFromString<MusicBrainzArtistDto>(it) }.getOrNull()
                }
                val relations = detail?.relations.orEmpty()
                val wikidataId = extractWikidataId(relations)
                val wikipediaUrl = extractWikipediaUrl(relations)

                val resolved = (detail ?: best).toMatch(
                    wikidataId = wikidataId,
                    wikipediaUrl = wikipediaUrl,
                )
                Result.success(resolved)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    private suspend fun executeRateLimitedGet(url: String): String? {
        rateLimitMutex.withLock {
            val now = clockMs()
            val elapsed = (now - lastRequestAtMs).coerceAtLeast(0L)
            if (lastRequestAtMs > 0L && elapsed < minIntervalMs) {
                delayFn(minIntervalMs - elapsed)
            }
            lastRequestAtMs = clockMs()
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) {
                throw IOException("MusicBrainz returned HTTP ${response.code}")
            }
            return response.body?.string()?.takeIf { it.isNotBlank() }
        }
    }

    private fun MusicBrainzArtistDto.toMatch(
        wikidataId: String?,
        wikipediaUrl: String?,
    ): MusicBrainzArtistMatch {
        val location = area?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: country?.trim()?.takeIf { it.isNotEmpty() }
        val years = formatActiveYears(lifeSpan)
        return MusicBrainzArtistMatch(
            mbid = id,
            name = name,
            countryOrArea = location,
            activeYears = years,
            wikidataId = wikidataId,
            wikipediaUrl = wikipediaUrl,
        )
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://musicbrainz.org"
        const val MIN_REQUEST_INTERVAL_MS = 1_050L
        private val DEFAULT_USER_AGENT: String
            get() = "SimpleMusic/${BuildConfig.VERSION_NAME} (https://github.com/maxtoxqui/SimpleMusic_Android)"

        private val WIKIDATA_QID_REGEX = Regex("""/(Q\d+)(?:$|[/?#])""")

        internal fun selectBestArtistMatch(
            query: String,
            candidates: List<MusicBrainzArtistDto>,
        ): MusicBrainzArtistDto? {
            if (candidates.isEmpty()) return null
            val normQuery = FuzzyTrackMatcher.normalizeArtistName(query)
            return candidates
                .filter { it.id.isNotBlank() }
                .maxByOrNull { dto ->
                    val normName = FuzzyTrackMatcher.normalizeArtistName(dto.name)
                    val exactBonus = if (normName.isNotEmpty() && normName == normQuery) 100 else 0
                    exactBonus + dto.score
                }
        }

        internal fun extractWikidataId(relations: List<MusicBrainzRelationDto>): String? {
            val rel = relations.firstOrNull {
                it.type.equals("wikidata", ignoreCase = true) && !it.url?.resource.isNullOrBlank()
            } ?: return null
            return WIKIDATA_QID_REGEX.find(rel.url!!.resource)?.groupValues?.get(1)
        }

        internal fun extractWikipediaUrl(relations: List<MusicBrainzRelationDto>): String? {
            return relations.firstOrNull {
                it.type.equals("wikipedia", ignoreCase = true) && !it.url?.resource.isNullOrBlank()
            }?.url?.resource
        }

        internal fun formatActiveYears(lifeSpan: MusicBrainzLifeSpanDto?): String? {
            if (lifeSpan == null) return null
            val beginYear = lifeSpan.begin?.trim()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
                ?: return null
            val endYear = lifeSpan.end?.trim()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
            return when {
                endYear != null -> "$beginYear–$endYear"
                lifeSpan.ended == true -> beginYear
                else -> "$beginYear–present"
            }
        }
    }
}
