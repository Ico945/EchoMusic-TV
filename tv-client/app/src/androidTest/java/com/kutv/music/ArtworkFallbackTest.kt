package com.kutv.music

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kutv.music.ui.AsyncArtwork
import com.kutv.music.ui.theme.LiquidGlassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArtworkFallbackTest {
    @get:Rule val ui = createComposeRule()

    @Test fun missingBrokenAndDefaultCoversDrawTheSameNote() {
        ui.setContent {
            LiquidGlassTheme {
                Row {
                    listOf(null, "android.resource://invalid/0", "https://imge.kugou.com/soft/collection/default.jpg")
                        .forEachIndexed { i, url -> AsyncArtwork(url, Modifier.size(60.dp).testTag("art-$i")) }
                }
            }
        }
        val images = (0..2).map { ui.onNodeWithTag("art-$it").captureToImage().toPixelMap() }
        val note = images.first()
        assertNotEquals(note[2, 2], note[note.width - 3, note.height - 3])
        for (other in images.drop(1)) {
            for (y in 1 until note.height step 3) for (x in 1 until note.width step 3) {
                assertEquals(note[x, y], other[x, y])
            }
        }
    }
}
