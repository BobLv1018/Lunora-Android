package com.lladlam.melox.core.provider.local

import com.lladlam.melox.core.lyrics.LyricSource
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.lyrics.hasLocalClock
import com.lladlam.melox.core.lyrics.isVocalCredit
import com.lladlam.melox.core.lyrics.vocalArtists
import java.text.Normalizer
import kotlin.math.abs

// Encoder padding may differ a little between two encodings of the same recording.
// This threshold is intentionally much tighter than the catalogue search tolerance.
internal const val SameRecordingToleranceMs = 200L

internal data class LocalRecordingLyrics(
    val document: LyricsDocument,
    val fileKey: String,
    val modifiedMs: Long,
    val size: Long,
)

private val whitespace = Regex("""\s+""")
private val otherEdit = Regex(
    """(?i)(?:^|[\s_.\[\]【】()（）-])(?:AI|live|remix|cover|instrumental|karaoke|sped[ -]?up|slowed|伴奏|翻唱|现场版|加速版|慢速版|纯音乐)(?:$|[\s_.\[\]【】()（）-])"""
)

internal fun recordingTitle(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).trim().lowercase().replace(whitespace, " ")

private fun String.knownTag(): Boolean =
    isNotBlank() && this !in setOf("<unknown>", "unknown", "未知歌手", "未知艺人", "未知专辑", "null")

private fun LocalTrackRecord.editionMarkers(): Set<String> =
    otherEdit.findAll(displayName.substringBeforeLast('.').lowercase())
        .map { it.value.trim { c -> !c.isLetterOrDigit() } }.toSet()

internal fun LocalTrackRecord.sameRecordingAs(other: LocalTrackRecord): Boolean {
    if (fileKey == other.fileKey || contentUri == other.contentUri ||
        durationMs <= 0 || other.durationMs <= 0 ||
        abs(durationMs - other.durationMs) > SameRecordingToleranceMs) return false
    val name = recordingTitle(title)
    if (!name.knownTag() || name != recordingTitle(other.title)) return false
    val singers = vocalArtists(recordingTitle(artist))
    if (singers.isEmpty() || singers.any { !it.knownTag() } ||
        singers != vocalArtists(recordingTitle(other.artist))) return false
    val release = recordingTitle(album)
    val alternative = recordingTitle(other.album)
    if (release.knownTag() && alternative.knownTag() && release != alternative) return false
    return editionMarkers() == other.editionMarkers()
}

/** Never write a sibling's metadata, offsets or cloud binding to the playing file. */
internal fun resolveRecordingLyrics(
    track: LocalTrackRecord,
    indexed: () -> List<LocalTrackRecord>,
    lookup: () -> List<LocalTrackRecord>,
    embedded: (LocalTrackRecord) -> LyricsDocument?,
): LocalRecordingLyrics? {
    fun read(record: LocalTrackRecord): LocalRecordingLyrics? {
        val doc = record.cachedLyrics?.takeIf { it.source == LyricSource.Local && it.hasLocalClock() }
            ?: embedded(record)?.takeIf { it.hasLocalClock() } ?: return null
        return LocalRecordingLyrics(doc, record.fileKey, record.lastModifiedMs, record.sizeBytes)
    }
    read(track)?.let { return it }
    if (track.durationMs <= 0 || track.title.isBlank() || track.artist.isBlank()) return null
    val tried = hashSetOf<String>()
    for (find in listOf(indexed, lookup)) {
        val matches = find().filter { it.contentUri !in tried && track.sameRecordingAs(it) }
            .sortedWith(compareBy<LocalTrackRecord> { abs(track.durationMs - it.durationMs) }
                .thenByDescending { it.cachedLyrics?.source == LyricSource.Local }
                .thenBy { it.fileKey })
        for (sibling in matches) {
            if (tried.size >= 3) return null
            if (!tried.add(sibling.contentUri)) continue
            val result = read(sibling) ?: continue
            val cues = result.document.lines.filterNot { it.isVocalCredit() }
            if (cues.size < 3 || cues.last().timeMs > track.durationMs + SameRecordingToleranceMs ||
                cues.last().timeMs - cues.first().timeMs < minOf(5_000L, track.durationMs / 3)) continue
            return result
        }
    }
    return null
}
