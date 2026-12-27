package com.lladlam.melox.core.lyrics

internal enum class VocalOverride(val label: String) {
    Left("左唱"), Right("右唱"), Both("合唱"), Backing("和声"), Auto("自动")
}

// Only store a recording-local cue reference, never the lyric itself. Preserve
// the edit on repeated playback but do not carry it to a different transcript.
private fun LyricLine.editKey(index: Int) = "$timeMs:$index:${text.hashCode()}:"

internal fun Set<String>.editVoices(
    lines: List<LyricLine>, selection: Set<Int>, choice: VocalOverride,
): Set<String> {
    val keys = selection.mapNotNull { i -> lines.getOrNull(i)?.editKey(i) }.toSet()
    val saved = filterTo(mutableSetOf()) { it.substringBeforeLast(':') + ":" !in keys }
    if (choice != VocalOverride.Auto) keys.mapTo(saved) { it + choice.name }
    return saved
}

internal fun LyricsDocument.applyVoiceEdits(saved: Set<String>): LyricsDocument {
    if (saved.isEmpty()) return this
    val edits = saved.associate { it.substringBeforeLast(':') + ":" to it.substringAfterLast(':') }
    val result = ArrayList<LyricLine>(lines.size)
    for ((i, line) in lines.withIndex()) {
        val side = when (edits[line.editKey(i)]) {
            "Left" -> LyricAgent("local:left", "", LyricAgentAlignment.Normal)
            "Right" -> LyricAgent("local:right", "", LyricAgentAlignment.Flipped)
            "Both" -> LyricAgent("local:both", "", LyricAgentAlignment.Center)
            "Backing" -> opposite(result.lastOrNull { it.agent?.id != "local:bg" }?.agent).copy(id = "local:bg")
            else -> null
        }
        result += if (side == null) line else line.copy(agent = side, accompaniment = line.accompaniment.map {
            if (it.agent?.id == "backing") it.copy(agent = opposite(side)) else it
        })
    }
    return copy(lines = result)
}
