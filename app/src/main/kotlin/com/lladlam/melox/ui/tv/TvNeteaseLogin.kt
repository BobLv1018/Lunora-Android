package com.lladlam.melox.ui.tv

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.provider.PlaybackAccountSlot
import com.lladlam.melox.core.network.MeloXHttpClient
import com.lladlam.melox.ui.account.NeteaseQrBridge
import com.lladlam.melox.ui.account.NeteaseQrLoginScreen
import com.lladlam.melox.ui.account.createNeteaseQrBitmap
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.*
import org.json.JSONObject

internal fun tvLoginKey(response: JSONObject): String? {
    if (response.optInt("code", 200) != 200) return null
    val key = response.optString("unikey").ifBlank { response.optJSONObject("data")?.optString("unikey").orEmpty() }
    return key.takeIf { it != "null" && it.length in 1..512 && it.all { c ->
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~="
    } }
}

internal enum class ScanStatus { Waiting, Confirm, Expired, Verify, Failed }
internal fun scanStatus(code: Int) = when (code) {
    800 -> ScanStatus.Expired
    801 -> ScanStatus.Waiting
    802 -> ScanStatus.Confirm
    803 -> ScanStatus.Verify
    else -> ScanStatus.Failed
}

// A single QR attempt owns its cookies. Never mix the TV login with an existing account.
private class TvQrAttempt : CookieJar {
    private val cookies = mutableMapOf<String, Cookie>()
    private val http = MeloXHttpClient.shared.newBuilder().cache(null).cookieJar(this)
        .followRedirects(false).callTimeout(10, TimeUnit.SECONDS).build()

    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (cookie in cookies) this.cookies[cookie.name] = cookie
    }

    @Synchronized override fun loadForRequest(url: HttpUrl) =
        cookies.values.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }

    @Synchronized fun header() = cookies.values.filter { it.expiresAt > System.currentTimeMillis() }
        .joinToString("; ") { "${it.name}=${it.value}" }

    suspend fun request(key: String? = null): JSONObject = withContext(Dispatchers.IO) {
        val origin = "https://music.163.com"
        val path = if (key == null) "unikey" else "client/login"
        val body = FormBody.Builder().add("type", "1").apply { if (key != null) add("key", key) }.build()
        val url = HttpUrl.Builder().scheme("https").host("music.163.com")
            .addPathSegments("api/login/qrcode/$path").addQueryParameter("type", "1")
            .apply { if (key != null) addQueryParameter("key", key) }.build()
        val request = Request.Builder().url(url).post(body).header("Referer", "$origin/")
            .header("Origin", origin).header("Cache-Control", "no-store").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException()
            JSONObject(response.body.string())
        }
    }
}

@Composable
internal fun TvNeteaseLogin(
    session: NeteaseSessionStore, dismiss: () -> Unit, connected: () -> Unit,
    slot: PlaybackAccountSlot = PlaybackAccountSlot.Main,
) {
    val app = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val done by rememberUpdatedState(connected)
    var retry by remember { mutableIntStateOf(0) }
    var lastRefresh by remember { mutableLongStateOf(-5_000L) }
    var web by remember { mutableStateOf(false) }
    var bitmap by remember(retry) { mutableStateOf<Bitmap?>(null) }
    var label by remember(retry) { mutableStateOf("正在获取二维码…") }
    var blocked by remember(retry) { mutableStateOf(false) }
    val browser = remember { runCatching { android.os.Build.VERSION.SDK_INT >= 26 && android.webkit.WebView.getCurrentWebViewPackage() != null }.getOrDefault(false) }
    BackHandler { if (web) { web = false; retry++ } else dismiss() }
    if (web) {
        NeteaseQrLoginScreen(session, dismiss, connected, slot, television = true)
        return
    }
    LaunchedEffect(lifecycle, retry, session, slot) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            lastRefresh = android.os.SystemClock.elapsedRealtime()
            bitmap = null
            blocked = false
            label = "正在获取二维码…"
            try {
                val attempt = TvQrAttempt()
                val key = tvLoginKey(attempt.request()) ?: throw IOException()
                bitmap = withContext(Dispatchers.Default) {
                    createNeteaseQrBitmap(NeteaseQrBridge.QR_CONTENT_PREFIX + key, 768)
                }
                label = "用手机网易云音乐扫一扫"
                val result = withTimeoutOrNull(150_000L) {
                    var status = ScanStatus.Waiting
                    var failures = 0
                    while (status == ScanStatus.Waiting || status == ScanStatus.Confirm) {
                        delay(2400)
                        try {
                            status = scanStatus(attempt.request(key).optInt("code"))
                            failures = 0
                        } catch (e: IOException) {
                            if (++failures >= 3) throw e
                            label = "网络不稳定，正在重试…"
                            continue
                        }
                        label = if (status == ScanStatus.Confirm) "已扫码，请在手机上确认" else "用手机网易云音乐扫一扫"
                    }
                    status
                }
                bitmap = null
                when (result) {
                    null, ScanStatus.Expired -> label = "二维码已过期，请刷新"
                    ScanStatus.Verify -> {
                        label = "正在核对登录状态…"
                        val cookie = attempt.header()
                        val main = slot == PlaybackAccountSlot.Main
                        if (session.acceptAuthenticatedCookie(cookie, persist = main).isSuccess) {
                            ensureActive()
                            if (!main) NeteaseSessionStore.writePlaybackCookie(app, cookie)
                            done()
                            return@repeatOnLifecycle
                        }
                        label = "未能验证登录，请重新扫码"
                    }
                    else -> label = "扫码服务暂不可用，请重试"
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { label = "暂时无法获取二维码，请检查网络后重试" }
            bitmap = null
            blocked = true
        }
    }
    TvQrLayout(bitmap, label, blocked, {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastRefresh >= 5_000L) {
            lastRefresh = now
            retry++
        } else if (blocked) label = "请稍等几秒再刷新二维码"
    }, dismiss, if (browser) ({ web = true }) else null)
}

@Composable
internal fun TvQrLayout(
    bitmap: Bitmap?, status: String, failed: Boolean, refresh: () -> Unit, back: () -> Unit,
    useWeb: (() -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) {
        repeat(6) { withFrameNanos { }; if (focus.tryFocus()) return@LaunchedEffect }
    }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.surface).windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth * .39f, maxHeight * .73f, 380.dp)
        val instructionsWidth = minOf(maxWidth * .4f, 360.dp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(maxWidth * .055f)) {
            Box(Modifier.size(side).background(Color.White, RoundedCornerShape(22.dp)).padding(side * .07f),
                contentAlignment = Alignment.Center) {
                if (bitmap != null && !failed) Image(bitmap.asImageBitmap(), "网易云音乐登录二维码",
                    Modifier.fillMaxSize().testTag("tv-netease-qr"), filterQuality = FilterQuality.None)
                else if (failed) Text("请刷新二维码", color = Color.DarkGray, fontSize = 18.sp)
                else CircularProgressIndicator(color = Color(0xffdb3349))
            }
            Column(Modifier.width(instructionsWidth).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("网易云音乐", fontWeight = FontWeight.Bold, fontSize = 28.sp, color = colors.onSurface)
                Text(status, fontSize = 18.sp, lineHeight = 26.sp, color = colors.onSurfaceVariant)
                TvAction("刷新二维码", Modifier.fillMaxWidth().focusRequester(focus), onClick = refresh)
                if (useWeb != null) TvAction("使用网页扫码", Modifier.fillMaxWidth(), onClick = useWeb)
                TvAction("返回", Modifier.fillMaxWidth(), onClick = back)
            }
        }
    }
}
