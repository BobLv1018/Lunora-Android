package com.lladlam.melox.playback

internal object PlaybackBufferPolicy {
    const val STREAM_MIN_MS = 40_000
    const val STREAM_MAX_MS = 60_000
    const val HEAD_BYTES = 1_048_576L

    fun canPrefetch(loading: Boolean, bufferedMs: Long, bufferedPosition: Long, duration: Long): Boolean =
        !loading && (bufferedMs >= STREAM_MIN_MS || (duration > 0L && bufferedPosition >= duration))

    fun needsNetwork(scheme: String?, local: Boolean): Boolean =
        !local && !scheme.isNullOrEmpty() && scheme !in setOf("file", "content", "asset", "android.resource", "rawresource", "data")
}

/** Time without buffer progress, excluding paused time and earlier tracks. */
internal class BufferingWatch {
    private var since: Long? = null
    private var bufferedMs = 0L

    fun reset() {
        since = null
        bufferedMs = 0L
    }

    fun stalledFor(now: Long, buffer: Long): Long {
        if (since == null || buffer > bufferedMs) {
            since = now
            bufferedMs = buffer
        }
        return now - requireNotNull(since)
    }
}
