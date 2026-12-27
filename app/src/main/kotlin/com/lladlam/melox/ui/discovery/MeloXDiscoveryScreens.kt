package com.lladlam.melox.ui.discovery

import com.lladlam.melox.ui.onUiFailure

import com.lladlam.melox.ui.MeloXContainerMorphRegistry
import com.lladlam.melox.ui.MeloXSongOriginContainer
import com.lladlam.melox.ui.animation.MeloXContainerContentEnter
import com.lladlam.melox.ui.animation.MeloXContainerContentExit
import com.lladlam.melox.ui.meloXCardEnterTransition
import com.lladlam.melox.ui.meloXCardExitTransition
import com.lladlam.melox.ui.meloXContainerTransform
import com.lladlam.melox.ui.meloXCardPressScale
import com.lladlam.melox.ui.meloXSharedArtworkRequest
import com.lladlam.melox.ui.player.songPlayerClick
import com.lladlam.melox.ui.rememberMeloXContainerOverlayClip
import com.lladlam.melox.ui.state.rememberRetainedPageState
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import com.lladlam.melox.ui.LocalMeloXMorphSourceViewportTop
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue

import com.lladlam.melox.ui.layout.LocalMeloXListDetail
import com.lladlam.melox.ui.layout.rememberMeloXDetailSelection
import com.lladlam.melox.core.music.provider.loadAllMusicPages

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import com.lladlam.melox.ui.account.AvatarMembership
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.zIndex
import org.json.JSONObject
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.account.NeteaseAccountProfile
import com.lladlam.melox.R
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.account.rememberNeteaseSessionStore
import com.lladlam.melox.core.dailyhistory.DailyHistoryStore
import com.lladlam.melox.core.dailyhistory.MeloXDailyClock
import com.lladlam.melox.core.dailyhistory.accountKeyOf
import com.lladlam.melox.core.library.NeteaseHomeContent
import com.lladlam.melox.core.library.NeteaseLibraryCache
import com.lladlam.melox.core.library.NeteaseLibraryClient
import com.lladlam.melox.core.library.NeteasePlaylistSummary
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.music.model.MusicAccountSummary
import com.lladlam.melox.core.music.model.MusicAlbumSummary
import com.lladlam.melox.core.music.model.MusicArtistSummary
import com.lladlam.melox.core.music.model.MusicHomeFeed
import com.lladlam.melox.core.music.model.MusicPlaylistSummary
import com.lladlam.melox.core.music.model.MusicRankingSummary
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.provider.HomeFeedCapability
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.music.provider.MeloXLegacyUiBridge
import com.lladlam.melox.core.music.provider.LibraryCollectionCapability
import com.lladlam.melox.core.music.provider.MusicProvider
import com.lladlam.melox.core.music.provider.PlaylistCapability
import com.lladlam.melox.core.music.provider.PlaylistWriteCapability
import com.lladlam.melox.core.music.provider.RankingCapability
import com.lladlam.melox.core.music.provider.AlbumCapability
import com.lladlam.melox.core.music.provider.ArtistCapability
import com.lladlam.melox.core.music.provider.loadAllAlbumTracks
import com.lladlam.melox.core.music.provider.loadAllArtistTracks
import com.lladlam.melox.core.music.provider.UserLibraryCapability
import com.lladlam.melox.core.recommendation.LocalRecommendationStore
import com.lladlam.melox.playback.PlaybackCommands
import com.lladlam.melox.playback.ProviderPlaybackCommands
import com.lladlam.melox.ui.animation.MeloXPageBoundsTransform
import com.lladlam.melox.ui.animation.MeloXPageSpec
import com.lladlam.melox.ui.MeloXInterruptiblePage
import com.lladlam.melox.ui.meloXMorphOrigin
import com.lladlam.melox.ui.account.MeloXAccountActivity
import com.lladlam.melox.ui.collection.MeloXCollectionDetailActivity
import com.lladlam.melox.ui.glass.MeloXActionIcon
import com.lladlam.melox.ui.glass.MeloXGlassCard
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.glass.MeloXGlassButtonStyle
import com.lladlam.melox.ui.glass.MeloXShapes
import com.lladlam.melox.ui.glass.MeloXSystemColors
import com.lladlam.melox.ui.glass.MeloXTypography
import com.lladlam.melox.ui.glass.meloXContentSurface
import com.lladlam.melox.ui.glass.meloXGlassSurface
import com.lladlam.melox.ui.glass.MeloXIosTopBar
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.MeloXSymbolVariant
import com.lladlam.melox.ui.podcast.MeloXPodcastScreen
import com.lladlam.melox.ui.library.MeloXUnifiedPlaylistDetailScreen
import com.lladlam.melox.ui.library.MeloXDetailPaletteProvider
import com.lladlam.melox.ui.library.MeloXUnifiedSongListDetailScreen
import com.lladlam.melox.ui.settings.MeloXPageAppearance
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.sonify.SonifyHomeCollection
import com.lladlam.melox.ui.sonify.SonifyHomePage
import com.lladlam.melox.ui.sonify.SonifyHomePodcast
import com.lladlam.melox.ui.sonify.SonifyHomeRecommendationStore
import com.lladlam.melox.core.provider.lxuser.LxUserSourceStore
import com.lladlam.melox.ui.search.rememberCatalogs
import com.lladlam.melox.ui.search.selectedCatalog
import com.lladlam.melox.ui.search.lxRuntime
import com.lladlam.melox.ui.search.parseLxResults
import com.lladlam.melox.ui.search.LxCatalog
import com.lladlam.melox.ui.sonify.SonifyHomeSection
import com.lladlam.melox.ui.sonify.toMusicTrack
import com.lladlam.melox.ui.sonify.toSearchSong
import com.lladlam.melox.ui.library.*
import com.lladlam.melox.core.provider.local.LocalLibraryRevision
import com.lladlam.melox.core.provider.local.LocalProvider
import com.lladlam.melox.ui.meloXEdgeOverscrollHaptic
import com.lladlam.melox.ui.meloXPageRecede
import com.lladlam.melox.ui.layout.rememberMeloXStableStatusBarHeight
import com.lladlam.melox.ui.layout.rememberMeloXWindowInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Accent = Color(0xFFFF3147)
private val Categories = listOf("推荐歌单", "排行榜", "精品歌单", "播客", "全部", "华语", "欧美", "流行", "摇滚", "民谣", "电子", "轻音乐", "影视原声", "ACG")

// 发现页可折叠头部：上滑时大标题缩小、整体压缩，标签行随头部高度收缩自然上移吸顶。
// 防透出：背景恒为页面底色（不透明），内容滚动进入头部区域时始终被盖住，绝不透出。
// 防抽搐：① 折叠进度直接由网格自身 firstVisibleItemScrollOffset 驱动（与 MeloXPinnedListPage
//        同款，不依赖嵌套滚动连接，杜绝头部与内容错位），越过首屏后强制保持折叠、不回弹；
//        ② 标题字号固定、仅用 graphicsLayer 缩放（绘制期，不触发文字重排版）。
private val ExploreHeaderTopInsetExpanded = 18.dp
private val ExploreHeaderTopInsetCollapsed = 10.dp
private val ExploreTitleBlockExpanded = 62.dp
private val ExploreTitleBlockCollapsed = 38.dp
private val ExploreTitleGapExpanded = 16.dp
private val ExploreTitleGapCollapsed = 8.dp
private val ExploreTabsBlock = 66.dp // 38 按钮 + 上下各 14 的 LazyRow 内边距
private val EXPLORE_HEADER_EXPANDED =
    ExploreHeaderTopInsetExpanded + ExploreTitleBlockExpanded + ExploreTitleGapExpanded + ExploreTabsBlock
private val EXPLORE_HEADER_COLLAPSED =
    ExploreHeaderTopInsetCollapsed + ExploreTitleBlockCollapsed + ExploreTitleGapCollapsed + ExploreTabsBlock
// 折叠行程（滚动距离）：越大折叠越「绵」，与标题/标签的视觉缩放解耦。
private val EXPLORE_COLLAPSE_SCROLL = 120.dp

// 首页/发现页覆盖层过渡的收尾余量：动画时长之外再留一点，等 sharedElement 的
// overlay 层真正收干净，再解锁并放开卡片。给少了会在切换瞬间看到 overlay 残影。

internal sealed interface DiscoveryTrack {
    val key: String
    val title: String
    val artist: String
    val artworkUrl: String?

    data class Netease(val song: SearchSong) : DiscoveryTrack {
        override val key: String = "netease:${song.id}"
        override val title: String = song.name
        override val artist: String = song.artists
        override val artworkUrl: String? = song.artworkUrl
    }

    data class Provider(val track: MusicTrack) : DiscoveryTrack {
        override val key: String = "${track.id.sourceId.value}:${track.id.value}"
        override val title: String = track.title
        override val artist: String = track.artistText
        override val artworkUrl: String? = track.artworkUrl
    }
}

internal sealed interface DiscoveryCollection {
    val key: String
    val title: String
    val artworkUrl: String?
    val creatorName: String
    val playCount: Long
    val description: String?

    data class Netease(val playlist: NeteasePlaylistSummary) : DiscoveryCollection {
        override val key: String = "netease-playlist:${playlist.id}"
        override val title: String = playlist.name
        override val artworkUrl: String? = playlist.coverUrl
        override val creatorName: String = playlist.creatorName
        override val playCount: Long = playlist.playCount
        override val description: String? = playlist.description
    }

    data class ProviderPlaylist(val playlist: MusicPlaylistSummary) : DiscoveryCollection {
        override val key: String = "${playlist.id.sourceId.value}-playlist:${playlist.id.value}"
        override val title: String = playlist.title
        override val artworkUrl: String? = playlist.artworkUrl
        override val creatorName: String = playlist.creatorName.orEmpty()
        override val playCount: Long = playlist.playCount ?: 0L
        override val description: String? = playlist.description
    }

    data class ProviderRanking(val ranking: MusicRankingSummary) : DiscoveryCollection {
        override val key: String = "${ranking.id.sourceId.value}-ranking:${ranking.id.value}"
        override val title: String = ranking.title
        override val artworkUrl: String? = ranking.artworkUrl
        override val creatorName: String = ranking.id.sourceId.displayName
        override val playCount: Long = 0L
        override val description: String? = ranking.subtitle
    }

    /**
     * 专辑卡片（本地资料库用）。
     *
     * `playCount = 0`：卡片只在 `playCount > 0` 时才渲染「N 次播放」那行，
     * 所以专辑/艺人卡片不会出现「0 次播放」。
     */
    data class ProviderAlbum(val album: MusicAlbumSummary) : DiscoveryCollection {
        override val key: String = "${album.id.sourceId.value}-album:${album.id.value}"
        override val title: String = album.title
        override val artworkUrl: String? = album.artworkUrl
        override val creatorName: String = album.artists.joinToString(" / ") { it.name }
        override val playCount: Long = 0L
        override val description: String? = null
    }

    data class ProviderArtist(val artist: MusicArtistSummary) : DiscoveryCollection {
        override val key: String = "${artist.id.sourceId.value}-artist:${artist.id.value}"
        override val title: String = artist.name
        override val artworkUrl: String? = artist.artworkUrl
        override val creatorName: String = artist.description.orEmpty()
        override val playCount: Long = 0L
        override val description: String? = null
    }
}


/** Serializes only NetEase cards; provider collections are not persisted. */
private fun encodeDiscoveryCollection(collection: DiscoveryCollection?): String? =
    (collection as? DiscoveryCollection.Netease)?.playlist?.let { playlist ->
        JSONObject()
            .put("id", playlist.id)
            .put("name", playlist.name)
            .put("cover", playlist.coverUrl.orEmpty())
            .put("count", playlist.trackCount)
            .put("creator", playlist.creatorName)
            .put("playCount", playlist.playCount)
            .put("description", playlist.description.orEmpty())
            .toString()
    }

private fun decodeDiscoveryCollection(raw: String?): DiscoveryCollection? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        val value = JSONObject(raw)
        DiscoveryCollection.Netease(
            NeteasePlaylistSummary(
                id = value.getLong("id"),
                name = value.optString("name", "歌单"),
                coverUrl = value.optString("cover").takeIf(String::isNotBlank),
                trackCount = value.optInt("count"),
                creatorName = value.optString("creator"),
                playCount = value.optLong("playCount"),
                description = value.optString("description").takeIf(String::isNotBlank),
            ),
        )
    }.getOrNull()
}

/** Restores a NetEase playlist card after activity/process recreation. */
private val DiscoveryCollectionSaver: Saver<DiscoveryCollection?, String> = Saver(
    save = { encodeDiscoveryCollection(it) },
    restore = { decodeDiscoveryCollection(it) },
)

private const val LastCollectionKey = "home_last_collection"
private const val LastCollectionAtKey = "home_last_collection_at"
private const val LastCollectionTtlMs = 30L * 60L * 1000L

private fun rememberLastCollection(context: android.content.Context, collection: DiscoveryCollection?) {
    val prefs = context.applicationContext.getSharedPreferences("melox_app_settings", android.content.Context.MODE_PRIVATE)
    val encoded = encodeDiscoveryCollection(collection)
    if (encoded == null) {
        prefs.edit().remove(LastCollectionKey).remove(LastCollectionAtKey).apply()
    } else {
        prefs.edit()
            .putString(LastCollectionKey, encoded)
            .putLong(LastCollectionAtKey, System.currentTimeMillis())
            .apply()
    }
}

private fun restoreLastCollection(context: android.content.Context): DiscoveryCollection? {
    val prefs = context.applicationContext.getSharedPreferences("melox_app_settings", android.content.Context.MODE_PRIVATE)
    val savedAt = prefs.getLong(LastCollectionAtKey, 0L)
    if (savedAt <= 0L || System.currentTimeMillis() - savedAt > LastCollectionTtlMs) {
        prefs.edit().remove(LastCollectionKey).remove(LastCollectionAtKey).apply()
        return null
    }
    return decodeDiscoveryCollection(prefs.getString(LastCollectionKey, null))
}

internal data class HomeAccountUi(
    val name: String,
    val avatarUrl: String?,
    val subtitle: String,
    val accountId: String,
    val membership: String? = null,
)

internal sealed interface HomeBlock {
    data object QuickActions : HomeBlock
    data class Collections(
        val title: String,
        val trailing: String,
        val values: List<DiscoveryCollection>,
    ) : HomeBlock
    data class Tracks(
        val title: String,
        val trailing: String,
        val values: List<DiscoveryTrack>,
    ) : HomeBlock
    data class Podcasts(val values: List<com.lladlam.melox.core.library.NeteaseHomePodcast>) : HomeBlock
}

private data class ScriptHome(val id: String, val label: String, val catalog: LxCatalog)
private val LocalScriptHome = androidx.compose.runtime.compositionLocalOf<ScriptHome?> { null }

@Composable
fun MeloXHomeScreen(
    source: MusicSource = MusicSource.Netease,
    scriptId: String? = null,
    onOpenTool: (String) -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    val script = if (scriptId != null) {
        val options = rememberCatalogs(scriptId, 0)
        val catalog = selectedCatalog(scriptId, options)
        if (catalog == null) {
            PrepareHomeForLaunch(ready = options != null, unavailable = true)
            EmptyOrLoading(options == null, "音源没有兼容曲库，请在音乐服务中切换")
            return
        }
        val label = remember(scriptId) {
            LxUserSourceStore.list(context).firstOrNull { it.id == scriptId }?.metadata?.name ?: scriptId
        }
        ScriptHome(scriptId, label, catalog)
    } else null
    val platform = script?.catalog?.source ?: source
    androidx.compose.runtime.key(scriptId, platform) {
        androidx.compose.runtime.CompositionLocalProvider(LocalScriptHome provides script) {
            if (platform == MusicSource.Netease) {
                NeteaseHomeDataScreen(onOpenTool, onOpenSettings)
            } else {
                ProviderHomeDataScreen(platform, onOpenTool, onOpenSettings)
            }
        }
    }
}

@Composable
private fun NeteaseHomeDataScreen(
    onOpenTool: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val onDetailSelected = rememberMeloXDetailSelection()
    val hostContext = LocalContext.current
    val context = LocalContext.current.applicationContext
    val cache = remember(context) { NeteaseLibraryCache(context) }
    val client by remember(context) {
        lazy { NeteaseLibraryClient({ NeteaseSessionStore.readCookie(context) }) }
    }
    val scope = rememberCoroutineScope()
    val session = rememberNeteaseSessionStore()
    var content by rememberRetainedPageState(session.cookie, MeloXSettingsRuntime.musicArea, MeloXSettingsRuntime.podcastsEnabled) { mutableStateOf<NeteaseHomeContent?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedCollection by rememberSaveable(stateSaver = DiscoveryCollectionSaver) { mutableStateOf(restoreLastCollection(context)) }
    // 内容与可见性分开持有：返回时只把 selectedCollection 置空（让列表卡片重新进入过渡），
    // overlayCollection 保留，退出过渡期间详情仍被组合 → 封面才能一镜到底地 morph 回卡片。
    var overlayCollection by remember { mutableStateOf(selectedCollection) }
    // Activity/process recreation restores selectedCollection; the transient
    // overlay content must be repopulated or the detail would render nothing.
    LaunchedEffect(selectedCollection) {
        if (selectedCollection != null && overlayCollection == null) {
            overlayCollection = selectedCollection
        }
        rememberLastCollection(context, selectedCollection)
    }
    var songList by rememberSaveable(stateSaver = HomeSongListSaver) { mutableStateOf<HomeSongList?>(null) }
    // 「每日推荐 / 热歌榜 / 私人雷达」歌单页的内容持有物。与 selectedCollection 同理：
    // 可见性看 songList（返回时置空，让底下首页复位），内容另存 overlaySongList、返回时不清。
    // 两边共用一个 state 的话，返回瞬间 content lambda 取到的是 null，AnimatedVisibility
    // 的退场过渡在演一个空壳 ⇒ 观感就是「没有返回动画」。
    var overlaySongList by remember { mutableStateOf(songList) }
    var quickOrigin by remember { mutableStateOf<String?>(null) }
    var quickRequest by remember { mutableStateOf(0) }
    LaunchedEffect(songList) {
        if (songList != null && overlaySongList == null) overlaySongList = songList
    }
    var activeAction by remember { mutableStateOf<String?>(null) }
    val closeQuickList = {
        quickRequest++
        activeAction = null
        songList = null
    }
    // Reopening a loaded quick action (daily/ranked/radar) must not depend on a
    // second upstream request: the first request may be rate-limited by NetEase.
    var quickActionCache by rememberRetainedPageState(session.cookie) { mutableStateOf<Map<String, List<SearchSong>>>(emptyMap()) }
    var localRecommendations by rememberRetainedPageState { mutableStateOf(emptyList<com.lladlam.melox.core.recommendation.LocalRecommendationItem>()) }
    var localCandidates by rememberRetainedPageState { mutableStateOf(emptyList<MusicTrack>()) }
    val area = MeloXSettingsRuntime.musicArea
    val podcasts = MeloXSettingsRuntime.podcastsEnabled
    val cookie = session.cookie
    val homeCacheKey = remember(cookie, area, podcasts) { ServicePreparation.cloudKey(cookie, area, podcasts) }

    // A request running during recreation was cancelled; the restored skeleton
    // must not stay "loaded but empty" forever.
    var restoredSongListRetry by remember { mutableStateOf(false) }
    LaunchedEffect(songList) {
        val list = songList ?: return@LaunchedEffect
        if (restoredSongListRetry || list.loading || list.error != null || list.songs.isNotEmpty()) return@LaunchedEffect
        restoredSongListRetry = true
        val action = list.title
        if (action !in HomeSongListActions) return@LaunchedEffect
        val restoreRequest = ++quickRequest
        songList = list.copy(loading = true)
        overlaySongList = songList
        scope.launch {
            val songs = runCatching {
                when (action) {
                    "每日推荐" -> client.dailyRecommendedSongs()
                    "热歌榜" -> client.hotSongs()
                    "熟悉漫游", "探索漫游" -> client.personalFm(explore = action == "探索漫游")
                    "相似歌曲" -> similarForCurrentSong(client)
                    "私人雷达" -> {
                        val uid = session.profile?.userId ?: throw IllegalStateException("请先登录网易云音乐")
                        val radar = client.snapshot(uid).playlists.firstOrNull { it.name.contains("雷达") }
                            ?: throw IllegalStateException("当前账号没有可用的私人雷达")
                        client.playlistDetail(radar.id).songs
                    }
                    else -> emptyList()
                }
            }.getOrElse { emptyList() }
            if (restoreRequest != quickRequest) return@launch
            val current = songList ?: return@launch
            val updated = if (songs.isEmpty()) {
                current.copy(loading = false, error = "暂时无法恢复歌单，请返回后重试")
            } else {
                current.copy(loading = false, songs = songs, subtitle = "网易云音乐 · ${songs.size} 首歌曲")
            }
            songList = updated
            overlaySongList = updated
            if (songs.isNotEmpty()) quickActionCache = quickActionCache + (action to songs)
        }
    }

    var silentRefresh by remember(homeCacheKey) { mutableStateOf(false) }
    var refreshJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun refresh(forceServer: Boolean = false) {
        if (refreshing) return
        refreshing = true
        silentRefresh = !forceServer && content != null
        refreshJob = scope.launch {
            try {
                runCatching {
                    ServicePreparation.cloud(context, cookie, area, podcasts, forceServer)
                }.onSuccess {
                    currentCoroutineContext().ensureActive()
                    if (session.cookie == cookie && area == MeloXSettingsRuntime.musicArea &&
                        podcasts == MeloXSettingsRuntime.podcastsEnabled) {
                        content = it
                        error = null
                    }
                }.onUiFailure { error = it.message ?: "首页加载失败" }
            } finally {
                refreshing = false
            }
        }
    }

    LaunchedEffect(homeCacheKey) {
        refreshJob?.cancel()
        refreshJob?.join()
        refreshing = false
        error = null
        launch {
            val localData = withContext(Dispatchers.IO) {
                LocalRecommendationStore.readRecommendations(context) to
                    LocalRecommendationStore.readCandidateTracks(context)
            }
            localRecommendations = localData.first
            localCandidates = localData.second
        }
        if (content == null) {
            val cached = cache.loadHomeContent(homeCacheKey)
            if (cached != null && content == null && !refreshing) {
                content = cached
            }
        }
        if (session.isLoggedIn) launch { session.refreshProfile() }
        if (content == null || NeteaseLibraryCache.beginHomeColdStartRefresh(homeCacheKey, cache.cacheDir)) refresh(false)
    }

    val scriptHome = LocalScriptHome.current
    val blocks = content?.let { value ->
        buildList<HomeBlock> {
            if (scriptHome == null && localRecommendations.isNotEmpty()) {
                val orderedCandidates = localRecommendations.mapNotNull { recommendation ->
                    localCandidates.firstOrNull { candidate ->
                        candidate.title == recommendation.title && candidate.artistText == recommendation.artist
                    }?.let { DiscoveryTrack.Provider(it) }
                }
                if (orderedCandidates.isNotEmpty()) add(HomeBlock.Tracks(stringResource(R.string.home_for_you_melox), stringResource(R.string.home_local_algorithm), orderedCandidates))
            }
            MeloXSettingsRuntime.homeSectionOrder.forEach { section ->
                when (section) {
                    "QuickActions" -> if (MeloXSettingsRuntime.homeQuickActionsEnabled) add(HomeBlock.QuickActions)
                    "Playlists" -> if (MeloXSettingsRuntime.homePlaylistsEnabled && value.playlists.isNotEmpty()) {
                        add(HomeBlock.Collections("每日推荐", stringResource(R.string.home_pull_to_refresh), value.playlists.map { DiscoveryCollection.Netease(it) }))
                    }
                    "NewSongs" -> if ((scriptHome != null || MeloXSettingsRuntime.homeNewSongsEnabled) && value.newSongs.isNotEmpty()) {
                        add(HomeBlock.Tracks(stringResource(R.string.home_for_you), stringResource(R.string.home_new_songs), value.newSongs.map { DiscoveryTrack.Netease(it) }))
                    }
                }
            }
            if (value.recentlyTrending.isNotEmpty()) add(HomeBlock.Tracks(stringResource(R.string.home_recent_trending), stringResource(R.string.home_from_netease_home), value.recentlyTrending.map { DiscoveryTrack.Netease(it) }))
            if (value.tailoredSongs.isNotEmpty()) add(HomeBlock.Tracks(stringResource(R.string.home_based_on_taste), stringResource(R.string.home_personalized), value.tailoredSongs.map { DiscoveryTrack.Netease(it) }))
            if (value.chartPlaylists.isNotEmpty()) add(HomeBlock.Collections("排行榜", stringResource(R.string.home_netease_charts), value.chartPlaylists.map { DiscoveryCollection.Netease(it) }))
            if (value.radarPlaylists.isNotEmpty()) add(HomeBlock.Collections("私人雷达", stringResource(R.string.home_your_radar), value.radarPlaylists.map { DiscoveryCollection.Netease(it) }))
            if (value.personalPlaylists.isNotEmpty()) add(HomeBlock.Collections(stringResource(R.string.home_my_playlists), stringResource(R.string.home_kept_for_you), value.personalPlaylists.map { DiscoveryCollection.Netease(it) }))
            if (value.regionalSongs.isNotEmpty()) add(HomeBlock.Tracks("${MeloXSettingsRuntime.musicArea}最近热门", stringResource(R.string.home_area_picks), value.regionalSongs.map { DiscoveryTrack.Netease(it) }))
            if (value.roamingSongs.isNotEmpty()) add(HomeBlock.Tracks("私人漫游", stringResource(R.string.home_explore_more), value.roamingSongs.map { DiscoveryTrack.Netease(it) }))
            if (value.similarSongs.isNotEmpty()) add(HomeBlock.Tracks("相似歌曲", stringResource(R.string.home_from_now_playing), value.similarSongs.map { DiscoveryTrack.Netease(it) }))
            if (
                value.podcasts.isNotEmpty() &&
                MeloXSettingsRuntime.podcastsEnabled &&
                MeloXSettingsRuntime.podcastsHomePlacement
            ) add(HomeBlock.Podcasts(value.podcasts))
        }
    }

    val account = session.profile?.let { profile ->
        HomeAccountUi(
            accountId = profile.userId.toString(),
            name = profile.nickname.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) } ?: stringResource(R.string.home_netease_user),
            avatarUrl = profile.avatarUrl,
            membership = if (profile.vipType > 0) "网易云 VIP" else null,
            subtitle = profile.signature
                ?.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
                ?: stringResource(R.string.home_profile_subtitle),
        )
    }

    com.lladlam.melox.ui.MeloXSharedTransitionHost(Modifier.fillMaxSize()) {
        val sharedScope = this
        // 覆盖层内容生命周期由 HomeOverlayPage.onExitFinished 精确回调释放，
        // 避免固定延迟与慢速弹簧或系统动画缩放产生竞态。
        // ⚠ **hero push 时旧页也左移让出 1/3**（2026-10-02）：与推入页走同一条弹簧
        //   （[meloXPagePushSpec] / [MeloXPageSpec] 同参数）⇒ 两页严格互补，
        //   观感与「无 hero 的整页推入」完全一致，区别只是多了一个封面 morph。
        //   ⚠ 旧页位移必须走 [meloXPageRecede] 的**布局期** place：共享元素 morph 的 bounds
        //     取自 lookahead 布局坐标，走 graphicsLayer 的话封面不跟随、半路与卡片脱开。
        Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalIndication provides com.lladlam.melox.ui.glass.glassFeedback()) {
        MeloXHomeLayout(
            source = MusicSource.Netease,
            account = account,
            onOpenTool = onOpenTool,
            catalogBlocks = blocks,
            refreshing = refreshing && !silentRefresh,
            error = error,
            onRefresh = { refresh(true) },
            onOpenSettings = onOpenSettings,
            activeAction = activeAction,
            onQuickAction = quickAction@ { action ->
                when (action) {
                    "听歌识曲" -> {
                        onOpenTool("Recognition")
                        return@quickAction
                    }
                    "私信" -> {
                        onOpenTool("Messages")
                        return@quickAction
                    }
                    "播客" -> {
                        onOpenTool("Podcasts")
                        return@quickAction
                    }
                    "下载" -> {
                        onOpenTool("Downloads")
                        return@quickAction
                    }
                    "云盘" -> {
                        onOpenTool("Cloud")
                        return@quickAction
                    }
                }
                activeAction = action
                val request = ++quickRequest
                // ⚠ 2026-10-17「秒进」：列表类 action（每日推荐 / 热歌榜 / 私人雷达）
                //   **先把页面骨架推上去**，网络请求在页面里跑。原先是等 `client.*`
                //   返回才推页 ⇒ 点下去没反应、要等一次网络往返才进得去（用户报障：
                //   「点击要刷新过一会儿才进去」）。与歌单卡片「点下去即响应」同口径。
                if (action in HomeSongListActions) {
                    quickOrigin = quickListOrigin(action, com.lladlam.melox.ui.MeloXMorphOriginRegistry.recentTappedKey())
                    val pending = HomeSongList(
                        title = action,
                        subtitle = "网易云音乐",
                        artworkUrl = null,
                        songs = emptyList(),
                        loading = true,
                    )
                    onDetailSelected()
                    songList = pending
                    overlaySongList = pending
                }
                scope.launch {
                    if (request != quickRequest) return@launch
                    quickActionCache[action]?.takeIf { it.isNotEmpty() && action !in DynamicQuickLists }?.let { songs ->
                        if (action in HomeSongListActions) {
                            val list = HomeSongList(
                                title = action,
                                subtitle = "网易云音乐 · ${songs.size} 首歌曲",
                                artworkUrl = songs.firstOrNull()?.artworkUrl,
                                songs = songs,
                            )
                            onDetailSelected()
                            songList = list
                            overlaySongList = list
                            // 查看即归档：命中进程内缓存同样记一次，跨零点按本次展示当天算。
                            if (action == "每日推荐") {
                                val profileUserId = session.profile?.userId
                                scope.launch(Dispatchers.IO) {
                                    val archived = DailyHistoryStore.archive(
                                        context = context,
                                        accountKey = accountKeyOf(
                                            NeteaseSessionStore.readCookie(context),
                                            profileUserId,
                                        ),
                                        dateKey = MeloXDailyClock.todayKey(),
                                        songs = songs,
                                        userId = profileUserId,
                                    )
                                    if (!archived) withContext(Dispatchers.Main) {
                                        error = "每日推荐归档失败，请检查存储空间"
                                    }
                                }
                            }
                        } else {
                            songs.firstOrNull()?.let {
                                PlaybackCommands.playQueue(context, songs, it.id, heartMode = action == "心动模式")
                            }
                        }
                        activeAction = null
                        return@launch
                    }
                    runCatching {
                        when (action) {
                            "每日推荐" -> client.dailyRecommendedSongs()
                            "热歌榜" -> client.hotSongs()
                            "私人漫游" -> client.personalFm(explore = true)
                            "熟悉漫游", "探索漫游" -> client.personalFm(explore = action == "探索漫游")
                            "私人雷达" -> {
                                val uid = session.profile?.userId ?: throw IllegalStateException("请先登录网易云音乐")
                                val snapshot = client.snapshot(uid)
                                val radar = snapshot.playlists.firstOrNull { it.name.contains("雷达") }
                                    ?: throw IllegalStateException("当前账号没有可用的私人雷达")
                                client.playlistDetail(radar.id).songs
                            }
                            "相似歌曲" -> similarForCurrentSong(client)
                            "心动模式" -> {
                                val userId = session.profile?.userId ?: throw IllegalStateException("请先登录网易云音乐")
                                val snapshot = client.snapshot(userId)
                                val seed = snapshot.likedSongs.randomOrNull() ?: throw IllegalStateException("收藏歌曲为空")
                                val playlistId = snapshot.likedPlaylistId ?: throw IllegalStateException("没有找到“我喜欢的音乐”歌单")
                                client.intelligenceModeSongs(seed.id, playlistId)
                            }
                            else -> emptyList()
                        }
                    }.onSuccess { songs ->
                        if (request != quickRequest) return@launch
                        if (songs.isNotEmpty()) quickActionCache = quickActionCache + (action to songs)
                        if (action in HomeSongListActions) {
                            // 已推入页面但结果是空的：把转圈换成提示，别停在那里。
                            val list = if (songs.isNotEmpty()) {
                                HomeSongList(
                                    title = action,
                                    subtitle = "网易云音乐 · ${songs.size} 首歌曲",
                                    artworkUrl = songs.firstOrNull()?.artworkUrl,
                                    songs = songs,
                                )
                            } else {
                                HomeSongList(
                                    title = action,
                                    subtitle = "网易云音乐",
                                    artworkUrl = null,
                                    songs = emptyList(),
                                    error = "没有可播放的推荐歌曲",
                                )
                            }
                            songList = list
                            overlaySongList = list
                            // 查看即归档：网络首拉成功同样记一次，与缓存路径共用同一日期口径。
                            if (action == "每日推荐") {
                                val profileUserId = session.profile?.userId
                                scope.launch(Dispatchers.IO) {
                                    val archived = DailyHistoryStore.archive(
                                        context = context,
                                        accountKey = accountKeyOf(
                                            NeteaseSessionStore.readCookie(context),
                                            profileUserId,
                                        ),
                                        dateKey = MeloXDailyClock.todayKey(),
                                        songs = songs,
                                        userId = profileUserId,
                                    )
                                    if (!archived) withContext(Dispatchers.Main) {
                                        error = "每日推荐归档失败，请检查存储空间"
                                    }
                                }
                            }
                        } else {
                            songs.firstOrNull()?.let {
                                PlaybackCommands.playQueue(context, songs, it.id, heartMode = action == "心动模式")
                            } ?: run { error = "没有可播放的推荐歌曲" }
                        }
                    }.onUiFailure { err ->
                        if (request != quickRequest) return@onUiFailure
                        val message = err.message ?: "$action 加载失败"
                        if (action in HomeSongListActions) {
                            // 页面已经推上去了 ⇒ 错误显示在页内，不再退回首页弹提示。
                            val failed = HomeSongList(
                                title = action,
                                subtitle = "网易云音乐",
                                artworkUrl = null,
                                songs = emptyList(),
                                error = message,
                            )
                            songList = failed
                            overlaySongList = failed
                        } else {
                            error = message
                        }
                    }
                    if (request == quickRequest) activeAction = null
                }
            },
            onCollection = {
                onDetailSelected()
                // 立即写入，不排队：退场途中再点卡时由 MeloXInterruptiblePage 的弹簧在途改向
                // （继承当前位移与速度），点下去即响应 —— 这正是「退出后能立刻点击」。
                selectedCollection = it
                overlayCollection = it
            },
            selectedCollectionKey = selectedCollection?.key,
            sharedTransitionScope = sharedScope,
        )
        }
        } // Box: 被 hero 推入页盖住的旧页（退让 1/3 屏宽）

        // 首页留在底下。歌单页只是叠上去，打开时从点击卡片一镜到底展开，返回时精确收回到原卡片。
        HomeOverlayPage(
            shown = selectedCollection != null,
            originKey = overlayCollection?.let { discoveryCollectionContainerSharedKey(it) },
            originCornerRadius = 14.dp,
            onBack = { selectedCollection = null },
            onExitFinished = { if (selectedCollection == null) overlayCollection = null },
        ) {
            overlayCollection?.let { collection ->
                DiscoveryCollectionDetail(
                    collection = collection,
                    onBack = { selectedCollection = null },
                    sharedTransitionScope = sharedScope,
                    animatedVisibilityScope = this,
                    artworkSharedKey = discoveryCollectionArtworkSharedKey(collection),
                )
            }
        }
        HomeOverlayPage(
            shown = songList != null,
            hasSharedContainer = true,
            originKey = quickOrigin ?: overlaySongList?.let { "home_quick_${it.title}" },
            originCornerRadius = if (quickOrigin == "home_feature_热歌榜") 8.dp else 14.dp,
            onBack = closeQuickList,
            onExitFinished = { if (songList == null) overlaySongList = null },
        ) {
            // 取 overlaySongList（返回时由 onExitFinished 清空）：退场过渡期间详情仍被组合。
            overlaySongList?.let { list ->
                HomeSongListDetail(list = list, onBack = closeQuickList, origin = quickOrigin)
            }
        }
    }
}

private val DynamicQuickLists = setOf("探索漫游", "熟悉漫游", "相似歌曲")
private val HomeSongListActions = setOf("每日推荐", "热歌榜", "私人雷达") + DynamicQuickLists

internal fun quickListOrigin(action: String, tapped: String?): String =
    if (action == "热歌榜" && tapped == "home_feature_热歌榜") tapped else "home_quick_$action"

private suspend fun similarForCurrentSong(client: NeteaseLibraryClient): List<SearchSong> {
    val songId = PlaybackCommands.currentSongId() ?: throw IllegalStateException("请先播放一首网易云音乐歌曲")
    return withContext(Dispatchers.IO) { client.similarSongsBlocking(songId) }
}

@Composable
private fun HomeOverlayPage(
    shown: Boolean,
    hasSharedContainer: Boolean = true,
    originKey: String? = null,
    originCornerRadius: Dp = 14.dp,
    onBack: () -> Unit,
    onExitFinished: (() -> Unit)? = null,
    // 以 receiver 暴露 AnimatedVisibilityScope，让内部详情页能把封面
    // 接到同一个 SharedTransitionLayout 里的列表卡片上（一镜到底）。
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    val progress = remember { Animatable(0f) }
    // 手势返回走完后 progress 停在 1（页面已滑出屏外）。下一次进入必须归零，
    // 否则新页面会带着满位移进来、永远停在屏幕右侧外面。
    LaunchedEffect(shown) { if (shown) progress.snapTo(0f) }
    // 详情叠在首页上。普通返回和预见式返回都先关掉它，
    // 滑开时露出底下的首页，而不是灰色底或「再按一次退出」。
    // ⚠ 普通返回键交给 MeloXInterruptiblePage 接管（onBack）：它在「退出途中」也保持启用并
    //   吞掉事件，避免连点穿透把页面连锁关掉。手势路径仍走下面的 PredictiveBackHandler。
    PredictiveBackHandler(enabled = shown) {
        try {
            it.collect { event -> progress.snapTo(event.progress) }
            onBack()
            progress.animateTo(1f, tween(160))
        } catch (_: CancellationException) {
            progress.animateTo(0f, tween(160))
        }
    }
    MeloXInterruptiblePage(
        visible = shown,
        retreatProgress = { progress.value },
        hasSharedContainer = hasSharedContainer,
        originKey = originKey,
        originCornerRadius = originCornerRadius,
        onBack = onBack,
        onExitFinished = onExitFinished,
        modifier = Modifier.fillMaxSize().zIndex(if (shown) 1f else 0f),
    ) {
        content()
    }
}

private data class HomeSongList(
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val songs: List<SearchSong>,
    // 加载和失败状态由统一详情页的歌曲区域渲染。
    val loading: Boolean = false,
    val error: String? = null,
)

private fun encodeHomeSongList(list: HomeSongList?): String? {
    if (list == null) return null
    return runCatching {
        JSONObject()
            .put("title", list.title)
            .put("subtitle", list.subtitle)
            .put("artworkUrl", list.artworkUrl.orEmpty())
            .put("loading", list.loading)
            .put("error", list.error.orEmpty())
            .put("songs", org.json.JSONArray().apply {
                list.songs.forEach { song ->
                    put(JSONObject()
                        .put("id", song.id)
                        .put("name", song.name)
                        .put("artists", song.artists)
                        .put("album", song.album)
                        .put("albumId", song.albumId ?: -1L)
                        .put("artistId", song.artistId ?: -1L)
                        .put("artworkUrl", song.artworkUrl.orEmpty())
                        .put("durationMs", song.durationMs))
                }
            })
            .toString()
    }.getOrNull()
}

private fun decodeHomeSongList(raw: String?): HomeSongList? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        val value = JSONObject(raw)
        val songs = value.optJSONArray("songs") ?: org.json.JSONArray()
        HomeSongList(
            title = value.optString("title"),
            subtitle = value.optString("subtitle"),
            artworkUrl = value.optString("artworkUrl").takeIf(String::isNotBlank),
            // A coroutine from a saved screen no longer exists after recreation.
            // The empty-list restore effect will start a fresh request.
            loading = false,
            error = value.optString("error").takeIf(String::isNotBlank),
            songs = buildList {
                for (index in 0 until songs.length()) {
                    val song = songs.optJSONObject(index) ?: continue
                    add(SearchSong(
                        id = song.optLong("id"),
                        name = song.optString("name"),
                        artists = song.optString("artists"),
                        album = song.optString("album"),
                        albumId = song.optLong("albumId", -1L).takeIf { it > 0L },
                        artistId = song.optLong("artistId", -1L).takeIf { it > 0L },
                        artworkUrl = song.optString("artworkUrl").takeIf(String::isNotBlank),
                        durationMs = song.optLong("durationMs"),
                    ))
                }
            },
        )
    }.getOrNull()
}

private val HomeSongListSaver: Saver<HomeSongList?, String> = Saver(
    save = { encodeHomeSongList(it) },
    restore = { decodeHomeSongList(it) },
)

@Composable
private fun HomeSongListDetail(
    list: HomeSongList,
    onBack: () -> Unit,
    origin: String? = null,
) {
    val playlist = remember(list.title, list.subtitle, list.artworkUrl, list.songs.size) {
        NeteasePlaylistSummary(
            id = -(list.title.hashCode().toLong() and 0x7fff_ffffL) - 1L,
            name = list.title,
            coverUrl = list.artworkUrl,
            trackCount = list.songs.size,
            creatorName = list.subtitle,
        )
    }
    MeloXUnifiedSongListDetailScreen(
        playlist = playlist,
        songs = list.songs,
        onBack = onBack,
        containerSharedKey = origin ?: "home_quick_${list.title}",
        songsLoading = list.loading,
        songsError = list.error,
    )
}

internal data class LocalHomeData(
    val playlists: List<MusicPlaylistSummary> = emptyList(),
    val albums: List<MusicAlbumSummary> = emptyList(),
    val artists: List<MusicArtistSummary> = emptyList(),
)

internal suspend fun loadLocalHomeData(provider: MusicProvider): LocalHomeData =
    withContext(Dispatchers.IO) {
        val library = provider as? UserLibraryCapability
        val collections = provider as? LibraryCollectionCapability
        val playlists = runCatching { library?.userPlaylists(1, 12)?.items }.getOrNull().orEmpty()
        val albums = runCatching { collections?.savedAlbums(1, 12)?.items }.getOrNull().orEmpty()
        val artists = runCatching { collections?.followedArtists(1, 12)?.items }.getOrNull().orEmpty()
        LocalHomeData(playlists, albums, artists)
    }

@Composable
private fun ProviderHomeDataScreen(
    source: MusicSource,
    onOpenTool: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val onDetailSelected = rememberMeloXDetailSelection()
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val registry = remember(source) { MeloXMusicProviders.create(context) }
    val provider = remember(source, registry) { registry.require(source) }
    val home = provider as? HomeFeedCapability
    val scriptHome = LocalScriptHome.current
    val accountEpochs by com.lladlam.melox.core.music.provider.ProviderAccountChanges.epochs.collectAsState()
    val owner = accountEpochs[source] ?: 0L
    val qqScope = remember(source, owner, scriptHome == null) {
        if (source == MusicSource.QQMusic && scriptHome == null) MeloXMusicProviders.catalogScope(context, source) else null
    }
    val library = provider as? UserLibraryCapability
    // 本地音源：首页还有 provider 能力之外的一块数据（歌单 / 专辑 / 艺人），
    // 并且需要跟着「本地曲库扫描版本号」自动刷新，否则扫描完回到首页还是旧列表。
    val localRevision by LocalLibraryRevision.revision.collectAsState()
    val catalogRevision = if (source == MusicSource.Local) localRevision else 0L
    var localData by rememberRetainedPageState(source) { mutableStateOf(LocalHomeData()) }
    var loadedRevision by rememberRetainedPageState(source) { mutableStateOf<Long?>(null) }
    var initialLocalRead by remember(source) { mutableStateOf(source == MusicSource.Local && loadedRevision == null) }
    var silentProviderRefresh by remember(source) { mutableStateOf(false) }
    var feed by rememberRetainedPageState(source, owner) { mutableStateOf<MusicHomeFeed?>(null) }
    val rankingPreloads = rememberRankingPreloads(feed)
    var account by rememberRetainedPageState(source, owner) { mutableStateOf<MusicAccountSummary?>(null) }
    var accountRefresh by remember(source) { mutableStateOf(0) }
    LaunchedEffect(source, owner, accountRefresh) {
        if (library == null || source == MusicSource.Local) return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { library.accountSummary() } }
            .onSuccess { account = it }.onUiFailure { /* Keep the last known avatar. */ }
    }
    var refreshing by remember(source) { mutableStateOf(false) }
    var error by remember(source) { mutableStateOf<String?>(null) }
    var selectedCollection by rememberRetainedPageState(source) { mutableStateOf<DiscoveryCollection?>(null) }
    // 内容与可见性分开持有（与网易云首页同款）：返回时只把 selectedCollection 置空，
    // overlayCollection 保留到退场过渡跑完，否则退场期间 content lambda 已取到 null，
    // 那个过渡在演一个空壳 ⇒「没有返回动画」。
    var overlayCollection by remember(source) { mutableStateOf(selectedCollection) }

    var providerJob by remember(source) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun refresh(automatic: Boolean = false) {
        // ⚠ 本地源即使 provider 暂时还没有 HomeFeedCapability，也必须去读歌单 / 专辑 / 艺人，
        //   所以不能再用 `home == null` 把刷新整个挡掉（旧写法会让本地首页永远停在空态，
        //   扫描完成后也不会刷新）。非本地源保持原行为。
        if (refreshing || (home == null && source != MusicSource.Local && scriptHome == null)) return
        val requestedRevision = localRevision
        silentProviderRefresh = automatic && (feed != null || loadedRevision != null)
        if (feed != null) accountRefresh++
        refreshing = true
        providerJob = scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val prepared = ServicePreparation.catalog(context, source, !automatic)
                    val base = prepared.feed
                    val feedResult = if (scriptHome != null && base?.newSongs.isNullOrEmpty() && provider is PlaylistCapability &&
                        (base != null || source == MusicSource.Kuwo)) {
                        val seeds = runCatching {
                            val playlist = base?.recommendedPlaylists?.firstOrNull()
                                ?: library?.userPlaylists(1, 1)?.items?.firstOrNull()
                            playlist?.let { provider.playlistDetail(it, 1, 24).tracks }.orEmpty()
                        }.getOrDefault(emptyList())
                        (base ?: MusicHomeFeed()).copy(newSongs = seeds)
                    } else base
                    val localResult = prepared.local
                    feedResult to localResult
                }
            }.onSuccess { (feedResult, localResult) ->
                currentCoroutineContext().ensureActive()
                if (com.lladlam.melox.core.music.provider.ProviderAccountChanges.current(source) != owner) return@onSuccess
                if (source == MusicSource.Local && requestedRevision != LocalLibraryRevision.revision.value) return@onSuccess
                val keepFirst = (source == MusicSource.QQMusic || source == MusicSource.Bilibili) && !feed?.newSongs.isNullOrEmpty() && feedResult?.newSongs.isNullOrEmpty()
                feed = if (keepFirst) feedResult?.copy(newSongs = feed!!.newSongs) ?: feed else feedResult
                if (qqScope != null && feedResult != null && feedResult.newSongs.isNotEmpty()) {
                    launch { runCatching { NeteaseLibraryCache(context).saveQQNewSongs(qqScope, feedResult.newSongs) }.onUiFailure { } }
                }
                if (localResult != null) {
                    localData = localResult
                    loadedRevision = requestedRevision
                }
                error = null
            }.onUiFailure { error = it.message ?: "首页加载失败" }
            initialLocalRead = false
            refreshing = false
        }
    }

    // 第二个 key 只在本地源参与：非本地源固定为常量，避免版本号变化引起重复请求。
    LaunchedEffect(source, owner, catalogRevision) {
        if (source == MusicSource.Local) {
            providerJob?.cancel()
            providerJob?.join()
            refreshing = false
        }
        if (feed == null && qqScope != null) {
            val cached = NeteaseLibraryCache(context).qqNewSongs(qqScope)
            if (com.lladlam.melox.core.music.provider.ProviderAccountChanges.current(source) != owner) return@LaunchedEffect
            if (cached.isNotEmpty()) feed = MusicHomeFeed(newSongs = cached)
            refresh(automatic = true)
        } else if (source == MusicSource.Local) {
            if (loadedRevision != catalogRevision) refresh(automatic = true)
        } else if (feed == null) refresh(automatic = true)
    }


    val blocks: List<HomeBlock>? = if (source == MusicSource.Local) {
        // 本地源首页：我的歌单 → 最近添加 → 专辑 → 艺人。
        buildList<HomeBlock> {
            if (localData.playlists.isNotEmpty()) {
                add(
                    HomeBlock.Collections(
                        "我的歌单",
                        "本地",
                        localData.playlists.map { DiscoveryCollection.ProviderPlaylist(it) },
                    ),
                )
            }
            val recentSongs = feed?.newSongs.orEmpty()
            if (recentSongs.isNotEmpty()) {
                add(
                    HomeBlock.Tracks(
                        "最近添加",
                        "本地",
                        recentSongs.map { DiscoveryTrack.Provider(it) },
                    ),
                )
            }
            if (localData.albums.isNotEmpty()) {
                add(
                    HomeBlock.Collections(
                        "专辑",
                        "本地",
                        localData.albums.map { DiscoveryCollection.ProviderAlbum(it) },
                    ),
                )
            }
            if (localData.artists.isNotEmpty()) {
                add(
                    HomeBlock.Collections(
                        "艺人",
                        "本地",
                        localData.artists.map { DiscoveryCollection.ProviderArtist(it) },
                    ),
                )
            }
        }.takeIf { it.isNotEmpty() }
    } else {
        feed?.let { value ->
            buildList<HomeBlock> {
                val qqHome = source == MusicSource.QQMusic && scriptHome == null && MeloXSettingsRuntime.serviceHome
                val playlists = if (provider is PlaylistCapability && value.recommendedPlaylists.isNotEmpty() &&
                    (!qqHome || MeloXSettingsRuntime.homePlaylistsEnabled)) {
                    HomeBlock.Collections("每日推荐", source.displayName, value.recommendedPlaylists.map { DiscoveryCollection.ProviderPlaylist(it) })
                } else null
                if (!qqHome && playlists != null) add(playlists)
                if (value.newSongs.isNotEmpty() && (!qqHome || MeloXSettingsRuntime.homeNewSongsEnabled)) {
                    val bili = source == MusicSource.Bilibili
                    add(HomeBlock.Tracks(
                        if (bili) "音乐区热播" else stringResource(R.string.home_for_you),
                        if (bili) "B 站 · 按播放量排序" else stringResource(R.string.home_new_songs),
                        value.newSongs.map { DiscoveryTrack.Provider(it) },
                    ))
                }
                if (qqHome && playlists != null) add(playlists)
                if (provider is RankingCapability && value.rankings.isNotEmpty()) {
                    add(HomeBlock.Collections("排行榜", source.displayName, value.rankings.map { DiscoveryCollection.ProviderRanking(it) }))
                }
            }
        }
    }
    val accountUi = account?.let {
        HomeAccountUi(
            accountId = it.id,
            name = it.displayName,
            avatarUrl = it.avatarUrl,
            membership = it.membership,
            // Some providers serialize a missing subtitle as the literal string "null".
            // Keep that transport detail out of the UI and show a useful source label.
            subtitle = it.subtitle
                ?.takeUnless { value -> value.isBlank() || value.equals("null", ignoreCase = true) }
                ?: source.displayName,
        )
    }

    // ⚠ 2026-10-16：与 [NeteaseHomeDataScreen] 对齐。此前 provider（QQ / 酷狗…）首页**没有**
    //   顶层 [SharedTransitionLayout]，也没把作用域透传给卡片与详情 ⇒ 卡片不注册 sharedElement、
    //   详情不注册配对元素 ⇒ 打开歌单 / 排行榜时**一镜到底 morph 完全消失**
    //   （用户报障：「音乐服务选 QQ 时 morph 一镜到底动画消失」）。补齐同一套接线。
    com.lladlam.melox.ui.MeloXSharedTransitionHost(Modifier.fillMaxSize()) {
        val sharedScope = this
        // ⚠ hero push 时旧页也左移让出 1/3（与网易云首页 / 发现页同款）：与推入页走同一条弹簧
        //   （[MeloXPageSpec]），两页严格互补。旧页位移必须走 [meloXPageRecede]
        //   的**布局期** place：共享元素 morph 的 bounds 取自 lookahead 布局坐标，
        //   走 graphicsLayer 封面不跟随、半路与卡片脱开。
        Box(Modifier.fillMaxSize()) {
            MeloXHomeLayout(
                source = source,
                account = accountUi,
                onOpenTool = onOpenTool,
                catalogBlocks = blocks,
                refreshing = (refreshing && !silentProviderRefresh) || initialLocalRead,
                    // 本地源不再显示「暂未提供首页数据」这种误导文案：空库时给引导语，
                // 顺手复用现有的 error 展示位（blocks 为 null 时显示在空态里）。
                // ⚠ 上一版 `"str1" + "str2".takeIf{...}` 的 takeIf 只绑在第二段上，
                //   非空库时拼出「…扫描本机」；null」挂在列表底部（用户报障）。改成整体判断。
                error = if (source == MusicSource.Local) {
                    if (blocks.isNullOrEmpty()) {
                        error ?: "本地曲库还是空的。请先允许读取音频，再在音乐服务里扫描本机或添加音乐目录。"
                    } else {
                        error
                    }
                } else if (home == null) {
                    "${source.displayName} 暂未提供首页数据"
                } else {
                    error
                },
                onRefresh = { refresh() },
                onOpenSettings = onOpenSettings,
                activeAction = null,
                onQuickAction = { action ->
                    when (action) {
                        "听歌识曲" -> onOpenTool("Recognition")
                        "私信" -> onOpenTool("Messages")
                        "播客" -> onOpenTool("Podcasts")
                        "下载" -> onOpenTool("Downloads")
                        "云盘" -> onOpenTool("Cloud")
                    }
                },
                onCollection = {
                    onDetailSelected()

                    selectedCollection = it
                    overlayCollection = it
                },
                selectedCollectionKey = selectedCollection?.key,
                sharedTransitionScope = sharedScope,
            )
        }
        HomeOverlayPage(
            shown = selectedCollection != null,
            originKey = overlayCollection?.let { discoveryCollectionContainerSharedKey(it) },
            originCornerRadius = 14.dp,
            onBack = { selectedCollection = null },
            onExitFinished = { if (selectedCollection == null) overlayCollection = null },
        ) {
            // 取 overlayCollection（返回时不清），退场过渡期间详情仍被组合。
            overlayCollection?.let { collection ->
                DiscoveryCollectionDetail(
                    collection = collection,
                    rankingPreloads = rankingPreloads,
                    onBack = { selectedCollection = null },
                    sharedTransitionScope = sharedScope,
                    animatedVisibilityScope = this,
                    artworkSharedKey = discoveryCollectionArtworkSharedKey(collection),
                )
            }
        }
    }
}

@Composable
private fun MeloXHomeLayout(
    source: MusicSource,
    account: HomeAccountUi?,
    onOpenTool: (String) -> Unit,
    catalogBlocks: List<HomeBlock>?,
    refreshing: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    activeAction: String?,
    onQuickAction: (String) -> Unit,
    onCollection: (DiscoveryCollection) -> Unit,
    // 当前打开的 collection key。被打开的那张卡片必须「退出」，否则
    // sharedElement 没有 enter/exit 可配对，封面不会 morph（官方范式）。
    selectedCollectionKey: String? = null,
    // 由 host 顶层 SharedTransitionLayout 传入；为空时卡片不做共享元素。
    sharedTransitionScope: SharedTransitionScope? = null,
    onOpenSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    val script = LocalScriptHome.current
    val serviceHome = script == null && MeloXSettingsRuntime.serviceHome &&
        (source == MusicSource.Netease || source == MusicSource.QQMusic)
    val sonifyAppearance = !serviceHome && MeloXSettingsRuntime.pageAppearance == MeloXPageAppearance.Sonify
    val headerAccount = account.takeUnless { source == MusicSource.Local }
    SyncWelcomeProfile(source, headerAccount)
    val accountButton: @Composable () -> Unit = { HomeAccountButton(source, headerAccount, onOpenSettings) }
    var directTracks by remember(script) { mutableStateOf(emptyList<MusicTrack>()) }
    var retry by remember(script) { mutableStateOf(0) }
    var checkingScript by remember(script) { mutableStateOf(script != null) }
    LaunchedEffect(script, retry) {
        if (script == null) return@LaunchedEffect
        checkingScript = true
        try {
            val updated = withContext(Dispatchers.IO) {
                val runtime = lxRuntime(context, script.id)
                val code = script.catalog.code
                if (!runtime.declaresRecommendations(code)) return@withContext emptyList<MusicTrack>()
                val raw = runtime.callAction("recommend", mapOf("source" to code, "page" to 1, "limit" to 24))
                parseLxResults(raw.toString(), source).distinctBy { it.id }
            }
            if (updated.isNotEmpty()) directTracks = updated
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the last good response during a transient script error.
        } finally {
            checkingScript = false
        }
    }
    val refreshHome: () -> Unit = {
        if (script != null) retry++
        onRefresh()
    }
    val recommendationLabel = when {
        source == MusicSource.Bilibili && script == null -> "B 站音乐区热播"
        script == null -> "来自${source.displayName}"
        directTracks.isNotEmpty() -> "来自${script.label}"
        else -> "${script.label} · ${source.displayName}曲库"
    }
    val scriptTracks = remember(catalogBlocks, script, directTracks, checkingScript) {
        when {
            script == null -> emptyList()
            directTracks.isNotEmpty() -> directTracks
            else -> catalogBlocks.orEmpty().filterIsInstance<HomeBlock.Tracks>()
                .flatMap { it.values }.mapNotNull { it.toMusicTrack() }
                .filter { it.id.sourceId.builtIn == source }.distinctBy { it.id }
        }
    }
    val blocks = if (script == null) catalogBlocks else buildList<HomeBlock> {
        if (scriptTracks.isNotEmpty()) {
            add(HomeBlock.Tracks("为你推荐", recommendationLabel, scriptTracks.take(16).map { DiscoveryTrack.Provider(it) }))
        }
        addAll(catalogBlocks.orEmpty().filterNot { it is HomeBlock.Tracks })
    }
    val contentReady = (!checkingScript || scriptTracks.isNotEmpty()) && !(source == MusicSource.Local && refreshing && catalogBlocks.isNullOrEmpty()) && (catalogBlocks != null || directTracks.isNotEmpty() ||
        (error != null && !refreshing))
    PrepareHomeForLaunch(
        ready = contentReady,
        unavailable = error != null && source != MusicSource.Local && blocks.isNullOrEmpty() && directTracks.isEmpty(),
        blocks = blocks,
    )
    if (serviceHome) {
        ListeningSurface {
            ServiceHomePage(source, blocks, refreshing, error, refreshHome, onOpenTool, onQuickAction,
                onCollection, sharedTransitionScope, accountButton)
        }
        return
    }
    if (script != null && scriptTracks.isEmpty() && (checkingScript || blocks.isNullOrEmpty())) {
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = refreshHome, modifier = Modifier.fillMaxSize()) {
            EmptyOrLoading(checkingScript || refreshing, error ?: "此音源暂未提供推荐歌曲，下拉重试")
        }
        return
    }
    if (sonifyAppearance) {
        val homeBlocks = blocks.orEmpty()
        val localProvider = remember(context) { LocalProvider(context) }
        var localLibraryTracks by remember { mutableStateOf(emptyList<com.lladlam.melox.core.music.model.MusicTrack>()) }
        LaunchedEffect(localProvider, source) {
            if (source != MusicSource.Local) return@LaunchedEffect
            localLibraryTracks = runCatching {
                withContext(Dispatchers.IO) {
                    localProvider.aggregationTracks(page = 1, pageSize = 1000).items
                }
            }.getOrDefault(emptyList())
        }
        // Keep local-library seeds confined to the local service.
        val sourceHomeTracks = remember(homeBlocks) {
            homeBlocks.filterIsInstance<HomeBlock.Tracks>()
                .flatMap { block -> block.values.mapNotNull { it.toMusicTrack() } }
        }
        val recommendationCandidates = remember(sourceHomeTracks, localLibraryTracks) {
            (sourceHomeTracks + localLibraryTracks).distinctBy { it.id }
        }
        LaunchedEffect(source, recommendationCandidates) {
            if (script == null && blocks != null && recommendationCandidates.isNotEmpty()) {
                SonifyHomeRecommendationStore.ensure(source.name, recommendationCandidates)
            }
        }
        val recommendedTracks = if (script != null) scriptTracks.take(5) else
            SonifyHomeRecommendationStore.tracks.filter { it.id.sourceId.builtIn == source }
                .ifEmpty { recommendationCandidates.take(5) }
        val sections = buildList {
            if (recommendedTracks.isNotEmpty()) {
                val queue = recommendedTracks.map { DiscoveryTrack.Provider(it) }
                add(
                    SonifyHomeSection.Recommend(
                        title = "为你推荐",
                        subtitle = recommendationLabel,
                        tracks = recommendedTracks,
                        onPlay = { clicked, _ ->
                            queue.firstOrNull { it.track.id == clicked.id }?.let { selected ->
                                playDiscoveryQueue(context, queue, selected)
                            }
                        },
                    ),
                )
            }
            homeBlocks.forEach { block ->
                when (block) {
                    is HomeBlock.Tracks -> if (block.values.isNotEmpty() &&
                        block.values.any { track -> recommendedTracks.none { it.id == track.toMusicTrack()?.id } }) {
                        add(
                            SonifyHomeSection.Songs(
                                title = block.title,
                                songs = block.values.map { it.toSearchSong() },
                                onPlay = { index ->
                                    block.values.getOrNull(index)?.let { track ->
                                        playDiscoveryQueue(context, block.values, track)
                                    }
                                },
                            ),
                        )
                    }

                    is HomeBlock.Collections -> if (block.values.isNotEmpty()) {
                        add(
                            SonifyHomeSection.Collections(
                                title = block.title,
                                items = block.values.map { collection ->
                                    SonifyHomeCollection(
                                        key = collection.key,
                                        title = collection.title,
                                        subtitle = collection.creatorName
                                            .takeIf { it.isNotBlank() }
                                            ?: collection.description.orEmpty(),
                                        artworkUrl = collection.artworkUrl,
                                        artworkSharedKey = discoveryCollectionArtworkSharedKey(collection),
                                        containerSharedKey = discoveryCollectionContainerSharedKey(collection),
                                        onClick = { onCollection(collection) },
                                    )
                                },
                            ),
                        )
                    }

                    is HomeBlock.Podcasts -> if (block.values.isNotEmpty()) {
                        add(
                            SonifyHomeSection.Podcasts(
                                title = "播客",
                                items = block.values.map { podcast ->
                                    SonifyHomePodcast(
                                        key = "podcast-${podcast.programId ?: podcast.id}",
                                        title = podcast.name,
                                        artworkUrl = podcast.artworkUrl,
                                        onClick = {
                                            podcast.programId?.let {
                                                MeloXCollectionDetailActivity.launchPodcastProgram(context, it)
                                            } ?: MeloXCollectionDetailActivity.launchPodcast(context, podcast.id)
                                        },
                                    )
                                },
                            ),
                        )
                    }

                    HomeBlock.QuickActions -> Unit
                }
            }
        }
        ListeningSurface {
        SonifyHomePage(
            sections = sections,
            refreshing = refreshing,
            onRefresh = refreshHome,
            selectedCollectionKey = selectedCollectionKey,
            sharedTransitionScope = sharedTransitionScope,
            accountContent = accountButton,
        )
        }
        return
    }
    val exploreListState = rememberLazyListState()
    val layout = rememberShelfLayout("home-$source", exploreListState, home = true)
    // ⚠ 2026-09-29：状态栏避让从「容器 `statusBarsPadding()`」改成「滚动容器的顶部
    //   contentPadding」。原来 padding 打在 LazyColumn 的 modifier 上 ⇒ 列表视口
    //   被压到状态栏下缘(41dp)，滚动时内容在 y=41dp 处被裁掉、**永远进不了状态栏/挖孔区域**。
    //   改成 contentPadding 后：静止态首项位置不变（18+41），滚动时内容从状态栏底下穿出。
    val statusBarTop = rememberMeloXStableStatusBarHeight()
    ListeningSurface {
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = refreshHome, modifier = Modifier.fillMaxSize()) {
        if (blocks == null) {
            Column(Modifier.fillMaxSize().padding(top = 8.dp + statusBarTop)) {
                ListeningHeader(accountButton)
                if (error == null) ListeningPlaceholder() else EmptyOrLoading(refreshing, error)
            }
        } else {
            LazyColumn(
                state = exploreListState,
                // 触顶/触底橡胶回弹触感。
                modifier = Modifier
                    .fillMaxSize()
                    .meloXEdgeOverscrollHaptic(exploreListState),
                contentPadding = PaddingValues(
                    top = 8.dp + statusBarTop,
                    bottom = 146.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "home-header", contentType = "header") {
                    ListeningHeader(accountButton)
                }
                homeRails(layout, blocks, sharedTransitionScope, selectedCollectionKey, onCollection) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        HomeGreeting(Modifier.padding(horizontal = 24.dp))
                        if (source == MusicSource.QQMusic) WeatherGreeting(Modifier.padding(horizontal = 24.dp), showGreeting = false)
                        if (HomeBlock.QuickActions in blocks) HomeQuickActions(source, activeAction, onQuickAction)
                    }
                }
                if (blocks.isEmpty() && error == null) {
                    item { Text("${source.displayName} 当前没有返回可展示内容", Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onBackground.copy(alpha = .5f)) }
                }
                error?.let { message -> item { Text(message, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error, fontSize = 13.sp) } }
            }
        }
    }
}

}

@OptIn(ExperimentalSharedTransitionApi::class)
internal fun androidx.compose.foundation.lazy.LazyListScope.homeRails(
    layout: ShelfLayout,
    blocks: List<HomeBlock>,
    shared: SharedTransitionScope?,
    selected: String?,
    open: (DiscoveryCollection) -> Unit,
    recommend: Boolean = true,
    cloud: Boolean? = null,
    showTools: Boolean = recommend,
    tools: @Composable () -> Unit,
) {
    val spotlight = blocks.filterIsInstance<HomeBlock.Tracks>().firstOrNull { recommend && it.values.isNotEmpty() }
    val picks = blocks.filterIsInstance<HomeBlock.Collections>().firstOrNull {
        recommend && (it.title == "每日推荐" || cloud != null && it.title != "排行榜") && it.values.isNotEmpty()
    }
    val sections = linkedMapOf<String, HomeBlock>()
    spotlight?.let { sections["listen"] = it }
    picks?.let { sections["picks"] = it }
    for (block in blocks) {
        if (block === spotlight || block === picks) continue
        when (block) {
            is HomeBlock.Tracks -> if (block.values.isNotEmpty()) sections["songs-${block.title}"] = block
            is HomeBlock.Collections -> if (block.values.isNotEmpty()) sections["lists-${block.title}"] = block
            is HomeBlock.Podcasts -> if (block.values.isNotEmpty()) sections["podcasts"] = block
            HomeBlock.QuickActions -> Unit
        }
    }
    val defaults = sections.keys.toMutableList()
    if (showTools) defaults.add(defaults.takeWhile { it == "listen" || it == "picks" }.size, "home-tools")
    val ids = shelfOrder(defaults, layout.order)
    ids.forEach { id ->
        if (id == "home-tools") {
            item(layout.key(id)) { Box(Modifier.animateItem()) { tools() } }
            return@forEach
        }
        val block = sections.getValue(id)
        item(layout.key(id)) {
            val context = LocalContext.current
            ShelfRegion(layout, id, ids, Modifier.animateItem(placementSpec = if (layout.dragged == id || MeloXSettingsRuntime.reduceMotion) null else androidx.compose.animation.core.tween(210))) { useFlow ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (useFlow) {
                        val title = when (block) {
                            is HomeBlock.Tracks -> if (block === spotlight) "猜你想听" else block.title
                            is HomeBlock.Collections -> if (block === picks) "推荐歌单" else block.title
                            else -> "播客"
                        }
                        Text(title, Modifier.padding(horizontal = 24.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        val prefix = "home-flow-$id"
                        when (block) {
                            is HomeBlock.Tracks -> CoverFlow(remember(block.values) { block.values.map { it.toSearchSong().shelfEntry() } }, prefix) { i, _ ->
                                playDiscoveryQueue(context, block.values, block.values[i])
                            }
                            is HomeBlock.Collections -> CoverFlow(remember(block.values) {
                                block.values.map { ShelfEntry(discoveryCollectionContainerSharedKey(it), it.title, it.creatorName, it.artworkUrl) }
                            }, prefix, origin = { it.id }) { i, _ -> open(block.values[i]) }
                            is HomeBlock.Podcasts -> CoverFlow(remember(block.values) { block.values.map {
                                ShelfEntry((it.programId ?: it.id).toString(), it.name, "", it.artworkUrl)
                            } }, prefix) { i, _ ->
                                val pod = block.values[i]
                                pod.programId?.let { MeloXCollectionDetailActivity.launchPodcastProgram(context, it) }
                                    ?: MeloXCollectionDetailActivity.launchPodcast(context, pod.id)
                            }
                            HomeBlock.QuickActions -> Unit
                        }
                    } else when (block) {
                        is HomeBlock.Tracks -> when {
                            block === spotlight -> ListeningCards(block.values)
                            cloud != null -> TracksRail(block.values, block.title)
                            else -> {
                                SectionTitle(block.title, block.trailing, Modifier.padding(horizontal = 20.dp))
                                ThreeLineSongCarousel(block.values) { track -> playDiscoveryQueue(context, block.values, track) }
                            }
                        }
                        is HomeBlock.Collections -> when {
                            block === picks -> ListeningPlaylists(block.values, shared, selected, open)
                            cloud != null -> {
                                Text(if (block.title == "每日推荐") "推荐歌单" else block.title, Modifier.padding(horizontal = 18.dp),
                                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                CollectionStrip(cloud, block.values, shared, open)
                            }
                            else -> {
                                SectionTitle(block.title, block.trailing, Modifier.padding(horizontal = 20.dp))
                                CollectionRow(values = block.values, onSelect = open, selectedCollectionKey = selected, sharedTransitionScope = shared, large = false)
                            }
                        }
                        is HomeBlock.Podcasts -> {
                            Text("播客", Modifier.padding(horizontal = 20.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                itemsIndexed(block.values) { _, podcast ->
                                    Column(Modifier.width(150.dp).meloXMorphOrigin("home_podcast_${podcast.programId ?: podcast.id}", 14.dp)
                                        .clickable {
                                            podcast.programId?.let { MeloXCollectionDetailActivity.launchPodcastProgram(context, it) }
                                                ?: MeloXCollectionDetailActivity.launchPodcast(context, podcast.id)
                                        }) {
                                        HomeArtwork(podcast.artworkUrl, null, Modifier.size(150.dp).clip(RoundedCornerShape(14.dp)), ContentScale.Crop)
                                        Text(podcast.name, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        HomeBlock.QuickActions -> Unit
                    }
                }
            }
        }
    }

}

@Composable
internal fun ListeningHeader(account: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 22.dp)) {
        Text("首页", Modifier.align(Alignment.Center), fontSize = 20.sp, fontWeight = FontWeight.Medium)
        Box(Modifier.align(Alignment.CenterEnd)) { account() }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun ListeningPlaylists(values: List<DiscoveryCollection>, shared: SharedTransitionScope?,
    selected: String?, open: (DiscoveryCollection) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        val tablet = com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.tabletRail == true
        Text("推荐歌单", Modifier.padding(start = 27.dp, top = 4.dp, bottom = 12.dp),
            fontSize = if (tablet) 22.sp else 18.sp, fontWeight = if (tablet) FontWeight.Bold else FontWeight.SemiBold)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val side = minOf(if (tablet) 176.dp else 232.dp, (maxWidth - 48.dp) / 2)
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(values, key = { _, item -> item.key }) { _, tile ->
                    DiscoveryCardVisibility(tile, selected, Modifier.size(side)) {
                        val shape = RoundedCornerShape(18.dp)
                        val artKey = discoveryCollectionArtworkSharedKey(tile)
                        Box(Modifier.fillMaxSize().meloXDiscoverySharedBounds(shared, this,
                            discoveryCollectionContainerSharedKey(tile), shape, 18.dp, isSource = true)
                            .clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { open(tile) }) {
                            HomeArtwork(meloXSharedArtworkRequest(tile.artworkUrl, artKey), null,
                                Modifier.fillMaxSize(), ContentScale.Crop)
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                0f to Color.Transparent, .36f to Color.Transparent, 1f to Color.Black.copy(.8f))))
                            Text(tile.title, Modifier.align(Alignment.BottomStart).padding(14.dp), color = Color.White,
                                fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeAccountButton(source: MusicSource, account: HomeAccountUi?, onOpenSettings: () -> Unit) {
    val accountDescription = stringResource(R.string.accessibility_account)
    val launch = LocalWelcomeAvatar.current
    val profile = if (launch != null) launch.profile else account?.let { WelcomeProfile(it.name, it.avatarUrl, it.membership) }
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    Box(
        modifier = Modifier
            .size(42.dp)
            .onGloballyPositioned { coordinates ->
                val measured = coordinates.boundsInWindow()
                bounds = measured.takeIf { it.width > 0f && it.height > 0f }
                if (launch?.visible == true) launch.destination = bounds
            }
            .graphicsLayer { alpha = if (launch?.visible == true && launch.destination != null) 0f else 1f }
            .accountAvatarFlight()
            .semantics {
                contentDescription = accountDescription
                role = Role.Button
            }
            .clickable {
                launch?.settingsOrigin = bounds.takeUnless { MeloXSettingsRuntime.reduceMotion }
                onOpenSettings()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().clip(CircleShape)) { WelcomeAvatar(profile, large = false) }
        if (launch?.source == null || launch.source == source) AvatarMembership(source)
    }
}

private data class HomeQuickAction(
    val key: String,
    val title: String,
    val eyebrow: String,
    val subtitle: String,
    val symbol: MeloXSymbol,
    val colors: List<Color>,
)

@Composable
internal fun HomeQuickActions(source: MusicSource, active: String?, perform: (String) -> Unit) {
    val actions = buildList {
        if (source == MusicSource.Netease) {
            add(HomeQuickAction("每日推荐", stringResource(R.string.home_action_daily), stringResource(R.string.home_eyebrow_daily), stringResource(R.string.home_subtitle_daily), MeloXSymbol.Calendar, listOf(Color(0xFFFF5B8A), Color(0xFFFF3147))))
            add(HomeQuickAction("热歌榜", stringResource(R.string.home_action_hot), stringResource(R.string.home_eyebrow_hot), stringResource(R.string.home_subtitle_hot), MeloXSymbol.Flame, listOf(Color(0xFFFFA14A), Color(0xFFFF5A36))))
            add(HomeQuickAction("心动模式", stringResource(R.string.home_action_heart), stringResource(R.string.home_eyebrow_heart), stringResource(R.string.home_subtitle_heart), MeloXSymbol.HeartPulse, listOf(Color(0xFFFF6EAC), Color(0xFF9B5DE5))))
            add(HomeQuickAction("私人雷达", stringResource(R.string.home_action_radar), stringResource(R.string.home_eyebrow_radar), stringResource(R.string.home_subtitle_radar), MeloXSymbol.RadioWaves, listOf(Color(0xFF6B7BFF), Color(0xFF8C52FF))))
            add(HomeQuickAction("私人漫游", stringResource(R.string.home_action_roam), stringResource(R.string.home_eyebrow_roam), stringResource(R.string.home_subtitle_roam), MeloXSymbol.Walk, listOf(Color(0xFF26C6DA), Color(0xFF4285F4))))
            add(HomeQuickAction("相似歌曲", stringResource(R.string.home_action_similar), stringResource(R.string.home_eyebrow_similar), stringResource(R.string.home_subtitle_similar), MeloXSymbol.List, listOf(Color(0xFF58C9A3), Color(0xFF159D9A))))
        }
        add(HomeQuickAction("听歌识曲", stringResource(R.string.home_action_recognize), stringResource(R.string.home_eyebrow_recognize), stringResource(R.string.home_subtitle_recognize), MeloXSymbol.Microphone, listOf(Color(0xFF7B61FF), Color(0xFF36C5F0))))
        if (source == MusicSource.Netease) add(HomeQuickAction("私信", stringResource(R.string.home_action_messages), stringResource(R.string.home_eyebrow_messages), stringResource(R.string.home_subtitle_messages), MeloXSymbol.Mail, listOf(Color(0xFFFF6B8B), Color(0xFFFF3B30))))
        if (source == MusicSource.Netease && MeloXSettingsRuntime.podcastsEnabled && MeloXSettingsRuntime.podcastsHomePlacement) {
            add(HomeQuickAction("播客", stringResource(R.string.home_action_podcasts), stringResource(R.string.home_eyebrow_podcasts), stringResource(R.string.home_subtitle_podcasts), MeloXSymbol.RadioWaves, listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))))
        }
        if (MeloXSettingsRuntime.downloadsEnabled && MeloXSettingsRuntime.downloadsHomePlacement) {
            add(HomeQuickAction("下载", stringResource(R.string.home_action_downloads), stringResource(R.string.home_eyebrow_downloads), stringResource(R.string.home_subtitle_downloads), MeloXSymbol.Download, listOf(Color(0xFF0EA5E9), Color(0xFF14B8A6))))
        }
        if (source == MusicSource.Netease && MeloXSettingsRuntime.cloudMusicEnabled && MeloXSettingsRuntime.cloudHomePlacement) {
            add(HomeQuickAction("云盘", stringResource(R.string.home_action_cloud), stringResource(R.string.home_eyebrow_cloud), stringResource(R.string.home_subtitle_cloud), MeloXSymbol.Storage, listOf(Color(0xFF64748B), Color(0xFF6366F1))))
        }
    }
    if (actions.isEmpty()) return
    val pages = actions.chunked(2)
    val pagerState = rememberPagerState(pageCount = { pages.size })
    // Two half-width cards per page; the pager snaps as one magnetic group so
    // a swipe never rests on a half-visible tile.
    HorizontalPager(
        state = pagerState,
        // Left edge follows the normal 20dp gutter; the right side keeps a
        // 44dp peek of the next pair so the carousel reads as swipeable.
        contentPadding = PaddingValues(start = 20.dp, end = 44.dp),
        pageSpacing = 12.dp,
    ) { page ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            pages[page].forEach { action ->
                HomeQuickActionCard(
                    action = action,
                    active = active,
                    perform = perform,
                    modifier = Modifier.weight(1f),
                )
            }
            repeat(2 - pages[page].size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun HomeQuickActionCard(
    action: HomeQuickAction,
    active: String?,
    perform: (String) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier
            .meloXMorphOrigin("home_quick_${action.key}", 14.dp, pressScale = 0.965f)
            .clickable(enabled = active == null) { perform(action.key) },
    ) {
        Text(action.eyebrow.uppercase(), color = MaterialTheme.colorScheme.onBackground.copy(alpha = .55f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(action.title, modifier = Modifier.padding(top = 2.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(action.subtitle, modifier = Modifier.padding(top = 1.dp), color = MaterialTheme.colorScheme.onBackground.copy(alpha = .52f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .aspectRatio(1.25f)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(action.colors)),
            contentAlignment = Alignment.Center,
        ) {
            MeloXSymbolIcon(
                symbol = action.symbol,
                modifier = Modifier.fillMaxSize(),
                color = Color.White.copy(alpha = .24f),
                iconSize = 48.sp,
            )
            Text(action.title, modifier = Modifier.align(Alignment.BottomStart).padding(14.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (active == action.key) {
                CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 3.dp)
            }
        }
    }
}

@Composable
fun MeloXExploreScreen(source: MusicSource = MusicSource.Netease) {
    if (source == MusicSource.Netease) {
        NeteaseExploreDataScreen()
    } else {
        ProviderExploreDataScreen(source)
    }
}

@Composable
private fun NeteaseExploreDataScreen() {
    val onDetailSelected = rememberMeloXDetailSelection()
    val context = LocalContext.current.applicationContext
    val cache = remember(context) { NeteaseLibraryCache(context) }
    val client = remember(context) { NeteaseLibraryClient({ NeteaseSessionStore.readCookie(context) }) }
    val scope = rememberCoroutineScope()
    val visibleCategories = Categories.filter { item ->
        (item != "精品歌单" || MeloXSettingsRuntime.showHighQualityPlaylists) &&
            (item != "播客" || MeloXSettingsRuntime.podcastsEnabled)
    }
    var category by rememberSaveable { mutableStateOf(visibleCategories.first()) }
    var collections by rememberRetainedPageState(category) { mutableStateOf<List<DiscoveryCollection>>(emptyList()) }
    var refreshing by remember { mutableStateOf(false) }
    var silentExplore by remember(category) { mutableStateOf(false) }
    var refreshGeneration by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedCollection by rememberSaveable(stateSaver = DiscoveryCollectionSaver) { mutableStateOf<DiscoveryCollection?>(null) }
    // 见 NeteaseHomeDataScreen：内容保留到退出过渡结束，返回时封面才能 morph 回卡片。
    var overlayCollection by remember { mutableStateOf(selectedCollection) }

    fun refresh(automatic: Boolean = false) {
        silentExplore = automatic && collections.isNotEmpty()
        if (category == "播客") return
        val requested = category
        val generation = ++refreshGeneration
        scope.launch {
            refreshing = true
            runCatching { client.explorePlaylists(requested) }
                .onSuccess {
                    // A newer category switch may have started after this request;
                    // never let the old response overwrite the new category's list.
                    if (generation == refreshGeneration && category == requested) {
                        collections = it.map { playlist -> DiscoveryCollection.Netease(playlist) }
                        error = null
                    }
                    cache.saveExplore(requested, it)
                }
                .onUiFailure {
                    if (generation == refreshGeneration) error = it.message ?: "发现页加载失败"
                }
            if (generation == refreshGeneration) refreshing = false
        }
    }

    LaunchedEffect(category) {
        if (category == "播客") {
            refreshing = false
            return@LaunchedEffect
        }
        error = null
        if (collections.isEmpty()) collections = cache.loadExplore(category).orEmpty().map { DiscoveryCollection.Netease(it) }
        if (collections.isEmpty() || NeteaseLibraryCache.beginExploreColdStartRefresh(category, cache.cacheDir)) refresh(automatic = true)
    }

    com.lladlam.melox.ui.MeloXSharedTransitionHost(Modifier.fillMaxSize()) {
        val sharedScope = this
        // ⚠ hero push 时旧页也左移让出 1/3（与首页同款，2026-10-02）：与推入页走同一条弹簧
        //   （[MeloXPageSpec]），两页严格互补，观感与「无 hero 的整页推入」一致，
        //   区别只是多一个封面 morph。旧页位移走 [meloXPageRecede] 的**布局期** place：
        //   共享元素 morph 的 bounds 取自 lookahead 布局坐标，走 graphicsLayer 封面不跟随、半路脱开。
        if (MeloXSettingsRuntime.pageAppearance == MeloXPageAppearance.Sonify) {
            SonifyExploreFeed(
                categories = visibleCategories.filterNot { it == "播客" },
                load = { client.explorePlaylists(it) },
                onCollection = {
                    onDetailSelected()
                    selectedCollection = it
                    overlayCollection = it
                },
                selectedCollectionKey = selectedCollection?.key,
                sharedTransitionScope = sharedScope,
            )
        } else {
            MeloXExploreLayout(
                modifier = Modifier.fillMaxSize(),
                categories = visibleCategories,
                category = category,
                onCategory = { category = it },
                collections = collections,
                refreshing = refreshing && !silentExplore,
                error = error,
                onRefresh = { refresh() },
                showPodcast = category == "播客",
                onCollection = {
                    onDetailSelected()
                    // 立即写入，不排队：退场途中再点卡时由 MeloXInterruptiblePage 的弹簧在途改向
                    // （继承当前位移与速度），点下去即响应 —— 这正是「退出后能立刻点击」。
                    selectedCollection = it
                    overlayCollection = it
                },
                selectedCollectionKey = selectedCollection?.key,
                sharedTransitionScope = sharedScope,
            )
        }
        HomeOverlayPage(
            shown = selectedCollection != null,
            originKey = overlayCollection?.let { discoveryCollectionContainerSharedKey(it) },
            originCornerRadius = 14.dp,
            onBack = { selectedCollection = null },
            onExitFinished = { if (selectedCollection == null) overlayCollection = null },
        ) {
            overlayCollection?.let { collection ->
                DiscoveryCollectionDetail(
                    collection = collection,
                    onBack = { selectedCollection = null },
                    sharedTransitionScope = sharedScope,
                    animatedVisibilityScope = this,
                    artworkSharedKey = discoveryCollectionArtworkSharedKey(collection),
                )
            }
        }
    }
}

@Composable
private fun ProviderExploreDataScreen(source: MusicSource) {
    val onDetailSelected = rememberMeloXDetailSelection()
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val provider = remember(source) { MeloXMusicProviders.create(context).require(source) }
    val home = provider as? HomeFeedCapability
    var feed by rememberRetainedPageState(source) { mutableStateOf<MusicHomeFeed?>(null) }
    val rankingPreloads = rememberRankingPreloads(feed)
    var category by rememberSaveable(source) { mutableStateOf("推荐歌单") }
    var refreshing by remember(source) { mutableStateOf(false) }
    var error by remember(source) { mutableStateOf<String?>(null) }
    var selectedCollection by rememberRetainedPageState(source) { mutableStateOf<DiscoveryCollection?>(null) }
    // 内容与可见性分开持有（与网易云首页同款）：返回时只把 selectedCollection 置空，
    // overlayCollection 保留到退场过渡跑完，否则退场期间 content lambda 已取到 null，
    // 那个过渡在演一个空壳 ⇒「没有返回动画」。
    var overlayCollection by remember(source) { mutableStateOf(selectedCollection) }

    fun refresh() {
        if (refreshing || home == null) return
        scope.launch {
            refreshing = true
            runCatching {
                withContext(Dispatchers.IO) { home.homeFeed(playlistLimit = 40, newSongLimit = 0, rankingLimit = 30) }
            }.onSuccess {
                feed = it
                error = null
                if (category == "推荐歌单" && it.recommendedPlaylists.isEmpty() && it.rankings.isNotEmpty()) category = "排行榜"
            }.onUiFailure { error = it.message ?: "发现页加载失败" }
            refreshing = false
        }
    }

    LaunchedEffect(source) { if (feed == null) refresh() }


    val categories = buildList {
        add("推荐歌单")
        if (feed?.rankings?.isNotEmpty() == true) add("排行榜")
    }
    val collections = when (category) {
        "排行榜" -> feed?.rankings.orEmpty().map { DiscoveryCollection.ProviderRanking(it) }
        else -> feed?.recommendedPlaylists.orEmpty().map { DiscoveryCollection.ProviderPlaylist(it) }
    }

    com.lladlam.melox.ui.MeloXSharedTransitionHost(Modifier.fillMaxSize()) {
        val sharedScope = this
        // ⚠ hero push 时旧页也左移让出 1/3（与首页/发现同款）：与推入页走同一条弹簧
        //   （[MeloXPageSpec]），两页严格互补，观感与「无 hero 的整页推入」一致，
        //   区别只是多一个封面 morph。旧页位移走 [meloXPageRecede] 的**布局期** place：
        //   共享元素 morph 的 bounds 取自 lookahead 布局坐标，走 graphicsLayer 封面不跟随、半路脱开。
        MeloXExploreLayout(
            modifier = Modifier.fillMaxSize(),
            categories = categories,
            category = category,
            onCategory = { category = it },
            collections = collections,
            refreshing = refreshing,
            error = if (home == null) "${source.displayName} 暂未提供发现数据" else error,
            onRefresh = ::refresh,
            showPodcast = false,
            onCollection = {
                onDetailSelected()
                selectedCollection = it
                overlayCollection = it
            },
            // ⚠ 2026-10-16：此前 provider 发现页**漏传** selectedCollectionKey ⇒ 被打开的那张卡片
            //   永远 `visible = true`（不「退出」）⇒ sharedElement 少了一端、封面不会一镜到底
            //   morph（网易云发现页一直传着，见 NeteaseExploreScreen）。补齐成同一套。
            selectedCollectionKey = selectedCollection?.key,
            sharedTransitionScope = sharedScope,
        )
        HomeOverlayPage(
            shown = selectedCollection != null,
            originKey = overlayCollection?.let { discoveryCollectionContainerSharedKey(it) },
            originCornerRadius = 14.dp,
            onBack = { selectedCollection = null },
            onExitFinished = { if (selectedCollection == null) overlayCollection = null },
        ) {
            // 取 overlayCollection（返回时不清），退场过渡期间详情仍被组合。
            overlayCollection?.let { collection ->
                DiscoveryCollectionDetail(
                    collection = collection,
                    rankingPreloads = rankingPreloads,
                    onBack = { selectedCollection = null },
                    sharedTransitionScope = sharedScope,
                    animatedVisibilityScope = this,
                    artworkSharedKey = discoveryCollectionArtworkSharedKey(collection),
                )
            }
        }
    }
}

@Composable
private fun MeloXExploreLayout(
    categories: List<String>,
    category: String,
    onCategory: (String) -> Unit,
    collections: List<DiscoveryCollection>,
    refreshing: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    showPodcast: Boolean,
    onCollection: (DiscoveryCollection) -> Unit,
    selectedCollectionKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val collapseDistancePx = with(density) { EXPLORE_COLLAPSE_SCROLL.toPx() }
    // 折叠进度直接由网格自身的滚动状态驱动（与 MeloXPinnedListPage 同款，最稳）：
    // 首屏内随 firstVisibleItemScrollOffset 从 0→1 收缩；越过首屏（index>0）后强制保持
    // 折叠态，绝不回弹，也不会因嵌套滚动错位导致头部与内容脱节而透出内容。
    val gridState = rememberLazyGridState()
    // ⚠⚠ 这里**故意不** `by` 展开成 Float（2026-10-19 修「滚动顿挫」）：
    //   折叠进度随网格滚动每帧变化，一旦在 ExploreScreen 主体的组合期读取，
    //   本页所有内容 —— 包括 `PullToRefreshBox` 与整块 `CollectionGrid` ——
    //   都会跟着每帧重组（网格的 `onSelect` 等 lambda 每次新建 ⇒ 跳过优化失效），
    //   滚动时的稳定掉帧就是这么来的。改为把 State 对象往下传，只在两个叶子消费点读：
    //   ① `ExploreCollapsingHeader` 内部（它本来就要按进度做**布局**收缩）；
    //   ② 下拉刷新指示器的 `offset { }`（绘制期读，不触发重组）。
    val collapseState = remember(gridState, collapseDistancePx) {
        derivedStateOf {
            if (showPodcast) 0f
            else if (gridState.firstVisibleItemIndex > 0) 1f
            else (gridState.firstVisibleItemScrollOffset / collapseDistancePx).coerceIn(0f, 1f)
        }
    }
    // 指示器状态提到这一层：网格分支要自绘指示器并把它整体下移一个头部高度。
    val refreshState = rememberPullToRefreshState()

    // ⚠ 稳定值：可见式 `statusBarsPadding()` 在沉浸 `hide()`/`show()` 时会 0↔真实高度跳
    //   ⇒ 发现页整页跟着上下移。改吃稳定值 ⇒ 位置恒定。
    val exploreStatusBarTop = rememberMeloXStableStatusBarHeight()
    val headerCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val listViewportTop = remember {
        {
            headerCoordinates[0]?.takeIf { it.isAttached }?.boundsInRoot()?.bottom
                ?: Float.NEGATIVE_INFINITY
        }
    }
    Box(modifier.fillMaxSize().padding(top = exploreStatusBarTop)) {
        // 内容滚动区：顶部预留 EXPANDED 高度，使首屏内容从头部之下开始。
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = if (showPodcast) EXPLORE_HEADER_EXPANDED else 0.dp),
        ) {
            if (showPodcast) {
                MeloXPodcastScreen()
            } else {
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                    state = refreshState,
                    // ⚠默认指示器画在 PullToRefreshBox 的「顶边」：IndicatorBox 的
                    // translationY 从 -40dp 滑到 0，即全程贴在容器上沿。而本页顶部是一块
                    // 不透明的折叠头部覆盖层（zIndex 1f）。网格分支不像播客分支那样给内容
                    // 留 EXPLORE_HEADER_EXPANDED 顶内边距（网格靠 contentPadding 让内容从
                    // 头部下方开始），于是指示器被头部整块盖住 —— 下拉时屏幕上看不到任何
                    // 反馈（内容本身也不位移），用户只能读成「下拉没刷新」。
                    // 对策：整体下移一个头部高度，让它从头部下缘滑出来。
                    // ⚠ 必须在 `offset { }` 的绘制期 lambda 里读折叠进度：写
                    //   `.offset(y = headerHeight)` 会把每帧变化的 Dp 带进**组合期**，
                    //   指示器（进而整个 PullToRefreshBox / 网格）又要每帧重组。
                    indicator = {
                        PullToRefreshDefaults.Indicator(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .offset {
                                    IntOffset(
                                        0,
                                        lerp(
                                            EXPLORE_HEADER_EXPANDED,
                                            EXPLORE_HEADER_COLLAPSED,
                                            collapseState.value,
                                        ).roundToPx(),
                                    )
                                },
                            state = refreshState,
                            isRefreshing = refreshing,
                        )
                    },
                ) {
                    if (collections.isEmpty()) {
                        EmptyOrLoading(refreshing, error)
                    } else {
                        CompositionLocalProvider(LocalMeloXMorphSourceViewportTop provides listViewportTop) {
                            CollectionGrid(
                                values = collections,
                                onSelect = onCollection,
                                selectedCollectionKey = selectedCollectionKey,
                                sharedTransitionScope = sharedTransitionScope,
                                state = gridState,
                                contentTopPadding = EXPLORE_HEADER_EXPANDED,
                            )
                        }
                    }
                }
            }
        }

        // 折叠头部（吸顶覆盖层，不透明背景，内容永透不出）。
        ExploreCollapsingHeader(
            title = stringResource(R.string.tab_explore),
            categories = categories,
            category = category,
            onCategory = onCategory,
            // 传 lambda：父作用域不订阅每帧变化的折叠进度（网格因此不再每帧重组）。
            collapse = { collapseState.value },
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { headerCoordinates[0] = it }
                .zIndex(1f),
        )
    }
}

@Composable
private fun ExploreCollapsingHeader(
    title: String,
    categories: List<String>,
    category: String,
    onCategory: (String) -> Unit,
    // ⚠ 传 `() -> Float` 而不是 `Float`：折叠进度每帧变化，用值参数会让**调用方**
    //   （ExploreScreen 主体，含整块网格）每帧重组。这里订阅、这里重组 ——
    //   代价只剩这个头部自身（标题 + 分类行），且高度收缩本来就必须每帧测量。
    collapse: () -> Float,
    modifier: Modifier = Modifier,
) {
    val collapse = collapse()
    // 标题字号 34sp→24sp 等效缩放：1 → 24/34，手算线性插值（避免 Float 版 lerp 重载缺失）。
    val titleScale = 1f + (24f / 34f - 1f) * collapse
    Column(
        modifier
            .fillMaxWidth()
            .height(lerp(EXPLORE_HEADER_EXPANDED, EXPLORE_HEADER_COLLAPSED, collapse))
            // 关键：背景恒不透明（页面底色），内容永远被挡在头部之下 → 绝不透出
            .background(MaterialTheme.colorScheme.background)
            .zIndex(1f),
    ) {
        Spacer(Modifier.height(lerp(ExploreHeaderTopInsetExpanded, ExploreHeaderTopInsetCollapsed, collapse)))
        // 标题块：高度随折叠收缩；字号固定，仅用 graphicsLayer 缩放（绘制期，不触发文字重排版）。
        Box(
            Modifier
                .height(lerp(ExploreTitleBlockExpanded, ExploreTitleBlockCollapsed, collapse))
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = title,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // includeFontPadding=false + 显式 lineHeight：让字形盒子紧贴可见字形，
                // 消除 Compose 默认字体度量把「发现」下缘（descender）吃掉的裁切。
                lineHeight = 44.sp,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                modifier = Modifier.graphicsLayer {
                    scaleX = titleScale
                    scaleY = titleScale
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    alpha = 1f - 0.15f * collapse
                },
            )
        }
        Spacer(Modifier.height(lerp(ExploreTitleGapExpanded, ExploreTitleGapCollapsed, collapse)))
        // 标签行：随头部高度收缩自然上移吸顶（仅依赖外层高度变化，自身布局固定，不抽搐）。
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(categories) { item ->
                MeloXGlassButton(
                    onClick = { onCategory(item) },
                    modifier = Modifier.height(38.dp),
                    style = if (category == item) {
                        com.lladlam.melox.ui.glass.MeloXGlassButtonStyle.BorderedProminent
                    } else {
                        com.lladlam.melox.ui.glass.MeloXGlassButtonStyle.Bordered
                    },
                    tint = if (category == item) Accent else Color.Unspecified,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = item.removeSuffix("歌单"),
                        color = if (category == item) Color.White else MaterialTheme.colorScheme.onBackground,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun LargeTitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier,
    // Match iOS largeTitle metrics instead of letting the CJK fallback
    // overpower the content below it.
    style = MeloXTypography.largeTitle,
    color = MaterialTheme.colorScheme.onBackground,
)

@Composable
private fun SectionTitle(
    title: String,
    trailing: String,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) = Row(
    modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
) {
    if (large) {
        Text(title, fontSize = 23.sp, fontWeight = FontWeight.Bold)
    } else {
        Text(title, style = MeloXTypography.title2)
    }
    Text(trailing, color = MaterialTheme.colorScheme.onBackground.copy(alpha = .42f), fontSize = 13.sp)
}

/**
 * 让「当前打开的那张卡片」退出 —— 这是 sharedElement 能配对的硬前提。
 * 其余卡片恒可见（首次组合不播动画），只有被点开的那张有 exit，
 * 封面才会从卡片位置连续地 morph 到详情 hero（官方 AnimatedVisibility 范式）。
 */
/**
 * 卡片 exit 过渡的**总时长**（2026-10-02 用户报「退出来时找不到共享元素」「位置偶尔会变化」）。
 *
 * ⚠⚠⚠ **必须远长于 hero morph 的 350ms**：`AnimatedVisibility` 在 exit 结束的那一刻会把内容
 * **从组合中移除**。若 exit 与 morph 同期结束，退出时那张卡片是**重新组合**出来的 ——
 * 布局要等一帧才确定 ⇒ sharedElement 的目标 bounds 在第一帧是错的 ⇒ 既找不到共享元素，
 * 位置也会漂一下。这两个症状是**同一个原因**。
 *
 * 手法：alpha 用 [keyframesSpec] 在前 350ms 就降到 0（**观感不变**），只把 transition 的
 * 总时长撑到本值 ⇒ 卡片在这段时间里始终留在组合中，morph 的两端都不会缺。
 */
@Composable
internal fun DiscoveryCardVisibility(
    collection: DiscoveryCollection,
    selectedCollectionKey: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    // Draw-Phase GPU Container Transform keeps the source card mounted underneath so there is
    // never an empty hole while expanding or collapsing back to the exact clicked card.
    AnimatedVisibility(
        visible = true,
        enter = meloXCardEnterTransition(),
        exit = meloXCardExitTransition(),
        modifier = modifier,
        label = "discovery-card-${collection.key}",
        content = content,
    )
}

@Composable
private fun CollectionRow(
    values: List<DiscoveryCollection>,
    onSelect: (DiscoveryCollection) -> Unit,
    selectedCollectionKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    large: Boolean = false,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = if (large) 24.dp else 20.dp),
        horizontalArrangement = Arrangement.spacedBy(if (large) 16.dp else 14.dp),
    ) {
            itemsIndexed(values, key = { _, value -> value.key }) { index, collection ->
                // ⚠⚠⚠ 占位尺寸（宽 + 高）必须打在 `AnimatedVisibility` **外面这一层**（空的 `Box`），
            //   不能只挂在 `CollectionCard` 内容上：exit 结束、内容 dispose 后，挂在**内容**上的
            //   尺寸会跟着消失 ⇒ 该 item 宽/高塌成 0 ⇒ 后面卡片左移、anchor 跳变、下方 section
            //   上移一个卡片高（用户报「退出时卡片右移」「从右往左第三张退出时跑到最右去了」
            //   「下方内容跳一下」）。打在包裹层上，占位就与**内容生命周期解耦**：dispose 后该
            //   item 仍占 174×254dp（254 = 8 内边距 + 174 封面 + 7 + 19×2 两行标题 + 3 + 14 播放量
            //   + 8 内边距，即两行标题时也够、播放量不再溢出；详见 `CollectionCard`）。⚠ 宽按首卡 246
            //   / 其余 174 区分（与旧布局一致）；高用固定 254 占位，不**硬填** `CollectionCard` 的
            //   内容高度（标题 `maxLines=2` 行数不固定，硬填会裁字）。
            val cardWidth = when {
                large -> 278.dp
                index == 0 -> 246.dp
                else -> 174.dp
            }
            val cardHeight = if (large) 320.dp else 254.dp
            Box(
                Modifier
                    .animateItem()
                    .size(cardWidth, cardHeight),
            ) {
                DiscoveryCardVisibility(
                    collection = collection,
                    selectedCollectionKey = selectedCollectionKey,
                    modifier = Modifier.size(cardWidth, cardHeight),
                ) {
                    CollectionCard(
                        value = collection,
                        modifier = Modifier,
                        onClick = { onSelect(collection) },
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = this,
                        large = large,
                    )
                }
            }
        }
    }
}

@Composable
private fun ThreeLineSongCarousel(values: List<DiscoveryTrack>, onSelect: (DiscoveryTrack) -> Unit) {
    val window = rememberMeloXWindowInfo()
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(values.chunked(3), key = { group -> group.joinToString("-") { it.key } }) { group ->
            Column(
                modifier = Modifier.width(if (window.supportsTwoPane) 390.dp else 320.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                group.forEach { track -> SongRow(track) { onSelect(track) } }
            }
        }
    }
}

@Composable
private fun CollectionGrid(
    values: List<DiscoveryCollection>,
    onSelect: (DiscoveryCollection) -> Unit,
    selectedCollectionKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    state: LazyGridState = rememberLazyGridState(),
    contentTopPadding: Dp = 0.dp,
) {
    val window = rememberMeloXWindowInfo()
    LazyVerticalGrid(
        state = state,
        columns = GridCells.Fixed(window.gridColumns),
        contentPadding = PaddingValues(start = window.gutter, end = window.gutter, top = contentTopPadding, bottom = 146.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        values.firstOrNull()?.let { hero ->
            item(key = "hero-${hero.key}", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                // ⚠ 同 `CollectionRow`：占位高度打在 `AnimatedVisibility` 外面的 `Box` 上，
                //   避免 exit dispose 后该 item 高度塌成 0、整排 section 上移。231dp 与标准卡一致。
                Box(Modifier.animateItem().fillMaxWidth().height(231.dp)) {
                    DiscoveryCardVisibility(
                        collection = hero,
                        selectedCollectionKey = selectedCollectionKey,
                        modifier = Modifier.fillMaxWidth().height(231.dp),
                    ) {
                        HeroCollectionCard(
                            value = hero,
                            onClick = { onSelect(hero) },
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = this,
                        )
                    }
                }
            }
        }
        items(values.drop(1), key = DiscoveryCollection::key) { collection ->
            // ⚠ 同 `CollectionRow`：占位高度打在 `AnimatedVisibility` 外面的 `Box` 上，
            //   exit dispose 后该 item 仍占 254dp，下方 section 不再上跳（详见 `CollectionRow` 注释）。
                Box(Modifier.animateItem().fillMaxWidth().height(254.dp)) {
                DiscoveryCardVisibility(
                    collection = collection,
                    selectedCollectionKey = selectedCollectionKey,
                    modifier = Modifier.fillMaxWidth().height(254.dp),
                ) {
                    CollectionCard(
                        value = collection,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onSelect(collection) },
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = this,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroCollectionCard(
    value: DiscoveryCollection,
    onClick: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val artworkKey = remember(value) { discoveryCollectionArtworkSharedKey(value) }
    Box(
        Modifier
            .meloXDiscoverySharedBounds(
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                key = discoveryCollectionContainerSharedKey(value),
                clipShape = MeloXShapes.largeCard,
                sourceCornerRadius = 20.dp,
                isSource = true,
            )
            .fillMaxWidth()
            .aspectRatio(if (rememberMeloXWindowInfo().supportsTwoPane) 2.9f else 1.75f)
            .meloXCardPressScale()
            .clip(MeloXShapes.largeCard)
            .clickable(onClick = onClick),
    ) {
        HomeArtwork(
            model = meloXSharedArtworkRequest(value.artworkUrl, artworkKey),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            // 🔴 同步修 hero 卡：外层 Box 的 largeCard 圆角不随共享子树进 overlay，
            //   给内层 AsyncImage 自身也挂一份 clip，飞行/落定时都带圆角（与长卡片同修法）。
            modifier = Modifier
                .meloXDiscoverySharedArtwork(
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    key = artworkKey,
                )
                .fillMaxSize()
                .clip(MeloXShapes.largeCard),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .82f)))))
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
            Text(stringResource(R.string.home_featured_this_week), color = Color.White.copy(alpha = .72f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(value.title, color = Color.White, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            (value.description ?: value.creatorName).takeIf(String::isNotBlank)?.let { Text(it, color = Color.White.copy(alpha = .72f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun CollectionCard(
    value: DiscoveryCollection,
    modifier: Modifier,
    onClick: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    large: Boolean = false,
) {
    val sourceRadius = if (large) 20.dp else 14.dp
    val artworkShape = RoundedCornerShape(sourceRadius)
    val artworkKey = remember(value) { discoveryCollectionArtworkSharedKey(value) }
    Column(
        Modifier
            .meloXDiscoverySharedBounds(
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                key = discoveryCollectionContainerSharedKey(value),
                clipShape = artworkShape,
                sourceCornerRadius = sourceRadius,
                isSource = true,
            )
            .then(modifier)
            .meloXCardPressScale()
            .clickable(onClick = onClick)
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(8.dp),
    ) {
        // Keep the card visually complete while remote artwork is loading.
        // Without a stable surface, the fixed image slot becomes a blank hole
        // and the title appears detached from its card on slower networks.
        // 🔴 2026-10-16 修「返回时直角再变圆角」：原本 `sharedElement` + `clip` 都挂在外层 Box 上，
        //   飞行/落定期间 `renderInOverlayDuringTransition` 把共享内容画进 overlay，外层 Box 的
        //   clip 不随共享子树进 overlay ⇒ 一镜到底过程中封面是直角，落定才变圆角。
        //   照 LibraryScreen（推荐歌单 morph 正常）的写法：把 `sharedElement` + `clip` 都挪到
        //   内层 `AsyncImage` 自身上，共享元素飞行时也带圆角，消除直角帧。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (large) 228.dp else 174.dp),
        ) {
            HomeArtwork(
                model = meloXSharedArtworkRequest(value.artworkUrl, artworkKey),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .meloXDiscoverySharedArtwork(
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        key = artworkKey,
                    )
                    .fillMaxSize()
                    .clip(artworkShape),
            )
        }
        // 标题 + 播放量占满封面下的剩余高度：播放量用 `weight` 钉在卡片底部，
        // 标题最多两行（超出在自身内省略号）。这样两行标题时播放量也不会溢出到卡片外、
        // 被下一行卡片盖住（修复「播放量行下半被裁切」）。外层格子高度已从 231 提到
        // 254，给两行标题 + 播放量留出整块空间，内容不再超出格子。
        Column(Modifier.weight(1f)) {
            Text(
                value.title,
                modifier = Modifier.padding(top = 7.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontSize = if (large) 17.sp else 15.sp,
                lineHeight = if (large) 22.sp else 19.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            if (MeloXSettingsRuntime.showPlaylistPlayCount && value.playCount > 0L) {
                Text(
                    "${compactCount(value.playCount)} 次播放",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = .42f),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

internal fun discoveryCollectionArtworkSharedKey(collection: DiscoveryCollection): String =
    "discovery-collection-artwork-${collection.key}"

internal fun discoveryCollectionContainerSharedKey(collection: DiscoveryCollection): String =
    "container-${discoveryCollectionArtworkSharedKey(collection)}"

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
internal fun Modifier.meloXDiscoverySharedBounds(
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    key: String,
    clipShape: Shape = RoundedCornerShape(16.dp),
    sourceCornerRadius: Dp = 14.dp,
    targetCornerRadius: Dp = Dp.Unspecified,
    isSource: Boolean = false,
): Modifier = this.meloXContainerTransform(
    key = key,
    sourceCornerRadius = sourceCornerRadius,
    targetCornerRadius = targetCornerRadius,
    isSource = isSource,
    sharedTransitionScope = sharedTransitionScope,
    animatedVisibilityScope = animatedVisibilityScope,
)

/**
 * 把列表卡片封面挂到宿主顶层的 SharedTransitionLayout 上，使首页/发现页
 * 打开歌单时封面能从卡片位置一镜到底地 morph 到详情 hero。
 * key 带 [DiscoveryCollection.key] 前缀：同一个首页里不同 block 可能含
 * 同一歌单，裸 id 会在同一作用域内撞 key。
 * scope 为空（尚未接入共享元素的宿主）时原样返回，不影响常规渲染。
 */
@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
internal fun Modifier.meloXDiscoverySharedArtwork(
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    key: String,
): Modifier = this

private fun compactCount(value: Long): String = when {
    value >= 100_000_000L -> "%.1f亿".format(value / 100_000_000.0)
    value >= 10_000L -> "%.1f万".format(value / 10_000.0)
    else -> value.toString()
}

@Composable
internal fun SongRow(
    song: DiscoveryTrack,
    // ⚠ 2026-10-16：可选前景色。默认 null ⇒ 标题沿用 `LocalContentColor`、副标题沿用
    //   `MaterialTheme.colorScheme.onBackground`，**与改动前逐像素一致**（其余调用点零影响）。
    //   只有铺了 artwork 驱动背景的排行榜详情才传 `foreground`，保证亮 / 暗背景下都可读。
    contentColor: Color? = null,
    onClick: () -> Unit,
) {
    val artworkShape = RoundedCornerShape(9.dp)
    val titleColor = contentColor ?: Color.Unspecified
    val subtitleColor = (contentColor ?: MaterialTheme.colorScheme.onBackground).copy(alpha = .48f)
    val originId = remember(song.key) { "discovery-song-${java.util.UUID.randomUUID()}" }
    MeloXSongOriginContainer(
        originId = originId,
        sourceCornerRadius = 9.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(66.dp),
    ) { artworkOriginModifier ->
        Row(
            Modifier
                .fillMaxSize()
                .clickable(onClick = songPlayerClick(originId, song.toSearchSong(), onClick))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .then(artworkOriginModifier)
                    .clip(artworkShape),
            ) {
                HomeArtwork(
                    song.artworkUrl,
                    null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                com.lladlam.melox.ui.account.TrackTitle(when (song) {
                    is DiscoveryTrack.Netease -> song.song.vipOnly
                    is DiscoveryTrack.Provider -> song.track.vipOnly
                }) {
                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, color = titleColor)
                }
                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = subtitleColor, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun rememberRankingPreloads(
    feed: MusicHomeFeed?,
): Map<MusicRankingSummary, Deferred<Result<List<SearchSong>>>> {
    val context = LocalContext.current.applicationContext
    val rankings = remember(feed) {
        val priorityTitles = setOf("飙升榜", "热歌榜")
        feed?.rankings.orEmpty()
            .sortedBy { it.title !in priorityTitles }
            .distinctBy { it.id }
            .take(2)
    }
    var preloads by remember(context, feed) {
        mutableStateOf<Map<MusicRankingSummary, Deferred<Result<List<SearchSong>>>>>(emptyMap())
    }
    LaunchedEffect(context, feed) {
        preloads = rankings.associateWith { ranking ->
            async(Dispatchers.IO) {
                loadDiscoverySongs(context, DiscoveryCollection.ProviderRanking(ranking))
            }
        }
        rankings.forEach { ranking ->
            launch { MeloXDetailPaletteProvider.paletteFor(ranking.artworkUrl) }
        }
        preloads.values.awaitAll()
    }
    return preloads
}

private suspend fun loadDiscoverySongs(
    context: android.content.Context,
    collection: DiscoveryCollection,
): Result<List<SearchSong>> = withContext(Dispatchers.IO) {
    try {
        val providers = MeloXMusicProviders.create(context)
        val tracks = when (collection) {
            is DiscoveryCollection.ProviderRanking -> {
                val ranking = collection.ranking
                val provider = providers[ranking.id.sourceId] as? RankingCapability
                    ?: error("${ranking.id.sourceId.displayName} 当前不提供排行榜详情")
                loadAllMusicPages(key = { it.id }) { page ->
                    provider.rankingTracks(ranking, page = page, pageSize = 150)
                }
            }
            is DiscoveryCollection.ProviderAlbum -> {
                val album = collection.album
                val provider = providers[album.id.sourceId] as? AlbumCapability
                    ?: error("${album.id.sourceId.displayName} 当前音源不支持查看专辑详情")
                provider.loadAllAlbumTracks(album).tracks
            }
            is DiscoveryCollection.ProviderArtist -> {
                val artist = collection.artist
                val provider = providers[artist.id.sourceId] as? ArtistCapability
                    ?: error("${artist.id.sourceId.displayName} 当前音源不支持查看艺人详情")
                provider.loadAllArtistTracks(artist).tracks
            }
            else -> error("不支持此曲目列表")
        }
        Result.success(tracks.map(MeloXLegacyUiBridge::track))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }
}

@Composable
private fun DiscoveryCollectionDetail(
    collection: DiscoveryCollection,
    onBack: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    artworkSharedKey: String? = null,
    containerSharedKey: String? = null,
    rankingPreloads: Map<MusicRankingSummary, Deferred<Result<List<SearchSong>>>> = emptyMap(),
) {
    val resolvedArtworkKey = artworkSharedKey ?: discoveryCollectionArtworkSharedKey(collection)
    val resolvedContainerKey = containerSharedKey ?: discoveryCollectionContainerSharedKey(collection)
    val playlist = remember(collection) {
        when (collection) {
            is DiscoveryCollection.Netease -> collection.playlist
            is DiscoveryCollection.ProviderPlaylist -> MeloXLegacyUiBridge.playlist(collection.playlist)
            else -> null
        }
    }
    if (playlist != null) {
        MeloXUnifiedPlaylistDetailScreen(
            playlist = playlist,
            onBack = onBack,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            artworkSharedKey = resolvedArtworkKey,
            containerSharedKey = resolvedContainerKey,
        )
        return
    }

    val context = LocalContext.current.applicationContext
    val ranking = (collection as? DiscoveryCollection.ProviderRanking)?.ranking
    val preload = ranking?.let { rankingPreloads[it] }
    val sourceId = when (collection) {
        is DiscoveryCollection.ProviderRanking -> collection.ranking.id.sourceId
        is DiscoveryCollection.ProviderAlbum -> collection.album.id.sourceId
        is DiscoveryCollection.ProviderArtist -> collection.artist.id.sourceId
        else -> null
    }
    var refreshVersion by remember(collection.key) { mutableStateOf(0) }
    var songs by rememberRetainedPageState(collection.key) {
        mutableStateOf<List<SearchSong>?>(null)
    }
    var loading by remember(collection.key) { mutableStateOf(songs == null) }
    var error by remember(collection.key) { mutableStateOf<String?>(null) }

    LaunchedEffect(collection.key, refreshVersion) {
        if (refreshVersion == 0 && songs != null) return@LaunchedEffect
        loading = true
        error = null
        val prefetched = if (refreshVersion == 0 && preload != null && !preload.isCancelled) {
            try {
                preload.await().getOrNull()
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            }
        } else null
        val result = prefetched?.let { Result.success(it) } ?: loadDiscoverySongs(context, collection)
        result.onSuccess { songs = it }
            .onUiFailure { error = it.message ?: "内容加载失败" }
        loading = false
    }

    val summary = remember(collection, songs?.size) {
        NeteasePlaylistSummary(
            id = ranking?.id?.hashCode()?.toLong() ?: collection.key.hashCode().toLong(),
            name = collection.title,
            coverUrl = collection.artworkUrl,
            creatorName = collection.creatorName,
            description = collection.description,
            trackCount = songs?.size ?: 0,
        )
    }
    MeloXUnifiedSongListDetailScreen(
        playlist = summary,
        songs = songs.orEmpty(),
        onBack = onBack,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        artworkSharedKey = resolvedArtworkKey,
        containerSharedKey = resolvedContainerKey,
        source = sourceId?.builtIn,
        onRefresh = { refreshVersion++ },
        songsLoading = loading,
        songsError = error,
    )
}

internal fun playDiscoveryQueue(
    context: android.content.Context,
    tracks: List<DiscoveryTrack>,
    selected: DiscoveryTrack,
) {
    when (selected) {
        is DiscoveryTrack.Netease -> {
            val songs = tracks.mapNotNull { (it as? DiscoveryTrack.Netease)?.song }
            PlaybackCommands.playQueue(context, songs, selected.song.id)
        }
        is DiscoveryTrack.Provider -> {
            val providerTracks = tracks.mapNotNull { (it as? DiscoveryTrack.Provider)?.track }
            ProviderPlaybackCommands.playQueue(context, providerTracks, selected.track.id)
        }
    }
}

@Composable
private fun EmptyOrLoading(loading: Boolean, error: String?) {
    // ⚠必须用「可滚动的」LazyColumn，不能是纯 Box：PullToRefreshBox 只能从子滚动容器的
    // overscroll 里拿到下拉手势，纯 Box 完全不可滚动 ⇒ 空态/失败态下拉彻底失效，用户
    // 连「拉一下重试」都做不到（看起来就是「下拉没反应」）。内容不足一屏时 LazyColumn
    // 仍会把多余的滚动量交给父级，所以这只是恢复可下拉性，视觉与原来一致（居中）。
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            if (loading) CircularProgressIndicator(color = Accent)
            else Text(
                error ?: stringResource(R.string.melox_state_empty),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).widthIn(max = 480.dp),
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = .7f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 23.sp,
            )
        }
    }
}
