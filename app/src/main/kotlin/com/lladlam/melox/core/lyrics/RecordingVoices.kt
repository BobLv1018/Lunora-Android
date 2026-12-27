package com.lladlam.melox.core.lyrics

import kotlin.math.abs

/**
 * A local timing overlay for recordings with missing singer metadata. Never replace
 * authored parts, imported backing vocals, or an unsynchronised document. Applied
 * on display (including cache hits), after the generic tag/overlap detector.
 */
internal fun LyricsDocument.withRecordingVoices(
    title: String,
    artist: String,
    songMid: String?,
): LyricsDocument {
    if (isUnsynchronized || lines.isEmpty()) return this
    if (!songMid.isNullOrBlank()) {
        if (songMid != "001h9TH239Bi4i") return this
    } else if (title.trim() != "献给风和蝉鸣" || "洛天依" !in artist || "乐正绫" !in artist) {
        return this
    }
    if (lines.any { line ->
        line.accompaniment.isNotEmpty() || line.agent?.let {
            it.alignment != LyricAgentAlignment.Normal || !it.id.startsWith("qrc-")
        } == true
    }) return this
    return CicadaDuet.arrange(this)
}

// Voice order checked against https://vcpedia.cn/献给风和蝉鸣 . No lyric text
// is bundled. The same recording has 43 QQ lines and 48 in a fuller timeline.
// Match onsets, never line parity: one missing line must not swap later parts.
private object CicadaDuet {
    private val left = LyricAgent("singer:luo", "洛天依", LyricAgentAlignment.Normal)
    private val right = LyricAgent("singer:yue", "乐正绫", LyricAgentAlignment.Flipped)
    private val both = LyricAgent("singers:both", "合唱", LyricAgentAlignment.Center)

    private val starts = intArrayOf(
        10800, 13620, 16440, 19230, 22050, 24930, 27690, 30570,
        33300, 36180, 39030, 41820,
        44640, 47490, 50250, 53190, 55920, 58740, 61590, 64410,
        78480, 81360, 84210, 87060, 89820, 92700, 95460, 98310,
        101070, 103890, 106740, 109620,
        112380, 115260, 118050, 120960, 123780, 126450, 129360, 132180,
        135000, 137820, 140610, 143460, 146250, 149100, 151950, 154710,
    )
    private const val parts = "LRLRLRLR" + "EEEC" + "LRLRLRLR" + "LRLRLRLR" +
        "EEEC" + "LRLRLRLR" + "LRLRLRLC"

    fun arrange(document: LyricsDocument): LyricsDocument {
        val lines = document.lines
        val cues = lines.map { row ->
            starts.indexOfFirst { start -> abs(row.timeMs - start) <= 1150L }
        }
        // An unrelated lyric chosen manually or a remix must not inherit this score.
        if (cues.filter { it >= 0 }.distinct().size < 32) return document
        return document.copy(lines = lines.mapIndexed { index, row ->
            val cue = cues[index]
            if (cue < 0 || row.text.isBlank()) return@mapIndexed row
            // The short QQ transcript uses the second singer's words for the
            // merged 146–152s line. The full transcript has both solo lines.
            val part = if (cue == 44 && 45 !in cues && 46 in cues) 'R' else parts[cue]
            when (part) {
                'L' -> row.copy(agent = left)
                'R' -> row.copy(agent = right)
                'E' -> row.echo(if (cue == 10 || cue == 30) 5 else 4)
                else -> row.copy(agent = both)
            }
        })
    }

    // In the two response sections, the last two syllables of the call also
    // open the answer. Both rows reuse the original clock, including the overlap.
    private fun LyricLine.echo(callLength: Int): LyricLine {
        val answerAt = callLength - 2
        if (text.length != callLength + 2 || !text.all { it in '一'..'鿿' } ||
            romanization != null || translation != null ||
            (syllables.isNotEmpty() && (syllables.size != text.length ||
                syllables.any { it.text.length != 1 } || syllables.joinToString("") { it.text } != text))
        ) return copy(agent = both)
        val answer = syllables.drop(answerAt)
        val end = answer.lastOrNull()?.endTimeMs ?: durationMs?.let { timeMs + it }
            ?: return copy(agent = both)
        val onset = answer.firstOrNull()?.startTimeMs ?: timeMs + (end - timeMs) * answerAt / text.length
        if (end <= onset || onset < timeMs) return copy(agent = both)
        return copy(
            agent = left, text = text.take(callLength), syllables = syllables.take(callLength),
            accompaniment = listOf(LyricAccompaniment(
                timeMs = onset, durationMs = end - onset, text = text.drop(answerAt),
                syllables = answer, agent = right, timingKind = timingKind,
            )),
        )
    }
}
