package com.simpleopen.music.data.remote.metadata

import com.simpleopen.music.BuildConfig
import com.simpleopen.music.domain.model.CommunityTopTrack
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

@Serializable
internal data class ListenBrainzTopRecordingDto(
    @SerialName("recording_mbid")
    val recordingMbid: String? = null,
    @SerialName("recording_name")
    val recordingName: String = "",
    @SerialName("artist_name")
    val artistName: String? = null,
    @SerialName("release_name")
    val releaseName: String? = null,
    @SerialName("total_listen_count")
    val totalListenCount: Long? = null,
    @SerialName("total_user_count")
    val totalUserCount: Long? = null,
)

/**
 * Keyless ListenBrainz popularity client fetching community top recordings for a MusicBrainz artist ID.
 */
@Singleton
class ListenBrainzApiClient internal constructor(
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

    suspend fun getTopRecordingsForArtist(
        artistMbid: String,
        limit: Int = 25,
    ): Result<List<CommunityTopTrack>> = withContext(Dispatchers.IO) {
        val cleanMbid = artistMbid.trim()
        if (cleanMbid.isEmpty()) return@withContext Result.success(emptyList())

        try {
            val url = baseUrl.toHttpUrlOrNull()?.newBuilder()
                ?.addPathSegments("1/popularity/top-recordings-for-artist")
                ?.addPathSegment(cleanMbid)
                ?.build()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid ListenBrainz baseUrl"))
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "application/json")
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (response.code == 404) return@withContext Result.success(emptyList())
                if (!response.isSuccessful) {
                    throw IOException("ListenBrainz returned HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@withContext Result.success(emptyList())
                val rows = json.decodeFromString<List<ListenBrainzTopRecordingDto>>(body)
                val mapped = rows
                    .filter { it.recordingName.isNotBlank() }
                    .sortedByDescending { it.totalListenCount ?: 0L }
                    .take(limit)
                    .map { dto ->
                        CommunityTopTrack(
                            title = dto.recordingName.trim(),
                            albumName = dto.releaseName?.trim()?.takeIf { it.isNotEmpty() },
                            playCount = dto.totalListenCount,
                            listenerCount = dto.totalUserCount,
                            recordingMbid = dto.recordingMbid?.takeIf { it.isNotBlank() },
                        )
                    }
                Result.success(mapped)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.listenbrainz.org"
        private val DEFAULT_USER_AGENT: String
            get() = "SimpleMusic/${BuildConfig.VERSION_NAME} (https://github.com/maxtoxqui/SimpleMusic_Android)"
    }
}
