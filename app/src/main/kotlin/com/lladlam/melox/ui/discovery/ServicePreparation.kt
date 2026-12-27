package com.lladlam.melox.ui.discovery

import android.content.Context
import com.lladlam.melox.core.music.model.SourceId
import com.lladlam.melox.core.music.provider.MusicCapability
import com.lladlam.melox.core.music.provider.MusicProvider
import com.lladlam.melox.core.music.provider.MusicProviderRegistry
import com.lladlam.melox.core.music.provider.ThirdPartyMusicSourceConsentStore
import com.lladlam.melox.ui.search.LxCatalog
import com.lladlam.melox.ui.search.lxRuntime
import coil3.imageLoader
import coil3.request.ImageRequest
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.library.NeteaseHomeContent
import com.lladlam.melox.core.library.NeteaseLibraryCache
import com.lladlam.melox.core.library.NeteaseLibraryClient
import com.lladlam.melox.core.music.model.MusicHomeFeed
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.HomeFeedCapability
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.core.music.provider.SharedLoad
import com.lladlam.melox.core.network.NeteaseFavoriteState
import com.lladlam.melox.core.provider.local.LocalLibraryRevision
import com.lladlam.melox.core.provider.lxuser.LxUserSourceStore
import com.lladlam.melox.core.provider.qqmusic.QQMusicFavorites
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Shared home fetch for the chooser, search suggestions and home. Never touches the player/queue. */
internal object ServicePreparation {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requests = Semaphore(2)
    private val catalogs = SharedLoad<Key, Catalog>(scope, 4, 75_000L)
    private val netease = SharedLoad<String, NeteaseHomeContent>(scope, 2, 75_000L)
    private var warmup: Job? = null

    internal data class Key(val source: MusicSource, val account: String, val revision: Long)
    internal class Catalog(val feed: MusicHomeFeed?, val local: LocalHomeData?)

    private fun key(context: Context, source: MusicSource) = Key(
        source, MeloXMusicProviders.catalogScope(context, source),
        if (source == MusicSource.Local) LocalLibraryRevision.revision.value else 0L,
    )

    private data class ScriptKey(val id: String, val revision: Long, val preferred: MusicSource)
    private data class PluginKey(val source: SourceId, val generation: Long)
    private val options = SharedLoad<ScriptKey, List<LxCatalog>>(scope, 3, 90_000)
    private val plugins = SharedLoad<PluginKey, MusicHomeFeed>(scope, 2, 20_000)

    suspend fun scriptOptions(context: Context, id: String, refresh: Boolean): List<LxCatalog> =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            check(ThirdPartyMusicSourceConsentStore.enabled(app))
            val key = ScriptKey(id, LxUserSourceStore.changes.value, MusicProviderSelectionStore.selectedSource(app))
            options.get(key, refresh) {
                bounded {
                    val runtime = lxRuntime(app, id)
                    listOf(MusicSource.QQMusic to "tx", MusicSource.Netease to "wy",
                        MusicSource.KugouLite to "kg", MusicSource.Kuwo to "kw")
                        .filter { (_, code) -> runtime.supportsSource(code) && runtime.supportsAction(code, "musicUrl") }
                        .map { (source, code) -> LxCatalog(source, code, runtime.declaresSearch(code), runtime.declaresRecommendations(code)) }
                        .sortedWith(compareByDescending<LxCatalog> { it.recommends }
                            .thenByDescending { it.direct }.thenByDescending { it.source == key.preferred })
                }
            }
        }

    suspend fun pluginHome(
        registry: MusicProviderRegistry, provider: MusicProvider, generation: Long, refresh: Boolean,
    ): MusicHomeFeed {
        fun checkActive() {
            check(registry.generation == generation && registry[provider.sourceId] === provider &&
                provider.supports(MusicCapability.HomeRecommendations)) { "音源已更新或停用" }
        }
        checkActive()
        val result = plugins.get(PluginKey(provider.sourceId, generation), refresh) {
            bounded {
                checkActive()
                val feed = (provider as HomeFeedCapability).homeFeed(30, 30, 30)
                checkActive()
                feed
            }
        }
        checkActive()
        return result
    }

    /** Triggered by an explicit service choice. Never load dormant plugins or initiate playback. */
    fun selectCurrent(context: Context) { prepareLaunch(context, debounce = true) }

    @Synchronized
    fun prepareLaunch(context: Context, debounce: Boolean = false): Job {
        val app = context.applicationContext
        warmup?.cancel()
        val task = scope.launch {
            if (debounce) delay(95)
            val sourceRevision = MusicProviderSelectionStore.changes.value
            val scriptRevision = LxUserSourceStore.changes.value
            fun current() = sourceRevision == MusicProviderSelectionStore.changes.value &&
                scriptRevision == LxUserSourceStore.changes.value
            try {
                val selected = MusicProviderSelectionStore.selectedSourceId(app)
                val script = LxUserSourceStore.exclusiveId(app)
                val source = if (script == null) selected.builtIn else {
                    val choices = scriptOptions(app, script, false)
                    val code = LxUserSourceStore.catalog(app, script)
                    (choices.firstOrNull { it.code == code } ?: choices.firstOrNull())?.source ?: return@launch
                }
                if (!current()) return@launch
                val urls = if (source == MusicSource.Netease) {
                    val cookie = NeteaseSessionStore.readCookie(app)
                    if (script == null && NeteaseSessionStore.containsMusicU(cookie)) NeteaseFavoriteState.refresh(app)
                    val content = cloud(app, cookie, MeloXSettingsRuntime.musicArea, MeloXSettingsRuntime.podcastsEnabled)
                    content.tailoredSongs.take(2).map { it.artworkUrl } +
                        content.playlists.take(3).map { it.coverUrl } + content.newSongs.take(2).map { it.artworkUrl }
                } else {
                    if (script == null && source == MusicSource.QQMusic) {
                        QQMusicFavorites.refresh(app, QQMusicFavorites.account(app))
                    }
                    val feed = if (source == null) {
                        val registry = MeloXMusicProviders.create(app)
                        val provider = registry[selected] ?: return@launch
                        if (provider !is HomeFeedCapability ||
                            !provider.supports(MusicCapability.HomeRecommendations)) return@launch
                        pluginHome(registry, provider, registry.generation, false)
                    } else catalog(app, source).feed ?: return@launch
                    feed.newSongs.take(2).map { it.artworkUrl } + feed.recommendedPlaylists.take(3).map { it.artworkUrl }
                }
                val size = (app.resources.displayMetrics.widthPixels * .7f).toInt().coerceIn(192, 720)
                for (url in urls.filterNotNull().filter { it.isNotBlank() }.distinct().take(4)) {
                    ensureActive()
                    if (!current()) break
                    app.imageLoader.execute(ImageRequest.Builder(app).data(url).size(size).build())
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Nothing is cached on failure. Foreground requests can retry normally.
            }
        }
        warmup = task
        return task
    }

    private suspend fun <T : Any> bounded(load: suspend () -> T): T =
        withTimeoutOrNull(18_000L) { requests.withPermit { load() } }
            ?: throw IOException("音乐服务响应较慢，请稍后重试")

    suspend fun catalog(context: Context, source: MusicSource, refresh: Boolean = false): Catalog =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val key = key(app, source)
            val result = catalogs.get(key, refresh) {
                bounded {
                    val provider = MeloXMusicProviders.create(app).require(source)
                    val feed = (provider as? HomeFeedCapability)?.homeFeed(12, 16, 10)
                    val local = if (source == MusicSource.Local) loadLocalHomeData(provider) else null
                    if (source != MusicSource.Local && source != MusicSource.Kuwo && feed == MusicHomeFeed()) {
                        throw IOException("音乐服务暂未返回内容，请稍后重试")
                    }
                    if (key != key(app, source)) throw IOException("音乐资料已变更，请刷新")
                    Catalog(feed, local)
                }
            }
            if (key != key(app, source)) throw IOException("音乐资料已变更，请刷新")
            result
        }

    suspend fun suggested(context: Context, source: MusicSource): MusicHomeFeed? = withContext(Dispatchers.IO) {
        catalogs.peek(key(context, source))?.feed
    }

    fun cloudKey(cookie: String, area: String, podcasts: Boolean): String {
        val tag = java.security.MessageDigest.getInstance("SHA-256").digest(cookie.toByteArray())
        return android.util.Base64.encodeToString(tag, 11) + "_${area}_$podcasts"
    }

    suspend fun cloud(
        context: Context, cookie: String, area: String, podcasts: Boolean, refresh: Boolean = false,
    ): NeteaseHomeContent = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val key = cloudKey(cookie, area, podcasts)
        val result = netease.get(key, refresh) {
            bounded {
                val owner = NeteaseSessionStore.historyOwner(app)?.first?.toLongOrNull()
                val page = NeteaseLibraryClient({ cookie }).homeContent(
                    area = area, userId = owner, podcastsEnabled = podcasts, refresh = refresh,
                )
                if (NeteaseSessionStore.readCookie(app) != cookie) throw IOException("登录信息已更改")
                if (page == NeteaseHomeContent(emptyList(), emptyList())) throw IOException("首页暂时没有内容，请重试")
                try { NeteaseLibraryCache(app).saveHomeContent(key, page) } catch (_: IOException) { }
                page
            }
        }
        if (NeteaseSessionStore.readCookie(app) != cookie) throw IOException("登录信息已更改")
        result
    }

    fun trim() {
        catalogs.trim()
        netease.trim()
        options.trim()
        plugins.trim()
    }
}
