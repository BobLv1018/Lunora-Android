package com.lladlam.melox.ui.discovery

import com.lladlam.melox.ui.library.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lladlam.melox.ui.meloXMorphOrigin
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.library.NeteaseLibraryClient
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.playback.PlaybackCommands
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.layout.AdaptiveActivityPage
import com.lladlam.melox.ui.messages.MessagesPage
import com.lladlam.melox.ui.layout.rememberMeloXStableStatusBarHeight
import com.lladlam.melox.ui.player.MeloXPlaybackUiState
import com.lladlam.melox.ui.player.dockSymbol
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.state.rememberRetainedPageState
import com.lladlam.melox.ui.tabLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

private val rose = Color(0xffe63254)

@Composable
internal fun HeartRadioPage(
    session: NeteaseSessionStore, active: Boolean, beginPlayback: Boolean,
    onBeginConsumed: () -> Unit, onLogin: () -> Unit, embedded: Boolean = false,
) {
    val app = LocalContext.current.applicationContext
    val account = session.cookie
    val signedIn = session.isLoggedIn
    val enabled by rememberUpdatedState(active)
    val consume by rememberUpdatedState(onBeginConsumed)
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false; consume() }
    }
    var songs by rememberRetainedPageState(account) { mutableStateOf<List<SearchSong>>(emptyList()) }
    var requested by remember(account) { mutableIntStateOf(0) }
    var completed by remember(account) { mutableIntStateOf(if (songs.isEmpty()) -1 else 0) }
    var loading by remember(account) { mutableStateOf(false) }
    var error by remember(account) { mutableStateOf<String?>(null) }
    val first = songs.firstOrNull()
    fun play(items: List<SearchSong>, song: SearchSong) {
        if (!enabled || !resumed || session.cookie != account || !signedIn) return
        if (PlaybackCommands.keepCurrentTrack(MusicResourceId(MusicSource.Netease, song.id.toString()))) return
        PlaybackCommands.playQueue(app, items, song.id, heartMode = true)
    }
    LaunchedEffect(account, requested, active, resumed) {
        if (!active || !resumed) return@LaunchedEffect
        if (!signedIn) { consume(); return@LaunchedEffect }
        if (completed == requested) return@LaunchedEffect
        val request = requested
        loading = true
        error = null
        try {
            val result = NeteaseLibraryClient({ account }).heartModeSongs(null).distinctBy { it.id }
            ensureActive()
            if (account != session.cookie) return@LaunchedEffect
            if (result.isEmpty()) error = "没有收到推荐，稍后再试" else songs = result
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = if (failure.message?.contains("收藏歌曲为空") == true) "先收藏几首喜欢的歌，再试试心动模式"
                else "心动推荐暂时不可用，请检查登录状态或网络后重试"
        } finally {
            loading = false
        }
        completed = request
        if (error != null) consume()
    }
    // Restoring this tab or refreshing its recommendations never replaces the current queue.
    LaunchedEffect(beginPlayback, active, resumed, first, signedIn) {
        if (beginPlayback && active && resumed && signedIn && first != null) {
            consume()
            play(songs, first)
        }
    }
    val top = if (embedded) 0.dp else rememberMeloXStableStatusBarHeight()
    val feed = androidx.compose.foundation.lazy.rememberLazyListState()
    val layout = rememberShelfLayout("heart-mode", feed, listOf("tracks"))
    LazyColumn(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(rose.copy(alpha = .16f),
        MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background))),
        state = feed, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = top + (if (embedded) 8.dp else 16.dp), bottom = 186.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("心动模式", color = MaterialTheme.colorScheme.onBackground, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (signedIn && !loading) ServiceButton(MeloXSymbol.Refresh, "换一批") { requested++ }
            }
            Row(Modifier.padding(10.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(Color(0xff762039), Color(0xff3f2046)))).padding(17.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(88.dp).clip(RoundedCornerShape(14.dp)).background(rose.copy(alpha = .38f)),
                    contentAlignment = Alignment.Center) {
                    MeloXSymbolIcon(MeloXSymbol.HeartPulse, Modifier.size(42.dp), Color.White, iconSize = 42.sp)
                    if (first?.artworkUrl != null) HomeArtwork(first.artworkUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text("从红心歌单出发", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    Text("发现更多喜欢的声音", color = Color.White.copy(alpha = .78f), fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    if (loading) CircularProgressIndicator(Modifier.size(26.dp), color = Color.White)
                    else Button(onClick = {
                        if (!signedIn) onLogin() else if (first != null) play(songs, first) else requested++
                    }, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xff902341))) {
                        Text(if (!signedIn) "登录网易云音乐" else if (first != null) "播放全部" else "重新获取")
                    }
                }
            }
            error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
        }
        if (signedIn && songs.isNotEmpty()) trackFlow(layout, songs, "heart-mode") { play(songs, songs[it]) }
        if (signedIn && "tracks" !in layout.cards) items(songs, key = { it.id }) { song ->
            SongRow(DiscoveryTrack.Netease(song), MaterialTheme.colorScheme.onBackground) { play(songs, song) }
        }
    }
}

private const val DrawerMessages = "Messages"
private const val DrawerAccount = "Account"
private const val DrawerRecognition = "Recognition"
private fun drawerOrigin(route: String) = "service_drawer_$route"

@Composable
internal fun CloudDrawer(
    visibility: MutableTransitionState<Boolean>, tabs: List<AppTab>, session: NeteaseSessionStore,
    playback: MeloXPlaybackUiState, close: () -> Unit, onLogin: () -> Unit,
    onOpenRecognition: () -> Unit, settings: @Composable () -> Unit,
) {
    // The drawer owns this stack. Changing the root tab destroys the source of the reverse morph.
    val visible = visibility.targetState
    var destination by rememberSaveable(visible) { mutableStateOf<String?>(null) }
    fun navigate(route: String) {
        if (visible && destination == null) destination = route
    }
    val page = destination
    BackHandler(visible && page == null, onBack = close)
    val duration = if (MeloXSettingsRuntime.reduceMotion) 0 else 260
    val dismiss by rememberUpdatedState(close)
    AnimatedVisibility(visibleState = visibility, modifier = Modifier.fillMaxSize().zIndex(22f)
        .then(if (page != null) Modifier.clearAndSetSemantics { } else Modifier), enter = fadeIn(tween(duration)),
        exit = fadeOut(tween(duration))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .46f))) {
            Box(Modifier.matchParentSize().semantics { contentDescription = "收起侧栏" }
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = close,
                ))
            var drag by remember { mutableFloatStateOf(0f) }
            var tracking by remember { mutableStateOf(false) }
            val restingOffset = androidx.compose.animation.core.animateFloatAsState(
                if (tracking || !visible) drag else 0f,
                animationSpec = if (tracking || duration == 0) androidx.compose.animation.core.snap() else tween(160),
                label = "drawer-drag",
            )
            Column(Modifier.animateEnterExit(
                    enter = slideInHorizontally(tween(duration)) { -it },
                    exit = slideOutHorizontally(tween(duration)) { -it })
                .widthIn(max = 410.dp).fillMaxWidth(.82f).fillMaxHeight()
                .graphicsLayer { translationX = if (tracking) drag else restingOffset.value }
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(Unit) { detectTapGestures { } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(onDragStart = { drag = restingOffset.value; tracking = true },
                        onDragCancel = { tracking = false }, onDragEnd = {
                        if (drag < -size.width * .2f) dismiss()
                        tracking = false
                    }) { _, dx -> drag = (drag + dx).coerceIn(-size.width.toFloat(), 0f) }
                }
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 15.dp, vertical = 8.dp)) {
                val account = session.profile
                val cached = LocalWelcomeAvatar.current?.takeIf {
                    it.source == MusicSource.Netease
                }?.profile
                val profile = account?.let { WelcomeProfile(it.nickname, it.avatarUrl) } ?: cached.takeIf { session.isLoggedIn }
                val ink = MaterialTheme.colorScheme.onBackground
                val tile = ink.copy(alpha = .065f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).meloXMorphOrigin(drawerOrigin(DrawerAccount), 24.dp)
                        .clip(CircleShape).clickable { navigate(DrawerAccount) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp)) { WelcomeAvatar(profile, false) }
                        Text(profile?.name ?: if (session.isLoggedIn) "个人中心" else "登录网易云音乐",
                            Modifier.padding(horizontal = 8.dp).weight(1f, fill = false),
                            color = ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (session.isLoggedIn) {
                            val badge = com.lladlam.melox.ui.account.serviceMembership(
                                MusicSource.Netease, fallback = "网易云 VIP".takeIf { (account?.vipType ?: 0) > 0 },
                            )
                            if (badge != null) com.lladlam.melox.ui.account.MembershipBadge("VIP")
                        }
                        MeloXSymbolIcon(MeloXSymbol.ChevronRight, Modifier.size(14.dp), ink, iconSize = 13.sp)
                    }
                    ServiceButton(MeloXSymbol.Microphone, "听歌识曲", drawerOrigin(DrawerRecognition)) {
                        navigate(DrawerRecognition)
                    }
                }
                val sections = listOf(listOf(AppTab.History, AppTab.Library, AppTab.Downloads, AppTab.Cloud),
                    listOf(AppTab.Podcasts, AppTab.Explore))
                var timer by rememberSaveable { mutableStateOf(false) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                        .background(Brush.linearGradient(listOf(rose.copy(alpha = .17f), Color(0xffbd8955).copy(alpha = .12f))))
                        .padding(16.dp)) {
                        val greeting = currentGreeting()
                        Text(greeting.salutation, color = ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                WeatherGreeting(Modifier.padding(top = 6.dp), showGreeting = false)
                        Spacer(Modifier.height(10.dp))
                        Text(greeting.verse.text, fontSize = 14.sp, lineHeight = 21.sp, color = ink.copy(alpha = .8f))
                        Text(greeting.verse.credit, Modifier.padding(top = 6.dp), fontSize = 12.sp, color = ink.copy(alpha = .64f))
                    }
                    sections.forEachIndexed { index, group ->
                        val included = group.filter { it in tabs }
                        if (included.isNotEmpty() || index == 0)
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(tile)) {
                                if (index == 0 && session.isLoggedIn) {
                                    DrawerRow("我的消息", MeloXSymbol.Message, DrawerMessages) { navigate(DrawerMessages) }
                                }
                                included.forEach { tab ->
                                    DrawerRow(if (tab == AppTab.History) "最近播放" else tab.tabLabel(), tab.dockSymbol(), tab.name) { navigate(tab.name) }
                                }
                                if (index == 0) {
                                    val running = playback.sleepTimerEndRealtimeMs > 0
                                    DrawerRow(if (running) "定时关闭 · 已开启" else "定时关闭", MeloXSymbol.Clock) { timer = !timer }
                                    androidx.compose.animation.AnimatedVisibility(visible = timer) {
                                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
                                            listOf(15, 30, 60).forEach { minutes ->
                                                TextButton(onClick = { playback.setSleepTimer(minutes); timer = false }) { Text("$minutes 分钟") }
                                            }
                                            if (running) TextButton(onClick = { playback.cancelSleepTimer(); timer = false }) { Text("取消") }
                                        }
                                    }
                                }
                            }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("搜索" to AppTab.Search, "设置" to AppTab.Settings).forEach { (title, tab) ->
                        Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(tile)) {
                            DrawerRow(title, tab.dockSymbol(), tab.name) { navigate(tab.name) }
                        }
                    }
                }
            }
        }
    }
    if (visible && page != null) key(page) {
        Box(Modifier.fillMaxSize().zIndex(23f)) {
            AdaptiveActivityPage(
                isTopPage = true,
                sourceKey = drawerOrigin(page),
                onBack = { destination = null },
            ) { back ->
                when (page) {
                    DrawerMessages -> if (session.isLoggedIn) {
                        MessagesPage(onBack = back, accountId = session.profile?.userId)
                    } else LaunchedEffect(Unit) { back() }
                    DrawerAccount -> DrawerAccountPage(session, back)
                    DrawerRecognition -> com.lladlam.melox.ui.recognition.MeloXRecognitionOverlay(onBack = back)
                    else -> DrawerTabPage(page, session, back, onLogin, onOpenRecognition, settings)
                }
            }
        }
    }
}

@Composable
private fun DrawerRow(label: String, symbol: MeloXSymbol, route: String? = null, action: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onBackground
    Row(Modifier.fillMaxWidth().then(if (route == null) Modifier else Modifier.meloXMorphOrigin(drawerOrigin(route), 15.dp))
        .clickable(role = Role.Button, onClick = action).heightIn(min = 51.dp)
        .padding(horizontal = 15.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        MeloXSymbolIcon(symbol, Modifier.size(21.dp), ink.copy(alpha = .86f), iconSize = 19.sp)
        Text(label, Modifier.padding(start = 12.dp), color = ink, fontSize = 15.sp)
    }
}
