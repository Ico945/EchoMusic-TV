package com.kutv.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.kutv.music.ui.theme.*

/** Focus only outlines the sample. Confirm applies it and moves the check mark. */
@Composable
internal fun AppearancePicker(onNotify: (String) -> Unit) {
    val current = LocalAppearance.current
    val apply = LocalSetAppearance.current
    val systemDark = isSystemInDarkTheme()
    val tone = if (glass.dark) "深色" else "浅色"
    val description = if (current == Appearance.SYSTEM) "当前为$tone" else "${current.label} · $tone"
    SettingRow("外观", description, expandChoices = true) {
        Appearance.entries.forEach { option ->
            val system = option == Appearance.SYSTEM
            val checked = option == current
            val sample = option.colors(systemDark)
            val fill = remember(sample) { Brush.linearGradient(listOf(sample.solid, sample.base)) }
            GlassAction(
                onClick = {
                    if (!checked) {
                        apply(option)
                        onNotify("外观已切换为${option.label}")
                    }
                },
                modifier = Modifier.weight(if (system) 1.5f else 1f)
                    .contentEdges(first = true, entry = checked)
                    .testTag("theme-${option.name}").semantics { selected = checked },
                shapeOverride = RoundedCornerShape(TvRadius.MD),
                surfaceStyle = SurfaceStyle.NONE,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(4.dp)
                        .background(fill, RoundedCornerShape(TvRadius.SM)).heightIn(min = 44.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Canvas(Modifier.size(18.dp)) {
                        drawCircle(sample.accent)
                        if (checked) {
                            val unit = size.minDimension
                            val mid = Offset(unit * 0.43f, unit * 0.66f)
                            drawLine(sample.onAccent, Offset(unit * 0.24f, unit * 0.48f), mid,
                                unit * 0.12f, StrokeCap.Round)
                            drawLine(sample.onAccent, mid, Offset(unit * 0.76f, unit * 0.33f),
                                unit * 0.12f, StrokeCap.Round)
                        } else if (system) {
                            drawArc(sample.ink, 90f, 180f, useCenter = true)
                        } else {
                            drawCircle(sample.base, radius = size.minDimension * 0.13f)
                        }
                    }
                    Text(option.label, color = sample.ink, fontSize = TvType.Title,
                        lineHeight = TvType.TitleLine, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}
