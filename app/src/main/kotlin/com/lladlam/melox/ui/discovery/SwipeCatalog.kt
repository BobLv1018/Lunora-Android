package com.lladlam.melox.ui.discovery

import android.content.Context
import com.lladlam.melox.core.dailyhistory.accountKeyOf
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.library.NeteaseLibraryClient
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.*
import com.lladlam.melox.core.provider.lxuser.LxUserSourceStore
import com.lladlam.melox.core.provider.local.LocalProvider
import com.lladlam.melox.playback.PlaybackHistory
import com.lladlam.melox.ui.search.LxCatalog
import com.lladlam.melox.ui.search.lxRuntime
import com.lladlam.melox.ui.search.parseLxResults
import com.lladlam.melox.ui.sonify.toMusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

internal data class SwipeBatch(
    val label: String,
    val tracks: List<MusicTrack>,
    val mode: SwipeMode,
    val page: Int,
    val token: String = java.util.UUID.randomUUID().toString(),
)

private fun eligible(track: MusicTrack, source: SourceId, excluded: Set<String>) =
    track.id.sourceId == source && track.title.isNotBlank() &&
        (excluded.isEmpty() || accountKeyOf(track.id.value) !in excluded) &&
        track.availability != TrackAvailability.Unavailable &&
        track.availability != TrackAvailability.RegionRestricted &&
        track.availability != TrackAvailability.CopyrightRestricted

internal fun swipeSelection(
    items: List<MusicTrack>,
    source: SourceId,
    previous: Set<MusicResourceId> = emptySet(),
    random: Random = Random.Default,
    mode: SwipeMode = SwipeMode.Mix,
    history: List<MusicTrack> = emptyList(),
    excluded: Set<String> = emptySet(),
    current: MusicResourceId? = null,
): List<MusicTrack> {
    val playable = items.filter { eligible(it, source, excluded) }.distinctBy { it.id }
    return tuneSwipeQueue(playable, previous, history.filter { it.id.sourceId == source }, mode, current, random)
}

// A service may expose a feed, rankings, or only its own playlists. Never mix
// results from another service when one endpoint is empty or unavailable.
private suspend fun <T> optional(block: suspend () -> T): T? = try {
    block()
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    null
}

internal suspend fun swipeCatalog(
    context: Context, id: SourceId, scriptId: String?, catalog: LxCatalog?,
    previous: Set<MusicResourceId>, page: Int,
    mode: SwipeMode, profile: SwipeProfile, historyEnabled: Boolean, current: MusicResourceId?,
): SwipeBatch = withContext(Dispatchers.IO) {
    val registry = MeloXMusicProviders.create(context)
    if (id.builtIn == null) registry.awaitPluginRestore()
    val provider = registry.require(id)
    val label = scriptId?.let { key ->
        LxUserSourceStore.list(context).firstOrNull { it.id == key }?.metadata?.name ?: key
    } ?: provider.displayName
    val excluded = activeSnoozes(profile.snoozed, System.currentTimeMillis()).mapTo(hashSetOf()) { it.key }
    val history = if (mode != SwipeMode.Mix && historyEnabled && profile.history != null) {
        PlaybackHistory.read(context, profile.history).map { it.track }
    } else emptyList()
    fun batch(songs: List<MusicTrack>) = SwipeBatch(label, swipeSelection(songs, id, previous,
        mode = mode, history = history, excluded = excluded, current = current), mode, page)
    if (mode == SwipeMode.Replay) {
        // A scan may have removed or moved some files since their last play.
        return@withContext batch(if (provider is LocalProvider) provider.availableHistory(history) else history)
    }
    val tracks = mutableListOf<MusicTrack>()
    fun available() = tracks.asSequence().filter { eligible(it, id, excluded) }.distinctBy { it.id }.take(10).count()
    if (scriptId != null) {
        val script = lxRuntime(context, scriptId)
        val source = requireNotNull(catalog)
        if (script.declaresRecommendations(source.code)) {
            tracks += optional {
                val raw = script.callAction("recommend", mapOf("source" to source.code, "page" to page, "limit" to 48))
                parseLxResults(raw.toString(), source.source)
            }.orEmpty()
        }
    }
    if (available() == 0) when (id.builtIn) {
        MusicSource.Local -> {
            val local = provider as LocalAggregationCapability
            val first = local.aggregationTracks(1, 512)
            val total = first.total ?: first.items.size.toLong()
            val pages = ((total + 511L) / 512L).coerceAtLeast(1L).toInt()
            val part = if (pages > 1) Random.nextInt(pages) + 1 else 1
            tracks += if (part == 1) first.items else local.aggregationTracks(part, 512).items
            if (tracks.size < 48 && part != 1) tracks += first.items
        }
        MusicSource.Netease -> {
            val client = NeteaseLibraryClient({ NeteaseSessionStore.readCookie(context) })
            val songs = if (page % 2 == 1) optional { client.dailyRecommendedSongs() } else null
            tracks += songs.orEmpty().mapNotNull { DiscoveryTrack.Netease(it).toMusicTrack() }
            if (available() == 0) tracks += client.hotSongs().mapNotNull { DiscoveryTrack.Netease(it).toMusicTrack() }
        }
        else -> {
            val feed = optional { (provider as? HomeFeedCapability)?.homeFeed(12, 48, 8) }
            val playlists = provider as? PlaylistCapability
            if (page == 1) tracks += feed?.newSongs.orEmpty()
            if (available() < 10) {
                val ranking = feed?.rankings?.randomOrNull()
                if (ranking != null && provider is RankingCapability) {
                    tracks += optional { provider.rankingTracks(ranking, 1, 48).items }.orEmpty()
                }
            }
            if (available() < 10 && playlists != null) {
                val tried = hashSetOf<MusicResourceId>()
                suspend fun sample(options: List<MusicPlaylistSummary>?) {
                    for (playlist in options.orEmpty().shuffled().take(3)) {
                        if (playlist.id.sourceId != id || !tried.add(playlist.id)) continue
                        tracks += optional { playlists.playlistDetail(playlist, 1, 48).tracks }.orEmpty()
                        if (available() >= 10) break
                    }
                }
                sample(feed?.recommendedPlaylists)
                if (available() == 0 && provider is UserLibraryCapability)
                    sample(optional { provider.userPlaylists(1, 20).items })
                if (available() == 0 && provider is PlaylistCatalogCapability)
                    sample(optional { provider.playlists(1, 20).items })
            }
            if (page != 1) tracks += feed?.newSongs.orEmpty()
            if (available() == 0 && provider is LocalAggregationCapability) {
                tracks += provider.aggregationTracks(1, 96).items
            }
        }
    }
    batch(tracks)
}
