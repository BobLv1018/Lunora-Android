package com.lladlam.melox.ui.discovery

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import com.lladlam.melox.R
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.MeloXLegacyUiBridge
import com.lladlam.melox.core.music.provider.MeloXUnifiedFavorites
import com.lladlam.melox.core.provider.local.LocalLibraryRevision
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.playback.PlaybackCommands
import com.lladlam.melox.playback.PlaybackTrackIdentity
import com.lladlam.melox.playback.ProviderPlaybackCommands
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.layout.LocalMeloXListDetail
import com.lladlam.melox.ui.layout.rememberMeloXStableStatusBarHeight
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.provider.MusicServiceIcon
import com.lladlam.melox.ui.search.rememberCatalogs
import com.lladlam.melox.ui.search.selectedCatalog
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.state.rememberRetainedPageState
import com.lladlam.melox.ui.theme.meloXAccent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.drop
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SwipeMusicScreen(
    sourceId: SourceId, scriptId: String?, active: Boolean, beginPlayback: Boolean, onBeginConsumed: () -> Unit,
) {
    val app = LocalContext.current.applicationContext
    val playback = LocalMeloXPlaybackState.current ?: return
    val scope = rememberCoroutineScope()
    var resumed by remember { mutableStateOf(false) }
    var retry by remember(scriptId) { mutableIntStateOf(0) }
    val catalogs = if (scriptId == null) null else rememberCatalogs(scriptId, retry)
    val catalog = if (scriptId == null) null else selectedCatalog(scriptId, catalogs)
    val id = catalog?.let { SourceId.fromBuiltIn(it.source) } ?: sourceId
    val local = id.builtIn == MusicSource.Local
    val revision = if (local) LocalLibraryRevision.revision.collectAsState().value else 0L
    val qqRevision = if (id.builtIn == MusicSource.QQMusic) QQMusicSessionStore.accountRevision.collectAsState().value else 0L
    val owner = if (local) null else LocalWelcomeAvatar.current?.ownerKey
    val historyEnabled = MeloXSettingsRuntime.listeningHistoryEnabled
    var profile by remember(id, scriptId, owner) { mutableStateOf<SwipeProfile?>(null) }
    var profileFailed by remember(id, scriptId, owner) { mutableStateOf(false) }
    var playNewBatch by remember(id, scriptId) { mutableStateOf(false) }
    val consume by rememberUpdatedState(onBeginConsumed)
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose {
            resumed = false
            playNewBatch = false
            consume()
        }
    }
    LaunchedEffect(id, scriptId, owner, qqRevision, resumed, retry, catalog) {
        if (!resumed || (scriptId != null && catalogs == null)) return@LaunchedEffect
        profileFailed = false
        try {
            profile = SwipePreferences.load(app, id, scriptId)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            profileFailed = true
            profile = null
        }
    }
    val account = profile
    if (account == null || (scriptId != null && catalog == null)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (profileFailed || (scriptId != null && catalogs?.isEmpty() == true)) {
                TextButton(onClick = { retry++ }) {
                    Text(if (profileFailed) "账号读取失败，点此重试" else "当前音源没有兼容曲库，点此重试")
                }
            } else CircularProgressIndicator(color = meloXAccent())
        }
        return
    }
    key(account.key, revision, historyEnabled) {
        var batch by rememberRetainedPageState(account.key, revision, historyEnabled) { mutableStateOf<SwipeBatch?>(null) }
        var mode by remember { mutableStateOf(batch?.mode ?: SwipeMode.Mix) }
        var page by remember { mutableIntStateOf(batch?.page ?: 1) }
        var loading by remember { mutableStateOf(batch == null || mode == SwipeMode.Replay) }
        var error by remember { mutableStateOf<String?>(null) }
        var tuning by remember { mutableStateOf(false) }
        var displayed by remember { mutableStateOf<MusicTrack?>(null) }
        val snackbar = remember { SnackbarHostState() }
        val paused = remember(account.snoozed, tuning, resumed) {
            activeSnoozes(account.snoozed, System.currentTimeMillis())
        }
        val hasHistory = historyEnabled && account.history != null

        fun reload(next: SwipeMode = mode, play: Boolean = true) {
            if (loading) return
            page = if (mode == next) page + 1 else 1
            mode = next
            playNewBatch = play
            loading = true
        }
        fun storePauses(items: List<SnoozedSong>) {
            val next = activeSnoozes(items, System.currentTimeMillis())
            profile = account.copy(snoozed = next)
            scope.launch { SwipePreferences.save(app, account.key, next) }
        }
        fun restore(song: SnoozedSong) {
            val latest = profile?.takeIf { it.key == account.key } ?: return
            storePauses(latest.snoozed.filterNot { it.key == song.key })
            if (batch == null) reload(play = false)
        }
        fun snooze(song: MusicTrack) {
            val old = batch ?: return
            if (loading || old.tracks.none { it.id == song.id }) return
            val entry = SnoozedSong.from(song, System.currentTimeMillis())
            storePauses(paused + entry)
            val left = old.tracks.filterNot { it.id == song.id }
            val wasPlaying = playback.isPlaying
            val removed = playback.dismissSwipeTrack(old.tracks, song.id)
            batch = if (left.isEmpty()) null else old.copy(tracks = left, token = java.util.UUID.randomUUID().toString())
            if (left.isEmpty()) {
                error = "这一批已听完，换一批继续听"
                reload(play = removed && wasPlaying)
            }
            tuning = false
            snackbar.currentSnackbarData?.dismiss()
            scope.launch {
                if (snackbar.showSnackbar("已暂停推荐 30 天", actionLabel = "撤销",
                        duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) restore(entry)
            }
        }
        LaunchedEffect(page, mode, catalog) {
            if (!loading) return@LaunchedEffect
            val previous = batch?.tracks.orEmpty().mapTo(hashSetOf()) { it.id }
            val playing = playback.mediaId?.let(PlaybackTrackIdentity::decode)
            try {
                val result = swipeCatalog(app, id, scriptId, catalog, previous, page, mode, account, hasHistory, playing)
                ensureActive()
                if (result.tracks.isEmpty()) {
                    if (mode == SwipeMode.Replay && batch?.mode == SwipeMode.Replay) batch = null
                    error = when {
                        mode == SwipeMode.Replay -> "暂无可重温的歌曲，先听几首再回来"
                        paused.isNotEmpty() -> "暂无可推荐的歌曲，可以在刷歌偏好里恢复歌曲"
                        local -> "本地曲库还是空的，请先在音乐服务中扫描歌曲"
                        else -> "当前服务暂无可刷的歌曲，请检查登录状态或稍后重试"
                    }
                } else {
                    batch = result
                    error = null
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                error = "歌曲加载失败，请稍后重试"
            }
            loading = false
            if (error != null) {
                playNewBatch = false
                onBeginConsumed()
                batch?.let {
                    mode = it.mode
                    page = it.page
                    Toast.makeText(app, error, Toast.LENGTH_SHORT).show()
                }
            }
        }
        val ink = MaterialTheme.colorScheme.onBackground
        val accent = meloXAccent()
        val set = batch
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(accent.copy(alpha = .08f), Color.Transparent, accent.copy(alpha = .05f))))) {
            // Only the tab bar can cover this pane. The mini-player is hidden on Swipe.
            val nav = com.lladlam.melox.ui.tablet.splitNavigation()
            val bottomBar = !LocalMeloXListDetail.current || (!nav.right && nav.vertical == 1)
            val clearance = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding() +
                if (bottomBar) 80.dp else 8.dp
            Column(Modifier.fillMaxSize().padding(top = rememberMeloXStableStatusBarHeight() + 6.dp,
                bottom = clearance)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.tab_swipe), fontWeight = FontWeight.Bold, fontSize = 27.sp, color = ink)
                    Spacer(Modifier.width(14.dp))
                    id.builtIn?.let { MusicServiceIcon(it, Modifier.size(18.dp)) }
                    Text(set?.label ?: id.builtIn?.displayName.orEmpty(), Modifier.weight(1f).padding(start = 6.dp),
                        color = ink.copy(alpha = .64f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { tuning = true }, enabled = !loading,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
                        Text((set?.mode ?: mode).title, color = ink, fontSize = 14.sp)
                        MeloXSymbolIcon(MeloXSymbol.ChevronUpDown, Modifier.size(15.dp), accent, iconSize = 12.sp)
                    }
                    TextButton(onClick = { reload() }, enabled = !loading,
                        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 6.dp)) {
                        if (loading && set != null) CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
                        else Text("换一批", color = accent)
                    }
                }
                if (set == null) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 36.dp), verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        if (loading) CircularProgressIndicator(color = accent)
                        else {
                            Text(error.orEmpty(), color = ink.copy(alpha = .7f), textAlign = TextAlign.Center)
                            TextButton(onClick = { reload() }) { Text("重新加载") }
                        }
                    }
                } else key(set.token) {
                    SwipePages(set.tracks, playback, scriptId, active && resumed, !loading && (beginPlayback || playNewBatch),
                        replace = playNewBatch, onStarted = { onBeginConsumed(); playNewBatch = false },
                        onMore = { reload() }, onDisplayed = { displayed = it },
                        onTune = { if (!loading) tuning = true })
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)
                .padding(bottom = clearance))
        }
        SwipeTuningSheet(tuning, set?.mode ?: mode, displayed?.takeIf { set != null }, paused, hasHistory,
            onMode = { selected ->
                tuning = false
                if (selected != set?.mode) reload(selected)
            },
            onSnooze = ::snooze, onRestore = ::restore, onDismiss = { tuning = false })

    }
}

@Composable
private fun SwipePages(
    tracks: List<MusicTrack>, playback: MeloXPlaybackUiState, scriptId: String?, active: Boolean,
    start: Boolean, replace: Boolean, onStarted: () -> Unit, onMore: () -> Unit,
    onDisplayed: (MusicTrack) -> Unit, onTune: () -> Unit,
) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val current = playback.mediaId?.let(PlaybackTrackIdentity::decode)
    val playingPage = tracks.indexOfFirst { it.id == current }
    val pager = rememberPagerState(initialPage = if (replace) 0 else playingPage.coerceAtLeast(0)) { tracks.size }
    var requested by remember { mutableStateOf<MusicResourceId?>(null) }
    var ownsQueue by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<MusicTrack?>(null) }
    val reduce = MeloXSettingsRuntime.reduceMotion
    suspend fun moveTo(index: Int) {
        if (reduce || abs(index - pager.currentPage) > 1) pager.scrollToPage(index)
        else pager.animateScrollToPage(index)
    }
    fun play(index: Int, installBatch: Boolean = false) {
        if (!active || index !in tracks.indices) return
        val song = tracks[index]
        if (!installBatch && song.id == current && requested == null) {
            if (!playback.isPlaying) playback.togglePlayPause()
            return
        }
        requested = song.id
        // Reuse the live queue when possible. A replaced queue or changed script
        // must be submitted with the correct provider metadata again.
        val queue = playback.queue
        if (ownsQueue && queue.size == tracks.size && queue.indices.all {
                PlaybackTrackIdentity.decode(queue[it].mediaId) == tracks[it].id
            }) {
            PlaybackCommands.cancelPendingQueue()
            if (song.id != current) playback.playQueueIndex(index)
            else requested = null
        } else {
            ownsQueue = true
            ProviderPlaybackCommands.playSwipeQueue(app, tracks, index, scriptId) {
                if (requested == song.id) requested = null
            }
        }
    }
    val playPage by rememberUpdatedState<(Int) -> Unit>({ play(it) })
    LaunchedEffect(pager.settledPage, tracks) { tracks.getOrNull(pager.settledPage)?.let(onDisplayed) }
    LaunchedEffect(start, active) {
        if (active && start) {
            onStarted()
            val index = if (replace) 0 else playingPage.takeIf { it >= 0 } ?: pager.settledPage
            play(index, installBatch = true)
        }
    }
    LaunchedEffect(requested) {
        if (requested != null) {
            delay(4500)
            requested = null
        }
    }
    // Commit a single song when a swipe settles, never on partial drags or adjacent prefetch.
    LaunchedEffect(pager, active, tracks) {
        if (!active) return@LaunchedEffect
        snapshotFlow { pager.settledPage }.drop(1).collect { index ->
            val live = playback.mediaId?.let(PlaybackTrackIdentity::decode)
            val track = tracks.getOrNull(index) ?: return@collect
            if (track.id != live || requested != null) playPage(index)
        }
    }
    LaunchedEffect(current, requested, active) {
        if (current == requested && requested != null) requested = null
        if (active && !start && requested == null && playingPage >= 0 && !pager.isScrollInProgress &&
            playingPage != pager.settledPage) moveTo(playingPage)
    }
    Box(Modifier.fillMaxSize()) {
        VerticalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1,
            key = { "${tracks[it].id.sourceId.value}:${tracks[it].id.value}" }) { index ->
            val song = tracks[index]
            val selected = index == pager.settledPage
            val actual = current == song.id
            val running = actual && playback.isPlaying
            val toggle = {
                if (actual && requested == null) playback.togglePlayPause() else playPage(index)
            }
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 22.dp).graphicsLayer {
                if (!reduce) {
                    val fraction = abs(pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                    alpha = 1f - .58f * fraction
                    scaleX = 1f - .08f * fraction
                    scaleY = scaleX
                }
            }) {
                val landscape = maxWidth > maxHeight * 1.22f
                val compact = maxHeight < 410.dp
                val landscapeSide = minOf(maxWidth * .39f, maxHeight * .88f)
                val side = minOf(maxWidth * .94f, maxHeight - if (compact) 152.dp else 233.dp, 420.dp)
                    .coerceAtLeast(0.dp)
                val cover = @Composable { modifier: Modifier ->
                    val shape = RoundedCornerShape(22.dp)
                    Box(modifier.aspectRatio(1f).shadow(12.dp, shape).clip(shape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .combinedClickable(onLongClickLabel = "刷歌偏好", onLongClick = onTune, onClick = toggle),
                        contentAlignment = Alignment.Center) {
                        MeloXSymbolIcon(MeloXSymbol.MusicNote, Modifier.fillMaxSize(.36f), meloXAccent(), iconSize = 64.sp)
                        AsyncImage(model = song.artworkUrl, contentDescription = song.title,
                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (selected && requested == song.id) CircularProgressIndicator(color = Color.White)
                    }
                }
                val details = @Composable { modifier: Modifier ->
                    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(song.title, fontSize = if (compact) 19.sp else 24.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artistText, Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = .64f), fontSize = 15.sp)
                        Spacer(Modifier.height(if (compact) 9.dp else 20.dp))
                        val accent = meloXAccent()
                        LinearProgressIndicator(
                            progress = {
                                if (!actual || playback.durationMs <= 0L) 0f
                                else (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(.92f).height(3.dp), color = accent,
                            trackColor = accent.copy(alpha = .15f), drawStopIndicator = {},
                        )
                        Row(Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else 16.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                            if (selected) SwipeFavorite(song, playback, actual) { menu = song }
                            else Spacer(Modifier.size(44.dp))
                            SwipeAction(MeloXSymbol.Previous, "上一首", enabled = index > 0) {
                                scope.launch { moveTo(index - 1) }
                            }
                            IconButton(onClick = toggle, modifier = Modifier.size(if (compact) 48.dp else 58.dp)
                                .background(accent, CircleShape)) {
                                MeloXSymbolIcon(if (running) MeloXSymbol.Pause else MeloXSymbol.Play, Modifier.size(28.dp),
                                    Color.White, MeloXSymbolVariant.Fill, contentDescription = if (running) "暂停" else "播放")
                            }
                            SwipeAction(MeloXSymbol.Next, "下一首") {
                                if (index < tracks.lastIndex) scope.launch { moveTo(index + 1) } else onMore()
                            }
                            SwipeAction(MeloXSymbol.Ellipsis, "更多") { menu = song }
                        }
                        if (!compact) Text("${index + 1} / ${tracks.size}   ·   " +
                            if (index < tracks.lastIndex) "上滑听下一首" else "点下一首换一批",
                            Modifier.padding(top = 15.dp), color = MaterialTheme.colorScheme.onBackground.copy(alpha = .5f),
                            fontSize = 13.sp)
                    }
                }
                if (landscape) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        cover(Modifier.width(landscapeSide))
                        Spacer(Modifier.width(18.dp))
                        details(Modifier.weight(1f))
                    }
                } else {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        if (side > 28.dp) {
                            cover(Modifier.size(side))
                            Spacer(Modifier.height(if (compact) 14.dp else 26.dp))
                        }
                        details(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
    menu?.let { song ->
        MeloXSongActionsOverlay(song = MeloXLegacyUiBridge.track(song), queue = remember(tracks) { tracks.map(MeloXLegacyUiBridge::track) },
            visible = true, onDismiss = { menu = null }, playbackState = playback)
    }
}

@Composable
private fun SwipeAction(
    symbol: MeloXSymbol, title: String, enabled: Boolean = true, selected: Boolean = false, action: () -> Unit,
) {
    IconButton(onClick = action, enabled = enabled, modifier = Modifier.size(44.dp)) {
        MeloXSymbolIcon(symbol, Modifier.size(25.dp), if (selected) meloXAccent() else LocalContentColor.current,
            if (selected) MeloXSymbolVariant.Fill else MeloXSymbolVariant.Regular, contentDescription = title)
    }
}

@Composable
private fun SwipeFavorite(track: MusicTrack, playback: MeloXPlaybackUiState, actual: Boolean, more: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val source = track.id.sourceId.builtIn
    if (actual && (source == MusicSource.QQMusic || source == MusicSource.Netease || MeloXUnifiedFavorites.enabled(app))) {
        val favorite = rememberTrackFavorite(playback)
        SwipeAction(MeloXSymbol.Heart, "收藏", selected = favorite.liked == true, action = favorite.toggle)
    } else {
        val favorites = com.lladlam.melox.playback.PlaybackFavorites
        val observed = remember(track) { favorites.observe(app, track) }
        val liked by key(track.id) {
            observed.collectAsState(initial = remember { favorites.cached(app, track) })
        }
        var busy by remember(track.id) { mutableStateOf(false) }
        SwipeAction(MeloXSymbol.Heart, "收藏", enabled = !busy, selected = liked == true) {
            val before = liked
            if (before == null) more() else {
                busy = true
                favorites.submit(app, track, !before) { busy = false }
            }
        }
    }
}
