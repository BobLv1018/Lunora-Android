package com.lladlam.melox.ui.tv

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.onFocusChanged
import androidx.lifecycle.compose.currentStateAsState
import com.lladlam.melox.lan.MeloXLanPermissions
import com.lladlam.melox.lan.MeloXLanRuntime
import com.lladlam.melox.core.provider.local.LocalMediaScanner
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.ui.legal.MeloXLegalDocument
import com.lladlam.melox.ui.legal.MeloXLegalDocumentDialog
import com.lladlam.melox.ui.settings.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal const val TvSettingsPlayerKey = "tv-player-settings"
// Position in tvAppearance. This row may be completely outside the first viewport.
internal const val TvSettingsPlayerIndex = 1

/** Single-press choices keep the same focus target even if the theme/layout changes. */
internal fun LazyListScope.tvAppearance(openPlayerSettings: () -> Unit) {
    item(key = "theme-mode") {
        val app = LocalContext.current
        val mode = MeloXSettingsRuntime.themeMode
        val label = when (mode) {
            MeloXThemeMode.System -> "跟随系统"
            MeloXThemeMode.Light -> "浅色"
            MeloXThemeMode.Dark -> "深色"
        }
        TvAction("明暗模式", Modifier.fillMaxWidth(), details = label, cursor = "theme-mode") {
            val choices = MeloXThemeMode.entries
            MeloXSettingsPreferences.setString(app, "theme_mode", choices[(mode.ordinal + 1) % choices.size].name)
        }
    }
    item(key = TvSettingsPlayerKey) {
        TvAction("播放器设置", Modifier.fillMaxWidth(), details = "唱片、歌词和分场景背景",
            cursor = TvSettingsPlayerKey, onClick = openPlayerSettings)
    }
    item { TvToggle("减少动态效果", "reduce_motion", false) }
    item { TvToggle("节日问候与装饰", "festival_greetings", true) }
    item { TvToggle("记录播放历史", "feature_history", true) }
    item(key = "home-weather") {
        com.lladlam.melox.ui.discovery.WeatherGreeting(Modifier.fillMaxWidth(), inSettings = true)
    }
    item(key = "config-export") {
        TvAction("导出配置", Modifier.fillMaxWidth(), details = "保存偏好设置，不含登录信息",
            onClick = rememberSettingsExport())
    }
    item(key = "config-import") {
        TvAction("导入配置", Modifier.fillMaxWidth(), details = "选择 Lunora 配置文件",
            onClick = rememberSettingsImport())
    }
    item {
        var privacy by remember { mutableStateOf(false) }
        TvAction("隐私政策", Modifier.fillMaxWidth()) { privacy = true }
        if (privacy) MeloXLegalDocumentDialog(MeloXLegalDocument.PrivacyPolicy) { privacy = false }
    }
    item(key = "lan-receiver") { TvLanReceiver() }
}

@Composable
internal fun TvLanReceiver() {
    val context = LocalContext.current
    val lifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = lifecycle == androidx.lifecycle.Lifecycle.State.RESUMED
    var enabled by remember { mutableStateOf(MeloXLanRuntime.isEnabled(context)) }
    var granted by remember { mutableStateOf(MeloXLanPermissions.has(context)) }
    var receiving by remember { mutableStateOf(false) }
    var showCode by remember { mutableStateOf(false) }
    fun change(to: Boolean) {
        showCode = false
        MeloXLanRuntime.setEnabled(context, to)
        enabled = to
        receiving = MeloXLanRuntime.receiving()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (it) change(true)
    }
    LaunchedEffect(active, enabled, granted) {
        showCode = false
        if (!active) return@LaunchedEffect
        granted = MeloXLanPermissions.has(context)
        if (enabled && granted) {
            MeloXLanRuntime.ensureStarted(context)
            while (true) {
                receiving = MeloXLanRuntime.receiving()
                kotlinx.coroutines.delay(4000)
            }
        }
    }
    LaunchedEffect(showCode) {
        if (showCode) {
            kotlinx.coroutines.delay(30_000)
            showCode = false
        }
    }
    androidx.compose.foundation.layout.Column {
        TvAction("局域网秒播接收", Modifier.fillMaxWidth(), selected = enabled && granted, details = when {
            !enabled -> "已关闭，仅在可信网络中开启"
            !granted -> "未获得局域网权限，按确认关闭接收"
            !receiving -> "已开启，等待播放服务或端口可用"
            else -> "可接收 · " + MeloXLanRuntime.deviceName(context)
        }) {
            if (enabled) change(false)
            else if (MeloXLanPermissions.has(context)) change(true)
            else permission.launch(MeloXLanPermissions.permission())
        }
        if (enabled && granted && receiving) {
            TvAction("本机配对码", Modifier.fillMaxWidth().onFocusChanged { if (!it.hasFocus) showCode = false },
                details = if (active && showCode) MeloXLanRuntime.pin(context) else "按确认查看，30 秒后隐藏") {
                showCode = !showCode
            }
        }
    }
}

@Composable
private fun TvToggle(label: String, key: String, default: Boolean) {
    val app = LocalContext.current
    val selected = booleanSetting(key, default)
    TvAction(label, Modifier.fillMaxWidth(), details = if (selected) "已开启" else "已关闭") {
        MeloXSettingsPreferences.setBoolean(app, key, !selected)
    }
}

@Composable
internal fun TvScanLocal() {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("读取电视或存储设备上的音乐") }
    fun scan() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val count = LocalMediaScanner(app, LocalMusicRepository(app)).scanAll().size
                note = "已读取 $count 首，请在本地音乐中查看"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                note = "读取失败，请检查存储设备或权限后重试"
            } finally {
                busy = false
            }
        }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) scan() else note = "未获得音乐权限，可在系统设置中允许"
    }
    TvAction("扫描本地音乐", Modifier.fillMaxWidth(), details = if (busy) "正在读取音乐…" else note) {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        if (app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) scan()
        else if (!busy) request.launch(permission)
    }
}
