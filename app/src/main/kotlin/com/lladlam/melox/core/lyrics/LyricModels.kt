package com.lladlam.melox.core.lyrics

import java.text.BreakIterator
import java.util.Locale

data class LyricSyllable(
    val text: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
)

/** Authored word timing and LRC-inferred display durations must not be conflated. */
enum class LyricTimingKind { Precise, LineSynchronized }

enum class LyricHighlightStrategy {
    /**
     * The active line is the one whose start time has passed. This matches most
     * line-level renderers and is the historical default.
     */
    LineStart,

    /**
     * The active line only changes once its first authored syllable has started.
     * Providers that return a lead-in marker before the first word (common in
     * YRC/QRC/TTML) therefore keep the previous line highlighted until the vocal
     * actually begins.
     */
    FirstSyllableOrLineStart,
}

data class LyricAgent(
    val id: String,
    val name: String,
    val alignment: LyricAgentAlignment = LyricAgentAlignment.Normal,
)

enum class LyricAgentAlignment { Normal, Flipped, Center }

data class LyricAccompaniment(
    val timeMs: Long,
    val durationMs: Long? = null,
    val text: String,
    val syllables: List<LyricSyllable> = emptyList(),
    val translation: String? = null,
    val romanization: String? = null,
    val agent: LyricAgent? = null,
    val timingKind: LyricTimingKind = LyricTimingKind.Precise,
    val translationSyllables: List<LyricSyllable> = emptyList(),
)

enum class LyricSource { Netease, QQMusic, Kugou, AppleMusic, AmlL, Local }

enum class LyricQuality { Fallback, LineSynchronized, WordSynchronized, Authored }

data class LyricLine(
    val timeMs: Long,
    val durationMs: Long? = null,
    val text: String,
    val syllables: List<LyricSyllable> = emptyList(),
    val translation: String? = null,
    val adaptTranslation: Boolean = false,
    val romanization: String? = null,
    val romanizationSyllables: List<LyricSyllable> = emptyList(),
    val agent: LyricAgent? = null,
    val timingKind: LyricTimingKind = LyricTimingKind.Precise,
    val accompaniment: List<LyricAccompaniment> = emptyList(),
    val translationSyllables: List<LyricSyllable> = emptyList(),
)

/** Paragraph/line markers can precede both voices; compare actual vocal onsets. */
internal fun LyricAccompaniment.precedesLead(line: LyricLine): Boolean {
    fun vocalStart(syllables: List<LyricSyllable>, fallback: Long): Long =
        syllables.asSequence()
            .filter { it.text.isNotBlank() && it.startTimeMs >= 0L && it.endTimeMs > it.startTimeMs }
            .minOfOrNull { it.startTimeMs } ?: fallback

    return vocalStart(syllables, timeMs) < vocalStart(line.syllables, line.timeMs)
}

data class LyricsDocument(
    val lines: List<LyricLine>,
    val source: LyricSource = LyricSource.Local,
    val quality: LyricQuality = LyricQuality.Fallback,
    /** Whether line-timed lyrics may be expanded into synthetic per-grapheme timing. */
    val pseudoTimingAllowed: Boolean = true,
    /** Local model provenance; generated upgrades may finish after the AMLL early-update window. */
    val autoSyncModelKey: String? = null,
    /** Lyrics resolved by the audio-fingerprint fallback; may arrive at any playback position. */
    val recognitionFallback: Boolean = false,
    /** Plain lyric text has no playback clock; render it as a manually scrollable document. */
    val isUnsynchronized: Boolean = false,
    val instrumental: Boolean = false,
) {
    val emptyMessage: String get() = if (instrumental && lines.isEmpty()) InstrumentalMessage else "暂无歌词"

    // A copy (edit, timing upgrade, language change) starts with a new index.
    @Transient @Volatile private var indexCache: LyricClockIndex? = null
    internal fun clock(): LyricClockIndex = indexCache ?: LyricClockIndex(lines).also { indexCache = it }

    fun highlightedIndex(positionMs: Long, strategy: LyricHighlightStrategy = LyricHighlightStrategy.LineStart): Int? {
        if (isUnsynchronized || lines.isEmpty()) return null
        var low = 0
        var high = lines.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                low = mid + 1
            } else {
                high = mid
            }
        }
        var index = low - 1
        if (strategy == LyricHighlightStrategy.FirstSyllableOrLineStart) {
            // A line header can appear seconds before its first sung syllable. This
            // applies to the first line and to consecutive overlapping lead-ins too.
            while (index >= 0 && positionMs < lines[index].vocalStart()) index--
        }
        return index.takeIf { it >= 0 }
    }
}

/**
 * Gives ordinary LRC lines a stable grapheme timeline so the same renderer can
 * animate both YRC and line-timed lyrics. Real YRC syllables are never replaced.
 *
 * Provider fallbacks can opt out with [LyricsDocument.pseudoTimingAllowed]. This
 * prevents a plain LRC fallback from becoming an expensive fake word-by-word
 * document when the provider did not actually return word timing.
 */
fun LyricsDocument.withPseudoTiming(): LyricsDocument {
    if (isUnsynchronized || !pseudoTimingAllowed) return this
    return copy(
        lines = lines.mapIndexed { index, line ->
            if (line.syllables.isNotEmpty() || line.text.isBlank()) return@mapIndexed line
            val nextStart = lines.getOrNull(index + 1)?.timeMs
            val duration = (line.durationMs ?: nextStart?.minus(line.timeMs) ?: 3_000L)
                .coerceIn(400L, 12_000L)
            line.copy(syllables = line.text.graphemeTiming(line.timeMs, duration))
        },
    )
}

internal fun String.graphemes(): List<String> {
    val iterator = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(this@graphemes) }
    return buildList {
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            add(substring(start, end))
            start = end
            end = iterator.next()
        }
    }
}

internal fun String.graphemeTiming(startMs: Long, duration: Long): List<LyricSyllable> {
    val units = graphemes()
    fun weight(unit: String) = if (unit.isBlank()) 0.35 else 1.0
    val total = units.sumOf(::weight).coerceAtLeast(1.0)
    var consumed = 0.0
    return units.mapIndexed { index, unit ->
        val start = startMs + (duration * consumed / total).toLong()
        consumed += weight(unit)
        val end = startMs + if (index == units.lastIndex) duration else (duration * consumed / total).toLong()
        LyricSyllable(unit, start, end.coerceAtLeast(start + 1L))
    }
}

object NeteaseLyricParser {
    // Translation LRCs from different providers are often authored against a
    // slightly different vocal onset than the primary YRC.  A 750ms window
    // drops otherwise valid foreign-language annotations line by line.
    private const val ANNOTATION_TOLERANCE_MS = 1_500L
    private val lrcTimestamp = Regex("\\[(\\d+):(\\d+(?:[.:]\\d+)?)\\]")
    private val yrcSyllableTiming = Regex("""\((\d+),(\d+)(?:,-?\d+)?\)""")

    fun parse(
        yrc: String,
        lrc: String,
        translatedYrc: String = "",
        translatedLrc: String = "",
        romanizedYrc: String = "",
        romanizedLrc: String = "",
    ): LyricsDocument {
        val yrcLines = parseYrc(yrc)
        val lrcLines = parseLrc(lrc)
        val primary = if (yrcLines.isNotEmpty()) yrcLines else lrcLines
        if (primary.isEmpty()) return LyricsDocument(emptyList())

        val translated = selectSecondary(translatedYrc, translatedLrc)
        val romanized = selectSecondary(romanizedYrc, romanizedLrc)
        val alignedTranslations = alignSecondary(primary, translated)
        val alignedRomanizations = alignSecondary(primary, romanized)

        return LyricsDocument(
            primary.mapIndexed { index, line ->
                val translationLine = alignedTranslations.getOrNull(index)
                val romanizationLine = alignedRomanizations.getOrNull(index)
                line.copy(
                    translation = annotationText(line, translationLine),
                    translationSyllables = translationLine?.syllables.orEmpty(),
                    accompaniment = line.translatedBacking(translationLine),
                    romanization = annotationText(line, romanizationLine),
                    romanizationSyllables = romanizationLine?.syllables.orEmpty(),
                )
            },
        )
    }

    fun parseLrc(source: String): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        val offset = Regex("""(?im)^\s*\[offset\s*:\s*([+-]?\d+)\s*]""")
            .find(source.removePrefix("\uFEFF"))?.groupValues?.get(1)?.toIntOrNull() ?: 0
        for (raw in source.lineSequence()) {
            val matches = lrcTimestamp.findAll(raw).toList()
            if (matches.isEmpty()) continue
            val text = raw.substring(matches.last().range.last + 1).trim()
            if (text.isBlank()) continue

            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2]
                    .replace(':', '.')
                    .toDoubleOrNull() ?: continue
                result += LyricLine(
                    timeMs = (kotlin.math.round((minutes * 60.0 + seconds) * 1000.0).toLong() - offset).coerceAtLeast(0),
                    timingKind = LyricTimingKind.LineSynchronized,
                    text = text,
                )
            }
        }
        return inferDurations(result.sortedBy { it.timeMs })
    }

    fun parseYrc(source: String): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        for (raw in source.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("[bg:", ignoreCase = true)) {
                val close = line.indexOf(']')
                if (close > 4 && result.isNotEmpty()) {
                    val timing = line.substring(4, close).split(',')
                    val start = timing.getOrNull(0)?.toLongOrNull() ?: continue
                    val duration = timing.getOrNull(1)?.toLongOrNull()?.coerceAtLeast(1L) ?: continue
                    val content = line.substring(close + 1)
                    val parsed = parseYrc("[$start,$duration]$content").firstOrNull() ?: continue
                    // Some [bg] tracks use offsets relative to the backing onset.
                    val words = parsed.syllables
                    val relative = start > 0L && words.firstOrNull()?.startTimeMs == 0L &&
                        words.all { it.endTimeMs <= duration }
                    val parent = result.last()
                    result[result.lastIndex] = parent.copy(
                        accompaniment = parent.accompaniment + LyricAccompaniment(
                            timeMs = parsed.timeMs,
                            durationMs = parsed.durationMs,
                            text = parsed.text,
                            syllables = if (relative) words.map {
                                it.copy(startTimeMs = start + it.startTimeMs, endTimeMs = start + it.endTimeMs)
                            } else words,
                            agent = parent.agent,
                            timingKind = parsed.timingKind,
                        ),
                    )
                }
                continue
            }
            if (!line.startsWith('[')) continue
            val close = line.indexOf(']')
            if (close <= 1) continue

            val timing = line.substring(1, close).split(',')
            val startMs = timing.getOrNull(0)?.toLongOrNull() ?: continue
            val durationMs = timing.getOrNull(1)?.toLongOrNull()
            val content = line.substring(close + 1)
            val matches = yrcSyllableTiming.findAll(content).toList()

            if (matches.isEmpty()) {
                val text = content.trim()
                if (text.isBlank()) continue
                result += LyricLine(
                    timeMs = startMs,
                    durationMs = durationMs,
                    timingKind = LyricTimingKind.LineSynchronized,
                    text = text,
                )
                continue
            }

            val syllables = buildList {
                for ((index, match) in matches.withIndex()) {
                    val syllableStartMs = match.groupValues[1].toLongOrNull() ?: continue
                    val syllableDurationMs = match.groupValues[2].toLongOrNull() ?: continue
                    val textStart = match.range.last + 1
                    val textEnd = matches.getOrNull(index + 1)?.range?.first ?: content.length
                    if (textEnd < textStart) continue
                    val syllableText = content.substring(textStart, textEnd)
                    if (syllableText.isEmpty()) continue
                    add(
                        LyricSyllable(
                            text = syllableText,
                            startTimeMs = syllableStartMs,
                            endTimeMs = syllableStartMs + syllableDurationMs.coerceAtLeast(1L),
                        ),
                    )
                }
            }

            val text = syllables.joinToString("") { it.text }.trim()
            if (text.isBlank()) continue
            result += LyricLine(
                timeMs = startMs,
                durationMs = durationMs,
                timingKind = LyricTimingKind.Precise,
                text = text,
                syllables = syllables,
            )
        }
        return result.sortedBy { it.timeMs }
    }

    private fun selectSecondary(yrc: String, lrc: String): List<LyricLine> {
        val synchronized = parseYrc(yrc)
        return if (synchronized.isNotEmpty()) synchronized else parseLrc(lrc)
    }

    internal fun alignSecondary(
        primary: List<LyricLine>,
        candidates: List<LyricLine>,
    ): List<LyricLine?> {
        if (primary.isEmpty() || candidates.isEmpty()) return List(primary.size) { null }
        val offset = estimateSecondaryOffset(primary, candidates)
        val adjusted = candidates.map { it.shiftBy(-offset) }
        val result = MutableList<LyricLine?>(primary.size) { null }
        // Merge the two time-ordered tracks. Either side can contain lines the
        // other does not (credit headers, instrumentals, untranslated verses),
        // so advance only the side that is behind. The former monotonic cursor
        // advanced on every primary line, which permanently pushed the whole
        // annotation track behind after a single unmatched line.
        var target = 0
        var candidate = 0
        while (target < primary.size && candidate < adjusted.size) {
            val delta = adjusted[candidate].timeMs - primary[target].timeMs
            when {
                delta > ANNOTATION_TOLERANCE_MS -> target++
                delta < -ANNOTATION_TOLERANCE_MS -> candidate++
                else -> {
                    result[target] = adjusted[candidate]
                    target++
                    candidate++
                }
            }
        }
        return result
    }

    private fun estimateSecondaryOffset(
        primary: List<LyricLine>,
        candidates: List<LyricLine>,
    ): Long {
        val differences = if (primary.size == candidates.size) {
            primary.indices.map { candidates[it].timeMs - primary[it].timeMs }
        } else {
            // Only mutually-nearest pairs count. A leading header line without a
            // translation would otherwise pair with the first real annotation
            // and skew the median away from the true offset.
            primary.mapIndexedNotNull { targetIndex, target ->
                val candidateIndex = candidates.indices.minByOrNull {
                    kotlin.math.abs(candidates[it].timeMs - target.timeMs)
                } ?: return@mapIndexedNotNull null
                val reciprocalIndex = primary.indices.minByOrNull {
                    kotlin.math.abs(primary[it].timeMs - candidates[candidateIndex].timeMs)
                } ?: return@mapIndexedNotNull null
                if (reciprocalIndex != targetIndex) return@mapIndexedNotNull null
                (candidates[candidateIndex].timeMs - target.timeMs)
                    .takeIf { kotlin.math.abs(it) <= 5_000L }
            }
        }.sorted()
        return differences.getOrNull(differences.size / 2) ?: 0L
    }

    private fun LyricLine.shiftBy(deltaMs: Long): LyricLine = copy(
        timeMs = timeMs + deltaMs,
        syllables = syllables.map { it.copy(startTimeMs = it.startTimeMs + deltaMs, endTimeMs = it.endTimeMs + deltaMs) },
        translationSyllables = translationSyllables.map {
            it.copy(startTimeMs = it.startTimeMs + deltaMs, endTimeMs = it.endTimeMs + deltaMs)
        },
        romanizationSyllables = romanizationSyllables.map {
            it.copy(startTimeMs = it.startTimeMs + deltaMs, endTimeMs = it.endTimeMs + deltaMs)
        },
        accompaniment = accompaniment.map { accompaniment ->
            accompaniment.copy(
                timeMs = accompaniment.timeMs + deltaMs,
                syllables = accompaniment.syllables.map {
                    it.copy(startTimeMs = it.startTimeMs + deltaMs, endTimeMs = it.endTimeMs + deltaMs)
                },
                translationSyllables = accompaniment.translationSyllables.map {
                    it.copy(startTimeMs = it.startTimeMs + deltaMs, endTimeMs = it.endTimeMs + deltaMs)
                },
            )
        },
    )

    private fun annotationText(target: LyricLine, candidate: LyricLine?): String? {
        val text = candidate?.text?.trim().orEmpty()
        return text.takeIf { it.isNotBlank() && it != target.text.trim() }
    }

    private fun inferDurations(lines: List<LyricLine>): List<LyricLine> {
        // Equal timestamps are common in translations and multipart lines. Walk
        // each group once, including malformed files with many duplicate stamps.
        var next = 0
        return lines.mapIndexed { index, line ->
            if (line.durationMs != null) return@mapIndexed line
            if (next <= index) {
                next = index + 1
                while (next < lines.size && lines[next].timeMs == line.timeMs) next++
            }
            val duration = lines.getOrNull(next)?.let { (it.timeMs - line.timeMs).coerceAtLeast(100L) }
                ?: (line.text.length * 320L).coerceIn(2_000L, 8_000L)
            line.copy(durationMs = duration)
        }
    }
}
