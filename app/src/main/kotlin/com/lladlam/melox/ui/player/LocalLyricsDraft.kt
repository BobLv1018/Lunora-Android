package com.lladlam.melox.ui.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lladlam.melox.core.lyrics.LyricSource
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.lyrics.editableLyrics
import com.lladlam.melox.core.lyrics.editedLyrics
import com.lladlam.melox.core.lyrics.hasLocalClock
import com.lladlam.melox.core.provider.local.EmbeddedLyrics
import com.lladlam.melox.core.provider.local.LocalTrackRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class LocalLyricsDraft(initial: LyricsDocument?) {
    private var source = initial
    private var baseline = initial?.editableLyrics().orEmpty()
    private var replaced = false
    val changed get() = replaced || text != baseline
    var text by mutableStateOf(initial?.editableLyrics().orEmpty())
    var ready by mutableStateOf(initial?.let { it.source == LyricSource.Local && it.hasLocalClock() } == true)
        private set

    fun replace(document: LyricsDocument?, edited: Boolean = true) {
        replaced = edited
        source = document
        text = document?.editableLyrics().orEmpty()
        if (!edited) baseline = text
        ready = true
    }

    fun document() = editedLyrics(text, source)?.copy(source = LyricSource.Local)
}

/** One retained entry keeps a file's metadata, cover and lyric clock at the same revision.
 * The system's saved state bundle only stores its small lookup token. */
internal class LocalEditorDraft(record: LocalTrackRecord) {
    val title = mutableStateOf(record.title)
    val artist = mutableStateOf(record.artist)
    val album = mutableStateOf(record.album)
    val albumArtist = mutableStateOf(record.albumArtist.orEmpty())
    val genre = mutableStateOf(record.genre.orEmpty())
    val date = mutableStateOf(record.year.orEmpty())
    val artistTouched = mutableStateOf(false)
    val genreTouched = mutableStateOf(false)
    val dateTouched = mutableStateOf(false)
    val picture = mutableStateOf<com.lladlam.melox.core.PreparedImage?>(null)
    val match = mutableStateOf(record.recognizedNeteaseId)
    val writeFile = mutableStateOf(false)
    val lyrics = LocalLyricsDraft(record.cachedLyrics)

    fun changed(record: LocalTrackRecord) = title.value != record.title || artist.value != record.artist ||
        album.value != record.album || artistTouched.value || genreTouched.value || dateTouched.value ||
        picture.value != null || match.value != record.recognizedNeteaseId || lyrics.changed
}

@Composable
internal fun rememberEditorDraft(context: Context, record: LocalTrackRecord): LocalEditorDraft {
    val editor = com.lladlam.melox.ui.state.rememberRetainedPageState(
        record.fileKey, record.contentUri, record.sizeBytes, record.lastModifiedMs, record.durationMs,
        record.recognizedNeteaseId, record.editRevision,
    ) { mutableStateOf(LocalEditorDraft(record)) }.value
    val draft = editor.lyrics
    LaunchedEffect(draft) {
        if (!draft.ready && record.lyricsEdited) draft.replace(record.cachedLyrics, edited = false)
        if (!draft.ready) {
            val initial = draft.text
            val embedded = withContext(Dispatchers.IO) { EmbeddedLyrics.read(context, record, includePlain = true) }
            if (!draft.ready) {
                if (draft.text == initial) draft.replace(embedded ?: record.cachedLyrics, edited = false)
                else draft.replace(draft.document())
            }
        }
    }
    return editor
}
