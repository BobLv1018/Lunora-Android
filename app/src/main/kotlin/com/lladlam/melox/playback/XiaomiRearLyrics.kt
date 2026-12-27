package com.lladlam.melox.playback

import android.content.Context
import com.lladlam.melox.BuildConfig
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.lyrics.vocalStart
import com.lladlam.melox.platform.xiaomi.HyperOsFocusBridge

internal const val XIAOMI_LYRIC_KEY = "android.media.metadata.LYRIC"
internal const val REAR_LYRICS_SETTING = "xiaomi_rear_lyrics"
private const val REAR_SERVICE = "com.xiaomi.subscreencenter"
private const val MIN_TIMED_LINES = 5
private const val MAX_LRC_CHARS = 64 * 1024

internal fun supportsXiaomiRearLyrics(context: Context): Boolean {
    if (BuildConfig.APPLICATION_ID != "com.kugou.android" || !HyperOsFocusBridge.isXiaomi()) return false
    return runCatching {
        context.packageManager.getApplicationInfo(REAR_SERVICE, 0).enabled
    }.getOrDefault(false)
}

// The rear player parses line-timed LRC and follows the system session clock.
// Shift the timestamps opposite to the offset applied to the in-app playback clock.
internal fun xiaomiRearLrc(document: LyricsDocument, advanceMs: Long): String? {
    if (document.instrumental || document.isUnsynchronized || document.lines.size < MIN_TIMED_LINES) return null
    val timed = sortedMapOf<Long, String>()
    var chars = 0
    for (line in document.lines) {
        val start = line.vocalStart()
        if (start !in 0L..Int.MAX_VALUE.toLong() || line.text.length > MAX_LRC_CHARS) continue
        val at = (start - advanceMs).coerceAtLeast(0L)
        if (at > Int.MAX_VALUE) continue
        // Do not let an embedded newline or bracket in editable lyrics create a new time tag.
        val text = line.text.trim().replace('\n', ' ').replace('\r', ' ')
            .replace('[', '［').replace(']', '］')
        if (text.isBlank()) continue
        val prior = timed[at]
        if (prior == text) continue
        chars += text.length + if (prior == null) 12 else 3
        if (chars > MAX_LRC_CHARS) return null
        timed[at] = if (prior == null) text else "$prior / $text"
    }
    // HyperOS treats shorter documents as missing. Never add fake lines.
    if (timed.size < MIN_TIMED_LINES) return null
    return buildString(chars) {
        for ((at, text) in timed) {
            if (isNotEmpty()) append('\n')
            append('[').append((at / 60_000).toString().padStart(2, '0'))
            append(':').append((at / 1000 % 60).toString().padStart(2, '0'))
            append('.').append((at % 1000).toString().padStart(3, '0'))
            append(']').append(text)
        }
    }.takeIf { it.length <= MAX_LRC_CHARS }
}
