package com.kutv.music.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

// Enum names are persisted in native-appearance. Keep DARK, LIGHT and SYSTEM stable.
enum class Appearance(val label: String) {
    DARK("曜石"),
    LIGHT("暖砂"),
    OCEAN("深海"),
    FOREST("松林"),
    DUSK("暮紫"),
    MIST("雾青"),
    SYSTEM("跟随系统");

    fun colors(systemDark: Boolean): GlassColors = when (this) {
        DARK -> obsidian
        LIGHT -> sand
        OCEAN -> ocean
        FOREST -> forest
        DUSK -> dusk
        MIST -> mist
        SYSTEM -> if (systemDark) obsidian else sand
    }
}

/** Both the preview swatch and the full screen use the same palette. */
@Immutable
class GlassColors internal constructor(
    val dark: Boolean,
    val base: Color,
    val solid: Color,
    val ink: Color,
    val accent: Color,
    internal val ambient: List<Color>,
) {
    val secondary = ink.copy(alpha = if (dark) 0.78f else 0.84f)
    val tertiary = ink.copy(alpha = if (dark) 0.63f else 0.74f)
    val accentSoft = accent.copy(alpha = if (dark) 0.16f else 0.12f)
    val onAccent = if (dark) base else surfaceHighlight()

    val danger = Color(if (dark) 0xFFFF827D else 0xFF841D20)
    val dangerSoft = danger.copy(alpha = if (dark) 0.16f else 0.12f)
    val success = Color(if (dark) 0xFF64DCAF else 0xFF0B5136)

    val surfaceQuiet = ink.copy(alpha = if (dark) 0.06f else 0.065f)
    val surfaceRaised = if (dark) ink.copy(alpha = 0.10f) else solid
    val surfaceFocused = if (dark) ink.copy(alpha = 0.115f) else surfaceHighlight()
    val hairline = ink.copy(alpha = if (dark) 0.11f else 0.16f)
    val scrim = if (dark) base.copy(alpha = 0.80f) else ink.copy(alpha = 0.62f)

    val pureControlBg = ink
    val pureControlInk = if (dark) base else surfaceFocused
    val ring = if (dark) ink else accent
    val shadow = if (dark) base else ink.copy(alpha = 0.34f)
    val top = if (dark) ink.copy(alpha = 0.10f) else solid.copy(alpha = 0.96f)
    val bottom = if (dark) solid.copy(alpha = 0.42f).compositeOver(base).copy(alpha = 0.91f)
        else base.copy(alpha = 0.93f)
    val edge = if (dark) ink.copy(alpha = 0.24f) else surfaceFocused.copy(alpha = 0.78f)
    val edgeEnd = ink.copy(alpha = if (dark) 0.06f else 0.21f)

    // Keep the brightest large surface close to the surrounding card, even on focus.
    private fun surfaceHighlight() = Color.White.copy(alpha = 0.21f).compositeOver(solid)
}

private val obsidian = GlassColors(
    dark = true, base = Color(TvDesignTokens.BG_DEEP), solid = Color(0xFF333644),
    ink = Color(0xFFF4F4F7), accent = Color(0xFFFF8377),
    ambient = listOf(Color(0xFF506CAC), Color(0xFFBD6556), Color(0xFF655597)),
)

private val sand = GlassColors(
    dark = false, base = Color(TvDesignTokens.LIGHT_BASE), solid = Color(0xFFD8CEBE),
    ink = Color(TvDesignTokens.LIGHT_INK), accent = Color(0xFF782F20),
    ambient = listOf(Color(0xFFB68551), Color(0xFF99715D), Color(0xFFD1B389)),
)

private val ocean = GlassColors(
    dark = true, base = Color(0xFF09162C), solid = Color(0xFF234364),
    ink = Color(0xFFE8F5FF), accent = Color(0xFF85D9FF),
    ambient = listOf(Color(0xFF168DB7), Color(0xFF5962C0), Color(0xFF146994)),
)

private val forest = GlassColors(
    dark = true, base = Color(0xFF0A211E), solid = Color(0xFF245047),
    ink = Color(0xFFECF5E8), accent = Color(0xFFF0CD82),
    ambient = listOf(Color(0xFF299774), Color(0xFF97A143), Color(0xFF158D8A)),
)

private val dusk = GlassColors(
    dark = true, base = Color(0xFF20132D), solid = Color(0xFF56395E),
    ink = Color(0xFFF6ECFC), accent = Color(0xFFFFABCC),
    ambient = listOf(Color(0xFF9465D9), Color(0xFFD3537B), Color(0xFF6267B0)),
)

private val mist = GlassColors(
    dark = false, base = Color(0xFFADBFBE), solid = Color(0xFFC6D6D3),
    ink = Color(0xFF122629), accent = Color(0xFF08454B),
    ambient = listOf(Color(0xFF418D8D), Color(0xFF698CA7), Color(0xFF71A589)),
)
