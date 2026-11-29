package com.kutv.music

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.kutv.music.core.model.*
import com.kutv.music.data.ExperienceMusicRepository
import com.kutv.music.player.PlaybackQueueRuntime
import com.kutv.music.ui.*
import com.kutv.music.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DailySelectionTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun dailyListPreservesPlaybackUntilPlayAllAndBackRestoresHero() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val model = ui.runOnUiThread {
            ViewModelProvider(ui.activity)[NativeMusicViewModel::class.java].also { it.start() }
        }
        ui.waitUntil(10000) { model.playback.value != null }
        val sample = runBlocking {
            ExperienceMusicRepository("android.resource://${ui.activity.packageName}").newReleases().getOrThrow().first()
        }
        // Playable local recordings exercise Media3 without a personal account or a changing daily feed.
        val songs = (1..30).map { sample.copy(id = "daily-$it", title = "今日曲目 $it") }
        val feed = BrowseFeeds(home = HomeContent(songs.first(), emptyList(),
            listOf(Shelf("daily", "每日推荐", songs, Capability.AVAILABLE))), homeReady = true)
        val facade = model.playback.value!!
        AppGraph.directApi.rememberTracks(songs)
        try {
            ui.runOnUiThread { facade.setPositionUpdatesRequested(true); model.playAll(songs.take(1)) }
            ui.setContent {
                LiquidGlassTheme {
                    AppShell(remember { ShellFocus() }, TopDestination.HOME, TopDestination.HOME,
                        {}, null, false, 0, 0, false, "登录", {}, {}, {}, {}, {}) {
                        BrowseDestination(TopDestination.HOME, feed, model.content, model::play, model::playAll,
                            {}, {}, null)
                    }
                }
            }
            ui.waitUntil(10000) { facade.state.value.let { it.isPlaying && it.positionMs >= 1200 } }
            remote.pressDPadDown()
            ui.onNodeWithTag("daily-hero").assertIsFocused()
            val before = facade.state.value.positionMs
            remote.pressDPadCenter()
            ui.onNodeWithTag("daily-play-all").assertIsFocused()
            ui.onNodeWithText("今天为你挑选的 30 首歌，每日更新。").assertExists()
            val browsing = facade.state.value
            assertEquals(listOf(songs.first().id), browsing.queue.map(Track::id))
            assertTrue(browsing.isPlaying && browsing.positionMs >= before - 100)

            remote.pressDPadCenter()
            ui.waitUntil(10000) { facade.state.value.let {
                it.isPlaying && it.queue.map(Track::id) == songs.map(Track::id) && it.currentTrack?.id == songs.first().id
            } }
            ui.onNode(hasScrollAction()).performScrollToIndex(30)
            val last = ui.onNodeWithTag("track-daily-30").assertIsDisplayed()
            last.performClick()
            ui.waitUntil(10000) { facade.state.value.let {
                it.isPlaying && it.currentTrack?.id == songs.last().id && it.queue.map(Track::id) == songs.map(Track::id)
            } }
            remote.pressBack()
            ui.onNodeWithTag("daily-hero").assertIsFocused()
        } finally {
            ui.runOnUiThread { facade.setPositionUpdatesRequested(false) }
            runBlocking { PlaybackQueueRuntime.clear()?.await() }
        }
    }

    @Test fun bothInstallerAndTvLauncherResolveMainActivity() {
        val context = ui.activity
        val pm = context.packageManager
        for (intent in listOf(pm.getLaunchIntentForPackage(context.packageName),
            pm.getLeanbackLaunchIntentForPackage(context.packageName),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName))) {
            assertEquals(MainActivity::class.java.name, intent?.resolveActivity(pm)?.className)
        }
    }
}
