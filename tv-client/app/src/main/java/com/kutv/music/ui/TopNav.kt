package com.kutv.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.Track
import com.kutv.music.ui.components.EqualizerBars
import com.kutv.music.ui.theme.*

@Composable
internal fun TopNav(
    focus: ShellFocus,
    accountOpen: Boolean,
    page: TopDestination,
    accountLabel: String,
    navigate: (TopDestination) -> Unit,
    account: () -> Unit,
    modifier: Modifier = Modifier,
    nowPlaying: Track? = null,
    isPlaying: Boolean = false,
    onOpenPlayer: () -> Unit = {},
    updateAvailable: Boolean = false,
) {
    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var entered by remember(focus) { mutableStateOf(false) }
    LaunchedEffect(focus, windowFocused) {
        if (windowFocused && !entered) {
            inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
            entered = focus.top()
            if (!entered) {
                withFrameNanos { }
                entered = focus.top()
            }
        }
    }
    var hovered by remember { mutableStateOf<TopDestination?>(null) }
    var directional by remember { mutableStateOf(false) }
    val activePage by rememberUpdatedState(page)
    val select by rememberUpdatedState(navigate)
    LaunchedEffect(hovered) {
        val target = hovered ?: return@LaunchedEffect
        if (directional && target != page) {
            kotlinx.coroutines.delay(160)
            if (directional && activePage != target) select(target)
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .onFocusChanged { if (!it.hasFocus) directional = false }
            .focusGroup()
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && (it.key == Key.DirectionLeft || it.key == Key.DirectionRight)) {
                    focus.pendingEntry = false
                    focus.entryRevision++
                    directional = true
                }
                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp && focus.hasMini) {
                    // A shortcut from any tab, even when the current shelf is very long.
                    if (it.nativeKeyEvent.repeatCount == 0) focus.mini.requestFocus()
                    return@onPreviewKeyEvent true
                }
                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                    val target = hovered
                    if (target != null && target != page) {
                        directional = false
                        navigate(target)
                        focus.pendingEntry = true
                    } else {
                        focus.enterFromNav()
                    }
                    true
                } else false
            }
            .padding(horizontal = TvSpace.SM),
    ) {
        // 左侧极简品牌标识
        Row(
            Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(10, 18, 13).forEach { height ->
                    Box(Modifier.size(3.dp, height.dp).background(glass.accent, pillShape))
                }
            }
            Spacer(Modifier.width(TvSpace.XS))
            Text(
                text = "EchoMusic",
                color = glass.ink,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        // 中央液态玻璃主导航胶囊
        Row(
            Modifier
                .align(Alignment.Center)
                .heightIn(min = 46.dp)
                .glassSurface(pillShape)
                .padding(horizontal = 5.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TvSpace.XXS),
        ) {
            TopDestination.tabs.forEach { item ->
                val selected = !accountOpen && item == page
                Box(Modifier.focusRestorer(focus.tabs.getValue(item)).focusGroup()) {
                    GlassAction(
                        // Confirm the tab without leaving the horizontal navigation chain.
                        onClick = { directional = false; navigate(item) },
                        modifier = Modifier
                            .widthIn(min = 80.dp)
                            .heightIn(min = 36.dp)
                            .semantics { this.selected = selected }
                            .onFocusChanged {
                                if (it.isFocused) hovered = item else if (hovered == item) hovered = null
                            }
                            .focusRequester(focus.tabs.getValue(item))
                            .testTag("top-nav-${item.name}"),
                        selected = selected,
                        isolatePrimary = false,
                        surfaceStyle = when {
                            hovered == item -> SurfaceStyle.PURE_LIGHT
                            selected -> SurfaceStyle.RAISED
                            else -> SurfaceStyle.NONE
                        },
                        bottomIndicatorColor = if (selected && hovered != item) glass.accent else Color.Unspecified,
                    ) {
                        Text(
                            text = item.label,
                            color = if (hovered == item) glass.pureControlInk else if (selected) glass.ink else glass.secondary,
                            fontSize = TvType.Title,
                            lineHeight = TvType.TitleLine,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                    }
                }
            }
        }

        // 右侧工具图标（搜索 / 账号 / 设置）
        Row(
            Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavIcon(
                label = "搜索",
                icon = R.drawable.ic_nav_search,
                tag = "search",
                modifier = Modifier.focusRequester(focus.search),
                selected = !accountOpen && page == TopDestination.SEARCH,
                onClick = { navigate(TopDestination.SEARCH) },
            )
            NavIcon(
                label = accountLabel,
                icon = R.drawable.ic_nav_user,
                tag = "account",
                selected = accountOpen,
                badgeOnline = accountLabel != "登录",
                onClick = account,
            )
            NavIcon(
                label = "设置",
                icon = R.drawable.ic_nav_settings,
                tag = "settings",
                modifier = Modifier.focusRequester(focus.settings),
                selected = !accountOpen && page == TopDestination.SETTINGS,
                badgeAccent = updateAvailable,
                onClick = { navigate(TopDestination.SETTINGS) },
            )
            if (nowPlaying != null) {
                GlassAction(
                    onClick = onOpenPlayer,
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .semantics { contentDescription = "打开全屏播放" }
                        .testTag("top-nav-now-playing"),
                    surfaceStyle = SurfaceStyle.GLASS,
                ) {
                    Row(
                        Modifier.padding(horizontal = TvSpace.SM, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        EqualizerBars(
                            active = isPlaying,
                            color = glass.accent,
                        )
                        Text(
                            text = if (isPlaying) "播放中" else "已暂停",
                            color = glass.ink,
                            fontSize = TvType.Body,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NavIcon(
    label: String,
    icon: Int,
    tag: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    badgeOnline: Boolean = false,
    badgeAccent: Boolean = false,
    onClick: () -> Unit,
) {
    GlassAction(
        onClick = onClick,
        modifier = modifier
            .size(38.dp)
            .semantics { this.selected = selected }
            .testTag("top-nav-$tag"),
        selected = selected,
        surfaceStyle = if (selected) SurfaceStyle.RAISED else SurfaceStyle.NONE,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                modifier = Modifier.size(19.dp),
                tint = if (selected) glass.accent else glass.ink,
            )
            if (badgeOnline || badgeAccent) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 6.dp)
                        .size(6.dp)
                        .background(if (badgeAccent) glass.accent else glass.success, CircleShape)
                )
            }
        }
    }
}
