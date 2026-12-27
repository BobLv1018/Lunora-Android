package com.lladlam.melox.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lladlam.melox.core.diagnostics.*
import com.lladlam.melox.ui.MeloXBottomContentClearance
import com.lladlam.melox.ui.MeloXInterruptiblePage
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.meloXMorphOrigin
import com.lladlam.melox.ui.theme.meloXAccent
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlinx.coroutines.*

@Composable
private fun LogCategory.ink(): Color {
    val dark = isMeloXDarkTheme()
    return when (this) {
        LogCategory.Normal -> if (dark) Color(0xFF79DCC0) else Color(0xFF006B55)
        LogCategory.Warning -> if (dark) Color(0xFFFFCC6B) else Color(0xFF894B00)
        LogCategory.Error -> MaterialTheme.colorScheme.error
        LogCategory.Crash -> if (dark) Color(0xFFDBACFF) else Color(0xFF783AA6)
    }
}

@Composable
internal fun AppLogsScreen(title: String, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var window by remember { mutableStateOf(LogWindow()) }
    var category by remember { mutableStateOf<LogCategory?>(null) }
    var query by remember { mutableStateOf("") }
    var paused by remember { mutableStateOf<LogWindow?>(null) }
    var detail by remember { mutableStateOf<AppLog?>(null) }
    var open by remember { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<LogWindow?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var export by remember { mutableStateOf<List<AppLog>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lifecycle, retry) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            watchAppLogs(app).collect { window = it }
        }
    }
    val shown = frozen ?: paused ?: window
    val entries = shown.entries
    val counts = remember(entries) { entries.groupingBy { it.category }.eachCount() }
    val visible = remember(entries, category, query) {
        val q = query.trim()
        entries.filter { (category == null || it.category == category) &&
            (q.isEmpty() || it.tag.contains(q, true) || it.text.contains(q, true)) }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val rows = export
        export = emptyList()
        if (uri != null) scope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    checkNotNull(app.contentResolver.openOutputStream(uri)).bufferedWriter().use { writer ->
                        rows.forEach { writer.appendLine("${it.time} [${it.category.title}] ${it.tag}  ${it.text}") }
                    }
                }
                "已导出 ${rows.size} 条日志"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) { "保存失败，请检查目标位置" }
        }
    }
    LaunchedEffect(category, query) { list.scrollToItem(0) }
    Box(Modifier.fillMaxSize()) {
        MeloXPinnedListPage(title, onBack, MeloXBottomContentClearance, listState = list, edgeFeedback = false) {
            item(key = "summary") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (shown.stopped) "日志流已停止" else if (paused != null) "已暂停显示" else "实时记录",
                            modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = {
                            if (shown.stopped) { paused = null; retry++ }
                            else paused = if (paused == null) window else null
                        }) { Text(if (shown.stopped) "重试" else if (paused == null) "暂停" else "继续") }
                        TextButton(enabled = visible.isNotEmpty(), onClick = {
                            export = visible
                            save.launch("Lunora-logs.txt")
                        }) { Text("导出") }
                    }
                    for (pair in LogCategory.entries.chunked(2)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (kind in pair) {
                                val selected = category == kind
                                val ink = kind.ink()
                                Row(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                                    .background(if (selected) ink.copy(alpha = .18f) else MaterialTheme.colorScheme.surface)
                                    .clickable { category = if (selected) null else kind }
                                    .padding(horizontal = 14.dp, vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(kind.title, color = ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                    Text((counts[kind] ?: 0).toString(), color = ink, fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Text("仅显示本进程最近 500 条日志和本机最近 10 份崩溃报告。导出前请确认内容。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
                    message?.let { Text(it, color = meloXAccent(), fontSize = 13.sp) }
                    MeloXGlassTextField(query, { query = it }, Modifier.fillMaxWidth(),
                        placeholder = { Text("搜索模块或日志内容") })
                    Text((category?.title ?: "全部日志") + " · " + visible.size, fontWeight = FontWeight.SemiBold)
                }
            }
            if (visible.isEmpty()) item(key = "empty") {
                Text(if (shown.stopped) "系统未返回日志，点击重试" else if (query.isBlank()) "暂无记录" else "没有匹配的记录",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
            items(visible, key = { it.id }) { row ->
                Column(Modifier.fillMaxWidth().meloXMorphOrigin("log_${row.id}", sourceCornerRadius = 16.dp)
                    .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
                    .clickable { frozen = shown; detail = row; open = true }.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.tag, color = row.category.ink(), fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(row.time, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(row.text, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                        lineHeight = 19.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
        MeloXInterruptiblePage(visible = open, originKey = detail?.let { "log_${it.id}" },
            originCornerRadius = 16.dp, modifier = Modifier.fillMaxSize(), onBack = { open = false },
            onExitFinished = { if (!open) { detail = null; frozen = null } }) {
            detail?.let { row ->
                MeloXPinnedListPage(row.category.title, { open = false }, MeloXBottomContentClearance, edgeFeedback = false) {
                    item {
                        Text(row.tag, color = row.category.ink(), fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text(row.time, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item {
                        SelectionContainer {
                            Text(row.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 20.sp)
                        }
                    }
                }
            }
        }
    }
}
