package com.kutv.music.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.unit.dp
import com.kutv.music.core.model.Track
import com.kutv.music.ui.theme.AmbientBackground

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
    content: @Composable BoxScope.() -> Unit,
) {
    val showMini = nowPlaying != null && destination != TopDestination.NOW_PLAYING && !loginVisible
    focus.activeTab = tab
    focus.hasMini = showMini
    val palette = com.kutv.music.ui.theme.albumPalette(nowPlaying?.artworkUri)
    CompositionLocalProvider(LocalShellFocus provides focus, com.kutv.music.ui.theme.LocalAlbumAccent provides palette.first()) {
        Box(Modifier.fillMaxSize()) {
            AmbientBackground(palette)
            // Reserve the dock's visible footprint as well as end-of-list scroll clearance.
            Box(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 55.dp,
                bottom = if (showMini) 80.dp else 0.dp)
                .focusRequester(focus.content).focusProperties {
                    onExit = {
                        when (requestedFocusDirection) {
                            FocusDirection.Up -> focus.top()
                            FocusDirection.Down -> if (showMini) focus.mini.requestFocus()
                            else -> Unit
                        }
                    }
                }.focusGroup(), content = content)
            CompositionLocalProvider(LocalRegion provides FocusRegion.NAV) {
                TopNav(focus, accountOpen, destination, accountLabel, onDestinationChange, onAccountClick,
                    Modifier.align(Alignment.TopCenter).padding(horizontal = 36.dp, vertical = 4.dp))
            }
            if (showMini) CompositionLocalProvider(LocalRegion provides FocusRegion.MINI) {
                MiniPlayer(nowPlaying, isPlaying, positionMs, durationMs, onTogglePlay, onPrevious, onNext,
                    onOpenPlayer, focus, Modifier.align(Alignment.BottomCenter).padding(bottom = 13.dp))
            }
        }
    }
}
