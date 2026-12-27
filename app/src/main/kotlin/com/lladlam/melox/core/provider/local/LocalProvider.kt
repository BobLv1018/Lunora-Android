package com.lladlam.melox.core.provider.local

import android.content.Context
import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.music.model.MusicAlbumRef
import com.lladlam.melox.core.music.model.MusicArtistRef
import com.lladlam.melox.core.music.model.MusicPage
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.model.PlaybackResolution
import com.lladlam.melox.core.music.model.ProviderTrackMetadata
import com.lladlam.melox.core.music.provider.MeloXUnifiedFavorites
import com.lladlam.melox.core.music.provider.MusicCapability
import com.lladlam.melox.core.music.provider.MusicProvider
import com.lladlam.melox.core.music.provider.LocalAggregationCapability
import com.lladlam.melox.core.music.provider.PlaybackCapability
import com.lladlam.melox.core.music.provider.SearchCapability
import com.lladlam.melox.core.music.provider.FavoriteStateCapability
import com.lladlam.melox.core.music.provider.PlaylistCapability
import com.lladlam.melox.core.music.provider.PlaylistWriteCapability
import com.lladlam.melox.core.music.provider.PlaylistSyncCapability
import com.lladlam.melox.core.music.provider.LyricsCapability
import com.lladlam.melox.core.plugin.PluginMusicProvider
import com.lladlam.melox.core.lyrics.AmlldbLyricsClient
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.music.model.MusicAccountSummary
import com.lladlam.melox.core.music.model.MusicAlbumDetail
import com.lladlam.melox.core.music.model.MusicAlbumSummary
import com.lladlam.melox.core.music.model.MusicArtistDetail
import com.lladlam.melox.core.music.model.MusicArtistSummary
import com.lladlam.melox.core.music.model.MusicHomeFeed
import com.lladlam.melox.core.music.model.MusicPlaylistDetail
import com.lladlam.melox.core.music.model.MusicPlaylistSummary
import com.lladlam.melox.core.music.provider.AlbumCapability
import com.lladlam.melox.core.music.provider.ArtistCapability
import com.lladlam.melox.core.music.provider.CatalogSearchCapability
import com.lladlam.melox.core.music.provider.HomeFeedCapability
import com.lladlam.melox.core.music.provider.LibraryCollectionCapability
import com.lladlam.melox.core.music.provider.UserLibraryCapability
import java.util.UUID

class LocalProvider(context: Context) : MusicProvider, SearchCapability, PlaybackCapability,
    LocalAggregationCapability, FavoriteStateCapability, PlaylistCapability, PlaylistWriteCapability, PlaylistSyncCapability, LyricsCapability,
    HomeFeedCapability, UserLibraryCapability, CatalogSearchCapability, AlbumCapability, ArtistCapability,
    LibraryCollectionCapability {
    private val repository = LocalMusicRepository(context)
    private val appContext = context.applicationContext
    private val isUnifiedFavorites: (MusicPlaylistSummary) -> Boolean = { playlist ->
        playlist.id.sourceId.builtIn == MusicSource.Local && playlist.id.value == MeloXUnifiedFavorites.PlaylistId
    }

    override val source: MusicSource = MusicSource.Local
    override val displayName: String = source.displayName
    override val capabilities: Set<MusicCapability> = setOf(
        MusicCapability.Search,
        MusicCapability.Playback,
        MusicCapability.Library,
        MusicCapability.Playlists,
        MusicCapability.PlaylistWrite,
        MusicCapability.Favorites,
        MusicCapability.Lyrics,
        MusicCapability.Albums,
        MusicCapability.Artists,
        MusicCapability.HomeRecommendations,
    )

    override suspend fun searchSongs(query: String, page: Int, pageSize: Int): MusicPage<MusicTrack> {
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceAtLeast(1)
        val binding = LegacyLocalPlugin.search
        val plugin = LegacyLocalPlugin.provider(appContext, binding, MusicCapability.Search)
        if (plugin != null) {
            LegacyLocalPlugin.readOrFallback {
                val result = LegacyLocalPlugin.searchPage(safePage, safeSize) { index, size ->
                    check(LegacyLocalPlugin.provider(appContext, binding, MusicCapability.Search) === plugin)
                    plugin.searchSongs(query.trim(), index, size)
                }
                val indexed = repository.tracksByKey()
                val items = result.items.map { requireNotNull(indexed[it.value]).toMusicTrack() }
                check(LegacyLocalPlugin.provider(appContext, binding, MusicCapability.Search) === plugin)
                MusicPage(items, result.page, result.pageSize, result.total, result.hasMore)
            }?.let { return it }
        }
        val normalized = query.trim()
        val rows = repository.tracks()
        val matches = if (normalized.isEmpty()) rows else rows.filter { it.matchesSearch(normalized) }
        return mappedLocalPage(matches, safePage, safeSize) { it.toMusicTrack() }
    }

    override suspend fun aggregationTracks(page: Int, pageSize: Int): MusicPage<MusicTrack> =
        searchSongs("", page, pageSize)

    internal fun availableHistory(history: List<MusicTrack>): List<MusicTrack> {
        val records = repository.tracksByKey()
        return history.mapNotNull { records[it.id.value]?.toMusicTrack() }
    }

    override suspend fun resolvePlayback(track: MusicTrack, quality: AudioQualityTier): PlaybackResolution {
        val metadata = track.providerMetadata as? ProviderTrackMetadata.Local
            ?: repository.track(track.id.value)?.let { ProviderTrackMetadata.Local(it.contentUri, it.fileKey) }
            ?: return PlaybackResolution.Unavailable("本地歌曲记录不存在")
        if (metadata.contentUri.isBlank()) return PlaybackResolution.Unavailable("本地歌曲 URI 为空")
        return PlaybackResolution.Playable(
            url = metadata.contentUri,
            requestedQuality = quality,
            actualQuality = quality,
        )
    }

    override suspend fun setFavorite(track: MusicTrack, favorite: Boolean) {
        val plugin = favoritePlugin(track)
        if (plugin == null) {
            repository.setFavorite(track.id.value, favorite)
        } else {
            // A failed response can arrive after the shared index has accepted the write.
            plugin.setFavorite(track.copy(id = MusicResourceId(plugin.sourceId, track.id.value)), favorite)
        }
    }

    override suspend fun isFavorite(track: MusicTrack): Boolean {
        val plugin = favoritePlugin(track)
        if (plugin != null) {
            LegacyLocalPlugin.readOrFallback {
                val value = plugin.isFavorite(track.copy(id = MusicResourceId(plugin.sourceId, track.id.value)))
                check(favoritePlugin(track) === plugin)
                value
            }?.let { return it }
        }
        return repository.track(track.id.value)?.isFavorite == true
    }

    private fun favoritePlugin(track: MusicTrack) = LegacyLocalPlugin.favorites.let { binding ->
        if (track.id.sourceId.builtIn != source || !binding.accepts(track.id.value)) null
        else LegacyLocalPlugin.provider(appContext, binding, MusicCapability.Favorites)
    }

    override suspend fun lyrics(track: MusicTrack): LyricsDocument {
        val local = repository.track(track.id.value) ?: return LyricsDocument(emptyList())
        if (local.lyricsEdited) return local.cachedLyrics ?: LyricsDocument(emptyList())
        local.cachedLyrics?.let { cached ->
            val binding = LegacyLocalPlugin.lyrics
            if (track.id.sourceId.builtIn == source && binding.accepts(track.id.value)) {
                val plugin = LegacyLocalPlugin.provider(appContext, binding, MusicCapability.Lyrics)
                if (plugin != null) {
                    LegacyLocalPlugin.readOrFallback {
                        val wire = plugin.lyrics(track.copy(id = MusicResourceId(plugin.sourceId, track.id.value)))
                        check(LegacyLocalPlugin.provider(appContext, binding, MusicCapability.Lyrics) === plugin)
                        LegacyLocalPlugin.restoreLyricMetadata(wire, cached)
                    }?.let { return it }
                }
            }
            return cached
        }
        val id = local.recognizedNeteaseId
            ?: return LyricsDocument(emptyList())
        val document = AmlldbLyricsClient().lyrics(id)
        if (document.lines.isNotEmpty() && repository.updateLyrics(local, document)) return document
        val current = repository.track(local.fileKey)
        return if (current != null && current.matchesFileSnapshot(local) && current.recognizedNeteaseId == id) {
            current.cachedLyrics ?: document
        } else LyricsDocument(emptyList())
    }

    // A scan directory is a read-only projection. It must never be offered
    // to an Add to playlist action or silently turned into a saved playlist.
    private fun customPlaylists() =
        repository.playlists().filterNot { it.id == MeloXUnifiedFavorites.PlaylistId }

    override suspend fun writablePlaylists(page: Int, pageSize: Int): MusicPage<MusicPlaylistSummary> =
        playlistPage(customPlaylists(), page, pageSize)

    private fun playlistPage(lists: List<LocalPlaylist>, page: Int, size: Int): MusicPage<MusicPlaylistSummary> {
        val indexed = repository.tracksByKey()
        return mappedLocalPage(lists, page, size) { list ->
            val artwork = list.trackKeys.firstNotNullOfOrNull { key -> indexed[key]?.localArtworkSource() }
            MusicPlaylistSummary(
                id = MusicResourceId(source, list.id),
                title = list.name,
                trackCount = list.trackKeys.size,
                artworkUrl = artwork,
                isEditable = !list.id.startsWith(SCAN_FOLDER_PREFIX),
            )
        }
    }

    private fun checkWritable(playlist: MusicPlaylistSummary) {
        require(playlist.id.sourceId.builtIn == source && !playlist.id.value.startsWith(SCAN_FOLDER_PREFIX)) {
            "扫描目录仅供浏览，请新建歌单后再编辑"
        }
    }

    override suspend fun playlistDetail(
        playlist: MusicPlaylistSummary,
        page: Int,
        pageSize: Int,
    ): MusicPlaylistDetail {
        if (isUnifiedFavorites(playlist)) {
            val tracks = MeloXUnifiedFavorites.tracks(appContext)
            return MusicPlaylistDetail(
                playlist.copy(trackCount = tracks.size),
                tracks,
                tracks.size.toLong(),
            )
        }
        val binding = LegacyLocalPlugin.playlists
        val plugin = LegacyLocalPlugin.provider(appContext, binding, MusicCapability.Playlists)
        if (plugin != null && playlist.id.sourceId.builtIn == source) {
            LegacyLocalPlugin.readOrFallback {
                // Legacy callers expect the entire playlist regardless of the requested page.
                val target = playlist.copy(id = MusicResourceId(binding.source, playlist.id.value))
                val result = LegacyLocalPlugin.window(1, 1000, { index, size ->
                    val detail = plugin.playlistDetail(target, index, size)
                    check(requireNotNull(detail.total) <= 1000)
                    MusicPage(detail.tracks, index, size, detail.total, requireNotNull(detail.hasMore))
                }) { track ->
                    check(track.id.sourceId == binding.source)
                    track.id.value
                }
                val tracks = repository.playlistRecords(playlist.id.value)
                // Preserve duplicate members and order from older local playlists.
                check(result.items == tracks.map(LocalTrackRecord::fileKey))
                check(LegacyLocalPlugin.provider(appContext, binding, MusicCapability.Playlists) === plugin)
                MusicPlaylistDetail(playlist.copy(trackCount = tracks.size), tracks.map { it.toMusicTrack() }, tracks.size.toLong())
            }?.let { return it }
        }
        val tracks = repository.playlistRecords(playlist.id.value).map { it.toMusicTrack() }
        return MusicPlaylistDetail(playlist.copy(trackCount = tracks.size), tracks, tracks.size.toLong())
    }

    // Keep the legacy full-detail contract for play-all. Browsers can request
    // one window and avoid allocating all artist/album objects on each scroll.
    internal suspend fun playlistWindow(
        playlist: MusicPlaylistSummary, page: Int, pageSize: Int,
    ): MusicPage<MusicTrack> {
        if (isUnifiedFavorites(playlist)) return localPage(MeloXUnifiedFavorites.tracks(appContext), page, pageSize)
        return mappedLocalPage(repository.playlistRecords(playlist.id.value), page, pageSize) { it.toMusicTrack() }
    }

    private fun playlistPlugin(playlist: MusicPlaylistSummary, capability: MusicCapability): PluginMusicProvider? {
        if (playlist.id.sourceId.builtIn != source || isUnifiedFavorites(playlist)) return null
        return LegacyLocalPlugin.provider(appContext, LegacyLocalPlugin.playlists, capability)
    }

    private fun MusicPlaylistSummary.forPlugin(plugin: PluginMusicProvider) =
        copy(id = MusicResourceId(plugin.sourceId, id.value), isEditable = true)

    override suspend fun addTrackToPlaylist(track: MusicTrack, playlist: MusicPlaylistSummary) {
        checkWritable(playlist)
        if (isUnifiedFavorites(playlist)) {
            MeloXUnifiedFavorites.set(appContext, track, true)
            return
        }
        val plugin = playlistPlugin(playlist, MusicCapability.PlaylistWrite)
        if (plugin != null && track.id.sourceId.builtIn == source &&
            repository.track(track.id.value) != null && repository.playlists().any { it.id == playlist.id.value }) {
            plugin.addTrackToPlaylist(track.copy(id = MusicResourceId(plugin.sourceId, track.id.value)), playlist.forPlugin(plugin))
            return
        }
        repository.transaction {
            val current = repository.playlists().firstOrNull { it.id == playlist.id.value }
                ?: LocalPlaylist(playlist.id.value, playlist.title)
            repository.savePlaylist(current.withTrack(track.id.value))
        }
    }

    override suspend fun createPlaylist(name: String): MusicPlaylistSummary {
        val plugin = LegacyLocalPlugin.provider(appContext, LegacyLocalPlugin.playlists, MusicCapability.PlaylistCreate)
        val title = name.ifBlank { "本地歌单" }
        if (plugin != null && title == title.trim() && title.length <= 4096) {
            val created = plugin.createPlaylist(title)
            return created.copy(id = MusicResourceId(source, created.id.value))
        }
        val playlist = LocalPlaylist(UUID.randomUUID().toString(), title)
        repository.savePlaylist(playlist)
        return MusicPlaylistSummary(MusicResourceId(source, playlist.id), playlist.name, trackCount = 0)
    }

    override val canDeletePlaylists = true

    override suspend fun deletePlaylist(playlist: MusicPlaylistSummary) {
        checkWritable(playlist)
        if (isUnifiedFavorites(playlist)) return
        val plugin = playlistPlugin(playlist, MusicCapability.PlaylistDelete)
        if (plugin != null && repository.playlists().any { it.id == playlist.id.value }) {
            plugin.deletePlaylist(playlist.forPlugin(plugin))
            return
        }
        repository.removePlaylist(playlist.id.value)
    }

    override suspend fun renamePlaylist(playlist: MusicPlaylistSummary, name: String) {
        checkWritable(playlist)
        if (isUnifiedFavorites(playlist)) return
        val plugin = playlistPlugin(playlist, MusicCapability.PlaylistRename)
        if (plugin != null && name.isNotBlank() && name == name.trim() && name.length <= 4096 &&
            repository.playlists().any { it.id == playlist.id.value }) {
            plugin.renamePlaylist(playlist.forPlugin(plugin), name)
            return
        }
        repository.transaction {
            repository.playlists().firstOrNull { it.id == playlist.id.value }?.let {
                repository.savePlaylist(it.copy(name = name.ifBlank { it.name }))
            }
        }
    }

    override suspend fun removeTrackFromPlaylist(track: MusicTrack, playlist: MusicPlaylistSummary) {
        checkWritable(playlist)
        if (isUnifiedFavorites(playlist)) {
            MeloXUnifiedFavorites.set(appContext, track, false)
            return
        }
        val plugin = playlistPlugin(playlist, MusicCapability.PlaylistRemoveMember)
        if (plugin != null && track.id.sourceId.builtIn == source && track.id.value.length <= 1024 &&
            repository.playlists().any { it.id == playlist.id.value }) {
            plugin.removePlaylistMember(playlist.forPlugin(plugin), track.id.value)
            return
        }
        repository.transaction {
            repository.playlists().firstOrNull { it.id == playlist.id.value }?.let {
                repository.savePlaylist(it.copy(trackKeys = it.trackKeys.filterNot { key -> key == track.id.value }))
            }
        }
    }

    override suspend fun reorderPlaylistTrack(playlist: MusicPlaylistSummary, track: MusicTrack, newIndex: Int) {
        checkWritable(playlist)
        if (isUnifiedFavorites(playlist)) {
            MeloXUnifiedFavorites.reorder(appContext, track, newIndex)
            return
        }
        val plugin = playlistPlugin(playlist, MusicCapability.PlaylistReorder)
        if (plugin != null && track.id.sourceId.builtIn == source) {
            val keys = repository.playlists().firstOrNull { it.id == playlist.id.value }?.trackKeys
            if (keys != null && track.id.value in keys && keys.size == keys.toSet().size) {
                val remaining = keys.filterNot { it == track.id.value }
                val index = newIndex.coerceIn(0, remaining.size)
                if (index == keys.indexOf(track.id.value)) return
                val successor = remaining.getOrNull(index)
                val anchor = successor ?: remaining.last()
                plugin.movePlaylistMember(playlist.forPlugin(plugin), track.id.value, anchor, before = successor != null)
                return
            }
        }
        repository.transaction {
            repository.playlists().firstOrNull { it.id == playlist.id.value }?.let {
                val keys = it.trackKeys.toMutableList()
                val from = keys.indexOf(track.id.value)
                if (from < 0) return@transaction
                val moved = keys.removeAt(from)
                keys.add(newIndex.coerceIn(0, keys.size), moved)
                repository.savePlaylist(it.copy(trackKeys = keys))
            }
        }
    }

    // ── 本地资料库：首页 / 音乐库 / 搜索共用的聚合视图 ────────────────────────
    // 本地没有服务端，所以这里把"曲目列表"投影成首页区块、专辑、艺人、
    // 以及音乐库需要的集合。全部按名称稳定排序，分页统一走 `localPage`。

    override suspend fun homeFeed(
        playlistLimit: Int,
        newSongLimit: Int,
        rankingLimit: Int,
    ): MusicHomeFeed {
        val playlists = userPlaylists(1, playlistLimit.coerceIn(1, 100))
            .items
            .take(playlistLimit.coerceAtLeast(0))
        val newest = repository.tracks()
            .sortedWith(compareByDescending<LocalTrackRecord> { it.lastModifiedMs }.thenByDescending { it.fileKey })
            .take(newSongLimit.coerceAtLeast(0))
            .map { it.toMusicTrack() }
        return MusicHomeFeed(
            recommendedPlaylists = playlists,
            newSongs = newest,
            rankings = emptyList(),
        )
    }

    override suspend fun accountSummary(): MusicAccountSummary? = MusicAccountSummary(
        source = MusicSource.Local,
        id = "local",
        displayName = "本地音乐库",
        avatarUrl = null,
        subtitle = "${repository.tracks().size} 首歌 · 完全离线",
    )

    override suspend fun userPlaylists(page: Int, pageSize: Int): MusicPage<MusicPlaylistSummary> =
        playlistPage(customPlaylists() + repository.folderPlaylists(), page, pageSize)

    override suspend fun searchPlaylists(
        query: String,
        page: Int,
        pageSize: Int,
    ): MusicPage<MusicPlaylistSummary> {
        val normalized = localNormalizeQuery(query)
        val matches = customPlaylists()
            .filter { normalized.isEmpty() || it.name.contains(normalized, ignoreCase = true) }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.id }))
        return playlistPage(matches, page, pageSize)
    }

    override suspend fun searchAlbums(
        query: String,
        page: Int,
        pageSize: Int,
    ): MusicPage<MusicAlbumSummary> {
        val normalized = localNormalizeQuery(query)
        val all = repository.albums()
        val matches = if (normalized.isEmpty()) all else all.filter {
            it.name.contains(normalized, ignoreCase = true) || it.artistName.contains(normalized, ignoreCase = true)
        }
        return mappedLocalPage(matches, page, pageSize) { it.toSummary() }
    }

    override suspend fun searchArtists(
        query: String,
        page: Int,
        pageSize: Int,
    ): MusicPage<MusicArtistSummary> {
        val normalized = localNormalizeQuery(query)
        val all = repository.artists()
        val matches = if (normalized.isEmpty()) all else all.filter { it.name.contains(normalized, ignoreCase = true) }
        return mappedLocalPage(matches, page, pageSize) { it.toSummary() }
    }

    override suspend fun albumDetail(
        album: MusicAlbumSummary,
        page: Int,
        pageSize: Int,
    ): MusicAlbumDetail {
        // 重新分组再比 id（而不是反解 id 里的 hex），保证任何一次扫描后都能对上。
        val groups = repository.albums()
        val group = groups.firstOrNull { it.id == album.id }
            ?: groups.firstOrNull {
                it.name.equals(album.title, ignoreCase = true) &&
                    album.artists.any { ref -> ref.name.equals(it.artistName, ignoreCase = true) }
            }
        val records = group?.records.orEmpty()
        val window = localPage(records, page, pageSize)
        return MusicAlbumDetail(
            summary = album.copy(trackCount = records.size.toLong()),
            tracks = window.items.map { it.toMusicTrack() },
            totalTracks = records.size.toLong(),
            hasMore = window.hasMore,
        )
    }

    override suspend fun artistDetail(
        artist: MusicArtistSummary,
        page: Int,
        pageSize: Int,
    ): MusicArtistDetail {
        val groups = repository.artists()
        val group = groups.firstOrNull { it.id == artist.id }
            ?: groups.firstOrNull { it.name.equals(artist.name, ignoreCase = true) }
        val records = group?.records.orEmpty()
        val window = localPage(records, page, pageSize)
        return MusicArtistDetail(
            summary = artist.copy(songCount = records.size.toLong(), albumCount = group?.albumCount?.toLong()),
            tracks = window.items.map { it.toMusicTrack() },
            totalTracks = records.size.toLong(),
            hasMore = window.hasMore,
        )
    }

    /** 本地"我的专辑"= 曲库里出现过的全部专辑（不是网络收藏夹语义）。 */
    override suspend fun savedAlbums(page: Int, pageSize: Int): MusicPage<MusicAlbumSummary> =
        searchAlbums("", page, pageSize)

    override suspend fun followedArtists(page: Int, pageSize: Int): MusicPage<MusicArtistSummary> =
        searchArtists("", page, pageSize)

}

internal fun LocalTrackRecord.toMusicTrack(): MusicTrack = MusicTrack(
        id = MusicResourceId(MusicSource.Local, fileKey),
        title = recognizedTitle ?: title.ifBlank { displayName },
        artists = listOf(MusicArtistRef(name = recognizedArtist ?: artist.ifBlank { "未知歌手" })),
        album = (recognizedAlbum ?: album).takeIf(String::isNotBlank)?.let { MusicAlbumRef(name = it, artworkUrl = recognizedArtworkUrl ?: artworkUri) },
        artworkUrl = recognizedArtworkUrl ?: artworkUri,
        durationMs = durationMs.takeIf { it > 0L },
        availability = com.lladlam.melox.core.music.model.TrackAvailability.Playable,
        providerMetadata = ProviderTrackMetadata.Local(contentUri = contentUri, fileKey = fileKey),
    )
