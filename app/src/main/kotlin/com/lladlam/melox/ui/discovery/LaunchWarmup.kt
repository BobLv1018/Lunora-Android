package com.lladlam.melox.ui.discovery

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import coil3.imageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.playback.PlaybackHistory
import com.lladlam.melox.ui.glass.MeloSfTypefaceCache
import com.lladlam.melox.ui.player.MeloXPlaybackUiState
import com.lladlam.melox.ui.settings.DEFAULT_WELCOME_SECONDS
import com.lladlam.melox.ui.sonify.ArtistPresentationCache
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Reading time and warm-up share a clock. A slow task never starts a second wait.
internal fun welcomeWaitMillis(elapsed: Long, ready: Boolean, seconds: Int = DEFAULT_WELCOME_SECONDS): Long {
    val minimum = seconds.coerceIn(0, 5) * 1_000L
    val deadline = if (ready) minimum else maxOf(minimum, 4_400L)
    return (deadline - elapsed.coerceAtLeast(0L)).coerceAtLeast(0L)
}

@Stable
internal class LaunchPreparation {
    var ui by mutableStateOf(false)
    var library by mutableStateOf(false)
    var glass by mutableStateOf(false)
    var playback by mutableStateOf(false)
    var homeRequired by mutableStateOf(true)
    var home by mutableStateOf(HomeLaunchState.Waiting)
    val covers = mutableStateListOf<LaunchCover>()
    var deferred by mutableStateOf(false)
    val decoders = Semaphore(3)

    suspend fun optional(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            deferred = true
        } catch (_: Exception) {
            deferred = true
        }
    }

    suspend fun cover(app: Context, url: String, side: Int): Boolean {
        var decoded = false
        decoders.withPermit {
            optional {
                val result = app.imageLoader.execute(ImageRequest.Builder(app).data(url).size(side).build())
                decoded = result is coil3.request.SuccessResult
                if (!decoded) deferred = true
            }
        }
        return decoded
    }
}

internal data class LaunchProgress(
    val fraction: Float, val label: String, val settled: Boolean, val summary: String,
    val coverStage: Boolean,
)

internal fun WelcomeAvatarState.progress(settledUrl: String?, coverLabelShown: Boolean): LaunchProgress {
    val work = preparation
    val identity = profile
    val portrait = identity != null && (identity.avatar.isNullOrBlank() || identity.avatar == settledUrl)
    val homeReady = !work.homeRequired || work.home != HomeLaunchState.Waiting
    val covers = if (work.homeRequired) work.covers else emptyList()
    val prepared = covers.count { it.loaded == true }
    val failed = covers.count { it.loaded == false }
    val images = homeReady && prepared + failed == covers.size
    val partial = work.deferred || failed > 0 || (work.homeRequired && work.home == HomeLaunchState.Unavailable)
    val done = listOf(work.ui, work.library, portrait, work.playback, work.glass, homeReady)
    val coverStage = done.all { it } && covers.isNotEmpty()
    val settled = done.all { it } && images && (!coverStage || coverLabelShown)
    val ratio = if (covers.isNotEmpty()) prepared.toFloat() / covers.size else if (homeReady) 1f else 0f
    val fraction = ((done.count { it } + 2f * ratio) / 8f).coerceAtMost(
        when {
            partial -> .97f
            !settled -> .98f
            else -> 1f
        }
    )
    val summary = buildList {
        if (work.ui) add("界面与字体")
        if (work.library) add("音乐库")
        if (portrait) add("账户与头像")
        if (work.playback) add("播放队列")
        if (work.glass) add("转场")
        if (work.homeRequired && work.home == HomeLaunchState.Ready) add("首页")
        if (covers.isNotEmpty()) add("封面 $prepared/${covers.size}")
    }.joinToString(" · ")
    val label = when {
        !work.ui -> "正在预加载界面与字体"
        !work.library -> "正在读取音乐库与播放历史"
        !portrait -> "正在读取账户与头像"
        !work.playback -> "正在连接播放器与恢复队列"
        !work.glass -> "正在预热玻璃效果与转场"
        !homeReady -> "正在准备首页推荐"
        !settled -> "正在加载首页封面"
        partial -> "部分内容稍后加载"
        else -> "准备就绪"
    }
    return LaunchProgress(fraction, label, settled, summary, coverStage)
}

@Composable
internal fun LaunchUiWarmup() {
    val app = LocalContext.current.applicationContext
    val work = LocalWelcomeAvatar.current?.preparation ?: return
    LaunchedEffect(app, work) {
        withFrameNanos { }
        launch {
            work.optional {
                withContext(Dispatchers.IO) {
                    app.imageLoader
                    for (weight in listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)) {
                        MeloSfTypefaceCache.obtain(app, weight.weight)
                    }
                    MeloSfTypefaceCache.obtain(app, FontWeight.Normal.weight, subsetOnly = true)
                }
            }
            work.ui = true
        }
        launch {
            work.optional {
                withContext(Dispatchers.IO) {
                    ArtistPresentationCache.initialize(app)
                    ArtistPresentationCache.preload()
                }
            }
            work.optional {
                val active = withContext(Dispatchers.IO) { MusicProviderSelectionStore.selectedSourceId(app) }
                if (active.builtIn == MusicSource.Local) withContext(Dispatchers.IO) {
                    val local = LocalMusicRepository(app)
                    local.tracks()
                    local.playlists()
                }
                val history = if (com.lladlam.melox.ui.settings.MeloXSettingsRuntime.listeningHistoryEnabled)
                    PlaybackHistory.currentScope(app, active)?.let { scope -> PlaybackHistory.read(app, scope) }.orEmpty()
                else emptyList()
                // Use the same decoder limits as visible home covers. A speculative
                // request must never extend the welcome deadline.
                if (history.isNotEmpty()) {
                    history.asSequence().mapNotNull { it.track.artworkUrl }.distinct().take(4).forEach { url ->
                        app.imageLoader.enqueue(ImageRequest.Builder(app).data(url).size(512).build())
                    }
                }
            }
            work.library = true
        }
    }
}

@Composable
internal fun PreparePlaybackForLaunch(state: MeloXPlaybackUiState) {
    val launch = LocalWelcomeAvatar.current ?: return
    if (!launch.visible) return
    val app = LocalContext.current.applicationContext
    val work = launch.preparation
    LaunchedEffect(work, state.serviceConnected, state.mediaId, state.artworkUrl, state.nextArtworkUrl) {
        work.playback = false
        if (!state.serviceConnected) return@LaunchedEffect
        val covers = listOfNotNull(state.artworkUrl, state.nextArtworkUrl).filter { it.isNotBlank() }.distinct()
        coroutineScope {
            covers.forEachIndexed { i, url -> launch { work.cover(app, url, if (i == 0) 640 else 320) } }
        }
        work.playback = true
    }
}

internal enum class HomeLaunchState { Waiting, Ready, Unavailable }

internal class LaunchCover(val url: String) {
    var loaded by mutableStateOf<Boolean?>(null)
}

internal val LocalHomeLaunch = compositionLocalOf<LaunchPreparation?> { null }

// Wait for the lazy lists to measure and register their actual image requests. Disposing a
// loading layout (e.g. switching to Sonify) must never count as a successful empty home.
@Composable
internal fun PrepareHomeForLaunch(
    ready: Boolean, unavailable: Boolean = false, blocks: List<HomeBlock>? = null,
) {
    val work = LocalHomeLaunch.current ?: return
    val app = LocalContext.current.applicationContext
    DisposableEffect(work, ready, unavailable, blocks) {
        work.home = HomeLaunchState.Waiting
        onDispose { work.home = HomeLaunchState.Waiting }
    }
    LaunchedEffect(work, ready, unavailable, blocks) {
        if (!ready) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        work.home = if (unavailable) HomeLaunchState.Unavailable else HomeLaunchState.Ready
        if (blocks.isNullOrEmpty() || unavailable) return@LaunchedEffect

        // The next few offscreen covers are best-effort. Never compete with the first
        // screen or let a speculative download affect its readiness.
        snapshotFlow { work.covers.none { it.loaded == null } }.first { it }
        val visible = work.covers.mapTo(mutableSetOf()) { it.url }
        val upcoming = blocks.asSequence().flatMap { block ->
            when (block) {
                is HomeBlock.Collections -> block.values.asSequence().mapNotNull { it.artworkUrl }
                is HomeBlock.Tracks -> block.values.asSequence().mapNotNull { it.artworkUrl }
                is HomeBlock.Podcasts -> block.values.asSequence().mapNotNull { it.artworkUrl }
                HomeBlock.QuickActions -> emptySequence()
            }
        }.filter { it.isNotBlank() && it !in visible }.distinct().take(10)
        // Coil owns these bounded requests after the welcome composition leaves.
        for (url in upcoming) {
            ensureActive()
            app.imageLoader.enqueue(ImageRequest.Builder(app).data(url).size(512).build())
        }
    }
}

// Track each mounted painter, not just its URL. Two cards can use different dimensions and
// shared-element cache keys. Late completions for disposed cards only touch their old slot.
@Composable
internal fun HomeArtwork(
    model: Any?, contentDescription: String?, modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    fallback: androidx.compose.ui.graphics.painter.Painter? = null,
) {
    val work = LocalHomeLaunch.current
    val data = if (model is ImageRequest) model.data else model
    val cover = if (work != null && data is String && data.isNotBlank()) {
        val slot = remember(work, data) { LaunchCover(data) }
        DisposableEffect(work, slot) {
            work.covers.add(slot)
            onDispose { work.covers.remove(slot) }
        }
        slot
    } else null
    AsyncImage(
        model = model, contentDescription = contentDescription, modifier = modifier, contentScale = contentScale,
        fallback = fallback,
        error = fallback,
        onLoading = { cover?.loaded = null },
        onSuccess = { cover?.loaded = true },
        onError = { cover?.loaded = false },
    )
}

internal suspend fun warmAlbumShelf(app: Context, owner: Long) {
    val cache = com.lladlam.melox.core.library.NeteaseLibraryCache(app)
    val saved = cache.shelf(owner).orEmpty()
    val songs = cache.loadSnapshot(owner)
    val covers = withContext(Dispatchers.Default) {
        com.lladlam.melox.ui.library.shelfAlbums(MusicSource.Netease, saved,
            songs?.recentSongs.orEmpty().take(24) + songs?.likedSongs.orEmpty().take(32))
            .mapNotNull { it.artworkUrl }.distinct().take(5)
    }
    val explore = cache.loadExplore("推荐歌单").orEmpty()
    val urls = covers + songs?.playlists.orEmpty().take(3).mapNotNull { it.coverUrl } +
        explore.take(4).mapNotNull { it.coverUrl }
    for (url in urls.distinct()) app.imageLoader.enqueue(ImageRequest.Builder(app).data(url).size(512).build())
}
