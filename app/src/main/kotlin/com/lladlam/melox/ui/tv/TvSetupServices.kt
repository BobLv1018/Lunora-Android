package com.lladlam.melox.ui.tv

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.ProviderAccountManager
import com.lladlam.melox.ui.account.*
import com.lladlam.melox.ui.onboarding.isAudioAccessGranted
import com.lladlam.melox.ui.onboarding.isNotificationGranted
import com.lladlam.melox.ui.provider.JellyfinConnectDialog

internal val tvSetupServices = listOf(
    MusicSource.Local, MusicSource.Netease, MusicSource.QQMusic, MusicSource.KugouLite,
    MusicSource.Bilibili, MusicSource.Spotify, MusicSource.YouTubeMusic, MusicSource.Jellyfin, MusicSource.Qishui,
)

@Composable
internal fun tvSetupAccounts(session: NeteaseSessionStore, revision: Int): Set<MusicSource> {
    val app = LocalContext.current.applicationContext
    val account = remember(app, session) { ProviderAccountManager(app, neteaseSessionStore = session) }
    return remember(account, revision, session.cookie) {
        tvSetupServices.drop(1).filterTo(mutableSetOf()) { account.state(it).loggedIn }
    }
}

@Composable
internal fun TvSetupLogin(
    source: MusicSource, session: NeteaseSessionStore, dismiss: () -> Unit, connected: () -> Unit,
) {
    // The account screens render their QR codes in square boxes. Keep the code entirely
    // visible in landscape, including on small television boxes with a 450dp viewport.
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center) {
        // Some TV images ship no usable WebView provider. NetEase QR itself needs one,
        // whereas the other native QR, token and server login flows must remain available.
        val webLoginUnavailable = remember(source) {
            when (source) {
                MusicSource.Netease, MusicSource.Bilibili, MusicSource.YouTubeMusic -> runCatching {
                    // Resolves the installed provider without reading or changing cookies.
                    android.webkit.CookieManager.getInstance()
                }.getOrNull() == null
                else -> false
            }
        }
        if (webLoginUnavailable) {
            val back = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                repeat(6) {
                    withFrameNanos { }
                    if (back.tryFocus()) return@LaunchedEffect
                }
            }
            Column(Modifier.widthIn(max = 520.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("${source.displayName}需要系统 WebView 才能登录。请启用或更新后重试，也可以先使用其他音乐服务。",
                    color = MaterialTheme.colorScheme.onSurface, fontSize = 20.sp, lineHeight = 30.sp)
                TvAction("返回音乐服务", Modifier.fillMaxWidth().focusRequester(back), onClick = dismiss)
            }
            return@BoxWithConstraints
        }
        val density = LocalDensity.current
        val scale = (maxHeight.value / 620f).coerceIn(.62f, 1f)
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
            Box(Modifier.widthIn(max = 520.dp).fillMaxSize()) {
                when (source) {
                    MusicSource.Netease -> NeteaseQrLoginScreen(session, dismiss, connected)
                    MusicSource.QQMusic -> QQMusicLoginScreen(dismiss, connected)
                    MusicSource.KugouLite -> KugouLoginScreen(dismiss, connected, lite = true)
                    MusicSource.Bilibili -> BilibiliLoginScreen(onDismiss = dismiss, onLoggedIn = connected)
                    MusicSource.Spotify -> SpotifyLoginScreen(onDismiss = dismiss, onLoggedIn = connected)
                    MusicSource.YouTubeMusic -> YouTubeLoginScreen(onDismiss = dismiss, onLoggedIn = connected)
                    MusicSource.Qishui -> QishuiLoginScreen(onDismiss = dismiss, onLoggedIn = connected)
                    MusicSource.Jellyfin -> JellyfinConnectDialog(onDismiss = dismiss,
                        onChanged = { if (it) connected() })
                    else -> LaunchedEffect(source) { dismiss() }
                }
            }
        }
    }
}

internal fun showTvProject(context: Context, credits: Boolean) {
    val url = "https://github.com/MeloX-Third/MeloX-Android" + if (credits) "/blob/main/README.md#credits" else ""
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Toast.makeText(context, "请在浏览器中访问 $url", Toast.LENGTH_LONG).show() }
}

internal class TvSetupAccess(
    val notificationLabel: String, val audioLabel: String,
    val notifications: () -> Unit, val audio: () -> Unit,
)

@Composable
internal fun tvSetupAccess(revision: Int): TvSetupAccess {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val audio = remember(context, revision, refresh) { isAudioAccessGranted(context) }
    val notify = remember(context, revision, refresh) { isNotificationGranted(context) }
    fun settings() {
        val uri = Uri.fromParts("package", context.packageName, null)
        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)) }
            .onFailure { Toast.makeText(context, "请在电视的应用设置中管理权限", Toast.LENGTH_SHORT).show() }
    }
    return TvSetupAccess(
        if (notify) "播放通知 · 已允许" else "允许播放通知",
        if (audio) "本地音乐 · 已允许" else "读取本地音乐",
        notifications = {
            if (notify || Build.VERSION.SDK_INT < 33) settings()
            else request.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        audio = {
            if (audio) settings()
            else request.launch(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
                else Manifest.permission.READ_EXTERNAL_STORAGE)
        },
    )
}
