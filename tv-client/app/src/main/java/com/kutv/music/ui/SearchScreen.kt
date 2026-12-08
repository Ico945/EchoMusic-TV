package com.kutv.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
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

@Composable
internal fun RepositorySearchScreen(
    repository: MusicRepository,
    content: TvContentRepository,
    onPlay: (Track, List<Track>, TrackPageContinuation?) -> Unit,
    onPlayAll: (List<Track>, TrackPageContinuation?) -> Unit = { _, _ -> },
) {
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
    val hot by produceState(emptyList<String>(), content) {
        value = content.hotSearch().getOrDefault(emptyList()).take(3)
    }

    LaunchedEffect(query) {
        delay(300)
        term = query.trim()
    }
    LaunchedEffect(collection) { if (collection == null) first.requestFocus() }
    LaunchedEffect(editing) {
        if (editing) {
            field.requestFocus()
            ime?.show()
        }
    }

    fun finishEdit() {
        ime?.hide()
        editing = false
        first.requestFocus()
    }

    BackHandler(enabled = editing || collection != null) {
        if (editing) finishEdit() else collection = null
    }

    if (collection != null) {
        CollectionDetail(
            repo = content,
            kind = if (category == SearchCategory.ALBUM) ContentKind.ALBUM else ContentKind.PLAYLIST,
            id = collection!!,
            title = title,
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
            Modifier.weight(0.84f).padding(horizontal = TvSpace.XS),
            verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
        ) {
            Text(
                text = "搜索",
                color = glass.ink,
                fontSize = TvType.PageTitle,
                lineHeight = TvType.PageTitleLine,
                fontWeight = FontWeight.Bold,
            )

            // 仅最顶部输入栏绑定 first = true，键盘第 1 行按上先回到输入栏再回 TopNav
            if (editing) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .focusRequester(field)
                        .quietSurface(RoundedCornerShape(TvRadius.MD), selected = true)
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
                        .height(40.dp)
                        .contentEdges(first = true, entry = false),
                    size = FocusSize.ROW,
                    surfaceStyle = SurfaceStyle.RAISED,
                    shapeOverride = RoundedCornerShape(TvRadius.MD),
                ) {
                    Box(
                        Modifier.fillMaxSize().padding(horizontal = TvSpace.SM),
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

            // 7 列网格键盘：静默无白框，保持首焦在 key-A
            val keys = if (digits) "1234567890" else "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            keys.chunked(7).forEachIndexed { row, letters ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    letters.forEachIndexed { column, ch ->
                        GlassAction(
                            onClick = { query += ch.lowercaseChar() },
                            modifier = Modifier
                                .weight(1f)
                                .height(35.dp)
                                .then(if (row == 0 && column == 0) Modifier.focusRequester(first) else Modifier)
                                .contentEdges(first = false, entry = row == 0 && column == 0)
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

            // 功能键行（无热搜时承接 last = true 直达 MiniPlayer）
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
                            .height(34.dp)
                            .then(if (hot.isEmpty()) Modifier.contentEdges(last = true) else Modifier),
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

            if (hot.isNotEmpty()) {
                Spacer(Modifier.height(TvSpace.XXS))
                Text(
                    text = "大家在搜",
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    fontWeight = FontWeight.Medium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    hot.forEach { word ->
                        GlassAction(
                            onClick = { query = word },
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .contentEdges(last = true),
                            size = FocusSize.ROW,
                            surfaceStyle = SurfaceStyle.QUIET,
                            shapeOverride = pillShape,
                        ) {
                            Text(
                                text = word,
                                modifier = Modifier.padding(horizontal = TvSpace.XS),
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

        // 右侧结果与分类区
        Column(Modifier.weight(1.22f).fillMaxHeight()) {
            Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.XS)) {
                val categories = listOf(
                    SearchCategory.SONG to "歌曲",
                    SearchCategory.ALBUM to "专辑",
                    SearchCategory.PLAYLIST to "歌单",
                )
                categories.forEach { (type, label) ->
                    val active = type == category
                    GlassAction(
                        onClick = { category = type },
                        modifier = Modifier
                            .widthIn(min = 78.dp)
                            .height(38.dp)
                            .contentEdges(first = true, entry = false)
                            .semantics { selected = active },
                        selected = active,
                        surfaceStyle = if (active) SurfaceStyle.RAISED else SurfaceStyle.QUIET,
                    ) {
                        if (active) Box(Modifier.matchParentSize().background(glass.accentSoft, pillShape))
                        Text(
                            text = label,
                            color = if (active) glass.ink else glass.secondary,
                            fontSize = TvType.Title,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        if (active) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 3.dp)
                                    .size(width = 16.dp, height = 2.5.dp)
                                    .background(glass.accent, pillShape)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(TvSpace.SM))
            if (term.isEmpty() || term != query.trim()) {
                TvStatePanel(
                    iconRes = R.drawable.ic_nav_search,
                    title = if (query.isBlank()) "探索音乐" else "正在搜索…",
                    message = if (query.isBlank()) "使用左侧键盘输入关键词，或点选下方热门搜索" else "正在查找与“${query.trim()}”相关的结果",
                )
            } else key(term, category) {
                if (category == SearchCategory.SONG) {
                    RepositoryContent(
                        load = { repository.search(term) },
                        loading = { TrackListSkeleton(rows = 5) },
                    ) { songs ->
                        if (songs.isEmpty()) {
                            TvStatePanel(
                                iconRes = R.drawable.ic_nav_search,
                                title = "没有找到匹配歌曲",
                                message = "试试换个歌名、歌手或拼音首字母",
                            )
                        } else {
                            LazyColumn(
                                Modifier.fillMaxSize().fadingListEdges(),
                                contentPadding = browsePadding(),
                                verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
                            ) {
                                itemsIndexed(songs.distinctBy(Track::id), key = { _, t -> t.id }) { i, t ->
                                    TrackRow(
                                        index = i,
                                        track = t,
                                        onClick = { onPlay(t, songs, null) },
                                        modifier = Modifier.contentEdges(last = i == songs.lastIndex),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val emptyText = if (category == SearchCategory.ALBUM) "未找到相关专辑" else "未找到相关歌单"
                    PagedContent(load = { content.search(term, category, it) }, id = ContentCard::id) { cards, footer ->
                        CollectionGrid(
                            cards = cards,
                            open = { c ->
                                collection = c.detailId ?: c.id
                                title = c.title
                                focus?.pendingEntry = true
                            },
                            footer = footer,
                            emptyMessage = emptyText,
                        )
                    }
                }
            }
        }
    }
}
