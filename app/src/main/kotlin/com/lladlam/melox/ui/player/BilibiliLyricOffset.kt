package com.lladlam.melox.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.provider.bilibili.BilibiliLyricOffsetStore
import com.lladlam.melox.playback.PlaybackTrackIdentity

@Composable
internal fun rememberTrackLyricOffset(mediaId: String?): Int {
    val context = LocalContext.current.applicationContext
    val key = remember(mediaId) { mediaId?.let(PlaybackTrackIdentity::decode)?.songTimingKey() } ?: return 0
    val offset by remember(context, key) { BilibiliLyricOffsetStore.state(context, key) }
    return offset
}

internal fun effectiveBilibiliLyricAdvance(globalAdvanceMs: Int, trackOffsetMs: Int): Long =
    BilibiliLyricOffsetStore.effectiveAdvance(globalAdvanceMs, trackOffsetMs)

internal fun isBilibiliMediaId(mediaId: String?): Boolean =
    mediaId?.let(PlaybackTrackIdentity::decode)?.sourceId?.builtIn == MusicSource.Bilibili

/** Manual track alignment is always applied. Timed lyrics opt out of the global advance by default. */
internal fun playbackLyricAdvanceMs(
    globalMs: Int, trackMs: Int, precise: Boolean, applyToWords: Boolean, bilibili: Boolean,
): Long = if (!precise || applyToWords || bilibili) effectiveBilibiliLyricAdvance(globalMs, trackMs)
else trackMs.toLong()
