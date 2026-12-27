package com.lladlam.melox.core.lyrics

import com.lladlam.melox.core.lyrics.LyricAgentAlignment.*

private val separators = Regex("""\s*(?:[/／&＆、,，;；+×]|\s+[xX]\s+|\b(?:feat(?:uring)?|ft|vs)\.?\s+)\s*""", RegexOption.IGNORE_CASE)
internal fun vocalArtists(value: String) =
    value.lowercase().split(separators).map { it.trim() }.filter { it.isNotEmpty() }.toSet()
private val prefix = Regex("""^\s*(?:[\[【（(]([^\]】）)\n]{1,48})[\]】）)]\s*[:：]?|([^:：\n]{1,48})[:：])\s*""")
private val partId = Regex("""(?:v|vocal|singer|歌手|声部|聲部|男|女|男声|女声|男聲|女聲)\s*[1-9一二三四五六七八九]""")
private val section = Regex("""(?i)^(?:verse|chorus|pre-chorus|bridge|intro|outro|主歌|副歌)\s*\d*\s*[:：]\s*""")
private val all = setOf("合", "齐", "合唱", "合声", "合唱团", "齐唱", "齊唱", "全体", "全體", "all", "both", "together", "duet")
private val harmonies = setOf("和声", "和聲", "伴唱", "伴声", "伴聲", "帮唱", "幫唱", "背景人声", "背景人聲",
    "bg", "bgv", "bgvs", "backing", "backing vocal", "backing vocals", "background vocals", "harmony",
    "harmonies", "adlib", "ad-lib", "adlibs", "ad-libs", "コーラス", "화음")
private val parts = setOf("男", "女", "男声", "女声", "男聲", "女聲", "甲", "乙", "丙", "丁",
    "male", "female", "man", "woman", "m", "f", "a", "b", "c", "d", "独唱", "領唱", "领唱")

private data class Cue(val label: String, val remainder: String, val group: Boolean, val backing: Boolean)

private fun cue(text: String, artists: Set<String>): Cue? {
    val match = prefix.find(text) ?: return null
    val name = match.groupValues[1].ifEmpty { match.groupValues[2] }.replaceFirst(section, "").trim()
    val key = name.lowercase()
    val joined = key.split(separators)
    val together = key in all || joined.size > 1 && joined.all { it in artists || it in parts }
    if (!together && key !in harmonies && key !in parts && key !in artists && !partId.matches(key)) return null
    return Cue(name, text.substring(match.range.last + 1).trimEnd(), together, key in harmonies)
}

// Remove only the label. Never spread a singer's timestamp across the first sung word.
private fun List<LyricSyllable>.bodyOnly(body: String): List<LyricSyllable> {
    if (isEmpty()) return this
    val joined = joinToString("") { it.text }.trimEnd()
    if (!joined.endsWith(body)) return this
    var skip = joined.length - body.length
    if (skip == 0) return this
    return mapNotNull { word ->
        val cut = skip.coerceAtMost(word.text.length)
        skip -= cut
        if (cut == word.text.length) null else word.copy(text = word.text.drop(cut))
    }
}

internal fun opposite(lead: LyricAgent?) = LyricAgent("backing", "",
    if (lead?.alignment == Flipped) Normal else Flipped)

private fun LyricLine.withVoice(agent: LyricAgent?, cue: Cue?, artists: Set<String>): LyricLine {
    val body = cue?.remainder ?: text
    fun annotation(value: String?): String? =
        if (cue == null || value == null) value else cue(value, artists)?.remainder ?: value
    val translated = annotation(translation)
    val roman = annotation(romanization)
    return copy(
        text = body, agent = agent,
        syllables = if (cue == null) syllables else syllables.bodyOnly(body),
        translation = translated, romanization = roman,
        translationSyllables = if (translated != translation) translationSyllables.bodyOnly(translated.orEmpty()) else translationSyllables,
        romanizationSyllables = if (roman != romanization) romanizationSyllables.bodyOnly(roman.orEmpty()) else romanizationSyllables,
        accompaniment = accompaniment.map { backing ->
            val explicit = backing.agent?.takeIf { it.id != this.agent?.id }
            backing.copy(agent = explicit ?: opposite(agent))
        },
    )
}

/** A display-only arrangement. Keep the provider's original lines, timing and cache untouched. */
internal fun LyricsDocument.withVocalArrangement(artist: String): LyricsDocument {
    if (isUnsynchronized || lines.isEmpty()) return this
    val artists = vocalArtists(artist)
    val labels = lines.map { cue(it.text, artists) }
    val singers = labels.filterNotNull().filter { !it.backing && !it.group }.map { it.label.lowercase() }.distinct()
    // A lone artist name is ambiguous. Explicit role labels are less so.
    val labelled = singers.size >= 2 || singers.isNotEmpty() && labels.any { it?.group == true } ||
        singers.size == 1 && (artists.size > 1 || singers.first() in parts || partId.matches(singers.first()))
    val roles = singers.mapIndexed { index, name ->
        name to if (index % 2 == 0) Normal else Flipped
    }.toMap()
    val result = ArrayList<LyricLine>(lines.size)
    var current: LyricAgent? = null
    var pendingBacking = false
    lines.forEachIndexed { index, line ->
        val followsBacking = pendingBacking && labels[index] == null && !line.isVocalCredit()
        pendingBacking = false
        if (labels[index]?.backing == true && labels[index]?.remainder.isNullOrEmpty() &&
            line.accompaniment.isEmpty() && result.lastOrNull()?.isVocalCredit() == false &&
            lines.getOrNull(index + 1)?.isVocalCredit() == false && labels[index + 1] == null) {
            pendingBacking = true
            return@forEachIndexed
        }
        val label = labels[index]?.takeIf { marker ->
            when {
                marker.backing -> result.lastOrNull()?.let { lead ->
                    !lead.isVocalCredit() && !line.isVocalCredit() && marker.remainder.lowercase() !in artists &&
                        line.timeMs - lead.timeMs in 0L..maxOf(9000L, lead.durationMs ?: 0L)
                } == true
                marker.group -> true
                else -> labelled
            }
        }
        if (label != null && !label.backing) {
            val key = label.label.lowercase()
            current = LyricAgent("role:$key", label.label, if (label.group) Center else roles.getValue(key))
            if (label.remainder.isEmpty() && line.accompaniment.isEmpty()) return@forEachIndexed
        }
        if ((followsBacking || label?.backing == true && label.remainder.isNotBlank()) &&
            result.isNotEmpty() && line.accompaniment.isEmpty()) {
            val lead = result.last()
            val vocal = line.withVoice(opposite(lead.agent), label, artists)
            result[result.lastIndex] = lead.copy(accompaniment = lead.accompaniment + LyricAccompaniment(
                vocal.timeMs, vocal.durationMs, vocal.text, vocal.syllables, vocal.translation, vocal.romanization,
                vocal.agent, vocal.timingKind, vocal.translationSyllables))
            return@forEachIndexed
        }
        val agent = if (label?.backing == true) line.agent else current ?: line.agent
        result += if (agent == line.agent && label == null && line.accompaniment.isEmpty()) line
            else line.withVoice(agent, label?.takeUnless { it.backing }, artists)
        if (!labelled && current?.alignment == Center) current = null
    }
    if (result.isEmpty()) return this
    // Only infer a second part from substantial, independently timed vocal overlap.
    // Ordinary consecutive lines and bilingual same-timestamp LRC are not evidence.
    for (i in 1..result.lastIndex) {
        val left = result[i - 1]
        val right = result[i]
        if (right.agent != null && !right.agent.id.startsWith("qrc-")) continue
        if (left.timingKind != LyricTimingKind.Precise || right.timingKind != LyricTimingKind.Precise ||
            left.text == right.text || left.text == right.translation || right.text == left.translation) continue
        val start = right.syllables.firstOrNull()?.startTimeMs ?: continue
        val end = left.syllables.lastOrNull()?.endTimeMs ?: continue
        val otherEnd = right.syllables.lastOrNull()?.endTimeMs ?: continue
        if (minOf(end, otherEnd) - start < 500L || left.agent?.alignment != right.agent?.alignment) continue
        val other = opposite(left.agent).copy(id = "overlap")
        result[i] = right.withVoice(other, null, artists)
    }
    return if (result == lines) this else copy(lines = result)
}
