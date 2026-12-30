package com.kutv.music.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp

internal fun Modifier.fadingListEdges() = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    // The opaque middle of the old DstIn mask was an identity operation.
    val edge = minOf(14.dp.toPx(), size.height * .45f)
    val strip = Size(size.width, edge)
    val bottom = Offset(0f, size.height - edge)
    val topMask = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = edge)
    val bottomMask = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), bottom.y, size.height)
    onDrawWithContent {
        drawContent()
        if (edge > 0f) {
            drawRect(topMask, size = strip, blendMode = BlendMode.DstIn)
            drawRect(bottomMask, topLeft = bottom, size = strip, blendMode = BlendMode.DstIn)
        }
    }
}
