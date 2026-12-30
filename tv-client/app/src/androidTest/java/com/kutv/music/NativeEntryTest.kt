package com.kutv.music

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.kutv.music.core.model.SearchCategory
import com.kutv.music.data.ExperienceMusicRepository
import com.kutv.music.player.PlaybackQueueRuntime
import com.kutv.music.ui.NativeMusicViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeEntryTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun resumingOnANewLocalDayRefreshesFeedsWithoutRecreatingTheActivity() {
        val scenario = ui.activityRule.scenario
        val model = ui.runOnUiThread { ViewModelProvider(ui.activity)[NativeMusicViewModel::class.java] }
        val feeds = model.browse
        ui.waitUntil(20_000) { feeds.value.let { it.homeReady && it.galleryReady && it.radioReady } }
        val first = feeds.value.revision
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        ui.waitForIdle()
        org.junit.Assert.assertEquals(first, feeds.value.revision)

        // Cross midnight in the test process only, without changing the emulator/system clock.
        val original = java.util.TimeZone.getDefault()
        try {
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            val today = java.time.LocalDate.now()
            val anotherDay = listOf("GMT+14:00", "GMT-12:00").map(java.util.TimeZone::getTimeZone)
                .first { java.time.LocalDate.now(it.toZoneId()) != today }
            java.util.TimeZone.setDefault(anotherDay)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            ui.waitUntil(20_000) { feeds.value.revision > first }
            org.junit.Assert.assertSame(
                model, ui.runOnUiThread { ViewModelProvider(ui.activity)[NativeMusicViewModel::class.java] },
            )
            ui.onNodeWithTag("top-nav-HOME").assertIsSelected()
        } finally {
            java.util.TimeZone.setDefault(original)
        }
    }

    @Test
    fun returningFromBackgroundAndRecreatingTheActivityRestoresTheSelectedTab() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadCenter()
        ui.onNodeWithTag("top-nav-DISCOVER").assertIsSelected()
        val scenario = ui.activityRule.scenario
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        scenario.recreate()
        ui.onNodeWithTag("top-nav-DISCOVER").assertIsSelected().assertIsFocused()
    }

    @Test
    fun launcherOwnsNativeFocusAndDwellOpensDiscovery() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ui.runOnUiThread { assertFalse(ui.activity.window.decorView.hasWebView()) }
        ui.waitUntil(4_000) {
            ui.onAllNodes(androidx.compose.ui.test.hasTestTag("top-nav-HOME") and androidx.compose.ui.test.isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
        remote.pressDPadRight()
        ui.onNodeWithTag("top-nav-DISCOVER").assertIsFocused()
        ui.waitUntil(15_000) { ui.onAllNodesWithText("官方榜单").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("官方榜单").assertExists()
        ui.onNodeWithTag("top-nav-account").performSemanticsAction(SemanticsActions.RequestFocus)
        remote.pressDPadCenter()
        ui.onNode(isDialog()).assertExists()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("官方榜单").assertExists()
        ui.onNodeWithTag("top-nav-account").assertIsFocused()
    }

    @Test
    fun upFromContentReturnsToActiveTabEvenAfterAnotherTabWasFocused() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ui.waitUntil(4_000) {
            ui.onAllNodes(androidx.compose.ui.test.hasTestTag("top-nav-HOME") and androidx.compose.ui.test.isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
        remote.pressDPadRight()
        ui.onNodeWithTag("top-nav-DISCOVER").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(15_000) { ui.onAllNodesWithText("官方榜单").fetchSemanticsNodes().isNotEmpty() }
        remote.pressDPadRight()
        ui.onNodeWithTag("top-nav-LIBRARY").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithText("登录酷狗账号", useUnmergedTree = true).assertExists()
        remote.pressDPadUp()
        ui.onNodeWithTag("top-nav-LIBRARY").assertIsFocused()
    }

    @Test
    fun backReturnsToActiveTabBeforeArmingExit() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ui.waitUntil(4_000) {
            ui.onAllNodes(androidx.compose.ui.test.hasTestTag("top-nav-HOME") and androidx.compose.ui.test.isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
        remote.pressDPadRight()
        ui.onNodeWithTag("top-nav-DISCOVER").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(15_000) { ui.onAllNodesWithText("官方榜单").fetchSemanticsNodes().isNotEmpty() }
        remote.pressDPadDown()
        remote.pressBack()
        ui.onNodeWithTag("top-nav-DISCOVER").assertIsFocused()
        ui.onNodeWithText("再按一次退出应用").assertDoesNotExist()
        remote.pressBack()
        ui.onNodeWithText("再按一次退出应用").assertExists()
        remote.pressBack()
        ui.waitUntil(3_000) { ui.activityRule.scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
    }

    @Test
    fun searchKeyboardAcceptsRemoteLettersWithoutIme() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ui.onNodeWithTag("top-nav-search").performSemanticsAction(SemanticsActions.RequestFocus)
        remote.pressDPadCenter()
        ui.waitUntil(8_000) { ui.onAllNodesWithTag("key-A").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("key-A").assertIsFocused()
        remote.pressDPadRight()
        ui.onNodeWithTag("key-B").assertIsFocused()
        remote.pressDPadCenter()
        ui.onNodeWithText("b").assertExists()
        remote.pressDPadDown()
        ui.onNodeWithTag("key-I").assertIsFocused()
    }

    @Test
    fun serviceQueueUpdatesNativePlayerAndBackRestoresBrowse() {
        val model = ui.runOnUiThread { ViewModelProvider(ui.activity)[NativeMusicViewModel::class.java] }
        val uri = "android.resource://${ui.activity.packageName}"
        ui.waitUntil(8_000) { model.playback.value != null }
        val tracks = runBlocking { ExperienceMusicRepository(uri).newReleases().getOrThrow() }
        AppGraph.directApi.rememberTracks(tracks)
        try {
            ui.runOnUiThread { model.play(tracks[1], tracks) }
            ui.waitUntil(15_000) { model.playback.value?.state?.value?.currentTrack?.id == tracks[1].id }
            ui.waitUntil(10_000) { model.playback.value?.state?.value?.isPlaying == true }
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            fun sendMedia(code: Int) { device.pressKeyCode(code) }
            sendMedia(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
            ui.waitUntil(5000) { model.playback.value?.state?.value?.isPlaying == false }
            sendMedia(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
            sendMedia(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
            ui.waitUntil(5000) { model.playback.value?.state?.value?.isPlaying == true }
            sendMedia(android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
            ui.waitUntil(8000) { model.playback.value?.state?.value?.currentTrack?.id != tracks[1].id }
            sendMedia(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            ui.waitUntil(8000) { model.playback.value?.state?.value?.currentTrack?.id == tracks[1].id }
            ui.waitUntil(10_000) { model.playback.value?.state?.value?.isPlaying == true }
            ui.onNodeWithTag("mini-player").performSemanticsAction(SemanticsActions.RequestFocus)
            ui.onNodeWithTag("mini-player").assertIsFocused()
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressDPadCenter()
            ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-lyrics").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("player-lyrics").assertExists()
            ui.onNodeWithTag("player-play").assertIsFocused()
            // Exercise the actual KutvApp wiring as well as the isolated detail
            // screens. Missing onOpenCollection would render a plain byline.
            repeat(3) { device.pressDPadUp() }
            ui.onNodeWithTag("player-artist").assertIsFocused()
            device.pressDPadRight()
            ui.onNodeWithTag("player-album").assertIsFocused()
            device.pressDPadLeft()
            ui.onNodeWithTag("player-artist").assertIsFocused()
            repeat(3) { device.pressDPadDown() }
            ui.onNodeWithTag("player-play").assertIsFocused()
            ui.mainClock.advanceTimeBy(10_300)
            ui.waitUntil(13_000) { ui.onAllNodesWithTag("player-asleep").fetchSemanticsNodes().isNotEmpty() }
            device.pressDPadCenter()
            ui.onNodeWithTag("player-play").assertIsFocused()
            org.junit.Assert.assertTrue(model.playback.value!!.state.value.isPlaying)
            ui.onNodeWithTag("mini-player").assertDoesNotExist()
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
            ui.onNodeWithTag("mini-player").assertIsFocused()
            ui.onNodeWithTag("top-nav-account").performSemanticsAction(SemanticsActions.RequestFocus)
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressDPadCenter()
            ui.onNode(isDialog()).assertExists()
            ui.onNodeWithTag("mini-player").assertDoesNotExist()
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
            ui.onNodeWithTag("mini-player").assertExists()
            ui.onNodeWithTag("top-nav-account").assertIsFocused()
        } finally {
            runBlocking { PlaybackQueueRuntime.clear()?.await() }
        }
    }

    @Test
    fun openLiveArtistFromLocalPlaybackPreservesPausedQueue() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("kutvLiveKugou") == "true")
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val model = ui.runOnUiThread { ViewModelProvider(ui.activity)[NativeMusicViewModel::class.java] }
        ui.waitUntil(10_000) { model.playback.value != null }

        // Online metadata only. Media3 plays the app's bundled debug fixture.
        val name = "周杰伦"
        val uri = "android.resource://${ui.activity.packageName}"
        val local = runBlocking { ExperienceMusicRepository(uri).newReleases().getOrThrow() }
        val credit = runBlocking {
            model.content.search(name, SearchCategory.SONG, null).getOrThrow().items
                .mapNotNull { model.boundTrack(it.id) }.first { name in it.artistIds }
        }
        val song = local[1].copy(
            id = "local-artist-navigation",
            artists = listOf(name),
            album = "叶惠美",
            artistIds = mapOf(name to credit.artistIds.getValue(name)),
        )
        val queue = listOf(song, local[2])
        AppGraph.directApi.rememberTracks(queue)
        try {
            ui.runOnUiThread { model.play(song, queue) }
            val state = model.playback.value!!.state
            ui.waitUntil(15_000) { state.value.let { it.currentTrack?.id == song.id && it.isPlaying } }
            ui.runOnUiThread { model.command { setPlaying(false) && seekTo(song.id, 3000) } }
            ui.waitUntil(5_000) { !state.value.isPlaying && kotlin.math.abs(state.value.positionMs - 3000) <= 50 }
            ui.onNodeWithTag("mini-player").performSemanticsAction(SemanticsActions.RequestFocus)
            remote.pressDPadCenter()
            ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-play").fetchSemanticsNodes().isNotEmpty() }
            repeat(3) { remote.pressDPadUp() }
            fun visitCollection(button: String) {
                ui.onNodeWithTag(button).assertIsFocused()
                remote.pressDPadCenter()
                ui.waitUntil(15_000) {
                    ui.onAllNodes(isFocused()).fetchSemanticsNodes().any {
                        it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)
                            ?.startsWith("track-") == true
                    }
                }
                ui.onNodeWithTag("$button-screen").assertExists()
                ui.onNodeWithText("返回播放").assertExists()
                remote.pressBack()
                ui.waitUntil(5_000) { ui.onAllNodesWithTag("$button-screen").fetchSemanticsNodes().isEmpty() }
                ui.onNodeWithTag(button).assertIsFocused()
            }
            visitCollection("player-artist")
            remote.pressDPadRight()
            visitCollection("player-album")
            remote.pressBack()
            ui.onNodeWithTag("mini-player").assertIsFocused()
            assertFalse(state.value.isPlaying)
            org.junit.Assert.assertEquals(song.id, state.value.currentTrack?.id)
            org.junit.Assert.assertEquals(queue.map { it.id }, state.value.queue.map { it.id })
            org.junit.Assert.assertTrue(kotlin.math.abs(state.value.positionMs - 3000) <= 50)
        } finally {
            runBlocking { PlaybackQueueRuntime.clear()?.await() }
        }
    }

    @Test
    fun liveHomeVideoRendersAndReturnsToLyrics() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("nativeLiveMv") == "true")
        val model = ui.runOnUiThread { ViewModelProvider(ui.activity)[NativeMusicViewModel::class.java] }
        ui.waitUntil(10_000) { model.playback.value != null }
        val song = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            val home = model.music.home().getOrThrow()
            val candidates = (home.secondary + home.shelves.flatMap { it.tracks })
                .filter { !it.mvId.isNullOrBlank() }.distinctBy { it.mvId }
            val resolver = com.kutv.music.video.KugouMvStreamResolver(AppGraph.httpClient,
                AppGraph.deviceStore::getOrCreate, AppGraph.credentialStore::loadCredentials)
            // Public feed membership changes. Exercise the UI with a currently resolvable video.
            candidates.take(8).firstOrNull { resolver.resolve(it.mvId!!, "hd").isSuccess }
                ?: error("首页当前没有可解析的 MV，候选数 ${candidates.size}")
        }
        try {
            ui.runOnUiThread { model.play(song, listOf(song)) }
            ui.waitUntil(15_000) { model.playback.value?.state?.value?.currentTrack?.id == song.id }
            val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            ui.onNodeWithTag("mini-player").performSemanticsAction(SemanticsActions.RequestFocus)
            remote.pressDPadCenter()
            val mv = ui.onNodeWithContentDescription("切换 MV")
            ui.waitUntil(5000) { ui.onAllNodesWithTag("player-lyrics").fetchSemanticsNodes().isNotEmpty() }
            mv.performSemanticsAction(SemanticsActions.RequestFocus)
            remote.pressDPadCenter()
            ui.waitUntil(30_000) {
                check(ui.onAllNodesWithText("当前 MV 暂时无法播放").fetchSemanticsNodes().isEmpty()) {
                    "播放器报告 MV 不可用：${song.title}"
                }
                ui.onAllNodesWithTag("mv-playing-frame").fetchSemanticsNodes().isNotEmpty()
            }
            remote.pressBack()
            ui.waitUntil(5000) { ui.onAllNodesWithTag("mv-playing-frame").fetchSemanticsNodes().isEmpty() }
            mv.assertIsFocused()
            ui.onNodeWithTag("player-lyrics").assertExists()
        } finally {
            runBlocking { PlaybackQueueRuntime.clear()?.await() }
        }
    }

    @Test fun reselectingPausedAndPlayingSongOpensLyricsWithoutSeeking() {
        val model = ui.runOnUiThread { ViewModelProvider(ui.activity)[NativeMusicViewModel::class.java] }
        ui.waitUntil(10000) { model.playback.value != null }
        val songs = runBlocking { ExperienceMusicRepository("android.resource://${ui.activity.packageName}").newReleases().getOrThrow() }
        val song = songs.first()
        AppGraph.directApi.rememberTracks(songs)
        try {
            ui.runOnUiThread { model.play(song, songs) }
            ui.waitUntil(15000) { model.playback.value!!.state.value.let { it.currentTrack?.id == song.id && it.isPlaying } }
            for (playing in listOf(false, true)) {
                ui.runOnUiThread { model.command { setPlaying(false) && seekTo(song.id, 4000) } }
                ui.waitUntil(5000) { model.playback.value!!.state.value.let {
                    !it.isPlaying && kotlin.math.abs(it.positionMs - 4000) <= 50
                } }
                if (playing) {
                    ui.runOnUiThread { model.command { setPlaying(true) } }
                    ui.waitUntil(3000) { model.playback.value!!.state.value.isPlaying }
                }
                val before = model.playback.value!!.state.value.positionMs
                ui.runOnUiThread { model.play(song, listOf(song)) }
                ui.waitUntil(5000) { ui.onAllNodesWithTag("player-lyrics").fetchSemanticsNodes().isNotEmpty() }
                ui.waitUntil(3000) { model.playback.value!!.state.value.isPlaying }
                val after = model.playback.value!!.state.value
                org.junit.Assert.assertEquals(song.id, after.currentTrack?.id)
                // The remote MediaController estimates time between service updates. Allow
                // small clock corrections while checking that the 4s checkpoint survives.
                org.junit.Assert.assertTrue("Timeline moved from $before to ${after.positionMs}, playing=$playing",
                    after.positionMs >= before - 100 && after.positionMs >= 3900)
                org.junit.Assert.assertEquals(songs.map { it.id }, after.queue.map { it.id })
                UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
            }
        } finally { runBlocking { PlaybackQueueRuntime.clear()?.await() } }
    }

    @Test fun shelvesNavigateVerticallyAndChartReturnsToExactPoster() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ui.waitUntil(18000) { ui.onAllNodesWithTag("daily-hero").fetchSemanticsNodes().isNotEmpty() &&
            ui.onAllNodesWithText("灵感乐辑").fetchSemanticsNodes().isNotEmpty() }
        remote.pressDPadDown()
        ui.onNodeWithTag("daily-hero").assertIsFocused()
        remote.pressDPadDown()
        fun focusedTag() = ui.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
            .firstOrNull()?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag).orEmpty()
        org.junit.Assert.assertTrue(focusedTag().startsWith("home-list-"))
        remote.pressDPadDown()
        org.junit.Assert.assertTrue(focusedTag().startsWith("release-"))
        remote.pressDPadUp()
        org.junit.Assert.assertTrue(focusedTag().startsWith("home-list-"))
        remote.pressBack()
        remote.pressDPadRight()
        ui.waitUntil(15000) { ui.onAllNodesWithTag("chart-0").fetchSemanticsNodes().isNotEmpty() }
        remote.pressDPadDown()
        remote.pressDPadRight()
        ui.onNodeWithTag("chart-1").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(15000) { focusedTag().startsWith("track-") }
        remote.pressBack()
        ui.onNodeWithTag("chart-1").assertIsFocused()
    }

    @Test fun stationCardUsesCurrentAccountOrOpensLogin() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("kutvLiveKugou") == "true")
        val model = ui.runOnUiThread { ViewModelProvider(ui.activity)[NativeMusicViewModel::class.java] }
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        // The rows above radio arrive independently and can move it off screen.
        ui.waitUntil(20_000) {
            model.playback.value != null && model.browse.value.let {
                it.homeReady && it.galleryReady && it.stations.isNotEmpty()
            }
        }
        val tag = "station-" + model.browse.value.stations.first().id
        val privateFm = hasTestTag("station-private-fm") and isFocused()
        val station = hasTestTag(tag) and isFocused()
        for (row in 1..4) {
            remote.pressDPadDown()
            if (ui.onAllNodes(privateFm or station).fetchSemanticsNodes().isNotEmpty()) break
        }
        if (ui.onAllNodes(privateFm).fetchSemanticsNodes().isNotEmpty()) remote.pressDPadRight()
        ui.onNodeWithTag(tag).assertIsFocused()
        remote.pressDPadCenter()
        if (model.session.value is com.kutv.music.direct.KugouSessionState.LoggedIn) {
            try {
                ui.waitUntil(18000) { model.playback.value!!.state.value.let { it.isPlaying && it.queue.isNotEmpty() && it.positionMs > 250 } }
            } finally { runBlocking { PlaybackQueueRuntime.clear()?.await() } }
        } else {
            ui.onNode(isDialog()).assertExists()
            remote.pressBack()
            ui.onNode(isDialog()).assertDoesNotExist()
        }
    }

    private fun View.hasWebView(): Boolean = this is WebView ||
        (this is ViewGroup && (0 until childCount).any { getChildAt(it).hasWebView() })
}
