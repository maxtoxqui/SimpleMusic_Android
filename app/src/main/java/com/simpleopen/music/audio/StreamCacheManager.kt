package com.simpleopen.music.audio

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.simpleopen.music.domain.model.AppPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages a Media3 LRU [SimpleCache] under `cacheDir/audio_stream_cache` for HTTP(S) Subsonic
 * streams while bypassing the cache entirely for local `content://` and `file://` audio URIs.
 */
@Singleton
@OptIn(UnstableApi::class)
class StreamCacheManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val cacheLock = Any()
    private val cacheDirectory: File = File(context.cacheDir, CACHE_DIR_NAME)
    private val databaseProvider: StandaloneDatabaseProvider by lazy {
        StandaloneDatabaseProvider(context)
    }

    @Volatile
    private var currentLimitMb: Int = AppPreferences.DEFAULT_STREAM_CACHE_LIMIT_MB

    private var simpleCache: SimpleCache? = null

    /**
     * Returns a [DataSource.Factory] that routes `http://` and `https://` URIs through the
     * LRU [SimpleCache] backed by [OkHttpDataSource.Factory], while routing local `content://`
     * and `file://` URIs straight through [DefaultDataSource.Factory] with zero caching overhead.
     */
    fun buildCacheDataSourceFactory(okHttpClient: OkHttpClient): DataSource.Factory {
        val localFactory = DefaultDataSource.Factory(context)
        val okHttpFactory = OkHttpDataSource.Factory(okHttpClient)

        return DataSource.Factory {
            val cache = getOrCreateCache()
            val remoteCacheDataSource = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(okHttpFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            val localDataSource = localFactory.createDataSource()
            SchemeRoutingDataSource(
                localDataSource = localDataSource,
                remoteCacheDataSource = remoteCacheDataSource,
            )
        }
    }

    /**
     * Returns the current disk usage of the audio stream cache in bytes.
     */
    fun getCacheSizeBytes(): Long = synchronized(cacheLock) {
        val activeCache = simpleCache
        if (activeCache != null) {
            activeCache.cacheSpace.coerceAtLeast(0L)
        } else {
            directorySizeBytes(cacheDirectory)
        }
    }

    /**
     * Evicts all cached audio stream spans safely without tearing down an active [SimpleCache].
     */
    fun clearCache() = synchronized(cacheLock) {
        val activeCache = simpleCache
        if (activeCache != null) {
            val keys = runCatching { activeCache.keys.toList() }.getOrDefault(emptyList())
            for (key in keys) {
                runCatching { activeCache.removeResource(key) }
            }
        } else if (cacheDirectory.exists()) {
            runCatching { cacheDirectory.deleteRecursively() }
        }
    }

    /**
     * Updates the maximum LRU cache capacity in MiB (e.g., 512, 1024, 2048).
     * Never releases an active [SimpleCache] while ExoPlayer may hold open [CacheDataSource]s;
     * trims cached entries safely if currently above the new cap, and applies the new evictor
     * limit whenever the cache is next created.
     */
    fun updateCacheLimitMb(limitMb: Int) = synchronized(cacheLock) {
        val clampedMb = limitMb.coerceAtLeast(MIN_CACHE_LIMIT_MB)
        if (clampedMb == currentLimitMb) return@synchronized
        currentLimitMb = clampedMb
        val existing = simpleCache ?: return@synchronized
        val maxBytes = clampedMb.toLong() * BYTES_PER_MIB
        if (existing.cacheSpace > maxBytes) {
            val keys = runCatching { existing.keys.toList() }.getOrDefault(emptyList())
            for (key in keys) {
                if (existing.cacheSpace <= maxBytes) break
                runCatching { existing.removeResource(key) }
            }
        }
    }

    private fun getOrCreateCache(): SimpleCache = synchronized(cacheLock) {
        simpleCache ?: createCacheLocked(currentLimitMb).also { simpleCache = it }
    }

    private fun createCacheLocked(limitMb: Int): SimpleCache {
        if (!cacheDirectory.exists()) {
            cacheDirectory.mkdirs()
        }
        val maxBytes = limitMb.toLong() * BYTES_PER_MIB
        return SimpleCache(
            cacheDirectory,
            LeastRecentlyUsedCacheEvictor(maxBytes),
            databaseProvider,
        )
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                total += file.length()
            }
        }
        return total
    }

    private class SchemeRoutingDataSource(
        private val localDataSource: DataSource,
        private val remoteCacheDataSource: DataSource,
    ) : DataSource {

        private var activeDataSource: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            localDataSource.addTransferListener(transferListener)
            remoteCacheDataSource.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val scheme = dataSpec.uri.scheme?.lowercase(Locale.US)
            val target = if (scheme == "http" || scheme == "https") {
                remoteCacheDataSource
            } else {
                localDataSource
            }
            activeDataSource = target
            return target.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            return activeDataSource?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
        }

        override fun getUri(): Uri? = activeDataSource?.uri

        override fun getResponseHeaders(): Map<String, List<String>> =
            activeDataSource?.responseHeaders ?: emptyMap()

        override fun close() {
            val current = activeDataSource
            activeDataSource = null
            current?.close()
        }
    }

    companion object {
        const val CACHE_DIR_NAME = "audio_stream_cache"
        private const val MIN_CACHE_LIMIT_MB = 64
        private const val BYTES_PER_MIB = 1024L * 1024L
    }
}
