package com.kutv.music.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester

internal enum class FocusRegion { NAV, CONTENT, MINI }

internal class ShellFocus {
    val tabs = TopDestination.tabs.associateWith { FocusRequester() }
    val search = FocusRequester()
    val settings = FocusRequester()
    var page = TopDestination.HOME
    val upTarget: FocusRequester
        get() = when (page) {
            TopDestination.SEARCH -> search
            TopDestination.SETTINGS -> settings
            else -> tabs.getValue(activeTab)
        }
    val content = FocusRequester()
    val mini = FocusRequester()
    var activeTab = TopDestination.HOME
    var region by mutableStateOf(FocusRegion.NAV)
    var hasMini = false
    var current: FocusRequester? = null
        private set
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

    private fun resumeContent(): Boolean = lastContent?.takeIf(attached::contains)?.requestFocus() == true

    fun enterContent(): Boolean = resumeContent() || firstContent?.requestFocus() == true || content.requestFocus()

    fun enterFromNav() {
        if (resumeContent()) return
        val start = scrollToEntry
        if (start != null) start()
        else if (firstContent?.requestFocus() != true && !content.requestFocus()) pendingEntry = true
    }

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

@Composable
internal fun Modifier.contentEdges(
    first: Boolean = false,
    last: Boolean = false,
    entry: Boolean = first,
): Modifier {
    if (!first && !last && !entry) return this
    val shell = LocalShellFocus.current ?: return this
    val entryModifier = if (entry) {
        val firstAnchor = remember { FocusRequester() }
        DisposableEffect(shell, firstAnchor) {
            shell.firstContent = firstAnchor
            onDispose { if (shell.firstContent === firstAnchor) shell.firstContent = null }
        }
        LaunchedEffect(firstAnchor) {
            if (shell.pendingEntry) {
                withFrameNanos { }
                if (shell.pendingEntry) {
                    if (firstAnchor.requestFocus()) shell.pendingEntry = false
                }
            }
        }
        this.focusRequester(firstAnchor)
    } else {
        this
    }
    return if (first || last) {
        entryModifier.focusProperties {
            if (first) up = shell.upTarget
            if (last && shell.hasMini) down = shell.mini
        }
    } else {
        entryModifier
    }
}
