package com.lladlam.melox.ui.tv

import android.icu.text.AlphabeticIndex
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.lladlam.melox.ui.artwork.MoonlitCover
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.music.provider.*
import com.lladlam.melox.ui.player.Artwork
import com.lladlam.melox.playback.PlaybackTrackIdentity
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive

internal class TvBrowseState {
    val scroll = LazyListState()
    val collections = LazyListState()
    var showCollections by mutableStateOf(false)
    var shelf by mutableStateOf(TvShelf())
    var letter by mutableStateOf<String?>(null)
    var page by mutableIntStateOf(1)
    var refresh by mutableIntStateOf(0)
    var loadedPage = 0
    var updatedAt = 0L
    var force = false
    fun fresh(): Boolean = loadedPage == page && !force &&
        (loadedPage > 1 || SystemClock.elapsedRealtime() - updatedAt < 60_000)
    fun reload() {
        force = true
        page = 1
        refresh++
    }
}

/** Keep the parent list and its scroll anchor while inspecting an album. Never share
 * cached pages across accounts, provider switches, plug-in edits or local tag revisions. */
internal class TvPageStore {
    private val pages = LinkedHashMap<TvRequest, TvBrowseState>(8, .75f, true)
    fun open(request: TvRequest): TvBrowseState {
        val state = pages.getOrPut(request) { TvBrowseState() }
        while (pages.size > 6 || (pages.size > 1 && pages.values.sumOf {
                it.shelf.tracks.size + it.shelf.folders.size
            } > 4_096)) {
            pages.remove(pages.keys.first())
        }
        return state
    }
}

internal fun LibraryKind.caption() = when (this) {
    LibraryKind.Songs -> "歌曲"
    LibraryKind.Albums -> "专辑"
    LibraryKind.Playlists -> "歌单"
    LibraryKind.Artists -> "艺人"
}

private fun Modifier.tvCell(index: Int, cells: List<FocusRequester>) =
    focusRequester(cells[index]).onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val next = when (event.key) {
            Key.DirectionRight -> index + 1
            Key.DirectionLeft -> index - 1
            else -> return@onPreviewKeyEvent false
        }
        cells.getOrNull(next)?.tryFocus() == true
    }

internal class TvLetters(initials: List<String>) {
    private val groups = initials.indices.groupBy { initials[it] }
    val options = groups.keys.sortedBy { if (it == "#") "{" else it }
    fun positions(letter: String?): List<Int>? = letter?.let(groups::get)
}

// Building ICU's Chinese alphabetic index is expensive on TV boxes. Its immutable
// snapshot can be shared across library pages, independent of the current account.
private val tvAlphabet by lazy {
    runCatching { AlphabeticIndex<String>(Locale.CHINA).addLabels(Locale.ENGLISH).buildImmutableIndex() }.getOrNull()
}

@Composable
internal fun rememberTvLetters(shelf: TvShelf, active: Boolean): TvLetters? {
    if (!active || maxOf(shelf.tracks.size, shelf.folders.size) < 10) return null
    var letters by remember(shelf) { mutableStateOf<TvLetters?>(null) }
    LaunchedEffect(shelf) {
        letters = withContext(Dispatchers.Default) {
            val index = tvAlphabet
            val count = if (shelf.tracks.isEmpty()) shelf.folders.size else shelf.tracks.size
            TvLetters(List(count) { i ->
                if (i % 64 == 0) kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val title = if (shelf.tracks.isEmpty()) shelf.folders[i].title else shelf.tracks[i].title
                val key = title.trimStart()
                val bucket = index?.getBucket(index.getBucketIndex(key))?.label
                (bucket ?: key.take(1)).uppercase(Locale.ROOT).takeIf { it.length == 1 && it[0] in 'A'..'Z' } ?: "#"
            })
        }
    }
    return letters
}

@Composable
internal fun TvLibraryTabs(
    kind: LibraryKind, onKind: (LibraryKind) -> Unit, state: TvBrowseState,
    letters: TvLetters?, onFilter: (String?) -> Unit,
) {
    val tabs = LibraryKind.entries
    val cells = remember { List(tabs.size + 1) { FocusRequester() } }
    var choosing by remember(state) { mutableStateOf(false) }
    val current = state.letter?.takeIf { letters?.options?.contains(it) == true }
    var opened by remember(state) { mutableStateOf(false) }
    if (choosing && letters != null) {
        val options = listOf("全部") + letters.options
        val keys = remember(options) { List(options.size) { FocusRequester() } }
        fun dismiss() {
            choosing = false
        }
        BackHandler { dismiss() }
        LaunchedEffect(keys) {
            withFrameNanos { }
            keys[options.indexOf(current ?: "全部").coerceAtLeast(0)].tryFocus()
        }
        val columns = 7
        Text("按首字母筛选已加载的内容", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        options.chunked(columns).forEachIndexed { row, labels ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                labels.forEachIndexed { column, label ->
                    val i = row * columns + column
                    TvAction(label, Modifier.weight(1f).focusRequester(keys[i]).onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val next = when (event.key) {
                            Key.DirectionRight -> i + 1
                            Key.DirectionLeft -> i - 1
                            Key.DirectionDown -> i + columns
                            Key.DirectionUp -> i - columns
                            else -> return@onPreviewKeyEvent false
                        }
                        keys.getOrNull(next)?.tryFocus()
                        true
                    }, selected = label == (current ?: "全部"), cursor = "index:$label") {
                        onFilter(label.takeUnless { i == 0 })
                        dismiss()
                    }
                }
                repeat(columns - labels.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    } else {
        LaunchedEffect(choosing, state) {
            if (opened) { withFrameNanos { }; cells.last().tryFocus(); opened = false }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val targets = if (letters == null) cells.dropLast(1) else cells
            tabs.forEachIndexed { i, tab ->
                TvAction(tab.caption(), Modifier.weight(1f).tvCell(i, targets), selected = kind == tab,
                    cursor = "library:$tab") { onKind(tab) }
            }
            if (letters != null) {
                TvAction(current ?: "索引", Modifier.weight(1f).tvCell(tabs.size, cells),
                    selected = current != null, cursor = "index") { opened = true; choosing = true }
            }
        }
    }
}

/** Home shelves can return both entity types in the same request. Switch
 * the visible list locally, keeping separate scroll/focus for the two sets. */
@Composable
internal fun TvHomeTabs(sourceIsLocal: Boolean, state: TvBrowseState) {
    val keys = remember { List(2) { FocusRequester() } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TvAction(if (sourceIsLocal) "本地歌曲" else "推荐歌曲", Modifier.weight(1f).tvCell(0, keys),
            selected = !state.showCollections, cursor = "home:tracks") { state.showCollections = false }
        TvAction(if (sourceIsLocal) "我的歌单" else "精选歌单", Modifier.weight(1f).tvCell(1, keys),
            selected = state.showCollections, cursor = "home:lists") { state.showCollections = true }
    }
}

internal fun LazyListScope.tvSearchBoard(recent: List<String>, editor: FocusRequester, search: (String) -> Unit, clear: () -> Unit) {
    if (recent.isNotEmpty()) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("最近搜索", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                TvAction("清除记录", cursor = "clear-history", onClick = clear)
            }
        }
        recent.chunked(3).forEach { words ->
            item {
                val keys = remember(words) { List(words.size) { FocusRequester() } }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    words.forEachIndexed { i, word ->
                        TvAction(word, Modifier.weight(1f).tvCell(i, keys), cursor = "recent:$word") { search(word) }
                    }
                    repeat(3 - words.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    item { Text("探索音乐", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
    val topics = listOf("华语流行", "轻音乐", "电影原声", "摇滚", "爵士", "古典", "民谣", "电子", "粤语经典")
    val tints = listOf(Color(0xff893960), Color(0xff216b72), Color(0xff494081),
        Color(0xff904433), Color(0xff345588), Color(0xff735438))
    items(3, key = { "topics:$it" }) { row ->
        val keys = remember { List(3) { FocusRequester() } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) { i ->
                val index = row * 3 + i
                val label = topics[index]
                val tint = tints[index % tints.size]
                val shape = RoundedCornerShape(16.dp)
                var focused by remember { mutableStateOf(false) }
                val zoom = animateFloatAsState(if (focused && !MeloXSettingsRuntime.reduceMotion) 1.04f else 1f,
                    spring(.86f, 470f), label = "topic")
                Box(Modifier.weight(1f).height(76.dp).tvCell(i, keys).tvCursor("topic:$label")
                    .onPreviewKeyEvent { event ->
                        row == 0 && recent.isEmpty() && event.type == KeyEventType.KeyDown &&
                            event.key == Key.DirectionUp && editor.tryFocus()
                    }
                    .graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }
                    .onFocusChanged { focused = it.isFocused }.clip(shape)
                    .background(Brush.linearGradient(listOf(tint, tint.copy(alpha = .38f))))
                    .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else Color.White.copy(.15f), shape)
                    .clickable(role = Role.Button) { search(label) }) {
                    androidx.compose.foundation.Canvas(Modifier.align(Alignment.BottomEnd)
                        .offset(17.dp, 16.dp).size(68.dp)) {
                        val r = size.minDimension / 2
                        drawCircle(Color(0xff181623))
                        for (groove in 5..9) drawCircle(Color.White.copy(.12f), r * groove / 10,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = .7.dp.toPx()))
                        drawArc(Color.White.copy(.16f), 190f + index * 13f, 48f, true)
                        drawCircle(tint, r * .39f)
                        drawCircle(Color.White.copy(.85f), r * .09f)
                    }
                    Text(label, Modifier.align(Alignment.CenterStart).padding(start = 13.dp, end = 40.dp),
                        fontSize = 16.sp, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

internal fun LazyListScope.tvPosters(folders: List<LibraryFolder>, open: (LibraryFolder) -> Unit, columns: Int = 2) {
    items((folders.size + columns - 1) / columns, key = { "sleeve:${folders[it * columns].id}" }) { index ->
        val start = index * columns
        val count = minOf(columns, folders.size - start)
        val cells = remember(count) { List(count) { FocusRequester() } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(count) { i ->
                val folder = folders[start + i]
                TvPoster(folder.title, folder.subtitle, folder.artwork, "folder:${folder.id}",
                    Modifier.weight(1f).tvCell(i, cells).aspectRatio(if (columns == 2) 1.47f else 1f)) { open(folder) }
            }
            repeat(columns - count) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Keep the original shelf index so pressing a tile starts that exact queue position. */
internal fun LazyListScope.tvSpotlights(shelf: TvShelf, mediaId: String?, play: (Int) -> Unit): Int {
    val count = when (shelf.tracks.size) {
        0 -> return 0
        1 -> 1
        2, 3 -> 2
        else -> 4
    }
    item(key = "home:spotlights") {
        val cells = remember(count) { List(count) { FocusRequester() } }
        @Composable fun tile(i: Int, modifier: Modifier) {
            val track = shelf.tracks[i]
            val target = modifier.focusRequester(cells[i]).onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val next = when (e.key) {
                    Key.DirectionLeft -> if (i > 1) 1 else i - 1
                    Key.DirectionRight -> if (i < 2) i + 1 else -1
                    Key.DirectionUp -> if (i == 3) 2 else -1
                    Key.DirectionDown -> if (i == 2) 3 else -1
                    else -> -1
                }
                cells.getOrNull(next)?.tryFocus() == true
            }
            TvPoster(track.title, track.artistText, track.artworkUrl, "song:${track.id}:$i",
                target, mediaId == PlaybackTrackIdentity.encode(track.id), compact = i >= 2) { play(i) }
        }
        Row(Modifier.fillMaxWidth().aspectRatio(when (count) { 4 -> 2.46f; 2 -> 1.96f; else -> 2.15f }),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            tile(0, Modifier.weight(1f).fillMaxHeight())
            if (count > 1) tile(1, Modifier.weight(1f).fillMaxHeight())
            if (count == 4) Column(Modifier.weight(1.14f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                tile(2, Modifier.weight(1f).fillMaxWidth())
                tile(3, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
    return count
}

@Composable
private fun TvPoster(title: String, subtitle: String?, artwork: String?, cursor: String,
    modifier: Modifier, current: Boolean = false, compact: Boolean = false, select: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val zoom = animateFloatAsState(if (focused && !MeloXSettingsRuntime.reduceMotion) 1.035f else 1f,
        spring(.84f, 460f), label = "tv-collection")
    val shape = RoundedCornerShape(15.dp)
    val caption = remember { Brush.verticalGradient(0f to Color.Transparent, .45f to Color(0x44000000), 1f to Color(0xef000000)) }
    val placeholder = remember(title, subtitle) { MoonlitCover(title + subtitle.orEmpty()) }
    Box(modifier.tvCursor(cursor)
        .graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }
        .onFocusChanged { focused = it.isFocused }
        .clip(shape).border(if (focused) 3.dp else 1.dp, if (focused) Color.White else Color.White.copy(.13f), shape)
        .clickable(role = Role.Button, onClick = select)) {
        Artwork(artwork, Modifier.matchParentSize(), placeholder = placeholder)
        if (current) Text("当前曲目", Modifier.padding(10.dp).background(Color(0xc4000000), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 3.dp), color = Color.White, fontSize = 12.sp)
        Column(Modifier.matchParentSize().background(caption).padding(horizontal = 13.dp, vertical = if (compact) 8.dp else 12.dp),
            verticalArrangement = Arrangement.Bottom) {
            Text(title, fontSize = if (compact) 15.sp else 17.sp, lineHeight = 20.sp, maxLines = if (compact) 1 else 2, color = Color.White,
                fontWeight = FontWeight.SemiBold, overflow = TextOverflow.Ellipsis)
            subtitle?.takeUnless { it.isBlank() || compact }?.let {
                Text(it, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, color = Color.White.copy(.82f),
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

internal fun LazyListScope.tvEntries(
    shelf: TvShelf, columns: Int, positions: List<Int>?, mediaId: String?,
    play: (Int) -> Unit, open: (LibraryFolder) -> Unit, offset: Int = 0,
) {
    val tracks = shelf.tracks.isNotEmpty()
    val count = ((positions?.size ?: if (tracks) shelf.tracks.size else shelf.folders.size) - offset).coerceAtLeast(0)
    fun original(index: Int) = positions?.get(index + offset) ?: (index + offset)
    items((count + columns - 1) / columns) { row ->
        val start = row * columns
        val cellCount = minOf(columns, count - start)
        val cells = remember(cellCount) { List(cellCount) { FocusRequester() } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(cellCount) { column ->
                val i = original(start + column)
                val modifier = Modifier.weight(1f).tvCell(column, cells)
                if (tracks) {
                    val item = shelf.tracks[i]
                    TvSong(item.title, item.artistText, item.artworkUrl, mediaId == PlaybackTrackIdentity.encode(item.id),
                        modifier, "song:${item.id}:$i", columns > 1) { play(i) }
                } else {
                    val item = shelf.folders[i]
                    TvSong(item.title, item.subtitle.orEmpty(), item.artwork, false,
                        modifier, "folder:${item.id}", columns > 1) { open(item) }
                }
            }
            repeat(columns - cellCount) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun TvSong(
    title: String, artist: String, artwork: String?, active: Boolean, modifier: Modifier = Modifier.fillMaxWidth(),
    cursor: String, compact: Boolean = false, select: () -> Unit,
) {
    TvAction(title, modifier, active, artist, artwork = {
        Artwork(artwork, Modifier.size(if (compact) 39.dp else 46.dp).clip(RoundedCornerShape(8.dp)))
    }, cursor = cursor, onClick = select)
}
