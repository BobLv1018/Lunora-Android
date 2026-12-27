package com.lladlam.melox.ui.player

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** Visual glyphs are in physical text order. Never interpolate across a line
 * break, a backwards run, a rest or simultaneous independent voices. */
internal data class SweepCell(
    val row: Int, val left: Float, val right: Float, val start: Float, val end: Float,
    val wordLength: Int, val syllableLength: Int, val insideWord: Boolean,
)

internal fun sweepJoins(a: SweepCell, b: SweepCell): Boolean =
    a.row == b.row && b.left >= a.left && b.start >= a.start && b.end > a.end &&
        (b.start - a.end) in -40f..120f

internal fun featherRatio(last: Boolean, cell: SweepCell): Float = when {
    last -> 1f
    cell.wordLength <= 2 -> .5f
    cell.insideWord && cell.syllableLength <= 2 -> .25f
    else -> .12f
}

// Array indices match the premeasured ink. Sampling writes two numbers per run,
// so neither the path nor a per-pixel mask has to be allocated on a frame.
internal class SweepRun(val first: Int, val until: Int, cells: List<SweepCell>, width: Float) {
    private val times = FloatArray((until - first) * 2)
    private val opaque = FloatArray(times.size)
    private val clear = FloatArray(times.size)
    var solid = 0f
        private set
    var edge = 0f
        private set

    init {
        val feather = width.coerceAtLeast(.5f)
        for (i in first until until) {
            val n = 2 * (i - first)
            val cell = cells[i]
            times[n] = if (n == 0) cell.start else max(times[n-1], cell.start)
            times[n+1] = max(times[n], cell.end)
            if (n == 0) {
                opaque[n] = cell.left - feather
                clear[n] = cell.left
            } else {
                // During a word space pause the previous edge holds steady.
                opaque[n] = opaque[n-1]
                clear[n] = clear[n-1]
            }
            val last = i == until - 1
            val ratio = featherRatio(last, cell)
            val x = if (last) cell.right else (cell.right + cells[i+1].left) * .5f
            // Clamp each edge independently. A narrow letter after a wide one
            // must not dim a pixel that was already lit.
            opaque[n+1] = max(opaque[n], x - (if (last) 0f else feather * (1f-ratio)))
            clear[n+1] = max(clear[n], x + feather * ratio)
        }
    }

    fun sample(ms: Float) {
        val last = times.lastIndex
        if (ms < times[0]) { solid = opaque[0]; edge = clear[0]; return }
        if (ms >= times[last]) { solid = opaque[last]; edge = clear[last]; return }
        var left = 0
        var right = last
        while (right - left > 1) {
            val mid = (left + right) ushr 1
            if (times[mid] <= ms) left = mid else right = mid
        }
        val t = (ms - times[left]) / (times[right] - times[left])
        solid = opaque[left] + (opaque[right] - opaque[left]) * t
        edge = clear[left] + (clear[right] - clear[left]) * t
    }
}

internal fun sweepLayout(cells: List<SweepCell>, width: Float): List<SweepRun> = buildList {
    var first = 0
    for (i in cells.indices) {
        if (i == cells.lastIndex || !sweepJoins(cells[i], cells[i+1])) {
            add(SweepRun(first, i+1, cells, width))
            first = i + 1
        }
    }
}

// Closed form critically damped motion follows the playback clock, including
// backwards seeks. The lift is independent of tempo and syllable duration.
internal fun sungLift(elapsedMs: Float): Float {
    if (elapsedMs <= 0f) return 0f
    if (elapsedMs >= 850f) return 1f
    val t = elapsedMs / 84f
    return 1f - (1f + t) * exp(-t)
}

private val chant = Regex("""[\p{L}]{1,5}(?:[-‐‑–—][\p{L}]{1,5}){2,}""")

internal fun rhythmicOffsets(text: String): BooleanArray {
    val skipped = BooleanArray(text.length)
    for (match in chant.findAll(text)) skipped.fill(true, match.range.first, match.range.last + 1)
    return skipped
}

internal fun Char.groupAsWord(): Boolean =
    this in 'a'..'z' || this in 'A'..'Z' || this in '\uac00'..'\ud7a3' ||
        (this in '\u00c0'..'\u024f' && isLetter())

internal fun lyricFrameLimit(request: Int, low: Boolean, high: Boolean, reduced: Boolean): Int =
    min(request.coerceIn(30, 120), when {
        low || reduced -> 30
        high -> 120
        else -> 60
    })
