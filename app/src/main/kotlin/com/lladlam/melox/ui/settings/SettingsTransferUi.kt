package com.lladlam.melox.ui.settings

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lladlam.melox.BuildConfig
import com.lladlam.melox.ui.glass.MeloXIosListRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun Context.notice(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

private inline fun Context.pickDocument(launch: () -> Unit) {
    try {
        launch()
    } catch (_: ActivityNotFoundException) {
        notice("设备没有可用的系统文件选择器")
    } catch (_: SecurityException) {
        notice("系统不允许打开文件选择器")
    }
}

@Composable
internal fun rememberSettingsExport(): () -> Unit {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var writing by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null && !writing) scope.launch {
            writing = true
            try {
                require(uri.scheme == ContentResolver.SCHEME_CONTENT)
                val count = SettingsTransfer.export(app, uri)
                app.notice("已导出 ${count} 项设置")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                app.notice("导出失败，请检查可用空间或选择其他文件夹")
            } finally {
                writing = false
            }
        }
    }
    if (writing) TransferProgress("正在导出配置")
    return {
        if (!writing) app.pickDocument {
            save.launch("Lunora-${BuildConfig.APPLICATION_ID}-${BuildConfig.VERSION_NAME}.json")
        }
    }
}

@Composable
internal fun rememberSettingsImport(onImported: () -> Unit = {}): () -> Unit {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val afterImport by rememberUpdatedState(onImported)
    var progress by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<SettingsDocument?>(null) }
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null && progress == null) scope.launch {
            progress = "正在检查配置"
            try {
                require(uri.scheme == ContentResolver.SCHEME_CONTENT)
                preview = SettingsTransfer.preview(app, uri)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: java.io.IOException) {
                app.notice("无法读取文件，请重新选择本机上的配置文件")
            } catch (_: Exception) {
                app.notice("配置无效或版本不兼容，请选择 Lunora 导出的 JSON 文件")
            } finally {
                progress = null
            }
        }
    }
    progress?.let { TransferProgress(it) }
    preview?.let { document ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("导入 ${document.count} 项设置？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Lunora ${document.version}\n${document.source}")
                    Text("仅替换文件中包含的设置。账号、音乐文件、收藏和播放历史保持不变。自定义背景图和音源脚本需要重新选择。")
                }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    if (preview != null && progress == null) {
                        preview = null
                        progress = "正在导入配置"
                        scope.launch {
                            try {
                                SettingsTransfer.restore(app, document)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                app.notice("保存配置失败，请检查设备空间后重试")
                                return@launch
                            } finally {
                                progress = null
                            }
                            app.notice("已导入 ${document.count} 项设置")
                            afterImport()
                        }
                    }
                }) { Text("确认导入") }
            },
        )
    }
    return {
        if (progress == null && preview == null) app.pickDocument { open.launch(arrayOf("*/*")) }
    }
}

@Composable
private fun TransferProgress(label: String) {
    androidx.compose.ui.window.Dialog(onDismissRequest = {}) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Text(label)
            }
        }
    }
}

@Composable
internal fun SettingsTransferRows(onImported: () -> Unit) {
    val save = rememberSettingsExport()
    val restore = rememberSettingsImport(onImported)
    SettingsGlassGroup {
        MeloXIosListRow("导出配置", subtitle = "保存外观、标签栏、歌词、音质与播放偏好，不含登录信息",
            showTopSeparator = false, onClick = save)
        MeloXIosListRow("导入配置", subtitle = "从任一包名的 Lunora 配置文件恢复", onClick = restore)
    }
}
