package com.kutv.music.ui

import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.tv.material3.Text
import com.kutv.music.core.model.*
import com.kutv.music.data.MusicRepository
import com.kutv.music.data.TvContentRepository
import com.kutv.music.ui.components.TrackRow
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.delay

@Composable
internal fun RepositorySearchScreen(repository: MusicRepository, content: TvContentRepository, onPlay: (Track, List<Track>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var term by remember { mutableStateOf(query) }
    var category by rememberSaveable { mutableStateOf(SearchCategory.SONG) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    val focus = LocalShellFocus.current
    var editing by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val ime = LocalSoftwareKeyboardController.current
    var digits by rememberSaveable { mutableStateOf(false) }
    val hot by produceState(emptyList<String>(), content) { value = content.hotSearch().getOrDefault(emptyList()).take(3) }
    LaunchedEffect(query) { delay(300); term = query.trim() }
    LaunchedEffect(collection) { if (collection == null) first.requestFocus() }
    LaunchedEffect(editing) { if (editing) { field.requestFocus(); ime?.show() } }
    fun finishEdit() { ime?.hide(); editing = false; first.requestFocus() }
    BackHandler(enabled = editing || collection != null) {
        if (editing) finishEdit() else collection = null
    }
    if (collection != null) {
        CollectionDetail(content, if (category == SearchCategory.ALBUM) ContentKind.ALBUM else ContentKind.PLAYLIST,
            collection!!, title, onPlay)
        return
    }
    Row(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        if (editing || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val char = event.nativeKeyEvent.unicodeChar
        when {
            event.key == Key.Backspace -> { query = query.dropLast(1); true }
            char >= 32 && !event.nativeKeyEvent.isCtrlPressed -> { query += String(Character.toChars(char)); true }
            else -> false
        }
    }, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(.83f).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("搜索", color = glass.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            if (editing) BasicTextField(query, { query = it }, Modifier.fillMaxWidth().height(35.dp).focusRequester(field)
                .glassSurface().padding(horizontal = 12.dp, vertical = 5.dp), singleLine = true,
                textStyle = TextStyle(color = glass.ink, fontSize = 17.sp), cursorBrush = SolidColor(glass.ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { finishEdit() }))
            else GlassAction({ editing = true }, Modifier.fillMaxWidth().height(35.dp).contentEdges(first = true, entry = false)) {
                Text(query.ifBlank { "输入歌名、歌手或拼音" }, color = if (query.isBlank()) glass.secondary else glass.ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val keys = if (digits) "1234567890" else "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            keys.chunked(7).forEachIndexed { row, letters ->
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    letters.forEachIndexed { column, ch ->
                        GlassAction({ query += ch.lowercaseChar() }, Modifier.weight(1f).height(31.dp)
                            .then(if (row == 0 && column == 0) Modifier.focusRequester(first) else Modifier)
                            .contentEdges(first = row == 0, entry = row == 0 && column == 0).testTag("key-$ch")) {
                            Text(ch.toString(), color = glass.ink, fontSize = 16.sp)
                        }
                    }
                    repeat(7 - letters.length) { Spacer(Modifier.weight(1f)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf((if (digits) "ABC" else "123") to { digits = !digits }, "空格" to { query += " " },
                    "退格" to { query = query.dropLast(1) }, "清空" to { query = "" }).forEach { (label, act) ->
                    GlassAction(act, Modifier.weight(1f).height(30.dp)) { Text(label, color = glass.ink, fontSize = 13.sp) }
                }
            }
            if (hot.isNotEmpty()) {
                Text("大家在搜", color = glass.secondary, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    hot.forEach { word -> GlassAction({ query = word }, Modifier.weight(1f).height(31.dp).contentEdges(last = true)) {
                        Text(word, Modifier.padding(horizontal = 5.dp), color = glass.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                    } }
                }
            }
        }
        Column(Modifier.weight(1.25f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(SearchCategory.SONG to "歌曲", SearchCategory.ALBUM to "专辑", SearchCategory.PLAYLIST to "歌单").forEach { (type, label) ->
                    val active = type == category
                    GlassAction({ category = type }, Modifier.size(70.dp, 36.dp).contentEdges(first = true, entry = false)
                        .semantics { selected = active }, selected = active) {
                        if (active) Box(Modifier.matchParentSize().background(glass.accent.copy(alpha = .18f), pillShape))
                        Text(label, color = glass.ink, fontSize = 16.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                        if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp)
                            .size(19.dp, 2.dp).background(glass.accent, pillShape))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            if (term.isEmpty() || term != query.trim()) Text(if (query.isBlank()) "输入关键词或选择热搜" else "正在搜索…",
                Modifier.padding(12.dp), color = glass.secondary)
            else key(term, category) {
                if (category == SearchCategory.SONG) RepositoryContent(load = { repository.search(term) }) { songs ->
                    if (songs.isEmpty()) Text("没有找到匹配歌曲", color = glass.secondary)
                    LazyColumn(Modifier.fillMaxSize().fadingListEdges(), contentPadding = browsePadding(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        itemsIndexed(songs.distinctBy(Track::id), key = { _, t -> t.id }) { i, t ->
                            TrackRow(i, t, { onPlay(t, songs) }, Modifier.contentEdges(last = i == songs.lastIndex))
                        }
                    }
                } else PagedContent(load = { content.search(term, category, it) }, id = ContentCard::id) { cards, footer ->
                    CollectionGrid(cards, { c -> collection = c.detailId ?: c.id; title = c.title; focus?.pendingEntry = true }, footer)
                }
            }
        }
    }
}
