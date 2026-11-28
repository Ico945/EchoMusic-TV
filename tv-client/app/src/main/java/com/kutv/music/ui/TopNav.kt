package com.kutv.music.ui

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.ui.theme.*

@Composable
internal fun TopNav(focus: ShellFocus, accountOpen: Boolean, page: TopDestination, accountLabel: String,
    navigate: (TopDestination) -> Unit, account: () -> Unit, modifier: Modifier = Modifier) {
    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var entered by remember(focus) { mutableStateOf(false) }
    LaunchedEffect(focus, windowFocused) {
        if (windowFocused && !entered) {
            inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
            entered = focus.top()
            if (!entered) { withFrameNanos { }; entered = focus.top() }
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
    Box(modifier.fillMaxWidth().height(46.dp)
        .onFocusChanged { if (!it.hasFocus) directional = false }.focusGroup()
        .onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && (it.key == Key.DirectionLeft || it.key == Key.DirectionRight)) {
                focus.pendingEntry = false
                focus.entryRevision++
                directional = true
            }
            if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                val target = hovered
                if (target != null && target != page) {
                    directional = false
                    navigate(target)
                    focus.pendingEntry = true
                } else if (focus.scrollToEntry != null) {
                    focus.scrollToEntry?.invoke()
                } else if (focus.firstContent?.requestFocus() != true && !focus.enterContent()) {
                    focus.pendingEntry = true
                }
                true
            } else false
        }.padding(horizontal = 13.dp)) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
            // Three audio levels form the Echo mark at any TV density.
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(10, 19, 14).forEach { Box(Modifier.size(3.dp, it.dp).background(glass.accent, pillShape)) }
            }
            Spacer(Modifier.width(8.dp))
            Text("EchoMusic", color = glass.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.align(Alignment.Center).height(46.dp).glassSurface(pillShape).padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TopDestination.tabs.forEach { item ->
                val selected = !accountOpen && item == page
                // Each tab owns its restoration scope. A highlighted neighbour must never
                // intercept a request directed to the committed tab from below.
                Box(Modifier.focusRestorer(focus.tabs.getValue(item)).focusGroup()) {
                    GlassAction({ navigate(item) }, Modifier.size(68.dp, 36.dp).semantics { this.selected = selected }
                        .onFocusChanged {
                            if (it.isFocused) hovered = item else if (hovered == item) hovered = null
                        }.focusRequester(focus.tabs.getValue(item)).testTag("top-nav-${item.name}"),
                        selected = selected, material = false) {
                        Text(item.label, color = glass.ink, fontSize = 16.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                        if (selected) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp)
                            .size(12.dp, 2.dp).background(glass.accent, pillShape))
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NavIcon("搜索", R.drawable.ic_nav_search, "search", !accountOpen && page == TopDestination.SEARCH) { navigate(TopDestination.SEARCH) }
            NavIcon(accountLabel, R.drawable.ic_nav_user, "account", accountOpen, account)
            NavIcon("设置", R.drawable.ic_nav_settings, "settings", !accountOpen && page == TopDestination.SETTINGS) { navigate(TopDestination.SETTINGS) }
        }
    }
}

@Composable
private fun NavIcon(label: String, icon: Int, tag: String, selected: Boolean, onClick: () -> Unit) {
    GlassAction(onClick, Modifier.size(34.dp).semantics { this.selected = selected }.testTag("top-nav-$tag"), selected = selected, material = false) {
        Icon(painterResource(icon), label, Modifier.size(18.dp), tint = if (selected) glass.accent else glass.ink)
    }
}
