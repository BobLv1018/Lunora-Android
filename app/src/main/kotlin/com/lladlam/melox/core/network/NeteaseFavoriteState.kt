package com.lladlam.melox.core.network

import android.content.Context
import android.os.SystemClock
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.library.NeteaseLibraryClient
import com.lladlam.melox.core.music.provider.FavoriteIndex
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One account-scoped set for the player, song menus and system controls. */
internal object NeteaseFavoriteState {
    private data class Snapshot(
        val session: String? = null,
        val index: FavoriteIndex<Long> = FavoriteIndex(),
        val pending: Map<Long, NeteaseFavoriteOutbox.Intent> = emptyMap(),
        val refreshAt: Long = 0L,
        val resumeAt: Long = 0L,
        val libraryVersion: Long = 0L,
        val accountRevision: Long = 0L,
    ) {
        fun lookup(id: Long): Boolean? = pending[id]?.liked ?: index.lookup(id)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val state = MutableStateFlow(Snapshot())

    fun accountChanged() {
        state.update { Snapshot(accountRevision = it.accountRevision + 1) }
    }

    fun cached(id: Long): Boolean? = state.value.lookup(id)

    fun observe(context: Context, id: Long): Flow<Boolean?> = state
        .onStart { refresh(context.applicationContext) }
        .onEach { if (it.session == null && it.refreshAt == 0L) refresh(context.applicationContext) }
        .map { it.lookup(id) }
        .distinctUntilChanged()

    fun refresh(app: Context, foreground: Boolean = false) {
        fun nextRead(s: Snapshot) = if (foreground) s.resumeAt else s.refreshAt
        if (nextRead(state.value) > SystemClock.elapsedRealtime()) return
        scope.launch {
            lock.withLock {
                val now = SystemClock.elapsedRealtime()
                if (nextRead(state.value) > now) return@withLock
                try {
                    val old = state.value
                    val cookie = NeteaseSessionStore.readCookie(app)
                    val key = NeteaseFavoriteSync.sessionKey(cookie)
                    val before = (if (old.session == key) old else Snapshot(key, accountRevision = old.accountRevision)).copy(
                        refreshAt = now + 30_000L, resumeAt = now + 30_000L,
                    )
                    if (!state.compareAndSet(old, before) || key == null) return@withLock
                    val uid = NeteaseSessionStore.historyOwner(app)?.first?.toLongOrNull()
                        ?: NeteaseSearchClient(cookieProvider = { cookie }).accountProfile().userId
                    val ids = NeteaseLibraryClient(cookieProvider = { cookie }).likedSongIdsBlocking(uid).toSet()
                    if (NeteaseFavoriteSync.sessionKey(NeteaseSessionStore.readCookie(app)) == key) {
                        // A late network response must not undo a more recent tap.
                        state.update { current ->
                            if (current.session != key || current.accountRevision != before.accountRevision ||
                                current.refreshAt != before.refreshAt) return@update current
                            val merged = current.index.mergeCloud(before.index, ids)
                            current.copy(
                                index = merged,
                                refreshAt = SystemClock.elapsedRealtime() + if (merged.awaitingCloud) 30_000L else 600_000L,
                                resumeAt = SystemClock.elapsedRealtime() + 60_000L,
                            )
                        }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // Keep the last confirmed values on a transient network failure.
                }
            }
        }
    }

    // The library can backfill ids missing from like/get using the actual liked playlist.
    fun libraryRead(cookie: String, clock: () -> Long = { SystemClock.elapsedRealtime() }): (List<Long>) -> Unit {
        val key = NeteaseFavoriteSync.sessionKey(cookie) ?: return {}
        val before = state.updateAndGet { current ->
            if (current.session != null && current.session != key) current
            else current.copy(session = key, libraryVersion = current.libraryVersion + 1)
        }
        if (before.session != key) return {}
        return { ids ->
            val remote = ids.toSet()
            val now = clock()
            state.update { current ->
                if (current.session != key || current.accountRevision != before.accountRevision ||
                    current.libraryVersion != before.libraryVersion) return@update current
                val merged = current.index.mergeCloud(before.index, remote)
                current.copy(
                    index = merged,
                    libraryVersion = current.libraryVersion + 1,
                    refreshAt = now + if (merged.awaitingCloud) 30_000L else 600_000L, resumeAt = now + 60_000L,
                )
            }
        }
    }

    fun begin(intent: NeteaseFavoriteOutbox.Intent, isCurrent: () -> Boolean = { true }): Boolean {
        while (true) {
            val previous = state.value
            if (previous.session != null && previous.session != intent.session) return false
            if (!isCurrent()) return false
            val next = previous.copy(session = intent.session, pending = previous.pending + (intent.songId to intent))
            if (state.compareAndSet(previous, next)) return true
        }
    }

    fun finish(intent: NeteaseFavoriteOutbox.Intent, success: Boolean) {
        state.update { old ->
            if (old.session != intent.session) return@update old
            val latest = old.pending[intent.songId]
            if (latest != null && latest != intent) {
                // An older write completed on the wire. Keep the newer intent
                // visible, but roll it back to this confirmation if it fails.
                return@update if (success) old.copy(index = old.index.confirm(intent.songId, intent.liked)) else old
            }
            val index = if (success) old.index.confirm(intent.songId, intent.liked) else old.index
            old.copy(index = index, pending = old.pending - intent.songId)
        }
        if (success && state.value.session == intent.session) {
            com.lladlam.melox.core.music.provider.FavoriteChanges.committed(
                com.lladlam.melox.core.music.model.MusicSource.Netease
            )
        }
    }
}
