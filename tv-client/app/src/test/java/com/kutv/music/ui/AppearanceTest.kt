package com.kutv.music.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.kutv.music.ui.theme.Appearance
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceTest {
    private val themes = Appearance.entries.filterNot { it == Appearance.SYSTEM }

    @Test fun existingPreferencesAndSystemFollowKeepTheirMeaning() {
        assertSame(Appearance.valueOf("DARK").colors(false), Appearance.SYSTEM.colors(true))
        assertSame(Appearance.valueOf("LIGHT").colors(true), Appearance.SYSTEM.colors(false))
        themes.forEach { assertSame(it.colors(true), it.colors(false)) }
    }

    @Test fun lightPalettesKeepLargeAreasBelowTheOldPaperWhite() {
        val light = themes.map { it.colors(false) }.filterNot { it.dark }
        assertTrue(light.size >= 2)
        light.forEach { colors ->
            assertTrue(colors.base.luminance() < 0.56f)
            assertTrue(colors.surfaceRaised.luminance() < 0.70f)
            assertTrue(colors.surfaceFocused.luminance() < 0.77f)
        }
    }

    @Test fun textControlsAndFocusRemainDistinctOnEveryPalette() {
        for (theme in themes) {
            val c = theme.colors(false)
            for (surface in listOf(c.base, c.surfaceRaised.compositeOver(c.base), c.solid)) {
                assertTrue("${theme.name} title", contrast(c.ink, surface) >= 7f)
                assertTrue("${theme.name} description", contrast(c.secondary, surface) >= 4.5f)
                assertTrue("${theme.name} focus", contrast(c.ring, surface) >= 3f)
            }
            assertTrue("${theme.name} selection", contrast(c.onAccent, c.accent) >= 4.5f)
            assertTrue("${theme.name} player", contrast(c.pureControlInk, c.pureControlBg) >= 7f)
        }
    }

    private fun contrast(foreground: Color, background: Color): Float {
        val a = foreground.compositeOver(background).luminance()
        val b = background.luminance()
        return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
    }
}
