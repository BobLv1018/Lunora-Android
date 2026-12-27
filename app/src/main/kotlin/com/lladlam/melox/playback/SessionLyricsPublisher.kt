package com.lladlam.melox.playback

import android.os.Bundle
import android.os.Parcel
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import com.lladlam.melox.BuildConfig

internal const val COLOR_OS_TRANSLATION_ACTION =
    "io.github.andrealtb.lockscreenlyrics.action.TOGGLE_TRANSLATION"
internal const val COLOR_OS_READ_LYRICS = "${BuildConfig.APPLICATION_ID}.action.GET_TIMED_LYRICS"
internal const val COLOR_OS_LYRIC_INFO = "lyricInfo"
private const val MAX_METADATA_BYTES = 512 * 1024

/**
 * Publishes ColorOS lyricInfo (ported from Mei_MeloX_Android) or Xiaomi LRC
 * on the session player. Media3 forwards string extras into legacy metadata. No
 * platform session stub, parcel editing or second playback session is needed.
 *
 * Only the session sees the extra. A queue item is never replaced to update
 * lyrics, and the queue store never persists the lyrics or their commands.
 * This player lives with the session, and switches delegates during a mix.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SessionLyricsPublisher(
    initial: Player,
    val lyricsKey: String = COLOR_OS_LYRIC_INFO,
) : ForwardingSimpleBasePlayer(initial) {
    val deck: Player get() = player
    private data class Entry(val id: String, val text: String, val translated: Boolean)
    private var entry: Entry? = null
    private var source: MediaMetadata? = null
    private var cached: MediaMetadata? = null

    fun attach(next: Player) {
        if (next === deck) return
        resetCache()
        setPlayer(next)
    }

    private fun resetCache() {
        source = null
        cached = null
    }

    fun setLyrics(mediaId: String?, payload: String?, hasTranslation: Boolean = false) {
        if (mediaId != null && mediaId != deck.currentMediaItem?.mediaId) return
        val next = if (!mediaId.isNullOrEmpty() && !payload.isNullOrBlank() &&
            payload.length <= 128 * 1024
        ) Entry(mediaId, payload, hasTranslation) else null
        val previous = entry
        if (previous == next) return
        if (previous != null && next != null && previous.id == next.id &&
            previous.translated == next.translated
        ) {
            // Metadata.equals ignores the contents of extras. Withdraw an old
            // revision before publishing a replacement with identical commands.
            entry = null
            resetCache()
            invalidateState()
        }
        entry = next
        resetCache()
        invalidateState()
    }

    override fun getState(): State {
        val base = super.getState()
        val lyrics = entry ?: return base
        if (lyrics.id != deck.currentMediaItem?.mediaId) return base
        val original = base.currentMetadata ?: return base
        if (source !== original) {
            source = original
            cached = withLyrics(original, lyrics)
        }
        val updated = cached ?: return base
        return base.buildUpon().setPlaylist(base.timeline, base.currentTracks, updated).build()
    }

    fun currentLyrics(): String? = entry?.takeIf {
        it.id == deck.currentMediaItem?.mediaId && mediaMetadata.extras?.getString(lyricsKey) == it.text
    }?.text

    fun translationAvailable(): Boolean = entry?.translated == true && currentLyrics() != null

    private fun withLyrics(base: MediaMetadata, lyrics: Entry): MediaMetadata? {
        val knownBytes = (base.artworkData?.size ?: 0) + lyrics.text.length.toLong() * 2
        if (knownBytes > MAX_METADATA_BYTES) return null
        val parcel = Parcel.obtain()
        return try {
            val extras = base.extras?.let(::Bundle) ?: Bundle()
            val builder = base.buildUpon()
            if (lyricsKey == XIAOMI_LYRIC_KEY) {
                // HyperOS tries DISPLAY_DESCRIPTION first even if it contains unrelated
                // prose. Leave that slot empty and keep LRC out of visible descriptions.
                builder.setDescription(null)
                extras.remove(android.media.MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)
                extras.putString("android.media.metadata.CUSTOM_FIELD_TITLE", base.withoutSystemLyrics().title?.toString())
            }
            extras.putString(lyricsKey, lyrics.text)
            val commands = base.supportedCommands.toMutableSet().apply {
                add(COLOR_OS_READ_LYRICS)
                if (lyrics.translated) add(COLOR_OS_TRANSLATION_ACTION)
            }
            val updated = builder.setExtras(extras).setSupportedCommands(commands.toList()).build()
            parcel.writeBundle(updated.toBundle())
            updated.takeIf { parcel.dataSize() <= MAX_METADATA_BYTES }
        } catch (_: RuntimeException) {
            null
        } finally {
            parcel.recycle()
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun colorOsTranslationButton(label: String, icon: Int): CommandButton =
    CommandButton.Builder(CommandButton.ICON_UNDEFINED)
        .setCustomIconResId(icon)
        .setDisplayName(label)
        .setSessionCommand(SessionCommand(COLOR_OS_TRANSLATION_ACTION, Bundle.EMPTY))
        .setSlots(CommandButton.SLOT_OVERFLOW)
        .build()
