package com.lladlam.melox.ui.player

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRoute2Info
import android.media.MediaRouter
import android.media.MediaRouter2
import android.media.RouteDiscoveryPreference
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lladlam.melox.dlna.DlnaSession
import com.lladlam.melox.lan.MeloXLanOutputMode
import com.lladlam.melox.lan.MeloXLanSession
import com.lladlam.melox.miplay.MiPlaySession
import com.lladlam.melox.usb.MeloXUsbAudioSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal enum class OutputIcon { Phone, Headphones, Stems, Buds, Open, Wired, Speaker, Car, Usb }

internal data class PlayerRoute(val name: String, val icon: OutputIcon, val path: String, val remote: Boolean = false)

private val localPhone = PlayerRoute("本机", OutputIcon.Phone, "扬声器")

internal fun bluetoothIcon(model: String, speaker: Boolean = false): OutputIcon {
    val name = model.lowercase().filter { it.isLetterOrDigit() }
    fun matches(vararg keys: String) = keys.any(name::contains)
    return when {
        matches("车载", "tesla", "carkit", "caraudio", "bmw", "carplay", "xiaomisu7", "xiaomiyu7") -> OutputIcon.Car
        speaker || matches("speaker", "soundlink", "音箱", "音响", "jblflip", "jblcharge", "soundcoremotion", "小爱同学") -> OutputIcon.Speaker
        matches("airpodsmax", "wh1000", "whch", "headphone", "头戴", "beatsstudio3", "beatssolo",
            "beatsstudiopro", "qc35", "qc45", "momentum4", "hd450", "majoriv", "majorv") -> OutputIcon.Headphones
        matches("openfit", "openrun", "openbuds", "shokz", "freeclip", "开放式", "骨传导", "耳夹", "ambie") -> OutputIcon.Open
        matches("wf1000", "wfc", "galaxybudsfe", "galaxybuds2", "galaxybudspro", "galaxybudslive",
            "pixelbuds", "studiobuds", "quietcomfortearbuds", "airdots", "buds4active", "豆式") -> OutputIcon.Buds
        matches("airpods", "freebuds", "buds", "enco", "earpods", "tws", "ds540", "真无线", "earfun") -> OutputIcon.Stems
        else -> OutputIcon.Headphones
    }
}

private fun isBluetooth(type: Int) = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID -> true
    else -> false
}

@SuppressLint("MissingPermission")
private fun bluetoothModel(context: Context, device: AudioDeviceInfo?): String? {
    if (Build.VERSION.SDK_INT < 28 || device == null ||
        (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED)) return null
    return runCatching {
        val address = device.address.takeIf { it.isNotBlank() } ?: return null
        context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address)?.name
    }.getOrNull()
}

// Query the media policy, never just pick the first paired/available headset.
@Suppress("DEPRECATION")
private fun activeSystemOutput(context: Context): PlayerRoute {
    val manager = context.getSystemService(AudioManager::class.java) ?: return localPhone
    val device = if (Build.VERSION.SDK_INT >= 33) runCatching {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        manager.getAudioDevicesForAttributes(attributes).firstOrNull()
    }.getOrNull() else null
    val selected = if (Build.VERSION.SDK_INT >= 34) runCatching {
        MediaRouter2.getInstance(context).systemController.selectedRoutes.firstOrNull()?.let { it.type to it.name.toString() }
    }.getOrNull() else null
    val legacy = if (selected == null && device == null) runCatching {
        context.getSystemService(MediaRouter::class.java)?.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
    }.getOrNull() else null
    val type = device?.type ?: selected?.first ?: when {
        legacy?.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH || manager.isBluetoothA2dpOn ->
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        manager.isWiredHeadsetOn -> AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        else -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
    }
    if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) return localPhone
    val routedName = selected?.takeIf { it.first == type || (isBluetooth(it.first) && isBluetooth(type)) }?.second
    val product = device?.productName?.toString()?.trim().orEmpty().takeUnless { it == Build.MODEL }.orEmpty()
    if (isBluetooth(type)) {
        val model = bluetoothModel(context, device).orEmpty()
        val name = routedName.orEmpty().ifBlank { product }.ifBlank { model }
            .ifBlank { legacy?.name?.toString().orEmpty() }.ifBlank { "蓝牙音频" }
        val le = type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
            type == AudioDeviceInfo.TYPE_BLE_BROADCAST
        return PlayerRoute(name, bluetoothIcon("$model $name $product", type == AudioDeviceInfo.TYPE_BLE_SPEAKER),
            if (le) "蓝牙 LE Audio" else "蓝牙")
    }
    return when (type) {
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES ->
            PlayerRoute("有线耳机", OutputIcon.Wired, "有线")
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY ->
            PlayerRoute(product.ifBlank { "USB 音频" }, if (type == AudioDeviceInfo.TYPE_USB_HEADSET) OutputIcon.Wired
                else OutputIcon.Usb, "USB")
        else -> PlayerRoute(routedName.orEmpty().ifBlank { product }.ifBlank { "系统输出" }, OutputIcon.Speaker, "系统输出")
    }
}

@RequiresApi(34)
private fun observeSelectedRoute(context: Context, refresh: () -> Unit): () -> Unit {
    val router = MediaRouter2.getInstance(context)
    val callback = object : MediaRouter2.ControllerCallback() {
        override fun onControllerUpdated(controller: MediaRouter2.RoutingController) = refresh()
    }
    val routes = object : MediaRouter2.RouteCallback() {
        override fun onRoutesUpdated(routes: List<MediaRoute2Info>) = refresh()
    }
    router.registerControllerCallback(context.mainExecutor, callback)
    runCatching {
        router.registerRouteCallback(context.mainExecutor, routes,
            RouteDiscoveryPreference.Builder(listOf(MediaRoute2Info.FEATURE_LIVE_AUDIO), false).build())
    }
    return {
        runCatching { router.unregisterControllerCallback(callback) }
        runCatching { router.unregisterRouteCallback(routes) }
        Unit
    }
}

@Composable
internal fun rememberPlayerRoute(): PlayerRoute {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var version by remember { mutableIntStateOf(0) }
    var route by remember { mutableStateOf(localPhone) }
    DisposableEffect(context, lifecycle) {
        val manager = context.getSystemService(AudioManager::class.java)
        val changes = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { version++ }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { version++ }
        }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) version++ }
        lifecycle.addObserver(observer)
        runCatching { manager?.registerAudioDeviceCallback(changes, Handler(Looper.getMainLooper())) }
        val stop = runCatching {
            if (Build.VERSION.SDK_INT >= 34) observeSelectedRoute(context) { version++ }
            else {
                val router = context.getSystemService(MediaRouter::class.java)
                val cb = object : MediaRouter.SimpleCallback() {
                    override fun onRouteSelected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) { version++ }
                    override fun onRouteChanged(router: MediaRouter, info: MediaRouter.RouteInfo) { version++ }
                }
                router?.addCallback(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, cb)
                val remove: () -> Unit = { router?.removeCallback(cb) }
                remove
            }
        }.getOrNull()
        onDispose {
            lifecycle.removeObserver(observer)
            runCatching { manager?.unregisterAudioDeviceCallback(changes) }
            runCatching { stop?.invoke() }
        }
    }
    LaunchedEffect(version) {
        if (version > 0) delay(90)
        route = withContext(Dispatchers.IO) { runCatching { activeSystemOutput(context) }.getOrDefault(localPhone) }
    }
    MeloXUsbAudioSession.device?.let { return PlayerRoute(it.productName ?: "USB 音频", OutputIcon.Usb, "USB 独占", true) }
    MiPlaySession.device?.let { return PlayerRoute(it.name, OutputIcon.Speaker, "Mi Play", true) }
    DlnaSession.device?.let { return PlayerRoute(it.name, OutputIcon.Speaker, "DLNA", true) }
    if (MeloXLanSession.mode != MeloXLanOutputMode.Local) MeloXLanSession.device?.let {
        return PlayerRoute(it.name, OutputIcon.Speaker, "局域网", true)
    }
    return route
}
