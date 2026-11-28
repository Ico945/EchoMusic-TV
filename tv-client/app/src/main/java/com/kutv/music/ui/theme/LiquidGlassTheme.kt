package com.kutv.music.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Appearance(val label: String) { DARK("深色"), LIGHT("浅色"), SYSTEM("跟随系统") }

@Immutable
data class GlassColors(val dark: Boolean) {
    val base = Color(if (dark) TvDesignTokens.BG_DEEP else TvDesignTokens.LIGHT_BASE)
    val ink = if (dark) Color.White else Color(TvDesignTokens.LIGHT_INK)
    val secondary = ink.copy(alpha = if (dark) .78f else .80f)
    val accent = Color(if (dark) 0xFFFFB4A7 else 0xFF913B38)
    val ring = Color.White.copy(alpha = if (dark) .84f else .98f)
    val solid = Color.White.copy(alpha = if (dark) .16f else .92f)
    val shadow = Color(if (dark) 0xFFBBC5D2 else 0xFF333840)
    val top = Color.White.copy(alpha = if (dark) .13f else .72f)
    val bottom = if (dark) Color(0x5020222A) else Color(0xB9D8E0EC)
    val edge = if (dark) Color.White.copy(alpha = .35f) else Color.White.copy(alpha = .94f)
    val edgeEnd = if (dark) Color.White.copy(alpha = .08f) else Color(0x48496383)
}

private val LocalColors = staticCompositionLocalOf { GlassColors(true) }
val glass: GlassColors @Composable get() = LocalColors.current
val LocalAppearance = compositionLocalOf { Appearance.DARK }
val LocalSetAppearance = staticCompositionLocalOf<(Appearance) -> Unit> { {} }

@Composable
fun LiquidGlassTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("native-appearance", 0) }
    var appearance by remember { mutableStateOf(
        Appearance.entries.find { it.name == prefs.getString("mode", null) } ?: Appearance.DARK
    ) }
    val isDark = when (appearance) {
        Appearance.DARK -> true
        Appearance.LIGHT -> false
        Appearance.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = remember(isDark) { GlassColors(isDark) }
    val scheme = remember(colors) {
        if (isDark) darkColorScheme(background = colors.base, onBackground = colors.ink, onSurface = colors.ink)
        else lightColorScheme(background = colors.base, onBackground = colors.ink, onSurface = colors.ink)
    }
    CompositionLocalProvider(LocalColors provides colors, LocalAppearance provides appearance,
        LocalSetAppearance provides { choice -> appearance = choice; prefs.edit().putString("mode", choice.name).apply() }) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

private val fallback = listOf(Color(0xFF688CB5), Color(0xFFC38E80), Color(0xFF8178AC))

/** Quantise a small thumbnail and keep the most frequent visually distinct colours. */
private fun swatches(pixels: IntArray): List<Color> {
    val histogram = IntArray(4096)
    for (pixel in pixels) {
        if (pixel ushr 24 < 128) continue
        val r = pixel ushr 20 and 15
        val g = pixel ushr 12 and 15
        val b = pixel ushr 4 and 15
        if (maxOf(r,g,b) > 2 && minOf(r,g,b) < 14) histogram[r * 256 + g * 16 + b]++
    }
    val chosen = mutableListOf<Color>()
    for (bin in histogram.indices.filter { histogram[it] > 0 }.sortedByDescending { histogram[it] }) {
        val color = Color((bin shr 8) / 15f, (bin shr 4 and 15) / 15f, (bin and 15) / 15f)
        if (chosen.all { kotlin.math.abs(it.red-color.red) + kotlin.math.abs(it.green-color.green) +
                    kotlin.math.abs(it.blue-color.blue) > .36f }) chosen.add(color)
        if (chosen.size == 3) break
    }
    return if (chosen.isEmpty()) fallback else List(3) { chosen[it % chosen.size] }
}

@Composable
internal fun albumPalette(artwork: String?): List<Color> {
    val context = LocalContext.current
    val target by produceState(fallback, artwork) {
        value = if (artwork.isNullOrBlank()) fallback else withContext(Dispatchers.IO) {
            val result = context.imageLoader.execute(ImageRequest.Builder(context).data(artwork)
                .size(32, 32).allowHardware(false).build())
            val bmp = result.drawable?.toBitmap(32, 32) ?: return@withContext fallback
            val pixels = IntArray(1024)
            bmp.getPixels(pixels, 0, 32, 0, 0, 32, 32)
            swatches(pixels)
        }
    }
    return target
}

internal val LocalAlbumAccent = compositionLocalOf { fallback.first() }

@Composable
internal fun AmbientBackground(target: List<Color>) {
    val spec = tween<Color>(TvDesignTokens.AMBIENT_TRANSITION_MS)
    val first = animateColorAsState(target[0], spec, label = "artwork-left")
    val second = animateColorAsState(target[1], spec, label = "artwork-right")
    val third = animateColorAsState(target[2], spec, label = "artwork-bottom")
    val colors = glass
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        drawRect(colors.base)
        val opacity = if (colors.dark) .39f else .23f
        fun bloom(color: Color, x: Float, y: Float, radius: Float) {
            drawRect(Brush.radialGradient(listOf(color.copy(alpha = opacity), color.copy(alpha = 0f)),
                Offset(size.width*x, size.height*y), size.width*radius))
        }
        bloom(first.value, .09f, .11f, .72f)
        bloom(second.value, .89f, .20f, .56f)
        bloom(third.value, .52f, 1.1f, .53f)
    }
}
