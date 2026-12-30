package com.kutv.music.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.*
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
import com.kutv.music.ui.theme.GlassColors
import com.kutv.music.ui.theme.glass

private fun normalizeArtworkModel(raw: String?): String? =
    raw?.trim()?.takeUnless {
        it.isEmpty() || it.substringBefore('?').endsWith("/soft/collection/default.jpg", ignoreCase = true)
    }

private val noteArtworkCache = object : LinkedHashMap<GlassColors, Painter>(4, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<GlassColors, Painter>?): Boolean = size > 4
}

private fun sharedNoteArtwork(colors: GlassColors): Painter = synchronized(noteArtworkCache) {
    noteArtworkCache.getOrPut(colors) {
        NoteArtwork(
            Brush.linearGradient(listOf(colors.accent.copy(alpha = 0.20f), colors.bottom, colors.top)),
            colors.secondary,
        )
    }
}

@Composable
fun AsyncArtwork(
    url: String?,
    modifier: Modifier = Modifier,
    fallbackUrl: String? = null,
    onStateChanged: ((loaded: Boolean, failed: Boolean) -> Unit)? = null,
) {
    val colors = glass
    val fallback = remember(colors) { sharedNoteArtwork(colors) }
    val primary = remember(url) { normalizeArtworkModel(url) }
    val backup = remember(fallbackUrl) { normalizeArtworkModel(fallbackUrl) }
    var useFallback by remember(primary, backup) { mutableStateOf(primary == null && backup != null) }
    val activeModel = if (useFallback) backup else primary

    // No request, state machine or coroutine for items that only have a placeholder.
    if (activeModel == null) {
        if (onStateChanged != null) LaunchedEffect(Unit) { onStateChanged(false, true) }
        Image(fallback, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
        return
    }
    AsyncImage(
        model = activeModel,
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Crop,
        placeholder = fallback,
        error = fallback,
        fallback = fallback,
        onSuccess = { onStateChanged?.invoke(true, false) },
        onError = {
            if (!useFallback && backup != null && backup != primary) {
                useFallback = true
            } else {
                onStateChanged?.invoke(false, true)
            }
        },
    )
}

private class NoteArtwork(private val gradient: Brush, private val ink: Color) : Painter() {
    override val intrinsicSize = Size.Unspecified
    override fun DrawScope.onDraw() {
        drawRect(gradient)
        val unit = size.minDimension * 0.053f
        val stem = center + Offset(0.7f * unit, -3.4f * unit)
        drawLine(ink, stem, stem + Offset(0f, 5.7f * unit), unit * 0.78f, StrokeCap.Round)
        drawLine(ink, stem, stem + Offset(2.4f * unit, 0.7f * unit), unit * 0.78f, StrokeCap.Round)
        drawOval(ink, center + Offset(-2.8f * unit, 1.2f * unit), Size(3.9f * unit, 2.6f * unit))
    }
}
