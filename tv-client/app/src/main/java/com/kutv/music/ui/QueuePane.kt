package com.kutv.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.core.model.Track
import com.kutv.music.ui.components.TrackRow
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.delay

@Composable
internal fun QueuePane(
    player: PlayerSnapshot,
    listButton: FocusRequester,
    select: (Track) -> Unit,
    shuffle: () -> Unit,
    remove: (Track) -> Unit,
    clearPending: () -> Unit,
) {
    val tracks = player.queue
    val current = player.queueIndex.coerceIn(0, tracks.lastIndex.coerceAtLeast(0))
    val pending = tracks.lastIndex - current
    val state = rememberLazyListState(initialFirstVisibleItemIndex = current)
    // Only opening the queue and explicitly editing it should move focus. A song
    // advancing or a recycled row coming back on screen must not interrupt browsing.
    var enterIndex by remember { mutableStateOf<Int?>(current) }
    var removing by remember { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(tracks, removing) {
        val (id, index) = removing ?: return@LaunchedEffect
        if (tracks.none { it.id == id }) {
            enterIndex = minOf(index, tracks.lastIndex)
        } else {
            delay(3000)
        }
        removing = null
    }
    var confirm by remember(tracks, current) { mutableStateOf(false) }
    LaunchedEffect(confirm) {
        if (confirm) {
            delay(3500)
            confirm = false
        }
    }
    LaunchedEffect(enterIndex) {
        enterIndex?.let { if (it in tracks.indices) state.scrollToItem(it) }
    }
    Column(Modifier.fillMaxSize().background(glass.surfaceQuiet, heroShape).padding(vertical = TvSpace.XS)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TvSpace.MD, vertical = TvSpace.XS),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
        ) {
            Text("播放队列", color = glass.ink, fontSize = TvType.SectionTitle, fontWeight = FontWeight.Bold)
            Text(
                if (tracks.isEmpty()) "0 首" else "${current + 1} / ${tracks.size}",
                color = glass.secondary, fontSize = TvType.Body, style = TvType.TabularStyle,
                modifier = Modifier.weight(1f), maxLines = 1,
            )
            if (pending > 1) {
                GlassAction(
                    onClick = shuffle,
                    modifier = Modifier.heightIn(min = 34.dp).focusProperties { left = listButton },
                ) {
                    Text("打乱", color = glass.ink, fontSize = TvType.Body,
                        modifier = Modifier.padding(horizontal = TvSpace.SM))
                }
            }
            if (pending > 0) {
                GlassAction(
                    onClick = {
                        if (confirm) {
                            confirm = false
                            enterIndex = current
                            clearPending()
                        } else confirm = true
                    },
                    modifier = Modifier.heightIn(min = 34.dp).testTag("queue-clear")
                        .focusProperties { if (pending <= 1) left = listButton }
                        .onFocusChanged { if (!it.isFocused) confirm = false },
                    extraOverlayColor = if (confirm) glass.dangerSoft else glass.surfaceQuiet,
                ) {
                    Text(if (confirm) "确认清空" else "清空待播",
                        color = if (confirm) glass.danger else glass.ink,
                        fontSize = TvType.Body, modifier = Modifier.padding(horizontal = TvSpace.SM))
                }
            }
        }
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().fadingListEdges(),
            contentPadding = PaddingValues(TvSpace.SM),
            verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
        ) {
            itemsIndexed(tracks, key = { i, t -> "${t.id}-$i" }, contentType = { _, _ -> "queue_track" }) { index, track ->
                val rowFocus = remember { FocusRequester() }
                val removeFocus = remember { FocusRequester() }
                val active = index == current
                if (enterIndex == index) LaunchedEffect(track.id, index) {
                    withFrameNanos { }
                    if (enterIndex == index && rowFocus.requestFocus()) enterIndex = null
                }
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
                ) {
                    Box(Modifier.weight(1f)) {
                        TrackRow(
                            index = index, track = track, onClick = { select(track) },
                            modifier = Modifier.focusRequester(rowFocus).focusProperties {
                                left = listButton
                                if (!active) right = removeFocus
                            },
                            inlineActions = false, isCurrent = active, isPlaying = active && player.isPlaying,
                        )
                    }
                    if (!active) {
                        GlassAction(
                            onClick = {
                                // Move off the disappearing action before applying the async edit.
                                rowFocus.requestFocus()
                                removing = track.id to index
                                remove(track)
                            },
                            modifier = Modifier.heightIn(min = 38.dp).focusRequester(removeFocus)
                                .focusProperties { left = rowFocus }.testTag("remove-${track.id}"),
                        ) {
                            Text("移出", color = glass.secondary, fontSize = TvType.Body,
                                modifier = Modifier.padding(horizontal = TvSpace.SM))
                        }
                    }
                }
            }
        }
    }
}
