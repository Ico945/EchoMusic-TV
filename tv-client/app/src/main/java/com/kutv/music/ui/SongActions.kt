package com.kutv.music.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import com.kutv.music.core.model.Track
import com.kutv.music.ui.theme.*

internal class SongActions(
    val favorites: Set<String>,
    val favorite: (Track) -> Unit,
    val mv: (Track) -> Unit,
    val enqueue: (Track) -> Unit,
    val findVideo: suspend (Track) -> String? = { it.mvId },
)

internal fun Track.displayTitle(): String {
    val prefix = title.substringBefore(" - ")
    return if (artists.any { it.equals(prefix, ignoreCase = true) }) title.substringAfter(" - ") else title
}

internal fun Track.favoriteKey(): String =
    (source as? com.kutv.music.core.model.PlaybackSource.Kugou)?.hash?.uppercase()?.takeIf { it.isNotEmpty() } ?: id

internal val LocalSongActions = compositionLocalOf<SongActions?> { null }

@Composable
internal fun ActionIcon(
    label: String,
    icon: Int,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    surfaceStyle: SurfaceStyle? = null,
    onClick: () -> Unit,
) {
    GlassAction(
        onClick = onClick,
        modifier = modifier.size(38.dp),
        selected = selected,
        surfaceStyle = surfaceStyle ?: if (selected) SurfaceStyle.RAISED else SurfaceStyle.QUIET,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            modifier = Modifier.size(18.dp),
            tint = if (selected) glass.accent else glass.ink,
        )
    }
}

internal fun clockTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
