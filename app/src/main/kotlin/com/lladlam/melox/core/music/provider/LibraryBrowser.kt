package com.lladlam.melox.core.music.provider

import android.content.Context
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.library.NeteaseLibraryClient
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.network.NeteaseCollectionDetailsClient
import com.lladlam.melox.core.network.NeteaseSearchClient
import com.lladlam.melox.core.provider.local.LocalProvider
import com.lladlam.melox.core.provider.qqmusic.QQMusicProvider
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class LibraryKind { Songs, Albums, Playlists, Artists }

/** A result is only useful when this service can also open the detail page. */
internal fun searchCatalogKinds(provider: MusicProvider?, direct: Boolean = false): List<LibraryKind> = buildList {
    add(LibraryKind.Songs)
    if (provider == null || direct) return@buildList
    val cloud = provider.sourceId.builtIn == MusicSource.Netease
    if (!cloud && provider !is CatalogSearchCapability) return@buildList
    if (cloud || provider is AlbumCapability) add(LibraryKind.Albums)
    if (cloud || provider is PlaylistCapability) add(LibraryKind.Playlists)
    if (cloud || provider is ArtistCapability) add(LibraryKind.Artists)
}

internal sealed interface LibraryFolder {
    val id: MusicResourceId
    val title: String
    val artwork: String?
    val subtitle: String?

    data class Album(val album: MusicAlbumSummary) : LibraryFolder {
        override val id get() = album.id
        override val title get() = album.title
        override val artwork get() = album.artworkUrl
        override val subtitle get() = album.artists.joinToString(" / ") { it.name }.ifBlank { null }
    }
    data class Artist(val artist: MusicArtistSummary) : LibraryFolder {
        override val id get() = artist.id
        override val title get() = artist.name
        override val artwork get() = artist.artworkUrl
        override val subtitle get() = artist.songCount?.let { "$it 首" }
    }
    data class Playlist(val playlist: MusicPlaylistSummary) : LibraryFolder {
        override val id get() = playlist.id
        override val title get() = playlist.title
        override val artwork get() = playlist.artworkUrl
        override val subtitle get() = playlist.creatorName?.takeIf { it.isNotBlank() }
            ?: playlist.trackCount?.let { "$it 首" }
    }
}

internal data class LibrarySlice(
    val tracks: List<MusicTrack> = emptyList(),
    val folders: List<LibraryFolder> = emptyList(),
    val more: Boolean = false,
    val derivedFromSongs: Boolean = false,
) {
    fun append(next: LibrarySlice): LibrarySlice {
        val songs = (tracks + next.tracks).distinctBy { it.id }
        val groups = (folders + next.folders).distinctBy { it.id }
        // Providers that ignore page numbers must not produce infinite "more" buttons.
        return copy(tracks = songs, folders = groups,
            more = next.more && (songs.size > tracks.size || groups.size > folders.size))
    }
}

/** Read-only adapter over the same provider capabilities used by the handheld library.
 * Never enumerate the contents of every playlist just to render a first screen. */
internal suspend fun readLibrarySlice(
    context: Context, provider: MusicProvider, kind: LibraryKind,
    folder: LibraryFolder?, page: Int, size: Int,
): LibrarySlice = withContext(Dispatchers.IO) {
    require(page > 0 && size in 1..500)
    val source = provider.sourceId
    if (folder != null && folder.id.sourceId != source) throw IOException("音乐服务已变更")
    val result = when {
        source.builtIn == MusicSource.Netease -> readCloudSlice(context, kind, folder, page, size)
        folder is LibraryFolder.Album && provider is AlbumCapability -> {
            val data = provider.albumDetail(folder.album, page, size)
            LibrarySlice(data.tracks, more = data.hasMore ?: (data.tracks.size >= size))
        }
        folder is LibraryFolder.Artist && provider is ArtistCapability -> {
            val data = provider.artistDetail(folder.artist, page, size)
            LibrarySlice(data.tracks, more = data.hasMore ?: (data.tracks.size >= size))
        }
        folder is LibraryFolder.Playlist && provider is LocalProvider -> {
            val data = provider.playlistWindow(folder.playlist, page, size)
            LibrarySlice(data.items, more = data.hasMore)
        }
        folder is LibraryFolder.Playlist && provider is PlaylistCapability -> {
            val data = provider.playlistDetail(folder.playlist, page, size)
            LibrarySlice(data.tracks, more = data.hasMore ?: (data.tracks.size >= size))
        }
        folder != null -> throw IOException("该音乐服务未提供此类详情")
        kind == LibraryKind.Playlists && provider is UserLibraryCapability -> {
            val data = provider.userPlaylists(page, size)
            LibrarySlice(folders = data.items.map(LibraryFolder::Playlist), more = data.hasMore)
        }
        kind == LibraryKind.Playlists && provider is PlaylistCatalogCapability -> {
            val data = provider.playlists(page, size)
            LibrarySlice(folders = data.items.map(LibraryFolder::Playlist), more = data.hasMore)
        }
        kind == LibraryKind.Albums && provider is LibraryCollectionCapability && provider is AlbumCapability -> {
            val data = provider.savedAlbums(page, size)
            LibrarySlice(folders = data.items.map(LibraryFolder::Album), more = data.hasMore)
        }
        kind == LibraryKind.Artists && provider is LibraryCollectionCapability && provider is ArtistCapability -> {
            val data = provider.followedArtists(page, size)
            LibrarySlice(folders = data.items.map(LibraryFolder::Artist), more = data.hasMore)
        }
        kind == LibraryKind.Playlists -> LibrarySlice()
        else -> {
            val songs = readSongPage(provider, page, size)
            when {
                kind == LibraryKind.Songs -> songs
                kind == LibraryKind.Albums && provider is AlbumCapability -> {
                    val items = songs.tracks.mapNotNull { song ->
                        val album = song.album ?: return@mapNotNull null
                        val id = album.id ?: return@mapNotNull null
                        LibraryFolder.Album(MusicAlbumSummary(id, album.name, album.artworkUrl ?: song.artworkUrl, song.artists))
                    }
                    LibrarySlice(folders = items, more = songs.more, derivedFromSongs = true)
                }
                kind == LibraryKind.Artists && provider is ArtistCapability -> {
                    val items = songs.tracks.flatMap { song -> song.artists.mapNotNull { artist ->
                        artist.id?.let { LibraryFolder.Artist(MusicArtistSummary(it, artist.name)) }
                    } }
                    LibrarySlice(folders = items, more = songs.more, derivedFromSongs = true)
                }
                else -> LibrarySlice()
            }
        }
    }
    val tracks = result.tracks.filter { it.id.sourceId == source }.distinctBy { it.id }
    val groups = result.folders.filter { it.id.sourceId == source }.distinctBy { it.id }
    result.copy(tracks = tracks, folders = groups, more = result.more && (tracks.isNotEmpty() || groups.isNotEmpty()))
}

private suspend fun readSongPage(provider: MusicProvider, page: Int, size: Int): LibrarySlice {
    if (provider is QQMusicProvider) {
        val liked = provider.likedPlaylist(MeloXUnifiedFavorites::isLikedPlaylist) ?: return LibrarySlice()
        val data = provider.playlistDetail(liked, page, size)
        return LibrarySlice(data.tracks, more = data.hasMore ?: (data.tracks.size >= size))
    }
    if (provider is LocalAggregationCapability) {
        val result = provider.aggregationTracks(page, size)
        return LibrarySlice(result.items, more = result.hasMore)
    }
    if (provider is UserLibraryCapability && provider is PlaylistCapability) {
        val liked = provider.userPlaylists(1, 64).items.firstOrNull { MeloXUnifiedFavorites.isLikedPlaylist(it.title) }
            ?: return LibrarySlice()
        val data = provider.playlistDetail(liked, page, size)
        return LibrarySlice(data.tracks, more = data.hasMore ?: (data.tracks.size >= size))
    }
    return LibrarySlice()
}

private suspend fun readCloudSlice(
    context: Context, kind: LibraryKind, folder: LibraryFolder?, page: Int, size: Int,
): LibrarySlice {
    val cookie = NeteaseSessionStore.readCookie(context)
    val library = NeteaseLibraryClient(cookieProvider = { cookie })
    val details = NeteaseCollectionDetailsClient(cookieProvider = { cookie })
    val offset = ((page - 1L) * size).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    if (folder != null) {
        val id = folder.id.value.toLongOrNull() ?: throw IOException("无效的资源标识")
        val songs = when (folder) {
            is LibraryFolder.Playlist -> library.playlistDetail(id).songs
            is LibraryFolder.Album -> details.albumDetail(id).songs
            is LibraryFolder.Artist -> details.artistSongs(id, size, offset)
        }
        return LibrarySlice(songs.map(MeloXUnifiedFavorites::fromNetease), more = folder is LibraryFolder.Artist && songs.size >= size)
    }
    if (!NeteaseSessionStore.containsMusicU(cookie)) return LibrarySlice()
    fun accountId() = NeteaseSessionStore.historyOwner(context)?.first?.toLongOrNull()
    return when (kind) {
        LibraryKind.Songs, LibraryKind.Playlists -> {
            val user = accountId() ?: NeteaseSearchClient(cookieProvider = { cookie }).accountProfile().userId
            if (kind == LibraryKind.Songs) {
                val ids = library.likedSongIdsBlocking(user)
                val slice = ids.drop(offset).take(size)
                val songs = slice.chunked(100).flatMap { library.songDetailsBlocking(it) }.associateBy { it.id }
                LibrarySlice(slice.mapNotNull { songs[it] }.map(MeloXUnifiedFavorites::fromNetease),
                    more = offset.toLong() + size < ids.size)
            } else {
                val groups = library.userPlaylistsBlocking(user).map { item ->
                    LibraryFolder.Playlist(MusicPlaylistSummary(MusicResourceId(MusicSource.Netease, item.id.toString()),
                        item.name, item.coverUrl, item.creatorName, trackCount = item.trackCount))
                }
                LibrarySlice(folders = groups)
            }
        }
        LibraryKind.Artists -> {
            val data = details.followedArtists(size, offset)
            LibrarySlice(folders = data.map(LibraryFolder::Artist), more = data.size >= size)
        }
        LibraryKind.Albums -> {
            val data = details.savedAlbums(size, offset)
            LibrarySlice(folders = data.map {
                LibraryFolder.Album(MusicAlbumSummary(MusicResourceId(MusicSource.Netease, it.id.toString()),
                    it.name, it.artworkUrl, listOf(MusicArtistRef(name = it.artistText)), it.releaseDate))
            }, more = data.size >= size)
        }
    }
}
