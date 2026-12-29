package com.kutv.music.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.kutv.music.ui.theme.TvMotion
import com.kutv.music.ui.theme.glass

private val railFocusSpec = tween<Float>(TvMotion.FocusMs)

/** Audio and MV share a fixed-height rail. Only the drawing responds to focus. */
@Composable
internal fun PlaybackTimeline(positionMs: Long, durationMs: Long, focused: Boolean, modifier: Modifier) {
    PlaybackTimeline(
        positionProvider = { positionMs },
        durationProvider = { durationMs },
        focused = focused,
        modifier = modifier,
    )
}

@Composable
internal fun PlaybackTimeline(
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    focused: Boolean,
    modifier: Modifier,
) {
    val colors = glass
    val focus = animateFloatAsState(if (focused) 1f else 0f, railFocusSpec, label = "rail")
    Canvas(modifier.height(16.dp)) {
        val durationMs = durationProvider()
        val progress = if (durationMs <= 0L) 0f else (positionProvider().toFloat() / durationMs).coerceIn(0f, 1f)
        val inset = minOf(6.dp.toPx(), size.width / 2)
        val start = Offset(inset, center.y)
        val end = Offset(size.width - inset, center.y)
        val head = start + (end - start) * progress
        val thickness = (3.5f + 2f * focus.value).dp.toPx()
        drawLine(colors.hairline, start, end, thickness, StrokeCap.Round)
        if (progress > 0f) drawLine(colors.accent, start, head, thickness, StrokeCap.Round)
        if (focus.value > 0f) {
            drawCircle(colors.pureControlBg, inset * focus.value, head)
        }
    }
}
