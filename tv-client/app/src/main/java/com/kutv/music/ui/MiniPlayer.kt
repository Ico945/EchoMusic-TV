package com.kutv.music.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.Track
import com.kutv.music.ui.components.EqualizerBars
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun MiniPlayer(
    track: Track,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenPlayer: () -> Unit,
    focus: ShellFocus,
    modifier: Modifier = Modifier,
    positionFlow: StateFlow<Long>? = null,
    buffering: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth(0.90f)
            .widthIn(max = 880.dp)
            .heightIn(min = 62.dp)
            .glassSurface(pillShape, selected = true)
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp) {
                    if (!focus.enterContent()) focus.top()
                    true
                } else false
            }
            .padding(horizontal = TvSpace.SM, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
    ) {
        GlassAction(
            onClick = onOpenPlayer,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .focusRequester(focus.mini)
                .onFocusChanged { focused = it.isFocused }
                .testTag("mini-player"),
            surfaceStyle = SurfaceStyle.NONE,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = TvSpace.XS),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(smallShape)
                        .background(glass.surfaceRaised)
                ) {
                    AsyncArtwork(track.artworkUri, Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(TvSpace.SM))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
                    ) {
                        Text(
                            text = track.displayTitle(),
                            color = glass.ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                                .then(if (focused) Modifier.basicMarquee(iterations = 2) else Modifier),
                        )
                        if (isPlaying) {
                            EqualizerBars(active = true, color = glass.accent)
                        }
                    }
                    Text(
                        text = if (focused) "确认进入全屏播放" else track.artists.joinToString(" · "),
                        color = if (focused) glass.ink else glass.secondary,
                        fontSize = TvType.Body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(TvSpace.MD))
                MiniPlayerProgress(
                    fallbackPositionMs = positionMs,
                    positionFlow = positionFlow,
                    durationMs = durationMs,
                    modifier = Modifier.weight(0.68f),
                )
            }
        }
        TransportIcon("上一首", R.drawable.ic_prev, onPrevious)
        TransportIcon(
            label = if (isPlaying) "暂停" else "播放",
            icon = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
            action = onTogglePlay,
            primary = true,
            buffering = buffering,
        )
        TransportIcon("下一首", R.drawable.ic_next, onNext)
    }
}

@Composable
private fun RowScope.MiniPlayerProgress(
    fallbackPositionMs: Long,
    positionFlow: StateFlow<Long>?,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val colors = glass
    val positionState = positionFlow?.collectAsStateWithLifecycle()
    Spacer(
        modifier
            .height(4.dp)
            .clip(pillShape)
            .drawBehind {
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(color = colors.hairline, cornerRadius = radius)
                val activePos = positionState?.value ?: fallbackPositionMs
                val fraction = if (durationMs > 0L) (activePos.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                if (fraction > 0f) {
                    drawRoundRect(
                        color = colors.accent,
                        size = Size(size.width * fraction, size.height),
                        cornerRadius = radius,
                    )
                }
            },
    )
    Spacer(Modifier.width(TvSpace.XS))
    MiniPlayerClockText(
        fallbackPositionMs = fallbackPositionMs,
        positionState = positionState,
        durationMs = durationMs,
    )
}

@Composable
private fun MiniPlayerClockText(
    fallbackPositionMs: Long,
    positionState: androidx.compose.runtime.State<Long>?,
    durationMs: Long,
) {
    val clockLabel by remember(positionState, fallbackPositionMs, durationMs) {
        derivedStateOf {
            "${clockTime(positionState?.value ?: fallbackPositionMs)} / ${clockTime(durationMs)}"
        }
    }
    Text(
        text = clockLabel,
        color = glass.secondary,
        fontSize = TvType.NumericMeta,
        style = TvType.TabularStyle,
        maxLines = 1,
    )
}

@Composable
private fun TransportIcon(
    label: String,
    icon: Int,
    action: () -> Unit,
    primary: Boolean = false,
    buffering: Boolean = false,
) {
    val pulse = if (primary && buffering) {
        val transition = rememberInfiniteTransition(label = "mini-buffer")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.55f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "mini-buffer-alpha",
        )
    } else null
    GlassAction(
        onClick = action,
        modifier = Modifier.size(38.dp).graphicsLayer { alpha = pulse?.value ?: 1f },
        surfaceStyle = if (primary) SurfaceStyle.PURE_LIGHT else SurfaceStyle.QUIET,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            modifier = Modifier.size(17.dp),
            tint = if (primary) glass.pureControlInk else glass.ink,
        )
    }
}
