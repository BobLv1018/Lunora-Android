package com.lladlam.melox.playback

import android.os.Bundle
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.lladlam.melox.playback.MeloXPlaybackService.Companion.SYSTEM_ORIGINAL_ALBUM_KEY
import com.lladlam.melox.playback.MeloXPlaybackService.Companion.SYSTEM_ORIGINAL_ARTIST_KEY
import com.lladlam.melox.playback.MeloXPlaybackService.Companion.SYSTEM_ORIGINAL_TITLE_KEY

// A lock-screen lyric is a transient overlay. Other metadata (e.g. rating, local artwork,
// manual queue identity) can legitimately change several times during a single line.
internal fun MediaMetadata.withoutSystemLyrics(): MediaMetadata {
    val source = extras?.takeIf { it.containsKey(SYSTEM_ORIGINAL_TITLE_KEY) } ?: return this
    val clean = Bundle(source).apply {
        remove(SYSTEM_ORIGINAL_TITLE_KEY)
        remove(SYSTEM_ORIGINAL_ARTIST_KEY)
        remove(SYSTEM_ORIGINAL_ALBUM_KEY)
    }
    return buildUpon().setTitle(source.getString(SYSTEM_ORIGINAL_TITLE_KEY))
        .setArtist(source.getString(SYSTEM_ORIGINAL_ARTIST_KEY))
        .setAlbumTitle(source.getString(SYSTEM_ORIGINAL_ALBUM_KEY))
        .setExtras(clean).build()
}

internal fun MediaMetadata.withSystemLyric(line: String, lyricFirst: Boolean): MediaMetadata {
    val original = withoutSystemLyrics()
    val tagged = original.extras?.let(::Bundle) ?: Bundle()
    tagged.putString(SYSTEM_ORIGINAL_TITLE_KEY, original.title?.toString())
    tagged.putString(SYSTEM_ORIGINAL_ARTIST_KEY, original.artist?.toString())
    tagged.putString(SYSTEM_ORIGINAL_ALBUM_KEY, original.albumTitle?.toString())
    return original.buildUpon().setTitle(if (lyricFirst) line else original.title)
        .setArtist(if (lyricFirst) original.title else line)
        .setAlbumTitle(original.artist).setExtras(tagged).build()
}

internal fun Player.restoreLyricOverlay(mediaId: String, indexHint: Int) {
    val size = mediaItemCount
    fun matches(index: Int): Boolean {
        if (index !in 0 until size) return false
        val item = getMediaItemAt(index)
        return item.mediaId == mediaId && item.mediaMetadata.extras?.containsKey(SYSTEM_ORIGINAL_TITLE_KEY) == true
    }
    val index = when {
        matches(indexHint) -> indexHint
        matches(currentMediaItemIndex) -> currentMediaItemIndex
        else -> (0 until size).firstOrNull(::matches) ?: return
    }
    val item = getMediaItemAt(index)
    replaceMediaItem(index, item.buildUpon().setMediaMetadata(item.mediaMetadata.withoutSystemLyrics()).build())
}
