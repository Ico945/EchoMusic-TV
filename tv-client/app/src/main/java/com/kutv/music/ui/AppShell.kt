package com.kutv.music.ui

import android.view.KeyEvent as RemoteKey
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.dp
import com.kutv.music.core.model.Track
import com.kutv.music.ui.components.TvBannerToast
import com.kutv.music.ui.theme.AmbientBackground
import com.kutv.music.ui.theme.LocalAlbumAccent
import com.kutv.music.ui.theme.LocalPlaybackHighlight
import com.kutv.music.ui.theme.PlaybackHighlight
import com.kutv.music.ui.theme.TvSpace
import com.kutv.music.ui.theme.albumPalette
import com.kutv.music.ui.theme.paneMotion
import kotlinx.coroutines.flow.StateFlow

internal fun isPlayerShortcutKey(keyCode: Int): Boolean = when (keyCode) {
    RemoteKey.KEYCODE_MENU,
    RemoteKey.KEYCODE_INFO,
    RemoteKey.KEYCODE_CAPTIONS,
    -> true
    else -> false
}

@Composable
internal fun AppShell(
    focus: ShellFocus,
    tab: TopDestination,
    destination: TopDestination,
    onDestinationChange: (TopDestination) -> Unit,
    nowPlaying: Track?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    loginVisible: Boolean,
    accountLabel: String,
    onAccountClick: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenPlayer: () -> Unit,
    accountOpen: Boolean = false,
    toastMessage: String? = null,
    toastIsError: Boolean = false,
    onOpenPlayerFromShortcut: () -> Unit = onOpenPlayer,
    updateAvailable: Boolean = false,
    currentTrackHash: String? = null,
    positionFlow: StateFlow<Long>? = null,
    buffering: Boolean = false,
    media: (RemoteKey) -> Boolean = { false },
    content: @Composable BoxScope.() -> Unit,
) {
    val showMini = nowPlaying != null && destination != TopDestination.NOW_PLAYING && !loginVisible
    focus.activeTab = tab
    focus.page = destination
    focus.hasMini = showMini
    // Compose can move focus to the first tab before disposing a replaced lazy item.
    // Only recover a lost anchor in the same page, never an intentional Back or tab change.
    var contentFocused by remember(focus) { mutableStateOf(false) }
    var contentPlaced by remember(focus) { mutableStateOf(false) }
    var enteredAt by remember(focus) { mutableLongStateOf(-1L) }
    LaunchedEffect(contentFocused, loginVisible) {
        if (contentFocused || loginVisible || enteredAt < 0) return@LaunchedEffect
        withFrameNanos { }
        if (!contentFocused && !focus.pendingEntry && enteredAt == focus.entryRevision &&
            focus.lastContent == null && focus.region != FocusRegion.MINI
        ) {
            focus.firstContent?.requestFocus()
        }
    }
    val palette = albumPalette(nowPlaying?.artworkUri)
    // 仅绑定低频的 currentTrackId / currentTrackHash 与 isPlaying，避免每秒进度刷新引起列表重组
    val playbackHighlight = remember(nowPlaying?.id, currentTrackHash, isPlaying) {
        PlaybackHighlight(
            currentTrackId = nowPlaying?.id,
            currentTrackHash = currentTrackHash,
            isPlaying = isPlaying,
        )
    }
    CompositionLocalProvider(
        LocalShellFocus provides focus,
        LocalAlbumAccent provides palette.first(),
        LocalPlaybackHighlight provides playbackHighlight,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { keyEvent ->
                    val native = keyEvent.nativeKeyEvent
                    // Preview at the same boundary as shortcuts, before a focused
                    // row, button or search field can consume a media key.
                    if (media(native)) return@onPreviewKeyEvent true
                    val isShortcut = isPlayerShortcutKey(native.keyCode)
                    if (nowPlaying != null && !loginVisible &&
                        native.action == RemoteKey.ACTION_DOWN &&
                        native.repeatCount == 0 &&
                        isShortcut
                    ) {
                        onOpenPlayerFromShortcut()
                        true
                    } else {
                        false
                    }
                },
        ) {
            AmbientBackground(palette)
            // 统一安全区与底部 MiniPlayer 避让空间
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(
                        start = TvSpace.XXL,
                        end = TvSpace.XXL,
                        top = 60.dp,
                        bottom = if (showMini) 80.dp else 0.dp,
                    )
                    .paneMotion(destination.ordinal, 12.dp)
                    .focusRequester(focus.content)
                    .onPlaced { contentPlaced = true }
                    .onFocusChanged {
                        if (it.hasFocus) enteredAt = focus.entryRevision
                        contentFocused = it.hasFocus
                    }
                    .focusProperties {
                        // TV can request initial focus as the window is still measuring.
                        // A scrollable child cannot bring a row into view until placement.
                        onEnter = { if (!contentPlaced) cancelFocusChange() }
                        onExit = {
                            when (requestedFocusDirection) {
                                FocusDirection.Up -> focus.upTarget.requestFocus()
                                FocusDirection.Down -> if (showMini) focus.mini.requestFocus()
                                else -> Unit
                            }
                        }
                    }
                    .focusGroup(),
                content = content,
            )
            CompositionLocalProvider(LocalRegion provides FocusRegion.NAV) {
                TopNav(
                    focus = focus,
                    accountOpen = accountOpen,
                    page = destination,
                    accountLabel = accountLabel,
                    navigate = onDestinationChange,
                    account = onAccountClick,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = TvSpace.XXL, vertical = 6.dp),
                    nowPlaying = nowPlaying,
                    isPlaying = isPlaying,
                    onOpenPlayer = onOpenPlayerFromShortcut,
                    updateAvailable = updateAvailable,
                )
            }
            if (showMini) {
                CompositionLocalProvider(LocalRegion provides FocusRegion.MINI) {
                    MiniPlayer(
                        track = nowPlaying,
                        isPlaying = isPlaying,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        onTogglePlay = onTogglePlay,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onOpenPlayer = onOpenPlayer,
                        focus = focus,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp),
                        positionFlow = positionFlow,
                        buffering = buffering,
                    )
                }
            }
            TvBannerToast(
                message = toastMessage,
                isError = toastIsError,
                modifier = Modifier.align(Alignment.TopCenter),
                topOffset = 62.dp,
            )
        }
    }
}
