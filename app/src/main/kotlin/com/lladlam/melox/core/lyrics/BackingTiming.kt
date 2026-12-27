package com.lladlam.melox.core.lyrics

/** Apply a translated [bg] track only to its matching voice, never the lead. */
internal fun LyricLine.translatedBacking(translated: LyricLine?): List<LyricAccompaniment> {
    val annotations = translated?.accompaniment ?: return accompaniment
    if (annotations.isEmpty()) return accompaniment
    return accompaniment.map { vocal ->
        val match = annotations.singleOrNull { it.timeMs == vocal.timeMs } ?: return@map vocal
        if (match.text.isBlank() || match.text == vocal.text) return@map vocal
        vocal.copy(translation = match.text, translationSyllables = match.syllables)
    }
}

/** Fill only missing backing clocks in the presentation copy, after voice assignment. */
internal fun LyricsDocument.withBackingDisplayTiming(): LyricsDocument {
    if (isUnsynchronized || lines.none { it.accompaniment.isNotEmpty() || it.agent?.id == "local:bg" }) return this
    return copy(lines = lines.mapIndexed { index, line ->
        val next = lines.getOrNull(index + 1)?.timeMs
        val lead = if (line.agent?.id == "local:bg" && line.syllables.isEmpty() && line.text.isNotBlank()) {
            val duration = line.durationMs?.takeIf { it > 0 }
                ?: next?.minus(line.timeMs)?.takeIf { it > 0 }?.coerceAtMost(12_000L) ?: 3_000L
            line.copy(durationMs = duration, syllables = line.text.graphemeTiming(line.timeMs, duration),
                timingKind = LyricTimingKind.LineSynchronized)
        } else line
        if (lead.accompaniment.isEmpty()) return@mapIndexed lead
        lead.copy(accompaniment = lead.accompaniment.map { vocal ->
            val words = vocal.syllables.withoutOuterBrackets().filter { it.text.isNotEmpty() }
            val text = vocal.text.withoutOuterBrackets()
            val start = vocal.timeMs
            val authored = words.any { it.text.isNotBlank() && it.endTimeMs > it.startTimeMs }
            val duration = vocal.durationMs?.takeIf { it > 0L }
                ?: words.maxOfOrNull { it.endTimeMs }?.minus(start)?.takeIf { it > 0L }
                ?: listOfNotNull(
                    lead.accompaniment.asSequence().map { it.timeMs }.filter { it > start }.minOrNull(),
                    lead.durationMs?.let { lead.timeMs + it }, next,
                ).filter { it > start }.minOrNull()?.minus(start)?.coerceAtMost(12_000L)
                ?: 3_000L
            // A harmony can start before its lead or sustain past the following line.
            val translation = vocal.translationSyllables.takeIf { !vocal.translation.isNullOrBlank() }.orEmpty()
            val onset = minOf(start, words.minOfOrNull { it.startTimeMs } ?: start,
                translation.minOfOrNull { it.startTimeMs } ?: start)
            val end = maxOf(start + duration, words.maxOfOrNull { it.endTimeMs } ?: start,
                translation.maxOfOrNull { it.endTimeMs } ?: start)
            vocal.copy(
                timeMs = onset,
                durationMs = end - onset,
                text = text,
                syllables = if (authored) words else text.graphemeTiming(start, duration),
                timingKind = if (authored) vocal.timingKind else LyricTimingKind.LineSynchronized,
            )
        })
    })
}

internal fun LyricAccompaniment.asDisplayLine() = LyricLine(
    timeMs = timeMs, durationMs = durationMs, text = text.withoutOuterBrackets(),
    syllables = syllables.withoutOuterBrackets(), agent = agent, timingKind = timingKind,
    translation = translation?.withoutOuterBrackets(),
    translationSyllables = translationSyllables.withoutOuterBrackets().filter { it.text.isNotEmpty() },
)
