package com.lladlam.melox.core.network

import android.content.Context
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.library.NeteaseLibraryClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest

internal object NeteaseFavoriteSync {
    internal class Superseded : IllegalStateException("收藏操作已更新")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val persistence = Dispatchers.IO.limitedParallelism(1)
    private val locks = Array(64) { Mutex() }

    internal fun sessionKey(cookie: String): String? {
        val token = NeteaseSessionStore.parseCookie(cookie)["MUSIC_U"]?.takeIf(String::isNotBlank) ?: return null
        return MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun submit(context: Context, songId: Long, liked: Boolean, onResult: (Result<Unit>) -> Unit = {}) {
        val app = context.applicationContext
        val cookie = NeteaseSessionStore.readCookie(app)
        scope.launch {
            val res = submitAndWait(app, songId, liked, cookie)
            runCatching { onResult(res) }
        }
    }

    suspend fun submitAndWait(app: Context, songId: Long, liked: Boolean, cookie: String): Result<Unit> {
        val key = sessionKey(cookie) ?: return Result.failure(NeteaseRequestException(401, "请先登录网易云音乐"))
        if (songId <= 0L) return Result.failure(IllegalArgumentException("Invalid song ID"))
        val intent = NeteaseFavoriteOutbox.Intent(key, songId, liked)
        val accepted = NeteaseFavoriteState.begin(intent) {
            sessionKey(NeteaseSessionStore.readCookie(app)) == key
        }
        if (!accepted) return Result.failure(NeteaseRequestException(401, "网易云会话已变更"))
        try {
            if (!withContext(persistence) { NeteaseFavoriteOutbox.enqueue(intent) }) return Result.failure(IOException("Could not save favorite intent"))
            delay(350)
            return withContext(Dispatchers.IO) { replay(app, intent) }
        } finally {
            NeteaseFavoriteState.finish(intent, success = false)
        }
    }

    suspend fun replay(app: Context, intent: NeteaseFavoriteOutbox.Intent): Result<Unit> =
        locks[(intent.songId % locks.size).toInt()].withLock {
            if (!NeteaseFavoriteOutbox.current(intent)) return@withLock Result.failure(Superseded())
            val cookie = NeteaseSessionStore.readCookie(app)
            if (sessionKey(cookie) != intent.session) return@withLock Result.failure(NeteaseRequestException(401, "网易云会话已变更"))
            val currentCookie = {
                NeteaseSessionStore.readCookie(app).takeIf { sessionKey(it) == intent.session }
                    ?: throw NeteaseRequestException(401, "网易云会话已变更")
            }
            val ops = NeteaseMusicOperationsClient(cookieProvider = currentCookie)
            try {
                ops.setSongLiked(intent.songId, intent.liked)
                NeteaseFavoriteOutbox.clear(intent)
                NeteaseFavoriteState.finish(intent, success = true)
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (error is NeteaseRequestException && error.code in setOf(301, 400, 401, 403)) {
                    if (sessionKey(NeteaseSessionStore.readCookie(app)) == intent.session) NeteaseFavoriteOutbox.clear(intent)
                }
                Result.failure(error)
            }
        }
}
