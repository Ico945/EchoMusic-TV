package com.kutv.music.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp

internal fun Modifier.fadingListEdges() = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    val edge = (14.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.45f)
    val mask = Brush.verticalGradient(
        0f to Color.Transparent,
        edge to Color.Black,
        1f - edge to Color.Black,
        1f to Color.Transparent,
    )
    onDrawWithContent {
        drawContent()
        drawRect(mask, blendMode = BlendMode.DstIn)
    }
}
