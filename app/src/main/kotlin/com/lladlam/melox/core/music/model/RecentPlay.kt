package com.lladlam.melox.core.music.model

import java.time.Instant

/** Some providers supply only a heading (e.g. Today), or only the ordering. */
internal data class RecentPlay(val track: MusicTrack, val playedAt: Long = 0L, val section: String? = null) {
    companion object {
        fun timestamp(raw: Long): Long {
            val millis = when (raw) {
                in 1_000_000_000L..9_999_999_999L -> raw * 1_000L
                in 1_000_000_000_000L..9_999_999_999_999L -> raw
                in 1_000_000_000_000_000L..9_999_999_999_999_999L -> raw / 1_000L
                else -> return 0L
            }
            return millis.takeIf { it <= System.currentTimeMillis() + 86_400_000L } ?: 0L
        }

        fun timestamp(iso: String): Long =
            runCatching { timestamp(Instant.parse(iso).toEpochMilli()) }.getOrDefault(0L)
    }
}
