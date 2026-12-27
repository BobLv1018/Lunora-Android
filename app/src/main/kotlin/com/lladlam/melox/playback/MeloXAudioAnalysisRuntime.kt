package com.lladlam.melox.playback

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll

data class MeloXAudioAnalysisProgress(
    val running: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val failed: Int = 0,
)

internal class PlaylistAnalysisBatch {
    private val _progress = MutableStateFlow(MeloXAudioAnalysisProgress(running = true))
    val progress: StateFlow<MeloXAudioAnalysisProgress> = _progress.asStateFlow()
    private var nextRefreshMs = 0L

    @Synchronized
    fun start(total: Int, completed: Int, now: Long) {
        require(total >= 0 && completed in 0..total)
        _progress.value = MeloXAudioAnalysisProgress(
            running = completed < total, completed = completed, total = total,
        )
        nextRefreshMs = now + NOTIFICATION_INTERVAL_MS
    }

    /** A single terminal notification replaces progress, never the other way around. */
    @Synchronized
    fun advance(failed: Boolean, now: Long): Boolean {
        val current = _progress.value
        if (!current.running || current.completed >= current.total) return false
        val next = current.copy(
            completed = current.completed + 1,
            failed = current.failed + if (failed) 1 else 0,
            running = current.completed + 1 < current.total,
        )
        _progress.value = next
        if (!next.running || now < nextRefreshMs) return false
        nextRefreshMs = now + NOTIFICATION_INTERVAL_MS
        return true
    }

    @Synchronized
    fun stop() {
        _progress.value = _progress.value.copy(running = false)
    }

    companion object {
        private const val NOTIFICATION_INTERVAL_MS = 1_000L
    }
}

/**
 * A full playlist can contain thousands of tracks. Use a fixed number of
 * workers instead of queuing one suspended coroutine for each item. Child
 * cancellation is propagated to the whole batch, including on the last item.
 */
internal suspend fun <T> processAnalysisBatch(
    items: List<T>,
    work: suspend (T) -> Unit,
) = coroutineScope {
    val next = AtomicInteger()
    val workers = List(minOf(2, items.size)) {
        async {
            while (true) {
                currentCoroutineContext().ensureActive()
                val index = next.getAndIncrement()
                if (index >= items.size) break
                work(items[index])
            }
        }
    }
    workers.awaitAll()
    Unit
}

/** Lets expensive visual backdrops yield memory/CPU while full-track analysis runs. */
object MeloXAudioAnalysisLoad {
    private val active = java.util.concurrent.atomic.AtomicInteger()
    val isBusy: Boolean get() = active.get() > 0

    fun begin() { active.incrementAndGet() }
    fun end() { active.updateAndGet { value -> (value - 1).coerceAtLeast(0) } }
}
