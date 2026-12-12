package com.kutv.music

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.Track
import com.kutv.music.ui.*
import com.kutv.music.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class TrackRowMotionTest {
    @get:Rule val ui = createComposeRule()

    private val tracks = List(25) { i ->
        Track("row-$i", "曲目 $i", listOf("演唱者"), "", "", 180_000L + i * 1000,
            emptyList(), PlaybackSource.Local(""))
    }

    private fun openList(video: CompletableDeferred<String?> = CompletableDeferred(null)) {
        ui.setContent {
            LiquidGlassTheme {
                CompositionLocalProvider(LocalSongActions provides remember {
                    SongActions(emptySet(), {}, {}, {}, findVideo = { video.await() })
                }) {
                    AppShell(remember { ShellFocus() }, TopDestination.HOME, TopDestination.HOME,
                        {}, null, false, 0, 0, false, "登录", {}, {}, {}, {}, {}) {
                        SongList("歌单", tracks) { _, _ -> error("Browsing should not play a track") }
                    }
                }
            }
        }
        ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
    }

    private fun row(i: Int) = ui.onNodeWithTag("track-row-$i")
    private fun move(key: Key) = ui.onNode(isFocused()).performKeyInput { pressKey(key) }

    @Test fun selectionAndLateVideoKeepTheDurationAndRowStill() {
        val video = CompletableDeferred<String?>()
        openList(video)
        fun duration() = ui.onNodeWithText("3:00", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val time = duration()
        val bounds = row(0).getUnclippedBoundsInRoot()
        move(Key.DirectionDown)
        row(0).assertIsFocused()
        assertEquals(time, duration())
        assertEquals(bounds, row(0).getUnclippedBoundsInRoot())
        ui.mainClock.advanceTimeBy(700)
        video.complete("mv")
        ui.waitUntil(3000) {
            ui.onAllNodesWithContentDescription("播放 MV").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(time, duration())
        assertEquals(bounds, row(0).getUnclippedBoundsInRoot())
        move(Key.DirectionRight)
        ui.onNodeWithTag("favorite-row-0").assertIsFocused()
        move(Key.DirectionDown)
        row(1).assertIsFocused()
        assertEquals(time, duration())
        assertEquals(bounds, row(0).getUnclippedBoundsInRoot())
    }

    @Test fun longListKeepsTheNextTrackInViewInBothDirections() {
        openList()
        repeat(11) { move(Key.DirectionDown) }
        row(10).assertIsFocused()
        val viewport = ui.onNode(hasScrollAction()).getUnclippedBoundsInRoot()
        val below = row(11).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Next track below viewport: $below", below.bottom <= viewport.bottom)
        repeat(6) { move(Key.DirectionUp) }
        row(4).assertIsFocused()
        val above = row(3).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Previous track above viewport: $above", above.top >= viewport.top)
    }

    @Test fun longPressOpensTheMenuWithoutPlayingTheSong() {
        openList()
        move(Key.DirectionDown)
        row(0).assertIsFocused()
        row(0).performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(900)
            keyUp(Key.DirectionCenter)
        }
        ui.onNodeWithText("立即播放").assertIsDisplayed()
    }

    @Test fun previousOutlineIsGoneOnTheFirstFrameAfterMoving() {
        openList()
        // Sample the top edge away from moving artwork, text and inline controls.
        fun topEdge(): Color {
            val image = row(0).captureToImage()
            return image.toPixelMap()[image.width / 2, 0]
        }
        val idle = topEdge()
        move(Key.DirectionDown)
        row(0).assertIsFocused()
        ui.mainClock.advanceTimeBy(250)
        assertTrue("Expected the focused outline", topEdge() != idle)
        ui.mainClock.autoAdvance = false
        try {
            move(Key.DirectionDown)
            ui.mainClock.advanceTimeByFrame()
            row(1).assertIsFocused()
            assertEquals(idle, topEdge())
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun quickReversalLeavesOnlyTheDestinationActions() {
        openList()
        move(Key.DirectionDown)
        row(0).assertIsFocused()
        ui.mainClock.autoAdvance = false
        try {
            var previous = 0
            for (i in listOf(1, 2, 3, 2, 1, 0)) {
                move(if (i > previous) Key.DirectionDown else Key.DirectionUp)
                previous = i
                ui.mainClock.advanceTimeBy(48)
                row(i).assertIsFocused()
                ui.onNodeWithTag("favorite-row-$i").assertExists()
                ui.onAllNodesWithContentDescription("收藏").assertCountEquals(1)
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }
}
