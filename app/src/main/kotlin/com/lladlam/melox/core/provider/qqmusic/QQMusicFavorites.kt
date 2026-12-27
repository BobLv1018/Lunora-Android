package com.lladlam.melox.core.provider.qqmusic

import android.content.Context
import android.os.SystemClock
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.provider.FavoriteCapability
import com.lladlam.melox.core.music.provider.FavoriteIndex
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.music.provider.MeloXUnifiedFavorites
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The player, song menu and media session all edit the primary QQ account. */
internal object QQMusicFavorites {
    data class Snapshot(val uin: String, val index: FavoriteIndex<String> = FavoriteIndex(), val revision: Long = -1L)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val current = MutableStateFlow(Snapshot(""))
    val snapshot = current.asStateFlow()
    private val writes = MutableStateFlow<Map<Pair<String, String>, Boolean>>(emptyMap())
    val pending = writes.asStateFlow()
    private val refreshLock = Mutex()
    private val songLocks = Array(64) { Mutex() }
    private var refreshAfter = 0L
    private var resumeAfter = 0L
    private var lastAccountRevision = -1L

    fun account(context: Context): String =
        QQMusicSessionStore.read(context).takeIf { it.isLoggedIn }?.uin.orEmpty()

    // Share a single refresh across tracks. A response started before a write
    // must never overwrite the newer state, even if the request finishes last.
    fun refresh(context: Context, uin: String, foreground: Boolean = false) {
        if (uin.isEmpty()) return
        val app = context.applicationContext
        scope.launch {
            refreshLock.lock()
            try {
                if (account(app) != uin) return@launch
                val nextRead = if (foreground) resumeAfter else refreshAfter
                val revision = QQMusicSessionStore.accountRevision.value
                if (current.value.uin == uin && lastAccountRevision == revision && SystemClock.elapsedRealtime() < nextRead) return@launch
                if (current.value.uin != uin || current.value.revision != revision) {
                    current.value = Snapshot(uin, revision = revision)
                    refreshAfter = 0L
                }
                lastAccountRevision = revision
                val before = current.value
                refreshAfter = SystemClock.elapsedRealtime() + 60_000L
                resumeAfter = refreshAfter
                val tracks = MeloXUnifiedFavorites.loadProviderFavorites(app, MusicSource.QQMusic)
                val mids = tracks.mapTo(hashSetOf()) { it.id.value }
                if (account(app) == uin && revision == QQMusicSessionStore.accountRevision.value) {
                    current.update { latest ->
                        if (latest.uin != uin || latest.revision != revision) latest
                        else latest.copy(index = latest.index.mergeCloud(before.index, mids))
                    }
                    refreshAfter = SystemClock.elapsedRealtime() + if (current.value.index.awaitingCloud) 30_000L else 600_000L
                    resumeAfter = SystemClock.elapsedRealtime() + 60_000L
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Private playlists may be unreadable. Keep confirmed writes usable.
            } finally {
                refreshLock.unlock()
            }
        }
    }

    fun submit(context: Context, track: MusicTrack, uin: String, favorite: Boolean, onFailure: (Throwable) -> Unit) {
        val app = context.applicationContext
        scope.launch {
            try {
                set(app, track, uin, favorite)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                onFailure(failure)
            }
        }
    }

    suspend fun set(context: Context, track: MusicTrack, uin: String, favorite: Boolean) =
        withContext(Dispatchers.IO) {
            val key = uin to track.id.value
            val revision = QQMusicSessionStore.accountRevision.value
            // The island can request the opposite value while the song sheet is
            // still saving. Serialize writes for that track instead of dropping it.
            songLocks[key.hashCode() and (songLocks.size - 1)].withLock {
                writes.update { it + (key to favorite) }
                try {
                    val unified = MeloXUnifiedFavorites.enabled(context)
                    check(account(context) == uin && revision == QQMusicSessionStore.accountRevision.value) { "QQ 音乐账号已切换，请重试" }
                    // Local favorites remain usable offline, independently of cloud sync.
                    if (unified) MeloXUnifiedFavorites.set(context, track, favorite)
                    if (uin.isNotEmpty()) {
                        val provider = MeloXMusicProviders.create(context)[MusicSource.QQMusic] as? FavoriteCapability
                            ?: throw IOException("QQ 音乐收藏服务暂不可用")
                        try {
                            provider.setFavorite(track, favorite)
                        } catch (failure: Exception) {
                            if (failure is CancellationException || !unified) throw failure
                            throw IOException("已更新本地收藏，QQ 音乐同步失败，请检查登录状态", failure)
                        }
                        check(account(context) == uin && revision == QQMusicSessionStore.accountRevision.value) { "QQ 音乐账号已切换，请重试" }
                        current.update { old ->
                            val base = if (old.uin == uin && old.revision == revision) old else Snapshot(uin, revision = revision)
                            base.copy(index = base.index.confirm(key.second, favorite))
                        }
                        com.lladlam.melox.core.music.provider.FavoriteChanges.committed(MusicSource.QQMusic)
                    } else if (!unified) {
                        throw IOException("请先登录 QQ 音乐账号")
                    }
                } finally {
                    writes.update { it - key }
                }
            }
        }
}
