package com.kutv.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.Track
import com.kutv.music.ui.components.EqualizerBars
import com.kutv.music.ui.theme.*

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
) {
    Row(
        modifier
            .fillMaxWidth(0.84f)
            .widthIn(max = 880.dp)
            .height(62.dp)
            .glassSurface(pillShape, selected = true)
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp) {
                    if (!focus.enterContent()) focus.top()
                    true
                } else false
            }
            .padding(horizontal = TvSpace.SM),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
    ) {
        GlassAction(
            onClick = onOpenPlayer,
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .focusRequester(focus.mini)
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
                        .clip(RoundedCornerShape(TvRadius.SM))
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
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isPlaying) {
                            EqualizerBars(active = true, color = glass.accent)
                        }
                    }
                    Text(
                        text = track.artists.joinToString(" · "),
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(TvSpace.MD))
                Box(
                    Modifier
                        .weight(0.68f)
                        .height(3.dp)
                        .background(glass.hairline, pillShape)
                ) {
                    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fraction)
                            .background(glass.accent, pillShape)
                    )
                }
                Spacer(Modifier.width(TvSpace.XS))
                Text(
                    text = "${clockTime(positionMs)} / ${clockTime(durationMs)}",
                    color = glass.secondary,
                    fontSize = TvType.NumericMeta,
                    style = TvType.TabularStyle,
                    maxLines = 1,
                )
            }
        }
        TransportIcon("上一首", R.drawable.ic_prev, onPrevious)
        TransportIcon(
            label = if (isPlaying) "暂停" else "播放",
            icon = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
            action = onTogglePlay,
            primary = true,
        )
        TransportIcon("下一首", R.drawable.ic_next, onNext)
    }
}

@Composable
private fun TransportIcon(
    label: String,
    icon: Int,
    action: () -> Unit,
    primary: Boolean = false,
) {
    GlassAction(
        onClick = action,
        modifier = Modifier.size(38.dp),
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
