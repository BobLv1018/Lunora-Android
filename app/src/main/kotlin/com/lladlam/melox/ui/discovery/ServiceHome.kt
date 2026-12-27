@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.lladlam.melox.ui.discovery

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.*
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.ui.account.AvatarMembership
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.LocalServiceTabs
import com.lladlam.melox.ui.meloXMorphOrigin
import com.lladlam.melox.ui.collection.MeloXCollectionDetailActivity
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.layout.rememberMeloXStableStatusBarHeight
import com.lladlam.melox.ui.meloXSharedArtworkRequest
import com.lladlam.melox.ui.provider.MusicServiceIcon
import com.lladlam.melox.ui.player.rememberQQTrackFavorite
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

private val cloudRed = Color(0xffed3656)
private val jade = Color(0xff0e916f)

@Composable
internal fun ServiceButton(icon: MeloXSymbol, label: String, origin: String? = null, action: () -> Unit) {
    Box(Modifier.size(44.dp).then(if (origin == null) Modifier else Modifier.meloXMorphOrigin(origin, 22.dp))
        .festivalTrim(currentGreeting().festival, compact = true)
        .clip(CircleShape).controlGlass().semantics { contentDescription = label }
        .clickable(role = Role.Button, onClick = action), contentAlignment = Alignment.Center) {
        MeloXSymbolIcon(icon, Modifier.size(23.dp), MaterialTheme.colorScheme.onBackground, iconSize = 21.sp)
    }
}

@Composable
private fun CloudMenu(open: () -> Unit) {
    val launch = LocalWelcomeAvatar.current
    val tablet = com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.tabletRail == true
    var bounds by remember { mutableStateOf<Rect?>(null) }
    DisposableEffect(launch) {
        onDispose {
            if (launch?.menuDestination == bounds) launch?.menuDestination = null
            if (launch?.destination == bounds) launch?.destination = null
        }
    }
    Box(Modifier.onGloballyPositioned {
        if (launch?.visible == true) {
            bounds = it.boundsInWindow().takeUnless(Rect::isEmpty)
            if (tablet) launch.destination = bounds else launch.menuDestination = bounds
        }
    }) {
        if (tablet) Box(Modifier.size(44.dp).graphicsLayer { alpha = if (launch?.visible == true) 0f else 1f }
            .clip(CircleShape).semantics { contentDescription = "打开侧栏" }
            .clickable(role = Role.Button, onClick = open)) {
            WelcomeAvatar(launch?.profile, large = false)
        } else ServiceButton(MeloXSymbol.Ellipsis, "打开侧栏", action = open)
        if (launch?.visible != true) AvatarMembership(MusicSource.Netease)
    }
}

@Composable
private fun Channels(
    cloud: Boolean, showSearch: Boolean, selected: String, labels: List<String>, choose: (String) -> Unit, go: (String) -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    Row(Modifier.fillMaxWidth().padding(horizontal = if (cloud) 6.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val tablet = com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.tabletRail == true
        if (cloud && !tablet) CloudMenu { go("Drawer") }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            labels.forEach { name ->
                val current = name == selected
                val emphasis by animateFloatAsState(
                    if (current) 1f else 0f,
                    tween(if (MeloXSettingsRuntime.reduceMotion) 0 else 190), label = "channel emphasis",
                )
                val key = when (name) {
                    "音乐库" -> "service_channel_Library"
                    else -> null
                }
                Column(Modifier.then(if (key != null) Modifier.meloXMorphOrigin(key, 12.dp) else Modifier)
                    .clip(RoundedCornerShape(12.dp)).semantics { this.selected = current }
                    .clickable(role = Role.Tab) { choose(name) }.padding(horizontal = 8.dp, vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(name, maxLines = 1, fontSize = if (cloud) 16.sp else 18.sp, lineHeight = 24.sp,
                        modifier = Modifier.graphicsLayer {
                            scaleX = .91f + .09f * emphasis
                            scaleY = scaleX
                        },
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                        color = ink.copy(alpha = .66f + .34f * emphasis))
                    if (cloud) Box(Modifier.padding(top = 5.dp).size(26.dp, 3.dp)
                        .graphicsLayer { scaleX = emphasis; alpha = emphasis }.background(ink, CircleShape))
                }
            }
        }
        if (cloud && tablet) {
            ServiceButton(MeloXSymbol.Microphone, "听歌识曲", "service_header_Recognition") { go("Recognition") }
            Spacer(Modifier.width(12.dp))
            CloudMenu { go("Drawer") }
            Spacer(Modifier.width(14.dp))
        }
        if (cloud && showSearch) ServiceButton(MeloXSymbol.Search, "搜索音乐", HomeSearchOrigin) { go("Search") }
    }
}

@Composable
private fun QqSearch(showSearch: Boolean, go: (String) -> Unit, account: @Composable () -> Unit) {
    val ink = MaterialTheme.colorScheme.onBackground
    val festival = currentGreeting().festival
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!showSearch) {
            MusicServiceIcon(MusicSource.QQMusic, Modifier.size(22.dp))
            Text("QQ音乐", Modifier.weight(1f), color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        } else Row(Modifier.weight(1f).meloXMorphOrigin(HomeSearchOrigin, 22.dp)
        .festivalSearchTrim(festival, shortcut = true).clip(CircleShape).controlGlass(ink.copy(alpha = .09f))
            .clickable(role = Role.Button) { go("Search") }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            MusicServiceIcon(MusicSource.QQMusic, Modifier.size(19.dp))
        Text("搜索歌曲、歌手或歌单", Modifier.padding(start = 9.dp, end = if (festival?.style == FestivalStyle.Winter) 24.dp else 0.dp),
                fontSize = 14.sp, color = ink.copy(alpha = .62f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ServiceButton(MeloXSymbol.Microphone, "听歌识曲", "service_header_Recognition") { go("Recognition") }
        account()
    }
}

@Composable
internal fun CollectionStrip(
    cloud: Boolean, values: List<DiscoveryCollection>, shared: SharedTransitionScope?, open: (DiscoveryCollection) -> Unit,
) {
    val side = if (cloud) 137.dp else 152.dp
    val radius = if (cloud) 7.dp else 16.dp
    LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        items(values, key = { it.key }) { tile ->
            DiscoveryCardVisibility(tile, modifier = Modifier.width(side)) {
                val artKey = discoveryCollectionArtworkSharedKey(tile)
                Column(Modifier.meloXDiscoverySharedBounds(shared, this, discoveryCollectionContainerSharedKey(tile),
                    sourceCornerRadius = radius, isSource = true).clickable { open(tile) }) {
                    Box(Modifier.size(side).clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        MeloXSymbolIcon(MeloXSymbol.MusicNote, Modifier.size(36.dp).align(Alignment.Center),
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f), iconSize = 36.sp)
                        HomeArtwork(meloXSharedArtworkRequest(tile.artworkUrl, artKey), null,
                            Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Text(tile.title, Modifier.padding(top = 6.dp), fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun TracksRail(tracks: List<DiscoveryTrack>, title: String) {
    val ctx = LocalContext.current
    val ink = MaterialTheme.colorScheme.onBackground
    var offset by remember(tracks) { mutableIntStateOf(0) }
    val order = remember(tracks, offset) { tracks.drop(offset) + tracks.take(offset) }
    val groups = remember(order) { order.chunked(3) }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            ServiceButton(MeloXSymbol.Play, "播放$title") { playDiscoveryQueue(ctx, order, order.first()) }
        }
        if (order.size > 3) ServiceButton(MeloXSymbol.Refresh, "换一组") { offset = (offset + 3) % tracks.size }
    }
    BoxWithConstraints {
        val width = (maxWidth - 32.dp).coerceAtMost(400.dp)
        key(offset) {
            LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(groups, key = { it.first().key }) { group ->
                    Column(Modifier.width(width)) {
                        group.forEach { song ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    SongRow(song, ink) { playDiscoveryQueue(ctx, order, song) }
                                }
                                val track = (song as? DiscoveryTrack.Provider)?.track
                                if (track != null && track.id.sourceId.builtIn == MusicSource.QQMusic) {
                                    val favorite = rememberQQTrackFavorite(track)
                                    Box(Modifier.size(44.dp).clip(CircleShape)
                                        .semantics { contentDescription = if (favorite.liked) "取消收藏" else "收藏" }
                                        .clickable(enabled = !favorite.working, role = Role.Button, onClick = favorite.toggle),
                                        contentAlignment = Alignment.Center) {
                                        MeloXSymbolIcon(MeloXSymbol.Heart, Modifier.size(21.dp),
                                            if (favorite.liked) cloudRed else ink.copy(alpha = .60f),
                                            if (favorite.liked) MeloXSymbolVariant.Fill else MeloXSymbolVariant.Regular, iconSize = 20.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Shortcuts(tabs: List<AppTab>, go: (String) -> Unit, quick: (String) -> Unit) {
    var roam by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        @Composable fun chip(name: String, icon: MeloXSymbol, action: () -> Unit) {
            val origin = if (name == "最近播放") "service_shortcut_History" else "home_quick_$name"
            Row(Modifier.meloXMorphOrigin(origin, 21.dp).clip(CircleShape).controlGlass()
                .clickable(onClick = action).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MeloXSymbolIcon(icon, Modifier.size(17.dp), cloudRed, iconSize = 17.sp)
                Text(name, color = MaterialTheme.colorScheme.onBackground, fontSize = 14.sp, maxLines = 1)
            }
        }
        chip("每日推荐", MeloXSymbol.MusicNote) { quick("每日推荐") }
        chip("私人漫游", MeloXSymbol.RadioWaves) { roam = !roam }
        chip("热歌榜", MeloXSymbol.Flame) { quick("热歌榜") }
        chip("相似歌曲", MeloXSymbol.MusicNote) { quick("相似歌曲") }
        if (AppTab.History in tabs) chip("最近播放", MeloXSymbol.Clock) { go("History") }
        chip("听歌识曲", MeloXSymbol.Microphone) { go("Recognition") }
        if (MeloXSettingsRuntime.podcastsEnabled) chip("播客", MeloXSymbol.List) { quick("播客") }
    }
    androidx.compose.animation.AnimatedVisibility(roam) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("熟悉漫游" to "常听的旋律", "探索漫游" to "发现新声音").forEach { (title, subtitle) ->
                Column(Modifier.weight(1f).meloXMorphOrigin("home_quick_$title", 16.dp)
                    .clip(RoundedCornerShape(16.dp)).controlGlass(cloudRed.copy(alpha = .10f), RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button) { quick(title) }.padding(14.dp)) {
                    Text(title, color = cloudRed, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(subtitle, color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f), fontSize = 13.sp)
                }
            }
        }
    }
    }
}

@Composable
internal fun ServiceHomePage(
    source: MusicSource, blocks: List<HomeBlock>?, refreshing: Boolean, error: String?, refresh: () -> Unit,
    go: (String) -> Unit, quick: (String) -> Unit, open: (DiscoveryCollection) -> Unit,
    shared: SharedTransitionScope?, account: @Composable () -> Unit,
) {
    val cloud = source == MusicSource.Netease
    val tabs = LocalServiceTabs.current
    val showSearch = !com.lladlam.melox.ui.LocalNavigationHasSearch.current
    val ctx = LocalContext.current
    val ink = MaterialTheme.colorScheme.onBackground
    val status = rememberMeloXStableStatusBarHeight()
    val content = remember(blocks) {
        blocks.orEmpty().mapNotNull { section ->
            when (section) {
                is HomeBlock.Tracks -> section.takeIf { it.values.isNotEmpty() }?.copy(values = section.values.distinctBy { it.key })
                is HomeBlock.Collections -> section.takeIf { it.values.isNotEmpty() }?.copy(values = section.values.distinctBy { it.key })
                else -> section
            }
        }
    }
    val lists = content.filterIsInstance<HomeBlock.Collections>()
    val chart = lists.firstOrNull { it.title == "排行榜" }
    val featured = lists.firstOrNull { it != chart }?.values.orEmpty()
    val actions = MeloXSettingsRuntime.homeQuickActionsEnabled
    val labels = buildList {
        if (cloud && AppTab.Swipe in tabs) add("心动")
        add("推荐")
        if (!cloud && AppTab.Swipe in tabs) add("刷歌")
        if (featured.isNotEmpty()) add("歌单")
        if (chart != null) add("排行榜")
        if (!cloud && AppTab.Library in tabs) add("音乐库")
    }
    var page by rememberSaveable(source) { mutableStateOf("推荐") }
    val request = LocalHomeChannelRequest.current
    var beginHeart by remember(source) { mutableStateOf(false) }
    fun selectChannel(name: String) {
        if (name == page) return
        beginHeart = name == "心动"
        page = name
    }
    LaunchedEffect(request?.value, cloud) {
        val target = request?.value ?: return@LaunchedEffect
        if (cloud && target in labels) selectChannel(target)
        request.value = null
    }
    val active = page.takeIf { it in labels } ?: "推荐"
    val tabletHeader = com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.tabletRail == true
    val channelStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
            if (cloud && !tabletHeader) Color(0xffc4a741).copy(alpha = .26f) else Color.Transparent, Color.Transparent)))
            .padding(top = status + if (tabletHeader) 12.dp else 6.dp)) {
            if (!cloud) QqSearch(showSearch, go, account)
            if (cloud || !showSearch || active != "推荐") {
                currentGreeting().festival?.let { event ->
                    Box(Modifier.fillMaxWidth().padding(horizontal = 17.dp).festivalTrim(event)
                        .padding(top = 11.dp, bottom = 1.dp), contentAlignment = Alignment.CenterStart) {
                        Text(event.title, color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Channels(cloud, showSearch, active, labels, { label ->
                when (label) {
                    "刷歌" -> go("Swipe")
                    "音乐库" -> go("Library")
                    else -> selectChannel(label)
                }
            }, go)
        }
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = active,
                modifier = Modifier.fillMaxSize().clipToBounds(),
                transitionSpec = {
                    channelMotion(labels.indexOf(targetState) > labels.indexOf(initialState))
                },
                label = "home channels",
            ) { channel ->
                val visible = when (channel) {
                    "歌单" -> lists.filter { it != chart }
                    "排行榜" -> listOfNotNull(chart)
                    else -> content
                }
                channelStates.SaveableStateProvider(channel) {
                    if (channel == "心动") {
                        HeartRadioPage(
                            session = com.lladlam.melox.core.account.rememberNeteaseSessionStore(),
                            active = active == channel,
                            beginPlayback = beginHeart,
                            onBeginConsumed = { beginHeart = false },
                            onLogin = { go("HeartLogin") },
                            embedded = true,
                        )
                    } else PullToRefreshBox(isRefreshing = refreshing, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
                        val state = androidx.compose.foundation.lazy.rememberLazyListState()
                        val layout = com.lladlam.melox.ui.library.rememberShelfLayout("home-$source-$channel", state, home = true)
                        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(top = 10.dp, bottom = 188.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if (!cloud && channel == "推荐") item(key = "qq-weather") {
                    WeatherGreeting(Modifier.padding(horizontal = 20.dp))
                }
                if (blocks == null && error == null) item { ListeningPlaceholder() }
                            if (blocks != null) homeRails(layout, visible, shared.takeIf { channel == active }, null, open, channel == "推荐", cloud, showTools = actions && channel == "推荐") {
                                if (actions && cloud) Shortcuts(tabs, go, quick)
                                else if (actions) HomeQuickActions(source, null, quick)
                            }
                            if (error != null || (blocks != null && content.none { it !is HomeBlock.QuickActions })) item {
                                TextButton(onClick = refresh, modifier = Modifier.padding(horizontal = 10.dp)) {
                                    Text((error?.takeIf { it.isNotBlank() } ?: "暂无推荐内容") + " · 点击重试", color = ink.copy(alpha = .74f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal val LocalHomeChannelRequest = compositionLocalOf<MutableState<String?>?> { null }

internal fun channelMotion(forward: Boolean): ContentTransform {
    if (MeloXSettingsRuntime.reduceMotion) return EnterTransition.None togetherWith ExitTransition.None
    val sign = if (forward) 1 else -1
    val enter = slideInHorizontally(tween(280)) { sign * it / 6 } + fadeIn(tween(205, 45))
    val exit = slideOutHorizontally(tween(215)) { -sign * it / 9 } + fadeOut(tween(125))
    return enter togetherWith exit
}
