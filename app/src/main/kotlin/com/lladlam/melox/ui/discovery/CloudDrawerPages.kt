package com.lladlam.melox.ui.discovery

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.SourceId
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.account.AccountHomeScreen
import com.lladlam.melox.ui.account.NeteaseLoginScreen
import com.lladlam.melox.ui.cloud.MeloXCloudMusicScreen
import com.lladlam.melox.ui.glass.LocalMeloXBackdrop
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.history.PlaybackHistoryScreen
import com.lladlam.melox.ui.layout.AdaptiveActivityPage
import com.lladlam.melox.ui.layout.LocalStatusBarReserved
import com.lladlam.melox.ui.library.LibraryScreen
import com.lladlam.melox.ui.podcast.MeloXPodcastScreen
import com.lladlam.melox.ui.search.SearchBackAction
import com.lladlam.melox.ui.search.SearchScreen

@Composable
internal fun DrawerAccountPage(session: NeteaseSessionStore, back: () -> Unit) {
    // Keep the login form through its closing animation even when the cookie changes.
    val login = rememberSaveable { !session.isLoggedIn }
    val userId = session.profile?.userId
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            login -> NeteaseLoginScreen(session = session, onDismiss = back, onLoggedIn = back)
            !session.isLoggedIn -> LaunchedEffect(Unit) { back() }
            userId != null -> AccountHomeScreen(userId, back)
            else -> {
                var retry by remember { mutableIntStateOf(0) }
                LaunchedEffect(session, retry) { session.refreshProfile() }
                DrawerPageFrame(back) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (session.isRefreshing || session.errorMessage == null) CircularProgressIndicator()
                        else TextButton(onClick = { retry++ }) { Text("账号信息加载失败，点击重试") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DrawerTabPage(
    route: String, session: NeteaseSessionStore, back: () -> Unit, onLogin: () -> Unit,
    onOpenRecognition: () -> Unit, settings: @Composable () -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.background).layerBackdrop(backdrop))
        CompositionLocalProvider(LocalMeloXBackdrop provides backdrop) {
            if (route == AppTab.Search.name) {
                SearchPageContent(MusicSource.Netease, back, onOpenRecognition)
            } else if (route == AppTab.Settings.name) {
                DrawerSettingsFrame(back, settings)
            } else {
                var librarySettings by rememberSaveable { mutableStateOf(false) }
                DrawerPageFrame(back) {
                    when (route) {
                        AppTab.History.name -> PlaybackHistoryScreen(false, SourceId.fromBuiltIn(MusicSource.Netease))
                        AppTab.Library.name -> LibraryScreen(
                            session = session, onLogin = onLogin, onOpenSettings = { librarySettings = true },
                        )
                        AppTab.Downloads.name -> LibraryScreen(
                            session = session, onLogin = onLogin, forcedPageName = "Downloads",
                        )
                        AppTab.Cloud.name -> MeloXCloudMusicScreen()
                        AppTab.Podcasts.name -> MeloXPodcastScreen(onExit = back)
                        AppTab.Explore.name -> MeloXExploreScreen()
                        else -> LaunchedEffect(Unit) { back() }
                    }
                }
                if (librarySettings) {
                    AdaptiveActivityPage(isTopPage = true, onBack = { librarySettings = false }) { close ->
                        DrawerSettingsFrame(close, settings)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchPageContent(source: MusicSource, back: () -> Unit, onOpenRecognition: () -> Unit) {
    val clear = remember { mutableStateOf(SearchBackAction.SwitchToHome) }
    var action by remember { mutableStateOf(SearchBackAction.SwitchToHome) }
    BackHandler(action != SearchBackAction.SwitchToHome) { clear.value = action }
    SearchScreen(
        source = source, backClearSignal = clear, onSearchBackState = { action = it },
        onSearchExit = back, onOpenRecognition = onOpenRecognition,
    )
}

internal const val HomeSearchOrigin = "service_header_Search"

@Composable
internal fun HomeSearchPage(source: MusicSource, flight: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
     onDismiss: () -> Unit, onOpenRecognition: () -> Unit) {
    AdaptiveActivityPage(isTopPage = true, sourceKey = HomeSearchOrigin, headerFlight = flight, onBack = onDismiss) { back ->
        val backdrop = rememberLayerBackdrop()
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.background).layerBackdrop(backdrop))
            CompositionLocalProvider(LocalMeloXBackdrop provides backdrop) {
                SearchPageContent(source, back, onOpenRecognition)
            }
        }
    }
}

internal class DrawerPageHeader(val title: String, val up: () -> Unit)
internal val LocalDrawerSettingsBack = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
private fun DrawerSettingsFrame(back: () -> Unit, settings: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        CompositionLocalProvider(LocalStatusBarReserved provides true, LocalDrawerSettingsBack provides back) {
            settings()
        }
    }
}

@Composable
internal fun DrawerBackRow(back: () -> Unit, title: String? = null) {
    val ink = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.clickable(role = Role.Button, onClick = back)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MeloXSymbolIcon(MeloXSymbol.ChevronLeft, Modifier.size(18.dp), ink, iconSize = 16.sp)
        Text("返回", Modifier.padding(start = 4.dp), color = ink, fontSize = 16.sp)
        if (title != null) Text(title, Modifier.padding(start = 20.dp), color = ink, fontSize = 19.sp)
    }
}

internal val LocalDrawerPageHeader = staticCompositionLocalOf<MutableState<DrawerPageHeader?>?> { null }

@Composable
private fun DrawerPageFrame(back: () -> Unit, content: @Composable () -> Unit) {
    val header = remember { mutableStateOf<DrawerPageHeader?>(null) }
    val child = header.value
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        DrawerBackRow(child?.up ?: back, child?.title)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            CompositionLocalProvider(LocalStatusBarReserved provides true, LocalDrawerPageHeader provides header) { content() }
        }
    }
}
