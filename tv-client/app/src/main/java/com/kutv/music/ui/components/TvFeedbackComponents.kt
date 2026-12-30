package com.kutv.music.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.ui.theme.*

/**
 * 3 柱动态声波指示器。
 * 性能规范：仅在 active == true（可见且播放中）时运行无限循环动画，暂停时静止低柱零开销。
 */
@Composable
fun EqualizerBars(
    active: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    // Read the animated values only during drawing. No row measurement on audio ticks.
    val transition = if (active && LocalWindowInfo.current.isWindowFocused) {
        rememberInfiniteTransition(label = "eq-bars")
    } else null
    @Composable
    fun bar(from: Float, to: Float, ms: Int) = transition?.animateFloat(
        initialValue = from,
        targetValue = to,
        animationSpec = infiniteRepeatable(tween(ms), RepeatMode.Reverse),
        label = "eq-$ms",
    )
    val first = bar(0.28f, 0.92f, 420)
    val second = bar(0.88f, 0.30f, 360)
    val third = bar(0.36f, 0.96f, 490)
    Spacer(modifier.size(12.dp, 14.dp).graphicsLayer().drawBehind {
        val width = size.width / 5f
        fun stroke(x: Float, height: Float) {
            drawLine(
                color, Offset(x, size.height - width / 2),
                Offset(x, size.height * (1f - height)), width,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        }
        stroke(width / 2f, first?.value ?: 0.32f)
        stroke(size.width / 2f, second?.value ?: 0.56f)
        stroke(size.width - width / 2f, third?.value ?: 0.38f)
    })
}

private val LocalShimmerProgress = compositionLocalOf<State<Float>?> { null }

@Composable
private fun rememberShimmerProgress(): State<Float> {
    if (!LocalWindowInfo.current.isWindowFocused) return remember { mutableFloatStateOf(0f) }
    val transition = rememberInfiniteTransition(label = "shimmer")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer-progress",
    )
}

/**
 * 轻量低对比度微光骨架块（纯渐变位移，零 Blur、零帧重组）。
 */
@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = glassShape,
) {
    val colors = glass
    val progress = LocalShimmerProgress.current ?: rememberShimmerProgress()
    val base = colors.surfaceQuiet
    val highlight = if (colors.dark) colors.ink.copy(alpha = 0.11f) else colors.surfaceFocused.copy(alpha = 0.55f)
    Box(
        modifier
            .clip(shape)
            .drawWithCache {
                val brush = Brush.linearGradient(
                    colors = listOf(base, highlight, base),
                    start = Offset(-240f, 0f),
                    end = Offset(0f, 120f),
                )
                onDrawBehind {
                    val shift = -300f + 1200f * progress.value
                    translate(left = shift) {
                        drawRect(brush, topLeft = Offset(-shift, 0f), size = size)
                    }
                }
            },
    )
}

@Composable
fun HomeHeroSkeleton(modifier: Modifier = Modifier) {
    val progress = rememberShimmerProgress()
    CompositionLocalProvider(LocalShimmerProgress provides progress) {
        Row(
            modifier = modifier.fillMaxWidth().height(160.dp),
            horizontalArrangement = Arrangement.spacedBy(TvSpace.LG),
        ) {
            ShimmerBox(Modifier.weight(1.6f).fillMaxHeight(), heroShape)
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                ShimmerBox(Modifier.fillMaxWidth().weight(1f), glassShape)
                ShimmerBox(Modifier.fillMaxWidth().weight(1f), glassShape)
            }
        }
    }
}

@Composable
fun PosterShelfSkeleton(
    title: String,
    count: Int = 5,
    modifier: Modifier = Modifier,
) {
    val progress = rememberShimmerProgress()
    CompositionLocalProvider(LocalShimmerProgress provides progress) {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
            Text(
                text = title,
                color = glass.secondary,
                fontSize = TvType.SectionTitle,
                lineHeight = TvType.SectionTitleLine,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = TvSpace.XS),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = TvSpace.XS),
                horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
            ) {
                repeat(count) {
                    Column(Modifier.width(148.dp), verticalArrangement = Arrangement.spacedBy(TvSpace.XS)) {
                        ShimmerBox(Modifier.size(148.dp), glassShape)
                        ShimmerBox(Modifier.fillMaxWidth(0.78f).height(16.dp), pillShape)
                        ShimmerBox(Modifier.fillMaxWidth(0.52f).height(14.dp), pillShape)
                    }
                }
            }
        }
    }
}

@Composable
fun TrackListSkeleton(
    rows: Int = 6,
    modifier: Modifier = Modifier,
) {
    val progress = rememberShimmerProgress()
    CompositionLocalProvider(LocalShimmerProgress provides progress) {
        Column(
            modifier = modifier.fillMaxWidth().padding(vertical = TvSpace.SM),
            verticalArrangement = Arrangement.spacedBy(TvSpace.XS),
        ) {
            repeat(rows) {
                ShimmerBox(Modifier.fillMaxWidth().height(64.dp), glassShape)
            }
        }
    }
}

/**
 * 统一的空状态 / 错误提示 / 登录引导面板。
 */
@Composable
fun TvStatePanel(
    iconRes: Int,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionModifier: Modifier = Modifier,
) {
    val colors = glass
    Column(
        modifier = modifier.fillMaxSize().padding(TvSpace.XXL),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(64.dp)
                .background(colors.surfaceRaised, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = colors.secondary,
            )
        }
        Spacer(Modifier.height(TvSpace.MD))
        Text(
            text = title,
            color = colors.ink,
            fontSize = TvType.PageTitle,
            lineHeight = TvType.PageTitleLine,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(TvSpace.XS))
        Text(
            text = message,
            color = colors.secondary,
            fontSize = TvType.Body,
            lineHeight = TvType.BodyLine,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(TvSpace.LG))
            GlassButton(
                onClick = onAction,
                modifier = actionModifier,
                emphasis = ButtonEmphasis.PRIMARY,
            ) {
                Text(
                    text = actionLabel,
                    fontSize = TvType.Title,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Apple 极简悬浮玻璃轻提示胶囊，替代手机端系统 Toast。
 * 可挂载于 AppShell 或全屏 Dialog（NowPlayingScreen / NativeMvScreen）顶部。
 */
@Composable
fun TvBannerToast(
    message: String?,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
    topOffset: androidx.compose.ui.unit.Dp = TvSpace.LG,
) {
    var lastText by remember { mutableStateOf("") }
    var lastError by remember { mutableStateOf(false) }
    val hasMessage = !message.isNullOrBlank()
    if (hasMessage) {
        lastText = message!!
        lastError = isError
    }
    if (!hasMessage && lastText.isEmpty()) return

    val colors = glass
    Box(
        modifier = modifier.fillMaxWidth().padding(top = topOffset),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = hasMessage,
            enter = fadeIn(tween(TvMotion.StateFadeMs)) + slideInVertically(tween(TvMotion.StateFadeMs)) { -it / 2 },
            exit = fadeOut(tween(TvMotion.StateFadeMs)) + slideOutVertically(tween(TvMotion.StateFadeMs)) { -it / 2 },
        ) {
            Row(
                modifier = Modifier
                    .background(colors.base.copy(alpha = 0.92f), pillShape)
                    .glassSurface(pillShape, selected = true)
                    .padding(horizontal = TvSpace.LG, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(if (lastError) colors.danger else colors.accent, CircleShape)
                )
                Text(
                    text = lastText,
                    color = colors.ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Immutable
data class TvQuickMenuItem(
    val label: String,
    val emphasized: Boolean = false,
    val onSelect: () -> Unit,
)

@Composable
fun TvQuickActionDialog(
    title: String,
    subtitle: String,
    items: List<TvQuickMenuItem>,
    onDismiss: () -> Unit,
) {
    TvDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
        }
        Box(
            Modifier.fillMaxSize().background(glass.scrim),
            contentAlignment = Alignment.Center,
        ) {
            val shape = dialogShape
            Column(
                Modifier
                    .widthIn(min = 380.dp, max = 500.dp)
                    .padding(TvSpace.LG)
                    .background(glass.base.copy(alpha = 0.94f), shape)
                    .glassSurface(shape, selected = true)
                    .padding(TvSpace.XL),
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Text(
                    text = title,
                    color = glass.ink,
                    fontSize = TvType.SectionTitle,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(TvSpace.XXS))
                items.forEachIndexed { index, item ->
                    GlassButton(
                        onClick = {
                            onDismiss()
                            item.onSelect()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(first) else Modifier),
                        emphasis = if (item.emphasized) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                    ) {
                        Text(
                            text = item.label,
                            fontSize = TvType.Title,
                            fontWeight = if (item.emphasized) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}
