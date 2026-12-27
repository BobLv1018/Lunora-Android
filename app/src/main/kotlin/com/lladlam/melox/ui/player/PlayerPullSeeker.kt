package com.lladlam.melox.ui.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Main-thread, latest-value queue. Only one seek may own the transition at a time.
 * The first sample starts immediately. A burst of move events within a frame
 * contributes only the newest absolute position, including a reversal to zero. */
internal class PlayerPullSeeker(
    private val scope: CoroutineScope,
    private val frame: suspend () -> Unit,
    private val seek: suspend (Float) -> Unit,
) {
    private var next: Float? = null
    var runner: Job? = null
        private set

    fun submit(position: Float) {
        if (!position.isFinite()) return
        next = position.coerceIn(0f, 1f)
        if (runner?.isActive == true) return
        runner = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            while (true) {
                val latest = next ?: break
                next = null
                seek(latest)
                frame()
            }
        }
    }

    fun cancel() {
        runner?.cancel()
        runner = null
        next = null
    }
}
