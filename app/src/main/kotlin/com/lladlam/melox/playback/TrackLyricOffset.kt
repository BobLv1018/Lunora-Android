package com.lladlam.melox.playback

import android.content.Context
import com.lladlam.melox.core.provider.bilibili.BilibiliLyricOffsetStore
import com.lladlam.melox.ui.player.songTimingKey

// The notification and the island poll frequently. Keep just the last key and read its live value.
private data class OffsetEntry(val mediaId: String, val offset: androidx.compose.runtime.State<Int>?)
@Volatile private var lastOffset: OffsetEntry? = null

internal fun trackLyricOffset(context: Context, mediaId: String?): Int {
    if (mediaId == null) return 0
    val current = lastOffset?.takeIf { it.mediaId == mediaId } ?: OffsetEntry(
        mediaId,
        PlaybackTrackIdentity.decode(mediaId)?.songTimingKey()?.let { BilibiliLyricOffsetStore.state(context, it) },
    ).also { lastOffset = it }
    return current.offset?.value ?: 0
}
