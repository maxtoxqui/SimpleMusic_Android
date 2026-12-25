package com.simpleopen.music.data.remote.metadata

import com.simpleopen.music.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

data class WikipediaBioResult(
    val extract: String,
    val pageUrl: String?,
    val imageUrl: String?,
)

@Serializable
internal data class WikidataEntitiesResponseDto(
    val entities: Map<String, WikidataEntityDto> = emptyMap(),
)

@Serializable
internal data class WikidataEntityDto(
    val sitelinks: Map<String, WikidataSitelinkDto> = emptyMap(),
)

@Serializable
internal data class WikidataSitelinkDto(
    val site: String = "",
    val title: String = "",
)

@Serializable
internal data class WikipediaSummaryDto(
    val type: String? = null,
    val title: String? = null,
    val extract: String? = null,
    val thumbnail: WikipediaImageDto? = null,
    val originalimage: WikipediaImageDto? = null,
    val content_urls: WikipediaContentUrlsDto? = null,
)

@Serializable
internal data class WikipediaImageDto(
    val source: String? = null,
)

@Serializable
internal data class WikipediaContentUrlsDto(
    val desktop: WikipediaUrlRefDto? = null,
    val mobile: WikipediaUrlRefDto? = null,
)

@Serializable
internal data class WikipediaUrlRefDto(
    val page: String? = null,
)

/**
 * Keyless Wikipedia / Wikidata REST v1 summary client for concise artist biographies and images.
 */
@Singleton
class WikipediaApiClient internal constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val wikidataBaseUrl: String,
    private val wikipediaBaseUrlForLang: (String) -> String,
    private val userAgent: String,
) {
    @Inject
    constructor(
        okHttpClient: OkHttpClient,
        json: Json,
    ) : this(
        okHttpClient = okHttpClient,
        json = json,
        wikidataBaseUrl = DEFAULT_WIKIDATA_BASE_URL,
        wikipediaBaseUrlForLang = { lang -> "https://$lang.wikipedia.org" },
        userAgent = DEFAULT_USER_AGENT,
    )

    suspend fun fetchArtistBio(
        artistName: String,
        wikidataId: String?,
        wikipediaUrl: String?,
        preferredLang: String,
    ): Result<WikipediaBioResult?> = withContext(Dispatchers.IO) {
        val cleanName = artistName.trim()
        val lang = if (preferredLang.startsWith("es", ignoreCase = true)) "es" else "en"
        val fallbackLangs = if (lang == "es") listOf("es", "en") else listOf("en")

        try {
            val parsedDirectUrl = wikipediaUrl
                ?.takeIf { it.isNotBlank() }
                ?.let { parseWikipediaUrl(it) }

            // 1. Direct Wikipedia URL relation from MusicBrainz when it already matches the preferred language
            if (parsedDirectUrl != null && parsedDirectUrl.first == lang) {
                val direct = fetchSummary(parsedDirectUrl.first, parsedDirectUrl.second)
                if (direct != null) return@withContext Result.success(direct)
            }

            // 2. Wikidata Q-ID -> localized sitelink -> REST summary (respects preferredLang before English URL fallback)
            if (!wikidataId.isNullOrBlank()) {
                val sitelinks = fetchWikidataSitelinks(wikidataId)
                for (candidateLang in fallbackLangs) {
                    val title = sitelinks["${candidateLang}wiki"]?.title?.takeIf { it.isNotBlank() }
                    if (title != null) {
                        val summary = fetchSummary(candidateLang, title)
                        if (summary != null) return@withContext Result.success(summary)
                    }
                }
            }

            // 3. Direct Wikipedia URL relation in another language as fallback (e.g., English URL when eswiki absent)
            if (parsedDirectUrl != null && parsedDirectUrl.first != lang) {
                val direct = fetchSummary(parsedDirectUrl.first, parsedDirectUrl.second)
                if (direct != null) return@withContext Result.success(direct)
            }

            // 4. Direct summary title probes (localized disambiguation suffixes, skipping disambiguation pages)
            if (cleanName.isNotEmpty()) {
                for (candidateLang in fallbackLangs) {
                    val titleProbes = if (candidateLang == "es") {
                        listOf(
                            "$cleanName (banda)",
                            "$cleanName (músico)",
                            cleanName,
                        )
                    } else {
                        listOf(
                            "$cleanName (band)",
                            "$cleanName (musician)",
                            cleanName,
                        )
                    }
                    for (probeTitle in titleProbes) {
                        val summary = fetchSummary(candidateLang, probeTitle)
                        if (summary != null) return@withContext Result.success(summary)
                    }
                }
            }

            Result.success(null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun fetchWikidataSitelinks(wikidataId: String): Map<String, WikidataSitelinkDto> {
        val url = "$wikidataBaseUrl/w/api.php".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("action", "wbgetentities")
            ?.addQueryParameter("ids", wikidataId)
            ?.addQueryParameter("props", "sitelinks")
            ?.addQueryParameter("format", "json")
            ?.build() ?: return emptyMap()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .get()
            .build()

        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use emptyMap()
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) return@use emptyMap()
            val parsed = runCatching { json.decodeFromString<WikidataEntitiesResponseDto>(body) }.getOrNull()
            parsed?.entities?.get(wikidataId)?.sitelinks.orEmpty()
        }
    }

    private fun fetchSummary(lang: String, rawTitle: String): WikipediaBioResult? {
        val normalizedTitle = rawTitle.trim().replace(' ', '_')
        if (normalizedTitle.isEmpty()) return null
        val url = wikipediaBaseUrlForLang(lang).toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegments("api/rest_v1/page/summary")
            ?.addPathSegment(normalizedTitle)
            ?.build() ?: return null

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (response.code == 404 || response.code == 410) return null
            if (!response.isSuccessful) {
                throw IOException("Wikipedia summary returned HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) return null
            val dto = json.decodeFromString<WikipediaSummaryDto>(body)
            if (dto.type.equals("disambiguation", ignoreCase = true)) return null
            val extract = dto.extract?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val imageUrl = dto.originalimage?.source?.takeIf { it.isNotBlank() }
                ?: dto.thumbnail?.source?.takeIf { it.isNotBlank() }
            val pageUrl = dto.content_urls?.desktop?.page?.takeIf { it.isNotBlank() }
                ?: dto.content_urls?.mobile?.page?.takeIf { it.isNotBlank() }
            return WikipediaBioResult(
                extract = extract,
                pageUrl = pageUrl,
                imageUrl = imageUrl,
            )
        }
    }

    companion object {
        const val DEFAULT_WIKIDATA_BASE_URL = "https://www.wikidata.org"
        private val DEFAULT_USER_AGENT: String
            get() = "SimpleMusic/${BuildConfig.VERSION_NAME} (https://github.com/maxtoxqui/SimpleMusic_Android)"

        private val WIKIPEDIA_URL_REGEX = Regex("""^https?://([a-z]{2,3})\.wikipedia\.org/wiki/(.+)$""", RegexOption.IGNORE_CASE)

        internal fun parseWikipediaUrl(url: String): Pair<String, String>? {
            val match = WIKIPEDIA_URL_REGEX.find(url.trim()) ?: return null
            val lang = match.groupValues[1].lowercase()
            val encodedTitle = match.groupValues[2].substringBefore('#').substringBefore('?')
            val decoded = runCatching {
                URLDecoder.decode(encodedTitle, StandardCharsets.UTF_8.name())
            }.getOrDefault(encodedTitle)
            return if (decoded.isNotBlank()) lang to decoded else null
        }
    }
}
