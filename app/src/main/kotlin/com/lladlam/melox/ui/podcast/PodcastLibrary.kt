package com.lladlam.melox.ui.podcast

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.MeloXLegacyUiBridge
import com.lladlam.melox.core.network.*
import com.lladlam.melox.playback.PlaybackCommands
import com.lladlam.melox.playback.PlaybackHistory
import com.lladlam.melox.ui.MeloXBottomContentClearance
import com.lladlam.melox.ui.MeloXInterruptiblePage
import com.lladlam.melox.ui.meloXMorphOrigin
import com.lladlam.melox.ui.collection.PodcastProgramScreen
import com.lladlam.melox.ui.player.songArtworkOrigin
import com.lladlam.melox.ui.player.songContainerOrigin
import com.lladlam.melox.ui.player.songPlayerClick
import com.lladlam.melox.ui.glass.MeloXGlassSegmentedControl
import kotlinx.coroutines.*

private val indexScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

// Only index public track-to-program IDs. Actual plays and account isolation belong to PlaybackHistory.
internal fun rememberProgramIds(context: Context, programs: List<MeloXPodcastProgram>) {
    val app = context.applicationContext
    indexScope.launch {
        val prefs = app.getSharedPreferences("podcast_ids", Context.MODE_PRIVATE)
        val edit = prefs.edit()
        programs.forEach { p ->
            p.playbackSong?.let { edit.putString(it.id.toString(), "${p.id}/${p.radioId}") }
        }
        edit.apply()
    }
}

private suspend fun localPrograms(context: Context) = withContext(Dispatchers.IO) {
    val scope = PlaybackHistory.currentScope(context, SourceId.fromBuiltIn(MusicSource.Netease))
    val ids = context.getSharedPreferences("podcast_ids", Context.MODE_PRIVATE)
    if (scope == null) return@withContext emptyList<Pair<Long, MeloXPodcastProgram>>()
    PlaybackHistory.read(context, scope).mapNotNull { entry ->
        val key = ids.getString(entry.track.id.value, null) ?: return@mapNotNull null
        val song = MeloXLegacyUiBridge.track(entry.track)
        entry.playedAt to MeloXPodcastProgram(
            id = key.substringBefore('/').toLongOrNull() ?: return@mapNotNull null,
            radioId = key.substringAfter('/').toLongOrNull() ?: 0L, radioName = song.album,
            name = song.name, artworkUrl = song.artworkUrl, playbackSong = song, durationMs = song.durationMs,
        )
    }
}

internal fun recentEpisodes(records: List<Pair<Long, MeloXPodcastProgram>>) =
    records.sortedByDescending { it.first }.distinctBy { it.second.id }.map { it.second }

@Composable
internal fun PodcastLibrary(session: NeteaseSessionStore, onBack: (() -> Unit)? = null) {
    val cookie = session.cookie
    key(cookie) {
        PodcastLibraryContent(cookie, onBack)
    }
}

// Keep the destination and its source key until the reverse flight finishes.
@Stable
internal class PodcastLayer<T : Any> {
    var item by mutableStateOf<T?>(null)
        private set
    var origin by mutableStateOf<String?>(null)
        private set
    var visible by mutableStateOf(false)
        private set

    fun open(value: T, key: String) {
        if (item != null) return
        item = value
        origin = key
        visible = true
    }
    fun close() { visible = false }
    fun finish() {
        if (visible) return
        item = null
        origin = null
    }
}

@Composable
private fun PodcastLibraryContent(cookie: String, onBack: (() -> Unit)?) {
    val station = remember { PodcastLayer<MeloXPodcast>() }
    val episode = remember { PodcastLayer<MeloXPodcastProgram>() }
    val client = remember(cookie) { NeteaseUniversalSearchClient(cookieProvider = { cookie }) }
    Box(Modifier.fillMaxSize()) {
        PodcastTabs(cookie, onBack, station, episode)
        MeloXInterruptiblePage(
            visible = episode.visible, originKey = episode.origin, originCornerRadius = 12.dp,
            onBack = episode::close, onExitFinished = episode::finish,
        ) {
            episode.item?.let { program ->
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    PodcastProgramScreen(program.id, episode::close, initial = program, openStation = station::open)
                }
            }
        }
        MeloXInterruptiblePage(
            visible = station.visible, originKey = station.origin, originCornerRadius = 12.dp,
            onBack = station::close, onExitFinished = station::finish,
        ) {
            station.item?.let { podcast ->
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    PodcastDetail(podcast, client, MeloXBottomContentClearance, station::close, {})
                }
            }
        }
    }
}

@Composable
private fun PodcastTabs(
    cookie: String, onBack: (() -> Unit)?,
    station: PodcastLayer<MeloXPodcast>, episode: PodcastLayer<MeloXPodcastProgram>,
) {
    Column(Modifier.fillMaxSize()) {
        if (onBack != null) {
            Row(Modifier.statusBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("‹ 返回") }
                Text("播客", style = MaterialTheme.typography.titleLarge)
            }
        }
        if (!NeteaseSessionStore.containsMusicU(cookie)) {
            Text("请先登录网易云音乐查看播客", Modifier.padding(20.dp))
            return@Column
        }
        key(cookie) {
            var tab by rememberSaveable { mutableIntStateOf(0) }
            MeloXGlassSegmentedControl(
                items = listOf("我听过的播客", "收藏的播客"), selectedIndex = tab,
                onSelected = { tab = it }, modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp),
            )
            Box(Modifier.weight(1f)) {
                if (tab == 0) RecentPrograms(cookie, station::open, episode::open)
                else MeloXPodcastScreen(subscriptionsOnly = true)
            }
        }
    }
}

@Composable
private fun RecentPrograms(
    cookie: String,
    openStation: (MeloXPodcast, String) -> Unit,
    openEpisode: (MeloXPodcastProgram, String) -> Unit,
) {
    val prefix = remember { "podcast-${java.util.UUID.randomUUID()}" }
    val context = LocalContext.current
    val app = context.applicationContext
    var reload by remember { mutableIntStateOf(0) }
    var episodes by remember { mutableStateOf(emptyList<MeloXPodcastProgram>()) }
    var loading by remember { mutableStateOf(true) }
    var stations by remember { mutableStateOf(emptyList<MeloXPodcast>()) }
    var failure by remember { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(Unit) {
        reload++
        onPauseOrDispose { }
    }
    LaunchedEffect(cookie, reload) {
        if (reload == 0) return@LaunchedEffect
        loading = true
        failure = null
        val client = NeteaseUniversalSearchClient(cookieProvider = { cookie })
        val programs = async { readPodcastList { client.recentPodcastPrograms() } }
        val radios = async { readPodcastList { client.recentPodcastStations() } }
        val local = readPodcastList { localPrograms(app) }.orEmpty()
        if (episodes.isEmpty()) episodes = recentEpisodes(local)
        val cloud = programs.await()
        val recent = radios.await()
        if (recent != null) stations = recent
        episodes = if (cloud != null) recentEpisodes(local + cloud)
            else (recentEpisodes(local) + episodes).distinctBy { it.id }
        failure = when {
            cloud == null && recent == null -> "云端同步失败，请检查网络和网易云登录状态"
            cloud == null -> "节目记录同步失败"
            recent == null -> "播客记录同步失败"
            else -> null
        }
        loading = false
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, MeloXBottomContentClearance)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(failure ?: "最近收听", Modifier.weight(1f))
                TextButton(enabled = !loading, onClick = { reload++ }) {
                    Text(if (loading) "同步中…" else if (failure != null) "重试" else "刷新")
                }
            }
            if (episodes.isEmpty() && stations.isEmpty() && !loading && failure == null)
                Text("还没有听过播客", Modifier.padding(vertical = 24.dp))
        }
        if (stations.isNotEmpty()) item(key = "recent-stations") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(stations, key = { it.id }) { station ->
                    val origin = "$prefix-station-${station.id}"
                    Column(Modifier.width(112.dp).meloXMorphOrigin(origin, 12.dp).clickable {
                        openStation(station, origin)
                    }) {
                        AsyncImage(station.artworkUrl, null, Modifier.size(112.dp).clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop)
                        Text(station.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 8.dp))
                    }
                }
            }
            if (episodes.isNotEmpty()) Text("最近收听的节目", style = MaterialTheme.typography.titleMedium)
        }
        items(episodes, key = { it.id }) { p ->
            val origin = "$prefix-program-${p.id}"
            val song = p.playbackSong
            val row = if (song == null) {
                Modifier.meloXMorphOrigin(origin, 12.dp).clickable { openEpisode(p, origin) }
            } else {
                Modifier.songContainerOrigin(origin).clickable(onClick = songPlayerClick(origin, song) {
                    rememberProgramIds(app, episodes)
                    PlaybackCommands.playQueue(context, episodes.mapNotNull { it.playbackSong }, song.id)
                })
            }
            Row(Modifier.fillMaxWidth().then(row).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(p.artworkUrl, null, Modifier.size(54.dp)
                    .then(if (song == null) Modifier else Modifier.songArtworkOrigin(origin, 10.dp))
                    .clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(p.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(p.radioName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (p.radioId > 0) {
                    val link = "$origin-radio"
                    TextButton(modifier = Modifier.meloXMorphOrigin(link, 12.dp), onClick = {
                        openStation(stations.firstOrNull { it.id == p.radioId }
                            ?: MeloXPodcast(p.radioId, p.radioName, p.artworkUrl), link)
                    }) { Text("播客 ›") }
                }
            }
        }
    }
}

private suspend fun <T> readPodcastList(read: suspend () -> List<T>): List<T>? = try {
    read()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
