package com.kutv.music

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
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
import com.kutv.music.application.playback.LyricsLoadStatus
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.application.settings.TvSettingsRepository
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
import com.kutv.music.core.model.PlaylistCategory
import com.kutv.music.core.model.PlaylistMutation
import com.kutv.music.core.model.RankingSummary
import com.kutv.music.core.model.SearchCategory
import com.kutv.music.core.model.ShareTarget
import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.core.model.Track
import com.kutv.music.core.model.UserProfile
import com.kutv.music.data.ExperienceMusicRepository
import com.kutv.music.data.TvContentRepository
import com.kutv.music.direct.MemoryDirectKeyValueStore
import com.kutv.music.ui.AppShell
import com.kutv.music.ui.PlayerCollection
import com.kutv.music.ui.PlayerCollectionScreen
import com.kutv.music.ui.BrowseDestination
import com.kutv.music.ui.BrowseFeeds
import com.kutv.music.ui.ImmersiveKeyDisposition
import com.kutv.music.ui.LocalSongActions
import com.kutv.music.ui.NowPlayingScreen
import com.kutv.music.ui.QualitySettings
import com.kutv.music.ui.RepositorySearchScreen
import com.kutv.music.ui.ShellFocus
import com.kutv.music.ui.SongActions
import com.kutv.music.ui.SongList
import com.kutv.music.ui.TopDestination
import com.kutv.music.ui.classifyImmersiveKey
import com.kutv.music.ui.theme.LiquidGlassTheme
import com.kutv.music.update.GithubReleaseInfo
import com.kutv.music.update.UpdateUiState
import kotlinx.coroutines.CompletableDeferred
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
                            queue = listOf(track, track.copy(id = "next", title = "下一曲测试")),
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
        ui.onNodeWithText("即将播放", substring = true).assertDoesNotExist()
        ui.onNodeWithText("下一曲测试", substring = true).assertDoesNotExist()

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

    private fun stubContentRepository(
        hotKeywords: List<String> = emptyList(),
        categories: List<PlaylistCategory> = emptyList(),
        onCategoryPlaylists: suspend (Int) -> Result<List<ContentCard>> = { Result.success(emptyList()) },
    ) = object : TvContentRepository {
        override suspend fun explore() = Result.failure<ExploreContent>(UnsupportedOperationException())
        override suspend fun playlistCategories() = Result.success(categories)
        override suspend fun categoryPlaylists(id: Int) = onCategoryPlaylists(id)
        override suspend fun dailyRecommendations() = Result.success(emptyList<Track>())
        override suspend fun privateFm() = Result.success(emptyList<Track>())
        override suspend fun discardPrivateFm(trackId: String) = Result.success(Unit)
        override suspend fun hotSearch() = Result.success(hotKeywords)
        override suspend fun rankings() = Result.success(emptyList<RankingSummary>())
        override suspend fun ranking(id: String, cursor: String?) =
            Result.failure<PagedResult<Track>>(UnsupportedOperationException())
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
        override suspend fun favoriteWithRequestId(
            requestId: String,
            target: MutationTarget,
            favorite: Boolean,
        ) = Result.success(target)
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

    @Test
    fun leftShortcutReturnsToTheSameLetterAndUpFindsSearch() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val content = stubContentRepository(hotKeywords = listOf("晴天"))
        ui.setContent {
            LiquidGlassTheme {
                AppShell(remember { ShellFocus() }, TopDestination.HOME, TopDestination.SEARCH,
                    {}, null, false, 0L, 0L, false, "登录", {}, {}, {}, {}, {}) {
                    RepositorySearchScreen(
                        repository = ExperienceMusicRepository("android.resource://com.kutv.music.debug"),
                        content = content, onPlay = { _, _, _ -> },
                    )
                }
            }
        }
        ui.onNodeWithTag("key-H").performSemanticsAction(SemanticsActions.RequestFocus)
        remote.pressDPadLeft()
        ui.onNodeWithText("歌曲").assertIsFocused()
        remote.pressDPadLeft()
        ui.onNodeWithTag("key-H").assertIsFocused()
        remote.pressDPadLeft()
        remote.pressDPadDown()
        ui.onNodeWithText("晴天").assertIsFocused()
        remote.pressDPadCenter()
        ui.onNodeWithText("歌曲").assertIsFocused()
        remote.pressDPadUp()
        ui.onNodeWithTag("top-nav-search").assertIsFocused()
    }

    @Test
    fun searchKeyboardLeftRightAndDigitToggleDoNotShiftContainer() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val fakeContent = stubContentRepository(hotKeywords = listOf("周杰伦", "稻香", "晴天"))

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

    @Test
    fun topNavLeftRightDoesNotShiftHeaderOrAdjacentTabs() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        var destination by mutableStateOf(TopDestination.HOME)
        val track = sampleTrack()

        ui.setContent {
            LiquidGlassTheme {
                AppShell(
                    focus = remember { ShellFocus() },
                    tab = destination,
                    destination = destination,
                    onDestinationChange = { destination = it },
                    nowPlaying = track,
                    isPlaying = true,
                    positionMs = 1_000L,
                    durationMs = 220_000L,
                    loginVisible = false,
                    accountLabel = "登录",
                    onAccountClick = {},
                    onTogglePlay = {},
                    onPrevious = {},
                    onNext = {},
                    onOpenPlayer = {},
                ) {}
            }
        }

        ui.waitUntil(5_000) { ui.onAllNodesWithTag("top-nav-HOME").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("top-nav-HOME").performSemanticsAction(SemanticsActions.RequestFocus)
        ui.waitForIdle()

        val brandBaseline = ui.onNodeWithText("EchoMusic").getUnclippedBoundsInRoot()
        val nowPlayingBaseline = ui.onNodeWithTag("top-nav-now-playing").getUnclippedBoundsInRoot()
        val discoverUnfocusedBaseline = ui.onNodeWithTag("top-nav-DISCOVER").getUnclippedBoundsInRoot()
        val libraryUnfocusedBaseline = ui.onNodeWithTag("top-nav-LIBRARY").getUnclippedBoundsInRoot()

        // 向右切换到「发现」并等待 160ms 自动切页生效
        remote.pressDPadRight()
        ui.waitUntil(3_000) { destination == TopDestination.DISCOVER }
        ui.waitForIdle()

        val brandOnDiscover = ui.onNodeWithText("EchoMusic").getUnclippedBoundsInRoot()
        val nowPlayingOnDiscover = ui.onNodeWithTag("top-nav-now-playing").getUnclippedBoundsInRoot()
        val libraryOnDiscover = ui.onNodeWithTag("top-nav-LIBRARY").getUnclippedBoundsInRoot()
        assertTrue(
            "TopNav brand shifted on Discover switch: $brandBaseline -> $brandOnDiscover",
            abs(brandBaseline.top.value - brandOnDiscover.top.value) <= 1f &&
                abs(brandBaseline.left.value - brandOnDiscover.left.value) <= 1f,
        )
        assertTrue(
            "TopNav now-playing pill shifted on Discover switch: $nowPlayingBaseline -> $nowPlayingOnDiscover",
            abs(nowPlayingBaseline.top.value - nowPlayingOnDiscover.top.value) <= 1f &&
                abs(nowPlayingBaseline.left.value - nowPlayingOnDiscover.left.value) <= 1f,
        )
        assertTrue(
            "Unfocused Library tab shifted on Discover switch: $libraryUnfocusedBaseline -> $libraryOnDiscover",
            abs(libraryUnfocusedBaseline.top.value - libraryOnDiscover.top.value) <= 1f &&
                abs(libraryUnfocusedBaseline.left.value - libraryOnDiscover.left.value) <= 1f,
        )

        // 再向右切换到「我的」，验证「推荐」未聚焦基线不因邻居焦点或选中态改变而位移
        val homeUnfocusedAfterLeave = ui.onNodeWithTag("top-nav-HOME").getUnclippedBoundsInRoot()
        remote.pressDPadRight()
        ui.waitUntil(3_000) { destination == TopDestination.LIBRARY }
        ui.waitForIdle()
        val homeOnLibrary = ui.onNodeWithTag("top-nav-HOME").getUnclippedBoundsInRoot()
        val discoverAfterLeave = ui.onNodeWithTag("top-nav-DISCOVER").getUnclippedBoundsInRoot()
        assertTrue(
            "Unfocused Home tab shifted on Library switch: $homeUnfocusedAfterLeave -> $homeOnLibrary",
            abs(homeUnfocusedAfterLeave.left.value - homeOnLibrary.left.value) <= 1f &&
                abs(homeUnfocusedAfterLeave.top.value - homeOnLibrary.top.value) <= 1f,
        )
        assertTrue(
            "Unfocused Discover tab shifted on Library switch: $discoverUnfocusedBaseline -> $discoverAfterLeave",
            abs(discoverUnfocusedBaseline.left.value - discoverAfterLeave.left.value) <= 1f &&
                abs(discoverUnfocusedBaseline.top.value - discoverAfterLeave.top.value) <= 1f,
        )
    }

    @Test
    fun discoveryCategoryTabsLeftRightAndSwitchDoNotShiftPage() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val chinesePending = CompletableDeferred<Result<PagedResult<ContentCard>>>()
        val fakeCategories = listOf(
            PlaylistCategory(1, "华语"),
            PlaylistCategory(2, "粤语"),
            PlaylistCategory(3, "欧美"),
            PlaylistCategory(4, "轻音乐"),
            PlaylistCategory(5, "流行"),
            PlaylistCategory(6, "民谣"),
            PlaylistCategory(7, "摇滚"),
        )
        val defaultCards = (1..10).map { i ->
            ContentCard(
                id = "pl-$i",
                title = "精选歌单 $i",
                kind = ContentKind.PLAYLIST,
                subtitle = "推荐歌单",
                artworkUrl = "",
            )
        }
        val fakeContent = stubContentRepository(
            categories = fakeCategories,
            onCategoryPlaylists = { id ->
                if (id == 1) chinesePending.await().map { it.items } else Result.success(emptyList())
            },
        )
        val feeds = BrowseFeeds(
            gallery = ExploreContent(
                newSongs = emptyList(),
                newAlbums = emptyList(),
                newPlaylists = defaultCards,
                artists = emptyList(),
                rankings = listOf(RankingSummary("r1", "飙升榜", "", emptyList())),
            ),
            playlistCategories = fakeCategories,
            galleryReady = true,
        )

        ui.setContent {
            LiquidGlassTheme {
                AppShell(
                    focus = remember { ShellFocus() },
                    tab = TopDestination.DISCOVER,
                    destination = TopDestination.DISCOVER,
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
                    BrowseDestination(
                        page = TopDestination.DISCOVER,
                        feeds = feeds,
                        repo = fakeContent,
                        play = { _, _, _ -> },
                        playAll = { _, _ -> },
                        tune = {},
                        retry = {},
                        current = null,
                    )
                }
            }
        }

        ui.waitUntil(5_000) { ui.onAllNodesWithText("全部").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("全部").performSemanticsAction(SemanticsActions.RequestFocus)
        ui.waitForIdle()

        val sectionHeaderBefore = ui.onNodeWithText("精选歌单").getUnclippedBoundsInRoot()
        val firstCardBefore = ui.onNodeWithText("精选歌单 1").getUnclippedBoundsInRoot()

        // 横向穿越「全部 -> 华语 -> 粤语 -> 欧美」，验证父级纵向位置及下方网格完全不跳动
        for (tag in listOf("华语", "粤语", "欧美")) {
            remote.pressDPadRight()
            ui.waitForIdle()
            ui.onNodeWithText(tag).assertIsFocused()
            val headerCur = ui.onNodeWithText("精选歌单").getUnclippedBoundsInRoot()
            val cardCur = ui.onNodeWithText("精选歌单 1").getUnclippedBoundsInRoot()
            assertTrue(
                "Discovery header shifted vertically on tag $tag: $sectionHeaderBefore -> $headerCur",
                abs(sectionHeaderBefore.top.value - headerCur.top.value) <= 1f,
            )
            assertTrue(
                "Discovery grid card shifted on tag $tag: $firstCardBefore -> $cardCur",
                abs(firstCardBefore.top.value - cardCur.top.value) <= 1f &&
                    abs(firstCardBefore.left.value - cardCur.left.value) <= 1f,
            )
        }

        // 回到「华语」按确认触发未缓存请求，加载期间保留原网格不塌缩
        remote.pressDPadLeft()
        remote.pressDPadLeft()
        ui.onNodeWithText("华语").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(3_000) { ui.onAllNodesWithText("正在加载…").fetchSemanticsNodes().isNotEmpty() }
        val headerWhileLoading = ui.onNodeWithText("精选歌单").getUnclippedBoundsInRoot()
        val cardWhileLoading = ui.onNodeWithText("精选歌单 1").getUnclippedBoundsInRoot()
        assertTrue(
            "Discovery header shifted while loading category: $sectionHeaderBefore -> $headerWhileLoading",
            abs(sectionHeaderBefore.top.value - headerWhileLoading.top.value) <= 1f,
        )
        assertTrue(
            "Discovery grid collapsed while loading category: $firstCardBefore -> $cardWhileLoading",
            abs(firstCardBefore.top.value - cardWhileLoading.top.value) <= 1f,
        )

        chinesePending.complete(
            Result.success(
                PagedResult(
                    items = listOf(ContentCard(id = "pl-zh-1", title = "华语精选歌单 1", kind = ContentKind.PLAYLIST)),
                    nextCursor = null,
                    total = 1,
                ),
            ),
        )
        ui.waitUntil(3_000) { ui.onAllNodesWithText("华语精选歌单 1").fetchSemanticsNodes().isNotEmpty() }
        val headerAfterLoad = ui.onNodeWithText("精选歌单").getUnclippedBoundsInRoot()
        assertTrue(
            "Discovery header shifted after category loaded: $sectionHeaderBefore -> $headerAfterLoad",
            abs(sectionHeaderBefore.top.value - headerAfterLoad.top.value) <= 1f,
        )
    }

    @Test
    fun artistSearchOpensSongsAndReturnsToTheSameCard() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val cards = listOf(
            ContentCard("artist:1", "艺人甲", ContentKind.ARTIST),
            ContentCard("artist:2", "艺人乙", ContentKind.ARTIST),
        )
        var played = false
        var requests = 0
        val repo = object : TvContentRepository by stubContentRepository(hotKeywords = listOf("艺人")) {
            override suspend fun search(query: String, category: SearchCategory, cursor: String?): Result<PagedResult<ContentCard>> {
                assertEquals("艺人", query)
                assertEquals(SearchCategory.ARTIST, category)
                requests++
                return Result.success(PagedResult(cards))
            }
            override suspend fun artistTracks(id: String, cursor: String?): Result<PagedResult<Track>> {
                assertEquals("2", id)
                return Result.success(PagedResult(listOf(sampleTrack("first"))))
            }
        }
        var destination by mutableStateOf(TopDestination.HOME)
        ui.setContent {
            LiquidGlassTheme {
                AppShell(
                    focus = remember { ShellFocus() }, tab = TopDestination.HOME,
                    destination = destination, onDestinationChange = { destination = it },
                    nowPlaying = null, isPlaying = false, positionMs = 0, durationMs = 0,
                    loginVisible = false, accountLabel = "登录", onAccountClick = {},
                    onTogglePlay = {}, onPrevious = {}, onNext = {}, onOpenPlayer = {},
                ) {
                    if (destination == TopDestination.SEARCH) RepositorySearchScreen(
                        repository = ExperienceMusicRepository("android.resource://com.kutv.music.debug"),
                        content = repo, onPlay = { _, _, _ -> played = true },
                    )
                }
            }
        }
        ui.onNodeWithTag("top-nav-search").performSemanticsAction(SemanticsActions.RequestFocus)
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("艺人").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("key-A").assertIsFocused()
        remote.pressDPadLeft()
        remote.pressDPadRight()
        ui.onNodeWithText("歌手").assertIsFocused()
        remote.pressDPadCenter()
        remote.pressDPadDown()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("艺人甲").fetchSemanticsNodes().isNotEmpty() }
        remote.pressDPadDown()
        ui.onNodeWithText("艺人甲").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("track-first").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("track-first").assertIsFocused()
        assertTrue(!played)
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("艺人乙").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("艺人乙").assertIsFocused()
        assertEquals(1, requests)
    }

    @Test
    fun playerArtistOpensTheCreditedSingerWithoutInterruptingPlayback() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack().copy(artistIds = mapOf("周杰伦" to "91"))
        var played = false
        val repo = object : TvContentRepository by stubContentRepository() {
            override suspend fun search(query: String, category: SearchCategory, cursor: String?) =
                error("A known artist id should skip name search")
            override suspend fun artistTracks(id: String, cursor: String?): Result<PagedResult<Track>> {
                assertEquals("91", id)
                return Result.success(PagedResult(listOf(sampleTrack("listed", "作品一"))))
            }
        }
        showPlayerWithCollections(track, repo) { played = true }
        ui.onNodeWithTag("player-play").assertIsFocused()
        repeat(3) { remote.pressDPadUp() }
        ui.onNodeWithTag("player-artist").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("track-listed").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("track-listed").assertIsFocused()
        assertTrue(!played)
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-artist-screen").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("player-artist").assertIsFocused()
        repeat(3) { remote.pressDPadDown() }
        ui.onNodeWithTag("player-play").assertIsFocused()
        assertTrue(!played)
    }

    @Test
    fun duetAllowsChoosingSecondSingerAndRetryingNameLookup() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack().copy(artists = listOf("周杰伦", "合作歌手"), artistIds = mapOf("周杰伦" to "91"))
        var searches = 0
        val repo = object : TvContentRepository by stubContentRepository() {
            override suspend fun search(query: String, category: SearchCategory, cursor: String?): Result<PagedResult<ContentCard>> {
                assertEquals("合作歌手", query)
                assertEquals(SearchCategory.ARTIST, category)
                if (++searches == 1) return Result.failure(IllegalStateException("offline"))
                return Result.success(PagedResult(listOf(
                    ContentCard("artist:34", "合作歌手乐队", ContentKind.ARTIST),
                    ContentCard("artist:35", "合作歌手", ContentKind.ARTIST),
                )))
            }
            override suspend fun artistTracks(id: String, cursor: String?): Result<PagedResult<Track>> {
                assertEquals("35", id)
                return Result.success(PagedResult(listOf(sampleTrack("second"))))
            }
        }
        showPlayerWithCollections(track, repo, extraLarge = true) { error("Unexpected playback") }
        ui.onNodeWithTag("player-play").assertIsFocused()
        repeat(3) { remote.pressDPadUp() }
        ui.onNodeWithTag("player-artist").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("选择歌手").fetchSemanticsNodes().isNotEmpty() }
        remote.pressDPadDown()
        ui.onNodeWithText("合作歌手").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("重新查找").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("重新查找").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("track-second").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("track-second").assertIsFocused()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("选择歌手").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("合作歌手").assertIsFocused()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-artist-screen").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("player-artist").assertIsFocused()
    }

    @Test
    fun ambiguousCreditLetsRemoteChooseAndReturnToTheSameResult() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack().copy(artists = listOf("同名歌手"))
        val repo = object : TvContentRepository by stubContentRepository() {
            override suspend fun search(query: String, category: SearchCategory, cursor: String?): Result<PagedResult<ContentCard>> {
                assertEquals("同名歌手", query)
                assertEquals(SearchCategory.ARTIST, category)
                return Result.success(PagedResult(listOf(
                    ContentCard("artist:41", query, ContentKind.ARTIST, subtitle = "12 首歌曲"),
                    ContentCard("artist:42", query, ContentKind.ARTIST, subtitle = "45 首歌曲"),
                )))
            }

            override suspend fun artistTracks(id: String, cursor: String?): Result<PagedResult<Track>> {
                assertEquals("42", id)
                return Result.success(PagedResult(listOf(sampleTrack("chosen"))))
            }
        }
        showPlayerWithCollections(track, repo) { error("Unexpected playback") }
        repeat(3) { remote.pressDPadUp() }
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("12 首歌曲").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("12 首歌曲").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("track-chosen").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("track-chosen").assertIsFocused()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("45 首歌曲").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("45 首歌曲").assertIsFocused()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-artist-screen").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("player-artist").assertIsFocused()
    }

    @Test
    fun playerAlbumUsesIdRestoresFocusAndStillReachesLyrics() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack().copy(source = PlaybackSource.Kugou("s1", "fixture", albumId = "17"))
        var played = false
        val repo = object : TvContentRepository by stubContentRepository() {
            override suspend fun search(query: String, category: SearchCategory, cursor: String?) =
                error("Album id must bypass search")

            override suspend fun albumTracks(id: String, cursor: String?): Result<PagedResult<Track>> {
                assertEquals("17", id)
                return Result.success(PagedResult(listOf(track, sampleTrack("s2", "第二首"))))
            }
        }
        showPlayerWithCollections(track, repo, extraLarge = true, lyrics = sampleLyrics()) { played = true }
        repeat(3) { remote.pressDPadUp() }
        ui.onNodeWithTag("player-artist").assertIsFocused()
        remote.pressDPadRight()
        ui.onNodeWithTag("player-album").assertIsFocused()
        remote.pressDPadDown()
        remote.pressDPadUp()
        ui.onNodeWithTag("player-album").assertIsFocused()
        remote.pressDPadLeft()
        ui.onNodeWithTag("player-artist").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("track-s1").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("player-album-screen").assertExists()
        ui.onNodeWithTag("track-s1").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithTag("track-s2").assertIsFocused()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-album-screen").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("player-album").assertIsFocused()
        remote.pressDPadRight()
        ui.onNodeWithTag("player-lyrics").assertIsFocused()
        assertTrue(!played)
    }

    @Test
    fun albumWithoutAnArtistStillOpensAndLoadsItsTitle() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack().copy(
            artists = emptyList(), album = "", source = PlaybackSource.Kugou("s1", "fixture", albumId = "15"),
        )
        val repo = object : TvContentRepository by stubContentRepository() {
            override suspend fun detail(kind: ContentKind, id: String): Result<ContentDetail> {
                assertEquals(ContentKind.ALBUM, kind)
                assertEquals("15", id)
                return Result.success(AlbumDetail(id, "从详情补全的专辑"))
            }

            override suspend fun albumTracks(id: String, cursor: String?) =
                Result.success(PagedResult(listOf(sampleTrack("song"))))
        }
        showPlayerWithCollections(track, repo) { error("Unexpected playback") }
        ui.onNodeWithTag("player-artist").assertDoesNotExist()
        repeat(3) { remote.pressDPadUp() }
        ui.onNodeWithTag("player-album").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("从详情补全的专辑").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("track-song").assertIsFocused()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-album-screen").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("player-album").assertIsFocused()
        repeat(3) { remote.pressDPadDown() }
        ui.onNodeWithTag("player-play").assertIsFocused()
    }

    @Test
    fun albumWithoutIdOffersEditionsAndRestoresTheSelectedOne() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack().copy(artists = listOf("乐队"), album = "同名专辑")
        var searches = 0
        val repo = object : TvContentRepository by stubContentRepository() {
            override suspend fun search(query: String, category: SearchCategory, cursor: String?): Result<PagedResult<ContentCard>> {
                assertEquals("同名专辑", query)
                assertEquals(SearchCategory.ALBUM, category)
                searches++
                return Result.success(PagedResult(listOf(
                    ContentCard("album:11", query, ContentKind.ALBUM, subtitle = "甲歌手"),
                    ContentCard("album:12", query, ContentKind.ALBUM, subtitle = "乙歌手"),
                )))
            }

            override suspend fun albumTracks(id: String, cursor: String?): Result<PagedResult<Track>> {
                assertEquals("12", id)
                return Result.success(PagedResult(listOf(sampleTrack("edition"))))
            }
        }
        showPlayerWithCollections(track, repo) { error("Unexpected playback") }
        repeat(3) { remote.pressDPadUp() }
        remote.pressDPadRight()
        ui.onNodeWithTag("player-album").assertIsFocused()
        assertEquals(0, searches)
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("甲歌手").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("甲歌手").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadCenter()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("track-edition").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("track-edition").assertIsFocused()
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithText("乙歌手").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("乙歌手").assertIsFocused()
        assertEquals(1, searches)
        remote.pressBack()
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-album-screen").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("player-album").assertIsFocused()
    }

    private fun showPlayerWithCollections(
        track: Track,
        repo: TvContentRepository,
        extraLarge: Boolean = false,
        lyrics: List<TimedLyricLine> = emptyList(),
        onPlay: () -> Unit,
    ) {
        ui.setContent {
            LiquidGlassTheme {
                val density = androidx.compose.ui.platform.LocalDensity.current
                val scaled = if (extraLarge) androidx.compose.ui.unit.Density(density.density, 1.24f) else density
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides scaled,
                    LocalSongActions provides SongActions(emptySet(), {}, {}, {}),
                ) {
                    var collection by remember { mutableStateOf<PlayerCollection?>(null) }
                    NowPlayingScreen(
                        player = PlayerSnapshot(currentTrack = track, queue = listOf(track), queueIndex = 0,
                            durationMs = track.durationMs, quality = "320", lyrics = lyrics),
                        track = track, seek = {}, toggle = onPlay, previous = {}, next = {}, mode = {},
                        select = {}, media = { false }, suspended = collection != null, close = {},
                        onOpenCollection = { collection = it },
                    )
                    collection?.let { target ->
                        PlayerCollectionScreen(
                            collection = target, repo = repo, onPlay = { _, _, _ -> onPlay() },
                            onPlayAll = { _, _ -> onPlay() }, toast = null, close = { collection = null },
                        )
                    }
                }
            }
        }
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-play").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun searchCategoryTabsSwitchKeepsTabBoundsStationary() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val fakeContent = stubContentRepository(hotKeywords = listOf("周杰伦"))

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

        ui.waitUntil(5_000) { ui.onAllNodesWithText("歌曲").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("歌曲").performSemanticsAction(SemanticsActions.RequestFocus)
        ui.waitForIdle()

        val tabs = listOf("歌曲", "歌手", "专辑", "歌单")
        tabs.zipWithNext().forEach { (from, to) ->
            ui.onNodeWithText(from).assertIsFocused()
            // Only the two transitioning buttons should scale. The other two must stay put.
            val stationary = (tabs - from - to).associateWith { ui.onNodeWithText(it).getUnclippedBoundsInRoot() }
            remote.pressDPadRight()
            remote.pressDPadCenter()
            ui.waitForIdle()
            ui.onNodeWithText(to).assertIsFocused().assertIsSelected()
            stationary.forEach { (tab, before) ->
                val after = ui.onNodeWithText(tab).getUnclippedBoundsInRoot()
                assertTrue(
                    "$tab shifted while switching $from to $to: $before -> $after",
                    abs(before.left.value - after.left.value) <= 1f && abs(before.top.value - after.top.value) <= 1f,
                )
            }
        }
    }

    @Test
    fun nowPlayingHidingControlsDoesNotFlashLyricJumpHintOrLoseRestoreTarget() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack()
        val lyrics = sampleLyrics()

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
                        close = {},
                    )
                }
            }
        }

        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-play").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("player-play").assertIsFocused()

        ui.mainClock.autoAdvance = false
        try {
            ui.mainClock.advanceTimeBy(9_900)
            // 逐帧跨越 10 秒自动隐藏阈值，验证每一帧都不会把焦点闪切到歌词跳转提示或进度条提示
            repeat(40) {
                ui.mainClock.advanceTimeBy(16)
                ui.onNodeWithText("按确认键跳转", substring = true).assertDoesNotExist()
                ui.onNodeWithText("快进", substring = true).assertDoesNotExist()
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }

        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-asleep").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("player-asleep").assertIsFocused()
        ui.onNodeWithText("按确认键跳转", substring = true).assertDoesNotExist()

        // 唤醒后焦点应直接回到原停靠按钮（player-play），而不是被误写成歌词区
        remote.pressDPadUp()
        ui.waitUntil(3_000) { ui.onAllNodesWithTag("player-asleep").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("player-play").assertIsFocused()
    }

    @Test
    fun updateSettingsCheckDoesNotYankFocusToTopOfSettings() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val settingsRepo = TvSettingsRepository(MemoryDirectKeyValueStore())
        var updateState by mutableStateOf<UpdateUiState>(UpdateUiState.Idle)
        val release = GithubReleaseInfo(
            tagName = "v9.9.9-test",
            title = "Test Release",
            notes = "",
            assetName = "EchoMusic-TV.apk",
            downloadUrl = "https://github.com/Ico945/EchoMusic-TV/releases/download/v9.9.9-test/app.apk",
            assetSizeBytes = 3_200_000L,
            expectedSha256 = null,
            publishedAt = "2026-12-17T00:00:00Z",
        )

        ui.setContent {
            LiquidGlassTheme {
                AppShell(
                    focus = remember { ShellFocus() },
                    tab = TopDestination.HOME,
                    destination = TopDestination.SETTINGS,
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
                    QualitySettings(
                        settings = settingsRepo,
                        updateState = updateState,
                        onCheckUpdate = { updateState = UpdateUiState.Checking },
                        onDownloadAndInstall = {},
                        onCancelDownload = {},
                        onInstallDownloaded = {},
                        onOpenInstallPermission = {},
                        onRefreshUpdatePermission = {},
                        onApplyQualityToCurrent = {},
                        onNotify = {},
                    )
                }
            }
        }

        ui.waitUntil(5_000) { ui.onAllNodesWithTag("update-action-primary").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("update-action-primary").performSemanticsAction(SemanticsActions.RequestFocus)
        ui.onNodeWithTag("update-action-primary").assertIsFocused()

        // Idle -> Checking（确认点击“检查更新”）：焦点必须留在更新主按钮，不可被拉回顶部外观区
        remote.pressDPadCenter()
        ui.waitUntil(3_000) { ui.onAllNodesWithText("正在检查…").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("update-action-primary").assertIsFocused()
        ui.onNodeWithTag("theme-DARK").assertIsNotFocused()

        // Checking -> UpToDate -> Available（异步结果回来时同样不丢焦点）
        ui.runOnIdle { updateState = UpdateUiState.UpToDate("0.5.0") }
        ui.waitUntil(3_000) { ui.onAllNodesWithText("检查更新").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("update-action-primary").assertIsFocused()

        ui.runOnIdle { updateState = UpdateUiState.Available(release) }
        ui.waitUntil(3_000) { ui.onAllNodesWithText("下载并安装").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("update-action-primary").assertIsFocused()

        // 切到次级按钮「重新检查」并点击，状态回到单一按钮 Checking 时焦点必须无缝转移回主按钮
        remote.pressDPadRight()
        ui.onNodeWithTag("update-action-secondary").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(3_000) { ui.onAllNodesWithText("正在检查…").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("update-action-primary").assertIsFocused()
        ui.onNodeWithTag("theme-DARK").assertIsNotFocused()
    }

    @Test
    fun nowPlayingNeverFlashesLyricJumpHintAcrossEntryQueueWakeAndSuspend() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track1 = sampleTrack("s1", "夜曲")
        val track2 = sampleTrack("s2", "晴天")
        val lyrics = sampleLyrics()
        var playerVisible by mutableStateOf(false)
        var suspended by mutableStateOf(false)
        var snapshot by mutableStateOf(
            PlayerSnapshot(
                currentTrack = track1,
                isPlaying = true,
                positionMs = 1_000L,
                durationMs = 220_000L,
                queue = listOf(track1, track2),
                queueIndex = 0,
                lyrics = lyrics,
            ),
        )

        fun assertNoLyricJumpFlashAcrossFrames(frames: Int = 20, checkSeekHint: Boolean = true) {
            repeat(frames) {
                ui.mainClock.advanceTimeBy(16)
                ui.onNodeWithText("按确认键跳转", substring = true).assertDoesNotExist()
                if (checkSeekHint) {
                    ui.onNodeWithText("快进", substring = true).assertDoesNotExist()
                }
            }
        }

        ui.setContent {
            LiquidGlassTheme {
                CompositionLocalProvider(LocalSongActions provides SongActions(emptySet(), {}, {}, {})) {
                    AppShell(
                        focus = remember { ShellFocus() },
                        tab = TopDestination.HOME,
                        destination = TopDestination.HOME,
                        onDestinationChange = {},
                        nowPlaying = snapshot.currentTrack,
                        isPlaying = snapshot.isPlaying,
                        positionMs = snapshot.positionMs,
                        durationMs = snapshot.durationMs,
                        loginVisible = playerVisible || suspended,
                        accountLabel = "登录",
                        onAccountClick = {},
                        onTogglePlay = {},
                        onPrevious = {},
                        onNext = {},
                        onOpenPlayer = { playerVisible = true },
                    ) {
                        SongList(title = "测试歌单", tracks = listOf(track1, track2)) { clicked, list ->
                            val idx = list.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                            snapshot = snapshot.copy(currentTrack = clicked, queue = list, queueIndex = idx)
                            playerVisible = true
                        }
                    }
                    if (playerVisible) {
                        NowPlayingScreen(
                            player = snapshot,
                            track = snapshot.currentTrack ?: track1,
                            seek = {},
                            toggle = {},
                            previous = {},
                            next = {},
                            mode = {},
                            select = { picked ->
                                val idx = snapshot.queue.indexOfFirst { it.id == picked.id }.coerceAtLeast(0)
                                snapshot = snapshot.copy(currentTrack = picked, queueIndex = idx)
                            },
                            media = { false },
                            suspended = suspended,
                            close = { playerVisible = false },
                        )
                    }
                }
            }
        }

        // 1. 从歌曲列表页点击进入播放页：逐帧不可闪现歌词跳转提示或进度条提示，且首帧直接落到 player-play
        ui.onNodeWithTag("top-nav-HOME").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithTag("track-s1").assertIsFocused()
        ui.mainClock.autoAdvance = false
        try {
            remote.pressDPadCenter()
            assertNoLyricJumpFlashAcrossFrames(25)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-play").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("player-play").assertIsFocused()
        ui.onNodeWithText("按确认键跳转", substring = true).assertDoesNotExist()

        // 2. 打开队列 -> 返回键关闭 & 点选队列曲目关闭：退回队列时歌词区不得闪现
        remote.pressDPadDown()
        ui.onNodeWithTag("player-queue").assertIsFocused()
        remote.pressDPadCenter()
        val dialogQueueTrack1 = hasTestTag("track-s1") and isFocused() and hasAnyAncestor(isDialog())
        val dialogQueueTrack2 = hasTestTag("track-s2") and isFocused() and hasAnyAncestor(isDialog())
        ui.waitUntil(3_000) {
            ui.onAllNodes(dialogQueueTrack1).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNode(dialogQueueTrack1).assertExists()

        ui.mainClock.autoAdvance = false
        try {
            remote.pressBack()
            assertNoLyricJumpFlashAcrossFrames(20)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithTag("player-queue").assertIsFocused()

        remote.pressDPadCenter()
        ui.waitUntil(3_000) {
            ui.onAllNodes(dialogQueueTrack1).fetchSemanticsNodes().isNotEmpty()
        }
        remote.pressDPadDown()
        ui.waitUntil(3_000) {
            ui.onAllNodes(dialogQueueTrack2).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNode(dialogQueueTrack2).assertExists()
        ui.mainClock.autoAdvance = false
        try {
            remote.pressDPadCenter()
            assertNoLyricJumpFlashAcrossFrames(20)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithTag("player-queue").assertIsFocused()
        assertEquals("s2", snapshot.currentTrack?.id)

        // 3. 10 秒自动隐藏 -> 唤醒：全过程不可闪现，唤醒回到原停靠的 player-queue
        ui.mainClock.autoAdvance = false
        try {
            ui.mainClock.advanceTimeBy(9_900)
            assertNoLyricJumpFlashAcrossFrames(40)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-asleep").fetchSemanticsNodes().isNotEmpty() }
        ui.mainClock.autoAdvance = false
        try {
            remote.pressDPadUp()
            assertNoLyricJumpFlashAcrossFrames(25)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.waitUntil(3_000) { ui.onAllNodesWithTag("player-asleep").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("player-queue").assertIsFocused()

        // 4. 从 MV / 登录等遮罩层恢复（suspended: true -> false）时不可闪现
        ui.runOnIdle { suspended = true }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle { suspended = false }
            assertNoLyricJumpFlashAcrossFrames(20)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithTag("player-queue").assertIsFocused()

        // 5. 边界按上/下方向键不得越界落入歌词区（未主动右移进入选词模式前，歌词区连 Focused 语义都不存在）
        remote.pressDPadDown()
        ui.onNodeWithTag("player-queue").assertIsFocused()
        ui.onNodeWithTag("player-lyrics").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))
        ui.onNodeWithText("按确认键跳转", substring = true).assertDoesNotExist()
        remote.pressDPadUp()
        ui.onNodeWithTag("player-play").assertIsFocused()
        remote.pressDPadUp()
        ui.onNodeWithTag("player-seek").assertIsFocused()
        remote.pressDPadUp()
        ui.onNodeWithTag("player-lyrics").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))
        remote.pressDPadUp()
        ui.onNodeWithTag("player-lyrics").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))
        ui.onNodeWithText("按确认键跳转", substring = true).assertDoesNotExist()

        // 6. 主动从最右列按右键仍可正常进入选词模式并退回
        remote.pressDPadDown()
        ui.onNodeWithTag("player-seek").assertIsFocused()
        remote.pressDPadDown()
        ui.onNodeWithTag("player-play").assertIsFocused()
        remote.pressDPadRight()
        remote.pressDPadRight()
        ui.onNodeWithTag("player-lyrics").assertIsFocused()
        ui.waitUntil(3_000) {
            ui.onAllNodesWithText("按确认键跳转", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        remote.pressDPadLeft()
        ui.onNodeWithTag("player-play").assertIsFocused()
        ui.onNodeWithText("按确认键跳转", substring = true).assertDoesNotExist()
    }

    @Test
    fun nowPlayingLyricsFailedShowsRetryWithoutStealingInitialFocus() {
        val remote = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val track = sampleTrack()
        var retries = 0
        var snapshot by mutableStateOf(
            PlayerSnapshot(
                currentTrack = track,
                isPlaying = false,
                positionMs = 0L,
                durationMs = 220_000L,
                queue = listOf(track),
                queueIndex = 0,
                lyrics = emptyList(),
                lyricsStatus = LyricsLoadStatus.FAILED,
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
                        onRetryLyrics = { retries++ },
                        close = {},
                    )
                }
            }
        }

        ui.waitUntil(5_000) { ui.onAllNodesWithTag("player-play").fetchSemanticsNodes().isNotEmpty() }
        // 打开失败态播放页会先自动重试一次，且初始焦点必须保持在 player-play
        ui.waitUntil(3_000) { retries == 1 }
        ui.onNodeWithTag("player-play").assertIsFocused()
        ui.onNodeWithText("歌词加载失败").assertExists()
        ui.onNodeWithTag("player-lyrics-retry").assertIsNotFocused()

        // 主动向右移动到「重试歌词」并按确认键，应触发重试且焦点平滑回到 player-play
        remote.pressDPadRight()
        remote.pressDPadRight()
        ui.onNodeWithTag("player-lyrics-retry").assertIsFocused()
        remote.pressDPadCenter()
        ui.waitUntil(3_000) { retries == 2 }
        ui.onNodeWithTag("player-play").assertIsFocused()

        // 切换为 LOADING 态时显示「正在加载歌词…」，而非「暂无同步歌词」
        ui.runOnIdle { snapshot = snapshot.copy(lyricsStatus = LyricsLoadStatus.LOADING) }
        ui.onNodeWithText("正在加载歌词…").assertExists()
        ui.onNodeWithText("暂无同步歌词").assertDoesNotExist()
    }
}
