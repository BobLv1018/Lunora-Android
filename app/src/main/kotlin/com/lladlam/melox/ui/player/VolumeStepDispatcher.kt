package com.lladlam.melox.ui.player

import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal fun volumeStep(value: Float, max: Int): Int? =
    if (max <= 0 || !value.isFinite()) null else (value.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)

/** Binder writes must arrive in order. While one is in flight keep only the newest drag step. */
internal class VolumeStepDispatcher(private val scope: CoroutineScope) {
    private var latest: (() -> Unit)? = null
    @Volatile var running = false
        private set

    fun offer(action: () -> Unit) {
        synchronized(this) {
            latest = action
            if (running) return
            running = true
        }
        scope.launch {
            while (true) {
                val write = synchronized(this@VolumeStepDispatcher) {
                    val pending = latest
                    latest = null
                    if (pending == null) running = false
                    pending
                } ?: return@launch
                try { write() } catch (_: RuntimeException) {
                    // The next volume sync reads the real step after route or permission changes.
                }
            }
        }
    }

    companion object {
        val system = VolumeStepDispatcher(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }
}
