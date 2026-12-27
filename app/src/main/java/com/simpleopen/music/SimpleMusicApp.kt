package com.simpleopen.music

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.simpleopen.music.data.cache.MetadataCacheManager
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.network.NetworkStateMonitor
import com.simpleopen.music.domain.model.AppPreferences
import com.simpleopen.music.domain.model.MetadataNetworkPolicy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

@HiltAndroidApp
class SimpleMusicApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    @Inject
    lateinit var networkStateMonitor: NetworkStateMonitor

    @Inject
    lateinit var okHttpClient: OkHttpClient

    @Inject
    lateinit var serverReachabilityMonitor: com.simpleopen.music.data.remote.subsonic.ServerReachabilityMonitor

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefsLoaded = java.util.concurrent.atomic.AtomicBoolean(false)
    private val metadataPolicyRef = AtomicReference(MetadataNetworkPolicy.WIFI_ONLY)
    private val metadataCacheLimitMbRef = AtomicInteger(AppPreferences.DEFAULT_METADATA_CACHE_LIMIT_MB)

    override fun onCreate() {
        super.onCreate()
        if (::preferencesRepository.isInitialized) {
            appScope.launch {
                preferencesRepository.preferences
                    .map { it.metadataNetworkPolicy to it.metadataCacheLimitMb }
                    .distinctUntilChanged()
                    .collect { (policy, limitMb) ->
                        metadataPolicyRef.set(policy)
                        metadataCacheLimitMbRef.set(limitMb)
                        prefsLoaded.set(true)
                    }
            }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        if (::preferencesRepository.isInitialized && !prefsLoaded.get()) {
            runCatching {
                kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                    val initial = preferencesRepository.getCurrentPreferences()
                    metadataPolicyRef.set(initial.metadataNetworkPolicy)
                    metadataCacheLimitMbRef.set(initial.metadataCacheLimitMb)
                    prefsLoaded.set(true)
                }
            }
        }

        val builder = ImageLoader.Builder(context)

        if (::okHttpClient.isInitialized && ::networkStateMonitor.isInitialized) {
            val gatedClient = okHttpClient.newBuilder()
                .addInterceptor { chain ->
                    val policy = metadataPolicyRef.get()
                    if (!networkStateMonitor.canFetchMetadata(policy)) {
                        throw IOException("Image fetch blocked by metadata network policy: $policy")
                    }
                    chain.proceed(chain.request())
                }
                .build()
            builder.components {
                add(OkHttpNetworkFetcherFactory(callFactory = { gatedClient }))
            }
        }

        val limitMb = metadataCacheLimitMbRef.get()
        val maxDiskBytes = if (limitMb <= 0) {
            UNLIMITED_IMAGE_CACHE_CAP_BYTES
        } else {
            limitMb.toLong() * BYTES_PER_MB
        }
        builder.diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve(MetadataCacheManager.IMAGE_CACHE_DIR_NAME).toOkioPath())
                .maxSizeBytes(maxDiskBytes)
                .build()
        }

        return builder.build()
    }

    companion object {
        private const val BYTES_PER_MB = 1024L * 1024L
        private const val UNLIMITED_IMAGE_CACHE_CAP_BYTES = 2L * 1024L * 1024L * 1024L
    }
}
