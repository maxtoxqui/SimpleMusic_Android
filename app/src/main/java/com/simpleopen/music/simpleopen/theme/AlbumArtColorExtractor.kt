package com.simpleopen.music.simpleopen.theme

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlin.math.abs

/**
 * Extracts accessible Material 3 seed palettes from current album art while strictly preserving
 * pure `#000000` AMOLED surfaces when [ThemeMode.AMOLED] is active.
 */
object AlbumArtColorExtractor {

    private val seedCache = LruCache<String, Int>(64)

    fun extractSeedColor(bitmap: Bitmap): Color? {
        val palette = Palette.from(bitmap)
            .maximumColorCount(16)
            .generate()
        val swatch = palette.vibrantSwatch
            ?: palette.lightVibrantSwatch
            ?: palette.mutedSwatch
            ?: palette.dominantSwatch
            ?: return null
        return Color(swatch.rgb)
    }

    suspend fun loadSeedColor(context: Context, artworkUri: String?): Color? {
        if (artworkUri.isNullOrBlank()) return null
        seedCache.get(artworkUri)?.let { return Color(it) }

        return runCatching {
            val loader = SingletonImageLoader.get(context)
            val request = ImageRequest.Builder(context)
                .data(artworkUri)
                .size(128, 128)
                .allowHardware(false)
                .build()
            val result = loader.execute(request)
            if (result is SuccessResult) {
                val bitmap = result.image.toBitmap()
                val seed = extractSeedColor(bitmap)
                if (seed != null) {
                    seedCache.put(artworkUri, seed.toArgb())
                }
                seed
            } else {
                null
            }
        }.getOrNull()
    }

    fun buildColorSchemeFromSeed(
        seedColor: Color,
        useDark: Boolean,
        isAmoled: Boolean,
    ): ColorScheme {
        val baseHsl = colorToHsl(seedColor)
        val primaryHue = baseHsl[0]
        val baseSat = baseHsl[1].coerceIn(0.32f, 0.78f)
        val secondaryHue = (primaryHue + 30f) % 360f
        val tertiaryHue = (primaryHue + 60f) % 360f

        val baseScheme = when {
            isAmoled -> AmoledColorScheme
            useDark -> DarkColorScheme
            else -> LightColorScheme
        }

        val styled = if (useDark) {
            baseScheme.copy(
                primary = hslToColor(primaryHue, baseSat.coerceAtMost(0.75f), 0.78f),
                onPrimary = hslToColor(primaryHue, baseSat, 0.16f),
                primaryContainer = hslToColor(primaryHue, baseSat * 0.85f, 0.28f),
                onPrimaryContainer = hslToColor(primaryHue, baseSat * 0.75f, 0.91f),
                secondary = hslToColor(secondaryHue, (baseSat * 0.72f).coerceAtLeast(0.28f), 0.76f),
                onSecondary = hslToColor(secondaryHue, baseSat * 0.72f, 0.17f),
                secondaryContainer = hslToColor(secondaryHue, baseSat * 0.65f, 0.27f),
                onSecondaryContainer = hslToColor(secondaryHue, baseSat * 0.65f, 0.90f),
                tertiary = hslToColor(tertiaryHue, (baseSat * 0.68f).coerceAtLeast(0.28f), 0.78f),
                onTertiary = hslToColor(tertiaryHue, baseSat * 0.68f, 0.18f),
                tertiaryContainer = hslToColor(tertiaryHue, baseSat * 0.60f, 0.28f),
                onTertiaryContainer = hslToColor(tertiaryHue, baseSat * 0.60f, 0.90f),
            )
        } else {
            baseScheme.copy(
                primary = hslToColor(primaryHue, baseSat, 0.38f),
                onPrimary = Color.White,
                primaryContainer = hslToColor(primaryHue, baseSat * 0.70f, 0.89f),
                onPrimaryContainer = hslToColor(primaryHue, baseSat, 0.14f),
                secondary = hslToColor(secondaryHue, (baseSat * 0.72f).coerceAtLeast(0.28f), 0.36f),
                onSecondary = Color.White,
                secondaryContainer = hslToColor(secondaryHue, baseSat * 0.62f, 0.88f),
                onSecondaryContainer = hslToColor(secondaryHue, baseSat * 0.72f, 0.14f),
                tertiary = hslToColor(tertiaryHue, (baseSat * 0.68f).coerceAtLeast(0.28f), 0.40f),
                onTertiary = Color.White,
                tertiaryContainer = hslToColor(tertiaryHue, baseSat * 0.60f, 0.89f),
                onTertiaryContainer = hslToColor(tertiaryHue, baseSat * 0.68f, 0.15f),
            )
        }

        return if (isAmoled) {
            styled.copy(
                background = AmoledBlack,
                surface = AmoledBlack,
                surfaceVariant = AmoledSurfaceVariant,
                surfaceContainerLowest = AmoledBlack,
                surfaceContainerLow = AmoledSurfaceContainerLow,
                surfaceContainer = AmoledSurfaceContainer,
                surfaceContainerHigh = AmoledSurfaceContainerHigh,
                surfaceContainerHighest = AmoledSurfaceContainerHighest,
            )
        } else {
            styled
        }
    }

    internal fun colorToHsl(color: Color): FloatArray {
        val r = color.red
        val g = color.green
        val b = color.blue
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val l = (max + min) / 2f
        val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
        val h = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta + 6f) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    internal fun hslToColor(hue: Float, saturation: Float, lightness: Float): Color {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val l = lightness.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }
}
