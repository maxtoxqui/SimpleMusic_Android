package com.simpleopen.music.ui.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.glance.appwidget.updateAll
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object WidgetStateUpdater {

    private const val ARTWORK_FILE_NAME = "widget_art.jpg"
    private const val ARTWORK_TEMP_FILE_NAME = "widget_art.jpg.tmp"
    private const val ARTWORK_SIZE_PX = 256
    private val teardownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updateMutex = Mutex()

    fun markStopped(context: Context) {
        val appContext = context.applicationContext
        teardownScope.launch {
            updateMutex.withLock {
                val previous = WidgetStateStore.load(appContext)
                if (previous.isPlaying) {
                    WidgetStateStore.save(appContext, previous.copy(isPlaying = false))
                }
                runCatching { SimpleMusicWidget().updateAll(appContext) }
            }
        }
    }

    suspend fun update(
        context: Context,
        title: String,
        artist: String,
        album: String,
        qualityLabel: String,
        isPlaying: Boolean,
        hasTrack: Boolean,
        artworkUri: String?,
    ) = withContext(Dispatchers.IO) {
        updateMutex.withLock {
            val previous = WidgetStateStore.load(context)
            val artFile = File(context.filesDir, ARTWORK_FILE_NAME)

            val resolvedArtPath = when {
                !hasTrack || artworkUri.isNullOrBlank() -> {
                    if (artFile.exists()) artFile.delete()
                    null
                }

                artworkUri == previous.artworkUri && artFile.exists() -> {
                    artFile.absolutePath
                }

                else -> {
                    saveDownsampledArtwork(context, artworkUri, artFile)
                }
            }

            WidgetStateStore.save(
                context,
                WidgetPlaybackSnapshot(
                    title = title,
                    artist = artist,
                    album = album,
                    qualityLabel = qualityLabel,
                    isPlaying = isPlaying,
                    hasTrack = hasTrack,
                    artworkUri = artworkUri,
                    artworkFilePath = resolvedArtPath,
                ),
            )

            runCatching { SimpleMusicWidget().updateAll(context) }
        }
    }

    private suspend fun saveDownsampledArtwork(
        context: Context,
        artworkUri: String,
        outFile: File,
    ): String? = runCatching {
        val loader = SingletonImageLoader.get(context)
        val request = ImageRequest.Builder(context)
            .data(artworkUri)
            .size(ARTWORK_SIZE_PX, ARTWORK_SIZE_PX)
            .allowHardware(false)
            .build()
        val result = loader.execute(request)
        if (result is SuccessResult) {
            val bmp = result.image.toBitmap()
            val scaled = if (bmp.width > ARTWORK_SIZE_PX || bmp.height > ARTWORK_SIZE_PX) {
                Bitmap.createScaledBitmap(bmp, ARTWORK_SIZE_PX, ARTWORK_SIZE_PX, true)
            } else {
                bmp
            }
            val tmpFile = File(outFile.parentFile, ARTWORK_TEMP_FILE_NAME)
            try {
                FileOutputStream(tmpFile).use { stream ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 85, stream)
                }
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
            } finally {
                if (scaled !== bmp) scaled.recycle()
                if (tmpFile.exists()) tmpFile.delete()
            }
            outFile.absolutePath
        } else {
            if (outFile.exists()) outFile.delete()
            null
        }
    }.getOrNull()
}
