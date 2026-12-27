package com.lladlam.melox.ui.watch

import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.*
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil3.compose.AsyncImage
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.core.provider.local.*
import com.lladlam.melox.playback.ProviderPlaybackCommands
import com.lladlam.melox.ui.player.*
import kotlinx.coroutines.*
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.*

@Composable
internal fun isWatch(): Boolean {
    val config = LocalConfiguration.current
    val pm = LocalContext.current.packageManager
    return (config.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_WATCH ||
        remember(pm) { pm.hasSystemFeature(PackageManager.FEATURE_WATCH) }
}

internal val watchAccent: Color
    @Composable get() {
        val primary = androidx.compose.material3.MaterialTheme.colorScheme.primary
        return remember(primary) { com.lladlam.melox.ui.theme.accessibleMeloXAccent(primary, Color(0xFF222225)) }
    }
private val panel = Color(0xFF222225)
internal enum class WatchPage(val title: String) {
    Player("正在播放"), Library("曲库"), Queue("队列"), Options("更多"), Lyrics("歌词"),
    Search("搜索歌曲"), Tracks("全部歌曲"), Hearts("我喜欢"), Albums("专辑"), Artists("歌手"),
    Folders("文件夹"), Lists("我的歌单"), Results("歌曲"), Timer("定时关闭"), Accounts("音乐账号")
}

@Composable
internal fun WatchHome(enabled: Boolean, request: Int) {
    WatchScreen(rememberMeloXPlaybackUiState(connectionEnabled = enabled, observeVolume = false), request)
}

@Composable
internal fun WatchScreen(player: MeloXPlaybackUiState, request: Int, initial: WatchPage = WatchPage.Player) {
    val app = LocalContext.current.applicationContext
    val repo = remember(app) { LocalMusicRepository(app) }
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(initial) }
    var parent by rememberSaveable { mutableStateOf(WatchPage.Library) }
    var group by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val prefs = remember(app) { app.getSharedPreferences("watch_library", 0) }
    var source by rememberSaveable { mutableStateOf(
        listOf(MusicSource.Netease, MusicSource.QQMusic).find { it.name == prefs.getString("source", null) }
            ?: MusicSource.Local
    ) }
    var accountOrigin by rememberSaveable { mutableStateOf(WatchPage.Player) }
    fun chooseSource(next: MusicSource) {
        source = next
        prefs.edit().putString("source", next.name).apply()
    }
    fun open(dest: WatchPage) {
        if (dest == WatchPage.Accounts) accountOrigin = page
        page = dest
    }
    var submitted by rememberSaveable { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf(emptyList<LocalTrackRecord>()) }
    var groups by remember { mutableStateOf(emptyMap<String, List<LocalTrackRecord>>()) }
    var tracks by remember { mutableStateOf(emptyList<MusicTrack>()) }
    var loading by remember { mutableStateOf(false) }
    val permission = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
        else android.Manifest.permission.READ_EXTERNAL_STORAGE
    fun scan() {
        if (scanning) return
        scanning = true
        scope.launch {
            try {
                val count = LocalMediaScanner(app).scanAll().size
                message = "找到 $count 首歌曲"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "扫描失败，请重试" }
            finally { scanning = false }
        }
    }
    val grant = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) scan() else message = "需允许读取音频才能扫描"
    }
    val revision by LocalMusicRepository.changes.collectAsState()
    LaunchedEffect(revision) {
        rows = withContext(Dispatchers.IO) { repo.tracks() }
    }
    var handled by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(request) {
        if (request > 0 && request != handled) page = WatchPage.Player
        handled = request
    }
    LaunchedEffect(page, rows, source, submitted, attempt, parent, group) {
        message = ""
        tracks = emptyList()
        groups = emptyMap()
        loading = true
        val target = page
        val local = rows
        val term = submitted
        val platform = source
        val category = if (target == WatchPage.Results) parent else target
        try {
            groups = withContext(Dispatchers.IO) {
                when (category) {
                    WatchPage.Albums -> local.groupBy { it.album.ifBlank { "未知专辑" } }
                    WatchPage.Artists -> local.groupBy { it.artist.ifBlank { "未知歌手" } }
                    WatchPage.Folders -> local.groupBy { it.folderName ?: "其他" }
                    WatchPage.Lists -> repo.playlists().associate { it.id to repo.playlistRecords(it.id) }
                    else -> emptyMap()
                }
            }
            val selected = groups[group].orEmpty()
            tracks = withContext(Dispatchers.IO) {
                when (target) {
                    WatchPage.Tracks -> local.map { it.toMusicTrack() }
                    WatchPage.Hearts -> if (MeloXUnifiedFavorites.enabled(app)) MeloXUnifiedFavorites.tracks(app)
                        else local.filter { it.isFavorite }.map { it.toMusicTrack() }
                    WatchPage.Results -> selected.map { it.toMusicTrack() }
                    WatchPage.Search -> if (term.isBlank()) emptyList() else if (platform == MusicSource.Local)
                        local.filter { it.title.contains(term, true) || it.artist.contains(term, true) ||
                            it.album.contains(term, true) }.map { it.toMusicTrack() }
                    else {
                        val provider = MeloXMusicProviders.create(app)[platform] as? SearchCapability
                            ?: error("服务不可用")
                        provider.searchSongs(term, 1, 40).items.filter { it.id.sourceId.builtIn == platform }
                    }
                    else -> emptyList()
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "读取失败，请检查网络或账号" }
        finally { loading = false }
    }
    var names by remember { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(page) {
        if (page == WatchPage.Lists) names = withContext(Dispatchers.IO) { repo.playlists().associate { it.id to it.name } }
    }
    fun back() {
        page = when (page) {
            WatchPage.Accounts -> accountOrigin
            WatchPage.Results -> parent
            WatchPage.Timer -> WatchPage.Options
            WatchPage.Player, WatchPage.Options, WatchPage.Lyrics, WatchPage.Library, WatchPage.Queue -> WatchPage.Player
            else -> WatchPage.Library
        }
    }
    BackHandler(page != WatchPage.Player) { back() }
    val round = LocalConfiguration.current.isScreenRound
    val enter = remember { Animatable(1f) }
    val reduced = MeloXSettingsRuntime.reduceMotion
    LaunchedEffect(page, reduced) {
        if (reduced) enter.snapTo(1f) else {
            enter.snapTo(.96f)
            enter.animateTo(1f, tween(155, easing = LinearOutSlowInEasing))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF09090B)).graphicsLayer {
        scaleX = enter.value
        scaleY = enter.value
    }, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        if (page == WatchPage.Player) {
            WatchFace(player, side, round, ::open)
        } else if (page == WatchPage.Accounts) {
            WatchAccounts(side, ::back) {
                chooseSource(it)
                submitted = ""
                page = WatchPage.Search
            }
        } else key(page) {
            val lyrics = if (page == WatchPage.Lyrics) rememberAlternativeLyrics(player, player.hasMedia) else null
            val state = rememberLazyListState()
            val focus = remember { FocusRequester() }
            val density = LocalDensity.current
            LaunchedEffect(Unit) { focus.requestFocus() }
            LaunchedEffect(lyrics?.index, player.mediaId) {
                if (lyrics != null && lyrics.index >= 0 && !lyrics.isUnsynchronized && !state.isScrollInProgress)
                    state.animateScrollToItem(lyrics.index + 1, with(density) { -(side * .16f).roundToPx() })
            }
            LaunchedEffect(player.currentIndex) {
                if (page == WatchPage.Queue && player.currentIndex > 0 && player.currentIndex < player.queue.size)
                    state.scrollToItem(player.currentIndex)
            }
            if (page == WatchPage.Lyrics) Box(Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(lerp(Color.Black, watchAccent, .32f), Color(0xFF09090B)))))
            LazyColumn(Modifier.fillMaxSize().onRotaryScrollEvent {
                state.dispatchRawDelta(it.verticalScrollPixels)
                true
            }.focusRequester(focus).focusable(), state = state,
                contentPadding = PaddingValues(horizontal = side * (if (round) .115f else .055f),
                    vertical = side * (if (round) .205f else .08f)),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item { WatchRow("‹  " + if (page == WatchPage.Results) names[group] ?: group else page.title, true) { back() } }
                when (page) {
                    WatchPage.Library -> {
                        items(listOf(WatchPage.Search, WatchPage.Accounts, WatchPage.Hearts, WatchPage.Tracks, WatchPage.Albums,
                            WatchPage.Artists, WatchPage.Folders, WatchPage.Lists)) { dest ->
                            WatchRow(dest.title + if (dest == WatchPage.Tracks) "   ·   " + rows.size else "", false) { open(dest) }
                        }
                        item { WatchRow(if (scanning) "正在扫描…" else "扫描手表歌曲", false) {
                            if (app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) scan() else grant.launch(permission)
                        } }
                    }
                    WatchPage.Queue -> {
                        if (player.queue.isEmpty()) item { WatchRow("去曲库选歌", false) { page = WatchPage.Library } }
                        items(player.queue) { entry ->
                            WatchRow(entry.title, entry.index == player.currentIndex) {
                                player.playQueueIndex(entry.index, entry.mediaId)
                                page = WatchPage.Player
                            }
                        }
                    }
                    WatchPage.Options -> {
                        if (player.hasMedia) {
                            item { val fav = rememberTrackFavorite(player)
                                WatchRow(if (fav.liked == true) "♥  已收藏" else "♡  收藏歌曲", fav.liked == true, fav.toggle) }
                            item { WatchRow("同步歌词", false) { page = WatchPage.Lyrics } }
                            item { Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (delta in listOf(-10, 10)) Box(Modifier.weight(1f)) {
                                    WatchRow(if (delta < 0) "−10 秒" else "+10 秒", false) {
                                        if (player.durationMs > 0L) player.seekTo((player.positionMs + delta * 1000L).coerceIn(0L, player.durationMs))
                                    }
                                }
                            } }
                        }
                        item { WatchRow("音乐账号", false) { open(WatchPage.Accounts) } }
                        item { WatchRow("随机播放", player.shuffleEnabled, player::toggleShuffle) }
                        item { WatchRow(player.repeatModeTitle, player.repeatMode != 0, player::cycleRepeatMode) }
                        item { WatchRow("AutoMix", player.autoMixEnabled, player::toggleAutoMix) }
                        item { WatchRow("定时关闭", player.sleepTimerEndRealtimeMs > System.currentTimeMillis()) { page = WatchPage.Timer } }
                    }
                    WatchPage.Timer -> {
                        items(listOf(10, 20, 30, 45, 60, 0)) { m ->
                            WatchRow(if (m == 0) "取消定时" else "$m 分钟", false) {
                                if (m == 0) player.cancelSleepTimer() else player.setSleepTimer(m)
                                back()
                            }
                        }
                    }
                    WatchPage.Lyrics -> if (lyrics != null) {
                        if (lyrics.lines.isEmpty()) item { Text(if (lyrics.loading) "加载中…" else lyrics.error ?: lyrics.emptyMessage,
                            color = watchAccent, fontSize = 13.sp) }
                        itemsIndexed(lyrics.lines) { i, line ->
                            val active = i == lyrics.index || i in lyrics.activeRows
                            Column(Modifier.fillMaxWidth().clickable(enabled = !lyrics.isUnsynchronized) { player.seekTo(line.timeMs) }
                                .padding(vertical = 6.dp)) {
                                Text(line.text, color = if (active) watchAccent else Color.White.copy(alpha = if (lyrics.isUnsynchronized) .92f else .58f),
                                    fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
                                line.translation?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White.copy(alpha = .7f), fontSize = 12.sp) }
                            }
                        }
                    }
                    WatchPage.Albums, WatchPage.Artists, WatchPage.Folders, WatchPage.Lists -> {
                        if (!loading && groups.isEmpty()) item { Text("暂无内容", color = watchAccent, fontSize = 13.sp) }
                        items(groups.keys.toList()) { id ->
                            WatchRow((names[id] ?: id) + " · " + groups[id]?.size, false) {
                                group = id
                                parent = page
                                page = WatchPage.Results
                            }
                        }
                    }
                    else -> {
                        if (page == WatchPage.Search) {
                            item { WatchSearch(query, source, { query = it; submitted = "" }, {
                                chooseSource(when (source) {
                                    MusicSource.Local -> MusicSource.Netease
                                    MusicSource.Netease -> MusicSource.QQMusic
                                    else -> MusicSource.Local
                                })
                            }) { submitted = query.trim(); attempt++ } }
                        }
                        if (loading) item { Text("加载中…", color = watchAccent, fontSize = 13.sp) }
                        else if (tracks.isEmpty() && message.isBlank() && (page != WatchPage.Search || submitted.isNotBlank()))
                            item { WatchRow(if (page == WatchPage.Tracks) "扫描手表歌曲" else "暂无歌曲", false) {
                                if (page == WatchPage.Tracks) {
                                    if (app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) scan() else grant.launch(permission)
                                } else back()
                            } }
                        items(tracks) { track ->
                            Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                                .background(panel).clickable {
                                    ProviderPlaybackCommands.playQueue(app, tracks, track.id, onFailure = {
                                        android.widget.Toast.makeText(app, "播放失败，请检查音源或账号", android.widget.Toast.LENGTH_SHORT).show()
                                    })
                                    page = WatchPage.Player
                                }.padding(horizontal = 12.dp, vertical = 7.dp)) {
                                Text(track.title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artists.joinToString(" / ") { it.name }, color = watchAccent, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (message.isNotBlank()) item { Text(message, color = watchAccent, fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun WatchSearch(query: String, source: MusicSource, edit: (String) -> Unit, cycle: () -> Unit, submit: () -> Unit) {
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        WatchRow("音源 · " + source.displayName, false, cycle)
        androidx.compose.foundation.text.BasicTextField(query, { edit(it.take(80)) },
            Modifier.fillMaxWidth().clip(CircleShape).background(panel).padding(11.dp),
            singleLine = true, cursorBrush = SolidColor(watchAccent),
            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 13.sp),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { focus.clearFocus(); submit() }),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) Text("歌曲或歌手", color = Color.LightGray, fontSize = 13.sp)
                    inner()
                }
            })
        WatchRow("搜索", true) { focus.clearFocus(); submit() }
    }
}

private fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0L) / 1000
    return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0')
}

@Composable
private fun WatchFace(player: MeloXPlaybackUiState, side: Dp, round: Boolean, open: (WatchPage) -> Unit) {
    val compact = side < 184.dp
    val accent = watchAccent
    val hue = lerp(Color.Black, accent, .5f)
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(hue, Color(0xFF0A090B)))),
        contentAlignment = Alignment.Center) {
        if (!player.artworkUrl.isNullOrBlank()) AsyncImage(player.artworkUrl, null,
            Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = .4f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x660B0001), Color(0xED0B0A10)))))
        if (!player.hasMedia) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Canvas(Modifier.size(side * .25f)) {
                    drawCircle(Brush.linearGradient(listOf(Color(0xFF444448), Color.Black, Color(0xFF37373D))))
                    repeat(4) { drawCircle(Color.White.copy(.13f), size.width * (.31f + it * .05f), style = Stroke(1f)) }
                    drawCircle(accent, size.width * .25f)
                    drawCircle(Color.White, size.width * .055f)
                }
                Text("Lunora", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp)
                Box(Modifier.width(side * .67f)) { WatchRow("音乐账号", true) { open(WatchPage.Accounts) } }
                Text("进入曲库", Modifier.clip(CircleShape).clickable { open(WatchPage.Library) }
                    .padding(horizontal = 10.dp, vertical = 5.dp), color = Color.White, fontSize = 13.sp)
            }
            return@Box
        }
        Canvas(Modifier.size((side - 9.dp).coerceAtLeast(1.dp))) {
            val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
            val fraction = if (player.durationMs <= 0L) 0f else (player.positionMs.toFloat() / player.durationMs).coerceIn(0f, 1f)
            if (round) {
                drawArc(Color.White.copy(.23f), 117f, 306f, false, style = stroke)
                if (fraction > 0) drawArc(accent, 117f, fraction * 306f, false, style = stroke)
            }
        }
        val seconds by remember(player) { derivedStateOf { player.positionMs / 1000L } }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)) {
            Text(clock(seconds * 1000) + "  /  " + clock(player.durationMs),
                color = Color.White.copy(.86f), fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            if (!round) Canvas(Modifier.fillMaxWidth(.74f).height(2.dp)) {
                drawRect(Color.White.copy(.18f))
                drawRect(accent, size = size.copy(width = size.width * (player.positionMs.toFloat() / player.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)))
            }
            Column(Modifier.fillMaxWidth(if (round) .75f else .9f).clickable {
                open(WatchPage.Lyrics)
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(player.title.ifBlank { "从曲库开始" }, color = Color.White, fontSize = if (compact) 14.sp else 16.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(player.artist.ifBlank { if (player.hasMedia) "点按查看歌词" else "搜索或扫描歌曲" },
                    color = Color.White.copy(.76f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val keySize = (side * .205f).coerceIn(32.dp, 50.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WatchKey("上一首", keySize, player.hasMedia, -1) { player.previousTrack() }
                WatchKey(if (player.isPlaying) "暂停" else "播放", keySize * 1.23f, true, if (player.isPlaying) 0 else 1, accent) {
                    player.togglePlayPause()
                }
                WatchKey("下一首", keySize, player.hasMedia, 2) { player.next() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (dest in listOf(WatchPage.Library, WatchPage.Options, WatchPage.Queue)) {
                    Text(if (dest == WatchPage.Options) "•••" else dest.title,
                        Modifier.clip(CircleShape).background(Color.White.copy(.115f))
                            .semantics { contentDescription = dest.title }.clickable { open(dest) }
                            .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = 7.dp),
                        color = Color.White, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun WatchRow(label: String, active: Boolean, action: () -> Unit) {
    val icon = when (label.substringBefore(" ·").trim()) {
        "音乐账号" -> MeloXSymbol.Person
        "我喜欢" -> MeloXSymbol.Heart
        "搜索歌曲" -> MeloXSymbol.Search
        "全部歌曲" -> MeloXSymbol.MusicNote
        "我的歌单", "专辑" -> MeloXSymbol.Library
        "同步歌词" -> MeloXSymbol.Quote
        "定时关闭" -> MeloXSymbol.Clock
        "歌手" -> MeloXSymbol.Microphone
        "文件夹" -> MeloXSymbol.Storage
        else -> null
    }
    val header = label.startsWith("‹  ")
    Row(Modifier.fillMaxWidth().clip(CircleShape)
        .background(when { header -> Color.Transparent; active -> watchAccent; else -> panel })
        .clickable(role = Role.Button, onClick = action)
        .padding(horizontal = 10.dp, vertical = if (header) 6.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)) {
        if (icon != null) MeloXSymbolIcon(icon, Modifier.size(16.dp), if (active) Color.Black else watchAccent, iconSize = 15.sp)
        Text(label, color = if (active && !header) Color.Black else Color.White, fontWeight = if (header || active) FontWeight.Bold else FontWeight.Medium,
            fontSize = if (header) 15.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WatchKey(label: String, diameter: Dp, enabled: Boolean, kind: Int, accent: Color = watchAccent, action: () -> Unit) {
    val primary = kind == 0 || kind == 1
    val presses = remember { MutableInteractionSource() }
    val down by presses.collectIsPressedAsState()
    val zoom = animateFloatAsState(if (down && !MeloXSettingsRuntime.reduceMotion) .91f else 1f,
        tween(if (down) 65 else 125), label = "watchKey")
    val ink = if (primary) Color.Black else Color.White.copy(alpha = if (enabled) 1f else .36f)
    Canvas(Modifier.size(diameter).graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }.clip(CircleShape).background(if (primary) accent else panel)
        .semantics { contentDescription = label }.clickable(interactionSource = presses, indication = null, enabled = enabled, role = Role.Button, onClick = action)) {
        val u = size.width / 20
        if (kind == 0) {
            for (x in listOf(6f, 11f)) drawRect(ink, androidx.compose.ui.geometry.Offset(x*u, 5*u),
                androidx.compose.ui.geometry.Size(3*u, 10*u))
        } else {
            val a = if (kind < 0) 14f else 6.5f
            val b = if (kind < 0) 6f else 14.5f
            drawPath(Path().apply { moveTo(a*u, 5*u); lineTo(b*u, 10*u); lineTo(a*u, 15*u); close() }, ink)
            if (!primary) drawRect(ink, androidx.compose.ui.geometry.Offset((if (kind < 0) 4f else 14.5f)*u, 5*u),
                androidx.compose.ui.geometry.Size(1.6f*u, 10*u))
        }
    }
}
