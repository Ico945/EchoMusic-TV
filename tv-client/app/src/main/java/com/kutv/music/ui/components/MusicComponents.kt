package com.kutv.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.Capability
import com.kutv.music.core.model.Track
import com.kutv.music.ui.ActionIcon
import com.kutv.music.ui.AsyncArtwork
import com.kutv.music.ui.LocalSongActions
import com.kutv.music.ui.clockTime
import com.kutv.music.ui.displayTitle
import com.kutv.music.ui.favoriteKey
import com.kutv.music.ui.theme.*

@Composable
fun PageHeading(
    eyebrow: String,
    title: String,
    subtitle: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XXS)) {
        Text(
            text = title,
            color = glass.ink,
            fontSize = TvType.PageTitle,
            lineHeight = TvType.PageTitleLine,
            fontWeight = FontWeight.Bold,
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = glass.secondary,
                fontSize = TvType.Body,
                lineHeight = TvType.BodyLine,
            )
        }
    }
}

@Composable
fun HeroMusicCard(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    eyebrow: String = "为你精选",
) {
    GlassAction(
        onClick = onClick,
        modifier = modifier.height(152.dp).testTag("hero-${track.id}"),
        size = FocusSize.CARD,
        surfaceStyle = SurfaceStyle.RAISED,
        shapeOverride = heroShape,
    ) {
        Row(
            Modifier.fillMaxSize().padding(TvSpace.MD),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(120.dp)
                    .clip(glassShape)
                    .background(glass.surfaceQuiet)
            ) {
                AsyncArtwork(track.artworkUri, Modifier.fillMaxSize())
            }
            Column(
                Modifier.padding(horizontal = TvSpace.LG),
                verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
            ) {
                Text(
                    text = track.displayTitle(),
                    color = glass.ink,
                    fontSize = TvType.HeroTitle,
                    lineHeight = TvType.HeroTitleLine,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artists.joinToString(" · "),
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 全站统一的 1:1 比例画廊风媒体卡片（歌单 / 专辑 / 单曲 / 电台 / 歌手）。
 * 静默状态去框降噪，聚焦时整卡平滑抬升并浮现清晰焦点光环。
 */
@Composable
fun MediaPosterCard(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    circularArtwork: Boolean = false,
    badge: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val artworkShape = if (circularArtwork) CircleShape else glassShape
    var cardFocused by remember { mutableStateOf(false) }
    val hasSubtitle = !subtitle.isNullOrBlank()
    GlassAction(
        onClick = onClick,
        modifier = modifier.onFocusChanged { cardFocused = it.hasFocus },
        size = FocusSize.CARD,
        surfaceStyle = SurfaceStyle.NONE,
        onLongClick = onLongClick,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = TvSpace.XS),
            horizontalAlignment = if (circularArtwork) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .border(1.dp, glass.hairline, artworkShape)
                    .clip(artworkShape)
                    .background(glass.surfaceRaised)
            ) {
                if (circularArtwork && imageUrl.isNullOrBlank() && title.isNotBlank()) {
                    val name = title.trim()
                    Text(
                        text = name.substring(0, name.offsetByCodePoints(0, 1)).uppercase(),
                        modifier = Modifier.align(Alignment.Center),
                        color = glass.accent,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                } else {
                    AsyncArtwork(imageUrl, Modifier.fillMaxSize())
                }
                badge?.let { PreviewBadge(Modifier.padding(TvSpace.XS), it) }
            }
            Spacer(Modifier.height(TvSpace.XS))
            Text(
                text = title,
                color = glass.ink,
                fontSize = TvType.Title,
                lineHeight = TvType.TitleLine,
                textAlign = if (circularArtwork) TextAlign.Center else TextAlign.Start,
                fontWeight = FontWeight.SemiBold,
                minLines = if (hasSubtitle) 1 else 2,
                maxLines = if (hasSubtitle) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = TvSpace.XXS)
                    .then(
                        if (hasSubtitle && cardFocused) Modifier.basicMarquee(iterations = 2)
                        else Modifier
                    ),
            )
            if (hasSubtitle) {
                Text(
                    text = subtitle.orEmpty(),
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = TvSpace.XXS),
                )
            }
        }
    }
}

@Composable
fun MusicArtworkCard(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    MediaPosterCard(
        title = track.displayTitle(),
        subtitle = track.artists.joinToString(" · "),
        imageUrl = track.artworkUri,
        onClick = onClick,
        modifier = modifier.width(148.dp),
        badge = badge,
    )
}

@Composable
fun TrackRow(
    index: Int,
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    inlineActions: Boolean = true,
    isCurrent: Boolean? = null,
    isPlaying: Boolean? = null,
) {
    val highlight = if (isCurrent == null || isPlaying == null) LocalPlaybackHighlight.current else null
    val current = isCurrent ?: (highlight?.matches(track) == true)
    val playing = isPlaying ?: (current && highlight?.isPlaying == true)
    val actions = if (inlineActions) LocalSongActions.current else null
    val artistsText = remember(track.artists) { track.artists.joinToString(" · ") }
    val durationText = remember(track.durationMs) {
        if (track.durationMs > 0) clockTime(track.durationMs) else "—"
    }
    val main = remember(track.id) { FocusRequester() }
    val first = remember(track.id) { FocusRequester() }
    val manager = LocalFocusManager.current
    val rowFocus = remember(track.id) { mutableStateOf(false) }
    var active by rowFocus
    var menuVisible by remember(track.id) { mutableStateOf(false) }

    if (menuVisible && actions != null) {
        val liked = track.favoriteKey() in actions.favorites
        TvQuickActionDialog(
            title = track.displayTitle(),
            subtitle = artistsText,
            items = buildList {
                add(TvQuickMenuItem("立即播放", emphasized = true) { onClick() })
                add(TvQuickMenuItem("下一首播放") { actions.enqueue(track) })
                add(TvQuickMenuItem(if (liked) "取消收藏" else "加入红心收藏") { actions.favorite(track) })
                val mv = track.mvId
                if (!mv.isNullOrBlank()) {
                    add(TvQuickMenuItem("观看 MV") { actions.mv(track) })
                }
            },
            onDismiss = { menuVisible = false },
        )
    }

    // The action strip overlays its own reserved space before the duration. It can
    // appear, disappear or gain an MV button without remeasuring the main target.
    val durationWidth = with(LocalDensity.current) { 50.sp.toDp() }
    val actionsWidth = 38.dp * 3 + TvSpace.XS * 2
    Box(
        Modifier.fillMaxWidth().onFocusChanged { active = it.hasFocus }.focusGroup(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        GlassAction(
            onClick = onClick,
            modifier = modifier
                .fillMaxWidth()
                .focusRequester(main)
                .focusProperties { if (active && actions != null) right = first }
                .testTag("track-${track.id}"),
            size = FocusSize.TRACK,
            surfaceStyle = if (active) SurfaceStyle.QUIET else SurfaceStyle.NONE,
            extraOverlayColor = if (current) glass.accentSoft else Color.Unspecified,
            onLongClick = if (actions != null) ({ menuVisible = true }) else null,
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = TvSpace.MD, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                    if (current) {
                        EqualizerBars(active = playing, color = glass.accent)
                    } else {
                        Text(
                            text = (index + 1).toString().padStart(2, '0'),
                            color = glass.tertiary,
                            fontSize = TvType.NumericMeta,
                            lineHeight = TvType.NumericMetaLine,
                            style = TvType.TabularStyle,
                        )
                    }
                }
                Spacer(Modifier.width(TvSpace.SM))
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(smallShape)
                        .background(glass.surfaceRaised)
                ) {
                    AsyncArtwork(track.artworkUri, Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(TvSpace.SM))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TrackTitle(remember(track.title, track.artists) { track.displayTitle() }, current, rowFocus)
                    Text(
                        text = artistsText,
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(TvSpace.SM))
                if (actions != null) Spacer(Modifier.width(actionsWidth))
                Text(
                    text = durationText,
                    modifier = if (actions != null) Modifier.width(durationWidth) else Modifier,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                    color = glass.secondary,
                    fontSize = TvType.NumericMeta,
                    lineHeight = TvType.NumericMetaLine,
                    style = TvType.TabularStyle,
                )
            }
        }
        if (active && actions != null) {
            // Accept Right immediately. Only the arriving controls move, so a
            // reversal never leaves two actionable rows or a fading old target.
            val arrival = remember { Animatable(0f) }
            LaunchedEffect(arrival) {
                arrival.animateTo(1f, tween(130, easing = LinearOutSlowInEasing))
            }
            val videoId by produceState(track.mvId, track.id) {
                if (value == null) {
                    kotlinx.coroutines.delay(650)
                    value = actions.findVideo(track)
                }
            }
            Row(
                Modifier
                    .padding(end = TvSpace.MD + durationWidth)
                    .width(actionsWidth)
                    .graphicsLayer {
                        translationX = 5.dp.toPx() * (1f - arrival.value)
                        alpha = 0.64f + 0.36f * arrival.value
                    }
                    .onPreviewKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val dir = when (it.key) {
                            Key.DirectionUp -> FocusDirection.Up
                            Key.DirectionDown -> FocusDirection.Down
                            else -> return@onPreviewKeyEvent false
                        }
                        main.requestFocus()
                        manager.moveFocus(dir)
                        true
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val liked = track.favoriteKey() in actions.favorites
                ActionIcon(
                    label = if (liked) "取消收藏" else "收藏",
                    icon = if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart,
                    modifier = Modifier
                        .focusRequester(first)
                        .focusProperties { left = main }
                        .testTag("favorite-${track.id}"),
                    selected = liked,
                ) { actions.favorite(track) }
                if (videoId != null) {
                    ActionIcon("播放 MV", R.drawable.ic_mv) { actions.mv(track.copy(mvId = videoId)) }
                }
                ActionIcon("下一首播放", R.drawable.ic_enqueue) { actions.enqueue(track) }
            }
        }
    }
}

@Composable
private fun TrackTitle(title: String, current: Boolean, rowFocus: State<Boolean>) {
    // Short titles keep the same measurement and layout on every D-pad press.
    var clipped by remember(title, current, LocalDensity.current) { mutableStateOf(false) }
    val scroll = clipped && rowFocus.value && LocalWindowInfo.current.isWindowFocused
    Text(
        text = title,
        color = glass.ink,
        modifier = if (scroll) Modifier.basicMarquee(iterations = 2) else Modifier,
        onTextLayout = { if (!scroll) clipped = it.hasVisualOverflow },
        fontSize = TvType.Title,
        lineHeight = TvType.TitleLine,
        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun PreviewBadge(modifier: Modifier = Modifier, text: String = "功能预览") {
    Box(
        modifier = modifier
            .background(Color(0xFFE5A33F), RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color(0xFF211609),
            fontSize = TvType.Body,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun CapabilityLabel(capability: Capability) {
    if (capability == Capability.PREVIEW) PreviewBadge()
}

@Composable
fun StatePanel(title: String, message: String, modifier: Modifier = Modifier) {
    TvStatePanel(
        iconRes = R.drawable.ic_music_note,
        title = title,
        message = message,
        modifier = modifier,
    )
}
