package com.lladlam.melox.miplay

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lladlam.melox.dlna.DlnaSession
import com.lladlam.melox.lan.MeloXLanRuntime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Xiaomi owns the network protocol and audio capture; our player remains the live audio source. */
internal object MiPlaySession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var available by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var devices by mutableStateOf<List<MiPlayDevice>>(emptyList())
        private set
    var device by mutableStateOf<MiPlayDevice?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var volume by mutableStateOf<Float?>(null)
        private set
    val active: Boolean get() = device != null
    private var transport: MiPlayTransport? = null
    private val roster = MiPlayRoster()
    private var scanning = false
    private var discovery: Job? = null
    var emptyResult by mutableStateOf(false)
        private set

    private fun discover(refresh: Boolean = false) {
        val client = transport ?: return
        discovery?.cancel()
        val now = SystemClock.elapsedRealtime()
        if (refresh) roster.invalidate(now)
        if (roster.expire(now)) devices = roster.devices
        emptyResult = false
        client.scan(true)
        discovery = scope.launch {
            client.requestDevices()
            var tick = 0
            while (scanning && ready && client === transport) {
                delay(1_000)
                tick++
                // The service restarts discovery itself. Explicit stop/start can flush its cache.
                if (tick == 5 && devices.isEmpty() && !busy && !active) client.scan(true)
                if (tick % 12 == 0 || (roster.rechecking && tick % 2 == 1) ||
                    (devices.isEmpty() && (tick == 2 || tick == 6 || tick == 9))) {
                    client.requestDevices()
                }
                if (roster.rechecking && roster.expire(SystemClock.elapsedRealtime())) {
                    devices = roster.devices
                    Log.i("MeloXMiPlay", "Discovery recheck complete, remaining=${devices.size}")
                }
                emptyResult = tick >= 10 && devices.isEmpty() && !active
            }
        }
    }

    fun refresh(context: Context) {
        if (!scanning || busy || active) return
        if (ready && error == null) discover(refresh = true)
        else if (error != null || transport == null) setPanelVisible(context, true)
    }
    private var handshake: MiPlayHandshake? = null
    var connectingId by mutableStateOf<String?>(null)
        private set
    var phase by mutableStateOf(MiPlayHandshake.Phase.Checking)
        private set
    private var initTimeout: Job? = null
    private var volumeJob: Job? = null
    private var desiredVolume: Float? = null

    fun setPanelVisible(context: Context, visible: Boolean) {
        scanning = visible
        discovery?.cancel()
        emptyResult = false
        roster.invalidate(SystemClock.elapsedRealtime())
        if (!visible) {
            cancelConnection()
            if (ready) transport?.scan(false)
            return
        }
        if (roster.expire(SystemClock.elapsedRealtime())) devices = roster.devices
        available = runCatching { context.packageManager.getPackageInfo(MiPlayTransport.PACKAGE, 0) }.isSuccess
        if (!available) return
        if (transport != null && error != null && !active && !busy) {
            transport?.close(); transport = null; ready = false
        }
        if (transport == null) {
            error = null
            transport = MiPlayTransport(context, listener)
            initTimeout?.cancel()
            initTimeout = scope.launch {
                delay(15_000)
                if (!ready) error = "等待小米妙播服务初始化超时"
            }
            transport?.bind()
        } else if (ready) discover()
    }

    private val listener = object : MiPlayTransport.Listener {
        override fun onReady() {
            ready = true; error = null; initTimeout?.cancel()
            Log.i("MeloXMiPlay", "Private audio client initialized")
            if (scanning) discover()
        }
        override fun onDevice(id: String, name: String, room: String?) {
            if (!scanning && device?.id != id) return
            val found = roster.seen(id, name, room) ?: return
            emptyResult = false
            val updated = roster.devices
            if (updated.size != devices.size) Log.i("MeloXMiPlay", "Discovered devices=${updated.size}")
            devices = updated
            if (device?.id == id) device = found
        }
        override fun onLost(id: String?) {
            roster.lost(id, SystemClock.elapsedRealtime())
            // Connected outputs are tracked independently of the discovery cache.
        }
        override fun onConnection(id: String?, state: Int) {
            Log.i("MeloXMiPlay", "Audio route connection state=$state")
            if (id.isNullOrBlank()) return
            handshake?.onState(id, state)
            if (device?.id == id && state <= 0) {
                device = null; volume = null
                error = "小米妙播设备已断开（$state）"
            }
        }
        override fun onVolume(id: String?, value: Double) {
            if (id != null && device?.id == id && value.isFinite()) volume = (value / 100).toFloat().coerceIn(0f, 1f)
        }
        override fun onError(message: String) {
            initTimeout?.cancel()
            error = message
            cancelConnection()
            Log.w("MeloXMiPlay", message)
            if (message.contains("服务已断开") || message.contains("服务未连接")) {
                discovery?.cancel()
                ready = false; device = null; volume = null
                roster.invalidate(SystemClock.elapsedRealtime())
            }
        }
    }

    private suspend fun confirmTarget(client: MiPlayTransport, request: MiPlayHandshake): Boolean {
        repeat(2) { attempt ->
            if (request.cancelled || !scanning || !ready || client !== transport) return false
            val result = CompletableDeferred<Boolean>()
            client.requestDevices(request.id) { supported, present ->
                result.complete(present || (!supported && roster.confirmed(request.id)))
            }
            if (withTimeoutOrNull(1_500) { result.await() } == true && roster.confirmed(request.id)) return true
            if (attempt == 0 && !request.cancelled) {
                if (!active) client.scan(true)
                delay(1_000)
            }
        }
        roster.lost(request.id, SystemClock.elapsedRealtime())
        return false
    }

    suspend fun cast(target: MiPlayDevice): Boolean = withContext(Dispatchers.Main) {
        val client = transport ?: return@withContext false
        if (!scanning || !ready || busy) return@withContext false
        if (device?.id == target.id) return@withContext true
        val request = MiPlayHandshake(target.id)
        handshake = request
        busy = true; error = null; connectingId = target.id
        try {
            val result = request.connect(
                checkOnline = { confirmTarget(client, request) },
                prepare = {
                    com.lladlam.melox.usb.MeloXUsbAudioSession.stop()
                    DlnaSession.disconnect(resumeLocal = true)
                    MeloXLanRuntime.stopCastSender()
                    MeloXLanRuntime.stopHostTogether()
                    if (MeloXLanRuntime.isGuestTogether()) MeloXLanRuntime.stopGuestTogether()
                    releaseRoute()
                },
                play = { client.play(target.id) },
                stop = { client.stop(target.id) },
                phase = {
                    phase = it
                    Log.i("MeloXMiPlay", "Output connection phase=$it")
                },
            )
            Log.i("MeloXMiPlay", "Output connection result=$result")
            when (result) {
                MiPlayHandshake.Result.Connected -> {
                    device = devices.firstOrNull { it.id == target.id } ?: target
                    volume = null
                    client.queryVolume(target.id)
                }
                MiPlayHandshake.Result.Offline -> error = "音箱已离线或设备标识已更新，请重新搜索后选择。"
                MiPlayHandshake.Result.Rejected -> error = "妙播未能建立连接。请检查音箱是否被占用，或尝试系统输出。"
                MiPlayHandshake.Result.TimedOut -> error = "等待音箱连接超时，请检查网络后重试。"
                MiPlayHandshake.Result.Cancelled -> Unit
            }
            result == MiPlayHandshake.Result.Connected
        } finally {
            handshake = null; connectingId = null; busy = false
        }
    }

    fun cancelConnection() { handshake?.cancel() }

    fun disconnect() {
        cancelConnection()
        releaseRoute()
    }

    private fun releaseRoute() {
        device?.let { transport?.stop(it.id) }
        device = null; volume = null
        volumeJob?.cancel(); desiredVolume = null
    }

    fun changeVolume(value: Float) {
        if (!active) return
        volume = value.coerceIn(0f, 1f); desiredVolume = volume
        if (volumeJob?.isActive == true) return
        volumeJob = scope.launch {
            while (desiredVolume != null) {
                val target = device ?: break
                val next = desiredVolume ?: break
                desiredVolume = null
                transport?.volume(target.id, next.toDouble() * 100)
                delay(100)
            }
        }
    }
}
