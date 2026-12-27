package com.simpleopen.music.data.cache

import android.content.Context
import coil3.SingletonImageLoader
import com.simpleopen.music.data.local.db.dao.ArtistProfileCacheDao
import com.simpleopen.music.data.local.db.dao.LyricsCacheDao
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages combined metadata & enrichment cache accounting, eviction, and clearing across
 * Room (`artist_profile_cache`, `lyrics_cache`) and Coil's image disk/memory cache.
 */
@Singleton
class MetadataCacheManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val artistProfileCacheDao: ArtistProfileCacheDao,
    private val lyricsCacheDao: LyricsCacheDao,
    private val preferencesRepository: PreferencesRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun getCacheSizeBytes(): Long = withContext(ioDispatcher) {
        val coilDiskBytes = runCatching {
            SingletonImageLoader.get(context).diskCache?.size
        }.getOrNull()
        val imageBytes = if (coilDiskBytes != null) {
            coilDiskBytes + directorySizeBytes(File(context.cacheDir, LEGACY_COIL_CACHE_DIR_NAME))
        } else {
            IMAGE_CACHE_DIRS.sumOf { dirName ->
                directorySizeBytes(File(context.cacheDir, dirName))
            }
        }
        val artistBytes = runCatching { artistProfileCacheDao.estimateSizeBytes() }.getOrDefault(0L)
        val lyricsBytes = runCatching { lyricsCacheDao.estimateSizeBytes() }.getOrDefault(0L)
        (imageBytes + artistBytes + lyricsBytes).coerceAtLeast(0L)
    }

    suspend fun enforceLimitIfNeeded(limitMbOverride: Int? = null) = withContext(ioDispatcher) {
        val limitMb = limitMbOverride ?: preferencesRepository.getCurrentPreferences().metadataCacheLimitMb
        if (limitMb <= 0) return@withContext // 0 = Unlimited

        val maxBytes = limitMb.toLong() * BYTES_PER_MB
        var totalBytes = getCacheSizeBytes()
        if (totalBytes <= maxBytes) return@withContext

        // 1. Remove any leftover legacy coil_cache directory (not managed by the active Coil 3 DiskCache).
        val legacyDir = File(context.cacheDir, LEGACY_COIL_CACHE_DIR_NAME)
        if (legacyDir.exists()) {
            runCatching { legacyDir.deleteRecursively() }
            totalBytes = getCacheSizeBytes()
            if (totalBytes <= maxBytes) return@withContext
        }

        // 2. Evict oldest cached artist profiles and lyrics rows first (preserving journaled image cache).
        var evictedRows = true
        while (totalBytes > maxBytes && evictedRows) {
            evictedRows = false
            val oldestArtists = runCatching { artistProfileCacheDao.getOldestArtistIds(EVICT_BATCH_SIZE) }
                .getOrDefault(emptyList())
            if (oldestArtists.isNotEmpty()) {
                runCatching { artistProfileCacheDao.deleteByArtistIds(oldestArtists) }
                evictedRows = true
            }
            val oldestLyrics = runCatching { lyricsCacheDao.getOldestTrackIds(EVICT_BATCH_SIZE) }
                .getOrDefault(emptyList())
            if (oldestLyrics.isNotEmpty()) {
                runCatching { lyricsCacheDao.deleteByTrackIds(oldestLyrics) }
                evictedRows = true
            }
            totalBytes = getCacheSizeBytes()
        }

        // 3. If active Coil DiskCache alone still exceeds the user's cap, clear it cleanly via Coil's API
        //    rather than deleting individual files behind DiskLruCache's journal.
        if (totalBytes > maxBytes) {
            runCatching {
                SingletonImageLoader.get(context).diskCache?.clear()
            }
        }
    }

    suspend fun clearAllMetadataCache() = withContext(ioDispatcher) {
        runCatching { artistProfileCacheDao.deleteAll() }
        runCatching { lyricsCacheDao.deleteAll() }
        runCatching {
            val loader = SingletonImageLoader.get(context)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        val legacyDir = File(context.cacheDir, LEGACY_COIL_CACHE_DIR_NAME)
        if (legacyDir.exists()) {
            runCatching { legacyDir.deleteRecursively() }
        }
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return runCatching {
            dir.walkTopDown()
                .filter { it.isFile }
                .sumOf { it.length().coerceAtLeast(0L) }
        }.getOrDefault(0L)
    }

    companion object {
        const val IMAGE_CACHE_DIR_NAME = "image_cache"
        private const val LEGACY_COIL_CACHE_DIR_NAME = "coil_cache"
        private const val BYTES_PER_MB = 1024L * 1024L
        private const val EVICT_BATCH_SIZE = 20
        val IMAGE_CACHE_DIRS = listOf(IMAGE_CACHE_DIR_NAME, LEGACY_COIL_CACHE_DIR_NAME)
    }
}
