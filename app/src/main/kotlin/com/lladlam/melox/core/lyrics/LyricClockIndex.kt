package com.lladlam.melox.core.lyrics

/** Display time is media position + advance. Invert the same adjustment on
 * every surface, including negative calibration. A timestamp on an early
 * credit or blank token must not send a tap back into the previous verse. */
internal fun LyricLine.seekPositionMs(advanceMs: Long): Long {
    val voice = vocalStart().coerceAtLeast(0L)
    return if (advanceMs < 0 && voice > Long.MAX_VALUE + advanceMs) Long.MAX_VALUE
    else (voice - advanceMs).coerceAtLeast(0L)
}

/**
 * A document is immutable. Build one interval index for overlapping voices, then
 * look up the live window with a binary search. The render loop advances word
 * masks independently, so the scroll coroutine can sleep until a vocal boundary.
 */
internal class LyricClockIndex(private val lines: List<LyricLine>) {
    private class Span(val from: Long, val until: Long, val row: Int)
    private val spans = ArrayList<Span>(lines.size)
    private val prefixEnds: LongArray
    private val boundaries: LongArray

    init {
        val times = Points()
        lines.forEachIndexed { index, line ->
            fun add(at: Long, original: Long, duration: Long?, words: List<LyricSyllable>) {
                val timed = duration != null || words.isNotEmpty()
                val until = maxOf(
                    safeEnd(original, duration ?: 0L),
                    words.maxOfOrNull { it.endTimeMs } ?: original,
                    safeEnd(at, 1L),
                )
                times.add(original)
                if (at != original) times.add(at)
                if (timed) times.add(until)
                spans.add(Span(at, until, index))
            }
            add(line.vocalStart(), line.timeMs, line.durationMs, line.syllables)
            line.accompaniment.forEach { harmony ->
                val first = harmony.syllables.firstVoice() ?: harmony.timeMs
                add(first, harmony.timeMs, harmony.durationMs, harmony.syllables)
            }
        }
        boundaries = times.sorted()
        spans.sortBy { it.from }
        var max = Long.MIN_VALUE
        prefixEnds = LongArray(spans.size) { i ->
            max = maxOf(max, spans[i].until)
            max
        }
    }

    fun active(time: Long): Set<Int> {
        var lo = 0
        var hi = spans.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (spans[mid].from <= time) lo = mid + 1 else hi = mid
        }
        var row = -1
        var multiple: MutableSet<Int>? = null
        for (i in lo - 1 downTo 0) {
            if (prefixEnds[i] <= time) break
            val span = spans[i]
            if (time >= span.until || span.row == row) continue
            if (row < 0) row = span.row
            else {
                if (multiple == null) multiple = linkedSetOf(row)
                multiple.add(span.row)
            }
        }
        return multiple ?: if (row < 0) emptySet() else setOf(row)
    }

    private val wordEvents: LongArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val events = Points()
        fun add(words: List<LyricSyllable>) {
            words.forEach { events.add(it.startTimeMs); events.add(it.endTimeMs) }
        }
        lines.forEach { line ->
            add(line.syllables)
            add(line.romanizationSyllables)
            add(line.translationSyllables)
            line.accompaniment.forEach { add(it.syllables); add(it.translationSyllables) }
        }
        events.sorted()
    }

    fun nextBoundary(time: Long): Long? = boundaries.after(time)
    fun nextEvent(time: Long): Long? {
        val line = nextBoundary(time)
        val word = wordEvents.after(time)
        return if (line == null) word else if (word == null) line else minOf(line, word)
    }

    private fun LongArray.after(time: Long): Long? {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (this[mid] <= time) lo = mid + 1 else hi = mid
        }
        return getOrNull(lo)
    }

    private class Points {
        private var count = 0
        private var values = LongArray(64)
        fun add(t: Long) {
            if (count == values.size) values = values.copyOf(values.size * 2)
            values[count++] = t
        }
        fun sorted(): LongArray = values.copyOf(count).apply { sort() }
    }
}

private fun safeEnd(start: Long, duration: Long): Long {
    if (duration <= 0) return start
    return if (start > Long.MAX_VALUE - duration) Long.MAX_VALUE else start + duration
}

private fun List<LyricSyllable>.firstVoice(): Long? =
    firstOrNull { it.startTimeMs >= 0 && it.endTimeMs > it.startTimeMs && it.text.isNotBlank() }?.startTimeMs

internal fun LyricLine.vocalStart(): Long =
    syllables.firstVoice() ?: romanizationSyllables.firstVoice() ?: timeMs
