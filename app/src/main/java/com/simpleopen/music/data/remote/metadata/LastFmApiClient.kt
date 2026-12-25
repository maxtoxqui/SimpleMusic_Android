package com.simpleopen.music.data.remote.metadata

import com.simpleopen.music.BuildConfig
import com.simpleopen.music.domain.model.CommunityTopTrack
import com.simpleopen.music.domain.model.SimilarArtistInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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

data class LastFmArtistInfo(
    val biography: String?,
    val bioUrl: String?,
    val similarArtists: List<SimilarArtistInfo>,
)

@Serializable
internal data class LastFmArtistInfoResponseDto(
    val error: Int? = null,
    val message: String? = null,
    val artist: LastFmArtistDto? = null,
)

@Serializable
internal data class LastFmArtistDto(
    val name: String? = null,
    val url: String? = null,
    val bio: LastFmBioDto? = null,
    val similar: LastFmSimilarContainerDto? = null,
)

@Serializable
internal data class LastFmBioDto(
    val summary: String? = null,
    val content: String? = null,
)

@Serializable
internal data class LastFmSimilarContainerDto(
    val artist: List<LastFmSimilarArtistDto> = emptyList(),
)

@Serializable
internal data class LastFmSimilarArtistDto(
    val name: String = "",
    val image: List<LastFmImageDto> = emptyList(),
)

@Serializable
internal data class LastFmTopTracksResponseDto(
    val error: Int? = null,
    val message: String? = null,
    val toptracks: LastFmTopTracksContainerDto? = null,
)

@Serializable
internal data class LastFmTopTracksContainerDto(
    val track: List<LastFmTrackDto> = emptyList(),
)

@Serializable
internal data class LastFmTrackDto(
    val name: String = "",
    val playcount: String? = null,
    val listeners: String? = null,
    val mbid: String? = null,
)

@Serializable
internal data class LastFmImageDto(
    @SerialName("#text")
    val url: String = "",
    val size: String = "",
)

/**
 * Optional Last.fm API client invoked strictly when the user supplies their own free API key in Settings.
 */
@Singleton
class LastFmApiClient internal constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val baseUrl: String,
    private val userAgent: String,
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
    )

    suspend fun getArtistInfo(
        artistName: String,
        apiKey: String,
        lang: String = "en",
    ): Result<LastFmArtistInfo?> = withContext(Dispatchers.IO) {
        val cleanName = artistName.trim()
        val cleanKey = apiKey.trim()
        if (cleanName.isEmpty() || cleanKey.isEmpty()) return@withContext Result.success(null)

        try {
            val resolvedLang = if (lang.startsWith("es", ignoreCase = true)) "es" else "en"
            val url = "$baseUrl/2.0/".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("method", "artist.getinfo")
                ?.addQueryParameter("artist", cleanName)
                ?.addQueryParameter("lang", resolvedLang)
                ?.addQueryParameter("autocorrect", "1")
                ?.addQueryParameter("api_key", cleanKey)
                ?.addQueryParameter("format", "json")
                ?.build()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid Last.fm baseUrl"))

            val body = executeGet(url.toString()) ?: return@withContext Result.success(null)
            val dto = json.decodeFromString<LastFmArtistInfoResponseDto>(body)
            if (dto.error != null) {
                throw IOException("Last.fm error ${dto.error}: ${dto.message.orEmpty()}")
            }
            val artist = dto.artist ?: return@withContext Result.success(null)
            val bioRaw = artist.bio?.summary?.takeIf { it.isNotBlank() } ?: artist.bio?.content
            val cleanBio = bioRaw?.let(::sanitizeLastFmBio)?.takeIf { it.isNotEmpty() }
            val similar = artist.similar?.artist.orEmpty()
                .filter { it.name.isNotBlank() }
                .map { sim ->
                    val img = sim.image
                        .lastOrNull { it.url.isNotBlank() && !isPlaceholderImage(it.url) }
                        ?.url
                    SimilarArtistInfo(name = sim.name.trim(), imageUrl = img)
                }
            Result.success(
                LastFmArtistInfo(
                    biography = cleanBio,
                    bioUrl = artist.url?.takeIf { it.isNotBlank() },
                    similarArtists = similar,
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun getArtistTopTracks(
        artistName: String,
        apiKey: String,
        limit: Int = 25,
    ): Result<List<CommunityTopTrack>> = withContext(Dispatchers.IO) {
        val cleanName = artistName.trim()
        val cleanKey = apiKey.trim()
        if (cleanName.isEmpty() || cleanKey.isEmpty()) return@withContext Result.success(emptyList())

        try {
            val url = "$baseUrl/2.0/".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("method", "artist.gettoptracks")
                ?.addQueryParameter("artist", cleanName)
                ?.addQueryParameter("autocorrect", "1")
                ?.addQueryParameter("limit", limit.toString())
                ?.addQueryParameter("api_key", cleanKey)
                ?.addQueryParameter("format", "json")
                ?.build()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid Last.fm baseUrl"))

            val body = executeGet(url.toString()) ?: return@withContext Result.success(emptyList())
            val dto = json.decodeFromString<LastFmTopTracksResponseDto>(body)
            if (dto.error != null) {
                throw IOException("Last.fm error ${dto.error}: ${dto.message.orEmpty()}")
            }
            val tracks = dto.toptracks?.track.orEmpty()
                .filter { it.name.isNotBlank() }
                .map { track ->
                    CommunityTopTrack(
                        title = track.name.trim(),
                        playCount = track.playcount?.toLongOrNull(),
                        listenerCount = track.listeners?.toLongOrNull(),
                        recordingMbid = track.mbid?.takeIf { it.isNotBlank() },
                    )
                }
            Result.success(tracks)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun executeGet(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Last.fm returned HTTP ${response.code}")
            }
            return response.body?.string()?.takeIf { it.isNotBlank() }
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://ws.audioscrobbler.com"
        private const val LASTFM_PLACEHOLDER_HASH = "2a96cbd8b46e442fc41c2b86b821562f"
        private val DEFAULT_USER_AGENT: String
            get() = "SimpleMusic/${BuildConfig.VERSION_NAME} (https://github.com/maxtoxqui/SimpleMusic_Android)"

        private val LASTFM_FOOTER_LINK_REGEX = Regex(
            """<a\b[^>]*href\s*=\s*["'][^"']*last\.fm[^"']*["'][^>]*>.*?</a>\.?""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val LASTFM_READ_MORE_REGEX = Regex(
            """<a\b[^>]*>.*?(?:Read more on Last\.fm|Más información en Last\.fm).*?</a>\.?""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val ANY_HTML_TAG_REGEX = Regex("""<[^>]+>""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")

        internal fun isPlaceholderImage(url: String): Boolean =
            url.contains(LASTFM_PLACEHOLDER_HASH, ignoreCase = true)

        internal fun sanitizeLastFmBio(raw: String): String {
            return LASTFM_FOOTER_LINK_REGEX.replace(raw, "")
                .let { LASTFM_READ_MORE_REGEX.replace(it, "") }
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
}
