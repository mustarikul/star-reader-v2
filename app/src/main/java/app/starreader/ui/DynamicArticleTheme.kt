package app.starreader.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private val articleSeedCache = LruCache<String, Int>(64)

private fun hslColor(h: Float, s: Float, l: Float): Color {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val lig = l.coerceIn(0f, 1f)
    return Color(ColorUtils.HSLToColor(floatArrayOf(hue, sat, lig)))
}

private suspend fun extractVibrantSeed(context: android.content.Context, url: String): Int? {
    articleSeedCache[url]?.let { return it }
    return withContext(Dispatchers.IO) {
        try {
            val req = ImageRequest.Builder(context)
                .data(url)
                .size(48)
                .allowHardware(false)
                .build()
            val result = context.imageLoader.execute(req)
            val bmp = (result as? SuccessResult)?.image?.toBitmap() ?: return@withContext null
            val scaled = if (bmp.width > 36 || bmp.height > 36) {
                Bitmap.createScaledBitmap(bmp, 28, 28, true)
            } else {
                bmp
            }
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)

            val weights = FloatArray(24)
            val rs = FloatArray(24)
            val gs = FloatArray(24)
            val bs = FloatArray(24)
            val hsl = FloatArray(3)
            var sumR = 0f
            var sumG = 0f
            var sumB = 0f
            var count = 0

            for (px in pixels) {
                val a = (px ushr 24) and 0xFF
                if (a < 180) continue
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                sumR += r; sumG += g; sumB += b; count++

                ColorUtils.RGBToHSL(r, g, b, hsl)
                val l = hsl[2]
                val s = hsl[1]
                if (l < 0.14f || l > 0.88f || s < 0.14f) continue
                val bin = ((hsl[0] / 15f).toInt()).coerceIn(0, 23)
                val w = s.pow(1.35f) * max(0.15f, 1f - abs(l - 0.5f) / 0.52f)
                weights[bin] += w
                rs[bin] += r * w
                gs[bin] += g * w
                bs[bin] += b * w
            }

            var best = 0
            for (i in 1 until 24) {
                if (weights[i] > weights[best]) best = i
            }

            val seed = if (weights[best] > 0.35f) {
                val w = weights[best]
                android.graphics.Color.rgb((rs[best] / w).toInt(), (gs[best] / w).toInt(), (bs[best] / w).toInt())
            } else if (count > 0) {
                android.graphics.Color.rgb((sumR / count).toInt(), (sumG / count).toInt(), (sumB / count).toInt())
            } else {
                return@withContext null
            }

            articleSeedCache.put(url, seed)
            seed
        } catch (_: Exception) {
            null
        }
    }
}

private fun tonalSchemeFromSeed(seedInt: Int, dark: Boolean, amoled: Boolean): ColorScheme {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seedInt, hsl)
    val h = hsl[0]
    val pSat = min(0.78f, max(0.38f, hsl[1]))
    val secH = (h + 14f) % 360f
    val terH = (h + 52f) % 360f
    val nSat = min(0.24f, max(0.10f, pSat * 0.28f))

    return if (dark) {
        darkColorScheme(
            primary = hslColor(h, min(0.82f, pSat + 0.08f), 0.80f),
            onPrimary = hslColor(h, pSat, 0.18f),
            primaryContainer = hslColor(h, pSat * 0.85f, 0.29f),
            onPrimaryContainer = hslColor(h, pSat, 0.91f),
            secondary = hslColor(secH, min(0.42f, pSat * 0.55f), 0.80f),
            onSecondary = hslColor(secH, 0.28f, 0.20f),
            secondaryContainer = hslColor(secH, 0.28f, 0.26f),
            onSecondaryContainer = hslColor(secH, 0.45f, 0.90f),
            tertiary = hslColor(terH, 0.60f, 0.78f),
            onTertiary = hslColor(terH, 0.50f, 0.18f),
            tertiaryContainer = hslColor(terH, 0.42f, 0.26f),
            onTertiaryContainer = hslColor(terH, 0.68f, 0.90f),
            background = if (amoled) Color.Black else hslColor(h, nSat, 0.07f),
            onBackground = hslColor(h, 0.18f, 0.92f),
            surface = if (amoled) Color.Black else hslColor(h, nSat, 0.07f),
            onSurface = hslColor(h, 0.18f, 0.92f),
            surfaceVariant = hslColor(h, nSat, 0.24f),
            onSurfaceVariant = hslColor(h, 0.16f, 0.78f),
            outline = hslColor(h, 0.12f, 0.58f),
            outlineVariant = hslColor(h, 0.16f, 0.26f),
            surfaceContainerLowest = if (amoled) Color.Black else hslColor(h, nSat, 0.05f),
            surfaceContainerLow = if (amoled) hslColor(h, nSat, 0.05f) else hslColor(h, nSat, 0.10f),
            surfaceContainer = if (amoled) hslColor(h, nSat, 0.08f) else hslColor(h, nSat, 0.13f),
            surfaceContainerHigh = if (amoled) hslColor(h, nSat, 0.11f) else hslColor(h, nSat, 0.16f),
            surfaceContainerHighest = if (amoled) hslColor(h, nSat, 0.15f) else hslColor(h, nSat, 0.20f),
        )
    } else {
        lightColorScheme(
            primary = hslColor(h, pSat, 0.36f),
            onPrimary = Color.White,
            primaryContainer = hslColor(h, min(0.86f, pSat + 0.10f), 0.90f),
            onPrimaryContainer = hslColor(h, pSat, 0.14f),
            secondary = hslColor(secH, min(0.34f, pSat * 0.45f), 0.38f),
            onSecondary = Color.White,
            secondaryContainer = hslColor(secH, min(0.50f, pSat * 0.60f), 0.91f),
            onSecondaryContainer = hslColor(secH, 0.32f, 0.16f),
            tertiary = hslColor(terH, 0.56f, 0.36f),
            onTertiary = Color.White,
            tertiaryContainer = hslColor(terH, 0.74f, 0.89f),
            onTertiaryContainer = hslColor(terH, 0.60f, 0.14f),
            background = hslColor(h, max(0.16f, nSat), 0.98f),
            onBackground = hslColor(h, 0.20f, 0.12f),
            surface = hslColor(h, max(0.16f, nSat), 0.98f),
            onSurface = hslColor(h, 0.20f, 0.12f),
            surfaceVariant = hslColor(h, nSat + 0.06f, 0.91f),
            onSurfaceVariant = hslColor(h, 0.16f, 0.32f),
            outline = hslColor(h, 0.12f, 0.50f),
            outlineVariant = hslColor(h, 0.20f, 0.84f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = hslColor(h, max(0.18f, nSat), 0.96f),
            surfaceContainer = hslColor(h, max(0.18f, nSat), 0.94f),
            surfaceContainerHigh = hslColor(h, max(0.20f, nSat), 0.91f),
            surfaceContainerHighest = hslColor(h, max(0.20f, nSat), 0.88f),
        )
    }
}

/**
 * Dynamically adapts Material 3 Expressive colors inside the reader to match the opened
 * news thumbnail, with smooth effects-spring transitions.
 */
@Composable
fun DynamicArticleTheme(
    imageUrl: String?,
    darkTheme: Boolean,
    amoled: Boolean,
    content: @Composable (hasDynamicSeed: Boolean, seedColor: Color?) -> Unit,
) {
    val context = LocalContext.current
    val fallback = MaterialTheme.colorScheme
    var seedInt by remember(imageUrl) { mutableStateOf(imageUrl?.let { articleSeedCache[it] }) }

    LaunchedEffect(imageUrl) {
        if (!imageUrl.isNullOrBlank()) {
            val extracted = extractVibrantSeed(context, imageUrl)
            if (extracted != null) seedInt = extracted
        }
    }

    val target = remember(seedInt, darkTheme, amoled, fallback) {
        seedInt?.let { tonalSchemeFromSeed(it, darkTheme, amoled) } ?: fallback
    }
    val spec = ExpressiveMotion.effectsDefault<Color>()

    val primary by animateColorAsState(target.primary, spec, label = "dynPrimary")
    val onPrimary by animateColorAsState(target.onPrimary, spec, label = "dynOnPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, spec, label = "dynPriC")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, spec, label = "dynOnPriC")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, spec, label = "dynSecC")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, spec, label = "dynOnSecC")
    val tertiaryContainer by animateColorAsState(target.tertiaryContainer, spec, label = "dynTerC")
    val onTertiaryContainer by animateColorAsState(target.onTertiaryContainer, spec, label = "dynOnTerC")
    val surface by animateColorAsState(target.surface, spec, label = "dynSurf")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "dynSurfC")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "dynSurfH")
    val surfaceContainerHighest by animateColorAsState(target.surfaceContainerHighest, spec, label = "dynSurfHi")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "dynOnSurf")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "dynOnSurfV")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "dynOutV")

    val animated = target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = surface,
        surface = surface,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        onBackground = onSurface,
        onSurface = onSurface,
        onSurfaceVariant = onSurfaceVariant,
        outlineVariant = outlineVariant,
    )

    MaterialTheme(
        colorScheme = animated,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
    ) {
        content(seedInt != null, seedInt?.let { Color(it) })
    }
}
