package com.lladlam.melox.ui.account

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.lladlam.melox.R
import com.lladlam.melox.core.music.provider.PlaybackAccountSlot
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.core.provider.qqmusic.QQMusicApiClient
import com.lladlam.melox.ui.glass.MeloXGlassIconButton
import com.lladlam.melox.ui.glass.MeloXIosTopBar
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXTypography
import com.lladlam.melox.ui.legal.MeloXLegalLinks
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * QQ 音乐官方的 xlogin 登录页：账号密码 / 短信验证码 / 扫码都在同一个表单里，
 * 登录成功后由 ptlogin2 跳回 https://y.qq.com/ ，这时再去读 Cookie。
 */
internal const val QQ_MUSIC_WEB_LOGIN_URL = "https://xui.ptlogin2.qq.com/cgi-bin/xlogin?appid=716027609&daid=383&style=33&login_text=%E7%99%BB%E5%BD%95&hide_title_bar=1&hide_border=1&target=self&s_url=https%3A%2F%2Fy.qq.com%2F&pt_3rd_aid=100497308&theme=2"

/** 移动端 UA：登录页会渲染成手机版表单（账号密码 / 短信两栏），比桌面版更适合 WebView。 */
internal const val QQ_MUSIC_WEB_LOGIN_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

/**
 * QQ 音乐的「密码登录」页。
 *
 * QQ 音乐没有可用的公开 native 账号密码接口（[com.lladlam.melox.core.provider.qqmusic.QQMusicPhoneAuthClient]
 * 只支持手机验证码），所以这里走官方网页登录 + 抓 Cookie：用户在真正的 QQ 域里输入密码，
 * 澜音既不接触也不保存密码，只读取登录完成后的 Cookie 交给 [QQMusicSessionStore.write]。
 *
 * 结构与本工程 `NeteaseLoginScreen` 的网页登录分支一致（AndroidView + WebView + CookieManager）。
 *
 * @param onDismiss 返回 / 换用其它登录方式。由调用方（[QQMusicLoginScreen]）决定回到方式选择
 *   还是整页退出，默认实现是回到方式选择。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun QQMusicWebLoginScreen(
    onDismiss: () -> Unit,
    onLoggedIn: () -> Unit,
    targetSlot: PlaybackAccountSlot = PlaybackAccountSlot.Main,
) {
    val uiResources = LocalResources.current
    val activityContext = LocalContext.current
    val context = activityContext.applicationContext
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageLoading by remember { mutableStateOf(true) }
    // onLoggedIn 只允许触发一次：onPageFinished / doUpdateVisitedHistory / 轮询都会调判定。
    var finished by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun checkLoginFinished(url: String?) {
        if (finished) return
        val current = url?.takeIf { it.isNotBlank() } ?: return
        // 只在跳回 y.qq.com 之后才读 Cookie：登录页自己就是 qq.com 域，
        // 在登录还没完成时读取会把上一次的旧登录态当成刚登录成功。
        val host = runCatching { Uri.parse(current).host }.getOrNull() ?: return
        if (!isQQMusicLoginHost(host)) return
        runCatching { CookieManager.getInstance().flush() }
        val cookie = collectQQMusicLoginCookieHeader()
        if (!hasQQMusicLoginCookies(cookie)) return
        finished = true
        val written = runCatching {
            QQMusicSessionStore.write(
                context = context,
                cookie = cookie,
                playback = targetSlot == PlaybackAccountSlot.Playback,
            )
        }
        val failure = written.exceptionOrNull()
        if (failure != null) {
            // cookie 不完整（write 内部 parse 后 require 失败）——继续等，不打断用户。
            finished = false
            errorMessage = failure.message?.trim().orEmpty().ifBlank {
                uiResources.getString(R.string.account_qq_verify_failed)
            }
            return
        }
        errorMessage = null
        runCatching { CookieManager.getInstance().flush() }
        // ⚠ 落库之后必须再向服务端确认一次账号真的可用：WebView 里残留的过期 Cookie
        //   也满足"有 qm_keyst"的判定，不校验的话会写进一个死会话，等第一次播放才失败。
        //   扫码 / 验证码两条路径都做了 accountProfile 校验，这里保持一致。
        val session = written.getOrNull()
        val view = webView
        if (session == null) {
            if (view != null) view.post { onLoggedIn() } else onLoggedIn()
            return
        }
        scope.launch {
            val verified = withContext(Dispatchers.IO) {
                runCatching { QQMusicApiClient(sessionProvider = { session }).accountProfile(session) }.isSuccess
            }
            if (!verified) {
                finished = false
                errorMessage = "登录信息已保存，但账号校验没通过。请改用「验证码」或「扫码」登录。"
                return@launch
            }
            // 和 NeteaseLoginScreen 一样延后一拍再切页：不在 WebView 回调里直接换页面，
            // 否则回调栈里销毁 WebView 容易崩。
            if (view != null) view.post { onLoggedIn() } else onLoggedIn()
        }
    }

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onDismiss()
    }

    // onPageFinished 之外再补一层轮询：QQ 登录页是 SPA，有些跳转只改 hash 或用
    // history 替换，未必再触发一次 pageFinished，1s 一次的成本可以忽略。
    LaunchedEffect(webView) {
        if (webView == null) return@LaunchedEffect
        while (!finished) {
            checkLoginFinished(webView?.url)
            delay(1_000)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        MeloXIosTopBar(
            title = "QQ 音乐 · 账号密码登录",
            contentPadding = PaddingValues(horizontal = 10.dp),
            // 长标题 + 返回键：用 title2（22sp）而不是默认的 34sp 大标题，避免被省略号截掉。
            titleStyle = MeloXTypography.title2,
            navigation = {
                MeloXGlassIconButton(
                    symbol = MeloXSymbol.ChevronLeft,
                    onClick = onDismiss,
                    contentDescription = "返回",
                )
            },
        )
        Text(
            text = "在下方官方页面输入 QQ 号/手机号与密码即可，Lunora只读取登录 Cookie，不会看到也不保存你的密码。",
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 20.sp,
        )
        if (pageLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Box(modifier = Modifier.weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    WebView(viewContext).apply {
                        webView = this
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        // QQ 登录表单是 ptlogin2 的 iframe / 跳转链，必须放行第三方 Cookie。
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        // 禁用多窗口，使弹窗/滑块与新窗口都在同一 WebView 内打开，避免页面点击“没反应/不出现”
                        settings.setSupportMultipleWindows(false)
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.userAgentString = QQ_MUSIC_WEB_LOGIN_UA

                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: android.webkit.WebResourceRequest?
                            ): Boolean {
                                val targetUrl = request?.url?.toString().orEmpty()
                                checkLoginFinished(targetUrl)
                                if (targetUrl.startsWith("http://") || targetUrl.startsWith("https://")) {
                                    return false
                                }
                                // 唤起本地 QQ 或微信客户端一键授权
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    viewContext.startActivity(intent)
                                }
                                return true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                pageLoading = false
                                checkLoginFinished(url)
                                super.onPageFinished(view, url)
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                checkLoginFinished(url)
                                super.doUpdateVisitedHistory(view, url, isReload)
                            }
                        }
                        loadUrl(QQ_MUSIC_WEB_LOGIN_URL)
                    }
                },
            )

            errorMessage?.let { message ->
                Text(
                    text = message,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .background(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.medium,
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontSize = 13.sp,
                )
            }
        }

        // 逃生通道：网页登录走不通（安全验证 / 已在其它设备登录）时换回扫码或验证码。
        QrActionButton(
            onClick = onDismiss,
            icon = MeloXSymbol.Switch,
            label = "改用扫码 / 验证码登录",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .fillMaxWidth(),
            secondary = true,
        )

        MeloXLegalLinks(
            modifier = Modifier.padding(vertical = 6.dp),
            tint = Color(0xFF20C573),
        )
    }
}

/** 抓 Cookie 时要扫的 QQ 域：qm_keyst 有时挂在 .qq.com，有时只在 y.qq.com 下。 */
private val QQMusicLoginCookieUrls = listOf(
    "https://y.qq.com/",
    "https://u.y.qq.com/",
    "https://c.y.qq.com/",
    "https://i.y.qq.com/",
    "https://music.qq.com/",
    "https://qq.com/",
    "https://ptlogin2.qq.com/",
    "https://xui.ptlogin2.qq.com/",
)

/** 汇总 WebView 里 QQ 相关的 cookie（与 `collectNeteaseCookieHeader` 同一套写法）。 */
internal fun collectQQMusicLoginCookieHeader(): String {
    val manager = CookieManager.getInstance()
    val values = linkedMapOf<String, String>()
    QQMusicLoginCookieUrls.forEach { url ->
        manager.getCookie(url)
            ?.split(';')
            ?.forEach { item ->
                val parts = item.trim().split('=', limit = 2)
                if (parts.size == 2 && parts[0].isNotBlank()) {
                    values[parts[0].trim()] = parts[1].trim()
                }
            }
    }
    return values.toSortedMap().entries.joinToString("; ") { (key, value) -> "$key=$value" }
}

/** [QQMusicSessionStore.parse] 认的凭据：音乐密钥 + 账号标识。 */
internal fun hasQQMusicLoginCookies(cookie: String): Boolean =
    cookie.contains("qm_keyst=") && (cookie.contains("qqmusic_uin=") || cookie.contains("uin="))

private fun isQQMusicLoginHost(host: String): Boolean =
    host == "y.qq.com" || host.endsWith(".y.qq.com")
