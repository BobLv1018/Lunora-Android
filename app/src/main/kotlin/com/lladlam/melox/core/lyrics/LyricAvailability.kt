package com.lladlam.melox.core.lyrics

/** Provider status messages are not lyrics and must not stop cross-source fallback. */
fun LyricsDocument.withoutPlaceholderLyrics(): LyricsDocument {
    if (lines.isEmpty()) return this
    var marked = false
    val usable = lines.filterNot { line ->
        val normalized = line.text.filter { it.isLetterOrDigit() }.lowercase()
        val marker = normalized in instrumentalTexts || (lines.size == 1 && normalized == "instrumental")
        if (marker) marked = true
        normalized in lyricPlaceholderTexts || marker
    }
    return if (usable.size == lines.size && !instrumental) this
    else copy(lines = usable, instrumental = usable.isEmpty() && marked)
}

const val InstrumentalMessage = "纯音乐 · 静听旋律"

private val instrumentalSuffix = Regex(
    """(?i)(?:[（(【\[]\s*|[-–—]\s*|\s+)(?:instrumental(?: ver(?:sion)?\.?)?|off[ -]?vocal|伴奏版?|纯音乐版?|純音樂版?)\s*[）)】\]]?$"""
)

fun LyricsDocument.withTrackVersion(title: String): LyricsDocument =
    if (lines.isEmpty() && !instrumental && instrumentalSuffix.containsMatchIn(title.trimEnd()))
        copy(instrumental = true) else this

private val instrumentalTexts = setOf(
    "纯音乐请聆听", "纯音乐请欣赏音乐",
    "此歌曲为没有填词的纯音乐请您欣赏",
    "此歌曲为没有填词的纯音乐请欣赏",
    "此歌曲為沒有填詞的純音樂請您欣賞",
    "此歌曲為沒有填詞的純音樂請欣賞",

    "纯音乐请欣赏", "纯音乐请您欣赏", "纯音乐",
    "純音樂請欣賞", "純音樂請您欣賞", "純音樂",
)

private val lyricPlaceholderTexts = setOf(
    "此歌曲为dj舞曲请您欣赏", "此歌曲为没有填词的dj舞曲请您欣赏",
    "暂无歌词", "暫無歌詞", "此歌曲暂无歌词", "此歌曲暫無歌詞",
)
