package com.lladlam.melox.playback

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Single-flight URI resolution. Cache invalidation and publication share the
 * resolver's monitor. Network calls and waiting for a result are always outside it.
 */
internal class PendingPlaybackRequests<K, V>(private val cacheLock: Any) {
    private val active = mutableMapOf<K, CompletableFuture<V>>()

    fun claim(key: K, request: CompletableFuture<V>): CompletableFuture<V>? = synchronized(cacheLock) {
        val other = active[key]
        if (other != null && !other.isCompletedExceptionally) return@synchronized other
        active[key] = request
        null
    }

    fun join(key: K, request: CompletableFuture<V>, timeoutMs: Long): V = try {
        request.get(timeoutMs, TimeUnit.MILLISECONDS)
    } catch (timeout: TimeoutException) {
        remove(key, request)
        throw IOException("Playback source request timed out", timeout)
    } catch (interrupted: InterruptedException) {
        // A cancelled prefetch waiter must not evict a request still used by the player.
        Thread.currentThread().interrupt()
        throw java.io.InterruptedIOException("Playback source wait interrupted").apply { initCause(interrupted) }
    } catch (failed: ExecutionException) {
        throw IOException("Unable to resolve playback source", failed.cause ?: failed)
    } catch (cancelled: java.util.concurrent.CancellationException) {
        throw IOException("Playback source request cancelled", cancelled)
    }

    fun publish(key: K, request: CompletableFuture<V>, write: () -> Unit) = synchronized(cacheLock) {
        if (active[key] === request) write()
    }

    fun remove(key: K, request: CompletableFuture<V>) = synchronized(cacheLock) {
        if (active[key] === request) active.remove(key)
    }

    fun invalidate(matches: (K) -> Boolean) = synchronized(cacheLock) {
        active.keys.removeAll(matches)
    }
}

internal fun playbackResourcePath(uri: String): String =
    uri.substringBefore('?').substringBefore('#')
