package com.lladlam.melox.playback

import android.content.Context
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.*
import com.lladlam.melox.core.network.NeteaseFavoriteState
import com.lladlam.melox.core.network.NeteaseFavoriteSync
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.core.provider.qqmusic.QQMusicFavorites
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Shared by the media session and all player instances, independent of the player's composition. */
internal object PlaybackFavorites {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private data class Entry(val id: MusicResourceId, val owner: Long)
    // A reply can finish after a manual tap. Use the identity of the previous
    // confirmation so even a tap that writes the same Boolean wins that race.
    private class Confirmation(val value: Boolean, val at: Long = System.nanoTime())
    private data class Lookup(val entry: Entry, val previous: Confirmation?)
    private val known = MutableStateFlow<Map<Entry, Confirmation>>(emptyMap())
    private val reads = SharedLoad<Lookup, Boolean>(scope, 16, 1_000L)
    private val resumed = MutableSharedFlow<MusicResourceId>(
        extraBufferCapacity = 16, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    // YouTube exposes membership via a single LM playlist, not per-video reads.
    private val youtube = SharedLoad<Pair<Long, Long>, Set<String>>(scope, 1, 60_000L)
    private val activeWrites = MutableStateFlow<Map<Entry, Boolean>>(emptyMap())
    private val writes = Array(16) { Mutex() }
    private const val FAVORITE_FRESH_NS = 30_000_000_000L

    fun owner(app: Context, id: MusicResourceId): Long = when (val source = id.sourceId.builtIn) {
        null -> MeloXMusicProviders.create(app).generation
        MusicSource.Local -> LocalMusicRepository.changes.value
        else -> ProviderAccountChanges.current(source)
    }

    fun confirm(id: MusicResourceId, liked: Boolean, owner: Long, onlyIfMissing: Boolean = false) {
        val key = Entry(id, owner)
        rememberStatus(key, liked) { !onlyIfMissing || it == null }
        if (!onlyIfMissing) id.sourceId.builtIn?.let(FavoriteChanges::committed)
    }

    private inline fun rememberStatus(key: Entry, liked: Boolean, accept: (Confirmation?) -> Boolean) {
        known.update { old ->
            if (!accept(old[key])) return@update old
            val remaining = old - key
            val entries = if (remaining.size >= 128) remaining - remaining.keys.first() else remaining
            entries + (key to Confirmation(liked))
        }
    }

    /** Menus, media session and players share lookups and published changes. */
    suspend fun resolve(
        app: Context, track: MusicTrack, provider: FavoriteStateCapability,
        version: Long = owner(app, track.id), foreground: Boolean = false,
    ): Boolean {
        val key = Entry(track.id, version)
        fun valid() = owner(app, track.id) == version
        check(valid()) { "音乐资料已更改，请重新操作" }
        val before = known.value[key]
        if (before != null && (track.id.sourceId.builtIn == MusicSource.Local ||
                System.nanoTime() - before.at in 0L until (if (foreground) 5_000_000_000L else FAVORITE_FRESH_NS))
        ) return before.value
        val liked = reads.get(Lookup(key, before), refresh = true) {
            check(valid()) { "音乐资料已更改，请重新操作" }
            provider.isFavorite(track)
        }
        currentCoroutineContext().ensureActive()
        check(valid()) { "音乐资料已更改，请重新操作" }
        rememberStatus(key, liked) { it === before }
        return known.value[key]?.value ?: liked
    }

    // Only providers without a write API use the separate on-device list.
    // Never report a failed write to a connected service as a successful local edit.
    fun deviceOnly(app: Context, id: MusicResourceId): Boolean {
        if (id.sourceId.builtIn == MusicSource.Netease) return false
        // Legacy Kugou identities survive queue restoration, but only the playback registry
        // installs their provider. Missing dynamic plugins must not inherit that behaviour.
        val provider = MeloXMusicProviders.create(app)[id.sourceId]
            ?: return id.sourceId.builtIn == MusicSource.Kugou
        return provider !is FavoriteCapability ||
            (id.sourceId.builtIn == null && !provider.supports(MusicCapability.Favorites))
    }

    fun cached(app: Context, track: MusicTrack): Boolean? {
        val id = track.id
        if (MeloXUnifiedFavorites.enabled(app)) {
            if (id.sourceId.builtIn == MusicSource.QQMusic) {
                QQMusicFavorites.pending.value[QQMusicFavorites.account(app) to id.value]?.let { return it }
            }
            return MeloXUnifiedFavorites.contains(app, track)
        }
        return when (id.sourceId.builtIn) {
            MusicSource.QQMusic -> {
                val user = QQMusicFavorites.account(app)
                QQMusicFavorites.pending.value[user to id.value]
                    ?: QQMusicFavorites.snapshot.value.takeIf {
                        it.uin == user && it.revision == QQMusicSessionStore.accountRevision.value
                    }?.index?.lookup(id.value)
            }
            MusicSource.Netease -> id.value.toLongOrNull()?.let(NeteaseFavoriteState::cached)
            else -> if (deviceOnly(app, id)) MeloXUnifiedFavorites.contains(app, track)
                else Entry(id, owner(app, id)).let { activeWrites.value[it] ?: known.value[it]?.value }
        }
    }

    /** Native plugin controls stay independent of the optional cross-service list. */
    fun nativeStatus(id: MusicResourceId, version: Long): Flow<Boolean?> {
        val key = Entry(id, version)
        return combine(known, activeWrites) { saved, writing -> writing[key] ?: saved[key]?.value }
            .distinctUntilChanged()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(app: Context, track: MusicTrack): Flow<Boolean?> =
        MeloXUnifiedFavorites.changes.flatMapLatest {
            val id = track.id
            when {
                MeloXUnifiedFavorites.enabled(app) -> if (id.sourceId.builtIn == MusicSource.QQMusic) {
                    combine(QQMusicSessionStore.accountRevision, QQMusicFavorites.pending) { _, pending ->
                        pending[QQMusicFavorites.account(app) to id.value] ?: MeloXUnifiedFavorites.contains(app, track)
                    }
                } else flowOf(MeloXUnifiedFavorites.contains(app, track))
                id.sourceId.builtIn == MusicSource.QQMusic -> QQMusicSessionStore.accountRevision.flatMapLatest { revision ->
                    val user = QQMusicFavorites.account(app)
                    QQMusicFavorites.refresh(app, user)
                    combine(QQMusicFavorites.snapshot, QQMusicFavorites.pending) { cloud, writes ->
                        writes[user to id.value] ?: cloud.takeIf { it.uin == user && it.revision == revision }?.index?.lookup(id.value)
                    }
                }
                id.sourceId.builtIn == MusicSource.Netease -> id.value.toLongOrNull()
                    ?.let { NeteaseFavoriteState.observe(app, it) } ?: flowOf(null)
                else -> {
                    val registry = MeloXMusicProviders.create(app)
                    val owners = when (val source = id.sourceId.builtIn) {
                        null -> registry.changes
                        MusicSource.Local -> LocalMusicRepository.changes
                        else -> ProviderAccountChanges.observe(source)
                    }
                    owners.flatMapLatest account@{ version ->
                        if (deviceOnly(app, id)) return@account flowOf(MeloXUnifiedFavorites.contains(app, track))
                        val key = Entry(id, version)
                        val state = nativeStatus(id, version)
                        val provider = registry[id.sourceId] as? FavoriteStateCapability
                        val isYoutube = id.sourceId.builtIn == MusicSource.YouTubeMusic
                        if (!isYoutube && (provider == null || (id.sourceId.builtIn == null &&
                                !(registry[id.sourceId]?.supports(MusicCapability.Favorites) ?: false)))
                        ) return@account state
                        merge(state, flow<Boolean?> {
                            resumed.filter { it == id }.map { true }.onStart { emit(false) }.collect { foreground ->
                                try {
                                    if (isYoutube) {
                                        val before = known.value[key]
                                        val generation = FavoriteChanges.revision(MusicSource.YouTubeMusic).value
                                        if (before == null || System.nanoTime() - before.at >= FAVORITE_FRESH_NS) {
                                            val liked = youtube.get(version to generation) {
                                                MeloXUnifiedFavorites.loadProviderFavorites(app, MusicSource.YouTubeMusic)
                                                    .mapTo(hashSetOf()) { it.id.value }
                                            }
                                            if (owner(app, id) == version && FavoriteChanges.revision(MusicSource.YouTubeMusic).value == generation) {
                                                rememberStatus(key, id.value in liked) { it === before }
                                            }
                                        }
                                    } else if (provider != null) resolve(app, track, provider, version, foreground)
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (_: Exception) {
                                    // Keep a known value on failure. Unknown does not mean unlike.
                                }
                            }
                        })
                    }
                }
            }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    fun refreshOnResume(app: Context, mediaId: String?) {
        val id = mediaId?.let(PlaybackTrackIdentity::decode) ?: return
        scope.launch {
            if (MeloXUnifiedFavorites.enabled(app)) return@launch
            when (id.sourceId.builtIn) {
                MusicSource.Netease -> NeteaseFavoriteState.refresh(app, foreground = true)
                MusicSource.QQMusic -> QQMusicFavorites.refresh(app, QQMusicFavorites.account(app), foreground = true)
                else -> resumed.emit(id)
            }
        }
    }

    fun submit(app: Context, track: MusicTrack, desired: Boolean, complete: ((Throwable?) -> Unit)? = null) {
        val context = app.applicationContext
        val version = owner(context, track.id)
        val unified = MeloXUnifiedFavorites.enabled(context)
        scope.launch {
            val failure = try {
                check(unified == MeloXUnifiedFavorites.enabled(context)) { "收藏模式已切换，请重试" }
                set(context, track, desired, version)
                null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                MeloXPlaybackNotice.show(context, error.message ?: "收藏失败，请稍后重试")
                error
            }
            if (complete != null) withContext(Dispatchers.Main.immediate) { complete(failure) }
        }
    }

    suspend fun set(
        app: Context, track: MusicTrack, desired: Boolean, version: Long = owner(app, track.id),
    ) = withContext(Dispatchers.IO) {
        check(version == owner(app, track.id)) { "音乐资料已更改，请重新操作" }
        val id = track.id
        val source = id.sourceId.builtIn
        when {
            source == MusicSource.QQMusic ->
                QQMusicFavorites.set(app, track, QQMusicFavorites.account(app), desired)
            MeloXUnifiedFavorites.enabled(app) -> {
                MeloXUnifiedFavorites.set(app, track, desired)
                if (source == MusicSource.Netease && NeteaseSessionStore.containsMusicU(NeteaseSessionStore.readCookie(app))) {
                    id.value.toLongOrNull()?.let { song ->
                        NeteaseFavoriteSync.submit(app, song, desired) { result ->
                            if (result.isFailure && result.exceptionOrNull() !is NeteaseFavoriteSync.Superseded) {
                                MeloXPlaybackNotice.show(app, "本地收藏已更新，网易云音乐暂未同步")
                            }
                        }
                    }
                }
            }
            source == MusicSource.Netease -> {
                val cookie = NeteaseSessionStore.readCookie(app)
                NeteaseFavoriteSync.submitAndWait(app, id.value.toLong(), desired, cookie).getOrThrow()
            }
            deviceOnly(app, id) -> MeloXUnifiedFavorites.set(app, track, desired)
            else -> {
                val provider = MeloXMusicProviders.create(app)[id.sourceId]
                check(provider is FavoriteCapability && (source != null || provider.supports(MusicCapability.Favorites))) {
                    "当前音源不支持收藏"
                }
                val gate = writes[Math.floorMod(id.hashCode(), writes.size)]
                gate.withLock {
                    check(version == owner(app, id)) { "音乐资料已更改，请重新操作" }
                val key = Entry(id, version)
                activeWrites.update { it + (key to desired) }
                try {
                    provider.setFavorite(track, desired)
                    val after = owner(app, id)
                    check(source == MusicSource.Local || version == after) { "音乐资料已更改，请重新操作" }
                    // Writing local metadata can itself advance the library generation.
                    confirm(id, desired, after)
                } finally {
                    activeWrites.update { it - key }
                    }
                }
            }
        }
        Unit
    }
}
