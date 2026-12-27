package com.lladlam.melox.ui.player

import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.lyrics.LyricSource
import kotlin.math.abs

internal fun selectedLyricSource(auto: Boolean, key: String) =
    if (auto) LyricAutoSource.entries.find { it.name == key } else null

internal fun LyricsDocument.timedShare(): Double {
    if (isUnsynchronized || lines.isEmpty()) return 0.0
    val usable = lines.count { line ->
        line.syllables.any { it.endTimeMs > it.startTimeMs && it.text.isNotBlank() }
    }
    return usable.toDouble() / lines.size
}

internal fun LyricsDocument.fitsRecording(durationMs: Long): Boolean {
    if (isUnsynchronized || durationMs <= 0 || lines.isEmpty()) return true
    val last = lines.maxOf { it.timeMs }
    if (last > durationMs + 1800L) return false
    // Do not let a timed preview or a credits-only fragment displace the complete recording.
    return durationMs < 60_000 || last >= minOf(20_000L, durationMs/5) || instrumental
}

internal fun compatibleWordUpgrade(base: LyricsDocument, incoming: LyricsDocument): Boolean {
    if (incoming.timedShare() < .60 || incoming.timedShare() + .05 < base.timedShare()) return false
    if (base.lines.isEmpty()) return true
    if (incoming.lines.size * 2 < base.lines.size || incoming.lines.size > 2 * base.lines.size) return false
    val positions = incoming.lines.groupBy { normalizeLyricMatchText(it.text) }
    var comparable = 0
    var matched = 0
    for (line in base.lines) {
        val key = normalizeLyricMatchText(line.text)
        if (key.isEmpty()) continue
        comparable++
        val match = positions[key] ?: continue
        if (base.isUnsynchronized || match.any { abs(it.timeMs - line.timeMs) <= 1600L }) matched++
    }
    return comparable > 0 && matched * 100 >= comparable * 60
}

internal fun rankLyricCandidates(input: List<AutoLyricCandidate>): AutoLyricCandidate? {
    val usable = input.filter { it.document.lines.isNotEmpty() }
    val maxLines = usable.maxOfOrNull { it.document.lines.size } ?: return null
    val longest = usable.maxOf { it.document.lines.maxOf { line -> line.timeMs } }
    return usable.maxWithOrNull(compareBy<AutoLyricCandidate> {
        val doc = it.document
        val coverage = doc.timedShare()
        val size = doc.lines.size.toDouble() / maxLines
        val span = if (longest < 5000L) 1.0 else doc.lines.maxOf { line -> line.timeMs }.toDouble() / longest
        val fragment = maxLines >= 6 && size < .45 && span < .55
        when {
            fragment -> -100
            doc.isUnsynchronized -> 0
            coverage >= .60 -> 100 + (coverage * 25).toInt() + (span * 12).toInt() +
                (if (doc.source == LyricSource.AmlL) 3 else 0)
            doc.source == LyricSource.AmlL -> 10
            else -> 30 + (span * 10).toInt()
        }
    }.thenBy { -it.priority })
}
