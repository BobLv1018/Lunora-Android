package com.lladlam.melox.ui.watch

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.*
import com.lladlam.melox.core.network.NeteasePhoneAuthClient
import com.lladlam.melox.core.provider.qqmusic.*
import com.lladlam.melox.ui.account.NeteaseQrLoginScreen
import kotlinx.coroutines.*

private enum class Entry { Accounts, Cloud, QQ, CloudQr, QQCode, WeChat, Sms, Logout }

@Composable
internal fun WatchAccounts(side: Dp, back: () -> Unit, connected: (MusicSource) -> Unit) {
    val app = LocalContext.current.applicationContext
    val session = remember(app) { NeteaseSessionStore(app) }
    val manager = remember(session) { ProviderAccountManager(app, session) }
    val epochs by ProviderAccountChanges.epochs.collectAsState()
    val cloud = MusicSource.Netease
    val qq = MusicSource.QQMusic
    var entry by remember { mutableStateOf(Entry.Accounts) }
    var source by remember { mutableStateOf(cloud) }
    val menu = if (source == cloud) Entry.Cloud else Entry.QQ
    val owner = LocalLifecycleOwner.current
    var active by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ -> active = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    fun up() {
        when (entry) {
            Entry.Accounts -> back()
            Entry.Cloud, Entry.QQ -> entry = Entry.Accounts
            else -> entry = menu
        }
    }
    BackHandler { up() }
    val done = { connected(source) }
    key(entry) {
        when (entry) {
            Entry.CloudQr -> if (active) NeteaseQrLoginScreen(session, ::up, done, watch = true)
            Entry.QQCode, Entry.WeChat -> if (active) WatchQQ(entry == Entry.WeChat, ::up, done)
            else -> {
                val scroll = rememberScrollState()
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Column(Modifier.fillMaxSize().imePadding().onRotaryScrollEvent {
                    scroll.dispatchRawDelta(it.verticalScrollPixels); true
                }.focusRequester(focus).focusable().verticalScroll(scroll)
                    .padding(horizontal = side * .115f, vertical = side * .14f),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("‹  " + if (entry == Entry.Accounts) "音乐账号" else source.displayName,
                        Modifier.clickable { up() }.padding(7.dp), color = Color.White, fontSize = 14.sp)
                    if (entry == Entry.Accounts) {
                        for (service in listOf(cloud, qq)) {
                            val signed = remember(epochs, service) { manager.state(service).loggedIn }
                            WatchRow(service.displayName + if (signed) " · 已登录" else " · 登录", signed) {
                                source = service
                                entry = if (service == cloud) Entry.Cloud else Entry.QQ
                            }
                        }
                    } else if (entry == Entry.Logout) {
                        WatchRow("取消", false) { up() }
                        WatchRow("确认退出登录", true) {
                            manager.logout(source)
                            entry = Entry.Accounts
                        }
                    } else if (entry == Entry.Sms) {
                        WatchSms(session, done)
                    } else if (manager.state(source).loggedIn) {
                        WatchRow("搜索歌曲", true, done)
                        WatchRow("退出登录", false) { entry = Entry.Logout }
                    } else if (source == cloud) {
                        val web = remember { runCatching { android.webkit.CookieManager.getInstance() }.getOrNull() != null }
                        if (web) WatchRow("网易云扫码", true) { entry = Entry.CloudQr }
                        WatchRow("短信验证码", !web) { entry = Entry.Sms }
                        if (!web) Hint("此手表缺少网页组件，请用短信登录")
                    } else {
                        WatchRow("QQ 扫码", true) { entry = Entry.QQCode }
                        WatchRow("微信扫码", false) { entry = Entry.WeChat }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Color.LightGray, fontSize = 12.sp, textAlign = TextAlign.Center)
}

@Composable
private fun WatchSms(session: NeteaseSessionStore, done: () -> Unit) {
    val client = remember { NeteasePhoneAuthClient() }
    val scope = rememberCoroutineScope()
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var sentTo by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var cooldown by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf("") }
    LaunchedEffect(cooldown) { if (cooldown > 0) { delay(1000); cooldown-- } }
    fun submit(login: Boolean) {
        if (busy || (!login && cooldown > 0)) return
        if (phone.length != 11) { hint = "请输入 11 位手机号"; return }
        if (login && (phone != sentTo || code.isBlank())) { hint = "请先获取并填写验证码"; return }
        busy = true
        hint = "请稍候…"
        scope.launch {
            try {
                if (login) {
                    val cookie = client.login("86", phone, code)
                    ensureActive()
                    session.acceptAuthenticatedCookie(cookie).getOrThrow()
                    done()
                } else {
                    client.sendCode("86", phone)
                    sentTo = phone
                    code = ""
                    cooldown = 60
                    hint = "验证码已发送"
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { hint = if (login) "验证失败，请核对验证码或重试" else "发送失败，请稍后重试" }
            finally { busy = false }
        }
    }
    DigitField(phone, "+86 手机号", !busy) { phone = it.take(11) }
    WatchRow(if (cooldown > 0) "${cooldown} 秒后重发" else "获取验证码", false) { submit(false) }
    DigitField(code, "验证码", !busy) { code = it.take(8) }
    if (hint.isNotEmpty()) Hint(hint)
    WatchRow("登录", true) { submit(true) }
}

@Composable
private fun DigitField(value: String, placeholder: String, enabled: Boolean, edit: (String) -> Unit) {
    BasicTextField(value, { edit(it.filter { ch -> ch in '0'..'9' }) },
        Modifier.fillMaxWidth().clip(CircleShape).background(Color(0xFF27262A)).padding(12.dp),
        enabled = enabled, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
        cursorBrush = SolidColor(Color.White), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        decorationBox = { input -> Box { if (value.isBlank()) Hint(placeholder); input() } })
}

@Composable
private fun WatchQQ(wechat: Boolean, back: () -> Unit, done: () -> Unit) {
    val app = LocalContext.current.applicationContext
    var retry by remember { mutableIntStateOf(0) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(retry) {
        image = null
        failed = false
        status = "获取二维码…"
        try {
            val client = QQMusicQrLoginClient()
            val qr = client.createSession(if (wechat) QQMusicQrLoginMethod.WeChat else QQMusicQrLoginMethod.QQ)
            image = withContext(Dispatchers.Default) {
                requireNotNull(BitmapFactory.decodeByteArray(qr.imageBytes, 0, qr.imageBytes.size))
            }
            status = if (wechat) "微信扫一扫" else "QQ 扫一扫"
            repeat(120) {
                delay(1300)
                when (val state = client.checkSession(qr)) {
                    QQMusicQrLoginState.Waiting -> Unit
                    QQMusicQrLoginState.Scanned -> status = "请在手机确认"
                    QQMusicQrLoginState.Expired -> { status = "二维码过期"; failed = true; return@LaunchedEffect }
                    QQMusicQrLoginState.Rejected -> { status = "已取消"; failed = true; return@LaunchedEffect }
                    is QQMusicQrLoginState.Authorized -> {
                        ensureActive()
                        check(QQMusicSessionStore.parse(state.cookie).isLoggedIn)
                        QQMusicSessionStore.write(app, state.cookie)
                        done()
                        return@LaunchedEffect
                    }
                }
            }
            status = "二维码过期"
            failed = true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { status = "登录失败"; failed = true }
    }
    WatchCode(image, status, failed, back) { retry++ }
}

@Composable
internal fun WatchCode(image: Bitmap?, status: String, failed: Boolean, back: () -> Unit, refresh: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        Box(Modifier.size(side), contentAlignment = Alignment.Center) {
            if (failed) {
                Column(Modifier.width(side * .66f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Hint(status.take(22))
                    Spacer(Modifier.height(6.dp))
                    WatchRow("刷新二维码", true, refresh)
                }
            } else {
                if (image != null) Image(image.asImageBitmap(), "登录二维码",
                    Modifier.size(side * .62f).background(Color.White).padding(3.dp),
                    filterQuality = FilterQuality.None)
                Text(status, Modifier.width(side * .56f).offset(y = -side * .39f), color = Color.White, fontSize = 11.sp,
                    maxLines = 1, textAlign = TextAlign.Center)
            }
            Text("返回", Modifier.offset(y = side * .39f).clickable(onClick = back).padding(horizontal = 14.dp, vertical = 5.dp),
                fontSize = 11.sp, color = watchAccent)
        }
    }
}
