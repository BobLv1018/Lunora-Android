package com.lladlam.melox.ui.player.headset

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import io.github.omegadestroyer.pairfree.protocol.xiaomi.XiaomiModels
import java.io.DataInputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal data class PanelState(
    val report: HeadsetReport = HeadsetReport(),
    val status: String = "正在读取耳机信息…",
    val loading: Boolean = true,
    val writable: Boolean = false,
    val pending: Change? = null,
    val retryable: Boolean = false,
)

/** A foreground probe can be adopted by the product page. It never initiates pairing. */
@SuppressLint("MissingPermission")
internal class HeadsetSession(private val context: Context, private val target: ConnectedHeadset) : HeadsetLink {
    override val state = MutableStateFlow(PanelState())
    private val requests = Channel<Change>(1)

    private val mi = if (target.model.huawei) null else XiaomiModels.fromName(target.model.title)
    private fun publishMi(report: HeadsetReport, message: String, confirmed: Boolean) {
        state.update { old ->
            if (old.pending != null && !confirmed) old.copy(report = report)
            else PanelState(report, message, loading = false, writable = true)
        }
    }

    override fun select(change: Change) {
        val current = state.value
        if (current.writable && current.pending == null && current.report.allows(change.key, change.value) &&
            state.compareAndSet(current, current.copy(pending = change, status = "等待耳机确认…"))) {
            if (!requests.trySend(change).isSuccess) state.update { it.copy(pending = null, status = "请稍后重试") }
        }
    }

    override suspend fun run(): Unit = withContext(Dispatchers.IO) {
        try {
            if (target.device.bondState != BluetoothDevice.BOND_BONDED) {
                state.value = PanelState(loading = false, status = "请先在系统中连接耳机")
                return@withContext
            }
            val model = target.model
            if (model.huawei) {
                try {
                    serial("00001101-0000-1000-8000-00805f9b34fb", HuaweiProtocol(model))
                } catch (e: IOException) {
                    if (state.value.report.detected) throw e
                }
            }
            mi?.let {
                try { target.device.openXiaomiSerial(it, requests, ::publishMi) }
                catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    if (state.value.report.vendorLink) throw e
                }
            }
            if (!state.value.report.detected) readStandardServices()
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            state.value = PanelState(loading = false, status = "系统限制了蓝牙访问，请检查附近设备权限")
        } catch (_: Exception) {
            state.value = PanelState(loading = false, retryable = !state.value.report.detected,
                status = if (mi == null) "耳机控制连接已中断，确认连接后重试" else "控制通道未响应，请关闭其他耳机管理应用后重试")
        } finally {
            requests.close()
        }
    }

    private suspend fun serial(service: String, protocol: HeadsetProtocol) = coroutineScope {
        val socket = target.device.createRfcommSocketToServiceRecord(UUID.fromString(service))
        // Android Socket.connect/read can block even after cancellation. A sibling closes
        // the file descriptor immediately on cancellation or when the handshake expires.
        val guard = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try {
                delay(8500)
                if (socket.isConnected) awaitCancellation()
            } finally { runCatching { socket.close() } }
        }
        try {
            socket.connect()
            ensureActive()
            val input = DataInputStream(socket.inputStream)
            val output = socket.outputStream
            val frames = Channel<ByteArray>(32)
            val reader = launch(Dispatchers.IO) {
                try {
                    while (isActive) frames.send(protocol.readFrame(input))
                } catch (e: Exception) {
                    frames.close(e)
                }
            }
            try {
                suspend fun send(frame: ByteArray) {
                    ensureActive()
                    output.write(frame)
                    output.flush()
                }
                var collecting = true
                suspend fun consume(bytes: ByteArray) {
                    for (reply in protocol.accept(bytes)) send(reply)
                    if (!collecting && protocol.report.detected) state.update { it.copy(report = protocol.report, status =
                        if (it.pending != null) it.status else "已连接") }
                }
                for (frame in protocol.initial()) { send(frame); delay(38) }
                val answered = withTimeoutOrNull(3000) {
                    while (!protocol.report.detected) consume(frames.receive())
                    true
                } == true
                if (!answered) throw IOException("No device response")
                for (frame in protocol.refresh().drop(protocol.initial().size)) {
                    send(frame)
                    delay(44)
                    repeat(6) { frames.tryReceive().getOrNull()?.let { consume(it) } }
                }
                // Collect the last burst before publishing a single consistent page.
                withTimeoutOrNull(310) {
                    while (true) consume(withTimeoutOrNull(105) { frames.receive() } ?: break)
                }
                collecting = false
                state.value = PanelState(protocol.report, "已连接", loading = false, writable = true)
                var nextPoll = android.os.SystemClock.elapsedRealtime() + 30000L
                while (isActive) {
                    val change = requests.tryReceive().getOrNull()
                    if (change != null) {
                        val write = protocol.write(change)
                        if (write != null) {
                            send(write)
                            delay(if (change.key == Setting.Latency) 1050 else 250)
                            send(protocol.verify(change))
                            withTimeoutOrNull(2600) {
                                while (protocol.report.controls[change.key]?.current != change.value) consume(frames.receive())
                            }
                        }
                        val ok = protocol.report.controls[change.key]?.current == change.value
                        state.update { it.copy(pending = null, status = if (ok) "已同步" else "耳机未确认更改，请刷新后重试") }
                    }
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now >= nextPoll) {
                        send(protocol.initial().first())
                        nextPoll = now + 30000L
                    }
                    withTimeoutOrNull(120L) { frames.receive() }?.let { consume(it) }
                }
            } finally { reader.cancel() }
        } finally {
            guard.cancel()
            runCatching { socket.close() }
        }
    }

    // Bluetooth SIG battery, device information and optional volume control services.
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private suspend fun readStandardServices() {
        state.value = PanelState(status = "正在读取标准蓝牙服务…")
        val inbox = Channel<Pair<UUID, ByteArray>>(16)
        val ready = CompletableDeferred<Boolean>()
        val writes = Channel<Boolean>(1)
        val vendor = mi?.let { XiaomiGatt() }
        val callback = object : BluetoothGattCallback() {
            override fun onCharacteristicChanged(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
                vendor?.notification(ch.uuid, value)
            }
            override fun onCharacteristicChanged(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic) {
                if (Build.VERSION.SDK_INT < 33) vendor?.notification(ch.uuid, ch.value ?: return)
            }
            override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                vendor?.descriptor(status)
            }
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    vendor?.close()
                    ready.complete(false)
                    inbox.close()
                    writes.close()
                } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                    if (!runCatching { gatt.discoverServices() }.getOrDefault(false)) ready.complete(false)
                }
            }
            override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                writes.trySend(status == BluetoothGatt.GATT_SUCCESS)
            }
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                ready.complete(status == BluetoothGatt.GATT_SUCCESS)
            }
            override fun onCharacteristicRead(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
                if (Build.VERSION.SDK_INT < 33) inbox.trySend(ch.uuid to
                    if (status == BluetoothGatt.GATT_SUCCESS) ch.value ?: byteArrayOf() else byteArrayOf())
            }
            override fun onCharacteristicRead(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                inbox.trySend(ch.uuid to if (status == BluetoothGatt.GATT_SUCCESS) value else byteArrayOf())
            }
        }
        fun sig(id: String) = UUID.fromString("0000$id-0000-1000-8000-00805f9b34fb")
        val device = target.device
        var report = HeadsetReport()
        if (device.type != BluetoothDevice.DEVICE_TYPE_CLASSIC) {
            val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            if (gatt != null) try {
                val connected = withTimeoutOrNull(4800) { ready.await() } == true
                if (connected && vendor != null) {
                    vendor.open(gatt, mi, writes, requests, ::publishMi)
                }
                val complete = connected && withTimeoutOrNull(3000) {
                    for ((service,id) in listOf("180f" to "2a19","180a" to "2a26","180a" to "2a24","180a" to "2a27")) {
                        val ch = gatt.getService(sig(service))?.getCharacteristic(sig(id)) ?: continue
                        if (ch.properties and BluetoothGattCharacteristic.PROPERTY_READ == 0 || !gatt.readCharacteristic(ch)) continue
                        val (uuid, value) = inbox.receiveCatching().getOrNull() ?: break
                        if (uuid != ch.uuid || value.isEmpty()) continue
                        val old = report
                        report = when (id) {
                            "2a19" -> value.singleOrNull()?.u()?.takeIf { it <= 100 }?.let {
                                old.copy(battery = mapOf("耳机" to Battery(it))) } ?: old
                            "2a26" -> old.copy(firmware = value.textValue())
                            "2a24" -> old.copy(modelCode = value.textValue())
                            else -> old.copy(hardware = value.textValue())
                        }
                    }
                    true
                } == true
                if (complete) {
                    val service = gatt.getService(sig("1844"))
                    val volume = service?.getCharacteristic(sig("2b7d"))
                    val point = service?.getCharacteristic(sig("2b7e"))
                    if (volume != null && volume.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) {
                        val canControl = point != null && point.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
                        suspend fun readLevel(): VolumeState? = withTimeoutOrNull(2200) {
                            if (!gatt.readCharacteristic(volume)) return@withTimeoutOrNull null
                            val response = inbox.receiveCatching().getOrNull() ?: return@withTimeoutOrNull null
                            if (response.first != volume.uuid) return@withTimeoutOrNull null
                            VolumeState.parse(response.second)
                        }
                        fun display(level: VolumeState) {
                            state.update { current ->
                                val settings = if (canControl) mapOf(Setting.Mute to DeviceOption(level.muted, toggle)) else emptyMap()
                                current.copy(report = report.copy(volume = level.level, controls = settings),
                                    writable = canControl, status = "已连接 · 蓝牙 LE Audio", loading = false)
                            }
                        }
                        val level = readLevel()
                        if (level != null) {
                            display(level)
                            if (point != null && canControl) {
                                while (currentCoroutineContext().isActive) {
                                    val change = withTimeoutOrNull(15000L) { requests.receive() }
                                    val latest = readLevel() ?: throw IOException("Volume state unavailable")
                                    display(latest)
                                    if (change == null) continue
                                    val payload = latest.command(change)
                                    if (payload != null) {
                                        val sent = if (Build.VERSION.SDK_INT >= 33) {
                                            gatt.writeCharacteristic(point, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
                                        } else {
                                            point.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                                            point.value = payload
                                            gatt.writeCharacteristic(point)
                                        }
                                        if (!sent || withTimeoutOrNull(2500) { writes.receiveCatching().getOrNull() } != true)
                                            throw IOException("Volume write failed")
                                    }
                                    val actual = readLevel() ?: throw IOException("Missing confirmation")
                                    display(actual)
                                    state.update { it.copy(pending = null, status = if (actual.muted == change.value) "已同步" else "耳机未确认更改") }
                                }
                            }
                        }
                    }
                }
            } finally {
                vendor?.close()
                inbox.close()
                runCatching { gatt.close() }
            }
        }
        state.update { it.copy(report = if (it.report.detected) it.report else report, loading = false,
            writable = false, pending = null, retryable = !report.detected && !it.report.detected,
            status = if (report.detected || it.report.detected) "标准蓝牙信息 · 仅供查看"
            else if (mi != null) "控制通道不可用，请关闭其他耳机管理应用后重试"
            else "未获取到硬件状态，可能由系统或其他应用占用。可稍后重试。") }
    }
}
