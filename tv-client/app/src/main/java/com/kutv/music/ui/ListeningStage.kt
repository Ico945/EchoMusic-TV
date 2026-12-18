package com.kutv.music.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.kutv.music.ui.theme.*

/** A quiet wave illustration for recordings without timed lyrics. */
@Composable
internal fun ListeningStage(
    caption: String,
    isPlaying: Boolean = false,
    onRetryLyrics: (() -> Unit)? = null,
    retryFocusRequester: FocusRequester? = null,
    leftTarget: FocusRequester? = null,
    controlsHidden: Boolean = false,
) {
    val colors = glass
    val hue = lerp(LocalAlbumAccent.current, colors.ink, 0.46f)
    val breath = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "listening-stage")
        transition.animateFloat(
            initialValue = 0.78f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(3_800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "wave-breath",
        )
    } else null
    Column(
        Modifier.fillMaxWidth().testTag("player-lyrics").padding(horizontal = TvSpace.LG),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.fillMaxWidth().height(128.dp).drawWithCache {
            val w = size.width
            val h = size.height
            val stroke = Stroke(1.2.dp.toPx())
            val gradient = Brush.horizontalGradient(listOf(
                hue.copy(alpha = 0f), hue, colors.accent, colors.accent.copy(alpha = 0f),
            ))
            val waves = List(12) { i ->
                val phase = i / 11f
                val y = h * (0.18f + phase * 0.64f)
                Path().apply {
                    moveTo(0f, h / 2)
                    cubicTo(w * 0.18f, h / 2, w * 0.22f, -h * 0.35f + y, w * 0.40f, h / 2)
                    cubicTo(w * 0.60f, h * 1.35f - y, w * 0.61f, y - h * 0.32f, w * 0.78f, h / 2)
                    cubicTo(w * 0.88f, h - y, w * 0.92f, h / 2, w, h / 2)
                }
            }
            onDrawBehind {
                val factor = breath?.value ?: 0.86f
                waves.forEach { drawPath(it, gradient, alpha = 0.66f * factor, style = stroke) }
            }
        })
        Text(
            caption, fontSize = TvType.SectionTitle, lineHeight = TvType.SectionTitleLine,
            fontWeight = FontWeight.Medium, color = colors.secondary, maxLines = 1,
        )
        if (onRetryLyrics != null && !controlsHidden) {
            Spacer(Modifier.height(TvSpace.MD))
            GlassButton(
                onClick = {
                    leftTarget?.let { runCatching { it.requestFocus() } }
                    onRetryLyrics()
                },
                modifier = Modifier
                    .then(if (retryFocusRequester != null) Modifier.focusRequester(retryFocusRequester) else Modifier)
                    .focusProperties {
                        canFocus = !controlsHidden
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        if (leftTarget != null) left = leftTarget
                    }
                    .testTag("player-lyrics-retry"),
                emphasis = ButtonEmphasis.SECONDARY,
            ) {
                Text("重试歌词", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
            }
        }
    }
}
