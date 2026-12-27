package com.lladlam.melox.ui.layout

import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.input.InputManager
import android.view.InputDevice
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.lladlam.melox.BuildConfig

internal enum class WindowPresentation { Portrait, Landscape, Large, Television }

/** A paired game pad must not turn a touchscreen into a TV. Some boxes report
 * UI_MODE_TYPE_NORMAL even with a D-pad and no touchscreen or leanback flag. */
internal fun useTelevisionShell(
    target: String, television: Boolean, leanback: Boolean,
    normalMode: Boolean, touch: Boolean, remote: Boolean, wide: Boolean,
): Boolean = when (target) {
    "tv" -> true
    "mobile" -> false
    else -> television || leanback || (normalMode && !touch && remote && wide)
}

internal fun LunoraViewport.presentation(television: Boolean) = when {
    television -> WindowPresentation.Television
    paneGap != null || (!constrainedByFold && width >= 600 && height >= 480 &&
        (width < 2 * height || height >= 600)) -> WindowPresentation.Large
    width > height -> WindowPresentation.Landscape
    else -> WindowPresentation.Portrait
}

internal val LocalTelevisionShell = androidx.compose.runtime.compositionLocalOf<Boolean?> { null }

@Composable
internal fun launchPresentation(): WindowPresentation {
    val tv = isLunoraTelevision()
    val frame = LocalLunoraViewport.current
    if (frame != null) return frame.presentation(tv)
    val config = LocalConfiguration.current
    return LunoraViewport(androidx.compose.ui.unit.IntSize(config.screenWidthDp, config.screenHeightDp),
        1f, false).presentation(tv)
}

@Composable
internal fun isLunoraTelevision(): Boolean =
    LocalTelevisionShell.current ?: rememberTelevisionShell(LocalLunoraViewport.current)

private data class DeviceFeatures(
    val touch: Boolean, val leanback: Boolean, val automotive: Boolean,
)

/** Non-certified TV boxes can start without a paired remote or in a small
 * launch window. Only listen for hot-plug events on ambiguous devices. Once
 * TV controls are showing, a sleeping remote must not tear down their UI. */
@Composable
@Suppress("DEPRECATION")
internal fun rememberTelevisionShell(viewport: LunoraViewport?): Boolean {
    val context = LocalContext.current.applicationContext
    val configuration = LocalConfiguration.current
    val mode = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    val features = remember(context) {
        val pm = context.packageManager
        DeviceFeatures(
            pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN),
            pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
                pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION),
            pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE),
        )
    }
    val touch = features.touch || configuration.touchscreen == Configuration.TOUCHSCREEN_FINGER
    val normal = !features.automotive && (mode == Configuration.UI_MODE_TYPE_NORMAL ||
        mode == Configuration.UI_MODE_TYPE_UNDEFINED)
    val width = viewport?.width ?: configuration.screenWidthDp.toFloat()
    val height = viewport?.height ?: configuration.screenHeightDp.toFloat()
    val wide = width >= 600f && width > height
    val target = BuildConfig.LUNORA_TARGET
    val remoteBox = remember(context, mode, touch) { androidx.compose.runtime.mutableStateOf(false) }
    val probe = target == "auto" && normal && !touch && !features.leanback && wide && !remoteBox.value
    val remote = probe && (configuration.navigation == Configuration.NAVIGATION_DPAD ||
        rememberHasRemote(context.getSystemService(InputManager::class.java)))
    if (remote) androidx.compose.runtime.SideEffect { remoteBox.value = true }
    return useTelevisionShell(target, mode == Configuration.UI_MODE_TYPE_TELEVISION, features.leanback,
        normal, touch, remote || remoteBox.value, wide || remoteBox.value)
}

@Composable
private fun rememberHasRemote(manager: InputManager?): Boolean {
    if (manager == null) return false
    fun connected() = runCatching {
        manager.inputDeviceIds.any { id ->
            manager.getInputDevice(id)?.let { device ->
                !device.isVirtual && device.supportsSource(InputDevice.SOURCE_DPAD)
            } == true
        }
    }.getOrDefault(false)
    val result = remember(manager) { androidx.compose.runtime.mutableStateOf(connected()) }
    androidx.compose.runtime.DisposableEffect(manager) {
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) { result.value = connected() }
            override fun onInputDeviceChanged(id: Int) { result.value = connected() }
            override fun onInputDeviceRemoved(id: Int) { result.value = connected() }
        }
        val registered = runCatching {
            manager.registerInputDeviceListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        }.isSuccess
        result.value = connected()
        onDispose { if (registered) runCatching { manager.unregisterInputDeviceListener(listener) } }
    }
    return result.value
}
