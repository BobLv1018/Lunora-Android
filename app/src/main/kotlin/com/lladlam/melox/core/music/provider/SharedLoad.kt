package com.lladlam.melox.core.music.provider

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Bounded, short-lived handoff from a service selection to the screen consuming it.
 * A cancelled screen stops waiting without cancelling a newer consumer of the same request.
 */
internal class SharedLoad<K : Any, V : Any>(
    private val scope: CoroutineScope,
    private val capacity: Int,
    private val lifetimeMs: Long,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private class Ready<V>(val time: Long, val value: V)
    private val values = LinkedHashMap<K, Ready<V>>(capacity, .75f, true)
    private val pending = mutableMapOf<K, Deferred<V>>()
    private var generation = 0L

    init { require(capacity > 0 && lifetimeMs > 0) }

    @Synchronized
    fun peek(key: K): V? {
        val item = values[key] ?: return null
        if (now() - item.time in 0 until lifetimeMs) return item.value
        values.remove(key)
        return null
    }

    suspend fun get(key: K, refresh: Boolean = false, load: suspend () -> V): V {
        currentCoroutineContext().ensureActive()
        val job = synchronized(this) {
            if (!refresh) peek(key)?.let { return it }
            val requestedAt = generation
            pending[key] ?: scope.async(start = CoroutineStart.LAZY) {
                val item = load()
                currentCoroutineContext().ensureActive()
                synchronized(this@SharedLoad) {
                    if (generation == requestedAt) {
                        values[key] = Ready(now(), item)
                        while (values.size > capacity) values.remove(values.keys.first())
                    }
                }
                item
            }.also { request ->
                pending[key] = request
                request.invokeOnCompletion {
                    synchronized(this) { if (pending[key] === request) pending.remove(key) }
                }
            }
        }
        return job.await()
    }

    @Synchronized
    fun trim() {
        generation++
        values.clear()
    }
}
