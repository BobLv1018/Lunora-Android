package com.lladlam.melox.core.provider.local

import android.content.Context
import android.net.Uri
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.network.NeteaseSearchClient
import com.lladlam.melox.core.lyrics.AmlldbLyricsClient
import com.lladlam.melox.core.lyrics.LyricSource
import com.lladlam.melox.core.lyrics.editableLyrics
import com.lladlam.melox.core.lyrics.hasLocalClock
import com.lladlam.melox.core.lyrics.localLyricDurationMatches
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.lladlam.melox.core.recognition.SongRecognitionClient
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

data class LocalRecognitionOutcome(
    val local: LocalTrackRecord,
    val matched: SearchSong?,
)

class LocalRecognitionCoordinator(
    context: Context,
    private val repository: LocalMusicRepository = LocalMusicRepository(context),
) {
    private val appContext = context.applicationContext

    suspend fun recognize(fileKey: String): LocalRecognitionOutcome {
        val local = repository.track(fileKey) ?: error("本地歌曲记录不存在")
        val recognition = SongRecognitionClient(appContext)
        val result = try {
            val segmentLengthMs = 9_000L
            val lastStartMs = (local.durationMs - segmentLengthMs).coerceAtLeast(0L)
            val starts = listOf(
                (local.durationMs - segmentLengthMs).coerceAtLeast(0L) / 2L,
                0L,
                lastStartMs,
            ).distinct()
            var lastFailure: Throwable? = null
            var matched: com.lladlam.melox.core.recognition.SongRecognitionResult? = null
            for (startMs in starts) {
                try {
                    matched = recognition.recognizeLocal(Uri.parse(local.contentUri), local.durationMs, startMs)
                        .firstOrNull()
                    if (matched != null) break
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    lastFailure = failure
                }
            }
            if (matched == null && starts.isNotEmpty() && lastFailure != null) throw lastFailure
            matched
        } finally {
            recognition.close()
        }
        val matched = result?.song?.let { recognized ->
            val candidates = NeteaseSearchClient(cookieProvider = { "" }).searchSongs(
                "${recognized.name} ${recognized.artists}",
                limit = 20,
            )
            candidates
                .filter { candidate ->
                    candidate.name.equals(recognized.name, ignoreCase = true) &&
                        candidate.artists.split(" / ").any { it.equals(recognized.artists, ignoreCase = true) } &&
                        localLyricDurationMatches(local.durationMs, candidate.durationMs)
                }
                .minByOrNull { candidate ->
                    if (local.durationMs > 0L && candidate.durationMs > 0L) abs(candidate.durationMs - local.durationMs) else Long.MAX_VALUE
                }
        }
        val enriched = matched?.let {
            NeteaseSearchClient(cookieProvider = { "" }).ensureArtwork(it)
        }
        // Recognition is a preview. Cancelling the editor must never mutate the library or audio.
        if (enriched == null) return LocalRecognitionOutcome(local, null)
        val lyrics = if (local.lyricsEdited) local.cachedLyrics else {
            local.cachedLyrics?.takeIf { it.source == LyricSource.Local && it.hasLocalClock() }
                ?: withContext(Dispatchers.IO) { EmbeddedLyrics.read(appContext, local) }
                ?: try {
                    AmlldbLyricsClient().lyrics(enriched.id)?.takeIf { it.lines.isNotEmpty() }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) { null }
        }
        return LocalRecognitionOutcome(local.copy(cachedLyrics = lyrics), enriched)
    }
}
