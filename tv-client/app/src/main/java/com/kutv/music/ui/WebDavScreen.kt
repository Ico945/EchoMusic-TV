package com.kutv.music.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.kutv.music.R
import com.kutv.music.application.auth.AndroidQrImageRenderer
import com.kutv.music.ui.components.TrackListSkeleton
import com.kutv.music.ui.components.TrackRow
import com.kutv.music.ui.components.TvQuickActionDialog
import com.kutv.music.ui.components.TvQuickMenuItem
import com.kutv.music.ui.components.TvStatePanel
import com.kutv.music.ui.theme.*
import com.kutv.music.webdav.DriveProtocol
import com.kutv.music.webdav.WebDavAccount
import com.kutv.music.webdav.WebDavDirectoryListing
import com.kutv.music.webdav.WebDavPairingServer
import com.kutv.music.webdav.WebDavUrlPolicy
import com.kutv.music.webdav.normalizeWebDavPath
import com.kutv.music.webdav.parentWebDavPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Base64
import java.util.UUID

@Composable
internal fun WebDavScreen(
    model: NativeMusicViewModel,
    onExitToLibrary: () -> Unit,
) {
    val store = model.webDavStore
    val client = model.webDavClient
    val accounts by store.accounts.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var selectedAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var currentPath by rememberSaveable { mutableStateOf("/") }
    var qrDialogOpen by remember { mutableStateOf(false) }
    var manualDialogOpen by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<WebDavAccount?>(null) }
    var menuAccount by remember { mutableStateOf<WebDavAccount?>(null) }
    var deleteCandidate by remember { mutableStateOf<WebDavAccount?>(null) }

    val activeAccount = accounts.firstOrNull { it.id == selectedAccountId }
    val dialogOpen = qrDialogOpen || manualDialogOpen || menuAccount != null || deleteCandidate != null

    val qrRestoreFocus = remember { FocusRequester() }
    val manualRestoreFocus = remember { FocusRequester() }
    var restoreTarget by remember { mutableStateOf<FocusRequester?>(null) }

    LaunchedEffect(qrDialogOpen, manualDialogOpen, menuAccount, deleteCandidate) {
        if (!dialogOpen && restoreTarget != null) {
            withFrameNanos { }
            runCatching { restoreTarget?.requestFocus() }
            restoreTarget = null
        }
    }

    LaunchedEffect(selectedAccountId, accounts) {
        if (selectedAccountId != null && activeAccount == null) {
            selectedAccountId = null
            currentPath = "/"
        }
    }

    BackHandler(enabled = !dialogOpen) {
        if (activeAccount != null) {
            val parent = parentWebDavPath(currentPath, activeAccount.normalizedRootPath)
            if (parent != null) {
                currentPath = parent
            } else {
                selectedAccountId = null
                currentPath = "/"
            }
        } else {
            onExitToLibrary()
        }
    }

    if (activeAccount != null) {
        WebDavDirectoryView(
            account = activeAccount,
            path = currentPath,
            model = model,
            onNavigateFolder = { nextPath -> currentPath = nextPath },
            onBackToAccounts = {
                selectedAccountId = null
                currentPath = "/"
            },
        )
    } else {
        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().fadingListEdges(),
            contentPadding = browsePadding(),
            verticalArrangement = Arrangement.spacedBy(TvSpace.MD),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XS)) {
                    Text(
                        text = "自定义网盘 (WebDAV / SMB)",
                        color = glass.ink,
                        fontSize = TvType.PageTitle,
                        lineHeight = TvType.PageTitleLine,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "支持家庭 NAS（SMB 共享）、AList / OpenList（挂载阿里云盘、夸克、百度网盘等）、坚果云及 123 云盘",
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                    )
                }
            }

            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassButton(
                        onClick = {
                            restoreTarget = qrRestoreFocus
                            qrDialogOpen = true
                        },
                        modifier = Modifier
                            .focusRequester(qrRestoreFocus)
                            .contentEdges(first = true, entry = true, last = accounts.isEmpty())
                            .testTag("webdav-add-qr"),
                        emphasis = ButtonEmphasis.PRIMARY,
                    ) {
                        Text("手机扫码添加", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(
                        onClick = {
                            editingAccount = null
                            restoreTarget = manualRestoreFocus
                            manualDialogOpen = true
                        },
                        modifier = Modifier
                            .focusRequester(manualRestoreFocus)
                            .contentEdges(last = accounts.isEmpty())
                            .testTag("webdav-add-manual"),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("遥控器手动添加", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                }
            }

            if (accounts.isEmpty()) {
                item {
                    TvStatePanel(
                        iconRes = R.drawable.ic_nas_drive,
                        title = "暂未添加网盘",
                        message = "推荐使用「手机扫码添加」，在同一 Wi-Fi 下用手机直接填写网盘地址与密码，配置加密保存在电视本地。",
                    )
                }
            } else {
                itemsIndexed(accounts, key = { _, item -> item.id }, contentType = { _, _ -> "account" }) { index, account ->
                    val isLast = index == accounts.lastIndex
                    GlassAction(
                        onClick = {
                            currentPath = account.normalizedRootPath
                            selectedAccountId = account.id
                        },
                        onLongClick = { menuAccount = account },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 78.dp)
                            .contentEdges(last = isLast)
                            .testTag("webdav-account-${account.id}"),
                        size = FocusSize.ROW,
                        surfaceStyle = SurfaceStyle.QUIET,
                        shapeOverride = largeShape,
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = TvSpace.LG, vertical = TvSpace.MD),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(TvSpace.MD),
                        ) {
                            Box(
                                Modifier
                                    .size(46.dp)
                                    .background(glass.accent.copy(alpha = 0.14f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_nas_drive),
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                    tint = glass.accent,
                                )
                            }
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = account.name,
                                    color = glass.ink,
                                    fontSize = TvType.Title,
                                    lineHeight = TvType.TitleLine,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${account.protocol.name}  ·  ${account.normalizedBaseUrl}  ·  目录 ${account.normalizedRootPath}",
                                    color = glass.secondary,
                                    fontSize = TvType.Body,
                                    lineHeight = TvType.BodyLine,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "长按管理",
                                color = glass.tertiary,
                                fontSize = TvType.Body,
                            )
                        }
                    }
                }
            }
        }
    }

    if (qrDialogOpen) {
        WebDavQrPairingDialog(
            model = model,
            onDismiss = { qrDialogOpen = false },
            onSwitchToManual = {
                qrDialogOpen = false
                editingAccount = null
                manualDialogOpen = true
            },
            onSaved = { account ->
                qrDialogOpen = false
                model.notifyUser("已添加网盘：${account.name}")
            },
        )
    }

    if (manualDialogOpen) {
        WebDavManualConfigDialog(
            initial = editingAccount,
            model = model,
            onDismiss = {
                manualDialogOpen = false
                editingAccount = null
            },
            onSaved = { account ->
                manualDialogOpen = false
                editingAccount = null
                model.notifyUser("已保存网盘：${account.name}")
            },
        )
    }

    val managing = menuAccount
    if (managing != null) {
        TvQuickActionDialog(
            title = managing.name,
            subtitle = managing.normalizedBaseUrl,
            items = listOf(
                TvQuickMenuItem("打开浏览", emphasized = true) {
                    currentPath = managing.normalizedRootPath
                    selectedAccountId = managing.id
                },
                TvQuickMenuItem("测试连接") {
                    scope.launch {
                        client.testConnection(managing).fold(
                            onSuccess = { model.notifyUser("连接正常：${managing.name}") },
                            onFailure = { err -> model.notifyUser(err.message ?: "连接失败") },
                        )
                    }
                },
                TvQuickMenuItem("编辑配置") {
                    editingAccount = managing
                    manualDialogOpen = true
                },
                TvQuickMenuItem("删除网盘") {
                    deleteCandidate = managing
                },
            ),
            onDismiss = { menuAccount = null },
        )
    }

    val removing = deleteCandidate
    if (removing != null) {
        TvQuickActionDialog(
            title = "删除「${removing.name}」？",
            subtitle = "仅移除电视上的连接配置，不会删除网盘内的文件",
            items = listOf(
                TvQuickMenuItem("确认删除", emphasized = true) {
                    store.delete(removing.id)
                    model.notifyUser("已删除网盘：${removing.name}")
                },
                TvQuickMenuItem("取消") {},
            ),
            onDismiss = { deleteCandidate = null },
        )
    }
}

@Composable
private fun WebDavDirectoryView(
    account: WebDavAccount,
    path: String,
    model: NativeMusicViewModel,
    onNavigateFolder: (String) -> Unit,
    onBackToAccounts: () -> Unit,
) {
    var reloadKey by remember(account.id, path) { mutableIntStateOf(0) }
    var loading by remember(account.id, path) { mutableStateOf(true) }
    var error by remember(account.id, path) { mutableStateOf<String?>(null) }
    var listing by remember(account.id, path) { mutableStateOf<WebDavDirectoryListing?>(null) }

    LaunchedEffect(account.id, path, reloadKey) {
        loading = true
        error = null
        model.webDavClient.listDirectory(account, path).fold(
            onSuccess = { result ->
                listing = result
                loading = false
            },
            onFailure = { err ->
                error = err.message ?: "目录读取失败"
                loading = false
            },
        )
    }

    val tracks = remember(account, listing) {
        listing?.let { model.webDavClient.toTracks(account, it) }.orEmpty()
    }
    val parent = parentWebDavPath(path, account.normalizedRootPath)
    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().fadingListEdges(),
        contentPadding = browsePadding(),
        verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(TvSpace.XS)) {
                Text(
                    text = account.name,
                    color = glass.ink,
                    fontSize = TvType.PageTitle,
                    lineHeight = TvType.PageTitleLine,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "当前目录：$path",
                    color = glass.secondary,
                    fontSize = TvType.Body,
                    lineHeight = TvType.BodyLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(TvSpace.SM),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (parent != null) {
                    GlassButton(
                        onClick = { onNavigateFolder(parent) },
                        modifier = Modifier.contentEdges(first = true, entry = true),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("返回上级", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                } else {
                    GlassButton(
                        onClick = onBackToAccounts,
                        modifier = Modifier.contentEdges(first = true, entry = true),
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("网盘列表", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                }
                if (tracks.isNotEmpty()) {
                    GlassButton(
                        onClick = {
                            model.rememberTracks(tracks)
                            model.playAll(tracks)
                        },
                        emphasis = ButtonEmphasis.PRIMARY,
                    ) {
                        Text("播放全部 (${tracks.size})", fontSize = TvType.Title, fontWeight = FontWeight.SemiBold)
                    }
                }
                GlassButton(
                    onClick = { reloadKey++ },
                    emphasis = ButtonEmphasis.SECONDARY,
                ) {
                    Text("刷新", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                }
            }
        }

        when {
            loading -> item { TrackListSkeleton(rows = 6) }
            error != null -> item {
                TvStatePanel(
                    iconRes = R.drawable.ic_nas_drive,
                    title = "无法读取目录",
                    message = error.orEmpty(),
                    actionLabel = "重试",
                    onAction = { reloadKey++ },
                    actionModifier = Modifier.contentEdges(last = true),
                )
            }
            listing != null && listing!!.folders.isEmpty() && tracks.isEmpty() -> item {
                TvStatePanel(
                    iconRes = R.drawable.ic_folder,
                    title = "当前目录没有音频文件",
                    message = "支持 FLAC、MP3、M4A、AAC、WAV、OGG、OPUS、APE 等格式；同目录同名 .lrc 会自动加载歌词。",
                )
            }
            else -> {
                val folders = listing?.folders.orEmpty()
                itemsIndexed(folders, key = { _, folder -> "dir:${folder.remotePath}" }, contentType = { _, _ -> "folder" }) { index, folder ->
                    val isLast = tracks.isEmpty() && index == folders.lastIndex
                    GlassAction(
                        onClick = { onNavigateFolder(folder.remotePath) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .contentEdges(last = isLast),
                        size = FocusSize.TRACK,
                        surfaceStyle = SurfaceStyle.QUIET,
                        shapeOverride = glassShape,
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = TvSpace.MD, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(TvSpace.SM),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_folder),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                tint = glass.accent,
                            )
                            Text(
                                text = folder.name,
                                color = glass.ink,
                                fontSize = TvType.Title,
                                lineHeight = TvType.TitleLine,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "打开",
                                color = glass.tertiary,
                                fontSize = TvType.Body,
                            )
                        }
                    }
                }
                itemsIndexed(tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
                    val isLast = index == tracks.lastIndex
                    TrackRow(
                        index = index,
                        track = track,
                        modifier = Modifier.contentEdges(last = isLast),
                        onClick = {
                            model.rememberTracks(tracks)
                            model.play(track, tracks)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WebDavQrPairingDialog(
    model: NativeMusicViewModel,
    onDismiss: () -> Unit,
    onSwitchToManual: () -> Unit,
    onSaved: (WebDavAccount) -> Unit,
) {
    var pairingUrl by remember { mutableStateOf<String?>(null) }
    var startError by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    val latestOnSaved by rememberUpdatedState(onSaved)
    val closeFocus = remember { FocusRequester() }

    DisposableEffect(Unit) {
        val server = WebDavPairingServer(
            webDavClient = model.webDavClient,
            accountStore = model.webDavStore,
            onSaved = { account ->
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    latestOnSaved(account)
                }
            },
        )
        server.start().fold(
            onSuccess = { url ->
                pairingUrl = url
                qrBitmap = decodeDataUriBitmap(runCatching { AndroidQrImageRenderer.render(url) }.getOrNull())
            },
            onFailure = { error ->
                startError = error.message ?: "无法启动局域网扫码服务"
            },
        )
        onDispose { server.close() }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { closeFocus.requestFocus() }
    }

    TvDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(glass.scrim),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(TvRadius.Dialog)
            Row(
                Modifier
                    .widthIn(min = 600.dp, max = 780.dp)
                    .padding(TvSpace.LG)
                    .background(glass.base.copy(alpha = 0.96f), shape)
                    .glassSurface(shape, selected = true)
                    .padding(TvSpace.XL),
                horizontalArrangement = Arrangement.spacedBy(TvSpace.XL),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(220.dp)
                        .clip(RoundedCornerShape(TvRadius.MD))
                        .background(Color.White)
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val bitmap = qrBitmap
                    when {
                        bitmap != null -> Image(
                            bitmap = bitmap,
                            contentDescription = "手机扫码配置网盘二维码",
                            modifier = Modifier.fillMaxSize(),
                        )
                        startError != null -> Text(
                            text = "无法生成二维码",
                            color = Color(0xFF333333),
                            fontSize = TvType.Body,
                        )
                        else -> Text(
                            text = "正在生成…",
                            color = Color(0xFF333333),
                            fontSize = TvType.Body,
                        )
                    }
                }

                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
                ) {
                    Text(
                        text = "手机扫码添加网盘",
                        color = glass.ink,
                        fontSize = TvType.SectionTitle,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (startError != null) {
                            startError.orEmpty()
                        } else {
                            "1. 确保手机与电视连接同一个 Wi-Fi\n2. 使用手机相机或浏览器扫描左侧二维码\n3. 在手机上填写 WebDAV 地址与密码，测试通过后自动保存到电视"
                        },
                        color = glass.secondary,
                        fontSize = TvType.Body,
                        lineHeight = 22.sp,
                    )
                    pairingUrl?.let { url ->
                        Text(
                            text = url.substringBefore("?"),
                            color = glass.accent,
                            fontSize = TvType.Body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(TvSpace.XS))
                    Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                        GlassButton(
                            onClick = onSwitchToManual,
                            modifier = Modifier.focusRequester(closeFocus),
                            emphasis = ButtonEmphasis.PRIMARY,
                        ) {
                            Text("改用遥控器填写", fontSize = TvType.Body, fontWeight = FontWeight.SemiBold)
                        }
                        GlassButton(
                            onClick = onDismiss,
                            emphasis = ButtonEmphasis.SECONDARY,
                        ) {
                            Text("关闭", fontSize = TvType.Body, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebDavManualConfigDialog(
    initial: WebDavAccount?,
    model: NativeMusicViewModel,
    onDismiss: () -> Unit,
    onSaved: (WebDavAccount) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var protocol by remember { mutableStateOf(initial?.protocol ?: DriveProtocol.WEBDAV) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var baseUrl by remember { mutableStateOf(initial?.normalizedBaseUrl.orEmpty()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var password by remember { mutableStateOf(initial?.password.orEmpty()) }
    var rootPath by remember { mutableStateOf(initial?.normalizedRootPath ?: "/") }
    var testing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val saveFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { saveFocus.requestFocus() }
    }

    TvDialog(
        onDismissRequest = { if (!testing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(glass.scrim),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(TvRadius.Dialog)
            Column(
                Modifier
                    .widthIn(min = 520.dp, max = 660.dp)
                    .heightIn(max = 600.dp)
                    .padding(TvSpace.LG)
                    .background(glass.base.copy(alpha = 0.96f), shape)
                    .glassSurface(shape, selected = true)
                    .verticalScroll(rememberScrollState())
                    .padding(TvSpace.XL),
                verticalArrangement = Arrangement.spacedBy(TvSpace.SM),
            ) {
                Text(
                    text = if (initial == null) "手动添加网盘 / NAS" else "编辑网盘 / NAS",
                    color = glass.ink,
                    fontSize = TvType.SectionTitle,
                    fontWeight = FontWeight.Bold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.XS)) {
                    GlassButton(
                        onClick = { protocol = DriveProtocol.WEBDAV },
                        emphasis = if (protocol == DriveProtocol.WEBDAV) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                    ) {
                        Text("WebDAV", fontSize = TvType.Body)
                    }
                    GlassButton(
                        onClick = { protocol = DriveProtocol.SMB },
                        emphasis = if (protocol == DriveProtocol.SMB) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                    ) {
                        Text("SMB (NAS)", fontSize = TvType.Body)
                    }
                    GlassButton(
                        onClick = {
                            protocol = DriveProtocol.SMB
                            if (name.isBlank()) name = "家庭 NAS"
                            baseUrl = "192.168.1.20:445"
                            rootPath = "/音乐"
                        },
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("NAS 模板", fontSize = TvType.Body)
                    }
                    GlassButton(
                        onClick = {
                            protocol = DriveProtocol.WEBDAV
                            if (name.isBlank()) name = "坚果云"
                            baseUrl = "https://dav.jianguoyun.com/dav"
                            rootPath = "/"
                        },
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("坚果云", fontSize = TvType.Body)
                    }
                }
                TvDialogInputField("名称", name, { name = it }, "例如：家庭 NAS")
                TvDialogInputField(
                    if (protocol == DriveProtocol.SMB) "NAS 地址（IP 或 smb://IP:445）" else "WebDAV 地址",
                    baseUrl,
                    { baseUrl = it },
                    if (protocol == DriveProtocol.SMB) "192.168.x.x:445" else "http://192.168.x.x:5244/dav",
                )
                TvDialogInputField("用户名（可留空）", username, { username = it }, "账号")
                TvDialogInputField("密码 / 应用密码", password, { password = it }, "密码", isPassword = true)
                TvDialogInputField("起始音乐目录", rootPath, { rootPath = it }, if (protocol == DriveProtocol.SMB) "/音乐" else "/")

                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        color = Color(0xFFFF8A80),
                        fontSize = TvType.Body,
                        lineHeight = TvType.BodyLine,
                    )
                }

                Spacer(Modifier.height(TvSpace.XS))
                Row(horizontalArrangement = Arrangement.spacedBy(TvSpace.SM)) {
                    GlassButton(
                        onClick = {
                            if (testing) return@GlassButton
                            val validatedUrl = WebDavUrlPolicy.validateBaseUrl(baseUrl, protocol).getOrElse { err ->
                                errorMessage = err.message ?: "地址无效"
                                return@GlassButton
                            }
                            val account = WebDavAccount(
                                id = initial?.id ?: UUID.randomUUID().toString(),
                                name = name.trim().ifBlank { if (protocol == DriveProtocol.SMB) "家庭 NAS" else "我的网盘" },
                                baseUrl = validatedUrl,
                                username = username.trim(),
                                password = password,
                                rootPath = normalizeWebDavPath(rootPath),
                                protocol = protocol,
                            )
                            testing = true
                            errorMessage = null
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    model.webDavClient.testConnection(account)
                                }
                                testing = false
                                result.fold(
                                    onSuccess = {
                                        model.webDavStore.upsert(account)
                                        onSaved(account)
                                    },
                                    onFailure = { err ->
                                        errorMessage = err.message ?: "连接失败，请检查配置"
                                    },
                                )
                            }
                        },
                        modifier = Modifier.focusRequester(saveFocus),
                        emphasis = ButtonEmphasis.PRIMARY,
                    ) {
                        Text(
                            text = if (testing) "正在测试…" else "测试并保存",
                            fontSize = TvType.Title,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    GlassButton(
                        onClick = { if (!testing) onDismiss() },
                        emphasis = ButtonEmphasis.SECONDARY,
                    ) {
                        Text("取消", fontSize = TvType.Title, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun TvDialogInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isPassword: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            color = glass.secondary,
            fontSize = TvType.Body,
        )
        val fieldShape = RoundedCornerShape(TvRadius.SM)
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .clip(fieldShape)
                .background(glass.surfaceRaised)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) glass.accent else glass.hairline,
                    shape = fieldShape,
                )
                .padding(horizontal = TvSpace.MD, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = glass.tertiary,
                    fontSize = TvType.Body,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = glass.ink,
                    fontSize = TvType.Body,
                ),
                cursorBrush = SolidColor(glass.accent),
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionDown -> {
                                focusManager.moveFocus(FocusDirection.Down)
                                true
                            }
                            Key.DirectionUp -> {
                                focusManager.moveFocus(FocusDirection.Up)
                                true
                            }
                            else -> false
                        }
                    },
            )
        }
    }
}

private fun decodeDataUriBitmap(dataUri: String?): ImageBitmap? {
    if (dataUri.isNullOrBlank()) return null
    val base64 = dataUri.substringAfter("base64,", "")
    if (base64.isEmpty()) return null
    return runCatching {
        val bytes = Base64.getDecoder().decode(base64)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}
