package com.kutv.music

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.data.ExperienceMusicRepository
import com.kutv.music.ui.*
import com.kutv.music.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RemotePlaybackTest {
    @get:Rule val ui = createComposeRule()
    private val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val tracks = runBlocking {
        ExperienceMusicRepository("android.resource://com.kutv.music.debug").newReleases().getOrThrow()
    }

    @Test fun replacingAFocusedFeedItemRecoversContentFocus() {
        val focus = ShellFocus()
        var song by mutableStateOf(tracks.first())
        ui.setContent {
            LiquidGlassTheme {
                AppShell(focus, TopDestination.HOME, TopDestination.HOME,
                    {}, null, false, 0L, 0L, false, "登录", {}, {}, {}, {}, {}) {
                    SongList("歌曲", listOf(song)) { _, _ -> }
                }
            }
        }
        ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithTag("track-experience-1").assertIsFocused()
        ui.runOnIdle { song = tracks[1] }
        ui.waitUntil(2_000) {
            ui.onAllNodes(hasTestTag("track-experience-2") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("track-experience-2").assertIsFocused()
    }

    @Test fun queueOpensFromPlayAndRemainsNavigableAfterRemoval() {
        var player by mutableStateOf(PlayerSnapshot(
            currentTrack = tracks.first(), isPlaying = false, durationMs = 190000, positionMs = 42000,
            queue = tracks, queueIndex = 0, lyrics = listOf(TimedLyricLine(0, 190000, "纯音乐，请欣赏")),
        ))
        var clears = 0
        ui.setContent {
            LiquidGlassTheme {
                NowPlayingScreen(player, tracks.first(), {}, {}, {}, {}, {}, {}, { false }, false, {},
                    removeQueueItem = { player = player.copy(queue = player.queue - it) },
                    clearPendingQueue = { clears++; player = player.copy(queue = tracks.take(1)) })
            }
        }
        ui.onNodeWithTag("player-play").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadRight()
        ui.onNodeWithContentDescription("下一首").assertIsFocused()
        ui.onNodeWithText("下一首").assertDoesNotExist()
        ui.onNodeWithText(tracks[1].title).assertDoesNotExist()
        remote.pressDPadLeft()
        ui.onNodeWithTag("player-play").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithTag("player-queue").assertIsFocused()
        remote.pressDPadCenter()
        ui.onNodeWithTag("track-experience-1").assertIsFocused()
        remote.pressDPadDown()
        remote.pressDPadRight()
        ui.onNodeWithTag("remove-experience-2").assertIsFocused()
        remote.pressDPadCenter()
        ui.onNodeWithTag("track-experience-3").assertIsFocused()
        remote.pressDPadUp()
        remote.pressDPadUp()
        if (ui.onAllNodes(hasTestTag("queue-clear") and isFocused()).fetchSemanticsNodes().isEmpty()) remote.pressDPadRight()
        ui.onNodeWithTag("queue-clear").assertIsFocused()
        remote.pressDPadCenter()
        ui.onNodeWithText("确认清空").assertIsFocused()
        assertEquals(0, clears)
        remote.pressDPadCenter()
        ui.onNodeWithTag("track-experience-1").assertIsFocused()
        assertEquals(1, clears)
        remote.pressBack()
        ui.onNodeWithTag("player-queue").assertIsFocused()
    }

    @Test fun losingTimedLyricsReturnsFocusToPlayback() {
        var player by mutableStateOf(PlayerSnapshot(
            currentTrack = tracks.first(), queue = tracks, queueIndex = 0,
            lyrics = listOf(TimedLyricLine(0, 5000, "第一行歌词")),
        ))
        ui.setContent {
            LiquidGlassTheme {
                NowPlayingScreen(player, player.currentTrack!!, {}, {}, {}, {}, {}, {}, { false }, false, {})
            }
        }
        ui.onNodeWithTag("player-play").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadRight()
        ui.onNodeWithTag("player-lyrics").assertIsFocused()
        ui.runOnIdle {
            player = player.copy(currentTrack = tracks[1], queueIndex = 1, lyrics = emptyList())
        }
        ui.onNodeWithText("暂无同步歌词").assertExists()
        ui.onNodeWithTag("player-play").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithTag("player-queue").assertIsFocused()
    }

    @Test fun seekCommitsEvenWhenUserImmediatelyReturnsToPlay() {
        var position = -1L
        val lyrics = listOf("夜风穿过窗前", "远处的灯光", "像一颗星轻轻闪烁", "静静听着城市的呼吸",
            "让旋律慢慢舒展", "落在我的心上", "等一场天亮").mapIndexed { i, text ->
            TimedLyricLine(i * 10000L, (i + 1) * 10000L, text)
        }
        ui.setContent {
            LiquidGlassTheme {
                NowPlayingScreen(
                    PlayerSnapshot(currentTrack = tracks[1], queue = tracks, queueIndex = 1,
                        positionMs = 35000, durationMs = 180000, lyrics = lyrics),
                    tracks[1], {}, {}, {}, {}, {}, {}, { false }, false, {},
                    seekTo = { _, target -> position = target },
                )
            }
        }
        ui.onNodeWithTag("player-play").assertIsFocused()
        remote.pressDPadUp()
        ui.onNodeWithTag("player-seek").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadDown()
        ui.onNodeWithTag("player-play").assertIsFocused()
        ui.mainClock.advanceTimeBy(500)
        ui.runOnIdle { assertEquals(45000L, position) }
    }

    @Test fun navigationResumesThePreviousSongAndOffersAShortcutToTheDock() {
        ui.setContent {
            LiquidGlassTheme {
                AppShell(remember { ShellFocus() }, TopDestination.HOME, TopDestination.HOME,
                    {}, tracks.first(), false, 2500, 12000, false, "登录", {}, {}, {}, {}, {}) {
                    SongList("最近播放", tracks) { _, _ -> }
                }
            }
        }
        ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithTag("track-experience-1").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithTag("track-experience-2").assertIsFocused()
        ui.onNodeWithTag("top-nav-HOME").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        remote.pressDPadDown()
        ui.onNodeWithTag("track-experience-2").assertIsFocused()
        ui.onNodeWithTag("top-nav-HOME").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        remote.pressDPadUp()
        ui.onNodeWithTag("mini-player").assertIsFocused()
        remote.pressDPadUp()
        ui.onNodeWithTag("track-experience-2").assertIsFocused()
    }
}
