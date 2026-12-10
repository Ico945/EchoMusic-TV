package com.kutv.music

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.kutv.music.application.content.ShareProjection
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.core.model.AlbumDetail
import com.kutv.music.core.model.ArtistDetail
import com.kutv.music.core.model.Comment
import com.kutv.music.core.model.CommentTarget
import com.kutv.music.core.model.ContentCard
import com.kutv.music.core.model.ContentDetail
import com.kutv.music.core.model.ContentKind
import com.kutv.music.core.model.ExploreContent
import com.kutv.music.core.model.LibrarySection
import com.kutv.music.core.model.LibrarySummary
import com.kutv.music.core.model.MutationTarget
import com.kutv.music.core.model.PagedResult
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.PlaylistMutation
import com.kutv.music.core.model.RankingSummary
import com.kutv.music.core.model.SearchCategory
import com.kutv.music.core.model.ShareTarget
import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.core.model.Track
import com.kutv.music.core.model.UserProfile
import com.kutv.music.data.ExperienceMusicRepository
import com.kutv.music.data.TvContentRepository
import com.kutv.music.ui.AppShell
import com.kutv.music.ui.ImmersiveKeyDisposition
import com.kutv.music.ui.LocalSongActions
import com.kutv.music.ui.NowPlayingScreen
import com.kutv.music.ui.RepositorySearchScreen
import com.kutv.music.ui.ShellFocus
import com.kutv.music.ui.SongActions
import com.kutv.music.ui.TopDestination
import com.kutv.music.ui.classifyImmersiveKey
import com.kutv.music.ui.theme.LiquidGlassTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeLayoutStabilityTest {
    @get:Rule val ui = createComposeRule()

    private fun sampleTrack(id: String = "s1", title: String = "夜曲") = Track(
        id = id,
        title = title,
        artists = listOf("周杰伦"),
        album = "十一月的萧邦",
        artworkUri = "",
        durationMs = 220_000L,
        qualities = listOf("128", "320", "flac"),
        source = PlaybackSource.Local(""),
    )

    private fun sampleLyrics() = listOf(
        TimedLyricLine(0L, 2_999L, "第一句歌词测试文本"),
        TimedLyricLine(3_000L, 5_999L, "第二句歌词测试文本"),
        TimedLyricLine(6_000L, 8_999L, "第三句歌词测试文本"),
        TimedLyricLine(9_000L, 12_000L, "第四句歌词测试文本"),
    )

    @Test
    fun nowPlayingFocusAndBufferingDoNotShiftLayout() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack()
        val lyrics = sampleLyrics()
        var snapshot by mutableStateOf(
            PlayerSnapshot(
                currentTrack = track,
                isPlaying = false,
                positionMs = 1_500L,
                durationMs = 220_000L,
                queue = listOf(track, sampleTrack("s2", "晴天")),
                queueIndex = 0,
                quality = "320",
                lyrics = lyrics,
                buffering = false,
            ),
        )

        ui.setContent {
            LiquidGlassTheme {
                CompositionLocalProvider(LocalSongActions provides SongActions(emptySet(), {}, {}, {})) {
                    NowPlayingScreen(
                        player = snapshot,
                        track = track,
                        seek = {},
                        toggle = {},
                        previous = {},
                        next = {},
                        mode = {},
                        select = {},
                        media = { false },
                        suspended = false,
                        close = {},
                    )
                }
            }
        }

        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-play").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("player-play").assertIsFocused()
        // 以未缩放的「下一首」与聚焦态「player-play」共同作为布局基线，排除自身 1.08x 焦点缩放偏移
        val nextBaseline = ui.onNodeWithContentDescription("下一首").getUnclippedBoundsInRoot()
        val playFocusedBaseline = ui.onNodeWithTag("player-play").getUnclippedBoundsInRoot()

        // 上移至进度条并右移预览快进，确认底部 hint 行不导致播控纵向跳动
        remote.pressDPadUp()
        ui.onNodeWithTag("player-seek").assertIsFocused()
        ui.onNodeWithText("快进", substring = true).assertExists()
        remote.pressDPadRight()
        ui.waitForIdle()
        val nextWhileSeeking = ui.onNodeWithContentDescription("下一首").getUnclippedBoundsInRoot()
        assertTrue(
            "Seek hint shifted controls: $nextBaseline -> $nextWhileSeeking",
            abs(nextBaseline.top.value - nextWhileSeeking.top.value) <= 1f &&
                abs(nextBaseline.left.value - nextWhileSeeking.left.value) <= 1f,
        )

        // 切回 player-play 聚焦态，切换 buffering=true/false 确认无横向/纵向挤压
        remote.pressDPadDown()
        ui.onNodeWithTag("player-play").assertIsFocused()
        ui.runOnIdle { snapshot = snapshot.copy(buffering = true) }
        ui.waitForIdle()
        val playWhileBuffering = ui.onNodeWithTag("player-play").getUnclippedBoundsInRoot()
        assertTrue(
            "Buffering indicator shifted play button: $playFocusedBaseline -> $playWhileBuffering",
            abs(playFocusedBaseline.top.value - playWhileBuffering.top.value) <= 1f &&
                abs(playFocusedBaseline.left.value - playWhileBuffering.left.value) <= 1f,
        )

        // 切换为空歌词态（纯音乐），确认左栏主控不触发横向居中跳动
        ui.runOnIdle { snapshot = snapshot.copy(buffering = false, lyrics = emptyList()) }
        ui.waitForIdle()
        val playWithoutLyrics = ui.onNodeWithTag("player-play").getUnclippedBoundsInRoot()
        assertTrue(
            "Empty lyrics shifted left stage horizontally: $playFocusedBaseline -> $playWithoutLyrics",
            abs(playFocusedBaseline.left.value - playWithoutLyrics.left.value) <= 1f &&
                abs(playFocusedBaseline.right.value - playWithoutLyrics.right.value) <= 1f,
        )
    }

    @Test
    fun nowPlayingLyricBrowsingKeepsLineAlignedAndShowsFloatingHint() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack()
        val lyrics = sampleLyrics()
        var soughtMs = -1L

        ui.setContent {
            LiquidGlassTheme {
                CompositionLocalProvider(LocalSongActions provides SongActions(emptySet(), {}, {}, {})) {
                    NowPlayingScreen(
                        player = PlayerSnapshot(
                            currentTrack = track,
                            isPlaying = false,
                            positionMs = 500L,
                            durationMs = 220_000L,
                            queue = listOf(track),
                            queueIndex = 0,
                            lyrics = lyrics,
                        ),
                        track = track,
                        seek = {},
                        toggle = {},
                        previous = {},
                        next = {},
                        mode = {},
                        select = {},
                        media = { false },
                        suspended = false,
                        seekTo = { _, ms -> soughtMs = ms },
                        close = {},
                    )
                }
            }
        }

        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-play").fetchSemanticsNodes().isNotEmpty() }
        val secondLineBefore = ui.onNodeWithText("第二句歌词测试文本").getUnclippedBoundsInRoot()

        remote.pressDPadRight()
        remote.pressDPadRight()
        ui.onNodeWithTag("player-lyrics").assertIsFocused()
        ui.waitUntil(3_000) {
            ui.onAllNodesWithText("按确认键跳转", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        remote.pressDPadDown()
        ui.waitForIdle()
        val secondLineWhileBrowsing = ui.onNodeWithText("第二句歌词测试文本").getUnclippedBoundsInRoot()
        assertTrue(
            "Lyric line shifted horizontally during browse: $secondLineBefore -> $secondLineWhileBrowsing",
            abs(secondLineBefore.left.value - secondLineWhileBrowsing.left.value) <= 2f,
        )

        remote.pressDPadCenter()
        ui.waitUntil(3_000) { soughtMs == 3_000L }
        assertEquals(3_000L, soughtMs)
    }

    @Test
    fun nowPlayingImmersiveBackExitsDirectlyAndVolumePassesThrough() {
        assertEquals(ImmersiveKeyDisposition.PASS_THROUGH, classifyImmersiveKey(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(ImmersiveKeyDisposition.PASS_THROUGH, classifyImmersiveKey(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(ImmersiveKeyDisposition.PASS_THROUGH, classifyImmersiveKey(KeyEvent.KEYCODE_VOLUME_MUTE))

        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack()
        var toggleCalls = 0
        var closed = false

        ui.setContent {
            LiquidGlassTheme {
                CompositionLocalProvider(LocalSongActions provides SongActions(emptySet(), {}, {}, {})) {
                    NowPlayingScreen(
                        player = PlayerSnapshot(
                            currentTrack = track,
                            isPlaying = true,
                            positionMs = 1_000L,
                            durationMs = 220_000L,
                            queue = listOf(track),
                            queueIndex = 0,
                            lyrics = sampleLyrics(),
                        ),
                        track = track,
                        seek = {},
                        toggle = { toggleCalls++ },
                        previous = {},
                        next = {},
                        mode = {},
                        select = {},
                        media = { false },
                        suspended = false,
                        close = { closed = true },
                    )
                }
            }
        }

        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-play").fetchSemanticsNodes().isNotEmpty() }
        ui.mainClock.advanceTimeBy(10_300)
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-asleep").fetchSemanticsNodes().isNotEmpty() }

        // 沉浸态按方向键只唤醒，不误触发播放/暂停
        remote.pressDPadUp()
        ui.waitUntil(3_000) { ui.onAllNodesWithTag("player-asleep").fetchSemanticsNodes().isEmpty() }
        assertEquals(0, toggleCalls)

        // 再次进入沉浸态后按返回键应直接关闭全屏页
        ui.mainClock.advanceTimeBy(10_300)
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-asleep").fetchSemanticsNodes().isNotEmpty() }
        remote.pressBack()
        ui.waitUntil(3_000) { closed }
        assertTrue(closed)
    }

    @Test
    fun searchKeyboardLeftRightAndDigitToggleDoNotShiftContainer() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val fakeContent = object : TvContentRepository {
            override suspend fun explore() = Result.failure<ExploreContent>(UnsupportedOperationException())
            override suspend fun dailyRecommendations() = Result.success(emptyList<Track>())
            override suspend fun privateFm() = Result.success(emptyList<Track>())
            override suspend fun discardPrivateFm(trackId: String) = Result.success(Unit)
            override suspend fun hotSearch() = Result.success(listOf("周杰伦", "稻香", "晴天"))
            override suspend fun rankings() = Result.success(emptyList<RankingSummary>())
            override suspend fun ranking(id: String, cursor: String?) = Result.failure<PagedResult<Track>>(UnsupportedOperationException())
            override suspend fun search(query: String, category: SearchCategory, cursor: String?) =
                Result.success(PagedResult<ContentCard>(emptyList(), null, 0))
            override suspend fun detail(kind: ContentKind, id: String) =
                Result.failure<ContentDetail>(UnsupportedOperationException())
            override suspend fun playlistTracks(id: String, cursor: String?) =
                Result.failure<PagedResult<Track>>(UnsupportedOperationException())
            override suspend fun albumTracks(id: String, cursor: String?) =
                Result.failure<PagedResult<Track>>(UnsupportedOperationException())
            override suspend fun artistChildren(id: String, tab: String, cursor: String?) =
                Result.failure<PagedResult<ContentCard>>(UnsupportedOperationException())
            override suspend fun comments(target: CommentTarget, cursor: String?) =
                Result.failure<PagedResult<Comment>>(UnsupportedOperationException())
            override suspend fun library() = Result.failure<LibrarySummary>(UnsupportedOperationException())
            override suspend fun librarySection(section: LibrarySection, cursor: String?) =
                Result.failure<PagedResult<ContentCard>>(UnsupportedOperationException())
            override suspend fun favorite(target: MutationTarget, favorite: Boolean) = Result.success(target)
            override suspend fun favoriteWithRequestId(requestId: String, target: MutationTarget, favorite: Boolean) =
                Result.success(target)
            override suspend fun addToPlaylist(mutation: PlaylistMutation) = Result.success(mutation)
            override suspend fun deleteCloudItem(trackId: String) = Result.success(Unit)
            override suspend fun profile(userId: String) =
                Result.failure<UserProfile>(UnsupportedOperationException())
            override suspend fun userPlaylists(userId: String, cursor: String?) =
                Result.failure<PagedResult<ContentCard>>(UnsupportedOperationException())
            override suspend fun myPlaylists(cursor: String?) =
                Result.failure<PagedResult<ContentCard>>(UnsupportedOperationException())
            override suspend fun resolveShare(input: String) =
                Result.failure<ShareTarget>(UnsupportedOperationException())
            override suspend fun shareProjection(target: ShareTarget) =
                Result.failure<ShareProjection>(UnsupportedOperationException())
        }

        ui.setContent {
            LiquidGlassTheme {
                AppShell(
                    focus = remember { ShellFocus() },
                    tab = TopDestination.HOME,
                    destination = TopDestination.SEARCH,
                    onDestinationChange = {},
                    nowPlaying = null,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    loginVisible = false,
                    accountLabel = "登录",
                    onAccountClick = {},
                    onTogglePlay = {},
                    onPrevious = {},
                    onNext = {},
                    onOpenPlayer = {},
                ) {
                    RepositorySearchScreen(
                        repository = ExperienceMusicRepository("android.resource://com.kutv.music.debug"),
                        content = fakeContent,
                        onPlay = { _, _, _ -> },
                    )
                }
            }
        }

        ui.waitUntil(5_000) {
            ui.onAllNodesWithTag("key-A").fetchSemanticsNodes().isNotEmpty() &&
                ui.onAllNodesWithText("周杰伦").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("key-A").performSemanticsAction(SemanticsActions.RequestFocus)
        ui.waitForIdle()
        val titleBounds = ui.onNodeWithText("搜索").getUnclippedBoundsInRoot()
        val spaceBounds = ui.onNodeWithText("空格").getUnclippedBoundsInRoot()
        val hotHeaderBounds = ui.onNodeWithText("大家在搜").getUnclippedBoundsInRoot()

        // 左右穿越整行字母键盘，容器标题与功能键行完全稳定无抖动
        val rowLetters = listOf("A", "B", "C", "D", "E", "F", "G")
        for (idx in 0 until rowLetters.lastIndex) {
            ui.onNodeWithTag("key-${rowLetters[idx]}").assertIsFocused()
            remote.pressDPadRight()
            ui.waitForIdle()
            val curTitle = ui.onNodeWithText("搜索").getUnclippedBoundsInRoot()
            val curSpace = ui.onNodeWithText("空格").getUnclippedBoundsInRoot()
            assertTrue(
                "Title shifted when moving right to ${rowLetters[idx + 1]}: $titleBounds -> $curTitle",
                abs(titleBounds.top.value - curTitle.top.value) <= 1f,
            )
            assertTrue(
                "Function row shifted when moving right to ${rowLetters[idx + 1]}: $spaceBounds -> $curSpace",
                abs(spaceBounds.top.value - curSpace.top.value) <= 1f,
            )
        }
        ui.onNodeWithTag("key-G").assertIsFocused()

        // 切回左端并下移至 123 切换为数字键盘，功能行与热搜区纵坐标保持完全稳定
        repeat(6) { remote.pressDPadLeft(); ui.waitForIdle() }
        ui.onNodeWithTag("key-A").assertIsFocused()
        repeat(4) { remote.pressDPadDown(); ui.waitForIdle() }
        remote.pressDPadCenter()
        ui.waitUntil(3_000) { ui.onAllNodesWithText("ABC").fetchSemanticsNodes().isNotEmpty() }
        val spaceAfterToggle = ui.onNodeWithText("空格").getUnclippedBoundsInRoot()
        val hotHeaderAfterToggle = ui.onNodeWithText("大家在搜").getUnclippedBoundsInRoot()
        assertTrue(
            "Function row jumped after toggling 123: $spaceBounds -> $spaceAfterToggle",
            abs(spaceBounds.top.value - spaceAfterToggle.top.value) <= 1f,
        )
        assertTrue(
            "Hot search header jumped after toggling 123: $hotHeaderBounds -> $hotHeaderAfterToggle",
            abs(hotHeaderBounds.top.value - hotHeaderAfterToggle.top.value) <= 1f,
        )
    }
}
