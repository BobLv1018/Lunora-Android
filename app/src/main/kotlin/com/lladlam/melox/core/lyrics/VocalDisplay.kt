package com.lladlam.melox.core.lyrics

import com.lladlam.melox.core.lyrics.LyricAgentAlignment.*

private val credits = Regex(
    """(?i)^\s*(?:作[词詞曲]|[词詞曲]|[编編]曲|制作人?|製作人?|演唱|原唱|歌手|唱|混音|母带|母帶|录音|錄音|出品|监制|監製|策划|吉他|贝斯|钢琴|和[声聲][编編][写寫]|配唱制作人|发行|版权|lyrics(?: by)?|music(?: by)?|composer|singer|vocals?|written by|arranged by|produced by)\s*[:：]"""
)
private val direction = Regex(
    """(?i)^(?:intro|verse|chorus|pre-chorus|outro|bridge|instrumental|repeat|music|solo|interlude|间奏|間奏|前奏|尾奏|副歌|主歌|纯音乐|音乐|独白|旁白|念白|口白|合唱|齐唱|男|女|和声|和聲|伴唱|ad-lib)\s*\d*$"""
)
private val brackets = Regex("""\(([^()（）]+)\)|（([^()（）]+)）""")
private fun inlineRoles(artist: String): Regex {
    val named = vocalArtists(artist).filter { it.length in 1..48 }.take(24)
        .joinToString("") { "|" + Regex.escape(it) }
    return Regex("""(?i)(?:^|\s+)(男声?|女声?|男聲|女聲|合唱?|甲|乙|丙|丁|[a-d]|v\d+|和声|和聲|伴唱|bgv?|harmony|male|female|both|all$named)\s*[:：]\s*""")
}
private val vocalistCredit = Regex("""(?i)^\s*(?:演唱|歌手|原唱|唱|singers?|vocals?)\s*[:：]\s*(.+)$""")

internal fun LyricLine.isVocalCredit(): Boolean {
    val value = text.trim()
    return value.isEmpty() || credits.containsMatchIn(value) ||
        direction.matches(value.trim('[',']','【','】','(',')','（','）',' ')) ||
        value.none { it.isLetterOrDigit() }
}

// A provider may keep the turn labels in one line. Split only at known role
// markers and retain each source syllable's clock, even across a word boundary.
private fun LyricLine.wordsIn(range: IntRange, raw: String): List<LyricSyllable> {
    if (syllables.isEmpty()) return emptyList()
    var offset = -raw.indexOf(text)
    return syllables.mapNotNull { word ->
        val start = maxOf(range.first - offset, 0)
        val end = minOf(range.last + 1 - offset, word.text.length)
        offset += word.text.length
        if (start >= end) null else word.copy(text = word.text.substring(start, end))
    }
}

private fun LyricLine.splitTurns(inlineRole: Regex): List<LyricLine> {
    if (accompaniment.isNotEmpty() || text.none { it == ':' || it == '：' } || isVocalCredit()) return listOf(this)
    val turns = inlineRole.findAll(text).toList()
    if (turns.size < 2 || turns.first().range.first != 0) return listOf(this)
    val raw = syllables.joinToString("") { it.text }
    if (syllables.isNotEmpty() && !raw.contains(text)) return listOf(this)
    if (turns.any { it.range.last + 1 >= text.length }) return listOf(this)
    val end = timeMs + (durationMs ?: 0L)
    val parts = turns.mapIndexed { index, match ->
        val range = match.range.first until (turns.getOrNull(index + 1)?.range?.first ?: text.length)
        val words = wordsIn(range, raw)
        val start = if (index == 0) timeMs else words.firstOrNull()?.startTimeMs ?:
            timeMs + (end - timeMs) * range.first / text.length
        copy(timeMs = start, text = text.substring(range), syllables = words,
            translation = translation.takeIf { index == 0 }, romanization = romanization.takeIf { index == 0 },
            translationSyllables = if (index == 0) translationSyllables else emptyList(),
            romanizationSyllables = if (index == 0) romanizationSyllables else emptyList())
    }
    return parts.mapIndexed { index, line ->
        val until = parts.getOrNull(index + 1)?.timeMs ?: end
        line.copy(durationMs = maxOf(until, line.syllables.lastOrNull()?.endTimeMs ?: until)
            .minus(line.timeMs).takeIf { it > 0 })
    }
}

private fun LyricLine.asBacking(parent: LyricLine) = LyricAccompaniment(
    timeMs, durationMs, text.withoutOuterBrackets(), syllables.withoutOuterBrackets().filter { it.text.isNotEmpty() },
    translation, romanization, opposite(parent.agent), timingKind, translationSyllables,
)

private fun LyricLine.withInlineBacking(): LyricLine {
    if (accompaniment.isNotEmpty() || isVocalCredit() || text.none { it == '(' || it == '（' }) return this
    val ranges = brackets.findAll(text).filter { match ->
        val inner = match.value.withoutOuterBrackets()
        inner.any(Char::isLetter) && !direction.matches(inner) && !credits.containsMatchIn(inner)
    }.toList()
    if (ranges.isEmpty() || ranges.size > 12) return this
    val raw = syllables.joinToString("") { it.text }
    if (syllables.isNotEmpty() && !raw.contains(text)) return this
    val main = StringBuilder()
    val words = mutableListOf<LyricSyllable>()
    var offset = 0
    fun keep(endExclusive: Int) {
        if (endExclusive <= offset) return
        main.append(text, offset, endExclusive)
        words += wordsIn(offset until endExclusive, raw)
    }
    val voices = ranges.map { match ->
        keep(match.range.first)
        offset = match.range.last + 1
        val range = match.range.first + 1 until match.range.last
        val timed = wordsIn(range, raw)
        val onset = timed.firstOrNull()?.startTimeMs ?: timeMs
        val end = timed.lastOrNull()?.endTimeMs ?: durationMs?.let { timeMs + it }
        LyricAccompaniment(onset, end?.let { (it - onset).coerceAtLeast(1L) },
            text.substring(range).trim(), timed, agent = opposite(agent), timingKind = timingKind)
    }
    keep(text.length)
    if (main.none(Char::isLetterOrDigit)) return this
    return copy(text = main.toString().trim(), syllables = words, accompaniment = voices)
}

internal fun LyricsDocument.hasVocalParts() = lines.any {
    it.accompaniment.isNotEmpty() || it.agent?.alignment == Flipped || it.agent?.alignment == Center
}

private fun LyricsDocument.withBracketParts(): LyricsDocument {
    val output = ArrayList<LyricLine>(lines.size)
    for (line in lines) {
        val parent = output.lastOrNull()
        if (parent != null && line.accompaniment.all { it.agent?.id == "backing" } && !parent.isVocalCredit() &&
            !line.isVocalCredit() && line.timeMs - parent.timeMs in 0L..maxOf(12000L, parent.durationMs ?: 0L) &&
            brackets.matches(line.text.trim()) && line.text.any(Char::isLetter) &&
            line.text.withoutOuterBrackets() != parent.translation &&
            line.text.withoutOuterBrackets() != parent.romanization &&
            (line.agent == null || line.agent == parent.agent || line.agent.id.startsWith("qrc-"))) {
            // A following labelled echo may have been attached to this bracket
            // before we knew it too belonged to the previous lead.
            output[output.lastIndex] = parent.copy(accompaniment = parent.accompaniment +
                line.asBacking(parent) + line.accompaniment.map { it.copy(agent = opposite(parent.agent)) })
        } else output += line.withInlineBacking()
    }
    return if (output == lines) this else copy(lines = output)
}

private fun LyricLine.hasAuthoredSide(): Boolean =
    agent != null && (agent.alignment != Normal || !agent.id.startsWith("qrc-"))

private fun LyricsDocument.withEstimatedSides(artist: String): LyricsDocument {
    // Unlabelled multi-artist releases only get visual alternation, never a
    // guessed singer name. A credited soloist overrides album/producer metadata.
    val vocalists = lines.firstNotNullOfOrNull { vocalistCredit.matchEntire(it.text)?.groupValues?.get(1) }
    if (vocalArtists(vocalists ?: artist).size < 2 ||
        lines.any { it.hasAuthoredSide() && it.agent?.alignment != Center }) return this
    val left = LyricAgent("estimate:left", "", Normal)
    val right = LyricAgent("estimate:right", "", Flipped)
    var turn = 0
    var last: LyricLine? = null
    val result = lines.map { line ->
        if (line.agent?.alignment == Center) return@map line
        if (line.isVocalCredit() || line.text.contains(" - ") && line.timeMs == 0L) return@map line
        val prev = last
        last = line
        // Bilingual same-timestamp lines and annotations stay on the same side.
        val continuation = prev != null && (prev.translation == line.text || prev.romanization == line.text ||
            !isUnsynchronized && prev.timeMs == line.timeMs && (prev.syllables.isEmpty() || line.syllables.isEmpty()))
        if (!continuation) turn++
        val side = if (turn % 2 == 1) left else right
        line.copy(agent = side, accompaniment = line.accompaniment.map {
            if (it.agent == null || it.agent.id == "backing") it.copy(agent = opposite(side)) else it
        })
    }
    return if (turn < 2) this else copy(lines = result)
}

internal fun LyricsDocument.arrangeVocals(
    title: String, artist: String, songMid: String?, bracketsEnabled: Boolean, estimateSides: Boolean,
): LyricsDocument {
    if (lines.isEmpty()) return this
    val roles = inlineRoles(artist)
    val turns = lines.flatMap { it.splitTurns(roles) }.let { split ->
        if (split.size == lines.size || isUnsynchronized) split else split.sortedBy { it.timeMs }
    }
    // The same label grammar also applies to unsynchronised lyrics. Never
    // invent a clock for them or pass them to time-based score matching.
    var arranged = copy(lines = turns, isUnsynchronized = false)
        .withVocalArrangement(artist).copy(isUnsynchronized = isUnsynchronized)
    arranged = arranged.withRecordingVoices(title, artist, songMid)
    if (bracketsEnabled) arranged = arranged.withBracketParts()
    return if (estimateSides) arranged.withEstimatedSides(artist) else arranged
}
