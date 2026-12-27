package com.lladlam.melox.ui.library

import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.playback.PlaybackCommands
import com.lladlam.melox.ui.MeloXSongOriginContainer
import com.lladlam.melox.ui.player.songPlayerClick
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.sonify.toSearchSong
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import kotlin.math.abs
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import com.lladlam.melox.ui.layout.currentPaneSizeDp
import androidx.compose.ui.zIndex
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.library.NeteaseLibrarySnapshot
import com.lladlam.melox.playback.PlaybackHistory
import com.lladlam.melox.ui.MeloXInterruptiblePage
import com.lladlam.melox.ui.meloXMorphOrigin
import com.lladlam.melox.ui.discovery.DiscoveryTrack
import com.lladlam.melox.ui.discovery.TrackOptions
import com.lladlam.melox.ui.layout.rememberMeloXStableStatusBarHeight

internal fun shelfAlbums(source: MusicSource, saved: List<MusicAlbumSummary>, songs: List<SearchSong>): List<MusicAlbumSummary> {
    val result = saved.associateByTo(linkedMapOf()) { it.id }
    for (song in songs) {
        if (result.size >= 120) break
        val album = song.providerTrack?.album
        val id = album?.id ?: song.albumId?.takeIf { source == MusicSource.Netease && it > 0L }
            ?.let { MusicResourceId(source, it.toString()) } ?: continue
        if (id.sourceId.builtIn != source || id in result) continue
        val title = album?.name?.ifBlank { song.album } ?: song.album
        if (title.isNotBlank()) result[id] = MusicAlbumSummary(id, title, album?.artworkUrl ?: song.artworkUrl,
            listOf(MusicArtistRef(name = song.artists)))
    }
    return result.values.toList()
}

@Composable
internal fun LibraryLanding(
    source: MusicSource, snapshot: NeteaseLibrarySnapshot?, saved: List<MusicAlbumSummary>,
    loading: Boolean, openAlbum: (MusicAlbumSummary, String) -> Unit,
    pages: Map<String, String> = emptyMap(),
    artists: List<MusicArtistSummary> = emptyList(),
    downloads: List<SearchSong> = emptyList(),
    select: (String) -> Unit = {},
    openArtist: (MusicArtistSummary, String) -> Unit = { _, _ -> },
    openPlaylist: (com.lladlam.melox.core.library.NeteasePlaylistSummary, String) -> Unit = { _, _ -> },
    browse: @Composable (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val revision by PlaybackHistory.changes.collectAsState()
    val history = MeloXSettingsRuntime.listeningHistoryEnabled
    var played by remember(source) { mutableStateOf(emptyList<SearchSong>()) }
    LaunchedEffect(source, revision, history) {
        if (!history) { played = emptyList(); return@LaunchedEffect }
        val local = runCatching {
            PlaybackHistory.currentScope(context, SourceId.fromBuiltIn(source))?.let {
                PlaybackHistory.read(context, it).map { entry -> DiscoveryTrack.Provider(entry.track).toSearchSong() }
            }
        }.getOrNull()
        played = local.orEmpty()
    }
    val recent = remember(played, snapshot, history) {
        if (!history) emptyList() else (played + snapshot?.recentSongs.orEmpty())
            .distinctBy { it.providerTrack?.id?.value ?: it.id.toString() }
    }
    val albums = remember(saved, snapshot, recent, source) {
        shelfAlbums(source, saved, recent + snapshot?.likedSongs.orEmpty().take(160))
    }
    val surface = MaterialTheme.colorScheme.background
    val bg = lerp(surface, MaterialTheme.colorScheme.onBackground, if (surface.luminance() > .5f) .035f else .015f)
    val recentWidth = minOf(210.dp, currentPaneSizeDp().width * .42f)
    val top = rememberMeloXStableStatusBarHeight()
    var target by rememberSaveable(source) { mutableStateOf("") }
    var open by rememberSaveable(source) { mutableStateOf(false) }
    fun show(key: String) { target = key; open = true }
    val shelf = "shelf-all-$source"
    val historyKey = "shelf-history-$source"
    val browseKey = "shelf-browse-$source"
    val listState = rememberLazyListState()
    val layout = rememberShelfLayout("library-$source", listState, listOf("Albums"))
    val playlists = snapshot?.playlists.orEmpty()
    val app = context.applicationContext
    val client = remember(app) { com.lladlam.melox.core.network.NeteaseUniversalSearchClient(
        cookieProvider = { com.lladlam.melox.core.account.NeteaseSessionStore.readCookie(app) }) }
    var cloud by remember(source) { mutableStateOf<List<SearchSong>>(emptyList()) }
    val loadedPreviews = remember(source) { mutableSetOf<String>() }
    LaunchedEffect(loading) { if (loading) loadedPreviews.clear() }
    var podcasts by remember { mutableStateOf<List<com.lladlam.melox.core.network.MeloXPodcast>>(emptyList()) }
    val all = buildList {
        add("Albums")
        if (history && (recent.isNotEmpty() || "History" in pages)) add("History")
        addAll(pages.keys.filterNot { it == "Albums" || it == "History" })
    }
    val ordered = shelfOrder(all, layout.cards)
    val names = pages + mapOf("Albums" to "专辑架", "History" to "最近播放")
    val drawerHeader = com.lladlam.melox.ui.discovery.LocalDrawerPageHeader.current
    val sectionTitle = when (target) {
        shelf -> "专辑架"
        historyKey -> "最近播放"
        else -> names[target.removePrefix("$browseKey-")] ?: "全部分类"
    }
    if (drawerHeader != null && open) {
        androidx.compose.runtime.DisposableEffect(drawerHeader, source, sectionTitle) {
            val child = com.lladlam.melox.ui.discovery.DrawerPageHeader(sectionTitle) { open = false }
            drawerHeader.value = child
            onDispose { if (drawerHeader.value === child) drawerHeader.value = null }
        }
    }
    fun showPage(id: String) {
        if (id != "Albums" && id != "History") select(id)
        show(when (id) { "Albums" -> shelf; "History" -> historyKey; else -> "$browseKey-$id" })
    }
    Box(Modifier.fillMaxSize().background(bg)) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(
            top = top + (if (drawerHeader == null) 52.dp else 12.dp), bottom = 190.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item("title") {
                Text("曲库", Modifier.padding(horizontal = 27.dp), fontSize = 32.sp,
                    lineHeight = 40.sp, fontWeight = FontWeight.Medium)
            }
            ordered.forEach { id ->
                item(layout.key(id)) {
                    val headingKey = when (id) { "Albums" -> shelf; "History" -> historyKey; else -> "$browseKey-$id" }
                    var pending by remember { mutableStateOf(false) }
                    var failed by remember { mutableStateOf(false) }
                    if (id == "Cloud" || id == "Podcasts") LaunchedEffect(id, loading) {
                        if (loading && snapshot == null || id in loadedPreviews) return@LaunchedEffect
                        pending = true
                        try {
                            if (id == "Cloud") cloud = client.cloudSongs(limit = 24, offset = 0).values.map { it.song }
                            else podcasts = client.subscribedPodcasts(limit = 24).values
                            loadedPreviews.add(id)
                            failed = false
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: Exception) { failed = true }
                        finally { pending = false }
                    }
                    val tracks = when (id) {
                        "Songs" -> snapshot?.likedSongs.orEmpty()
                        "History" -> recent
                        "Downloads" -> downloads
                        "Cloud" -> cloud
                        else -> emptyList()
                    }
                    val entries = remember(id, tracks, albums, playlists, artists, podcasts) {
                        when (id) {
                            "Albums" -> albums.map { ShelfEntry(it.id.value, it.title, it.artists.joinToString(" / ") { a -> a.name }, it.artworkUrl) }
                            "Artists" -> artists.map { ShelfEntry(it.id.value, it.name, it.description.orEmpty(), it.artworkUrl) }
                            "Playlists" -> playlists.map { ShelfEntry(it.id.toString(), it.name, "${it.trackCount} 首", it.coverUrl) }
                            "Podcasts" -> podcasts.map { ShelfEntry(it.id.toString(), it.name, it.category.orEmpty(), it.artworkUrl) }
                            else -> tracks.map { it.shelfEntry() }
                        }
                    }
                    val onCard: (Int, String) -> Unit = { i, origin ->
                        when (id) {
                            "Albums" -> openAlbum(albums[i], origin)
                            "Artists" -> openArtist(artists[i], origin)
                            "Playlists" -> openPlaylist(playlists[i], origin)
                            "Podcasts" -> com.lladlam.melox.ui.collection.MeloXCollectionDetailActivity.launchPodcast(context, podcasts[i].id)
                            else -> PlaybackCommands.playQueue(context, tracks, tracks[i].id)
                        }
                    }
                    ShelfRegion(layout, id, ordered, Modifier.animateItem(placementSpec = if (layout.dragged == id || MeloXSettingsRuntime.reduceMotion) null else androidx.compose.animation.core.tween(210))) { is3d ->
                        Column {
                            ShelfHeader(names.getValue(id), headingKey, if (id == "Albums") "⛶" else "›") { showPage(id) }
                            val prefix = "library-$source-$id"
                            if (entries.isEmpty()) {
                                if (pending || loading && snapshot == null) {
                                    if (is3d) ShelfPlaceholder()
                                    else LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 27.dp))
                                } else Text(if (failed) "点标题重新加载" else "暂无内容",
                                    Modifier.padding(horizontal = 27.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else if (is3d) CoverFlow(entries, prefix, open = onCard)
                            else LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                itemsIndexed(entries.take(20)) { i, entry ->
                                    val origin = "$prefix-$i-${entry.id}"
                                    val play = { onCard(i, origin) }
                                    val card = if (bg.luminance() > .5f) Color.White else MaterialTheme.colorScheme.surfaceVariant
                                    val shape = RoundedCornerShape(18.dp)
                                    val base = Modifier.width(recentWidth).clip(shape).background(card)
                                    val song = entry.song
                                    if (song == null) Column(base.meloXMorphOrigin(origin, 18.dp).clickable(onClick = play).padding(8.dp)) {
                                        Cover(entry.image, entry.title, Modifier.fillMaxWidth().aspectRatio(1f))
                                        Text(entry.title, Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(entry.subtitle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    } else {
                                        val tap = songPlayerClick(origin, song, play)
                                        MeloXSongOriginContainer(origin, 14.dp, card, Modifier.width(recentWidth)) { cover ->
                                            Column(base.clickable(onClick = tap).padding(8.dp)) {
                                                Cover(song.artworkUrl, song.name, Modifier.fillMaxWidth().aspectRatio(1f).then(cover))
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text(song.artists, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                    TrackOptions(song, MaterialTheme.colorScheme.onSurface, outlined = false)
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
            item("browse") {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 16.dp)
                    .meloXMorphOrigin(browseKey, 18.dp).clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surface).clickable { show(browseKey) }) {
                    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("全部分类", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        Text("›", fontSize = 22.sp)
                    }
                }
            }
            if (albums.isEmpty() && recent.isEmpty() && !loading && playlists.isEmpty() && snapshot?.likedSongs.isNullOrEmpty()) item {
                Text("收藏专辑或播放歌曲后，会在这里显示。", Modifier.padding(horizontal = 24.dp))
            }
        }
        MeloXInterruptiblePage(visible = open, originKey = target, onBack = { open = false },
            modifier = Modifier.fillMaxSize().zIndex(1f)) {
            Column(Modifier.fillMaxSize().background(bg).padding(top = top)) {
                if (drawerHeader == null) Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { open = false }) { Text("‹ 曲库", fontSize = 17.sp) }
                    Text(sectionTitle,
                        fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                }
                when (target) {
                    shelf -> LazyVerticalGrid(columns = GridCells.Adaptive(140.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 180.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(albums, key = { it.id.value }) { album ->
                            val key = "grid-$source-" + album.id.value
                            Column(Modifier.meloXMorphOrigin(key, 12.dp).clickable { openAlbum(album, key) }) {
                                Cover(album.artworkUrl, album.title, Modifier.fillMaxWidth().aspectRatio(1f))
                                Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    historyKey -> {
                        val historyList = rememberLazyListState()
                        val presentation = rememberShelfLayout("recent-$source", historyList)
                        LazyColumn(state = historyList, contentPadding = PaddingValues(bottom = 180.dp)) {
                            if (recent.isEmpty()) item {
                                Text("暂无播放记录", Modifier.padding(22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                trackFlow(presentation, recent, "recent-$source") { i ->
                                    PlaybackCommands.playQueue(context, recent, recent[i].id)
                                }
                                if ("tracks" !in presentation.cards) items(recent) { song ->
                                    MeloXLibraryTrackRow(song) { PlaybackCommands.playQueue(context, recent, song.id) }
                                }
                            }
                        }
                    }
                    else -> browse(target == browseKey)
                }
            }
        }
    }
}

@Composable
private fun ShelfHeader(title: String, key: String, icon: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 27.dp).meloXMorphOrigin(key, 12.dp)
        .clickable(onClick = action).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Medium)
        val ink = MaterialTheme.colorScheme.onBackground
        Canvas(Modifier.size(24.dp)) {
            val w = size.width
            if (icon == "⛶") {
                for (x in listOf(-1, 1)) for (y in listOf(-1, 1)) {
                    val corner = center + Offset(x * w * .28f, y * w * .28f)
                    drawLine(ink, corner, corner - Offset(x*w*.15f, 0f), 1.6.dp.toPx(), StrokeCap.Round)
                    drawLine(ink, corner, corner - Offset(0f, y*w*.15f), 1.6.dp.toPx(), StrokeCap.Round)
                }
            } else for (y in listOf(-1, 1)) drawLine(ink.copy(.5f), center + Offset(w*.14f,0f),
                center + Offset(-w*.12f, y*w*.26f), 1.4.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
private fun Cover(url: String?, title: String, modifier: Modifier) {
    val artwork = remember(title) { com.lladlam.melox.ui.artwork.MoonlitCover(title) }
    val clipped = modifier.clip(RoundedCornerShape(11.dp))
    if (url.isNullOrBlank()) {
        androidx.compose.foundation.Image(artwork, null, clipped, contentScale = ContentScale.Crop)
    } else {
        com.lladlam.melox.ui.discovery.HomeArtwork(
            url, null, clipped.background(MaterialTheme.colorScheme.surfaceVariant),
            contentScale = ContentScale.Crop, fallback = artwork,
        )
    }
}


// The same geometry is used for tracks, artists, playlists and albums. Only
// visible covers are composed, even when the collection spans thousands of songs.
internal data class ShelfEntry(val id: String, val title: String, val subtitle: String,
                               val image: String?, val song: SearchSong? = null)
internal fun SearchSong.shelfEntry() = ShelfEntry(providerTrack?.id?.value ?: id.toString(), name, artists, artworkUrl, this)

@Composable
private fun defaultCoverState(entries: List<ShelfEntry>, prefix: String): LazyListState {
    val search = prefix.startsWith("search-")
    return key(prefix, if (search) entries.firstOrNull()?.id else null) {
        rememberLazyListState(if (search) 0 else if (entries.size >= 4) 2 else if (entries.size == 3) 1 else 0)
    }
}

@Composable
internal fun CoverFlow(entries: List<ShelfEntry>, prefix: String,
                       origin: (ShelfEntry) -> String = { "$prefix-${it.id}" },
                       state: LazyListState = defaultCoverState(entries, prefix),
                       open: (Int, String) -> Unit) {
    if (entries.isEmpty()) return
    val reduced = MeloXSettingsRuntime.reduceMotion
    val center by remember(state) { derivedStateOf {
        state.layoutInfo.visibleItemsInfo.minByOrNull { abs(it.offset) }?.index ?: state.firstVisibleItemIndex
    } }
    val index = center.coerceIn(entries.indices)
    val selected = entries[index]
    val counts = remember(entries) { entries.groupingBy { it.id }.eachCount() }
    fun key(i: Int) = origin(entries[i]) + if (counts[entries[i].id] == 1) "" else "-$i"
    val follow = androidx.compose.runtime.key(state) { rememberCoroutineScope() }
    @Composable fun click(i: Int): () -> Unit {
        val onClick = { open(i, key(i)) }
        val track = entries[i].song ?: return onClick
        val play = songPlayerClick(key(i), track, onClick)
        return {
            play()
            follow.launch {
                if (reduced) state.scrollToItem(i) else state.animateScrollToItem(i)
            }
        }
    }
    val limit = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
    var pull by remember(state, reduced) { mutableFloatStateOf(0f) }
    val edge = remember(state, reduced, limit) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull * available.x >= 0f) return Offset.Zero
                val before = pull
                pull += available.x.coerceIn(-abs(pull), abs(pull))
                return Offset(pull - before, 0f)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (reduced || available.x == 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                pull = (pull + available.x * .42f * (1f - abs(pull) / limit)).coerceIn(-limit, limit)
                return Offset(available.x, 0f)
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (!reduced && abs(available.x) > 350f && abs(pull) < 1f && abs(consumed.x) > 0f &&
                    (!state.canScrollForward || !state.canScrollBackward))
                    pull = (available.x * .009f).coerceIn(-limit, limit)
                return Velocity.Zero
            }
        }
    }
    val displaced by remember(state, reduced) { derivedStateOf { pull != 0f } }
    val dragging by state.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(state, dragging, displaced, reduced) {
        if (dragging || !displaced) return@LaunchedEffect
        androidx.compose.animation.core.animate(pull, 0f,
            animationSpec = androidx.compose.animation.core.spring(dampingRatio = .83f, stiffness = 670f)) { v, _ -> pull = v }
        pull = 0f
    }
    // Keep every origin on its own cover, including while the snap index changes.
    Column {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        // Size against the actual pane, including split-screen and short landscape windows.
        val height = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
        val side = minOf(if (maxWidth >= 600.dp) 276.dp else 218.dp, maxWidth * .4f,
            (height * .38f).coerceAtLeast(100.dp))
        LazyRow(Modifier.fillMaxWidth().nestedScroll(edge).graphicsLayer { translationX = pull }, state = state, overscrollEffect = null, flingBehavior = rememberSnapFlingBehavior(state),
            contentPadding = PaddingValues(horizontal = (maxWidth-side)/2),
            horizontalArrangement = Arrangement.spacedBy(-side * .31f)) {
            itemsIndexed(entries, key = { i, _ -> key(i) }) { i, entry ->
                val id = key(i)
                val tap = click(i)
                Column(Modifier.width(side).zIndex(-abs(center-i).toFloat()).graphicsLayer {
                    val x = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.offset ?: 0
                    val offset = x / (size.width * .69f).coerceAtLeast(1f)
                    val f = offset.coerceIn(-1f, 1f)
                    val far = (abs(offset)-1f).coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(.5f, .41f)
                    cameraDistance = 5 * density
                    rotationY = if (reduced) 0f else -f * (37f + 9f * far)
                    scaleX = 1f - abs(f) * .265f - .23f * far
                    scaleY = scaleX
                    translationY = (abs(f) * .04f + far * .02f) * size.width
                }) {
                    if (entry.song == null) {
                        Cover(entry.image, entry.title, Modifier.size(side).meloXMorphOrigin(id, 11.dp).clickable(onClick = tap))
                    } else {
                        MeloXSongOriginContainer(id, 11.dp, Color.Transparent, Modifier.size(side)) { bounds ->
                            Cover(entry.image, entry.title, Modifier.fillMaxSize().then(bounds).clickable(onClick = tap))
                        }
                    }
                    Box(Modifier.padding(top = 2.dp).fillMaxWidth().height(side * .23f)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; alpha = .26f }
                        .drawWithContent {
                            drawContent()
                            drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent)), blendMode = BlendMode.DstIn)
                        }) {
                        Cover(entry.image, entry.title, Modifier.wrapContentHeight(Alignment.Top, unbounded = true)
                            .size(side).graphicsLayer { scaleY = -1f })
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 24.dp)
        .clickable(onClick = click(index)), horizontalAlignment = Alignment.CenterHorizontally) {
        if (selected.subtitle.isNotBlank()) Text(selected.subtitle, fontSize = 13.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        com.lladlam.melox.ui.account.TrackTitle(selected.song?.vipOnly == true) {
            Text(selected.title, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    }
}

@Composable
internal fun ShelfPlaceholder() {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        val side = minOf(218.dp, maxWidth * .4f)
        val color = MaterialTheme.colorScheme.surfaceVariant
        Box(Modifier.fillMaxWidth(.8f).height(side * .76f).background(color.copy(alpha=.45f), RoundedCornerShape(12.dp)))
        Box(Modifier.size(side).background(color, RoundedCornerShape(12.dp)))
    }
}
