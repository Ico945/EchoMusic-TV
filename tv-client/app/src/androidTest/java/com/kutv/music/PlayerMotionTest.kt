package com.kutv.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.core.model.Track
import com.kutv.music.ui.*
import com.kutv.music.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Sample motion between endpoints as well as checking where focus settles. */
class PlayerMotionTest {
    @get:Rule val ui = createComposeRule()
    private val position = MutableStateFlow(0L)
    private val tracks = List(3) { i ->
        Track("row$i", "曲目 $i", listOf("演唱者"), "演示专辑", "", 200_000L, emptyList(), PlaybackSource.Local(""))
    }

    private fun open() {
        val snapshot = PlayerSnapshot(
            currentTrack = tracks.first(), queue = tracks, queueIndex = 0, durationMs = 200_000L,
            lyrics = List(160) { TimedLyricLine(it * 1000L, it * 1000L + 999, "测试行 $it") },
        )
        ui.setContent {
            LiquidGlassTheme {
                NowPlayingScreen(
                    snapshot, tracks.first(), {}, {}, {}, {}, {}, {}, { false }, false, {},
                    positionFlow = position,
                    onOpenCollection = { error("Motion changed the active control") },
                )
            }
        }
        ui.onNodeWithTag("player-play").assertIsFocused()
        ui.onNodeWithTag("player-artist").assertIsDisplayed()
        ui.onNodeWithTag("player-album").assertIsDisplayed()
    }

    @Test fun adjacentLyricAnimatesAndLongSeeksRetargetWithoutTravellingThroughTheList() {
        open()
        fun y(line: Int) = ui.onNodeWithText("测试行 $line").getUnclippedBoundsInRoot().let {
            (it.top.value + it.bottom.value) / 2f
        }
        val centre = y(0)
        val below = y(1)
        ui.mainClock.autoAdvance = false
        try {
            position.value = 1000L
            ui.mainClock.advanceTimeBy(128)
            val middle = y(1)
            assertTrue("Expected an intermediate frame: $centre < $middle < $below", middle > centre + 1 && middle < below - 1)
            position.value = 0L
            ui.mainClock.advanceTimeBy(112)
            val reversed = y(1)
            assertTrue("Expected a smooth reversal: $middle < $reversed < $below", reversed > middle && reversed < below)
            position.value = 1000L
            ui.mainClock.advanceTimeBy(320)
            assertEquals(centre, y(1), 1.5f)
            position.value = 147_000L
            ui.mainClock.advanceTimeBy(96)
            ui.onNodeWithText("测试行 147").assertIsDisplayed()
            position.value = 5000L
            ui.mainClock.advanceTimeBy(400)
            assertEquals(centre, y(5), 1.5f)
            ui.onNodeWithTag("player-play").assertIsFocused()
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun queueCanCloseAndReopenMidAnimationWithOnlyOneFocusOwner() {
        open()
        fun toggle() = ui.onNodeWithTag("player-queue").performClick()
        fun row() = ui.onNodeWithTag("track-row0")
        ui.mainClock.autoAdvance = false
        try {
            toggle()
            ui.mainClock.advanceTimeBy(64)
            row().assertIsFocused()
            val entering = row().getUnclippedBoundsInRoot().left.value
            ui.onNodeWithTag("player-lyrics").assertDoesNotExist()
            toggle()
            ui.mainClock.advanceTimeBy(64)
            row().assertDoesNotExist()
            ui.onNodeWithTag("player-queue").assertIsFocused()
            ui.onNodeWithTag("player-lyrics").assertExists()
            toggle()
            ui.mainClock.advanceTimeBy(320)
            row().assertIsFocused()
            assertTrue(entering > row().getUnclippedBoundsInRoot().left.value)
            ui.onAllNodes(isFocused() and hasAnyAncestor(isDialog())).assertCountEquals(1)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun reversingTabMotionMovesOnlyTheIncomingPage() {
        var destination by mutableStateOf(TopDestination.HOME)
        ui.setContent {
            LiquidGlassTheme {
                AppShell(remember { ShellFocus() }, destination, destination,
                    {}, null, false, 0L, 0L, false, "登录", {}, {}, {}, {}, {}) {
                    Box(Modifier.fillMaxSize().testTag("content"))
                }
            }
        }
        fun left(tag: String) = ui.onNodeWithTag(tag).getUnclippedBoundsInRoot().left.value
        val start = left("content")
        val nav = left("top-nav-HOME")
        ui.mainClock.autoAdvance = false
        try {
            destination = TopDestination.DISCOVER
            ui.mainClock.advanceTimeBy(64)
            assertTrue(left("content") > start)
            assertEquals(nav, left("top-nav-HOME"), 0.5f)
            destination = TopDestination.HOME
            ui.mainClock.advanceTimeBy(64)
            assertTrue(left("content") < start)
            ui.mainClock.advanceTimeBy(250)
            assertEquals(start, left("content"), 0.5f)
            ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }
}
