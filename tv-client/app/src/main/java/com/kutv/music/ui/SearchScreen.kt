package com.kutv.music.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.*
import com.kutv.music.data.MusicRepository
import com.kutv.music.data.TvContentRepository
import com.kutv.music.ui.components.TrackListSkeleton
import com.kutv.music.ui.components.TrackRow
import com.kutv.music.ui.components.TvStatePanel
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.delay
import org.json.JSONArray

private val letterKeyboardRows = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".chunked(7)
private val digitKeyboardRows = "1234567890".chunked(7)
private val searchCategories = listOf(
    SearchCategory.SONG to "歌曲",
    SearchCategory.ARTIST to "歌手",
    SearchCategory.ALBUM to "专辑",
    SearchCategory.PLAYLIST to "歌单",
)

@Composable
internal fun RepositorySearchScreen(
    repository: MusicRepository,
    content: TvContentRepository,
    onPlay: (Track, List<Track>, TrackPageContinuation?) -> Unit,
    onPlayAll: (List<Track>, TrackPageContinuation?) -> Unit = { _, _ -> },
    boundTrack: (String) -> Track? = { null },
    browseRevision: Long = 0,
) {
    val context = LocalContext.current
    val historyPrefs = remember { context.getSharedPreferences("search-history", Context.MODE_PRIVATE) }
    var searchHistory by remember { mutableStateOf(loadSearchHistory(historyPrefs)) }
    fun recordHistory(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        val updated = (listOf(clean) + searchHistory.filterNot { it == clean }).take(8)
        searchHistory = updated
        saveSearchHistory(historyPrefs, updated)
    }

    var query by rememberSaveable { mutableStateOf("") }
    var term by remember { mutableStateOf(query) }
    var category by rememberSaveable { mutableStateOf(SearchCategory.SONG) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    var collectionArtwork by rememberSaveable { mutableStateOf("") }
    var originCardId by rememberSaveable { mutableStateOf("") }
    var returningFromCollection by rememberSaveable { mutableStateOf(false) }
    // Retain loaded pages and scroll position while a result's detail page is open.
    val gridState = key(term, category) { rememberLazyGridState() }
    var results by remember(term, category) { mutableStateOf<CachedGridSection?>(null) }
    val focus = LocalShellFocus.current
    var editing by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val activeTab = remember { FocusRequester() }
    val keysByIndex = remember { List(26) { FocusRequester() } }
    var lastKey by remember { mutableIntStateOf(0) }
    val ime = LocalSoftwareKeyboardController.current
    var digits by rememberSaveable { mutableStateOf(false) }
    val hot by produceState(emptyList<String>(), content, browseRevision) {
        content.hotSearch().onSuccess { words ->
            if (words.isNotEmpty()) value = words.take(3)
        }
    }

    fun searchFor(keyword: String) {
        // Give focus a stable home before the selected suggestion disappears.
        activeTab.requestFocus()
        query = keyword
        term = keyword.trim()
    }

    LaunchedEffect(query) {
        delay(300)
        term = query.trim()
    }
    LaunchedEffect(collection) {
        if (collection == null && !returningFromCollection) {
            first.requestFocus()
        }
    }
    LaunchedEffect(editing) {
        if (editing) {
            field.requestFocus()
            ime?.show()
        }
    }

    fun finishEdit() {
        ime?.hide()
        editing = false
        recordHistory(query)
        first.requestFocus()
    }

    BackHandler(enabled = editing || collection != null) {
        if (editing) {
            finishEdit()
        } else {
            returningFromCollection = originCardId.isNotBlank()
            collection = null
        }
    }

    if (collection != null) {
        CollectionDetail(
            repo = content,
            kind = when (category) {
                SearchCategory.ARTIST -> ContentKind.ARTIST
                SearchCategory.ALBUM -> ContentKind.ALBUM
                else -> ContentKind.PLAYLIST
            },
            id = collection!!,
            title = title,
            artworkUrl = collectionArtwork,
            onPlayAll = onPlayAll,
            play = onPlay,
        )
        return
    }

    Row(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (editing || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val char = event.nativeKeyEvent.unicodeChar
                when {
                    event.key == Key.Backspace -> {
                        query = query.dropLast(1)
                        true
                    }
                    char >= 32 && !event.nativeKeyEvent.isCtrlPressed -> {
                        query += String(Character.toChars(char))
                        true
                    }
                    else -> false
                }
            },
        horizontalArrangement = Arrangement.spacedBy(TvSpace.XL),
    ) {
        // 左侧遥控器极简键盘区
        Column(
            Modifier.weight(0.84f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = TvSpace.SM, vertical = TvSpace.XS),
            verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("搜索", color = glass.ink, fontSize = TvType.PageTitle,
                    lineHeight = TvType.PageTitleLine, fontWeight = FontWeight.Bold)
                Text(if (query.isBlank()) "首列按左键切换分类" else "首列按左键前往结果",
                    color = glass.secondary, fontSize = TvType.Body, maxLines = 1)
            }

            // 仅最顶部输入栏绑定 first = true，键盘第 1 行按上先回到输入栏再回 TopNav
            if (editing) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .focusRequester(field)
                        .quietSurface(glassShape, selected = true)
                        .padding(horizontal = TvSpace.SM, vertical = 9.dp),
                    singleLine = true,
                    textStyle = TextStyle(color = glass.ink, fontSize = TvType.Title),
                    cursorBrush = SolidColor(glass.ink),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { finishEdit() }),
                )
            } else {
                GlassAction(
                    onClick = { editing = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .contentEdges(first = true, entry = false),
                    size = FocusSize.ROW,
                    surfaceStyle = SurfaceStyle.RAISED,
                    shapeOverride = glassShape,
                ) {
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = TvSpace.SM, vertical = 9.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = query.ifBlank { "输入歌名、歌手或拼音" },
                            color = if (query.isBlank()) glass.secondary else glass.ink,
                            fontSize = if (query.isBlank()) 15.sp else TvType.Title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 7 列网格键盘：固定 4 行高度避免切换 ABC/123 时下方区域跳动，首焦保持在 key-A
            val rows = if (digits) digitKeyboardRows else letterKeyboardRows
            for (row in 0 until 4) {
                val letters = rows.getOrNull(row).orEmpty()
                if (letters.isEmpty()) {
                    Spacer(Modifier.heightIn(min = 35.dp))
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        letters.forEachIndexed { column, ch ->
                            val index = row * 7 + column
                            GlassAction(
                                onClick = { query += ch.lowercaseChar() },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 35.dp)
                                    .then(if (row == 0 && column == 0) Modifier.focusRequester(first) else Modifier)
                                    .contentEdges(first = false, entry = row == 0 && column == 0)
                                    .focusRequester(keysByIndex[index])
                                    .onFocusChanged { if (it.isFocused) lastKey = index }
                                    .focusProperties {
                                        if (column == 0) left = activeTab
                                    }
                                    .testTag("key-$ch"),
                                size = FocusSize.ROW,
                                surfaceStyle = SurfaceStyle.QUIET,
                                shapeOverride = RoundedCornerShape(TvRadius.SM),
                            ) {
                                Text(
                                    text = ch.toString(),
                                    color = glass.ink,
                                    fontSize = TvType.Title,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        repeat(7 - letters.length) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            // 无历史记录时，功能键行下接播放条。
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val actions = listOf(
                    (if (digits) "ABC" else "123") to { digits = !digits },
                    "空格" to { query += " " },
                    "退格" to { query = query.dropLast(1) },
                    "清空" to { query = "" },
                )
                actions.forEach { (label, act) ->
                    GlassAction(
                        onClick = act,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 34.dp)
                            .then(if (searchHistory.isEmpty()) Modifier.contentEdges(last = true) else Modifier),
                        size = FocusSize.ROW,
                        surfaceStyle = SurfaceStyle.RAISED,
                        shapeOverride = RoundedCornerShape(TvRadius.SM),
                    ) {
                        Text(
                            text = label,
                            color = glass.ink,
                            fontSize = TvType.Body,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            if (searchHistory.isNotEmpty()) {
                Spacer(Modifier.height(TvSpace.XXS))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "最近搜索",
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        fontWeight = FontWeight.Medium,
                    )
                    GlassAction(
                        onClick = {
                            first.requestFocus()
                            searchHistory = emptyList()
                            saveSearchHistory(historyPrefs, emptyList())
                        },
                        modifier = Modifier.heightIn(min = 26.dp),
                        surfaceStyle = SurfaceStyle.NONE,
                        shapeOverride = pillShape,
                    ) {
                        Text(
                            text = "清空",
                            color = glass.tertiary,
                            fontSize = TvType.Body,
                            modifier = Modifier.padding(horizontal = TvSpace.XS),
                        )
                    }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(searchHistory, key = { it }, contentType = { "history_chip" }) { item ->
                        GlassAction(
                            onClick = { searchFor(item) },
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .contentEdges(last = true),
                            size = FocusSize.ROW,
                            surfaceStyle = SurfaceStyle.QUIET,
                            shapeOverride = pillShape,
                        ) {
                            Text(
                                text = item,
                                modifier = Modifier.padding(horizontal = TvSpace.SM),
                                color = glass.ink,
                                fontSize = TvType.Body,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

        }

        // A left exit returns to the letter that was used, including after changing keysets.
        Column(Modifier.weight(1.22f).fillMaxHeight().padding(top = TvSpace.XS)
            .focusProperties {
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Left) {
                        keysByIndex[if (digits && lastKey >= 10) 0 else lastKey].requestFocus()
                    }
                }
            }.focusGroup()) {
            Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.XS)) {
                searchCategories.forEach { (type, label) ->
                    val active = type == category
                    GlassAction(
                        onClick = { category = type },
                        modifier = Modifier
                            .widthIn(min = 78.dp)
                            .heightIn(min = 38.dp)
                            .contentEdges(first = true, entry = false)
                            .then(if (active) Modifier.focusRequester(activeTab) else Modifier)
                            .semantics { selected = active },
                        selected = active,
                        surfaceStyle = if (active) SurfaceStyle.RAISED else SurfaceStyle.QUIET,
                        extraOverlayColor = if (active) glass.accentSoft else Color.Unspecified,
                        bottomIndicatorColor = if (active) glass.accent else Color.Unspecified,
                        bottomIndicatorWidth = 16.dp,
                    ) {
                        Text(
                            text = label,
                            color = if (active) glass.ink else glass.secondary,
                            fontSize = TvType.Title,
                            lineHeight = TvType.TitleLine,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(TvSpace.SM))
            if (query.isBlank() && hot.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = TvSpace.XXS, vertical = TvSpace.SM),
                    verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
                ) {
                    Text("大家在搜", color = glass.ink, fontSize = TvType.SectionTitle,
                        fontWeight = FontWeight.Bold)
                    hot.forEachIndexed { index, word ->
                        GlassAction(
                            onClick = { searchFor(word) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)
                                .contentEdges(last = index == hot.lastIndex),
                            size = FocusSize.ROW,
                            surfaceStyle = SurfaceStyle.QUIET,
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = TvSpace.LG),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(TvSpace.MD)) {
                                Text("0${index + 1}", fontSize = TvType.Title, style = TvType.TabularStyle,
                                    color = if (index == 0) glass.accent else glass.secondary)
                                Text(word, color = glass.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } else if (term.isEmpty() || term != query.trim()) {
                TvStatePanel(
                    iconRes = R.drawable.ic_nav_search,
                    title = if (query.isBlank()) "探索音乐" else "正在搜索…",
                    message = if (query.isBlank()) "输入歌名、歌手或拼音首字母" else "正在查找与“${query.trim()}”相关的结果",
                )
            } else key(term, category) {
                if (category == SearchCategory.SONG) {
                    val loadSongPage: suspend (String?) -> Result<PagedResult<Track>> = { cursor ->
                        content.search(term, SearchCategory.SONG, cursor).map { cardPage ->
                            val pageTracks = cardPage.items.mapNotNull { card -> boundTrack(card.id) }
                            PagedResult(
                                items = pageTracks,
                                nextCursor = cardPage.nextCursor,
                                total = cardPage.total,
                                librarySync = cardPage.librarySync,
                            )
                        }
                    }
                    PagedContentWithCursor(
                        load = loadSongPage,
                        id = Track::id,
                    ) { songs, nextCursor, footer ->
                        if (songs.isEmpty() && footer == null) {
                            TvStatePanel(
                                iconRes = R.drawable.ic_nav_search,
                                title = "没有找到匹配歌曲",
                                message = "试试换个歌名、歌手或拼音首字母",
                            )
                        } else if (songs.isEmpty() && footer != null) {
                            Box(Modifier.fillMaxSize()) { footer() }
                        } else {
                            val continuation = nextCursor?.let { TrackPageContinuation(it, loadSongPage) }
                            val distinctSongs = remember(songs) { songs.distinctBy(Track::id) }
                            LazyColumn(
                                Modifier.fillMaxSize().fadingListEdges(),
                                contentPadding = browsePadding(),
                                verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
                            ) {
                                itemsIndexed(distinctSongs, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, t ->
                                    TrackRow(
                                        index = i,
                                        track = t,
                                        onClick = {
                                            recordHistory(term)
                                            onPlay(t, songs, continuation)
                                        },
                                        modifier = Modifier.contentEdges(last = i == distinctSongs.lastIndex && footer == null),
                                    )
                                }
                                if (footer != null) item(contentType = "footer") { footer() }
                            }
                        }
                    }
                } else {
                    val emptyText = when (category) {
                        SearchCategory.ARTIST -> "未找到相关歌手"
                        SearchCategory.ALBUM -> "未找到相关专辑"
                        else -> "未找到相关歌单"
                    }
                    PagedContentWithCursor(
                        load = { content.search(term, category, it) },
                        id = ContentCard::id,
                        initialItems = results?.cards.orEmpty(),
                        initialCursor = results?.cursor,
                        initialMore = results?.more ?: true,
                        onStateChanged = { cards, cursor, more ->
                            results = CachedGridSection(cards, cursor, more)
                        },
                    ) { cards, _, footer ->
                        CollectionGrid(
                            cards = cards,
                            gridState = gridState,
                            open = { c ->
                                recordHistory(term)
                                originCardId = c.id
                                returningFromCollection = false
                                collection = c.detailId ?: c.id
                                title = c.title
                                collectionArtwork = c.artworkUrl
                                focus?.pendingEntry = true
                            },
                            footer = footer,
                            emptyMessage = emptyText,
                            restoreCardId = originCardId.takeIf { returningFromCollection && it.isNotBlank() },
                            onRestoreConsumed = { returningFromCollection = false },
                        )
                    }
                }
            }
        }
    }
}

private fun loadSearchHistory(prefs: android.content.SharedPreferences): List<String> {
    val raw = prefs.getString("recent_queries", null) ?: return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                array.optString(i).trim().takeIf(String::isNotEmpty)?.let(::add)
            }
        }
    }.getOrDefault(emptyList())
}

private fun saveSearchHistory(prefs: android.content.SharedPreferences, items: List<String>) {
    val array = JSONArray()
    items.forEach { array.put(it) }
    prefs.edit().putString("recent_queries", array.toString()).apply()
}
