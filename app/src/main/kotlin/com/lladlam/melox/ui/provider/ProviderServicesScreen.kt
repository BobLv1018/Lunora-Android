package com.lladlam.melox.ui.provider

import com.lladlam.melox.ui.onUiFailure

import com.lladlam.melox.core.plugin.PluginUiSlot
import com.lladlam.melox.ui.plugin.PluginUiEntries
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lladlam.melox.R
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.core.music.provider.ProviderAccountManager
import com.lladlam.melox.core.music.provider.ThirdPartyMusicSourceConsentStore
import com.lladlam.melox.core.provider.lxuser.LxUserSourceStore
import com.lladlam.melox.core.provider.jellyfin.JellyfinSessionStore
import com.lladlam.melox.core.provider.local.LocalMediaScanner
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.core.provider.local.LocalScanRoot
import com.lladlam.melox.ui.MeloXBottomContentClearance
import com.lladlam.melox.ui.account.KugouLoginScreen
import com.lladlam.melox.ui.account.KuwoLoginScreen
import com.lladlam.melox.ui.account.QQMusicLoginScreen
import com.lladlam.melox.ui.account.AppleMusicLoginScreen
import com.lladlam.melox.ui.account.BilibiliLoginScreen
import com.lladlam.melox.ui.account.SpotifyLoginScreen
import com.lladlam.melox.ui.account.YouTubeLoginScreen
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.glass.MeloXGlassButtonStyle
import com.lladlam.melox.ui.glass.MeloXGlassDialog
import com.lladlam.melox.ui.glass.MeloXGlassToggle
import com.lladlam.melox.ui.glass.MeloXIosGroupedList
import com.lladlam.melox.ui.glass.MeloXIosListRow
import com.lladlam.melox.ui.glass.MeloXIosTopBar
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.MeloXSystemColors
import com.lladlam.melox.ui.glass.MeloXGlassTextField
import com.lladlam.melox.ui.legal.MeloXLegalDocument
import com.lladlam.melox.ui.legal.MeloXLegalDocumentDialog
import com.lladlam.melox.ui.legal.MeloXThirdPartyMusicSourceConsentDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ServicesAccountAction { Logout, Switch }

@Composable
fun ProviderServicesScreen(
    currentSource: MusicSource,
    onSourceSelected: (MusicSource) -> Unit,
    neteaseSession: NeteaseSessionStore,
    onNeteaseLogin: () -> Unit,
    onBack: () -> Unit,
) {
    val uiResources = LocalResources.current
    val context = LocalContext.current
    val sourceRevision by MusicProviderSelectionStore.changes.collectAsState()
    val selectedId = remember(sourceRevision) { MusicProviderSelectionStore.selectedSourceId(context) }
    val accountManager = remember(neteaseSession) {
        ProviderAccountManager(context, neteaseSessionStore = neteaseSession)
    }
    var showQQLogin by remember(currentSource) { mutableStateOf(false) }
    var showQishuiLogin by remember(currentSource) { mutableStateOf(false) }
    var showKugouLiteLogin by remember(currentSource) { mutableStateOf(false) }
    var showKuwoLogin by remember(currentSource) { mutableStateOf(false) }
    var showAppleMusicLogin by remember(currentSource) { mutableStateOf(false) }
    var showBilibiliLogin by remember(currentSource) { mutableStateOf(false) }
    var showSpotifyLogin by remember(currentSource) { mutableStateOf(false) }
    var showYouTubeLogin by remember(currentSource) { mutableStateOf(false) }
    var loginRevision by remember(currentSource) { mutableStateOf(0) }
    val welcome = com.lladlam.melox.ui.discovery.LocalWelcomeAvatar.current
    LaunchedEffect(loginRevision) {
        if (loginRevision > 0 && welcome != null) welcome.revision++
    }
    var pendingAction by remember { mutableStateOf<Pair<MusicSource, ServicesAccountAction>?>(null) }
    var unifiedEnabled by remember { mutableStateOf(MusicProviderSelectionStore.unifiedEnabled(context)) }
    var unifiedSources by remember { mutableStateOf(MusicProviderSelectionStore.unifiedSources(context)) }
    var thirdPartySourcesEnabled by remember { mutableStateOf(ThirdPartyMusicSourceConsentStore.enabled(context)) }
    var membershipFallbackOnly by remember { mutableStateOf(ThirdPartyMusicSourceConsentStore.membershipFallbackOnly(context)) }
    var showThirdPartySourceConsent by remember { mutableStateOf(false) }
    var showThirdPartySourceAgreement by remember { mutableStateOf(false) }
    val lxRevision by LxUserSourceStore.changes.collectAsState()
    val lxSources = remember(lxRevision) { LxUserSourceStore.list(context) }
    val activeLxSourceId = remember(lxRevision) { LxUserSourceStore.exclusiveId(context) }
    val pluginManager = remember(context) { com.lladlam.melox.core.plugin.MeloXPlugins.get(context) }
    val plugins by pluginManager.plugins.collectAsState()
    val enabledPluginSources = remember(plugins) {
        plugins.values
            .filter {
                it.manifest.isMusicSource &&
                    it.status == com.lladlam.melox.core.plugin.PluginManager.Status.Enabled
            }
            .sortedBy { it.manifest.name }
    }
    var pendingDeleteLxSource by remember { mutableStateOf<com.lladlam.melox.core.provider.lxuser.LxUserSourceRecord?>(null) }
    var showLxImportDialog by remember { mutableStateOf(false) }
    // ── 音源切换登录拦截（2026-12）────────────────────────────────────────
    // switchPrompt：点某个未登录音源时弹出的「登录后可以同步歌单与收藏」确认框目标。
    // pendingAutoSwitch：确认登录后，登录完成（QQ 在 onLoggedIn、网易云在回前台后）自动切过去的目标音源。
    var switchPrompt by remember { mutableStateOf<MusicSource?>(null) }
    var pendingAutoSwitch by remember { mutableStateOf<MusicSource?>(null) }
    // 网易云登录在独立 Activity 里完成，回前台后检查并自动切换。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (pendingAutoSwitch == MusicSource.Netease && NeteaseSessionStore.readCookie(context).isNotBlank()) {
            pendingAutoSwitch = null
            onSourceSelected(MusicSource.Netease)
        }
    }
    var lxImportUrl by remember { mutableStateOf("") }
    var lxImportError by remember { mutableStateOf<String?>(null) }
    var showJellyfinDialog by remember { mutableStateOf(false) }
    var jellyfinConnected by remember { mutableStateOf(false) }
    LaunchedEffect(context, loginRevision) {
        jellyfinConnected = withContext(Dispatchers.IO) { JellyfinSessionStore.read(context).isLoggedIn }
    }
    val localRepository = remember(context) { LocalMusicRepository(context) }
    var localTrackCount by remember { mutableStateOf(0) }
    var localScanRoots by remember { mutableStateOf(emptyList<LocalScanRoot>()) }
    var localStateRevision by remember { mutableIntStateOf(0) }
    var localScanBusy by remember { mutableStateOf(false) }
    var localScanMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val localScanner = remember(context) { LocalMediaScanner(context, localRepository) }
    fun scanLocalMusic() {
        if (localScanBusy) return
        localScanBusy = true
        localScanMessage = null
        scope.launch {
            runCatching { localScanner.scanAll() }
                .onSuccess { records ->
                    localTrackCount = records.size
                    localScanMessage = uiResources.getString(R.string.provider_scanned_count, records.size)
                    localStateRevision++
                }
                .onUiFailure { localScanMessage = it.message ?: uiResources.getString(R.string.provider_scan_failed) }
            localScanBusy = false
        }
    }
    LaunchedEffect(localStateRevision) {
        val snapshot = withContext(Dispatchers.IO) {
            localRepository.tracks().size to localRepository.scanRoots()
        }
        localTrackCount = snapshot.first
        localScanRoots = snapshot.second
    }
    val localPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) scanLocalMusic() else localScanMessage = uiResources.getString(R.string.provider_audio_permission)
    }
    val localTreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val saved = runCatching {
            val flags = persistableTreeFlags(context, uri)
            localRepository.addScanRoot(LocalScanRoot(uri.toString(), flags))
        }.onUiFailure { localScanMessage = it.message ?: uiResources.getString(R.string.provider_folder_auth_failed) }
        if (saved.isSuccess) scanLocalMusic()
    }
    fun requestLocalScan() {
        if (Build.VERSION.SDK_INT >= 33) {
            localPermissionLauncher.launch(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            localPermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    val lxFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val failures = mutableListOf<String>()
            var imported = 0
            uris.forEachIndexed { index, uri ->
                runCatching {
                    val script = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: error(uiResources.getString(R.string.provider_source_unreadable))
                    }
                    withContext(Dispatchers.IO) { LxUserSourceStore.import(context, script) }
                }.onSuccess {
                    imported++
                }.onUiFailure {
                    failures += uiResources.getString(R.string.provider_file_import_failed, index + 1, it.message ?: uiResources.getString(R.string.provider_import_generic_failed))
                }
            }
            lxImportError = when {
                failures.isEmpty() -> uiResources.getString(R.string.provider_imported_count, imported)
                imported > 0 -> uiResources.getString(R.string.provider_imported_partial, imported, failures.size, failures.joinToString("\n"))
                else -> failures.joinToString("\n")
            }
            showLxImportDialog = true
        }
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
                loginRevision++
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
                loginRevision++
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
                loginRevision++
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
                loginRevision++
                pendingAutoSwitch?.let { onSourceSelected(it) }
                pendingAutoSwitch = null
            },
        )
        return
    }

    val badges = mutableMapOf<MusicSource, String?>()
    MusicProviderSelectionStore.visibleSources().forEach { provider ->
        badges[provider] = com.lladlam.melox.ui.account.serviceMembership(provider, loginRevision)
    }
    val currentAccount = remember(loginRevision, currentSource) {
        accountManager.state(currentSource)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 18.dp, bottom = MeloXBottomContentClearance),
    ) {
        MeloXIosTopBar(
            title = stringResource(R.string.provider_music_services),
            contentPadding = PaddingValues(horizontal = 0.dp),
            navigation = {
                Box(
                    Modifier
                        .size(44.dp)
                        .clickable(role = Role.Button, onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    MeloXSymbolIcon(MeloXSymbol.ChevronLeft, Modifier.size(28.dp), MaterialTheme.colorScheme.onBackground, iconSize = 24.sp)
                }
            },
        )
        Spacer(Modifier.size(26.dp))

        ServicesSectionLabel(stringResource(R.string.provider_sources))
        val builtInSources = MusicProviderSelectionStore.visibleSources()
        MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
            builtInSources.forEachIndexed { index, source ->
                val account = remember(loginRevision, source) { accountManager.state(source) }
                MeloXIosListRow(
                    title = source.displayName,
                    leading = { MusicServiceIcon(source) },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            badges[source]?.let { com.lladlam.melox.ui.account.MembershipBadge(it) }
                            if (activeLxSourceId == null && source == selectedId.builtIn)
                                MeloXSymbolIcon(MeloXSymbol.Check, Modifier.size(21.dp), MeloXSystemColors.Red)
                        }
                    },
                    onClick = {
                        // 音源切换登录拦截：任何音源（除本地）未登录都先弹确认框
                        // 「登录 / 稍后」，登录成功后自动切过去（用户报障：哔哩哔哩、
                        // 酷狗概念版等其它音源之前没有登录提示）。
                        if (source == MusicSource.Local || account.loggedIn) {
                            onSourceSelected(source)
                        } else {
                            switchPrompt = source
                        }
                    },
                    showTopSeparator = index > 0,
                )
            }
            // 已启用且声明为音乐源的第三方 JS 插件自动显示在音源列表内，点击即可切换；未添加时不显示。
            enabledPluginSources.forEach { state ->
                val manifest = state.manifest
                val isSelectedPlugin = activeLxSourceId == null && selectedId == manifest.sourceId
                MeloXIosListRow(
                    title = manifest.name,
                    subtitle = "JS 音乐源插件 · v${manifest.version}",
                    leading = {
                        MeloXSymbolIcon(
                            MeloXSymbol.MusicNote,
                            Modifier.size(25.dp),
                            if (isSelectedPlugin) MeloXSystemColors.Red else MaterialTheme.colorScheme.onSurface.copy(alpha = .70f),
                        )
                    },
                    trailing = if (isSelectedPlugin) {
                        { MeloXSymbolIcon(MeloXSymbol.Check, Modifier.size(21.dp), MeloXSystemColors.Red) }
                    } else null,
                    onClick = {
                        MusicProviderSelectionStore.setSelectedSourceId(context, manifest.sourceId)
                        com.lladlam.melox.ui.discovery.ServicePreparation.selectCurrent(context)
                    },
                    showTopSeparator = true,
                )
            }
        }

        // 已添加的第三方 JS 音源（LX 脚本）自动显示在音乐服务顶部，点击即可切换独占音源；未添加时完全隐藏。
        if (lxSources.isNotEmpty()) {
            Spacer(Modifier.size(20.dp))
            ServicesSectionLabel("第三方 JS 音源")
            MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
                lxSources.forEachIndexed { index, source ->
                    val isActive = source.id == activeLxSourceId && thirdPartySourcesEnabled
                    val meta = listOfNotNull(
                        source.metadata.version?.let { "v$it" },
                        source.metadata.author,
                    ).joinToString(" · ")
                    MeloXIosListRow(
                        title = source.metadata.name ?: source.id,
                        subtitle = buildString {
                            if (meta.isNotBlank()) {
                                append(meta)
                                append(" · ")
                            }
                            append(if (isActive) "仅使用此音源 · 再点退出" else "点击仅使用此音源")
                        },
                        leading = {
                            MeloXSymbolIcon(
                                MeloXSymbol.MusicNote,
                                Modifier.size(25.dp),
                                if (isActive) MeloXSystemColors.Red else MaterialTheme.colorScheme.onSurface.copy(alpha = .70f),
                            )
                        },
                        trailing = if (isActive) {
                            { MeloXSymbolIcon(MeloXSymbol.Check, Modifier.size(21.dp), MeloXSystemColors.Red) }
                        } else null,
                        onClick = {
                            if (!thirdPartySourcesEnabled) {
                                ThirdPartyMusicSourceConsentStore.accept(context)
                                thirdPartySourcesEnabled = true
                            }
                            LxUserSourceStore.selectExclusive(context, if (isActive) null else source.id)
                            com.lladlam.melox.ui.discovery.ServicePreparation.selectCurrent(context)
                        },
                        showTopSeparator = index > 0,
                    )
                }
            }
            if (thirdPartySourcesEnabled && activeLxSourceId != null) {
                com.lladlam.melox.ui.search.ExclusiveCatalogSettings(activeLxSourceId)
            }
        }

        Spacer(Modifier.size(24.dp))
        ServicesSectionLabel(stringResource(R.string.provider_current_account))
        PluginServiceSection()
        PluginUiEntries(PluginUiSlot.Services, compact = true)
        MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
                MeloXIosListRow(
                    title = currentSource.displayName,
                    subtitle = when {
                        currentSource == MusicSource.Local -> stringResource(R.string.provider_local_no_login)
                        currentAccount.loggedIn && !currentAccount.accountId.isNullOrBlank() -> stringResource(R.string.provider_logged_in_id, currentAccount.accountId)
                    currentAccount.loggedIn -> stringResource(R.string.provider_logged_in)
                    else -> stringResource(R.string.provider_logged_out_tap)
                },
                leading = { MusicServiceIcon(currentSource) },
                trailing = { badges[currentSource]?.let { com.lladlam.melox.ui.account.MembershipBadge(it) } },
                onClick = if (currentAccount.loggedIn) null else {
                    {
                        when (currentSource) {
                            MusicSource.Netease -> onNeteaseLogin()
                            MusicSource.QQMusic -> showQQLogin = true
                            MusicSource.Qishui -> showQishuiLogin = true
                            MusicSource.Kugou -> Unit // Retired source; retained only for stored identities.
                            MusicSource.KugouLite -> showKugouLiteLogin = true
                            MusicSource.Kuwo -> showKuwoLogin = true
                            MusicSource.AppleMusic -> showAppleMusicLogin = true
                            MusicSource.Bilibili -> showBilibiliLogin = true
                            MusicSource.Spotify -> showSpotifyLogin = true
                            MusicSource.YouTubeMusic -> showYouTubeLogin = true
                            MusicSource.Jellyfin -> { showJellyfinDialog = true }
                            MusicSource.Local -> Unit
                        }
                    }
                },
                showTopSeparator = false,
            )
            if (currentAccount.loggedIn) {
                MeloXIosListRow(
                    title = stringResource(R.string.provider_switch_account),
                    subtitle = stringResource(R.string.provider_switch_relogin_subtitle),
                    leading = { MeloXSymbolIcon(MeloXSymbol.Refresh, Modifier.size(24.dp), MeloXSystemColors.Red) },
                    onClick = { pendingAction = currentSource to ServicesAccountAction.Switch },
                )
                MeloXIosListRow(
                    title = stringResource(R.string.provider_logout_title, currentSource.displayName),
                    subtitle = stringResource(R.string.provider_logout_this),
                    leading = { MeloXSymbolIcon(MeloXSymbol.Xmark, Modifier.size(24.dp), MeloXSystemColors.Red) },
                    onClick = { pendingAction = currentSource to ServicesAccountAction.Logout },
                )
            }
        }

        Spacer(Modifier.size(24.dp))
        if (currentSource == MusicSource.YouTubeMusic && currentAccount.loggedIn) {
            YouTubeAccountControls(onRelogin = { showYouTubeLogin = true })
            Spacer(Modifier.size(24.dp))
        }
        // 本地音乐库的扫描 / 目录授权**始终显示**（以前只在当前音源==本地时才出现）。
        // 用户报「音乐库无法显示本地音乐」，最常见的原因就是根本找不到加目录的入口：
        // 必须先切到本地音源才能看到，等于把修复手段藏起来了。
        run {
            ServicesSectionLabel(stringResource(R.string.provider_local_library))
            MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
                MeloXIosListRow(
                    title = if (localScanBusy) stringResource(R.string.provider_scanning_local) else stringResource(R.string.provider_scan_device),
                    subtitle = stringResource(R.string.provider_scan_subtitle, localTrackCount),
                    leading = { MeloXSymbolIcon(MeloXSymbol.Search, Modifier.size(24.dp), MeloXSystemColors.Red) },
                    onClick = { requestLocalScan() },
                    showTopSeparator = false,
                )
                MeloXIosListRow(
                    title = "进入本地模式后自动扫描",
                    trailing = {
                        MeloXGlassToggle(
                            checked = com.lladlam.melox.ui.settings.booleanSetting("playback_auto_local_scan", true),
                            onCheckedChange = {
                                com.lladlam.melox.ui.settings.MeloXSettingsPreferences.setBoolean(context, "playback_auto_local_scan", it)
                            },
                        )
                    },
                    showTopSeparator = true,
                )
                MeloXIosListRow(
                    title = stringResource(R.string.provider_add_folder),
                    leading = { MeloXSymbolIcon(MeloXSymbol.Storage, Modifier.size(24.dp), MeloXSystemColors.Red) },
                    onClick = { localTreeLauncher.launch(null) },
                    showTopSeparator = true,
                )
                localScanMessage?.let { message ->
                    MeloXIosListRow(
                        title = message,
                        leading = { Spacer(Modifier.width(25.dp)) },
                        onClick = null,
                        showTopSeparator = true,
                    )
                }
                localScanRoots.forEach { root ->
                    MeloXIosListRow(
                        title = stringResource(R.string.provider_authorized_folder),
                        subtitle = root.uri,
                        leading = { Spacer(Modifier.width(25.dp)) },
                        detail = stringResource(R.string.provider_remove),
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { localRepository.removeScanRoot(root.uri) }
                                runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(root.uri), root.persistedFlags) }
                                localStateRevision++
                                scanLocalMusic()
                            }
                        },
                        showTopSeparator = true,
                    )
                }
            }
            Spacer(Modifier.size(24.dp))
        }
        ServicesSectionLabel(stringResource(R.string.provider_third_party))
        MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
            MeloXIosListRow(
                title = "Jellyfin",
                subtitle = if (jellyfinConnected) stringResource(R.string.provider_jellyfin_connected) else stringResource(R.string.provider_jellyfin_connect_hint),
                leading = { MusicServiceIcon(MusicSource.Jellyfin) },
                onClick = { showJellyfinDialog = true },
                showTopSeparator = false,
            )
            MeloXIosListRow(
                title = stringResource(R.string.provider_enable_third_party),
                subtitle = stringResource(R.string.provider_third_party_consent_hint),
                leading = { MeloXSymbolIcon(MeloXSymbol.Info, Modifier.size(24.dp), MeloXSystemColors.Red) },
                trailing = {
                    MeloXGlassToggle(
                        checked = thirdPartySourcesEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) showThirdPartySourceConsent = true
                            else {
                                ThirdPartyMusicSourceConsentStore.reject(context)
                                thirdPartySourcesEnabled = false
                            }
                        },
                    )
                },
                showTopSeparator = true,
            )
            if (thirdPartySourcesEnabled) {
                MeloXIosListRow(
                    title = stringResource(R.string.provider_membership_fallback),
                    subtitle = stringResource(R.string.provider_membership_fallback_subtitle),
                    leading = { Spacer(Modifier.width(25.dp)) },
                    trailing = {
                        MeloXGlassToggle(
                            checked = membershipFallbackOnly,
                            onCheckedChange = {
                                membershipFallbackOnly = it
                                ThirdPartyMusicSourceConsentStore.setMembershipFallbackOnly(context, it)
                            },
                        )
                    },
                    showTopSeparator = false,
                )
                ResolverSettingsRows()
                MeloXIosListRow(
                    title = stringResource(R.string.provider_view_third_party_terms),
                    subtitle = stringResource(R.string.provider_third_party_terms_subtitle),
                    leading = { Spacer(Modifier.width(25.dp)) },
                    onClick = { showThirdPartySourceAgreement = true },
                )
            }
        }

        if (thirdPartySourcesEnabled) {
            Spacer(Modifier.size(24.dp))
            ServicesSectionLabel(stringResource(R.string.provider_added_sources))
            MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
                MeloXIosListRow(
                    title = stringResource(R.string.provider_add_source),
                    subtitle = stringResource(R.string.provider_add_source_subtitle),
                    leading = { MeloXSymbolIcon(MeloXSymbol.Plus, Modifier.size(24.dp), MeloXSystemColors.Red) },
                    onClick = { showLxImportDialog = true; lxImportError = null },
                    showTopSeparator = false,
                )
                lxSources.forEach { source ->
                    val isActive = source.id == activeLxSourceId
                    MeloXIosListRow(
                        title = source.metadata.name ?: source.id,
                        subtitle = listOfNotNull(
                            if (isActive) "首页推荐 · 搜索 · 播放" else null,
                            source.metadata.version?.let { "v$it" },
                            source.metadata.author,
                            source.metadata.expirationTime?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.provider_expires, it) },
                        ).joinToString(" · "),
                        leading = { Spacer(Modifier.width(25.dp)) },
                        trailing = {
                            Text(
                                text = stringResource(R.string.provider_delete),
                                color = MeloXSystemColors.Red,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clickable(role = Role.Button) { pendingDeleteLxSource = source }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        },
                        onClick = {
                            LxUserSourceStore.selectExclusive(context, if (isActive) null else source.id)
                            com.lladlam.melox.ui.discovery.ServicePreparation.selectCurrent(context)
                        },
                    )
                }
            }
        }

        Spacer(Modifier.size(24.dp))
        if (activeLxSourceId == null) {
        ServicesSectionLabel(stringResource(R.string.provider_cross_search))
        MeloXIosGroupedList(surfaceColor = MaterialTheme.colorScheme.surface) {
            MeloXIosListRow(
                title = stringResource(R.string.provider_unified_title),
                subtitle = stringResource(R.string.provider_unified_subtitle),
                leading = { MeloXSymbolIcon(MeloXSymbol.Apps, Modifier.size(24.dp), MeloXSystemColors.Red) },
                trailing = {
                    MeloXGlassToggle(
                        checked = unifiedEnabled,
                        onCheckedChange = {
                            unifiedEnabled = it
                            MusicProviderSelectionStore.setUnifiedEnabled(context, it)
                            unifiedSources = MusicProviderSelectionStore.unifiedSources(context)
                        },
                    )
                },
                showTopSeparator = false,
            )
            if (unifiedEnabled) {
                MusicProviderSelectionStore.visibleSources().forEach { source ->
                    val account = accountManager.state(source)
                    MeloXIosListRow(
                        title = source.displayName,
                        subtitle = if (account.loggedIn) stringResource(R.string.provider_unified_participates) else stringResource(R.string.provider_unified_skipped),
                        detail = if (source in unifiedSources) stringResource(R.string.provider_enabled) else "",
                        leading = { MusicServiceIcon(source) },
                        onClick = {
                            unifiedSources = MusicProviderSelectionStore.setUnifiedSourceEnabled(
                                context, source, source !in unifiedSources,
                            )
                        },
                    )
                }
            }
        }
        }
    }

    pendingAction?.let { (source, action) ->
        val isLogout = action == ServicesAccountAction.Logout
        MeloXGlassDialog(visible = true, scrollBody = true, onDismiss = { pendingAction = null }) {
            Text(if (isLogout) stringResource(R.string.provider_logout_confirm, source.displayName) else stringResource(R.string.provider_switch_confirm, source.displayName), style = MaterialTheme.typography.titleLarge)
            Text(
                if (isLogout) stringResource(R.string.provider_logout_short_body) else stringResource(R.string.provider_switch_short_body),
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
            )
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MeloXGlassButton(onClick = { pendingAction = null }, modifier = Modifier.weight(1f), style = MeloXGlassButtonStyle.Plain) { Text(stringResource(R.string.action_cancel)) }
                MeloXGlassButton(
                    onClick = {
                        if (isLogout) accountManager.logout(source) else accountManager.prepareAccountSwitch(source)
                        loginRevision++
                        pendingAction = null
                        if (!isLogout) {
                            when (source) {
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
                                MusicSource.Jellyfin -> showJellyfinDialog = true
                                MusicSource.Local -> Unit
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    style = if (isLogout) MeloXGlassButtonStyle.Destructive else MeloXGlassButtonStyle.BorderedProminent,
                ) { Text(if (isLogout) stringResource(R.string.provider_logout) else stringResource(R.string.provider_continue)) }
            }
        }
    }

    // ── 音源切换登录拦截确认框（2026-12）────────────────────────────────────
    // 「稍后」= 不登录也切过去（用户口径：可以选择登录或稍后）。
    // 覆盖**所有**未登录音源（哔哩哔哩/酷狗概念版/汽水等，用户报障之前只有 QQ/网易云有提示）。
    switchPrompt?.let { target ->
        MeloXGlassDialog(visible = true, scrollBody = true, onDismiss = { switchPrompt = null }) {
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
                            MusicSource.Jellyfin -> showJellyfinDialog = true
                            else -> Unit
                        }
                    },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.BorderedProminent,
                ) { Text("登录") }
            }
        }
    }

    if (showThirdPartySourceConsent) {
        MeloXThirdPartyMusicSourceConsentDialog(
            onReject = { showThirdPartySourceConsent = false },
            onAccept = {
                ThirdPartyMusicSourceConsentStore.accept(context)
                thirdPartySourcesEnabled = true
                showThirdPartySourceConsent = false
            },
        )
    }
    if (showThirdPartySourceAgreement) {
        MeloXLegalDocumentDialog(
            document = MeloXLegalDocument.ThirdPartyMusicSources,
            onDismiss = { showThirdPartySourceAgreement = false },
        )
    }
    if (showLxImportDialog) {
        MeloXGlassDialog(visible = true, scrollBody = true, onDismiss = { showLxImportDialog = false }) {
            Text(stringResource(R.string.provider_import_lx), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.provider_import_lx_hint),
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            MeloXGlassButton(
                // Android file providers often label .js as application/javascript,
                // octet-stream, or provide no MIME type at all.
                onClick = { lxFileLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                style = MeloXGlassButtonStyle.BorderedProminent,
            ) { Text(stringResource(R.string.provider_import_local)) }
            MeloXGlassTextField(
                value = lxImportUrl,
                onValueChange = { lxImportUrl = it },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                placeholder = { Text("https://.../source.js") },
                singleLine = true,
            )
            lxImportError?.let {
                Text(it, modifier = Modifier.padding(top = 7.dp), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MeloXGlassButton(
                    onClick = { showLxImportDialog = false },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.Plain,
                ) { Text(stringResource(R.string.action_cancel)) }
                MeloXGlassButton(
                    onClick = {
                        val url = lxImportUrl.trim()
                        scope.launch {
                            runCatching {
                                require(url.startsWith("https://") || url.startsWith("http://")) { uiResources.getString(R.string.provider_invalid_http) }
                                val script = withContext(Dispatchers.IO) {
                                    val request = okhttp3.Request.Builder().url(url).build()
                                    val client = com.lladlam.melox.core.network.MeloXHttpClient.thirdPartyAndMedia
                                        .newBuilder().callTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build()
                                    client.newCall(request).execute().use { response ->
                                        if (!response.isSuccessful) error(uiResources.getString(R.string.provider_download_failed, response.code))
                                        require(response.body.contentLength() <= LxUserSourceStore.MaxScriptBytes &&
                                            !response.body.source().request(LxUserSourceStore.MaxScriptBytes + 1)) {
                                            "音乐源脚本过大（最大 9 MB）"
                                        }
                                        response.body.string()
                                    }
                                }
                                withContext(Dispatchers.IO) { LxUserSourceStore.import(context, script) }
                            }.onSuccess {
                                lxImportUrl = ""
                                showLxImportDialog = false
                            }.onUiFailure { lxImportError = it.message ?: uiResources.getString(R.string.provider_import_failed) }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.BorderedProminent,
                ) { Text(stringResource(R.string.provider_import)) }
            }
        }
    }
    if (showJellyfinDialog) {
        JellyfinConnectDialog(
            onDismiss = { showJellyfinDialog = false },
            onChanged = { connected ->
                jellyfinConnected = connected
                loginRevision++
            },
        )
    }

    pendingDeleteLxSource?.let { target ->
        MeloXGlassDialog(visible = true, scrollBody = true, onDismiss = { pendingDeleteLxSource = null }) {
            Text("删除第三方 JS 音源？", style = MaterialTheme.typography.titleLarge)
            Text(
                target.metadata.name ?: target.id,
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
            )
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MeloXGlassButton(
                    onClick = { pendingDeleteLxSource = null },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.Plain,
                ) { Text(stringResource(R.string.action_cancel)) }
                MeloXGlassButton(
                    onClick = {
                        LxUserSourceStore.remove(context, target.id)
                        pendingDeleteLxSource = null
                    },
                    modifier = Modifier.weight(1f),
                    style = MeloXGlassButtonStyle.Destructive,
                ) { Text(stringResource(R.string.provider_delete)) }
            }
        }
    }
}

private fun persistableTreeFlags(context: Context, uri: Uri): Int {
    val resolver = context.contentResolver
    val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    val readOnly = Intent.FLAG_GRANT_READ_URI_PERMISSION
    return runCatching {
        resolver.takePersistableUriPermission(uri, readWrite)
        readWrite
    }.getOrElse {
        resolver.takePersistableUriPermission(uri, readOnly)
        readOnly
    }
}

@Composable
private fun ServicesSectionLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = .48f),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
    )
}
