package com.kutv.music.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester

internal enum class FocusRegion { NAV, CONTENT, MINI }

internal class ShellFocus {
    val tabs = TopDestination.tabs.associateWith { FocusRequester() }
    val content = FocusRequester()
    val mini = FocusRequester()
    var activeTab = TopDestination.HOME
    var region by mutableStateOf(FocusRegion.NAV)
    var hasMini = false
    var current: FocusRequester? = null
    var scrollToEntry: (() -> Unit)? = null
    var firstContent: FocusRequester? = null
    var pendingEntry = false
    var entryRevision = 0L
    var lastContent: FocusRequester? = null
    val attached = mutableSetOf<FocusRequester>()

    fun top(): Boolean {
        pendingEntry = false
        entryRevision++
        return tabs.getValue(activeTab).requestFocus()
    }
    fun enterContent(): Boolean = lastContent?.takeIf(attached::contains)?.requestFocus() == true ||
        firstContent?.requestFocus() == true || content.requestFocus()

    fun record(requester: FocusRequester, area: FocusRegion) {
        current = requester
        region = area
        if (area == FocusRegion.CONTENT) lastContent = requester
    }

    fun forget(requester: FocusRequester) {
        attached.remove(requester)
        if (lastContent === requester) lastContent = null
        if (current === requester) current = null
    }

    fun restore(requester: FocusRequester?) {
        if (requester == null || requester !in attached || !requester.requestFocus()) top()
    }
}

internal val LocalShellFocus = staticCompositionLocalOf<ShellFocus?> { null }
internal val LocalRegion = staticCompositionLocalOf { FocusRegion.CONTENT }

internal fun Modifier.contentEdges(first: Boolean = false, last: Boolean = false, entry: Boolean = first) = composed {
    val shell = LocalShellFocus.current
    val firstAnchor = remember { FocusRequester() }
    if (entry && shell != null) {
        DisposableEffect(shell, firstAnchor) {
            shell.firstContent = firstAnchor
            onDispose { if (shell.firstContent === firstAnchor) shell.firstContent = null }
        }
        LaunchedEffect(firstAnchor) {
            if (shell.pendingEntry) {
                withFrameNanos { }
                if (shell.pendingEntry) {
                    shell.pendingEntry = false
                    firstAnchor.requestFocus()
                }
            }
        }
    }
    this.then(if (entry) Modifier.focusRequester(firstAnchor) else Modifier).focusProperties {
        if (first && shell != null) up = shell.tabs.getValue(shell.activeTab)
        if (last && shell?.hasMini == true) down = shell.mini
    }
}
