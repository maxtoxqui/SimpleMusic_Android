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
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object WidgetStateUpdater {

    private const val ARTWORK_FILE_NAME = "widget_art.jpg"
    private const val ARTWORK_SIZE_PX = 256
    private val teardownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun markStopped(context: Context) {
        val appContext = context.applicationContext
        val previous = WidgetStateStore.load(appContext)
        if (previous.isPlaying) {
            WidgetStateStore.save(appContext, previous.copy(isPlaying = false))
        }
        teardownScope.launch {
            runCatching { SimpleMusicWidget().updateAll(appContext) }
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
            FileOutputStream(outFile).use { stream ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            }
            if (scaled !== bmp) scaled.recycle()
            outFile.absolutePath
        } else {
            if (outFile.exists()) outFile.delete()
            null
        }
    }.getOrNull()
}
