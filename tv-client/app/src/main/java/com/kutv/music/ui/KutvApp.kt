package com.kutv.music.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.kutv.music.BuildConfig
import com.kutv.music.R
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.application.settings.TvSettingsRepository
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.Track
import com.kutv.music.direct.KugouSessionState
import com.kutv.music.update.UpdateUiState
import com.kutv.music.update.hasAvailableUpdate
import com.kutv.music.ui.components.HomeHeroSkeleton
import com.kutv.music.ui.components.PosterShelfSkeleton
import com.kutv.music.ui.components.TvStatePanel
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Immutable
internal data class ToastNotice(
    val id: Long,
    val text: String,
    val isError: Boolean = false,
)

@Composable
fun KutvApp(model: NativeMusicViewModel, onExit: () -> Unit) {
    LaunchedEffect(model) {
        withFrameNanos { }
        model.start()
    }
    val data by model.dataConnection.collectAsStateWithLifecycle()
    val session = if (data == DataConnection.READY) model.session.collectAsStateWithLifecycle().value else null
    val account = session as? KugouSessionState.LoggedIn
    val facade by model.playback.collectAsStateWithLifecycle()
    val idle = remember { MutableStateFlow(PlayerSnapshot()) }
    val playerFlow = remember(facade) {
        (facade?.state ?: idle).map { it.copy(positionMs = 0L) }.distinctUntilChanged()
    }
    val player by playerFlow.collectAsStateWithLifecycle(
        initialValue = facade?.state?.value?.copy(positionMs = 0L) ?: PlayerSnapshot(),
    )
    LifecycleStartEffect(facade, player.currentTrack != null) {
        facade?.setPositionUpdatesRequested(player.currentTrack != null)
        onStopOrDispose { facade?.setPositionUpdatesRequested(false) }
    }

    // 递增 id 的悬浮玻璃轻提示，连续触发相同文案也能重置倒计时，避免竞态秒关
    val message by model.message.collectAsStateWithLifecycle()
    var banner by remember { mutableStateOf<ToastNotice?>(null) }
    var noticeSeq by remember { mutableLongStateOf(0L) }

    LaunchedEffect(message, player.error?.errorId) {
        val errorText = player.error?.message
        val text = message ?: errorText ?: return@LaunchedEffect
        val isErr = message == null && errorText != null
        noticeSeq++
        banner = ToastNotice(id = noticeSeq, text = text, isError = isErr)
        if (message != null) model.dismissMessage()
        else player.error?.let { facade?.clearError(it.errorId) }
    }
    LaunchedEffect(banner?.id) {
        if (banner != null) {
            delay(TvMotion.BannerMs)
            banner = null
        }
    }

    var tab by rememberSaveable { mutableStateOf(TopDestination.HOME) }
    var overlay by rememberSaveable { mutableStateOf<TopDestination?>(null) }
    var playerVisible by rememberSaveable { mutableStateOf(false) }
    var loginVisible by rememberSaveable { mutableStateOf(false) }
    val focus = remember { ShellFocus() }
    var loginOrigin by remember { mutableStateOf<FocusRequester?>(null) }
    var restoreLogin by remember { mutableStateOf(false) }
    var playerOrigin by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(model) {
        model.playerRequests.collect {
            playerOrigin = focus.current
            playerVisible = true
        }
    }
    var restoreDock by remember { mutableStateOf(false) }
    var exitDeadline by remember { mutableLongStateOf(0L) }
    val openLogin = {
        loginOrigin = focus.current
        loginVisible = true
        exitDeadline = 0L
    }
    val dismissLogin = { loginVisible = false; restoreLogin = true }
    LaunchedEffect(session) {
        if (session == KugouSessionState.Expired && !loginVisible) {
            model.notifyUser("登录已过期，请重新扫码")
            openLogin()
        }
    }
    val destination = overlay ?: tab
    var video by remember { mutableStateOf<com.kutv.music.core.model.Track?>(null) }
    val user = account?.account?.userId
    val feeds by model.browse.collectAsStateWithLifecycle()
    LaunchedEffect(data, user) { if (data == DataConnection.READY) model.loadBrowse(user) }
    val liked by model.favoriteKeys.collectAsStateWithLifecycle()
    LaunchedEffect(user) { model.loadFavorites(user) }
    val actions = remember(user, liked, model) {
        SongActions(
            favorites = liked.orEmpty(),
            favorite = { track ->
                if (user == null) openLogin() else model.toggleFavorite(track, user)
            },
            mv = { track -> if (!track.mvId.isNullOrBlank()) video = track },
            enqueue = { track ->
                model.command { playNext(track.id).also { if (it) model.notifyUser("已加入下一首播放") } }
            },
            findVideo = model::matchingVideo,
        )
    }

    LaunchedEffect(loginVisible, playerVisible, restoreLogin, restoreDock) {
        if (!loginVisible && restoreLogin) {
            withFrameNanos { }
            focus.restore(loginOrigin)
            restoreLogin = false
        } else if (!playerVisible && restoreDock) {
            withFrameNanos { }
            if (playerOrigin != null) focus.restore(playerOrigin)
            else if (focus.hasMini) focus.mini.requestFocus()
            else focus.top()
            playerOrigin = null
            restoreDock = false
        }
    }
    LaunchedEffect(exitDeadline, focus.region) {
        if (exitDeadline != 0L) {
            if (focus.region == FocusRegion.NAV) delay((exitDeadline - SystemClock.uptimeMillis()).coerceAtLeast(0))
            exitDeadline = 0L
        }
    }
    BackHandler {
        when {
            loginVisible -> dismissLogin()
            playerVisible -> {
                playerVisible = false
                restoreDock = true
            }
            focus.pendingEntry || focus.region != FocusRegion.NAV || overlay != null -> {
                overlay = null
                focus.top()
            }
            SystemClock.uptimeMillis() < exitDeadline -> onExit()
            else -> exitDeadline = SystemClock.uptimeMillis() + 2200L
        }
    }

    val fullscreenActive = loginVisible || playerVisible || video != null
    val shellToastText = when {
        fullscreenActive -> null
        exitDeadline != 0L -> "再按一次退出应用"
        else -> banner?.text
    }
    val shellToastError = exitDeadline == 0L && banner?.isError == true
    val updateState by model.updateState.collectAsStateWithLifecycle()
    val activeTrack = player.currentTrack
    val currentTrackHash = remember(activeTrack?.id, activeTrack?.source) {
        val candidate = (activeTrack?.source as? PlaybackSource.Kugou)?.hash?.takeIf(String::isNotBlank)
            ?: activeTrack?.id?.let { id ->
                (model.boundTrack(id)?.source as? PlaybackSource.Kugou)?.hash?.takeIf(String::isNotBlank)
                    ?: (com.kutv.music.player.PlaybackQueueRuntime.currentSnapshot().queue
                        .firstOrNull { it.id == id }?.source as? PlaybackSource.Kugou)?.hash
            }
        candidate?.takeIf(String::isNotBlank)?.uppercase()
    }
    CompositionLocalProvider(LocalSongActions provides actions) {
        AppShell(
            focus = focus,
            tab = tab,
            destination = destination,
            loginVisible = fullscreenActive,
            onDestinationChange = { target ->
                exitDeadline = 0L
                focus.pendingEntry = false
                playerVisible = false
                if (target in TopDestination.tabs) {
                    tab = target
                    overlay = null
                } else overlay = target
            },
            nowPlaying = player.currentTrack,
            isPlaying = player.isPlaying,
            positionMs = player.positionMs,
            durationMs = player.durationMs,
            accountOpen = loginVisible,
            accountLabel = account?.account?.nickname?.take(8) ?: "登录",
            onAccountClick = openLogin,
            onTogglePlay = { model.command { toggle() } },
            onOpenPlayer = { playerOrigin = null; playerVisible = true },
            onPrevious = { model.command { previous() } },
            onNext = { model.command { next() } },
            toastMessage = shellToastText,
            toastIsError = shellToastError,
            onOpenPlayerFromShortcut = { playerOrigin = focus.current; playerVisible = true },
            updateAvailable = updateState.hasAvailableUpdate,
            currentTrackHash = currentTrackHash,
            positionFlow = facade?.positionMs,
            buffering = player.buffering,
        ) {
            when (data) {
                DataConnection.STARTING -> LoadingContent()
                DataConnection.FAILED -> RepositoryErrorContent("本机音乐服务初始化失败", model::retryData)
                DataConnection.READY -> key(account?.account?.userId) {
                    val tabStateHolder = rememberSaveableStateHolder()
                    val playTrack: (Track, List<Track>, TrackPageContinuation?) -> Unit = { track, queueTracks, continuation ->
                        if (account == null && track.source is PlaybackSource.Kugou) {
                            model.notifyUser("请先登录酷狗账号后播放")
                            openLogin()
                        } else {
                            model.play(track, queueTracks, continuation)
                        }
                    }
                    val playQueue: (List<Track>, TrackPageContinuation?) -> Unit = { queueTracks, continuation ->
                        if (account == null && queueTracks.any { it.source is PlaybackSource.Kugou }) {
                            model.notifyUser("请先登录酷狗账号后播放")
                            openLogin()
                        } else {
                            model.playAll(queueTracks, continuation)
                        }
                    }
                    when (destination) {
                        TopDestination.HOME, TopDestination.DISCOVER -> tabStateHolder.SaveableStateProvider(destination.name) {
                            key(destination) {
                                BrowseDestination(
                                    page = destination,
                                    feeds = feeds,
                                    repo = model.content,
                                    play = playTrack,
                                    playAll = playQueue,
                                    tune = { station -> if (account == null) openLogin() else model.playStation(station) },
                                    retry = model::retryBrowse,
                                    current = player.currentTrack,
                                    onResumeCurrent = {
                                        playerOrigin = focus.current
                                        playerVisible = true
                                        if (!player.isPlaying) model.command { setPlaying(true) }
                                    },
                                    onPlayPrivateFm = {
                                        if (account == null) openLogin() else model.playPrivateFm()
                                    },
                                    cachedCategoryPlaylists = model::cachedCategoryPlaylists,
                                    onCategoryPlaylistsLoaded = model::cacheCategoryPlaylists,
                                )
                            }
                        }
                        TopDestination.LIBRARY -> tabStateHolder.SaveableStateProvider(destination.name) {
                            LibraryScreen(model, account?.account, openLogin)
                        }
                        TopDestination.SEARCH -> RepositorySearchScreen(
                            repository = model.music,
                            content = model.content,
                            onPlay = playTrack,
                            onPlayAll = playQueue,
                            boundTrack = model::boundTrack,
                        )
                        TopDestination.SETTINGS -> QualitySettings(
                            settings = model.settings,
                            updateState = updateState,
                            onCheckUpdate = { model.checkForUpdates(silent = false) },
                            onDownloadAndInstall = model::downloadAndInstallUpdate,
                            onCancelDownload = model::cancelUpdateDownload,
                            onInstallDownloaded = model::installDownloadedUpdate,
                            onOpenInstallPermission = model::openInstallPermissionSettings,
                            onRefreshUpdatePermission = model::refreshUpdatePermission,
                            onApplyQualityToCurrent = model::applyDefaultQualityToCurrent,
                            onNotify = model::notifyUser,
                        )
                        TopDestination.NOW_PLAYING -> Unit
                    }
                }
            }
        }

        val current = player.currentTrack
        val keepFullscreenAwake = (playerVisible && current != null) || video != null
        val hostView = androidx.compose.ui.platform.LocalView.current
        val hostWindow = remember(hostView) { hostView.context.findActivity()?.window }
        DisposableEffect(hostView, hostWindow, keepFullscreenAwake) {
            val previousKeepScreenOn = hostView.keepScreenOn
            if (keepFullscreenAwake) {
                hostView.keepScreenOn = true
                hostWindow?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onDispose {
                if (keepFullscreenAwake) {
                    hostView.keepScreenOn = previousKeepScreenOn
                    hostWindow?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        LaunchedEffect(current?.id, facade) {
            if (facade != null && current == null && playerVisible) {
                playerVisible = false
                focus.top()
            }
        }
        if (playerVisible && current != null) {
            val bound = remember(current) { model.boundTrack(current.id) }
            val track = remember(current, bound) { mergeNowPlayingTrack(current, bound) }
            val videoId = key(track.id) {
                produceState(track.mvId, track.id) { value = model.matchingVideo(track) }.value
            }
            NowPlayingScreen(
                player = player,
                track = remember(track, videoId) { track.copy(mvId = videoId) },
                seek = { model.command { seekBy(it) } },
                toggle = { model.command { toggle() } },
                previous = { model.command { previous() } },
                next = { model.command { next() } },
                mode = {
                    model.command {
                        setRepeatMode(when (state.value.repeatMode) { 0 -> "all"; 2 -> "one"; else -> "off" })
                    }
                },
                select = { item -> model.command { selectQueueItem(item.id) } },
                media = model::handleMedia,
                suspended = loginVisible || video != null,
                externalToast = if (video == null && !loginVisible) banner else null,
                fallbackArtworkUri = current.artworkUri,
                positionFlow = facade?.positionMs,
                seekTo = { trackId, targetMs -> model.command { seekTo(trackId, targetMs) } },
                switchQuality = { quality -> model.runCommandResult { setQuality(quality) } },
                shuffleQueue = { model.command { editQueue("shuffle", null) } },
                removeQueueItem = { item -> model.command { editQueue("remove", item.id) } },
                clearPendingQueue = { model.command { editQueue("clearPending", null) } },
                close = {
                    playerVisible = false
                    restoreDock = true
                },
            )
        }
        if (video != null) {
            NativeMvScreen(
                track = video!!,
                model = model,
                externalToast = if (!loginVisible) banner else null,
            ) { video = null }
        }
    }

    if (loginVisible && data == DataConnection.READY) {
        LoginPanel(model.auth, account, model::logout, dismissLogin)
    }
}

internal fun mergeNowPlayingTrack(current: Track, bound: Track?): Track =
    if (bound == null) current
    else bound.copy(
        artworkUri = bound.artworkUri.ifBlank { current.artworkUri },
        album = bound.album.ifBlank { current.album },
        qualities = current.qualities.ifEmpty { bound.qualities },
    )

@Composable
private fun QualitySettings(
    settings: TvSettingsRepository,
    updateState: UpdateUiState,
    onCheckUpdate: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onOpenInstallPermission: () -> Unit,
    onRefreshUpdatePermission: () -> Unit,
    onApplyQualityToCurrent: (String) -> Unit,
    onNotify: (String) -> Unit,
) {
    LifecycleResumeEffect(Unit) {
        onRefreshUpdatePermission()
        onPauseOrDispose { }
    }

    val currentSettings by settings.state.collectAsStateWithLifecycle()
    val quality = when (currentSettings.defaultQuality.lowercase()) {
        "high", "super" -> "hires"
        else -> currentSettings.defaultQuality.lowercase()
    }
    val appearance = LocalAppearance.current
    val setAppearance = LocalSetAppearance.current
    val fontScale = LocalFontScale.current
    val setFontScale = LocalSetFontScale.current
    val cardShape = RoundedCornerShape(TvRadius.LG)
    val qualityOptions = remember {
        listOf(
            "128" to "标准 128k",
            "320" to "高品 320k",
            "flac" to "无损 FLAC",
            "hires" to "Hi-Res",
        )
    }
    val currentQualityLabel = qualityOptions.firstOrNull { it.first == quality }?.second ?: "高品 320k"

    LazyColumn(
        Modifier.fillMaxSize().fadingListEdges(),
        contentPadding = browsePadding(),
        verticalArrangement = Arrangement.spacedBy(TvSpace.MD),
    ) {
        item {
            Text(
                text = "设置",
                color = glass.ink,
                fontSize = TvType.PageTitle,
                lineHeight = TvType.PageTitleLine,
                fontWeight = FontWeight.Bold,
            )
        }

        // 分组 1：外观主题
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(glass.surfaceRaised, cardShape)
                    .padding(horizontal = TvSpace.LG, vertical = TvSpace.MD),
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
                    Text(
                        text = "外观",
                        color = glass.ink,
                        fontSize = TvType.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "选择适合客厅光线环境的深浅视觉风格（当前：${appearance.label}）",
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                    Appearance.entries.forEach { option ->
                        val isSelected = option == appearance
                        GlassButton(
                            onClick = {
                                setAppearance(option)
                                onNotify("外观已切换为${option.label}")
                            },
                            modifier = Modifier
                                .contentEdges(first = true, entry = option == Appearance.DARK)
                                .testTag("theme-${option.name}"),
                            selected = isSelected,
                            emphasis = if (isSelected) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                        ) {
                            Text(
                                text = option.label,
                                fontSize = TvType.Title,
                                lineHeight = TvType.TitleLine,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // 分组 2：界面字体大小
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(glass.surfaceRaised, cardShape)
                    .padding(horizontal = TvSpace.LG, vertical = TvSpace.MD),
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
                    Text(
                        text = "字体大小",
                        color = glass.ink,
                        fontSize = TvType.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "全局缩放界面文案与歌词字号，适配不同客厅观看距离（当前：${fontScale.label}）",
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                    FontScale.entries.forEach { option ->
                        val isSelected = option == fontScale
                        GlassButton(
                            onClick = {
                                setFontScale(option)
                                onNotify("字体大小已设为${option.label}")
                            },
                            modifier = Modifier.testTag("font-${option.name}"),
                            selected = isSelected,
                            emphasis = if (isSelected) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                        ) {
                            Text(
                                text = option.label,
                                fontSize = TvType.Title,
                                lineHeight = TvType.TitleLine,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // 分组 3：默认播放音质
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(glass.surfaceRaised, cardShape)
                    .padding(horizontal = TvSpace.LG, vertical = TvSpace.MD),
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
                    Text(
                        text = "默认播放音质",
                        color = glass.ink,
                        fontSize = TvType.SectionTitle,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "高品与无损音质需酷狗账号权益及稳定网络环境（当前：$currentQualityLabel）",
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                    qualityOptions.forEach { (id, label) ->
                        val isSelected = quality == id
                        GlassButton(
                            onClick = {
                                settings.update(TvSettingsRepository.KEY_DEFAULT_QUALITY, id)
                                    .onSuccess {
                                        onApplyQualityToCurrent(id)
                                        onNotify("默认音质已设为 $label")
                                    }
                                    .onFailure { onNotify("音质设置保存失败，请重试") }
                            },
                            modifier = Modifier.testTag("quality-$id"),
                            selected = isSelected,
                            emphasis = if (isSelected) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                        ) {
                            Text(
                                text = label,
                                fontSize = TvType.Title,
                                lineHeight = TvType.TitleLine,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // 分组 4：软件更新（直连 GitHub Releases）
        item {
            UpdateSettingsCard(
                updateState = updateState,
                onCheckUpdate = onCheckUpdate,
                onDownloadAndInstall = onDownloadAndInstall,
                onCancelDownload = onCancelDownload,
                onInstallDownloaded = onInstallDownloaded,
                onOpenInstallPermission = onOpenInstallPermission,
            )
        }

        item {
            Text(
                text = "遥控器提示：方向键浏览，确认键播放，返回键快速回到顶部导航，菜单键或顶部「播放中」入口随时直达全屏歌词",
                color = glass.tertiary,
                fontSize = TvType.Body,
                lineHeight = TvType.BodyLine,
            )
        }
    }
}

@Composable
private fun UpdateSettingsCard(
    updateState: UpdateUiState,
    onCheckUpdate: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onOpenInstallPermission: () -> Unit,
) {
    val cardShape = RoundedCornerShape(TvRadius.LG)
    val versionText = "v${BuildConfig.VERSION_NAME}"
    val latestRelease = when (updateState) {
        is UpdateUiState.Available -> updateState.release
        is UpdateUiState.Downloading -> updateState.release
        is UpdateUiState.ReadyToInstall -> updateState.release
        is UpdateUiState.PermissionRequired -> updateState.release
        is UpdateUiState.Error -> updateState.release
        else -> null
    }
    val statusDescription = when (updateState) {
        UpdateUiState.Idle -> "从 GitHub Releases 自动拉取最新版安装包，省去 U 盘拷贝步骤"
        UpdateUiState.Checking -> "正在从 GitHub 查询最新发布版本…"
        is UpdateUiState.UpToDate -> "当前已是最新版本（$versionText）"
        is UpdateUiState.Available -> {
            val sizeLabel = if (updateState.release.assetSizeBytes > 0L) {
                " · ${formatUpdateSize(updateState.release.assetSizeBytes)}"
            } else ""
            "发现新版本 ${updateState.release.tagName}$sizeLabel，支持应用内直接下载并拉起更新"
        }
        is UpdateUiState.Downloading -> {
            val total = updateState.totalBytes
            val done = updateState.downloadedBytes
            if (total > 0L) {
                val percent = ((done * 100L) / total).coerceIn(0L, 100L)
                "正在下载 ${updateState.release.tagName}：$percent%（${formatUpdateSize(done)} / ${formatUpdateSize(total)}）"
            } else {
                "正在下载 ${updateState.release.tagName}：已下载 ${formatUpdateSize(done)}"
            }
        }
        is UpdateUiState.ReadyToInstall -> "${updateState.release.tagName} 已下载并校验完成，点击立即安装即可覆盖升级"
        is UpdateUiState.PermissionRequired -> "需要授予「安装未知应用」权限后，才能直接安装 ${updateState.release.tagName}"
        is UpdateUiState.Error -> updateState.message
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(glass.surfaceRaised, cardShape)
            .padding(horizontal = TvSpace.LG, vertical = TvSpace.MD)
            .testTag("update-section"),
        verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Text(
                    text = "软件更新",
                    color = glass.ink,
                    fontSize = TvType.SectionTitle,
                    fontWeight = FontWeight.SemiBold,
                )
                Box(
                    Modifier
                        .background(glass.surfaceQuiet, pillShape)
                        .padding(horizontal = TvSpace.SM, vertical = 3.dp),
                ) {
                    Text(
                        text = versionText,
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (latestRelease != null) {
                    Box(
                        Modifier
                            .background(glass.accentSoft, pillShape)
                            .padding(horizontal = TvSpace.SM, vertical = 3.dp),
                    ) {
                        Text(
                            text = "有新版本 ${latestRelease.tagName}",
                            color = glass.accent,
                            fontSize = TvType.Body,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Text(
                text = statusDescription,
                color = if (updateState is UpdateUiState.Error) glass.danger else glass.secondary,
                fontSize = TvType.Body,
                lineHeight = TvType.BodyLine,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (updateState is UpdateUiState.Downloading) {
            val fraction = if (updateState.totalBytes > 0L) {
                (updateState.downloadedBytes.toFloat() / updateState.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else 0f
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(glass.hairline, pillShape),
            ) {
                if (fraction > 0f) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fraction)
                            .background(glass.accent, pillShape),
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
            when (updateState) {
                UpdateUiState.Idle,
                is UpdateUiState.UpToDate,
                -> {
                    GlassButton(
                        onClick = onCheckUpdate,
                        modifier = Modifier.contentEdges(last = true).testTag("update-action-primary"),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("检查更新", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                }
                UpdateUiState.Checking -> {
                    GlassButton(
                        onClick = {},
                        modifier = Modifier.contentEdges(last = true).testTag("update-action-primary"),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("正在检查…", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                }
                is UpdateUiState.Available -> {
                    GlassButton(
                        onClick = onDownloadAndInstall,
                        modifier = Modifier.contentEdges(last = true).testTag("update-action-primary"),
                        emphasis = ButtonEmphasis.PRIMARY,
                    ) {
                        Text("下载并安装", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(
                        onClick = onCheckUpdate,
                        modifier = Modifier.contentEdges(last = true).testTag("update-action-secondary"),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("重新检查", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                }
                is UpdateUiState.Downloading -> {
                    GlassButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.contentEdges(last = true).testTag("update-action-primary"),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("取消下载", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                }
                is UpdateUiState.ReadyToInstall -> {
                    GlassButton(
                        onClick = onInstallDownloaded,
                        modifier = Modifier.contentEdges(last = true).testTag("update-action-primary"),
                        emphasis = ButtonEmphasis.PRIMARY,
                    ) {
                        Text("立即安装", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(
                        onClick = onDownloadAndInstall,
                        modifier = Modifier.contentEdges(last = true).testTag("update-action-secondary"),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("重新下载", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                }
                is UpdateUiState.PermissionRequired -> {
                    GlassButton(
                        onClick = onOpenInstallPermission,
                        modifier = Modifier.contentEdges(last = true).testTag("update-action-primary"),
                        emphasis = ButtonEmphasis.PRIMARY,
                    ) {
                        Text("去开启安装权限", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(
                        onClick = onInstallDownloaded,
                        modifier = Modifier.contentEdges(last = true).testTag("update-action-secondary"),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("立即安装", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                }
                is UpdateUiState.Error -> {
                    if (updateState.release != null) {
                        GlassButton(
                            onClick = onDownloadAndInstall,
                            modifier = Modifier.contentEdges(last = true).testTag("update-action-primary"),
                            emphasis = ButtonEmphasis.PRIMARY,
                        ) {
                            Text("重试下载", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                        }
                        GlassButton(
                            onClick = onCheckUpdate,
                            modifier = Modifier.contentEdges(last = true).testTag("update-action-secondary"),
                            emphasis = ButtonEmphasis.SECONDARY,
                        ) {
                            Text("重新检查", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                        }
                    } else {
                        GlassButton(
                            onClick = onCheckUpdate,
                            modifier = Modifier.contentEdges(last = true).testTag("update-action-primary"),
                            emphasis = ButtonEmphasis.PRIMARY,
                        ) {
                            Text("重试检查", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

private fun formatUpdateSize(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L).toDouble() / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}

/** A request belongs to the visible destination and account. Leaving cancels it, retry starts a fresh load. */
@Composable
internal fun <T> RepositoryContent(
    load: suspend () -> Result<T>,
    loading: @Composable () -> Unit = { LoadingContent() },
    content: @Composable (T) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val request by rememberUpdatedState(load)
    key(attempt) {
        var response by remember { mutableStateOf<Result<T>?>(null) }
        LaunchedEffect(Unit) {
            response = try {
                Result.success(withContext(Dispatchers.IO) { request().getOrThrow() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        val result = response
        when {
            result == null -> loading()
            result.isFailure -> RepositoryErrorContent("酷狗内容暂时不可用，请检查网络后重试") { attempt++ }
            else -> content(result.getOrThrow())
        }
    }
}

@Composable
private fun LoadingContent() {
    Column(
        modifier = Modifier.fillMaxSize().padding(browsePadding()),
        verticalArrangement = Arrangement.spacedBy(TvSpace.LG),
    ) {
        HomeHeroSkeleton(Modifier.padding(horizontal = TvSpace.SM).height(144.dp))
        PosterShelfSkeleton("正在准备音乐…")
    }
}

@Composable
private fun RepositoryErrorContent(message: String, onRetry: () -> Unit) {
    TvStatePanel(
        iconRes = R.drawable.ic_music_note,
        title = "内容加载失败",
        message = message,
        actionLabel = "重试",
        onAction = onRetry,
        actionModifier = Modifier.contentEdges(first = true, last = true),
    )
}

@Composable
internal fun LoginRequiredContent(onLogin: () -> Unit) {
    TvStatePanel(
        iconRes = R.drawable.ic_nav_user,
        title = "此内容需要登录",
        message = "使用酷狗概念版 App 扫码登录你的酷狗账号",
        actionLabel = "登录",
        onAction = onLogin,
        actionModifier = Modifier.contentEdges(first = true, last = true),
    )
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
