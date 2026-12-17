package com.kutv.music.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.application.auth.AuthProjection
import com.kutv.music.application.auth.AuthUseCases
import com.kutv.music.direct.KugouSessionState
import com.kutv.music.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
fun LoginPanel(
    auth: AuthUseCases,
    account: KugouSessionState.LoggedIn?,
    onLogout: () -> Unit,
    onDismiss: () -> Unit,
) {
    val actionFocusRequester = remember { FocusRequester() }
    val owner = LocalLifecycleOwner.current
    var projection by remember { mutableStateOf<AuthProjection?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val openedForLogin = remember { account == null }

    LaunchedEffect(account) { if (!openedForLogin && account == null) onDismiss() }
    if (openedForLogin) {
        DisposableEffect(auth) { onDispose { auth.cancel() } }
        LaunchedEffect(auth, attempt, owner) {
            var started = false
            error = null
            projection = null
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    var result = if (started) auth.current() else auth.beginQr()
                    started = true
                    projection = result
                    while (result.state == "qrPending" || result.state == "scanned") {
                        delay(2_000)
                        result = auth.pollOnce()
                        projection = result
                    }
                    if (result.state == "loggedIn") onDismiss()
                    if (result.state == "expired") error = "二维码已过期，请重新获取"
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = "二维码获取失败，请检查网络后重试"
                }
            }
        }
    }

    TvDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            securePolicy = SecureFlagPolicy.SecureOn,
            usePlatformDefaultWidth = false,
        ),
    ) {
        LaunchedEffect(projection?.state, error, account != null) {
            withFrameNanos { }
            runCatching { actionFocusRequester.requestFocus() }
        }
        Box(
            modifier = Modifier.fillMaxSize().background(glass.scrim),
            contentAlignment = Alignment.Center,
        ) {
            val panelShape = RoundedCornerShape(TvRadius.Dialog)
            Box(
                modifier = Modifier
                    .width(740.dp)
                    .padding(TvSpace.LG)
                    .background(glass.base.copy(alpha = 0.92f), panelShape)
                    .glassSurface(panelShape, selected = true),
            ) {
                val pending = projection
                when {
                    account != null -> AccountContent(
                        state = account,
                        focusRequester = actionFocusRequester,
                        onLogout = { onLogout(); onDismiss() },
                        onDismiss = onDismiss,
                    )
                    pending?.qrImageDataUrl != null && error == null -> QrContent(
                        state = pending,
                        focusRequester = actionFocusRequester,
                        onDismiss = onDismiss,
                    )
                    else -> LoadingLoginContent(
                        error = error,
                        focusRequester = actionFocusRequester,
                        onRetry = { attempt++ },
                        onDismiss = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun QrContent(
    state: AuthProjection,
    focusRequester: FocusRequester,
    onDismiss: () -> Unit,
) {
    val bitmap = remember(state.qrImageDataUrl) {
        val bytes = Base64.decode(requireNotNull(state.qrImageDataUrl).substringAfter(','), Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
    }
    val scanned = state.state == "scanned"
    Row(
        modifier = Modifier.padding(TvSpace.XXL),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TvSpace.XXL),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = "酷狗登录二维码",
            modifier = Modifier
                .size(272.dp)
                .background(Color.White, RoundedCornerShape(TvRadius.LG))
                .padding(TvSpace.SM),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TvSpace.MD)) {
            Text(
                text = "登录酷狗音乐",
                color = glass.ink,
                fontSize = TvType.HeroTitle,
                lineHeight = TvType.HeroTitleLine,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "打开手机「酷狗概念版」App 扫一扫左侧二维码完成授权",
                color = glass.secondary,
                fontSize = 15.sp,
                lineHeight = 21.sp,
            )
            Row(
                modifier = Modifier
                    .background(glass.surfaceQuiet, pillShape)
                    .padding(horizontal = TvSpace.MD, vertical = TvSpace.XS),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TvSpace.XS),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(if (scanned) glass.success else glass.accent, CircleShape)
                )
                Text(
                    text = if (scanned) "已扫码，请在手机上确认" else "等待扫码…",
                    color = if (scanned) glass.success else glass.ink,
                    fontSize = TvType.Body,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(TvSpace.XXS))
            GlassButton(
                onClick = onDismiss,
                modifier = Modifier.focusRequester(focusRequester),
                emphasis = ButtonEmphasis.SECONDARY,
            ) {
                Text("取消", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun AccountContent(
    state: KugouSessionState.LoggedIn,
    focusRequester: FocusRequester,
    onLogout: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmingLogout by remember { mutableStateOf(false) }
    val cancelLogoutFocus = remember { FocusRequester() }

    LaunchedEffect(confirmingLogout) {
        if (confirmingLogout) {
            withFrameNanos { }
            cancelLogoutFocus.requestFocus()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(TvSpace.XXL),
        verticalArrangement = Arrangement.spacedBy(TvSpace.LG),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
        ) {
            if (state.account.avatarUrl != null) {
                AsyncArtwork(state.account.avatarUrl, Modifier.size(64.dp).clip(CircleShape))
            } else {
                Box(
                    Modifier.size(64.dp).background(glass.surfaceRaised, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_nav_user),
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                        tint = glass.ink,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XS)) {
                Text(
                    text = state.account.nickname,
                    color = glass.ink,
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    Modifier
                        .background(glass.surfaceRaised, pillShape)
                        .padding(horizontal = TvSpace.SM, vertical = TvSpace.XXS),
                ) {
                    Text(
                        text = if (state.account.membership == "none") "酷狗账号" else "酷狗 ${state.account.membership.uppercase()} 会员",
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        if (!confirmingLogout) {
            // 默认聚焦安全的「完成」主按钮，防止遥控器查看账号时误触登出
            Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                GlassButton(
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(focusRequester),
                    emphasis = ButtonEmphasis.PRIMARY,
                ) {
                    Text("完成", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                }
                GlassButton(
                    onClick = { confirmingLogout = true },
                    emphasis = ButtonEmphasis.DANGER,
                ) {
                    Text("退出登录", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(TvSpace.MD)) {
                Text(
                    text = "确定要退出当前酷狗账号吗？退出后将清除本机登录凭据。",
                    color = glass.danger,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                    fontWeight = FontWeight.Medium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                    GlassButton(
                        onClick = { confirmingLogout = false },
                        modifier = Modifier.focusRequester(cancelLogoutFocus),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("取消", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(
                        onClick = onLogout,
                        emphasis = ButtonEmphasis.DANGER,
                    ) {
                        Text("确认退出", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingLoginContent(
    error: String?,
    focusRequester: FocusRequester,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(TvSpace.XXL),
        verticalArrangement = Arrangement.spacedBy(TvSpace.MD),
    ) {
        Text(
            text = if (error == null) "正在生成登录二维码…" else "扫码登录",
            color = glass.ink,
            fontSize = TvType.PageTitle,
            lineHeight = TvType.PageTitleLine,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = error ?: "正在连接酷狗授权服务，请稍候",
            color = if (error != null) glass.danger else glass.secondary,
            fontSize = TvType.Body,
            lineHeight = TvType.BodyLine,
        )
        Spacer(Modifier.height(TvSpace.XXS))
        Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
            if (error != null) {
                GlassButton(
                    onClick = onRetry,
                    modifier = Modifier.focusRequester(focusRequester),
                    emphasis = ButtonEmphasis.PRIMARY,
                ) {
                    Text("重试", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                }
            }
            GlassButton(
                onClick = onDismiss,
                modifier = if (error != null) Modifier else Modifier.focusRequester(focusRequester),
                emphasis = ButtonEmphasis.SECONDARY,
            ) {
                Text("取消", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
            }
        }
    }
}
