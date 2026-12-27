package com.lladlam.melox.ui.player

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.style.LineBreak
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.core.lyrics.graphemes

internal fun String.requiresShaping(): Boolean = any { c ->
    c.isSurrogate() || c == '\u200d' || c in '\u0590'..'\u0fff' ||
        c in '\u1000'..'\u109f' || c in '\u1780'..'\u17ff' || c in '\ufe00'..'\ufe0f' ||
        c.category == CharCategory.NON_SPACING_MARK || c.category == CharCategory.COMBINING_SPACING_MARK
}

internal data class InkInterval(val offset: Int, val endOffset: Int, val start: Long, val end: Long) {
    fun progress(position: Long): Float = when {
        position <= start -> 0f
        position >= end -> 1f
        else -> (position - start).toFloat() / (end - start)
    }
}

/** Provider offsets are UTF-16, but a curved reveal must never split an accent or surrogate. */
internal fun LyricLine.inkIntervals(): List<InkInterval> {
    if (syllables.isEmpty() || text.isEmpty()) return emptyList()
    val units = text.graphemes()
    val starts = IntArray(units.size + 1)
    units.forEachIndexed { i, unit -> starts[i + 1] = starts[i] + unit.length }
    var offset = 0
    var token = 0
    return buildList {
        for (part in syllables) {
            if (part.text.isEmpty()) continue
            val pos = text.indexOf(part.text, offset).takeIf { it >= 0 } ?: offset
            val until = (pos + part.text.length).coerceAtMost(text.length)
            while (token < units.size && starts[token + 1] <= pos) token++
            val first = token
            while (token < units.size && starts[token] < until) token++
            val count = token - first
            offset = until
            val duration = (part.endTimeMs - part.startTimeMs).coerceAtLeast(1L)
            for (i in first until token) {
                if (units[i].isBlank()) continue
                fun boundary(step: Int) = part.startTimeMs + duration * step / count
                add(InkInterval(starts[i], starts[i+1], boundary(i-first), boundary(i-first+1)))
            }
        }
    }
}

private data class HighlightBand(val span: InkInterval, val bounds: Rect, val rtl: Boolean)

/** Share shaped runs with the layout engine. Two draw calls per line, instead of
 * rasterising one isolated glyph at a time. Time is read only in the draw phase. */
@Composable
internal fun ShapedLyricText(
    line: LyricLine, style: TextStyle, ink: Color, modifier: Modifier,
    timed: Boolean, clock: () -> Long, inactive: Float = .42f,
) {
    val balanced = remember(style) { style.copy(lineBreak = LineBreak.Heading) }
    val timing = remember(line, timed) { if (timed) line.inkIntervals() else emptyList() }
    if (timing.isEmpty()) {
        BasicText(line.text, modifier, balanced.copy(color = ink))
        return
    }
    val position by rememberUpdatedState(clock)
    val layout = remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }
    val feathered = !MeloXSettingsRuntime.reduceMotion && !MeloXSettingsRuntime.lyricReduceMotion &&
        LanyinMotionGlobal.tier != LanyinMotionTier.Low &&
        MeloXSettingsRuntime.lyricRenderingQuality != com.lladlam.melox.ui.settings.MeloXLyricsRenderingQuality.Low
    val dim = ink.copy(alpha = ink.alpha * inactive.coerceIn(.1f, 1f))
    val glow = if (feathered && MeloXSettingsRuntime.lyricGlowEnabled)
        MeloXSettingsRuntime.lyricGlowStrength.coerceIn(0f, 1.5f) else 0f
    val longOnly = MeloXSettingsRuntime.lyricGlowLongTonesOnly
    BasicText(line.text, modifier.drawWithCache {
        val result = layout.value
        val bands = if (result == null) emptyList() else timing.mapNotNull { span ->
            val row = result.getLineForOffset(span.offset)
            var bounds = result.getBoundingBox(span.offset)
            if (bounds.width <= 0f) return@mapNotNull null
            // Include the entire baseline descent, including font fallback and script marks.
            bounds = Rect(bounds.left, result.getLineTop(row), bounds.right, result.getLineBottom(row))
            HighlightBand(span, bounds, result.getBidiRunDirection(span.offset) == ResolvedTextDirection.Rtl)
        }
        // Keep bidi and complex clusters in their original shaped runs. A
        // horizontal mask can be shared across an ordinary LTR visual row.
        val runs = if (result == null || !feathered || bands.any { it.rtl }) emptyList()
            else sweepLayout(bands.map { band ->
                val span = band.span
                SweepCell(result.getLineForOffset(span.offset), band.bounds.left, band.bounds.right,
                    span.start.toFloat(), span.end.toFloat(), 1, 1, false)
            }, style.fontSize.toPx() * MeloXSettingsRuntime.lyricHighlightGradientWidth)
        val mask = Path()
        val halo = if (glow > 0f) androidx.compose.ui.graphics.Shadow(
            color = ink.copy(alpha = .42f * glow * ink.alpha),
            blurRadius = (style.fontSize.toPx() * .20f * glow).coerceIn(1f, 22f),
        ) else null
        val sustained = if (halo != null && longOnly)
            line.syllables.filter { it.endTimeMs - it.startTimeMs >= 550L } else emptyList()
        val end = timing.maxOf { it.end }
        onDrawWithContent {
            val now = position()
            if (result == null || bands.isEmpty() || now >= end) {
                if (result != null) drawText(result, color = ink) else drawContent()
            } else {
                drawContent()
                val shadow = halo?.takeIf { !longOnly || sustained.any { note ->
                    now >= note.startTimeMs && now < note.endTimeMs
                } }
                mask.reset()
                if (runs.isNotEmpty()) {
                    for (run in runs) {
                        val first = bands[run.first].bounds
                        val last = bands[run.until - 1].bounds
                        run.sample(now.toFloat())
                        if (run.edge <= first.left) continue
                        if (run.solid >= last.right) {
                            mask.addRect(first.copy(right = last.right))
                        } else {
                            clipRect(first.left, first.top, last.right, first.bottom) {
                            drawText(result, shadow = shadow, brush = Brush.horizontalGradient(
                                    listOf(ink, ink.copy(alpha = 0f)), run.solid, run.edge))
                            }
                        }
                    }
                } else for (band in bands) {
                    val p = band.span.progress(now)
                    if (p <= 0f) continue
                    val box = band.bounds
                    mask.addRect(if (band.rtl) box.copy(left = box.right - p * box.width)
                        else box.copy(right = box.left + p * box.width))
                }
                if (!mask.isEmpty) clipPath(mask) { drawText(result, color = ink, shadow = shadow) }
            }
        }
    }, balanced.copy(color = dim), onTextLayout = { layout.value = it })
}
