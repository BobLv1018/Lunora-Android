package com.lladlam.melox.ui.player.headset

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal interface HeadsetLink {
    val state: StateFlow<PanelState>
    suspend fun run()
    fun select(change: Change)
}

/** Shared across the main and settings activities, never written to storage. */
internal class HeadsetMemory {
    val serial = Mutex()
    var closedAt: Long? = null
    private var report: HeadsetReport? = null
    private var stamp = 0L

    fun store(value: HeadsetReport, now: Long) {
        if (!value.detected) return
        report = value
        stamp = now
    }

    fun recent(now: Long) = report?.takeIf { now - stamp in 0L..90_000L }
}

/**
 * Main-thread owner for one bonded device and model. One short read during
 * welcome, or a live connection while the output sheet is visible. No disk
 * cache, Bluetooth identifiers, or commands are shared between devices.
 */
internal class HeadsetSlot(
    private val scope: CoroutineScope,
    private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val settleMs: Long = 260L,
    private val timeoutMs: Long = 15_000L,
    private val retryMs: Long = 550L,
    private val memory: HeadsetMemory = HeadsetMemory(),
    private val onReady: (Int, Boolean) -> Unit = { _, _ -> },
    private val create: () -> HeadsetLink,
) {
    private val display = MutableStateFlow(PanelState())
    val state: StateFlow<PanelState> get() = display
    private var active = false
    private var owners = 0
    private var work: Job? = null
    private var live: HeadsetLink? = null
    private fun recent() = memory.recent(now())

    fun resume() {
        if (active) return
        active = true
        val preview = recent()
        if (owners > 0 || preview == null) start()
        else display.value = PanelState(preview, "上次读取 · 仅供查看", loading = false)
    }

    fun pause() {
        active = false
        stop()
    }

    fun attach() {
        owners++
        if (active && work?.isActive != true) start()
    }

    fun detach() {
        if (owners == 0) return
        owners--
        if (owners == 0) stop()
    }

    fun refresh() {
        if (active && owners > 0) {
            stop()
            start()
        }
    }

    fun select(change: Change) {
        val current = display.value
        if (active && owners > 0 && current.writable && !current.loading &&
            current.pending == null && current.report.allows(change.key, change.value)) {
            live?.select(change)
        }
    }

    private fun stop() {
        work?.cancel()
        work = null
        live = null
        display.value = PanelState(recent() ?: HeadsetReport(), "正在同步耳机状态…")
    }

    private fun start() {
        val cached = recent()
        display.value = if (cached == null) PanelState() else PanelState(cached, "上次读取 · 正在同步…")
        // Do not race a cancelled RFCOMM/GATT socket's close on a fast reopen.
        work = scope.launch(start = CoroutineStart.LAZY) {
            memory.serial.withLock {
                ensureActive()
                try {
                    // Android may hold RFCOMM/GATT briefly after close, even
                    // when the previous Activity has finished its cleanup.
                    memory.closedAt?.let { delay((320L - (now() - it)).coerceIn(0L, 320L)) }
                    for (attempt in 0..2) {
                        ensureActive()
                        val link = create()
                        live = link
                        val retry = try {
                            read(link, attempt)
                        } finally {
                            live = null
                            memory.closedAt = now()
                        }
                        if (!retry) break
                        delay(retryMs * (attempt + 1))
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    if (isActive) failure("耳机状态读取失败，请重试")
                } finally {
                    live = null
                }
            }
        }
        work?.start()
    }

    private fun failure(message: String) {
        val cached = recent()
        display.value = PanelState(cached ?: HeadsetReport(),
            if (cached == null) message else "上次读取 · 仅供查看，$message", loading = false)
    }

    private suspend fun read(link: HeadsetLink, attempt: Int): Boolean = coroutineScope {
        val worker = launch { link.run() }
        var retry = false
        try {
            val first = withTimeoutOrNull(timeoutMs) {
                val ready = link.state.first { !it.loading }
                // Collect the final burst of unsolicited options in a single
                // commit. Later button confirmations are never delayed here.
                if (ready.writable && settleMs > 0L) {
                    var previous = ready.report.controls.keys
                    withTimeoutOrNull(950L) {
                        while (true) {
                            val next = withTimeoutOrNull(settleMs) {
                                link.state.first { !it.writable || it.report.controls.keys != previous }
                            } ?: break
                            if (!next.writable) break
                            previous = next.report.controls.keys
                        }
                    }
                }
                link.state.value
            }
            // Only retry the initial handshake, never replay a user command.
            // A slow timeout gets one more attempt. Preloading alone must not
            // contend repeatedly with the system or the vendor's own app.
            if (owners > 0 && (first == null && attempt == 0 ||
                    first != null && first.retryable && !first.report.detected && attempt < 2)) {
                retry = true
                display.value = PanelState(recent() ?: HeadsetReport(), "正在重新连接耳机…")
                return@coroutineScope true
            }
            if (first == null) {
                failure("耳机响应超时，请重试")
                return@coroutineScope false
            }
            if (first.report.detected) onReady(first.report.controls.size, owners == 0)
            link.state.first { update ->
                if (update.loading) return@first false
                if (!update.report.detected) {
                    failure(update.status)
                    return@first true
                }
                if (update.pending == null) {
                    memory.store(update.report, now())
                }
                val keepOpen = owners > 0 && update.writable
                display.value = if (keepOpen) update else update.copy(writable = false, pending = null)
                !keepOpen
            }
            false
        } finally {
            // An attach during socket teardown must start a new read, even
            // though this coroutine is still joining its worker.
            if (isActive && !retry) work = null
            worker.cancel()
        }
    }
}
