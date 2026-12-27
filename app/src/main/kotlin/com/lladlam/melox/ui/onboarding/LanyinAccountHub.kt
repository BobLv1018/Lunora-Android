package com.lladlam.melox.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.ProviderAccountManager
import com.lladlam.melox.core.provider.qqmusic.QQMusicApiClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.ui.account.BilibiliLoginScreen
import com.lladlam.melox.ui.account.KugouLoginScreen
import com.lladlam.melox.ui.account.NeteaseLoginScreen
import com.lladlam.melox.ui.account.QishuiLoginScreen
import com.lladlam.melox.ui.account.QQMusicLoginScreen
import com.lladlam.melox.ui.account.SpotifyLoginScreen
import com.lladlam.melox.ui.account.YouTubeLoginScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.saveable.rememberSaveable
import com.lladlam.melox.ui.MeloXOnboardingChoicePage
import com.lladlam.melox.ui.SetupTransition
import com.lladlam.melox.ui.SetupStep
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore

@Composable
fun LanyinAccountHubPage(
    neteaseSession: NeteaseSessionStore,
    onNext: (MusicSource) -> Unit,
) {
    val context = LocalContext.current
    val accountManager = remember(context, neteaseSession) {
        ProviderAccountManager(context, neteaseSessionStore = neteaseSession)
    }

    // 登录态刷新计数：登录覆盖层 onLoggedIn 里 +1，驱动下方状态行重读磁盘登录态。
    var revision by remember { mutableIntStateOf(0) }
    var loginTarget by rememberSaveable { mutableStateOf<MusicSource?>(null) }
    var showJellyfinDialog by rememberSaveable { mutableStateOf(false) }

    var preferred by rememberSaveable { mutableStateOf(MusicProviderSelectionStore.selectedSource(context)) }
    fun connected(source: MusicSource) {
        preferred = source
        loginTarget = null
        showJellyfinDialog = false
        revision++
    }
    // 登录态：网易云走 session（Compose 状态自动重组）；其余音源 remember(revision) 重读。
    val loggedIn = remember(revision, neteaseSession.cookie) {
        mapOf(
            MusicSource.Netease to neteaseSession.isLoggedIn,
            MusicSource.QQMusic to accountManager.state(MusicSource.QQMusic).loggedIn,
            MusicSource.KugouLite to accountManager.state(MusicSource.KugouLite).loggedIn,
            MusicSource.Bilibili to accountManager.state(MusicSource.Bilibili).loggedIn,
            MusicSource.Spotify to accountManager.state(MusicSource.Spotify).loggedIn,
            MusicSource.YouTubeMusic to accountManager.state(MusicSource.YouTubeMusic).loggedIn,
            MusicSource.Jellyfin to accountManager.state(MusicSource.Jellyfin).loggedIn,
            MusicSource.Qishui to accountManager.state(MusicSource.Qishui).loggedIn,
        )
    }
    val selected = preferred.takeIf { loggedIn[it] == true }
        ?: loggedIn.entries.firstOrNull { it.value }?.key
    SetupTransition(loginTarget) { target ->
        when (target) {
            MusicSource.Netease -> {
                NeteaseLoginScreen(
                    session = neteaseSession,
                    onDismiss = { loginTarget = null },
                    onLoggedIn = { connected(target) },
                )
            }
            MusicSource.QQMusic -> {
                QQMusicLoginScreen(
                    onDismiss = { loginTarget = null },
                    onLoggedIn = { connected(target) },
                )
            }
            MusicSource.KugouLite -> {
                KugouLoginScreen(
                    onDismiss = { loginTarget = null },
                    onLoggedIn = { connected(target) },
                    lite = true,
                )
            }
            MusicSource.Bilibili -> {
                BilibiliLoginScreen(
                    onDismiss = { loginTarget = null },
                    onLoggedIn = { connected(target) },
                )
            }
            MusicSource.Spotify -> {
                SpotifyLoginScreen(
                    onDismiss = { loginTarget = null },
                    onLoggedIn = { connected(target) },
                )
            }
            MusicSource.YouTubeMusic -> {
                YouTubeLoginScreen(
                    onDismiss = { loginTarget = null },
                    onLoggedIn = { connected(target) },
                )
            }
            MusicSource.Qishui -> {
                QishuiLoginScreen(
                    onDismiss = { loginTarget = null },
                    onLoggedIn = { connected(target) },
                )
            }
            else -> MeloXOnboardingChoicePage(
                title = "连接音乐账号",
                primaryLabel = if (selected == null) "先听本地音乐" else "下一步",
                secondaryLabel = null,
                onPrimary = { onNext(selected ?: MusicSource.Local) },
                onSecondary = {},
                step = SetupStep.Account,
            ) {
                val colors = MaterialTheme.colorScheme
                Text(
                    if (selected == null) "登录后即可在首页查看歌单和推荐" else "首页使用 ${selected.displayName}，点按已登录的平台可切换",
                    color = colors.onSurface.copy(alpha = .68f),
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth(),
                    lineHeight = 21.sp,
                )
                Spacer(Modifier.height(18.dp))
                val group = RoundedCornerShape(18.dp)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    loggedIn.forEach { (source, signedIn) ->
                        val active = selected == source
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(group)
                                .background(if (active) colors.primary.copy(alpha = .10f) else colors.surface.copy(alpha = .94f))
                                .border(1.dp, if (active) colors.primary else colors.onSurface.copy(alpha = .12f), group)
                                .clickable {
                                    when {
                                        signedIn -> preferred = source
                                        source == MusicSource.Jellyfin -> showJellyfinDialog = true
                                        else -> loginTarget = source
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            com.lladlam.melox.ui.provider.MusicServiceIcon(source)
                            Spacer(Modifier.padding(start = 10.dp))
                            Text(source.displayName, Modifier.weight(1f), color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                            Text(
                                when {
                                    active -> "✓ 首页"
                                    signedIn -> "已登录"
                                    else -> "登录 ›"
                                },
                                color = if (signedIn && !active) colors.onSurfaceVariant else colors.primary,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
                Text("可选权限", color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 10.dp))
                SetupPermissionRows()
            }
        }
    }
    if (showJellyfinDialog) {
        com.lladlam.melox.ui.provider.JellyfinConnectDialog(
            onDismiss = { showJellyfinDialog = false },
            onChanged = { signedIn ->
                if (signedIn) connected(MusicSource.Jellyfin) else revision++
            },
        )
    }
}

@Composable
fun LanyinFinalWelcomePage(
    neteaseSession: NeteaseSessionStore,
    source: MusicSource,
    onStart: () -> Unit,
    startModifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var nickname by remember(source) { mutableStateOf<String?>(null) }
    LaunchedEffect(source) {
        if (source == MusicSource.QQMusic) {
            nickname = withContext(Dispatchers.IO) {
                val qq = QQMusicSessionStore.read(context)
                runCatching { QQMusicApiClient(sessionProvider = { qq }).accountProfile(qq).nickname }.getOrNull()
            }
        }
    }
    val name = if (source == MusicSource.Netease) neteaseSession.profile?.nickname else nickname
    MeloXOnboardingChoicePage(
        title = if (name.isNullOrBlank()) "从这一首开始" else "欢迎，$name",
        step = SetupStep.Ready,
        primaryLabel = "开始使用",
        primaryModifier = startModifier,
        secondaryLabel = null,
        onPrimary = onStart,
        onSecondary = {},
    ) {
        Text("首页将使用 ${source.displayName}", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}
