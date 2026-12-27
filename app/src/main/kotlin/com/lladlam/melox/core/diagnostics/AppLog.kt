package com.lladlam.melox.core.diagnostics

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

internal enum class LogCategory(val title: String) {
    Normal("正常日志"), Warning("警告日志"), Error("错误日志"), Crash("崩溃日志")
}

internal data class AppLog(val id: Long, val category: LogCategory, val time: String, val tag: String, val text: String)

internal object LogDisplay {
    private val header = Regex("""^(\d\d-\d\d\s+\d\d:\d\d:\d\d\.\d+)\s+(\d+)\s+\d+\s+([VDIWEFA])\s+([^:]+):\s?(.*)$""")
    private val secret = Regex("""(?i)\b(authorization|cookie|token|access_token|refresh_token|music_u|music_key|qqmusic_key|qm_keyst|skey|password|passwd|sessionid|pin|uin|user_?id|mobile|phone|验证码)\b["']?\s*[:=]|bearer\s+\S""")
    private val url = Regex("""(?i)(?:https?|content|file)://\S+|/(?:storage|data|sdcard)/\S+""")
    private val phone = Regex("""(?<!\d)1[3-9]\d{9}(?!\d)""")

    fun redact(line: String): String {
        if (secret.containsMatchIn(line)) return "已隐藏包含账号或凭据的日志"
        return phone.replace(url.replace(line, "[地址已隐藏]"), "[号码已隐藏]")
    }

    fun parse(line: String, pid: Int, id: Long): AppLog? {
        val m = header.matchEntire(line.take(4096)) ?: return null
        if (m.groupValues[2].toIntOrNull() != pid) return null
        val kind = when (m.groupValues[3]) {
            "F", "A" -> LogCategory.Crash
            "E" -> if (m.groupValues[4].trim() == "AndroidRuntime" && m.groupValues[5].startsWith("FATAL EXCEPTION"))
                LogCategory.Crash else LogCategory.Error
            "W" -> LogCategory.Warning
            else -> LogCategory.Normal
        }
        return AppLog(id, kind, m.groupValues[1], redact(m.groupValues[4].trim()), redact(m.groupValues[5]))
    }
}

internal data class LogWindow(val entries: List<AppLog> = emptyList(), val stopped: Boolean = false)

/** Keep a single process-filtered reader only while the log screen is in the foreground. */
internal fun watchAppLogs(context: Context): Flow<LogWindow> = callbackFlow<LogWindow> {
    val pid = android.os.Process.myPid()
    val date = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    val crashes = MeloXCrashRecorder.reportsForViewer(context).mapIndexed { i, (stamp, report) ->
        AppLog(-1L - i, LogCategory.Crash, date.format(Date(stamp)), "异常退出",
            report.lineSequence().joinToString("\n") { LogDisplay.redact(it) })
    }
    val recent = ArrayDeque<AppLog>()
    val dirty = AtomicBoolean(false)
    fun snapshot() = synchronized(recent) { recent.reversed() + crashes }
    trySend(LogWindow(crashes))
    val process = try {
        ProcessBuilder("logcat", "-v", "threadtime", "-T", "500", "--pid=$pid", "*:V")
            .redirectErrorStream(true).start()
    } catch (_: Exception) {
        trySend(LogWindow(crashes, stopped = true))
        close()
        return@callbackFlow
    }
    val reader = launch {
        try {
            process.inputStream.bufferedReader().use { stream ->
                var index = 0L
                while (isActive) {
                    val line = stream.readLine() ?: break
                    val entry = LogDisplay.parse(line, pid, ++index) ?: continue
                    synchronized(recent) {
                        if (recent.size >= 500) recent.removeFirst()
                        recent.addLast(entry)
                    }
                    dirty.set(true)
                }
            }
        } catch (_: java.io.IOException) {
            // The process is explicitly closed on navigation and on backgrounding.
        } finally {
            if (isActive) {
                trySend(LogWindow(snapshot(), stopped = true))
                close()
            }
        }
    }
    val publisher = launch {
        while (isActive) {
            delay(300L)
            if (dirty.getAndSet(false)) trySend(LogWindow(snapshot()))
        }
    }
    awaitClose {
        publisher.cancel()
        reader.cancel()
        process.destroy()
    }
}.flowOn(Dispatchers.IO)
