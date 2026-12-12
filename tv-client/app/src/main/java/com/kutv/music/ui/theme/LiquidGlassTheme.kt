package com.kutv.music.ui.theme

import android.annotation.SuppressLint
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class FontScale(val label: String, val factor: Float) {
    STANDARD("标准", 1.0f),
    LARGE("偏大", 1.12f),
    EXTRA_LARGE("超大", 1.24f),
}

@Immutable
data class PlaybackHighlight(
    val currentTrackId: String? = null,
    val currentTrackHash: String? = null,
    val isPlaying: Boolean = false,
) {
    fun matches(track: com.kutv.music.core.model.Track): Boolean {
        if (currentTrackId != null && currentTrackId == track.id) return true
        val activeHash = currentTrackHash?.takeIf(String::isNotBlank) ?: return false
        val trackHash = (track.source as? com.kutv.music.core.model.PlaybackSource.Kugou)
            ?.hash?.takeIf(String::isNotBlank) ?: return false
        return activeHash.equals(trackHash, ignoreCase = true)
    }
}

private val LocalColors = staticCompositionLocalOf { Appearance.DARK.colors(systemDark = true) }
val glass: GlassColors @Composable get() = LocalColors.current
val LocalAppearance = compositionLocalOf { Appearance.DARK }
val LocalSetAppearance = staticCompositionLocalOf<(Appearance) -> Unit> { {} }
val LocalFontScale = compositionLocalOf { FontScale.STANDARD }
val LocalSetFontScale = staticCompositionLocalOf<(FontScale) -> Unit> { {} }
internal val LocalPlaybackHighlight = compositionLocalOf { PlaybackHighlight() }

@OptIn(ExperimentalFoundationApi::class)
internal class TvKeepInViewSpec(private val marginFraction: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (containerSize <= 0f) return 0f
        if (size >= containerSize) return offset
        val margin = (containerSize * marginFraction).coerceIn(0f, ((containerSize - size) / 2f).coerceAtLeast(0f))
        val trailing = offset + size
        return when {
            offset < margin -> offset - margin
            trailing > containerSize - margin -> trailing - (containerSize - margin)
            else -> 0f
        }
    }
}

private val defaultScroll = TvKeepInViewSpec(marginFraction = 0.06f)

@OptIn(ExperimentalFoundationApi::class)
@SuppressLint("UseKtx")
@Composable
fun LiquidGlassTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("native-appearance", 0) }
    var appearance by remember {
        mutableStateOf(
            Appearance.entries.find { it.name == prefs.getString("mode", null) } ?: Appearance.DARK
        )
    }
    var fontScale by remember {
        mutableStateOf(
            FontScale.entries.find { it.name == prefs.getString("fontScale", null) } ?: FontScale.STANDARD
        )
    }
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, fontScale) {
        Density(density = baseDensity.density, fontScale = baseDensity.fontScale * fontScale.factor)
    }
    val colors = appearance.colors(isSystemInDarkTheme())
    val scheme = remember(colors) {
        if (colors.dark) darkColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent,
            background = colors.base, onBackground = colors.ink,
            surface = colors.solid, onSurface = colors.ink,
        ) else lightColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent,
            background = colors.base, onBackground = colors.ink,
            surface = colors.solid, onSurface = colors.ink,
        )
    }
    CompositionLocalProvider(
        LocalColors provides colors,
        LocalAppearance provides appearance,
        LocalSetAppearance provides { choice ->
            appearance = choice
            prefs.edit().putString("mode", choice.name).apply()
        },
        LocalFontScale provides fontScale,
        LocalSetFontScale provides { choice ->
            fontScale = choice
            prefs.edit().putString("fontScale", choice.name).apply()
        },
        LocalDensity provides scaledDensity,
        LocalBringIntoViewSpec provides defaultScroll,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** A Dialog owns another ComposeView, which otherwise resets the app's font scale. */
@Composable
internal fun TvDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    Dialog(onDismissRequest, properties) {
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}

/** Quantise a small thumbnail and keep the most frequent visually distinct colours, filtering muddy grays. */
private fun swatches(pixels: IntArray): List<Color>? {
    val histogram = IntArray(4096)
    for (pixel in pixels) {
        if (pixel ushr 24 < 128) continue
        val r = pixel ushr 20 and 15
        val g = pixel ushr 12 and 15
        val b = pixel ushr 4 and 15
        val hi = maxOf(r, g, b)
        val lo = minOf(r, g, b)
        if (hi > 3 && lo < 13 && (hi - lo) >= 2) {
            histogram[r * 256 + g * 16 + b]++
        }
    }
    val chosen = mutableListOf<Color>()
    for (bin in histogram.indices.filter { histogram[it] > 0 }.sortedByDescending { histogram[it] }) {
        val color = Color((bin shr 8) / 15f, (bin shr 4 and 15) / 15f, (bin and 15) / 15f)
        if (chosen.all {
                kotlin.math.abs(it.red - color.red) +
                    kotlin.math.abs(it.green - color.green) +
                    kotlin.math.abs(it.blue - color.blue) > 0.38f
            }
        ) {
            chosen.add(color)
        }
        if (chosen.size == 3) break
    }
    return if (chosen.isEmpty()) null else List(3) { chosen[it % chosen.size] }
}

private val albumPaletteCache = android.util.LruCache<String, List<Color>>(128)

@Composable
internal fun albumPalette(artwork: String?): List<Color> {
    val context = LocalContext.current
    val key = artwork?.trim()?.takeIf(String::isNotEmpty)
    val cached = remember(key) { key?.let(albumPaletteCache::get) }
    val target by produceState(cached, key) {
        if (key == null) {
            value = null
            return@produceState
        }
        albumPaletteCache.get(key)?.let {
            value = it
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val result = context.imageLoader.execute(
                ImageRequest.Builder(context)
                    .data(key)
                    .size(32, 32)
                    .allowHardware(false)
                    .build()
            )
            val bmp = result.drawable?.toBitmap(32, 32) ?: return@withContext null
            val pixels = IntArray(1024)
            bmp.getPixels(pixels, 0, 32, 0, 0, 32, 32)
            swatches(pixels)?.also { palette -> albumPaletteCache.put(key, palette) }
        }
    }
    return target ?: glass.ambient
}

internal val LocalAlbumAccent = compositionLocalOf { Appearance.DARK.colors(true).ambient.first() }

@Composable
internal fun AmbientBackground(target: List<Color>, stage: Boolean = false) {
    val colors = glass
    // Keep a trace of the selected theme even with a vivid or monochrome cover.
    val tints = remember(colors, target, stage) {
        if (target === colors.ambient) target else target.mapIndexed { index, swatch ->
            swatch.copy(alpha = if (stage) 0.82f else 0.53f).compositeOver(colors.ambient[index])
        }
    }
    val spec = tween<Color>(TvMotion.AmbientMs)
    val first = animateColorAsState(tints[0], spec, label = "artwork-left")
    val second = animateColorAsState(tints[1], spec, label = "artwork-right")
    val third = animateColorAsState(tints[2], spec, label = "artwork-bottom")
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        drawRect(colors.base)
        // Keep the right-hand lyric column quieter than the light behind the record.
        val strength = if (colors.dark) 1f else 0.40f
        fun bloom(color: Color, x: Float, y: Float, radius: Float, opacity: Float) {
            drawRect(
                Brush.radialGradient(
                    listOf(color.copy(alpha = opacity * strength), color.copy(alpha = 0f)),
                    Offset(size.width * x, size.height * y),
                    size.width * radius,
                )
            )
        }
        if (stage) {
            bloom(first.value, 0.22f, 0.24f, 0.54f, 0.55f)
            bloom(second.value, 0.56f, 1.12f, 0.64f, 0.30f)
            bloom(third.value, 0.98f, -0.08f, 0.58f, 0.24f)
        } else {
            bloom(first.value, 0.04f, 0.02f, 0.66f, 0.31f)
            bloom(second.value, 0.95f, 0.04f, 0.52f, 0.24f)
            bloom(third.value, 0.48f, 1.14f, 0.64f, 0.20f)
        }
    }
}
