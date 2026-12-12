package com.kutv.music.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.LocalContentColor
import com.kutv.music.ui.LocalRegion
import com.kutv.music.ui.LocalShellFocus

enum class FocusSize(val scale: Float) {
    CARD(TvDesignTokens.HERO_FOCUS_SCALE),
    ROW(TvDesignTokens.FOCUS_SCALE),
    TRACK(1f),
    PILL(TvDesignTokens.FOCUS_SCALE),
}

enum class SurfaceStyle {
    NONE,
    QUIET,
    RAISED,
    GLASS,
    ACCENT,
    PURE_LIGHT,
}

enum class ButtonEmphasis {
    PRIMARY,
    SECONDARY,
    QUIET,
    DANGER,
    PURE_LIGHT,
}

private val easeOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
val glassShape = RoundedCornerShape(TvRadius.MD)
val heroShape = RoundedCornerShape(TvRadius.XL)
val pillShape = RoundedCornerShape(50)

/**
 * 浮层专用半透明液态玻璃表面（TopNav / MiniPlayer / Dialog / Toast）。
 * 仅使用渐变与细高光描边，不使用耗性能的实时背景模糊。
 */
@Composable
fun Modifier.glassSurface(shape: Shape = glassShape, selected: Boolean = false): Modifier {
    val colors = glass
    val fill = remember(colors, selected) {
        Brush.linearGradient(listOf(if (selected) colors.solid else colors.top, colors.bottom))
    }
    val edge = remember(colors) { Brush.linearGradient(listOf(colors.edge, colors.edgeEnd)) }
    return background(fill, shape).border(TvDesignTokens.GLASS_EDGE_DP.dp, edge, shape)
}

/**
 * 静默极简表面：日常状态无刺眼白框，保持客厅大屏信息干净通透。
 */
@Composable
fun Modifier.quietSurface(shape: Shape = glassShape, selected: Boolean = false): Modifier {
    val colors = glass
    return background(if (selected) colors.surfaceRaised else colors.surfaceQuiet, shape)
}

/**
 * 遥控器焦点动效（170ms 极速响应）：放大 + 清晰高光环 + 柔和外景深光晕。
 * 当 isolatedRing == true（例如纯白主按钮）时，在按钮外围留出隔离深色间隔后再绘制高对比外扩环。
 */
@Composable
fun Modifier.glassFocus(
    focused: Boolean,
    size: FocusSize,
    shape: Shape,
    isolatedRing: Boolean = false,
    pressed: Boolean = false,
): Modifier {
    val colors = glass
    if (size == FocusSize.TRACK) {
        // Drop the previous row's ring immediately, even during fast D-pad repeats.
        // Only the new outline brightens. Text and artwork stay on their pixel grid.
        if (!focused) return this
        val strength = remember { Animatable(0.60f) }
        LaunchedEffect(Unit) { strength.animateTo(1f, tween(100, easing = easeOut)) }
        return drawWithCache {
            val outline = shape.createOutline(this.size, layoutDirection, this)
            val stroke = Stroke(2.dp.toPx())
            onDrawWithContent {
                drawContent()
                if (pressed) drawOutline(outline, colors.accentSoft)
                drawOutline(outline, colors.ring, alpha = strength.value, style = stroke)
            }
        }
    }
    val fraction = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(TvMotion.FocusMs, easing = easeOut),
        label = "remote-focus",
    )
    val press = animateFloatAsState(
        if (pressed) 1f else 0f, tween(90, easing = easeOut), label = "remote-press",
    )
    val targetScale = if (isolatedRing) 1.08f else size.scale
    return zIndex(if (focused) 1f else 0f)
        .graphicsLayer {
            val progress = fraction.value
            // Limit growth per side to the space available between cards, even on wide rows.
            val lift = minOf(targetScale - 1f, 12.dp.toPx() / this.size.width.coerceAtLeast(1f))
            scaleX = 1f + lift * (progress - 0.8f * press.value)
            scaleY = scaleX
            shadowElevation = if (colors.dark) 0f else 10.dp.toPx() * progress
            this.shape = shape
            clip = false
            ambientShadowColor = colors.shadow
            spotShadowColor = colors.shadow
        }
        .drawWithCache {
            val outline = shape.createOutline(this.size, layoutDirection, this)
            val silhouette = Path().apply { addOutline(outline) }
            val outerRingStroke = Stroke(11.dp.toPx())
            val innerGapStroke = Stroke(6.dp.toPx())
            val darkGlowStrokes = listOf(12.dp, 7.dp, 3.dp).map { Stroke(it.toPx()) }
            val ringStroke = Stroke(4.dp.toPx())
            val outerRingColor = colors.ring
            val gapColor = colors.base.copy(alpha = 0.94f)
            onDrawWithContent {
                val progress = fraction.value
                if (progress > 0.001f) {
                    if (isolatedRing) {
                        clipPath(silhouette, ClipOp.Difference) {
                            drawPath(silhouette, outerRingColor.copy(alpha = progress), style = outerRingStroke)
                            drawPath(silhouette, gapColor.copy(alpha = progress), style = innerGapStroke)
                        }
                    } else if (colors.dark) {
                        clipPath(silhouette, ClipOp.Difference) {
                            for (stroke in darkGlowStrokes) {
                                drawPath(
                                    silhouette,
                                    colors.ring.copy(alpha = 0.032f * progress),
                                    style = stroke,
                                )
                            }
                        }
                    }
                }
                drawContent()
                if (progress > 0.001f && !isolatedRing) {
                    clipPath(silhouette) {
                        drawPath(silhouette, colors.ring, alpha = progress, style = ringStroke)
                    }
                }
            }
        }
}

@Composable
internal fun GlassAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: FocusSize = FocusSize.PILL,
    selected: Boolean = false,
    material: Boolean = true,
    surfaceStyle: SurfaceStyle? = null,
    shapeOverride: Shape? = null,
    onLongClick: (() -> Unit)? = null,
    extraOverlayColor: Color = Color.Unspecified,
    bottomIndicatorColor: Color = Color.Unspecified,
    bottomIndicatorWidth: Dp = 14.dp,
    isolatePrimary: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = shapeOverride ?: if (size == FocusSize.PILL) pillShape else glassShape
    val resolvedStyle = surfaceStyle ?: when {
        selected && !material -> SurfaceStyle.RAISED
        !material -> SurfaceStyle.NONE
        selected -> SurfaceStyle.RAISED
        else -> SurfaceStyle.QUIET
    }
    val colors = glass
    val shell = LocalShellFocus.current
    val region = LocalRegion.current
    val anchor = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }

    DisposableEffect(shell, anchor) {
        shell?.attached?.add(anchor)
        onDispose { shell?.forget(anchor) }
    }

    val focusOverlayTint = when (resolvedStyle) {
        SurfaceStyle.ACCENT -> colors.accent
        SurfaceStyle.PURE_LIGHT -> colors.pureControlBg
        else -> if (colors.dark) lerp(colors.surfaceFocused, LocalAlbumAccent.current, 0.08f) else colors.surfaceFocused
    }

    val contentTint = when (resolvedStyle) {
        SurfaceStyle.ACCENT -> colors.onAccent
        SurfaceStyle.PURE_LIGHT -> colors.pureControlInk
        else -> colors.ink
    }

    val glassFillBrush = remember(colors, selected) {
        Brush.linearGradient(listOf(if (selected) colors.solid else colors.top, colors.bottom))
    }
    val glassEdgeBrush = remember(colors) { Brush.linearGradient(listOf(colors.edge, colors.edgeEnd)) }
    val isolatedRing = isolatePrimary && (resolvedStyle == SurfaceStyle.PURE_LIGHT ||
        (!colors.dark && resolvedStyle == SurfaceStyle.ACCENT))
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val showLightSelectedBorder = !colors.dark && selected && !focused &&
        resolvedStyle != SurfaceStyle.ACCENT && resolvedStyle != SurfaceStyle.PURE_LIGHT
    var longPressConsumed by remember { mutableStateOf(false) }
    val longPressModifier = if (onLongClick != null) {
        Modifier.onPreviewKeyEvent { keyEvent ->
            val isConfirm = keyEvent.key == Key.DirectionCenter ||
                keyEvent.key == Key.Enter ||
                keyEvent.key == Key.NumPadEnter
            if (!isConfirm) return@onPreviewKeyEvent false
            val native = keyEvent.nativeKeyEvent
            when (native.action) {
                android.view.KeyEvent.ACTION_DOWN -> {
                    if (native.repeatCount == 0) longPressConsumed = false
                    // Some remotes send one flagged repeat, others only increment repeatCount.
                    if (!longPressConsumed && (native.isLongPress || native.repeatCount >= 4)) {
                        longPressConsumed = true
                        onLongClick()
                    }
                    longPressConsumed
                }
                android.view.KeyEvent.ACTION_UP -> {
                    if (longPressConsumed) {
                        longPressConsumed = false
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
    } else Modifier
    Box(
        modifier
            .then(longPressModifier)
            .focusRequester(anchor)
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) longPressConsumed = false
                if (it.isFocused) shell?.record(anchor, region)
            }
            .glassFocus(focused, size, shape, isolatedRing = isolatedRing, pressed = pressed && focused)
            .drawWithCache {
                val outline = shape.createOutline(this.size, layoutDirection, this)
                val silhouette = Path().apply { addOutline(outline) }
                val selectedStroke = Stroke(2.dp.toPx())
                val glassEdgeStroke = Stroke(TvDesignTokens.GLASS_EDGE_DP.dp.toPx())
                val selectedBorderColor = colors.accent.copy(alpha = 0.65f)
                val indicatorWidthPx = bottomIndicatorWidth.toPx().coerceAtMost(this.size.width)
                val indicatorHeightPx = 2.5.dp.toPx()
                val indicatorBottomPx = 3.dp.toPx()
                val indicatorRadius = indicatorHeightPx / 2f
                val indicatorLeft = (this.size.width - indicatorWidthPx) / 2f
                val indicatorTop = (this.size.height - indicatorBottomPx - indicatorHeightPx).coerceAtLeast(0f)
                onDrawWithContent {
                    when (resolvedStyle) {
                        SurfaceStyle.NONE -> Unit
                        SurfaceStyle.QUIET -> drawPath(silhouette, colors.surfaceQuiet)
                        SurfaceStyle.RAISED -> drawPath(silhouette, colors.surfaceRaised)
                        SurfaceStyle.GLASS -> {
                            drawPath(silhouette, glassFillBrush)
                            clipPath(silhouette) {
                                drawPath(silhouette, glassEdgeBrush, style = glassEdgeStroke)
                            }
                        }
                        SurfaceStyle.ACCENT -> drawPath(silhouette, colors.accent)
                        SurfaceStyle.PURE_LIGHT -> drawPath(silhouette, colors.pureControlBg)
                    }
                    if (extraOverlayColor.isSpecified) {
                        drawPath(silhouette, extraOverlayColor)
                    }
                    if (focused) {
                        drawPath(silhouette, focusOverlayTint)
                    }
                    if (showLightSelectedBorder) {
                        clipPath(silhouette) {
                            drawPath(silhouette, selectedBorderColor, style = selectedStroke)
                        }
                    }
                    drawContent()
                    if (bottomIndicatorColor.isSpecified) {
                        drawRoundRect(
                            color = bottomIndicatorColor,
                            topLeft = Offset(indicatorLeft, indicatorTop),
                            size = Size(indicatorWidthPx, indicatorHeightPx),
                            cornerRadius = CornerRadius(indicatorRadius, indicatorRadius),
                        )
                    }
                }
            }
            .clip(shape)
            .clickable(
                interactions,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentTint) {
            content()
        }
    }
}

@Composable
internal fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    emphasis: ButtonEmphasis = ButtonEmphasis.SECONDARY,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = glass
    val style = when (emphasis) {
        ButtonEmphasis.PRIMARY -> SurfaceStyle.ACCENT
        ButtonEmphasis.PURE_LIGHT -> SurfaceStyle.PURE_LIGHT
        ButtonEmphasis.DANGER -> SurfaceStyle.NONE
        ButtonEmphasis.QUIET -> if (selected) SurfaceStyle.RAISED else SurfaceStyle.QUIET
        ButtonEmphasis.SECONDARY -> if (selected) SurfaceStyle.RAISED else SurfaceStyle.QUIET
    }
    val extraOverlayColor = when {
        emphasis == ButtonEmphasis.DANGER -> colors.dangerSoft
        emphasis == ButtonEmphasis.SECONDARY && selected -> colors.accentSoft
        else -> Color.Unspecified
    }
    val textColor = when (emphasis) {
        ButtonEmphasis.PRIMARY -> colors.onAccent
        ButtonEmphasis.PURE_LIGHT -> colors.pureControlInk
        ButtonEmphasis.DANGER -> colors.danger
        else -> colors.ink
    }
    GlassAction(
        onClick = onClick,
        modifier = modifier,
        size = FocusSize.PILL,
        selected = selected,
        surfaceStyle = style,
        extraOverlayColor = extraOverlayColor,
    ) {
        CompositionLocalProvider(LocalContentColor provides textColor) {
            Row(
                Modifier.padding(horizontal = TvSpace.LG, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                content = content,
            )
        }
    }
}
