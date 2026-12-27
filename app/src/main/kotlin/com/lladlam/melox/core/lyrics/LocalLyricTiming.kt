package com.lladlam.melox.core.lyrics

import java.util.Locale
import kotlin.math.abs

internal fun localLyricDurationMatches(audioMs: Long, lyricsMs: Long?): Boolean =
    audioMs <= 0L || (lyricsMs != null && lyricsMs > 0L && abs(audioMs - lyricsMs) <= 2500L)

internal fun LyricsDocument.hasLocalClock() =
    !isUnsynchronized && lines.isNotEmpty() && lines.any { it.timeMs > 0 || it.syllables.isNotEmpty() }

// Credit timestamps are for display, not the start of the vocal. Keep the file
// intact and let the player's prelude countdown run until the first actual line.
internal fun LyricsDocument.forLocalPlayback(): LyricsDocument {
    if (isUnsynchronized) return this
    val first = lines.indexOfFirst { it.syllables.isNotEmpty() || it.accompaniment.isNotEmpty() || !it.isVocalCredit() }
    if (first <= 0 || lines[first].timeMs < 4_000L) return this
    return copy(lines = lines.drop(first))
}

/** Keep the exact lines and timestamps from this file. A richer edition can
 * supply syllables for matched lines, never its intro, omissions or extra verses. */
internal fun LyricsDocument.withLocalWordTiming(other: LyricsDocument): LyricsDocument {
    if (!hasLocalClock() || other.isUnsynchronized || lines.any { it.syllables.isNotEmpty() }) return this
    fun String.key() = filter(Char::isLetterOrDigit).lowercase()
    val indexed = other.lines.filter { it.syllables.isNotEmpty() }.groupBy { it.text.key() }
    if (indexed.isEmpty()) return this
    val used = hashSetOf<Long>()
    var count = 0
    val merged = lines.mapIndexed { index, line ->
        val key = line.text.key()
        if (key.isEmpty() || line.accompaniment.isNotEmpty()) return@mapIndexed line
        val match = indexed[key]?.filter { it.timeMs !in used && abs(it.timeMs - line.timeMs) <= 1200L }
            ?.minByOrNull { abs(it.timeMs - line.timeMs) } ?: return@mapIndexed line
        val words = match.syllables
        if (words.joinToString("") { it.text }.key() != key || words.any { it.endTimeMs <= it.startTimeMs }) {
            return@mapIndexed line
        }
        val start = words.first().startTimeMs
        val end = words.last().endTimeMs
        val room = lines.getOrNull(index + 1)?.timeMs?.minus(line.timeMs) ?: line.durationMs ?: (end - start)
        if (room < 100 || end <= start || end - start > room * 3 / 2) return@mapIndexed line
        val span = minOf(end - start, room)
        fun at(ms: Long) = line.timeMs + (ms - start).coerceIn(0L, end - start) * span / (end - start)
        val aligned = words.map { it.copy(startTimeMs = at(it.startTimeMs), endTimeMs = at(it.endTimeMs)) }
        if (aligned.any { it.startTimeMs >= it.endTimeMs }) return@mapIndexed line
        count++
        used += match.timeMs
        line.copy(syllables = aligned, timingKind = LyricTimingKind.Precise)
    }
    // One matching chorus or a shared title is not evidence for the entire version.
    return if (count >= minOf(3, lines.size) && count * 2 >= lines.size) copy(lines = merged) else this
}

/** Keep millisecond timestamps in the editable representation, and retain rich
 * voice/translation data in the app when the user changes only title or artwork. */
internal fun LyricsDocument.editableLyrics(): String = lines.joinToString("\n") {
    if (isUnsynchronized) it.text else {
        val t = it.timeMs.coerceAtLeast(0L)
        String.format(Locale.ROOT, "[%02d:%02d.%03d]", t / 60000, t / 1000 % 60, t % 1000) + it.text
    }
}

/** Shift every clock, including backing vocals that start ahead of the lead. */
private fun LyricLine.retimed(delta: Long): LyricLine {
    if (delta == 0L) return this
    fun time(t: Long): Long =
        if (delta > 0L) t.coerceIn(0L, Long.MAX_VALUE - delta) + delta
        else (t.coerceAtLeast(0L) + delta).coerceAtLeast(0L)
    fun span(t: Long, duration: Long?) = duration?.let {
        val durationMs = it.coerceIn(0L, Long.MAX_VALUE - t.coerceAtLeast(0L))
        (time(t + durationMs) - time(t)).coerceAtLeast(0L)
    }
    fun words(list: List<LyricSyllable>) = list.map {
        it.copy(startTimeMs = time(it.startTimeMs), endTimeMs = time(it.endTimeMs))
    }
    return copy(
        timeMs = time(timeMs), durationMs = span(timeMs, durationMs),
        syllables = words(syllables), translationSyllables = words(translationSyllables),
        romanizationSyllables = words(romanizationSyllables),
        accompaniment = accompaniment.map {
            it.copy(timeMs = time(it.timeMs), durationMs = span(it.timeMs, it.durationMs),
                syllables = words(it.syllables), translationSyllables = words(it.translationSyllables))
        },
    )
}

internal fun LyricsDocument.shiftedBy(delta: Long): LyricsDocument {
    if (delta == 0L) return this
    require(!isUnsynchronized) { "请先添加时间标签，再整体校时" }
    require(delta in -3_600_000L..3_600_000L)
    return copy(lines = lines.map { it.retimed(delta) })
}

/** A plain LRC editing surface cannot represent all voices. Reconcile intact cues
 * first, then retimed ones, without guessing which repeated chorus was removed. */
internal fun editedLyrics(text: String, original: LyricsDocument?): LyricsDocument? {
    val input = text.trim()
    if (input.isEmpty()) return null
    if (original != null && input == original.editableLyrics().trim()) return original
    val parsed = LyricFileParser.parse(input).takeIf { it.lines.isNotEmpty() } ?: return null
    require(parsed.lines.size <= 5_000) { "歌词不能超过 5000 行" }
    if (original == null || original.isUnsynchronized || parsed.isUnsynchronized ||
        parsed.lines.any { it.syllables.isNotEmpty() || it.accompaniment.isNotEmpty() }) return parsed

    val available = original.lines.indices.groupBy { original.lines[it].timeMs to original.lines[it].text.trim() }
        .mapValues { ArrayDeque(it.value) }
    val used = BooleanArray(original.lines.size)
    val matched = IntArray(parsed.lines.size) { index ->
        val line = parsed.lines[index]
        available[line.timeMs to line.text]?.removeFirstOrNull()?.also { used[it] = true } ?: -1
    }
    val byText = original.lines.indices.filterNot { used[it] }.groupBy { original.lines[it].text.trim() }
    val pending = parsed.lines.indices.filter { matched[it] < 0 }.groupingBy { parsed.lines[it].text }.eachCount()
    val lines = parsed.lines.mapIndexed { i, line ->
        val source = when {
            matched[i] >= 0 -> matched[i]
            pending[line.text] == 1 -> byText[line.text]?.singleOrNull()
            original.lines.size == parsed.lines.size && !used[i] && original.lines[i].text.trim() == line.text -> i
            else -> null
        } ?: return@mapIndexed line
        val old = original.lines[source]
        val shifted = old.retimed(line.timeMs - old.timeMs)
        if (shifted.timingKind == LyricTimingKind.LineSynchronized && shifted.syllables.isEmpty()) {
            shifted.copy(durationMs = line.durationMs)
        } else shifted
    }
    return parsed.copy(lines = lines, quality = LyricQuality.Authored,
        pseudoTimingAllowed = original.pseudoTimingAllowed)
}
