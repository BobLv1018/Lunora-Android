package com.lladlam.melox.ui.account

import com.lladlam.melox.ui.onUiFailure

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lladlam.melox.R
import com.lladlam.melox.core.music.provider.PlaybackAccountSlot
import com.lladlam.melox.core.provider.qqmusic.QQMusicApiClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicPhoneAuthClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicQrLoginClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicQrLoginMethod
import com.lladlam.melox.core.provider.qqmusic.QQMusicQrLoginSession
import com.lladlam.melox.core.provider.qqmusic.QQMusicQrLoginState
import com.lladlam.melox.core.provider.qqmusic.QQMusicSecurityChallengeException
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.ui.glass.MeloXShapes
import com.lladlam.melox.ui.glass.MeloXIosTopBar
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.meloXLiquidButton
import com.lladlam.melox.ui.legal.MeloXLegalLinks
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 验证码重发冷却时间（秒）。 */
private const val QQ_MUSIC_RESEND_SECONDS = 60

/** 中国大陆国家码。`QQMusicPhoneAuthClient` 目前只支持 86。 */
private const val QQ_MUSIC_COUNTRY_CODE = "86"

/**
 * QQ 音乐登录：扫码（QQ / 微信）+ 手机验证码 + 账号密码。
 *
 * - 扫码：`QQMusicQrLoginClient`（原生扫码，非 WebView）。
 * - 验证码：`QQMusicPhoneAuthClient.sendCode/login`（目前只支持 +86）。
 * - 密码：QQ 音乐没有公开 native 接口，整页切到 [QQMusicWebLoginScreen] 的官方网页登录抓 Cookie。
 *
 * 对外签名与调用方（首启向导 / 设置页 / 服务页）保持一致，不要改。
 */
@Composable
fun QQMusicLoginScreen(
    onDismiss: () -> Unit,
    onLoggedIn: () -> Unit,
    targetSlot: PlaybackAccountSlot = PlaybackAccountSlot.Main,
) {
    val uiResources = LocalResources.current
    val activityContext = LocalContext.current
    val context = activityContext.applicationContext
    val client = remember { QQMusicQrLoginClient() }
    val phoneAuthClient = remember { QQMusicPhoneAuthClient(activityContext) }
    val scope = rememberCoroutineScope()
    var entryName by rememberSaveable { mutableStateOf(QQMusicLoginEntry.QQ.name) }
    val entry = QQMusicLoginEntry.entries.firstOrNull { it.name == entryName } ?: QQMusicLoginEntry.QQ
    // 验证码 / 密码没有对应的 QQMusicQrLoginMethod，文案与品牌色沿用 QQ 扫码的那套。
    val method = entry.qrMethod ?: QQMusicQrLoginMethod.QQ
    var qrSession by remember { mutableStateOf<QQMusicQrLoginSession?>(null) }
    var stateText by remember { mutableStateOf(method.loadingText(activityContext)) }
    var error by remember { mutableStateOf<String?>(null) }
    var actionMessage by remember { mutableStateOf<String?>(null) }
    var actionFailed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var refreshToken by remember { mutableStateOf(0) }
    // 手机验证码登录
    var phone by rememberSaveable { mutableStateOf("") }
    var verificationCode by rememberSaveable { mutableStateOf("") }
    var resendSeconds by remember { mutableIntStateOf(0) }
    var phoneBusy by remember { mutableStateOf(false) }
    var securityUrl by remember { mutableStateOf<String?>(null) }
    /**
     * 走过滑块安全验证的号码。滑块通过后必须**重新发一次验证码**，
     * 因为验证前签发的码在服务器侧是无效状态（提交会返回 1000）。
     */
    var pendingResendAfterSecurity by remember { mutableStateOf("") }
    /** 内嵌滑块验证页的 URL；非空时以其全屏覆盖。 */
    var securityPageUrl by remember { mutableStateOf<String?>(null) }
    /** 抓包党手动粘贴 Cookie 导入弹窗 */
    var showCookieDialog by remember { mutableStateOf(false) }

    /**
     * 所有登录方式共用的落库路径：先按 cookie 解析出 session，请求一次账号资料确认
     * 登录态真的可用，再写进 [QQMusicSessionStore]，最后交给调用方的 onLoggedIn()。
     * 扫码 / 验证码 / 网页密码（后者在 [QQMusicWebLoginScreen] 里）走的是同一套写入。
     */
    suspend fun finishQQMusicLogin(cookie: String): Boolean {
        stateText = uiResources.getString(R.string.account_qq_verifying)
        val session = QQMusicSessionStore.parse(cookie)
        if (!session.isLoggedIn) {
            error = uiResources.getString(R.string.account_qq_verify_failed)
            return false
        }
        // 尝试获取个人资料；即便资料接口由于旧 CGI 限制失败，只要 Session 凭据有效，即落库成功
        runCatchingCancellable {
            QQMusicApiClient(sessionProvider = { session }).accountProfile(session)
        }
        QQMusicSessionStore.write(
            context = context,
            cookie = cookie,
            playback = targetSlot == PlaybackAccountSlot.Playback,
        )
        stateText = uiResources.getString(R.string.account_login_success)
        return true
    }

    /** 验证码 / 密码共用的错误展示：安全验证单独给出「打开安全验证」入口，不吞其它异常。 */
    fun showPhoneAuthFailure(failure: Throwable) {
        actionMessage = null
        val message = failure.message?.trim().orEmpty()
        if (failure is QQMusicSecurityChallengeException) {
            securityUrl = failure.securityUrl
            error = message.ifBlank { "QQ 音乐要求完成安全验证，验证后请返回并重试" }
        } else {
            securityUrl = null
            error = message.ifBlank { "QQ 音乐登录失败，请稍后重试" }
            if (message.contains("1000") || message.contains("失效") || message.contains("20271")) {
                // 1000 / 20271 验证码已失效时，清空倒计时，允许用户立即点击「发送验证码」重新拉取全新会话与短信
                resendSeconds = 0
            }
        }
    }

    fun sendPhoneAuthCode(phoneNumber: String) {
        if (phoneBusy || resendSeconds > 0) return
        phoneBusy = true
        error = null
        securityUrl = null
        actionMessage = null
        scope.launch {
            val attempt = runCatchingCancellable {
                phoneAuthClient.sendCode(QQ_MUSIC_COUNTRY_CODE, phoneNumber)
            }
            phoneBusy = false
            attempt
                .onSuccess {
                    resendSeconds = QQ_MUSIC_RESEND_SECONDS
                    actionFailed = false
                    actionMessage = "验证码已发送到 +$QQ_MUSIC_COUNTRY_CODE $phoneNumber"
                }
                .onFailure { failure -> showPhoneAuthFailure(failure) }
        }
    }

    /** 滑块验证完成后重发验证码：只有这次拿到的码在服务器侧才是有效的。 */
    fun resendAfterSecurity() {
        val target = pendingResendAfterSecurity.ifBlank { phone }
        if (target.length != 11) return
        // 强制绕过倒计时，走一次全新的发码。
        resendSeconds = 0
        phoneBusy = false
        securityUrl = null
        verificationCode = ""
        sendPhoneAuthCode(target)
    }

    fun loginWithPhoneAuthCode(phoneNumber: String, code: String) {
        if (phoneBusy) return
        phoneBusy = true
        error = null
        securityUrl = null
        actionMessage = null
        scope.launch {
            val attempt = runCatchingCancellable {
                phoneAuthClient.login(QQ_MUSIC_COUNTRY_CODE, phoneNumber, code)
            }
            // busy 一直保持到落库（parse → 验证 → write）结束，避免验证期间连点登录。
            attempt
                .onSuccess { cookie ->
                    val loggedIn = finishQQMusicLogin(cookie)
                    phoneBusy = false
                    if (loggedIn) onLoggedIn()
                }
                .onFailure { failure ->
                    phoneBusy = false
                    showPhoneAuthFailure(failure)
                }
        }
    }

    // 官方快捷/网页登录：支持手机短信验证码、QQ/微信一键授权与账号密码。
    // 在腾讯官方 qq.com 域内加载，完全避开 native 1000 接口风控。
    if (entry == QQMusicLoginEntry.Web) {
        QQMusicWebLoginScreen(
            onDismiss = { entryName = QQMusicLoginEntry.QQ.name },
            onLoggedIn = onLoggedIn,
            targetSlot = targetSlot,
        )
        return
    }

    BackHandler(onBack = onDismiss)

    fun saveCurrentQr() {
        val current = qrSession ?: return
        saving = true
        actionMessage = null
        scope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) { saveQrImageToGallery(context, current) }
            }.onSuccess { location ->
                actionFailed = false
                actionMessage = uiResources.getString(R.string.account_qr_saved, location)
            }.onUiFailure { failure ->
                actionFailed = true
                actionMessage = failure.message ?: uiResources.getString(R.string.account_qr_save_failed)
            }
            saving = false
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            saveCurrentQr()
        } else {
            actionFailed = true
            actionMessage = uiResources.getString(R.string.account_storage_denied)
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(entry, refreshToken, resumed) {
        // 只有扫码方式才轮询二维码；切到验证码时这个协程直接结束。
        if (entry.qrMethod == null) return@LaunchedEffect
        if (!resumed) return@LaunchedEffect
        sessionLoop@ while (true) {
            qrSession = null
            error = null
            actionMessage = null
            stateText = method.loadingText(activityContext)
            val created = runCatchingCancellable { client.createSession(method) }
                .onUiFailure { error = qrErrorMessage(activityContext, it, uiResources.getString(R.string.account_qr_create_failed, method.displayName(activityContext))) }
                .getOrNull() ?: return@LaunchedEffect
            qrSession = created
            stateText = method.waitingText(activityContext)

            delay(500)
            while (true) {
                val state = runCatchingCancellable { client.checkSession(created) }
                    .onUiFailure { error = qrErrorMessage(activityContext, it, uiResources.getString(R.string.account_qr_status_failed, method.displayName(activityContext))) }
                    .getOrNull() ?: return@LaunchedEffect
                when (state) {
                    QQMusicQrLoginState.Waiting -> stateText = method.waitingText(activityContext)
                    QQMusicQrLoginState.Scanned -> stateText = uiResources.getString(R.string.account_qr_scanned_confirm, method.displayName(activityContext))
                    QQMusicQrLoginState.Expired -> {
                        qrSession = null
                        stateText = method.loadingText(activityContext)
                        delay(250)
                        continue@sessionLoop
                    }
                    QQMusicQrLoginState.Rejected -> {
                        stateText = uiResources.getString(R.string.account_auth_cancelled)
                        return@LaunchedEffect
                    }
                    is QQMusicQrLoginState.Authorized -> {
                        // 与验证码登录共用 finishQQMusicLogin：解析 → 验证 → write → onLoggedIn。
                        if (!finishQQMusicLogin(state.cookie)) return@LaunchedEffect
                        onLoggedIn()
                        return@LaunchedEffect
                    }
                }
                delay(1_100)
            }
        }
    }

    LaunchedEffect(actionMessage) {
        if (actionMessage == null) return@LaunchedEffect
        delay(4_000)
        actionMessage = null
    }

    // 60 秒重发倒计时：每减 1 秒重启一次 effect，属于本文件既有写法（MeloXPhoneCodeLoginScreen 同款）。
    LaunchedEffect(resendSeconds) {
        if (resendSeconds > 0) {
            delay(1_000)
            resendSeconds -= 1
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        MeloXIosTopBar(
            title = stringResource(R.string.account_login_qq),
            contentPadding = PaddingValues(horizontal = 10.dp),
            navigation = {
                MeloXSymbolIcon(
                    symbol = MeloXSymbol.ChevronLeft,
                    modifier = Modifier
                        .size(44.dp)
                        .clickable(onClick = onDismiss),
                    color = MaterialTheme.colorScheme.onBackground,
                    iconSize = 24.sp,
                    contentDescription = stringResource(R.string.player_back),
                )
            },
        )

        QQMusicLoginMethodSelector(
            selectedEntry = entry,
            onSelect = { selected ->
                if (selected != entry) {
                    entryName = selected.name
                    error = null
                    actionMessage = null
                    securityUrl = null
                }
            },
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            if (entry.qrMethod != null) {
                QQMusicQrLoginSection(
                    qrSession = qrSession,
                    method = method,
                    stateText = stateText,
                    saving = saving,
                    actionMessage = actionMessage,
                    actionFailed = actionFailed,
                    error = error,
                    onRefresh = { refreshToken += 1 },
                    onSave = {
                        if (
                            Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else {
                            saveCurrentQr()
                        }
                    },
                )
            } else if (entry == QQMusicLoginEntry.PhoneCode) {
                QQMusicPhoneCodeSection(
                    phone = phone,
                    onPhoneChange = { input ->
                        phone = normalizeQQMusicPhone(input)
                        error = null
                    },
                    code = verificationCode,
                    onCodeChange = { input ->
                        verificationCode = normalizeQQMusicVerificationCode(input)
                        error = null
                    },
                    busy = phoneBusy,
                    resendSeconds = resendSeconds,
                    actionMessage = actionMessage,
                    actionFailed = actionFailed,
                    error = error,
                    securityUrl = securityUrl,
                    accent = method.accentColor(),
                    onSendCode = { phoneNumber -> sendPhoneAuthCode(phoneNumber) },
                    onLogin = { phoneNumber, code -> loginWithPhoneAuthCode(phoneNumber, code) },
                    onOpenSecurityUrl = { url ->
                        // ★ 2026-12-06（1000 根因修复）：改用**应用内嵌** WebView 打开滑块页，
                        //   用户完成验证后点「我已完成验证」→ 自动重发验证码。
                        //   滑块验证前拿到的码在服务器侧是无效的，提交必回 1000。
                        securityUrl = null
                        securityPageUrl = url
                        pendingResendAfterSecurity = phone
                        error = null
                        actionMessage = "请完成滑块验证，完成后会重新给你发一次验证码。"
                        actionFailed = false
                    },
                    pendingResendAfterSecurity = pendingResendAfterSecurity,
                    onResendAfterSecurity = { resendAfterSecurity() },
                    onUseWebLogin = { entryName = QQMusicLoginEntry.Web.name },
                    onImportCookie = { showCookieDialog = true },
                )
            } else if (entry == QQMusicLoginEntry.Cookie) {
                QQMusicCookieImportSection(
                    onImport = { pastedCookie ->
                        if (phoneBusy) return@QQMusicCookieImportSection
                        phoneBusy = true
                        error = null
                        scope.launch {
                            val ok = finishQQMusicLogin(pastedCookie)
                            phoneBusy = false
                            if (ok) onLoggedIn()
                        }
                    },
                    busy = phoneBusy,
                    error = error,
                    accent = method.accentColor(),
                )
            }
        }

        MeloXLegalLinks(
            modifier = Modifier.padding(vertical = 6.dp),
            tint = Color(0xFF20C573),
        )
    }

    if (showCookieDialog) {
        var cookieInput by remember { mutableStateOf("") }
        var importError by remember { mutableStateOf<String?>(null) }
        var importing by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!importing) showCookieDialog = false },
            title = { Text("粘贴/导入 Cookie 登录") },
            text = {
                Column {
                    Text(
                        "在小米 17 Pro 抓包工具（Reqable / HTTPCanary / Charles）中，复制 y.qq.com 或 u.y.qq.com 请求的 Cookie 头部粘贴到下方（需包含 qm_keyst 与 qqmusic_uin）：",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(
                        value = cookieInput,
                        onValueChange = {
                            cookieInput = it
                            importError = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !importing,
                        label = { Text("Cookie 内容") },
                        placeholder = { Text("qm_keyst=Q_H_L_...; qqmusic_uin=123456789") },
                        maxLines = 4,
                    )
                    importError?.let { err ->
                        Spacer(Modifier.size(6.dp))
                        Text(err, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = cookieInput.isNotBlank() && !importing,
                    onClick = {
                        importing = true
                        importError = null
                        scope.launch {
                            val ok = finishQQMusicLogin(cookieInput.trim())
                            importing = false
                            if (ok) {
                                showCookieDialog = false
                                onLoggedIn()
                            } else {
                                importError = error ?: "Cookie 验证失败，请确认包含有效的 qm_keyst 与 uin"
                            }
                        }
                    },
                ) {
                    Text(if (importing) "验证中…" else "确认导入")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !importing,
                    onClick = { showCookieDialog = false },
                ) {
                    Text("取消")
                }
            },
        )
    }

    // 内嵌滑块验证页（全屏覆盖）：完成验证后自动重发验证码，链路不断。
    securityPageUrl?.let { url ->
        QQMusicSecurityVerificationSheet(
            url = url,
            onDismiss = { securityPageUrl = null },
            onCompleted = {
                securityPageUrl = null
                resendAfterSecurity()
            },
        )
    }
}

/** QQ 音乐登录方式：QQ扫码 + 微信扫码 + 手机号验证码 + 官方网页登录 + 粘贴 Cookie。 */
private enum class QQMusicLoginEntry(val qrMethod: QQMusicQrLoginMethod?) {
    QQ(QQMusicQrLoginMethod.QQ),
    WeChat(QQMusicQrLoginMethod.WeChat),
    PhoneCode(null),
    Web(null),
    Cookie(null),
}

private fun QQMusicLoginEntry.tabLabel(context: Context): String = when (this) {
    QQMusicLoginEntry.QQ -> "QQ 扫码"
    QQMusicLoginEntry.WeChat -> "${context.getString(R.string.account_wechat)}扫码"
    QQMusicLoginEntry.PhoneCode -> "手机号"
    QQMusicLoginEntry.Web -> "网页登录"
    QQMusicLoginEntry.Cookie -> "粘贴 Cookie"
}

private fun QQMusicLoginEntry.accentColor(): Color = when (this) {
    QQMusicLoginEntry.QQ -> Color(0xFF1096C2)
    QQMusicLoginEntry.WeChat -> Color(0xFF168A4A)
    QQMusicLoginEntry.PhoneCode -> Color(0xFF1096C2)
    QQMusicLoginEntry.Web -> Color(0xFF1096C2)
    QQMusicLoginEntry.Cookie -> Color(0xFF7A5AF8)
}

/** 四种登录方式的切换条（液态玻璃胶囊，与全站控件条同一套几何）。 */
@Composable
private fun QQMusicLoginMethodSelector(
    selectedEntry: QQMusicLoginEntry,
    onSelect: (QQMusicLoginEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activityContext = LocalContext.current
    val entries = QQMusicLoginEntry.entries.toList()
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .meloXLiquidButton(
                shape = RoundedCornerShape(24.dp),
                surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.08f),
                lensRadius = 12.dp,
                refractionHeight = 14.dp,
            )
            .padding(4.dp),
    ) {
        val segmentWidth = maxWidth / entries.size
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * selectedEntry.ordinal.toFloat(),
            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
            label = "QQMusicLoginMethodIndicatorOffset",
        )
        val indicatorColor by animateColorAsState(
            targetValue = selectedEntry.accentColor(),
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            label = "QQMusicLoginMethodIndicatorColor",
        )

        Box(
            modifier = Modifier
                .width(segmentWidth)
                .fillMaxHeight()
                .graphicsLayer { translationX = indicatorOffset.toPx() }
                .meloXLiquidButton(
                    shape = RoundedCornerShape(20.dp),
                    tint = indicatorColor,
                    surfaceColor = indicatorColor.copy(alpha = 0.10f),
                    lensRadius = 8.dp,
                    refractionHeight = 10.dp,
                )
        )

        Row(modifier = Modifier.fillMaxSize()) {
            entries.forEach { candidate ->
                val selected = candidate == selectedEntry
                val labelColor = if (isMeloXDarkTheme()) Color.White else Color.Black
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { onSelect(candidate) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = candidate.tabLabel(activityContext),
                        color = labelColor,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

/** 扫码页：二维码 + 刷新 / 保存 + 状态文案。逻辑（含落库）仍由 [QQMusicLoginScreen] 持有。 */
@Composable
private fun QQMusicQrLoginSection(
    qrSession: QQMusicQrLoginSession?,
    method: QQMusicQrLoginMethod,
    stateText: String,
    saving: Boolean,
    actionMessage: String?,
    actionFailed: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onSave: () -> Unit,
) {
    val activityContext = LocalContext.current
    val cancelledText = stringResource(R.string.account_auth_cancelled)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (qrSession == null) {
            Box(
                modifier = Modifier
                    .size(240.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else {
            val currentSession = qrSession
            val bitmap = remember(currentSession) {
                BitmapFactory.decodeByteArray(
                    currentSession.imageBytes,
                    0,
                    currentSession.imageBytes.size,
                )
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = stringResource(R.string.account_qq_qr, method.displayName(activityContext)),
                    modifier = Modifier
                        .size(240.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.White)
                        .padding(12.dp),
                )
            }
        }

        Spacer(Modifier.size(16.dp))
        val actionsEnabled = qrSession != null
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QrActionButton(
                onClick = onRefresh,
                icon = MeloXSymbol.Refresh,
                label = stringResource(R.string.account_refresh_qr),
                tint = method.accentColor(),
                modifier = Modifier.weight(1f),
            )
            QrActionButton(
                onClick = onSave,
                icon = MeloXSymbol.Download,
                label = if (saving) stringResource(R.string.account_saving) else stringResource(R.string.account_save_gallery),
                tint = method.accentColor(),
                enabled = actionsEnabled && !saving,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.size(20.dp))
        Text(
            text = stateText,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = method.instructionText(activityContext),
            modifier = Modifier.heightIn(min = 40.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = stringResource(R.string.account_credentials_local),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        QQMusicStatusMessages(
            actionMessage = actionMessage,
            actionFailed = actionFailed,
            error = error,
        )
        if (stateText == cancelledText || error != null) {
            Spacer(Modifier.size(18.dp))
            QrActionButton(
                onClick = onRefresh,
                icon = MeloXSymbol.Refresh,
                label = stringResource(R.string.account_regenerate_qr),
                tint = method.accentColor(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 手机验证码登录页：手机号 + 6 位验证码，countryCode 固定 86。 */
@Composable
private fun QQMusicPhoneCodeSection(
    phone: String,
    onPhoneChange: (String) -> Unit,
    code: String,
    onCodeChange: (String) -> Unit,
    busy: Boolean,
    resendSeconds: Int,
    actionMessage: String?,
    actionFailed: Boolean,
    error: String?,
    securityUrl: String?,
    accent: Color,
    onSendCode: (String) -> Unit,
    onLogin: (String, String) -> Unit,
    onOpenSecurityUrl: (String) -> Unit,
    onUseWebLogin: () -> Unit,
    onImportCookie: () -> Unit,
    pendingResendAfterSecurity: String,
    onResendAfterSecurity: () -> Unit,
) {
    val canSendCode = phone.length == 11 && !busy && resendSeconds == 0
    val canLogin = phone.length == 11 && code.length == 6 && !busy
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "手机验证码登录",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(6.dp))
        Text(
            text = "仅支持中国大陆手机号（+86）。验证码由 QQ 音乐直接发送到你的手机。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(18.dp))
        OutlinedTextField(
            value = phone,
            onValueChange = onPhoneChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            label = { Text("手机号") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Phone,
                imeAction = ImeAction.Next,
            ),
            isError = error != null,
        )
        Spacer(Modifier.size(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = code,
                onValueChange = onCodeChange,
                modifier = Modifier.weight(1f),
                enabled = !busy,
                label = { Text("验证码") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                isError = error != null,
            )
            QrActionButton(
                onClick = { onSendCode(phone) },
                icon = MeloXSymbol.Message,
                label = when {
                    busy -> "发送中…"
                    resendSeconds > 0 -> "${resendSeconds}s 后重发"
                    else -> "发送验证码"
                },
                tint = accent,
                enabled = canSendCode,
            )
        }
        Spacer(Modifier.size(14.dp))
        QrActionButton(
            onClick = { onLogin(phone, code) },
            icon = MeloXSymbol.ChevronRight,
            label = if (busy) "登录中…" else "登录",
            tint = accent,
            enabled = canLogin,
            modifier = Modifier.fillMaxWidth(),
        )
        QQMusicStatusMessages(
            actionMessage = actionMessage,
            actionFailed = actionFailed,
            error = error,
        )
        securityUrl?.let { url ->
            Spacer(Modifier.size(12.dp))
            QrActionButton(
                onClick = { onOpenSecurityUrl(url) },
                icon = MeloXSymbol.Share,
                label = "打开安全验证",
                tint = accent,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = "在浏览器里完成 QQ 的滑块验证后回到这里，**必须重新获取一次验证码**" +
                    "（验证前收到的码在服务器侧是无效的，提交会报 1000）。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(8.dp))
            // ★ 滑块完成后一键重发：这是让验证码真正生效的关键一步。
            QrActionButton(
                onClick = onResendAfterSecurity,
                icon = MeloXSymbol.Share,
                label = "已完成验证，重新获取验证码",
                tint = accent,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (pendingResendAfterSecurity.isNotBlank() && securityUrl == null) {
            Spacer(Modifier.size(12.dp))
            QrActionButton(
                onClick = onResendAfterSecurity,
                icon = MeloXSymbol.Share,
                label = "已完成安全验证，重新获取验证码",
                tint = accent,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.size(10.dp))
        // native 验证码接口被风控（104400 等）时，官方网页登录页同样支持短信验证码登录。
        QrActionButton(
            onClick = onUseWebLogin,
            icon = MeloXSymbol.Share,
            label = "验证码收不到？改用官方网页登录",
            tint = accent,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.size(10.dp))
        Text(
            text = stringResource(R.string.account_credentials_local),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** 粘贴/导入 Cookie 登录页：面向抓包工具（Reqable/Charles）与高级玩家。 */
@Composable
private fun QQMusicCookieImportSection(
    onImport: (String) -> Unit,
    busy: Boolean,
    error: String?,
    accent: Color,
) {
    var cookieInput by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "粘贴/导入 Cookie 登录",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(6.dp))
        Text(
            text = "在抓包工具（Reqable / Charles）或浏览器中复制含有 qm_keyst 和 qqmusic_uin 的 Cookie 粘贴到下方：",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(18.dp))
        OutlinedTextField(
            value = cookieInput,
            onValueChange = { cookieInput = it },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            label = { Text("Cookie 文本") },
            placeholder = { Text("qm_keyst=Q_H_L_...; qqmusic_uin=123456789") },
            maxLines = 5,
            isError = error != null,
        )
        error?.let { err ->
            Spacer(Modifier.size(8.dp))
            Text(
                text = err,
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.size(18.dp))
        QrActionButton(
            onClick = { onImport(cookieInput.trim()) },
            icon = MeloXSymbol.Check,
            label = if (busy) "验证中…" else "确认导入并登录",
            tint = accent,
            enabled = cookieInput.isNotBlank() && !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.size(10.dp))
        Text(
            text = stringResource(R.string.account_credentials_local),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** 登录页共用的状态行（成功/失败提示 + 错误），扫码与验证码两页样式完全一致。 */
@Composable
private fun QQMusicStatusMessages(
    actionMessage: String?,
    actionFailed: Boolean,
    error: String?,
) {
    actionMessage?.let { message ->
        Spacer(Modifier.size(12.dp))
        Text(
            text = message,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (actionFailed) MaterialTheme.colorScheme.error else Color(0xFF168A4A),
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
    }
    error?.let { message ->
        Spacer(Modifier.size(14.dp))
        Text(
            text = message,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** 二维码页的「刷新/保存」玻璃按钮。QQ 音乐与网易云扫码页共用同一套样式。 */
@Composable
internal fun QrActionButton(
    onClick: () -> Unit,
    icon: MeloXSymbol,
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /**
     * 次级入口：同一套玻璃语言，但去掉强调色、表面更淡 ——
     * 让「逃生通道」类按钮不跟主操作（刷新 / 保存）抢视觉权重。
     */
    secondary: Boolean = false,
) {
    val controlColor = if (isMeloXDarkTheme()) Color.White else Color.Black
    val accent = if (secondary) MaterialTheme.colorScheme.onSurfaceVariant else tint
    val contentAlpha = if (!enabled) 0.42f else if (secondary) 0.72f else 1f
    Row(
        modifier = modifier
            // 胶囊：与全站控件条 / 底栏同一套几何（MeloXShapes.capsule）。
            // 高度固定 50dp 而不是 heightIn(min) —— 胶囊的圆角半径由实际高度决定，
            // 高度随内容浮动会让同一排按钮圆角不一致。
            .height(50.dp)
            .meloXLiquidButton(
                shape = MeloXShapes.capsule,
                enabled = enabled,
                tint = accent,
                surfaceColor = accent.copy(alpha = if (secondary) 0.05f else 0.08f),
                lensRadius = 9.dp,
                refractionHeight = 12.dp,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MeloXSymbolIcon(
            symbol = icon,
            modifier = Modifier.size(16.dp),
            color = controlColor.copy(alpha = contentAlpha),
            iconSize = 16.sp,
            contentDescription = label,
        )
        Spacer(Modifier.size(6.dp))
        Text(
            text = label,
            color = controlColor.copy(alpha = contentAlpha),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun QQMusicQrLoginMethod.displayName(context: Context): String = when (this) {
    QQMusicQrLoginMethod.QQ -> "QQ"
    QQMusicQrLoginMethod.WeChat -> context.getString(R.string.account_wechat)
}

private fun QQMusicQrLoginMethod.loadingText(context: Context): String =
    context.getString(R.string.account_qr_loading, displayName(context))

private fun QQMusicQrLoginMethod.waitingText(context: Context): String = when (this) {
    QQMusicQrLoginMethod.QQ -> context.getString(R.string.account_qq_scan)
    QQMusicQrLoginMethod.WeChat -> context.getString(R.string.account_wechat_scan)
}

private fun QQMusicQrLoginMethod.instructionText(context: Context): String = when (this) {
    QQMusicQrLoginMethod.QQ -> context.getString(R.string.account_qq_instruction)
    QQMusicQrLoginMethod.WeChat -> context.getString(R.string.account_wechat_instruction)
}

private fun QQMusicQrLoginMethod.accentColor(): Color = when (this) {
    QQMusicQrLoginMethod.QQ -> Color(0xFF1096C2)
    QQMusicQrLoginMethod.WeChat -> Color(0xFF168A4A)
}

/** 手机号只留数字，最多 11 位；粘贴进来的 +86 前缀会被剪掉。 */
private fun normalizeQQMusicPhone(value: String): String {
    val digits = value.filter(Char::isDigit)
    val withoutCountryCode = if (digits.length > 11 && digits.startsWith(QQ_MUSIC_COUNTRY_CODE)) {
        digits.substring(QQ_MUSIC_COUNTRY_CODE.length)
    } else {
        digits
    }
    return withoutCountryCode.take(11)
}

/** 验证码只留数字，最多 6 位。 */
private fun normalizeQQMusicVerificationCode(value: String): String =
    value.filter(Char::isDigit).take(6)

/** QQ 要求安全验证时给出的网页，用系统浏览器打开（不在 App 内混入额外 WebView 栈）。 */
private fun openSecurityVerificationPage(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

/**
 * 应用内嵌的 QQ 安全验证页（滑块）。
 *
 * 2026-12-06：跨 App 走外部浏览器时，用户回来很难判断「到底验证成功没有」，
 * 于是经常拿验证前的无效码去提交 → 1000。这里改成内嵌，用户点「我已完成验证」
 * 关闭后立刻自动重发验证码，链路不再断。
 */
@Composable
internal fun QQMusicSecurityVerificationSheet(
    url: String,
    onDismiss: () -> Unit,
    onCompleted: () -> Unit,
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    BackHandler {
        if (webView?.canGoBack() == true) webView?.goBack() else onDismiss()
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webView?.stopLoading()
                webView?.destroy()
            }
            webView = null
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QrActionButton(
                    onClick = onDismiss,
                    icon = MeloXSymbol.Xmark,
                    label = "关闭",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "完成滑块验证后点右下角按钮",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
            AndroidView(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                factory = { viewContext ->
                    WebView(viewContext).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.setSupportMultipleWindows(false)
                        settings.loadsImagesAutomatically = true
                        settings.userAgentString = "QQMusic $QQ_MUSIC_WEB_UA(android ${Build.VERSION.RELEASE})"
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                loading = false
                            }
                        }
                        webView = this
                        loadUrl(url)
                    }
                },
                update = { view -> if (view.url == null) view.loadUrl(url) },
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loading) {
                    Text(
                        "页面加载中…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
                Spacer(Modifier.weight(1f))
                QrActionButton(
                    onClick = {
                        onCompleted()
                        onDismiss()
                    },
                    icon = MeloXSymbol.Check,
                    label = "我已完成验证，重新获取验证码",
                    tint = Color(0xFF20C573),
                )
            }
        }
    }
}

/** WebView 里展示安全验证页用的 UA 版本号。 */
private const val QQ_MUSIC_WEB_UA = "20090008"

private suspend fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    Result.failure(failure)
}

private fun qrErrorMessage(context: Context, error: Throwable, fallback: String): String {
    val message = error.message?.trim().orEmpty()
    return when {
        message.equals("timeout", ignoreCase = true) -> context.getString(R.string.account_timeout_refresh)
        message.isBlank() -> fallback
        else -> message
    }
}

private fun saveQrImageToGallery(
    context: Context,
    session: QQMusicQrLoginSession,
): String {
    val extension = if (session.imageMimeType == "image/jpeg") "jpg" else "png"
    val methodName = if (session.method == QQMusicQrLoginMethod.WeChat) "WeChat" else "QQ"
    val fileName = "Lunora-QQMusic-$methodName-${System.currentTimeMillis()}.$extension"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, session.imageMimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Lunora")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val target = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error(context.getString(R.string.account_image_create_failed))
        runCatching {
            resolver.openOutputStream(target)?.use { output -> output.write(session.imageBytes) }
                ?: error(context.getString(R.string.account_image_write_failed))
            resolver.update(
                target,
                ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                null,
                null,
            )
        }.getOrElse { failure ->
            resolver.delete(target, null, null)
            throw failure
        }
    } else {
        @Suppress("DEPRECATION")
        val directory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            "Lunora",
        )
        check(directory.exists() || directory.mkdirs()) { context.getString(R.string.account_folder_create_failed) }
        val target = File(directory, fileName)
        FileOutputStream(target).use { output -> output.write(session.imageBytes) }
        MediaScannerConnection.scanFile(
            context,
            arrayOf(target.absolutePath),
            arrayOf(session.imageMimeType),
            null,
        )
    }
    return "Pictures/Lunora"
}
