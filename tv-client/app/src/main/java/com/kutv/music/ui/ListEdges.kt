package com.kutv.music.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kutv.music.ui.theme.glass

@Composable
internal fun Modifier.fadingListEdges(): Modifier {
    val edgeColor = glass.base
    return drawWithCache {
        val edgePx = 14.dp.toPx().coerceAtMost(size.height * 0.45f)
        val topBrush = Brush.verticalGradient(
            colors = listOf(edgeColor.copy(alpha = 0.88f), Color.Transparent),
            startY = 0f,
            endY = edgePx,
        )
        val bottomBrush = Brush.verticalGradient(
            colors = listOf(Color.Transparent, edgeColor.copy(alpha = 0.88f)),
            startY = size.height - edgePx,
            endY = size.height,
        )
        onDrawWithContent {
            drawContent()
            if (edgePx > 0f) {
                drawRect(topBrush, topLeft = Offset.Zero, size = Size(size.width, edgePx))
                drawRect(
                    bottomBrush,
                    topLeft = Offset(0f, size.height - edgePx),
                    size = Size(size.width, edgePx),
                )
            }
        }
    }
}
