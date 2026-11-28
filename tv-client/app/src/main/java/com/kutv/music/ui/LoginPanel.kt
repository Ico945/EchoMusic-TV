package com.kutv.music.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kutv.music.ui.theme.*
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import com.kutv.music.direct.KugouSessionState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kutv.music.application.auth.AuthProjection
import com.kutv.music.application.auth.AuthUseCases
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
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            securePolicy = SecureFlagPolicy.SecureOn,
            usePlatformDefaultWidth = false,
        ),
    ) {
        LaunchedEffect(projection?.state, error, account != null) { actionFocusRequester.requestFocus() }
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.78f)),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.width(780.dp).padding(20.dp),
                shape = glassShape,
                colors = SurfaceDefaults.colors(containerColor = glass.base),
            ) {
                val pending = projection
                when {
                    account != null -> AccountContent(account, actionFocusRequester,
                        onLogout = { onLogout(); onDismiss() }, onDismiss = onDismiss)
                    pending?.qrImageDataUrl != null && error == null ->
                        QrContent(pending, actionFocusRequester, onDismiss)
                    else -> LoadingLoginContent(error, actionFocusRequester, { attempt++ }, onDismiss)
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
    Row(
        modifier = Modifier.padding(36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = "酷狗登录二维码",
            modifier = Modifier.size(320.dp).background(Color.White, RoundedCornerShape(18.dp)).padding(10.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("登录酷狗音乐", color = glass.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("使用酷狗概念版 App 扫码", color = glass.secondary, fontSize = 17.sp)
            Text(
                if (state.state == "scanned") "已扫码，请在手机上确认" else "等待扫码",
                color = glass.secondary, fontSize = 16.sp,
            )
            GlassButton(onClick = onDismiss, modifier = Modifier.focusRequester(focusRequester)) {
                Text("取消", color = glass.ink)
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
    Column(
        modifier = Modifier.padding(38.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(state.account.nickname, color = glass.ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(
            if (state.account.membership == "none") "酷狗账号" else "酷狗 ${state.account.membership.uppercase()} 会员",
            color = glass.secondary,
            fontSize = 15.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassButton(onClick = onLogout, modifier = Modifier.focusRequester(focusRequester)) {
                Text("退出登录", color = glass.ink)
            }
            GlassButton(onClick = onDismiss) { Text("完成", color = glass.ink) }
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
        modifier = Modifier.padding(38.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(if (error == null) "正在生成登录二维码…" else "扫码登录", color = glass.ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        error?.let { Text(it, color = glass.accent, fontSize = 14.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (error != null) {
                GlassButton(onClick = onRetry, modifier = Modifier.focusRequester(focusRequester)) {
                    Text("重试", color = glass.ink)
                }
            }
            GlassButton(
                onClick = onDismiss,
                modifier = if (error != null) Modifier else Modifier.focusRequester(focusRequester),
            ) { Text("取消", color = glass.ink) }
        }
    }
}
