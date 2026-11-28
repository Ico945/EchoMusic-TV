package com.kutv.music.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.LocalContentColor
import com.kutv.music.ui.LocalRegion
import com.kutv.music.ui.LocalShellFocus

enum class FocusSize(val scale: Float) {
    CARD(TvDesignTokens.HERO_FOCUS_SCALE), ROW(TvDesignTokens.FOCUS_SCALE), PILL(TvDesignTokens.FOCUS_SCALE)
}

private val easeOut = CubicBezierEasing(.25f, 1f, .5f, 1f)
val glassShape = RoundedCornerShape(TvDesignTokens.RADIUS_CARD_DP.dp)
val pillShape = RoundedCornerShape(50)

@Composable
fun Modifier.glassSurface(shape: Shape = glassShape, selected: Boolean = false): Modifier {
    val colors = glass
    val fill = remember(colors, selected) {
        Brush.linearGradient(listOf(if (selected) colors.solid else colors.top, colors.bottom))
    }
    val edge = remember(colors) { Brush.linearGradient(listOf(colors.edge, colors.edgeEnd)) }
    return background(fill, shape).border(TvDesignTokens.GLASS_EDGE_DP.dp, edge, shape)
}

@Composable
fun Modifier.glassFocus(focused: Boolean, size: FocusSize, shape: Shape): Modifier {
    val colors = glass
    val fraction = animateFloatAsState(if (focused) 1f else 0f,
        tween(TvDesignTokens.FOCUS_TRANSITION_MS.toInt(), easing = easeOut), label = "remote-focus")
    val glow = remember(colors) { Brush.linearGradient(listOf(colors.ring, Color.White.copy(alpha = if (colors.dark) .22f else .52f))) }
    return zIndex(if (focused) 1f else 0f).graphicsLayer {
        val progress = fraction.value
        scaleX = 1f + (size.scale - 1f) * progress
        scaleY = scaleX
        shadowElevation = if (colors.dark) 0f else 19.dp.toPx() * progress
        this.shape = shape
        clip = false
        ambientShadowColor = colors.shadow
        spotShadowColor = colors.shadow
    }.then(if (focused && colors.dark) Modifier.drawWithCache {
        // Elevation shadows show through translucent glass. Paint the halo outside its silhouette.
        val silhouette = Path().apply { addOutline(shape.createOutline(this@drawWithCache.size, layoutDirection, this@drawWithCache)) }
        val strokes = listOf(14.dp, 9.dp, 5.dp).map { Stroke(it.toPx()) }
        onDrawBehind {
            clipPath(silhouette, ClipOp.Difference) {
                for (stroke in strokes) drawPath(silhouette, Color.White.copy(alpha = .035f * fraction.value), style = stroke)
            }
        }
    } else Modifier).then(if (focused) Modifier.border(if (colors.dark) 1.5.dp else 1.dp, glow, shape) else Modifier)
}

@Composable
internal fun GlassAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: FocusSize = FocusSize.PILL,
    selected: Boolean = false,
    material: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = if (size == FocusSize.PILL) pillShape else glassShape
    val shell = LocalShellFocus.current
    val region = LocalRegion.current
    val anchor = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(shell, anchor) {
        shell?.attached?.add(anchor)
        onDispose { shell?.forget(anchor) }
    }
    Box(modifier.focusRequester(anchor).onFocusChanged {
        focused = it.isFocused
        if (it.isFocused) shell?.record(anchor, region)
    }.glassFocus(focused, size, shape)
        .then(if (material || selected) Modifier.glassSurface(shape, selected) else Modifier)
        .then(if (focused) Modifier.background(if (glass.dark)
            androidx.compose.ui.graphics.lerp(Color.White, LocalAlbumAccent.current, .12f).copy(alpha = .16f)
            else Color.White.copy(alpha = .92f), shape) else Modifier)
        .clip(shape)
        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides glass.ink) { content() }
    }
}

@Composable
internal fun GlassButton(onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false,
    content: @Composable RowScope.() -> Unit) {
    GlassAction(onClick, modifier, selected = selected) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
            content = content)
    }
}
