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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.graphics.drawable.toBitmap
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Appearance(val label: String) { DARK("深色"), LIGHT("浅色"), SYSTEM("跟随系统") }
enum class FontScale(val label: String, val factor: Float) {
    STANDARD("标准", 1.0f),
    LARGE("偏大", 1.12f),
    EXTRA_LARGE("超大", 1.24f),
}

/**
 * 分层材质语义色板（Acoustic Obsidian · Apple 原生极简质感）。
 * 支持深色主力模式与浅色模式双套高对比度语义角色。
 */
@Immutable
data class GlassColors(val dark: Boolean) {
    val base = Color(if (dark) TvDesignTokens.BG_DEEP else TvDesignTokens.LIGHT_BASE)
    val ink = if (dark) Color.White.copy(alpha = 0.96f) else Color(TvDesignTokens.LIGHT_INK)
    val secondary = if (dark) Color.White.copy(alpha = 0.66f) else Color(0xFF47433E)
    val tertiary = if (dark) Color.White.copy(alpha = 0.42f) else Color(0xFF67615A)

    /** 全局品牌点缀色：深色声学珊瑚红 / 浅色高对比赤陶红 */
    val accent = Color(if (dark) 0xFFFF6B5B else 0xFFC43B31)
    val accentSoft = accent.copy(alpha = if (dark) 0.16f else 0.13f)
    val onAccent = if (dark) Color.White else Color(0xFFFFFBF8)

    /** 语义状态色 */
    val danger = Color(if (dark) 0xFFFF5252 else 0xFFB91C1C)
    val dangerSoft = danger.copy(alpha = if (dark) 0.16f else 0.12f)
    val success = Color(if (dark) 0xFF34D399 else 0xFF157A46)

    /** 分层表面：静默低噪 / 抬升分组 / 聚焦高亮（浅色采用暖纸雾灰，降低电视大屏眩光） */
    val surfaceQuiet = if (dark) Color.White.copy(alpha = 0.055f) else Color(0xFF1F1C18).copy(alpha = 0.065f)
    val surfaceRaised = if (dark) Color.White.copy(alpha = 0.10f) else Color(0xFFEDE9E0)
    val surfaceFocused = if (dark) Color.White.copy(alpha = 0.11f) else Color(0xFFFFFEFC)
    val hairline = if (dark) Color.White.copy(alpha = 0.10f) else Color(0xFF1F1C18).copy(alpha = 0.14f)
    val scrim = if (dark) Color(0xCC06070B) else Color(0x99161412)

    /** 全屏播放页等富色背景下主按钮的高对比纯净色 */
    val pureControlBg = if (dark) Color(0xFFF8F9FA) else Color(0xFF1B1917)
    val pureControlInk = if (dark) Color(0xFF0D0F14) else Color(0xFFFAF8F4)

    /** 浮层液态玻璃（TopNav / MiniPlayer / Dialog / Toast 专用，纯渐变+细描边，禁用实时模糊） */
    val ring = if (dark) Color.White.copy(alpha = 0.90f) else Color(0xFFC94B3E)
    val solid = if (dark) Color.White.copy(alpha = 0.16f) else Color(0xF5F6F3EE)
    val shadow = Color(if (dark) 0xFF040508 else 0x525E5347)
    val top = if (dark) Color.White.copy(alpha = 0.12f) else Color(0xF0F4F1EB)
    val bottom = if (dark) Color(0xAA161A24) else Color(0xE8EAE5DC)
    val edge = if (dark) Color.White.copy(alpha = 0.24f) else Color(0x99FFFFFF)
    val edgeEnd = if (dark) Color.White.copy(alpha = 0.06f) else Color(0x3828231D)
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

private val LocalColors = staticCompositionLocalOf { GlassColors(true) }
val glass: GlassColors @Composable get() = LocalColors.current
val LocalAppearance = compositionLocalOf { Appearance.DARK }
val LocalSetAppearance = staticCompositionLocalOf<(Appearance) -> Unit> { {} }
val LocalFontScale = compositionLocalOf { FontScale.STANDARD }
val LocalSetFontScale = staticCompositionLocalOf<(FontScale) -> Unit> { {} }
internal val LocalPlaybackHighlight = compositionLocalOf { PlaybackHighlight() }

@OptIn(ExperimentalFoundationApi::class)
internal object TvKeepInViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (containerSize <= 0f) return 0f
        if (size >= containerSize) return offset
        val margin = (containerSize * 0.06f).coerceIn(0f, ((containerSize - size) / 2f).coerceAtLeast(0f))
        val trailing = offset + size
        return when {
            offset < margin -> offset - margin
            trailing > containerSize - margin -> trailing - (containerSize - margin)
            else -> 0f
        }
    }
}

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
        LocalBringIntoViewSpec provides TvKeepInViewSpec,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

private val fallback = listOf(Color(0xFF4B6B94), Color(0xFFA8645C), Color(0xFF5D5782))

/** Quantise a small thumbnail and keep the most frequent visually distinct colours, filtering muddy grays. */
private fun swatches(pixels: IntArray): List<Color> {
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
    return if (chosen.isEmpty()) fallback else List(3) { chosen[it % chosen.size] }
}

private val albumPaletteCache = android.util.LruCache<String, List<Color>>(128)

@Composable
internal fun albumPalette(artwork: String?): List<Color> {
    val context = LocalContext.current
    val key = artwork?.trim()?.takeIf(String::isNotEmpty)
    val cached = remember(key) { key?.let(albumPaletteCache::get) }
    val target by produceState(cached ?: fallback, key) {
        if (key == null) {
            value = fallback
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
            val bmp = result.drawable?.toBitmap(32, 32) ?: return@withContext fallback
            val pixels = IntArray(1024)
            bmp.getPixels(pixels, 0, 32, 0, 0, 32, 32)
            swatches(pixels).also { palette ->
                if (palette !== fallback) albumPaletteCache.put(key, palette)
            }
        }
    }
    return target
}

internal val LocalAlbumAccent = compositionLocalOf { fallback.first() }

@Composable
internal fun AmbientBackground(target: List<Color>) {
    val spec = tween<Color>(TvMotion.AmbientMs)
    val first = animateColorAsState(target[0], spec, label = "artwork-left")
    val second = animateColorAsState(target[1], spec, label = "artwork-right")
    val third = animateColorAsState(target[2], spec, label = "artwork-bottom")
    val colors = glass
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        drawRect(colors.base)
        // 克制透明度，呈现静谧呼吸光感，避免过曝影响文字可读性（零 Blur）
        val opacity = if (colors.dark) 0.25f else 0.09f
        fun bloom(color: Color, x: Float, y: Float, radius: Float) {
            drawRect(
                Brush.radialGradient(
                    listOf(color.copy(alpha = opacity), color.copy(alpha = 0f)),
                    Offset(size.width * x, size.height * y),
                    size.width * radius,
                )
            )
        }
        bloom(first.value, 0.12f, 0.12f, 0.70f)
        bloom(second.value, 0.88f, 0.22f, 0.56f)
        bloom(third.value, 0.50f, 1.08f, 0.52f)
    }
}
