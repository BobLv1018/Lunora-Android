package com.lladlam.melox.ui.provider

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lladlam.melox.R
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.core.music.provider.ProviderAccountManager
import com.lladlam.melox.core.provider.kugou.KugouLiteProvider
import com.lladlam.melox.core.provider.kugou.KugouSessionStore
import com.lladlam.melox.core.provider.qqmusic.QQMusicApiClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.ui.account.KugouLoginScreen
import com.lladlam.melox.ui.account.KuwoLoginScreen
import com.lladlam.melox.ui.account.QQMusicLoginScreen
import com.lladlam.melox.ui.account.AppleMusicLoginScreen
import com.lladlam.melox.ui.account.BilibiliLoginScreen
import com.lladlam.melox.ui.account.SpotifyLoginScreen
import com.lladlam.melox.ui.account.YouTubeLoginScreen
import com.lladlam.melox.ui.glass.meloXContentSurface
import com.lladlam.melox.ui.glass.MeloXGlassDialog
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.glass.MeloXGlassButtonStyle
import com.lladlam.melox.ui.glass.MeloXGlassSheet
import com.lladlam.melox.ui.settings.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ProviderAccountAction {
    Logout,
    SwitchAccount,
}

private data class PendingProviderAccountAction(
    val source: MusicSource,
    val action: ProviderAccountAction,
)

/**
 * Music services are a data/account concern, not a settings-presentation concern.
 *
 * The canonical MeloX SettingsScreen is always rendered regardless of the selected
 * provider. Switching NetEase/QQ/Kugou therefore never swaps out playback, lyrics,
 * appearance, tab-layout or general settings. This wrapper only owns the small
 * service/account control surface layered above the canonical settings page.
 */
@Composable
fun ProviderSettingsHub(
    currentSource: MusicSource,
    onSourceSelected: (MusicSource) -> Unit,
    neteaseSession: NeteaseSessionStore,
    onNeteaseLogin: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenServices: () -> Unit,
    onOpenMessages: () -> Unit,
    currentSourceId: com.lladlam.melox.core.music.model.SourceId = com.lladlam.melox.core.music.model.SourceId.fromBuiltIn(currentSource),
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val accountManager = remember(neteaseSession) {
        ProviderAccountManager(context, neteaseSessionStore = neteaseSession)
    }

    var showServiceDialog by remember { mutableStateOf(false) }
    var showQQLogin by remember(currentSource) { mutableStateOf(false) }
    var showQishuiLogin by remember(currentSource) { mutableStateOf(false) }
    var showKugouLiteLogin by remember(currentSource) { mutableStateOf(false) }
    var showKuwoLogin by remember(currentSource) { mutableStateOf(false) }
    var showAppleMusicLogin by remember(currentSource) { mutableStateOf(false) }
    var showBilibiliLogin by remember(currentSource) { mutableStateOf(false) }
    var showSpotifyLogin by remember(currentSource) { mutableStateOf(false) }
    var showYouTubeLogin by remember(currentSource) { mutableStateOf(false) }
    var loginRevision by remember(currentSource) { mutableStateOf(0) }
    // ── 音源切换登录拦截（2026-12）────────────────────────────────────────
    // switchPrompt：点某个未登录音源时弹出的确认框目标；pendingAutoSwitch：登录完成后自动切过去的目标。
    var switchPrompt by remember { mutableStateOf<MusicSource?>(null) }
    var pendingAutoSwitch by remember { mutableStateOf<MusicSource?>(null) }
    // ── 已登录账号聚合（2026-12 用户口径）：QQ 先显示 QQ 号，后台拿到昵称再替换。──
    var qqAccountLabel by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(showServiceDialog, loginRevision) {
        if (!showServiceDialog) return@LaunchedEffect
        val qq = QQMusicSessionStore.read(context)
        if (!qq.isLoggedIn) {
            qqAccountLabel = null
            return@LaunchedEffect
        }
        qqAccountLabel = qq.uin.takeIf { it.isNotBlank() }?.let { "QQ 号 $it" } ?: "已登录"
        val profile = withContext(Dispatchers.IO) {
            runCatching { QQMusicApiClient(sessionProvider = { qq }).accountProfile(qq) }.getOrNull()
        }
        val nickname = profile?.nickname?.takeIf { it.isNotBlank() }
        if (nickname != null) qqAccountLabel = nickname
    }
    // 网易云登录在独立 Activity 里完成，回前台后检查并自动切换。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (pendingAutoSwitch == MusicSource.Netease && NeteaseSessionStore.readCookie(context).isNotBlank()) {
            pendingAutoSwitch = null
            onSourceSelected(MusicSource.Netease)
        }
    }
    var pendingAccountAction by remember { mutableStateOf<PendingProviderAccountAction?>(null) }
    var showLiteVipClaim by remember { mutableStateOf(false) }
    var liteVipClaimMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    var unifiedEnabled by remember {
        mutableStateOf(MusicProviderSelectionStore.unifiedEnabled(context))
    }
    var unifiedSources by remember {
        mutableStateOf(MusicProviderSelectionStore.unifiedSources(context))
    }

    // Automatic playback source fallback stays disabled until the resolver has a
    // rights-aware implementation. This is independent from the canonical settings.
    LaunchedEffect(Unit) {
        MusicProviderSelectionStore.setAutomaticFallbackEnabled(context, false)
    }

    if (showQishuiLogin) {
        com.lladlam.melox.ui.account.QishuiLoginScreen(
            onDismiss = { showQishuiLogin = false },
            onLoggedIn = {
                showQishuiLogin = false
                loginRevision++
                pendingAutoSwitch?.let { onSourceSelected(it) }
                pendingAutoSwitch = null
            },
        )
        return
    }
    if (showQQLogin) {
        QQMusicLoginScreen(
            onDismiss = { showQQLogin = false },
            onLoggedIn = {
                showQQLogin = false
                loginRevision += 1
                // 音源切换登录拦截：登录成功后同时把当前音源切过去。
                pendingAutoSwitch?.let { onSourceSelected(it) }
                pendingAutoSwitch = null
            },
        )
        return
    }
    if (showKugouLiteLogin) {
        KugouLoginScreen(
            lite = true,
            onDismiss = { showKugouLiteLogin = false },
            onLoggedIn = {
                showKugouLiteLogin = false
                loginRevision += 1
                pendingAutoSwitch?.let { onSourceSelected(it) }
                pendingAutoSwitch = null
            },
        )
        return
    }
    if (showKuwoLogin) {
        KuwoLoginScreen(
            onDismiss = { showKuwoLogin = false },
            onLoggedIn = {
                showKuwoLogin = false
                loginRevision += 1
                pendingAutoSwitch?.let { onSourceSelected(it) }
                pendingAutoSwitch = null
            },
        )
        return
    }
    if (showAppleMusicLogin) {
        AppleMusicLoginScreen(
            onDismiss = { showAppleMusicLogin = false },
            onLoggedIn = {
                showAppleMusicLogin = false
                loginRevision++
                pendingAutoSwitch?.let { onSourceSelected(it) }
                pendingAutoSwitch = null
            },
        )
        return
    }
    if (showBilibiliLogin) {
        BilibiliLoginScreen(
            onDismiss = { showBilibiliLogin = false },
            onLoggedIn = {
                showBilibiliLogin = false
                loginRevision++
                pendingAutoSwitch?.let { onSourceSelected(it) }
                pendingAutoSwitch = null
            },
        )
        return
    }
    if (showSpotifyLogin) {
        SpotifyLoginScreen(
            onDismiss = { showSpotifyLogin = false },
            onLoggedIn = {
                showSpotifyLogin = false
                loginRevision++
                pendingAutoSwitch?.let { onSourceSelected(it) }
                pendingAutoSwitch = null
            },
        )
        return
    }
    if (showYouTubeLogin) {
        YouTubeLoginScreen(
            onDismiss = { showYouTubeLogin = false },
            onLoggedIn = {
                showYouTubeLogin = false
                loginRevision += 1
                pendingAutoSwitch?.let { onSourceSelected(it) }
                pendingAutoSwitch = null
            },
        )
        return
    }

    // Music-service navigation belongs to the account row.  Keeping it there
    // avoids a second floating control competing with the canonical Settings UI.
    SettingsScreen(
        session = neteaseSession,
        source = currentSource,
        sourceId = currentSourceId,
        onLogin = onNeteaseLogin,
        onSourceSelected = onSourceSelected,
        onOpenAccount = onOpenAccount,
        onOpenServices = onOpenServices,
        onOpenMessages = onOpenMessages,
    )

    if (showServiceDialog) {
        val currentAccount = remember(loginRevision, currentSource, showServiceDialog) {
            accountManager.state(currentSource)
        }
        val sourceRevision by MusicProviderSelectionStore.changes.collectAsState()
        val selectedSourceId = remember(sourceRevision) { MusicProviderSelectionStore.selectedSourceId(context) }
        val lxRevision by com.lladlam.melox.core.provider.lxuser.LxUserSourceStore.changes.collectAsState()
        val lxSources = remember(lxRevision) { com.lladlam.melox.core.provider.lxuser.LxUserSourceStore.list(context) }
        val activeLxSourceId = remember(lxRevision) { com.lladlam.melox.core.provider.lxuser.LxUserSourceStore.exclusiveId(context) }
        var thirdPartyEnabled by remember(showServiceDialog) {
            mutableStateOf(com.lladlam.melox.core.music.provider.ThirdPartyMusicSourceConsentStore.enabled(context))
        }
        val plugins by remember(context) { com.lladlam.melox.core.plugin.MeloXPlugins.get(context) }.plugins.collectAsState()
        val enabledPluginSources = remember(plugins) {
            plugins.values
                .filter {
                    it.manifest.isMusicSource &&
                        it.status == com.lladlam.melox.core.plugin.PluginManager.Status.Enabled
                }
                .sortedBy { it.manifest.name }
        }
        MeloXGlassSheet(
            visible = true,
            onDismiss = { showServiceDialog = false },
            modifier = Modifier.fillMaxHeight(0.88f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(stringResource(R.string.provider_music_services), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.provider_switch_source_hint),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                    )
                    Spacer(Modifier.height(14.dp))

                    MusicProviderSelectionStore.visibleSources().forEach { source ->
                        ProviderSourceSelectionRow(
                            source = source,
                            selected = activeLxSourceId == null && source == selectedSourceId.builtIn,
                            accountState = accountManager.state(source),
                            badge = com.lladlam.melox.ui.account.serviceMembership(source, loginRevision),
                            onClick = {
                                // 音源切换登录拦截：任何音源（除本地）未登录都先弹确认框
                                // 「登录 / 稍后」，登录成功后自动切过去（用户报障：哔哩哔哩、
                                // 酷狗概念版等其它音源之前没有登录提示）。
                                showServiceDialog = false
                                if (source == MusicSource.Local || accountManager.state(source).loggedIn) {
                                    if (activeLxSourceId != null || source != selectedSourceId.builtIn) onSourceSelected(source)
                                } else {
                                    switchPrompt = source
                                }
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    // 已添加的 JS 音乐源插件自动列出，点击即切换；未添加时不显示。
                    enabledPluginSources.forEach { state ->
                        val manifest = state.manifest
                        val isSelectedPlugin = activeLxSourceId == null && selectedSourceId == manifest.sourceId
                        ProviderSimpleCard(
                            title = if (isSelectedPlugin) "✓ ${manifest.name}" else manifest.name,
                            subtitle = if (isSelectedPlugin) "当前 JS 音乐源插件 · v${manifest.version}" else "JS 音乐源插件 · v${manifest.version} · 点击切换",
                            onClick = {
                                MusicProviderSelectionStore.setSelectedSourceId(context, manifest.sourceId)
                                showServiceDialog = false
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    // 已添加的第三方 LX JS 音源自动列出，点击即切换独占音源；未添加时不显示。
                    if (lxSources.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "第三方 JS 音源",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f),
                        )
                        Spacer(Modifier.height(7.dp))
                        lxSources.forEach { source ->
                            val isActive = source.id == activeLxSourceId && thirdPartyEnabled
                            val name = source.metadata.name ?: source.id
                            val meta = listOfNotNull(
                                source.metadata.version?.let { "v$it" },
                                source.metadata.author,
                            ).joinToString(" · ")
                            ProviderSimpleCard(
                                title = if (isActive) "✓ $name" else name,
                                subtitle = buildString {
                                    if (meta.isNotBlank()) {
                                        append(meta)
                                        append(" · ")
                                    }
                                    append(if (isActive) "仅使用此音源 · 再点退出" else "点击仅使用此音源")
                                },
                                onClick = {
                                    if (!thirdPartyEnabled) {
                                        com.lladlam.melox.core.music.provider.ThirdPartyMusicSourceConsentStore.accept(context)
                                        thirdPartyEnabled = true
                                    }
                                    com.lladlam.melox.core.provider.lxuser.LxUserSourceStore.selectExclusive(context, if (isActive) null else source.id)
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    if (thirdPartyEnabled && activeLxSourceId != null) {
                        com.lladlam.melox.ui.search.ExclusiveCatalogSettings(activeLxSourceId)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.provider_current_account),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f),
                    )
                    Spacer(Modifier.height(7.dp))

                    ProviderSimpleCard(
                        currentSource.displayName,
                        when {
                            currentSource == MusicSource.Local -> stringResource(R.string.provider_local_no_login)
                            currentAccount.loggedIn && !currentAccount.accountId.isNullOrBlank() ->
                                stringResource(R.string.provider_logged_in_id, currentAccount.accountId!!)
                            currentAccount.loggedIn -> stringResource(R.string.provider_logged_in)
                            else -> stringResource(R.string.provider_logged_out_tap)
                        },
                        source = currentSource,
                        onClick = if (currentAccount.loggedIn) null else {
                            {
                                showServiceDialog = false
                                when (currentSource) {
                                    MusicSource.Netease -> onNeteaseLogin()
                                    MusicSource.QQMusic -> showQQLogin = true
                                    MusicSource.Qishui -> showQishuiLogin = true
                                    MusicSource.Kugou -> Unit
                                    MusicSource.KugouLite -> showKugouLiteLogin = true
                                    MusicSource.Kuwo -> showKuwoLogin = true
                                    MusicSource.AppleMusic -> showAppleMusicLogin = true
                                    MusicSource.Bilibili -> showBilibiliLogin = true
                                     MusicSource.Spotify -> showSpotifyLogin = true
                                     MusicSource.YouTubeMusic -> showYouTubeLogin = true
                                     MusicSource.Jellyfin -> Unit
                                    MusicSource.Local -> Unit
                                }
                            }
                        },
                    )

                    if (currentAccount.loggedIn) {
                        if (currentSource == MusicSource.KugouLite) {
                            Spacer(Modifier.height(8.dp))
                            ProviderSimpleCard(
                                stringResource(R.string.provider_kugou_lite_daily_vip),
                                stringResource(R.string.provider_kugou_lite_daily_vip_subtitle),
                                onClick = {
                                    showServiceDialog = false
                                    liteVipClaimMessage = null
                                    showLiteVipClaim = true
                                },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        ProviderSimpleCard(
                            stringResource(R.string.provider_switch_account),
                            when (currentSource) {
                                MusicSource.Netease -> stringResource(R.string.provider_switch_netease)
                                MusicSource.QQMusic -> stringResource(R.string.provider_switch_qq)
                                MusicSource.Kugou -> stringResource(R.string.provider_switch_kugou)
                                MusicSource.KugouLite -> stringResource(R.string.provider_switch_kugou_lite)
                                MusicSource.Kuwo -> stringResource(R.string.provider_switch_kuwo)
                                MusicSource.AppleMusic -> stringResource(R.string.provider_switch_apple)
                                MusicSource.Bilibili -> stringResource(R.string.provider_switch_bilibili)
                                MusicSource.Spotify -> stringResource(R.string.provider_switch_spotify)
                                MusicSource.YouTubeMusic -> stringResource(R.string.provider_switch_youtube)
                                MusicSource.Jellyfin -> stringResource(R.string.provider_switch_jellyfin)
                                MusicSource.Local -> stringResource(R.string.provider_switch_local)
                                MusicSource.Qishui -> "清除汽水音乐登录状态后，使用抖音重新扫码"
                            },
                            onClick = {
                                showServiceDialog = false
                                pendingAccountAction = PendingProviderAccountAction(
                                    source = currentSource,
                                    action = ProviderAccountAction.SwitchAccount,
                                )
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                        ProviderSimpleCard(
                            stringResource(R.string.provider_logout_title, currentSource.displayName),
                            stringResource(R.string.provider_logout_subtitle),
                            onClick = {
                                showServiceDialog = false
                                pendingAccountAction = PendingProviderAccountAction(
                                    source = currentSource,
                                    action = ProviderAccountAction.Logout,
                                )
                            },
                        )
                    }

                    // ── 已登录的所有音乐源账号（2026-12 用户口径：账号区显示所有已登录音源）──
                    val loggedInSources = MusicProviderSelectionStore.visibleSources()
                        .filter { accountManager.state(it).loggedIn }
                    if (loggedInSources.size > 1 ||
                        (loggedInSources.size == 1 && loggedInSources.first() != currentSource)
                    ) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "已登录的账号",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f),
                        )
                        Spacer(Modifier.height(7.dp))
                        loggedInSources.forEach { logged ->
                            val subtitle = when (logged) {
                                MusicSource.Netease -> neteaseSession.profile?.nickname
                                    ?.takeIf { it.isNotBlank() } ?: "已登录"
                                MusicSource.QQMusic -> qqAccountLabel ?: "已登录"
                                MusicSource.Local -> "本地音乐库 · 完全离线"
                                else -> accountManager.state(logged).accountId
                                    ?.takeIf { it.isNotBlank() } ?: "已登录"
                            }
                            ProviderSimpleCard(
                                logged.displayName,
                                subtitle,
                                onClick = {
                                    showServiceDialog = false
                                    if (logged != currentSource) onSourceSelected(logged)
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    if (currentSource == MusicSource.YouTubeMusic && currentAccount.loggedIn) {
                        YouTubeAccountControls(onRelogin = {
                            showServiceDialog = false
                            showYouTubeLogin = true
                        })
                        Spacer(Modifier.height(16.dp))
                    }
                    Text(
                        stringResource(R.string.provider_cross_search),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f),
                    )
                    Spacer(Modifier.height(7.dp))
                    ProviderSettingToggle(
                        title = stringResource(R.string.provider_unified_title),
                        subtitle = stringResource(R.string.provider_unified_subtitle_hub),
                        checked = unifiedEnabled,
                        onCheckedChange = { enabled ->
                            unifiedEnabled = enabled
                            MusicProviderSelectionStore.setUnifiedEnabled(context, enabled)
                            unifiedSources = MusicProviderSelectionStore.unifiedSources(context)
                        },
                    )

                    if (unifiedEnabled) {
                        Spacer(Modifier.height(8.dp))
                        MusicProviderSelectionStore.visibleSources().forEach { source ->
                            val account = accountManager.state(source)
                            ProviderSettingToggle(
                                title = source.displayName,
                                source = source,
                                subtitle = when {
                                    source == currentSource && account.loggedIn -> stringResource(R.string.provider_source_logged_in)
                                    source == currentSource -> stringResource(R.string.provider_source_logged_out)
                                    account.loggedIn -> stringResource(R.string.provider_unified_logged_in)
                                    else -> stringResource(R.string.provider_unified_logged_out)
                                },
                                checked = source in unifiedSources,
                                onCheckedChange = { enabled ->
                                    unifiedSources = MusicProviderSelectionStore.setUnifiedSourceEnabled(
                                        context = context,
                                        source = source,
                                        enabled = enabled,
                                    )
                                },
                            )
                            Spacer(Modifier.height(7.dp))
                        }
                    }
            }
            MeloXGlassButton(
                onClick = { showServiceDialog = false },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                style = MeloXGlassButtonStyle.BorderedProminent,
            ) { Text(stringResource(R.string.action_done)) }
        }
    }

    // ── 音源切换登录拦截确认框（2026-12）────────────────────────────────────
    // 覆盖**所有**未登录音源（哔哩哔哩/酷狗概念版/汽水等，用户报障之前只有 QQ/网易云有提示）。
    switchPrompt?.let { target ->
        MeloXGlassDialog(visible = true, onDismiss = { switchPrompt = null }) {
            Text(
                "登录后可以同步歌单与收藏。现在登录${target.displayName}？",
                style = MaterialTheme.typography.titleLarge,
            )
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MeloXGlassButton(
                    onClick = {
                        // 「稍后」= 不登录也**不切换**（用户报障：点稍后音源还是被切过去了）。
                        switchPrompt = null
                    },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.Plain,
                ) { Text("稍后") }
                MeloXGlassButton(
                    onClick = {
                        switchPrompt = null
                        pendingAutoSwitch = target
                        when (target) {
                            MusicSource.Netease -> onNeteaseLogin()
                            MusicSource.QQMusic -> showQQLogin = true
                            MusicSource.Qishui -> showQishuiLogin = true
                            MusicSource.KugouLite -> showKugouLiteLogin = true
                            MusicSource.Kuwo -> showKuwoLogin = true
                            MusicSource.AppleMusic -> showAppleMusicLogin = true
                            MusicSource.Bilibili -> showBilibiliLogin = true
                            MusicSource.Spotify -> showSpotifyLogin = true
                            MusicSource.YouTubeMusic -> showYouTubeLogin = true
                            else -> Unit
                        }
                    },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.BorderedProminent,
                ) { Text("登录") }
            }
        }
    }

    pendingAccountAction?.let { pending ->
        val actionTitle = when (pending.action) {
            ProviderAccountAction.Logout -> stringResource(R.string.provider_logout_confirm, pending.source.displayName)
            ProviderAccountAction.SwitchAccount -> stringResource(R.string.provider_switch_confirm, pending.source.displayName)
        }
        val actionBody = when (pending.action) {
            ProviderAccountAction.Logout -> stringResource(R.string.provider_logout_body)
            ProviderAccountAction.SwitchAccount -> stringResource(R.string.provider_switch_body)
        }
        MeloXGlassDialog(
            visible = true,
            onDismiss = { pendingAccountAction = null },
        ) {
            Text(actionTitle, style = MaterialTheme.typography.titleLarge)
            Text(
                actionBody,
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MeloXGlassButton(
                    onClick = { pendingAccountAction = null },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.Plain,
                ) { Text(stringResource(R.string.action_cancel)) }
                MeloXGlassButton(
                    onClick = {
                        when (pending.action) {
                            ProviderAccountAction.Logout -> accountManager.logout(pending.source)
                            ProviderAccountAction.SwitchAccount -> accountManager.prepareAccountSwitch(pending.source)
                        }
                        loginRevision += 1
                        pendingAccountAction = null
                        if (pending.action == ProviderAccountAction.SwitchAccount) {
                            when (pending.source) {
                                MusicSource.Netease -> onNeteaseLogin()
                                MusicSource.QQMusic -> showQQLogin = true
                                MusicSource.Qishui -> showQishuiLogin = true
                                MusicSource.Kugou -> Unit
                                MusicSource.KugouLite -> showKugouLiteLogin = true
                                MusicSource.Kuwo -> showKuwoLogin = true
                                MusicSource.AppleMusic -> showAppleMusicLogin = true
                                MusicSource.Bilibili -> showBilibiliLogin = true
                                MusicSource.Spotify -> showSpotifyLogin = true
                                MusicSource.YouTubeMusic -> showYouTubeLogin = true
                                MusicSource.Jellyfin -> Unit
                                MusicSource.Local -> Unit
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    style = if (pending.action == ProviderAccountAction.Logout) {
                        MeloXGlassButtonStyle.Destructive
                    } else {
                        MeloXGlassButtonStyle.BorderedProminent
                    },
                ) { Text(if (pending.action == ProviderAccountAction.Logout) stringResource(R.string.provider_logout) else stringResource(R.string.provider_continue)) }
            }
        }
    }

    if (showLiteVipClaim) {
        MeloXGlassDialog(visible = true, onDismiss = { showLiteVipClaim = false }) {
            Text(stringResource(R.string.provider_kugou_lite_daily_vip), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.provider_kugou_lite_daily_vip_body),
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
            )
            liteVipClaimMessage?.let {
                Text(it, modifier = Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.primary)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MeloXGlassButton(
                    onClick = { showLiteVipClaim = false },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.Plain,
                ) { Text(stringResource(R.string.action_cancel)) }
                MeloXGlassButton(
                    onClick = {
                        scope.launch {
                            val provider = KugouLiteProvider(
                                sessionProvider = { KugouSessionStore.readLite(context) },
                                persistAuth = { auth -> KugouSessionStore.updateLiteEntitlements(context, auth = auth) },
                                persistDfid = { dfid -> KugouSessionStore.updateLiteDfid(context, dfid) },
                                persistVip = { vip ->
                                    KugouSessionStore.updateLiteEntitlements(
                                        context = context,
                                        vipType = vip.vipType,
                                        vipExpiresAtEpochSeconds = vip.expiresAtEpochSeconds,
                                        superVip = vip.superVip,
                                        vipActive = vip.isVip,
                                        freeListenEligible = vip.freeListen,
                                    )
                                },
                            )
                            liteVipClaimMessage = runCatching { provider.claimDailyVip() }
                                .fold(
                                    onSuccess = { uiResources.getString(R.string.provider_kugou_lite_daily_vip_done) },
                                    onFailure = { it.message ?: uiResources.getString(R.string.provider_kugou_lite_daily_vip_failed) },
                                )
                            loginRevision += 1
                        }
                    },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.BorderedProminent,
                ) { Text(stringResource(R.string.provider_kugou_lite_daily_vip_claim)) }
            }
        }
    }
}

@Composable
private fun ProviderSourceSelectionRow(
    source: MusicSource,
    selected: Boolean,
    accountState: ProviderAccountManager.AccountState,
    badge: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .meloXContentSurface(
                shape = RoundedCornerShape(20.dp),
                surfaceColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.045f),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MusicServiceIcon(source)
        Spacer(Modifier.padding(start = 10.dp))
        Column(Modifier.weight(1f)) {
            Text(source.displayName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    selected && accountState.loggedIn -> stringResource(R.string.provider_source_logged_in)
                    selected -> stringResource(R.string.provider_source_current)
                    accountState.loggedIn -> stringResource(R.string.provider_logged_in)
                    else -> stringResource(R.string.provider_not_signed_in)
                },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f),
            )
        }
        badge?.let { com.lladlam.melox.ui.account.MembershipBadge(it) }
        Text(
            if (selected) "✓" else "",
            color = com.lladlam.melox.ui.glass.MeloXSystemColors.Red,
            fontSize = 19.sp,
        )
    }
}
