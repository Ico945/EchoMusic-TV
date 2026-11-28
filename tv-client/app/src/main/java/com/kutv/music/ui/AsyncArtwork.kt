package com.kutv.music.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.kutv.music.ui.theme.glass

@Composable
fun AsyncArtwork(url: String?, modifier: Modifier = Modifier) {
    val colors = glass
    val fallback = remember(colors) {
        NoteArtwork(Brush.linearGradient(listOf(colors.accent.copy(alpha = .20f), colors.bottom, colors.top)),
            colors.secondary)
    }
    val model = url?.trim()?.takeUnless {
        it.isEmpty() || it.substringBefore('?').endsWith("/soft/collection/default.jpg", ignoreCase = true)
    }
    AsyncImage(model = model, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop,
        placeholder = fallback, error = fallback, fallback = fallback)
}

private class NoteArtwork(private val gradient: Brush, private val ink: Color) : Painter() {
    override val intrinsicSize = Size.Unspecified
    override fun DrawScope.onDraw() {
        drawRect(gradient)
        val unit = size.minDimension * .053f
        val stem = center + Offset(.7f * unit, -3.4f * unit)
        drawLine(ink, stem, stem + Offset(0f, 5.7f * unit), unit * .78f, StrokeCap.Round)
        drawLine(ink, stem, stem + Offset(2.4f * unit, .7f * unit), unit * .78f, StrokeCap.Round)
        drawOval(ink, center + Offset(-2.8f * unit, 1.2f * unit), Size(3.9f * unit, 2.6f * unit))
    }
}
