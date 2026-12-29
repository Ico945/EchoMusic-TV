package com.kutv.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.core.model.Track
import com.kutv.music.ui.theme.*

@Composable
internal fun DailyFeature(first: Track, count: Int, modifier: Modifier, open: () -> Unit) {
    val palette = albumPalette(first.artworkUri)
    val tint = if (glass.dark) 0.44f else 0.26f
    val gradient = remember(palette, tint) {
        Brush.horizontalGradient(
            listOf(
                Color.Transparent,
                palette.first().copy(alpha = tint),
                palette.last().copy(alpha = tint * 0.7f),
            ),
        )
    }
    GlassAction(
        onClick = open,
        modifier = modifier,
        size = FocusSize.CARD,
        surfaceStyle = SurfaceStyle.RAISED,
        shapeOverride = heroShape,
    ) {
        Row(
            Modifier.fillMaxSize()
                .background(gradient)
                .padding(start = TvSpace.XL, end = TvSpace.LG, top = TvSpace.SM, bottom = TvSpace.SM),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TvSpace.SM),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("每日精选", fontSize = 30.sp, lineHeight = 36.sp, color = glass.ink,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                    Spacer(Modifier.width(TvSpace.SM))
                    Text("$count 首", fontSize = TvType.Body, color = glass.secondary, maxLines = 1,
                        style = TvType.TabularStyle)
                }
                Text(
                    listOf(first.displayTitle(), first.artists.joinToString(" · "))
                        .filter(String::isNotBlank).joinToString("   ·   "),
                    fontSize = TvType.Title, lineHeight = TvType.TitleLine, color = glass.secondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    Modifier.background(glass.pureControlBg, pillShape)
                        .padding(horizontal = TvSpace.MD, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
                ) {
                    Icon(painterResource(R.drawable.ic_playlist), null, Modifier.size(16.dp), glass.pureControlInk)
                    Text("查看曲目", color = glass.pureControlInk, fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine, fontWeight = FontWeight.SemiBold)
                }
            }
            // Use the same square crop as the album shelf. The vinyl is a cached vector drawing.
            Box(Modifier.fillMaxHeight().aspectRatio(1.46f, matchHeightConstraintsFirst = true)) {
                Spacer(Modifier.align(Alignment.CenterEnd).fillMaxHeight(0.94f).aspectRatio(1f)
                    .recordSleeve(palette.first()))
                AsyncArtwork(first.artworkUri, Modifier.fillMaxHeight().aspectRatio(1f)
                    .clip(smallShape).border(1.dp, Color.White.copy(alpha = 0.2f), smallShape))
            }
        }
    }
}

private fun Modifier.recordSleeve(label: Color) = drawWithCache {
    val black = Color(0xFF0B0B12)
    val sheen = Color(0xFF41414F)
    val vinyl = Brush.sweepGradient(listOf(black, sheen, black, black, sheen, black, black))
    val groove = Stroke(0.6.dp.toPx())
    val grooveColor = Color.White.copy(alpha = 0.10f)
    val labelRingColor = Color.White.copy(alpha = 0.45f)
    val radius = size.minDimension / 2
    onDrawBehind {
        drawCircle(black, radius)
        drawCircle(vinyl, radius)
        repeat(12) { i ->
            drawCircle(grooveColor, radius * (0.42f + i * 0.05f), style = groove)
        }
        drawCircle(label, radius * 0.35f)
        drawCircle(labelRingColor, radius * 0.30f, style = groove)
        drawCircle(black, radius * 0.06f)
    }
}
