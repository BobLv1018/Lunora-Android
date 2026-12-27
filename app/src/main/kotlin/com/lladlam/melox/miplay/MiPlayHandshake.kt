package com.lladlam.melox.miplay

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/** One user-selected output. Discovery callbacks and the connection coroutine run on Main. */
internal class MiPlayHandshake(
    val id: String,
    private val timeoutMs: Long = 15_000,
    private val settleMs: Long = 850,
) {
    enum class Result { Connected, Offline, Rejected, TimedOut, Cancelled }
    enum class Phase(val label: String) {
        Checking("正在确认音箱在线…"), Connecting("正在连接…"), Retrying("正在重新连接…")
    }

    private val states = Channel<Int>(Channel.CONFLATED)
    private var sent = false
    var cancelled = false
        private set

    fun onState(target: String, state: Int) {
        if (target == id && sent && !cancelled && state <= 1) states.trySend(state)
    }

    fun cancel() {
        cancelled = true
        states.close()
    }

    private suspend fun next(timeout: Long, skipZero: Boolean = false): Int? = withTimeoutOrNull(timeout) {
        var value = states.receiveCatching().getOrNull()
        while (skipZero && value == 0) value = states.receiveCatching().getOrNull()
        value
    }

    suspend fun connect(
        checkOnline: suspend () -> Boolean,
        prepare: suspend () -> Unit,
        play: () -> Unit,
        stop: () -> Unit,
        phase: (Phase) -> Unit,
    ): Result {
        try {
            for (attempt in 0..1) {
                phase(if (attempt == 0) Phase.Checking else Phase.Retrying)
                val online = checkOnline()
                if (cancelled) return Result.Cancelled
                if (!online) return Result.Offline
                // Preserve the existing output until this exact device has been confirmed.
                if (attempt == 0) {
                    prepare()
                    if (cancelled) return Result.Cancelled
                    phase(Phase.Connecting)
                }
                sent = true
                play()
                var state = next(timeoutMs)
                if (cancelled) return Result.Cancelled
                if (state == null) return Result.TimedOut
                // The service can report a previous disconnect while establishing a new route.
                // Only a positive confirmation from this same speaker may complete the request.
                if (state == 0) state = next(settleMs, skipZero = true) ?: 0
                if (cancelled) return Result.Cancelled
                sent = false
                if (state == 1) return Result.Connected
                if (state < 0) return Result.Rejected
                // A zero means there is no route to stop. Recheck the device before retrying once.
            }
            return Result.Rejected
        } finally {
            if (sent) stop()
            sent = false
            states.close()
        }
    }
}
