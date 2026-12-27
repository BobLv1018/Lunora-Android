package com.lladlam.melox.ui.player.headset

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

internal class ConnectedHeadset(
    val model: HeadsetModel,
    val device: BluetoothDevice,
    val routeLabel: String,
)

internal class HeadsetList(
    val devices: List<ConnectedHeadset>,
    val needsPermission: Boolean,
    val restricted: Boolean,
    val request: () -> Unit,
    val active: Boolean,
    val displayOnly: HeadsetModel? = null,
    val slots: Map<BluetoothDevice, HeadsetSlot>,
)

internal val LocalHeadsets = compositionLocalOf<HeadsetList?> { null }

// Accessed on the main thread. Identical model names alone are not device IDs.
private val readings = mutableMapOf<Pair<BluetoothDevice, HeadsetModel>, HeadsetMemory>()

@SuppressLint("MissingPermission")
private suspend fun profileDevices(app: Context, adapter: BluetoothAdapter, type: Int): List<BluetoothDevice> =
    withTimeoutOrNull(1800L) {
        suspendCancellableCoroutine { callback ->
            val delivered = AtomicBoolean()
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    try {
                        if (callback.isActive && delivered.compareAndSet(false, true)) {
                            val devices = runCatching { proxy.connectedDevices.toList() }
                            callback.resumeWith(devices)
                        }
                    } finally {
                        runCatching { adapter.closeProfileProxy(profile, proxy) }
                    }
                }
                override fun onServiceDisconnected(profile: Int) = Unit
            }
            if (!adapter.getProfileProxy(app, listener, type) && delivered.compareAndSet(false, true)) callback.resume(emptyList())
        }
    }.orEmpty()

private fun hasPermission(ctx: Context) = Build.VERSION.SDK_INT < 31 ||
    ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
@Composable
internal fun rememberConnectedHeadsets(): HeadsetList {
    val app = LocalContext.current.applicationContext
    var tick by remember { mutableIntStateOf(0) }
    var foreground by remember { mutableStateOf(false) }
    var verified by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(hasPermission(app)) }
    var restricted by remember { mutableStateOf(false) }
    var displayOnly by remember { mutableStateOf<HeadsetModel?>(null) }
    var devices by remember { mutableStateOf<List<ConnectedHeadset>>(emptyList()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = hasPermission(app)
        restricted = !allowed
        tick++
    }
    LifecycleResumeEffect(app) {
        foreground = true
        allowed = hasPermission(app)
        tick++
        onPauseOrDispose {
            foreground = false
            verified = false
        }
    }
    DisposableEffect(app, foreground, allowed) {
        if (!allowed || !foreground) return@DisposableEffect onDispose {}
        val changes = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // An event is a hint only. Never trust device identities from broadcast extras.
                tick++
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        runCatching { ContextCompat.registerReceiver(app, changes, filter, ContextCompat.RECEIVER_EXPORTED) }
        val audio = app.getSystemService(AudioManager::class.java)
        val cb = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { tick++ }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { tick++ }
        }
        runCatching { audio?.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper())) }
        onDispose {
            runCatching { app.unregisterReceiver(changes) }
            runCatching { audio?.unregisterAudioDeviceCallback(cb) }
        }
    }
    LaunchedEffect(foreground, tick, allowed) {
        if (!allowed) {
            devices = emptyList()
            readings.clear()
            verified = false
        }
        if (!foreground) return@LaunchedEffect
        delay(120)
        displayOnly = withContext(Dispatchers.IO) {
            runCatching { app.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                ?.filter { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
                ?.firstNotNullOfOrNull { HeadsetCatalog.identify(it.productName.toString()) } }.getOrNull()
        }
        if (!allowed) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            val found = linkedMapOf<String, ConnectedHeadset>()
            var denied = false
            try {
                val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
                if (adapter != null && adapter.isEnabled) {
                    fun add(device: BluetoothDevice, product: String = "") {
                        val modelName = device.name.orEmpty()
                        val label = if (Build.VERSION.SDK_INT >= 30) device.alias.orEmpty() else ""
                        val model = sequenceOf(modelName, product, label).mapNotNull(HeadsetCatalog::identify)
                            .firstOrNull() ?: return
                        if (device.bondState != BluetoothDevice.BOND_BONDED) return
                        found[device.address] = ConnectedHeadset(model, device, label.ifBlank { modelName })
                    }
                    if (Build.VERSION.SDK_INT >= 28) {
                        app.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                            ?.filter { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
                            ?.forEach {
                                if (BluetoothAdapter.checkBluetoothAddress(it.address)) {
                                    add(adapter.getRemoteDevice(it.address), it.productName.toString())
                                }
                            }
                    }
                    // A second headset may be connected without being the active media sink.
                    val types = buildList {
                        add(BluetoothProfile.A2DP)
                        if (Build.VERSION.SDK_INT >= 33) add(BluetoothProfile.LE_AUDIO)
                        add(BluetoothProfile.HEADSET)
                    }
                    types.map { type ->
                        async {
                            try { profileDevices(app, adapter, type) }
                            catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { null }
                        }
                    }.awaitAll().forEach { list ->
                        if (list == null) denied = true else list.forEach { add(it) }
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { denied = true }
            found.values.toList() to denied
        }
        readings.keys.retainAll(result.first.map { it.device to it.model }.toSet())
        devices = result.first
        verified = true
        restricted = result.second && devices.isEmpty()
    }
    val active = foreground && allowed && verified
    val slots = mutableMapOf<BluetoothDevice, HeadsetSlot>()
    for (item in devices) key(item.device, item.model) {
        val scope = rememberCoroutineScope()
        val slot = remember {
            val memory = readings.getOrPut(item.device to item.model) { HeadsetMemory() }
            HeadsetSlot(scope, memory = memory, onReady = { count, preload ->
                android.util.Log.i("LunoraHeadset", "Ready preload=$preload controls=$count")
            }) { HeadsetSession(app, item) }
        }
        DisposableEffect(slot, active) {
            if (active) slot.resume()
            onDispose { slot.pause() }
        }
        slots[item.device] = slot
    }
    return HeadsetList(devices, !allowed, restricted, {
        if (!hasPermission(app) && Build.VERSION.SDK_INT >= 31) ask.launch(Manifest.permission.BLUETOOTH_CONNECT)
        else tick++
    }, active, displayOnly.takeIf { devices.isEmpty() }, slots)
}
