package com.simpleopen.music.data.remote.lyrics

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
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Serializable
data class LrclibRecordDto(
    val id: Long = 0L,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
)

data class LrclibLyricsResult(
    val syncedLyrics: String?,
    val plainLyrics: String?,
    val isInstrumental: Boolean,
)

/**
 * Keyless Open-Source LRCLIB HTTP client (`https://lrclib.net`).
 *
 * Waterfall:
 * 1. Exact lookup via `/api/get`
 * 2. Fallback search via `/api/search?track_name=...&artist_name=...`
 * 3. Cleaned-title query retry via `/api/search?q=...` (strips `(Remastered)`, `[Deluxe]`, `feat.`)
 */
@Singleton
class LrclibApiClient internal constructor(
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

    suspend fun fetchLyrics(
        title: String,
        artist: String,
        album: String? = null,
        durationMs: Long = 0L,
    ): Result<LrclibLyricsResult?> = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty() || cleanArtist.isEmpty()) {
            return@withContext Result.success(null)
        }
        val cleanAlbum = album?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals(UNKNOWN_ALBUM, ignoreCase = true)
        }
        val durationSec = if (durationMs > 0L) (durationMs / 1000L).toInt() else null

        try {
            val exactResult = requestExactGet(
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                durationSec = durationSec,
            )
            if (exactResult != null) {
                return@withContext Result.success(exactResult)
            }

            // Fallback 1: structured search by track_name + artist_name
            val structuredCandidates = requestSearch(
                trackName = cleanTitle,
                artistName = cleanArtist,
                query = null,
            )
            val bestStructured = selectBestCandidate(
                candidates = structuredCandidates,
                targetTitle = cleanTitle,
                targetArtist = cleanArtist,
                targetDurationSec = durationSec,
            )
            if (bestStructured != null) {
                return@withContext Result.success(bestStructured.toResult())
            }

            // Fallback 2: cleaned query stripping remaster/deluxe/feat. annotations
            val strippedTitle = stripDecorations(cleanTitle)
            val strippedArtist = stripDecorations(cleanArtist)
            val searchQuery = "$strippedArtist $strippedTitle".trim()
            if (searchQuery.isNotEmpty() &&
                (strippedTitle != cleanTitle || strippedArtist != cleanArtist || structuredCandidates.isEmpty())
            ) {
                val queryCandidates = requestSearch(
                    trackName = null,
                    artistName = null,
                    query = searchQuery,
                )
                val bestQuery = selectBestCandidate(
                    candidates = queryCandidates,
                    targetTitle = strippedTitle.ifEmpty { cleanTitle },
                    targetArtist = strippedArtist.ifEmpty { cleanArtist },
                    targetDurationSec = durationSec,
                )
                if (bestQuery != null) {
                    return@withContext Result.success(bestQuery.toResult())
                }
            }

            Result.success(null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun requestExactGet(
        title: String,
        artist: String,
        album: String?,
        durationSec: Int?,
    ): LrclibLyricsResult? {
        val urlBuilder = "$baseUrl/api/get".toHttpUrlOrNull()?.newBuilder()
            ?: throw IllegalArgumentException("Invalid LRCLIB baseUrl: $baseUrl")
        urlBuilder.addQueryParameter("track_name", title)
        urlBuilder.addQueryParameter("artist_name", artist)
        if (album != null) urlBuilder.addQueryParameter("album_name", album)
        if (durationSec != null && durationSec > 0) {
            urlBuilder.addQueryParameter("duration", durationSec.toString())
        }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", userAgent)
            .header("Lrclib-Client", userAgent)
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) {
                throw IOException("LRCLIB /api/get returned HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) return null
            val dto = json.decodeFromString<LrclibRecordDto>(body)
            return dto.toResultOrNull()
        }
    }

    private fun requestSearch(
        trackName: String?,
        artistName: String?,
        query: String?,
    ): List<LrclibRecordDto> {
        val urlBuilder = "$baseUrl/api/search".toHttpUrlOrNull()?.newBuilder()
            ?: throw IllegalArgumentException("Invalid LRCLIB baseUrl: $baseUrl")
        if (!trackName.isNullOrBlank()) urlBuilder.addQueryParameter("track_name", trackName)
        if (!artistName.isNullOrBlank()) urlBuilder.addQueryParameter("artist_name", artistName)
        if (!query.isNullOrBlank()) urlBuilder.addQueryParameter("q", query)

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", userAgent)
            .header("Lrclib-Client", userAgent)
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (response.code == 404) return emptyList()
            if (!response.isSuccessful) {
                throw IOException("LRCLIB /api/search returned HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) return emptyList()
            return json.decodeFromString<List<LrclibRecordDto>>(body)
        }
    }

    private fun LrclibRecordDto.toResultOrNull(): LrclibLyricsResult? {
        val synced = syncedLyrics?.takeIf { it.isNotBlank() }
        val plain = plainLyrics?.takeIf { it.isNotBlank() }
        if (synced == null && plain == null && !instrumental) return null
        return LrclibLyricsResult(
            syncedLyrics = synced,
            plainLyrics = plain,
            isInstrumental = instrumental,
        )
    }

    private fun LrclibRecordDto.toResult(): LrclibLyricsResult = LrclibLyricsResult(
        syncedLyrics = syncedLyrics?.takeIf { it.isNotBlank() },
        plainLyrics = plainLyrics?.takeIf { it.isNotBlank() },
        isInstrumental = instrumental,
    )

    companion object {
        const val DEFAULT_BASE_URL = "https://lrclib.net"
        private const val UNKNOWN_ALBUM = "Unknown Album"
        private val DEFAULT_USER_AGENT: String
            get() = "SimpleMusic/${BuildConfig.VERSION_NAME} (https://github.com/maxtoxqui/SimpleMusic_Android)"

        private val PAREN_DECORATION_REGEX = Regex(
            """\s*[(\[]\s*(?:\d{4}\s+)?(?:remaster(?:ed)?|deluxe|bonus|expanded|anniversary|mono|stereo|live|version|edition|radio edit|feat\.?|ft\.?)[^)\]]*[)\]]""",
            RegexOption.IGNORE_CASE,
        )
        private val INLINE_FEAT_REGEX = Regex(
            """\s+(?:feat\.?|ft\.?)\s+.+$""",
            RegexOption.IGNORE_CASE,
        )
        private val DASH_EDITION_REGEX = Regex(
            """\s*-\s*(?:\d{4}\s+)?(?:remaster(?:ed)?|deluxe|expanded|mono|stereo|single|radio edit).*$""",
            RegexOption.IGNORE_CASE,
        )
        private val COMBINING_MARKS_REGEX = Regex("""\p{Mn}+""")
        private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")

        internal fun stripDecorations(input: String): String {
            var cleaned = input
            cleaned = PAREN_DECORATION_REGEX.replace(cleaned, "")
            cleaned = INLINE_FEAT_REGEX.replace(cleaned, "")
            cleaned = DASH_EDITION_REGEX.replace(cleaned, "")
            return cleaned.trim().ifEmpty { input.trim() }
        }

        internal fun normalize(input: String): String {
            val stripped = stripDecorations(input)
            val decomposed = Normalizer.normalize(stripped, Normalizer.Form.NFD)
            val ascii = COMBINING_MARKS_REGEX.replace(decomposed, "").lowercase(Locale.US)
            return NON_ALNUM_REGEX.replace(ascii, " ").trim()
        }

        /**
         * Ranks LRCLIB search candidates by duration proximity, synced lyrics availability,
         * and normalized title/artist match.
         */
        internal fun selectBestCandidate(
            candidates: List<LrclibRecordDto>,
            targetTitle: String,
            targetArtist: String,
            targetDurationSec: Int?,
        ): LrclibRecordDto? {
            if (candidates.isEmpty()) return null
            val usable = candidates.filter {
                !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() || it.instrumental
            }
            if (usable.isEmpty()) return null

            val normTargetTitle = normalize(targetTitle)
            val normTargetArtist = normalize(targetArtist)

            return usable.maxByOrNull { dto ->
                var score = 0

                // Content quality preference: synced > plain > instrumental
                score += when {
                    !dto.syncedLyrics.isNullOrBlank() -> 100
                    !dto.plainLyrics.isNullOrBlank() -> 50
                    dto.instrumental -> 10
                    else -> 0
                }

                // Title & artist match bonus
                val normTitle = dto.trackName?.let(::normalize).orEmpty()
                val normArtist = dto.artistName?.let(::normalize).orEmpty()
                if (normTitle.isNotEmpty() && normTargetTitle.isNotEmpty()) {
                    when {
                        normTitle == normTargetTitle -> score += 60
                        normTitle.contains(normTargetTitle) || normTargetTitle.contains(normTitle) -> score += 25
                    }
                }
                if (normArtist.isNotEmpty() && normTargetArtist.isNotEmpty()) {
                    when {
                        normArtist == normTargetArtist -> score += 50
                        normArtist.contains(normTargetArtist) || normTargetArtist.contains(normArtist) -> score += 20
                    }
                }

                // Duration proximity
                val candidateDuration = dto.duration
                if (targetDurationSec != null && targetDurationSec > 0 && candidateDuration != null && candidateDuration > 0.0) {
                    val delta = abs(candidateDuration - targetDurationSec.toDouble())
                    score += when {
                        delta <= 5.0 -> 80
                        delta <= 15.0 -> 40
                        delta <= 25.0 -> 0
                        else -> -90
                    }
                }

                score
            }
        }
    }
}
