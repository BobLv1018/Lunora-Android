package com.lladlam.melox.ui.tv

import android.content.Context
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.network.MeloXSearchKind
import com.lladlam.melox.core.network.NeteaseUniversalSearchClient
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.*
import com.lladlam.melox.ui.discovery.DiscoveryTrack
import com.lladlam.melox.ui.discovery.ServicePreparation
import com.lladlam.melox.ui.search.LxCatalog
import com.lladlam.melox.ui.search.lxRuntime
import com.lladlam.melox.ui.search.parseLxResults
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.sonify.toMusicTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

internal enum class TvSection(val label: String) {
    Home("推荐"), Library("音乐库"), Search("搜索"), Queue("播放队列"),
    History("播放历史"), Services("音乐服务"), Settings("设置"),
}

internal typealias TvShelf = LibrarySlice

internal data class TvRequest(
    val source: SourceId,
    val script: String?,
    val catalog: LxCatalog?,
    val section: TvSection,
    val query: String,
    val folder: LibraryFolder?,
    val kind: LibraryKind,
    val cloudHistory: Boolean = false,
    val historyScope: com.lladlam.melox.playback.HistoryScope? = null,
)

private suspend fun cloudSearch(context: Context, query: String, kind: LibraryKind, size: Int): TvShelf {
    val type = when (kind) {
        LibraryKind.Albums -> MeloXSearchKind.Albums
        LibraryKind.Playlists -> MeloXSearchKind.Playlists
        LibraryKind.Artists -> MeloXSearchKind.Artists
        LibraryKind.Songs -> return TvShelf()
    }
    val client = NeteaseUniversalSearchClient(cookieProvider = { NeteaseSessionStore.readCookie(context) })
    val items = client.searchMedia(query, type, size).distinctBy { it.id }
    return TvShelf(folders = items.map { row ->
        val id = MusicResourceId(MusicSource.Netease, row.id.toString())
        when (kind) {
            LibraryKind.Albums -> LibraryFolder.Album(MusicAlbumSummary(id, row.title, row.artworkUrl,
                artists = listOfNotNull(row.subtitle.takeIf { it.isNotBlank() }?.let { MusicArtistRef(name = it) })))
            LibraryKind.Playlists -> LibraryFolder.Playlist(MusicPlaylistSummary(id, row.title, row.artworkUrl,
                creatorName = row.subtitle, trackCount = row.trackCount))
            LibraryKind.Artists -> LibraryFolder.Artist(MusicArtistSummary(id, row.title, row.artworkUrl))
            LibraryKind.Songs -> error("Unexpected search kind")
        }
    })
}

internal suspend fun loadTvShelf(context: Context, request: TvRequest, page: Int, force: Boolean): TvShelf =
    withContext(Dispatchers.IO) {
        val (id, script, catalog, section, query, folder, kind) = request
        if (section == TvSection.History) {
            val history = com.lladlam.melox.playback.PlaybackHistory
            val account = request.historyScope ?: return@withContext TvShelf()
            val records = if (request.cloudHistory && history.supportsCloud(account.source))
                history.cloud(context, account) else history.read(context, account)
            return@withContext TvShelf(records.map { it.track }
                .filter { it.id.sourceId == account.source }.distinctBy { it.id })
        }
        if (script != null && catalog == null) throw IOException("音源暂时不可用")
        val selected = catalog?.source?.let(SourceId::fromBuiltIn) ?: id
        val source = selected.builtIn
        val registry = MeloXMusicProviders.create(context)
        val provider = registry.require(selected)
        val size = 48
        if (folder != null || section == TvSection.Library) {
            return@withContext readLibrarySlice(context, provider, kind, folder, page,
                if (source == MusicSource.Local) 200 else size)
        }
        if (section == TvSection.Search) {
            if (query.isBlank()) return@withContext TvShelf()
            if (script != null && catalog?.direct == true) {
                val raw = lxRuntime(context, script).callAction("search", mapOf("source" to catalog.code,
                    "keyword" to query, "query" to query, "page" to page, "limit" to size))
                val tracks = parseLxResults(raw.toString(), catalog.source)
                return@withContext TvShelf(tracks, more = tracks.size >= size)
            }
        if (kind != LibraryKind.Songs && source == MusicSource.Netease) {
            return@withContext cloudSearch(context, query, kind, size)
        }
        if (kind != LibraryKind.Songs && provider is CatalogSearchCapability) {
            fun <T> entries(result: MusicPage<T>, folderOf: (T) -> LibraryFolder): TvShelf {
                val valid = result.items.map(folderOf).filter { it.id.sourceId == selected }.distinctBy { it.id }
                return TvShelf(folders = valid, more = result.hasMore && valid.isNotEmpty())
            }
            when (kind) {
                LibraryKind.Albums -> return@withContext entries(provider.searchAlbums(query, page, size), LibraryFolder::Album)
                LibraryKind.Playlists -> return@withContext entries(provider.searchPlaylists(query, page, size), LibraryFolder::Playlist)
                LibraryKind.Artists -> return@withContext entries(provider.searchArtists(query, page, size), LibraryFolder::Artist)
                LibraryKind.Songs -> Unit
            }
        }
        val result = (provider as? SearchCapability)?.searchSongs(query, page, size)
                ?: throw IOException("此服务不支持搜索")
            return@withContext TvShelf(result.items.filter { it.id.sourceId == selected }, more = result.hasMore)
        }
        if (script != null && catalog != null && section == TvSection.Home) {
            val runtime = lxRuntime(context, script)
            if (runtime.declaresRecommendations(catalog.code)) {
                val raw = runtime.callAction("recommend", mapOf("source" to catalog.code, "page" to 1, "limit" to size))
                val songs = parseLxResults(raw.toString(), catalog.source)
                if (songs.isNotEmpty()) return@withContext TvShelf(songs.distinctBy { it.id })
            }
        }
        if (source == MusicSource.Netease) {
            val data = ServicePreparation.cloud(context, NeteaseSessionStore.readCookie(context),
                MeloXSettingsRuntime.musicArea, MeloXSettingsRuntime.podcastsEnabled, force)
            val songs = (data.tailoredSongs + data.newSongs + data.recentlyTrending + data.regionalSongs)
                .distinctBy { it.id }.mapNotNull { DiscoveryTrack.Netease(it).toMusicTrack() }
            val lists = (data.personalPlaylists + data.playlists + data.chartPlaylists + data.radarPlaylists)
                .distinctBy { it.id }.map { entry ->
                    MusicPlaylistSummary(MusicResourceId(source, entry.id.toString()), entry.name,
                        entry.coverUrl, entry.creatorName, trackCount = entry.trackCount)
                }
            return@withContext TvShelf(songs, lists.map(LibraryFolder::Playlist))
        }
        if (source == MusicSource.Local && section == TvSection.Home && provider is LocalAggregationCapability) {
            val local = provider.aggregationTracks(page, size)
            // A short shelf of saved playlists; the full list stays under Library.
            val lists = if (page == 1 && provider is CatalogSearchCapability)
                provider.searchPlaylists("", 1, 16).items else emptyList()
            return@withContext TvShelf(local.items, lists.map(LibraryFolder::Playlist), more = local.hasMore)
        }
        val catalogPage = source?.let { ServicePreparation.catalog(context, it, force) }
        val feed = if (source == null) {
            ServicePreparation.pluginHome(registry, provider, registry.generation, force)
        } else catalogPage?.feed
        val tracks = feed?.let { it.newSongs + it.rankings.flatMap { ranking -> ranking.previewTracks } }.orEmpty()
        val lists = catalogPage?.local?.playlists.orEmpty() + feed?.recommendedPlaylists.orEmpty()
        TvShelf(tracks.distinctBy { it.id }, lists.distinctBy { it.id }.map(LibraryFolder::Playlist))
    }
