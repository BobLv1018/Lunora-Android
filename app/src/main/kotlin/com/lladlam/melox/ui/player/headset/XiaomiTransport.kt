package com.lladlam.melox.ui.player.headset

import android.annotation.SuppressLint
import android.bluetooth.*
import android.os.Build
import io.github.omegadestroyer.pairfree.protocol.xiaomi.*
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

@SuppressLint("MissingPermission")
internal suspend fun BluetoothDevice.openXiaomiSerial(
    model: XiaomiModel, requests: Channel<Change>, publish: (HeadsetReport, String, Boolean) -> Unit
) {
    if (type == BluetoothDevice.DEVICE_TYPE_LE) return
    val known = uuids.orEmpty().map { it.uuid.toString() }
    val services = serialServices.filter { it in known }.ifEmpty { serialServices.take(1) }
    for (service in services) {
        var linked = false
        try {
            coroutineScope {
                val socket = createRfcommSocketToServiceRecord(UUID.fromString(service))
                val guard = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        delay(3200)
                        if (socket.isConnected) awaitCancellation()
                    } finally { runCatching { socket.close() } }
                }
                try {
                    socket.connect()
                    ensureActive()
                    linked = true
                    val stream = socket.inputStream
                    val output = socket.outputStream
                    val frames = Channel<ByteArray>(32)
                    val reader = launch {
                        try {
                            val buffer = ByteArray(2048)
                            while (isActive) {
                                val size = stream.read(buffer)
                                if (size < 0) break
                                if (size > 0) frames.send(buffer.copyOf(size))
                            }
                        } catch (_: IOException) {
                            // The consumer handles disconnect and unavailable channels.
                        } finally { frames.close() }
                    }
                    try {
                        XiaomiController(model).run(frames, { ensureActive(); output.write(it); output.flush() }, requests, publish)
                    } finally { reader.cancel() }
                } finally {
                    guard.cancel()
                    runCatching { socket.close() }
                }
            }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            if (linked) throw e
        }
    }
}

// Same bonded address only. No discovery, pairing, or polling after the panel closes.
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal class XiaomiGatt {
    private fun uuid(id: String) = UUID.fromString("0000$id-0000-1000-8000-00805f9b34fb")
    private val notifyId = uuid("af06")
    private val input = Channel<ByteArray>(64)
    private val subscribed = CompletableDeferred<Boolean>()
    fun notification(id: UUID, bytes: ByteArray) {
        if (id == notifyId && !input.trySend(bytes.copyOf()).isSuccess) input.close()
    }
    fun descriptor(status: Int) { subscribed.complete(status == BluetoothGatt.GATT_SUCCESS) }
    fun close() { subscribed.complete(false); input.close() }

    suspend fun open(gatt: BluetoothGatt, model: XiaomiModel, writes: Channel<Boolean>,
                     requests: Channel<Change>, publish: (HeadsetReport, String, Boolean) -> Unit) {
        val service = gatt.getService(uuid("af00")) ?: return
        val notify = service.getCharacteristic(notifyId) ?: return
        val write = service.getCharacteristic(uuid("af05")) ?: return
        val desc = notify.getDescriptor(uuid("2902")) ?: return
        if (!gatt.setCharacteristicNotification(notify, true)) return
        val payload = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val started = if (Build.VERSION.SDK_INT >= 33)
            gatt.writeDescriptor(desc, payload) == BluetoothStatusCodes.SUCCESS
        else { desc.value = payload; gatt.writeDescriptor(desc) }
        if (!started || withTimeoutOrNull(1800) { subscribed.await() } != true) throw IOException("Notifications unavailable")
        val type = if (write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        XiaomiController(model).run(input, { frame ->
            // Fit even the minimum ATT MTU and serialize GATT operations.
            var offset = 0
            while (offset < frame.size) {
                currentCoroutineContext().ensureActive()
                val part = frame.copyOfRange(offset, minOf(frame.size, offset + 20))
                val sent = if (Build.VERSION.SDK_INT >= 33)
                    gatt.writeCharacteristic(write, part, type) == BluetoothStatusCodes.SUCCESS
                else { write.writeType = type; write.value = part; gatt.writeCharacteristic(write) }
                if (!sent || withTimeoutOrNull(1600) { writes.receiveCatching().getOrNull() } != true)
                    throw IOException("Bluetooth write unavailable")
                offset += part.size
            }
        }, requests, publish)
    }
}
