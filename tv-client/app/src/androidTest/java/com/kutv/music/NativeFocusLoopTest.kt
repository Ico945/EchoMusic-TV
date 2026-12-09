package com.kutv.music

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.tv.material3.Text
import com.kutv.music.data.ExperienceMusicRepository
import com.kutv.music.ui.*
import com.kutv.music.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeFocusLoopTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun utilityDestinationsOwnSelectionWhileHomeRemainsTheReturnAnchor() {
        val page = androidx.compose.runtime.mutableStateOf(TopDestination.HOME)
        val account = androidx.compose.runtime.mutableStateOf(false)
        ui.setContent {
            LiquidGlassTheme {
                AppShell(remember { ShellFocus() }, TopDestination.HOME, page.value,
                    { page.value = it }, null, false, 0L, 0L, account.value, "登录",
                    { account.value = true }, {}, {}, {}, {}, accountOpen = account.value) { }
            }
        }
        val home = ui.onNodeWithTag("top-nav-HOME")
        home.assertIsSelected()
        for (tag in listOf("search", "settings", "account")) {
            val button = ui.onNodeWithTag("top-nav-$tag")
            button.performClick().assertIsSelected()
            home.assertIsNotSelected()
            for (other in listOf("search", "settings", "account") - tag) {
                ui.onNodeWithTag("top-nav-$other").assertIsNotSelected()
            }
        }
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun crossingTabsCancelsOldTimerAndUtilitiesWaitForConfirmation() {
        val selected = androidx.compose.runtime.mutableStateOf(TopDestination.HOME)
        val history = mutableListOf<TopDestination>()
        ui.setContent {
            LiquidGlassTheme {
                AppShell(remember { ShellFocus() }, selected.value, selected.value,
                    { history.add(it); selected.value = it }, null, false, 0, 0, false, "登录", {}, {}, {}, {}, {}) {}
            }
        }
        ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
        ui.mainClock.autoAdvance = false
        fun right() {
            ui.onNode(isFocused()).performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionRight) }
            ui.mainClock.advanceTimeByFrame()
        }
        right()
        ui.mainClock.advanceTimeBy(80)
        right()
        ui.mainClock.advanceTimeBy(96)
        ui.runOnIdle { org.junit.Assert.assertTrue(history.isEmpty()) }
        ui.mainClock.advanceTimeBy(100)
        ui.runOnIdle { org.junit.Assert.assertEquals(listOf(TopDestination.LIBRARY), history) }
        right()
        ui.mainClock.advanceTimeBy(320)
        ui.onNodeWithTag("top-nav-LIBRARY").assertIsSelected()
        ui.mainClock.autoAdvance = true
    }

    @Test
    fun lastSongClearsDockAndRoundTripsThroughMiniPlayer() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = runBlocking { ExperienceMusicRepository("android.resource://com.kutv.music.debug")
            .newReleases().getOrThrow().first() }
        val tracks = (0..17).map { track.copy(id = "test-$it") }
        ui.setContent {
            LiquidGlassTheme {
                CompositionLocalProvider(LocalSongActions provides SongActions(emptySet(), {}, {}, {})) {
                AppShell(remember { ShellFocus() }, TopDestination.LIBRARY, TopDestination.LIBRARY,
                    {}, track, false, 1_000, 60_000, false, "登录", {}, {}, {}, {}, {}) {
                    SongList("最近播放", tracks) { _, _ -> }
                }
                }
            }
        }
        val last = ui.onNodeWithTag("track-test-17")
        ui.onNodeWithTag("top-nav-LIBRARY").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithTag("track-test-0").assertIsFocused()
        remote.pressDPadRight()
        ui.onNodeWithTag("favorite-test-0").assertIsFocused()
        remote.pressDPadRight()
        ui.onNodeWithContentDescription("播放 MV").assertIsFocused()
        remote.pressDPadRight()
        ui.onNodeWithContentDescription("下一首播放").assertIsFocused()
        remote.pressDPadLeft()
        ui.onNodeWithContentDescription("播放 MV").assertIsFocused()
        remote.pressDPadLeft()
        ui.onNodeWithTag("favorite-test-0").assertIsFocused()
        remote.pressDPadLeft()
        ui.onNodeWithTag("track-test-0").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadDown()
        ui.onNodeWithTag("track-test-1").assertIsFocused()
        ui.onNodeWithTag("favorite-test-0").assertDoesNotExist()
        repeat(16) { remote.pressDPadDown(); ui.waitForIdle() }
        last.assertIsFocused().assertIsDisplayed()
        val mini = ui.onNodeWithTag("mini-player")
        assertTrue(last.getUnclippedBoundsInRoot().bottom < mini.getUnclippedBoundsInRoot().top)
        remote.pressDPadDown()
        mini.assertIsFocused()
        remote.pressDPadUp()
        last.assertIsFocused()
    }
}
