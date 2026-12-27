package com.lladlam.melox.core.lyrics

// Presentation only. Never promote estimated timings to provider quality or save them.
internal fun LyricsDocument.withEnglishDisplayTiming(): LyricsDocument {
    if (isUnsynchronized) return this
    return copy(lines = lines.mapIndexed { index, line ->
        if (line.syllables.isNotEmpty() || !line.text.isLatinLyric()) return@mapIndexed line
        val untilNext = lines.getOrNull(index + 1)?.timeMs?.minus(line.timeMs)?.takeIf { it > 0L }
        val duration = minOf(line.durationMs ?: untilNext ?: 3000L, untilNext ?: Long.MAX_VALUE, 12000L)
        if (duration <= 0) return@mapIndexed line
        val words = englishWords.findAll(line.text).map { match ->
            val start = line.timeMs + duration * match.range.first / line.text.length
            val end = line.timeMs + duration * (match.range.last + 1) / line.text.length
            LyricSyllable(match.value, start, maxOf(start + 1, end))
        }.toList()
        line.copy(syllables = words,
            timingKind = LyricTimingKind.LineSynchronized)
    })
}

private val englishWords = Regex("""\s*\S+\s*""")

private fun String.isLatinLyric(): Boolean {
    val latin = count { it in 'A'..'Z' || it in 'a'..'z' }
    return latin > 0 && latin * 2 > count { it.isLetter() }
}

internal fun LyricLine.timedTranslation(forBacking: Boolean = false): LyricLine? {
    val value = translation?.takeIf { it.isNotBlank() } ?: return null
    val authored = translationSyllables.takeIf { parts ->
        parts.isNotEmpty() && parts.all { it.endTimeMs > it.startTimeMs } &&
            parts.joinToString("") { it.text }.trim() == value.trim()
    }
    val timing = authored ?: run {
        if (!forBacking && !text.isLatinLyric()) return null
        val vocals = syllables.filter { it.text.isNotBlank() && it.endTimeMs > it.startTimeMs }
        if (vocals.isEmpty()) return null
        val units = value.graphemes()
        // Spread graphemes over voiced time. Keep silence between phrases out of the sweep.
        val total = vocals.sumOf { it.endTimeMs - it.startTimeMs }
        var part = 0
        var consumed = 0L
        fun time(at: Long, start: Boolean): Long {
            while (part < vocals.lastIndex) {
                val next = consumed + vocals[part].endTimeMs - vocals[part].startTimeMs
                if (at < next || (at == next && !start)) break
                consumed = next
                part++
            }
            return vocals[part].startTimeMs + (at - consumed)
        }
        units.mapIndexed { i, unit ->
            val begin = time(total * i / units.size, true)
            val end = time(total * (i + 1) / units.size, false)
            LyricSyllable(unit, begin, maxOf(begin + 1, end))
        }
    }
    return LyricLine(timeMs, durationMs, value, timing, agent = agent,
        timingKind = if (authored == null) LyricTimingKind.LineSynchronized else LyricTimingKind.Precise)
}
