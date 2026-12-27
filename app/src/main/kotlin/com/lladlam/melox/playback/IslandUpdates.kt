package com.lladlam.melox.playback

/** Only the most recent clock/track state is useful when HyperOS finishes its transition. */
internal class IslandUpdates<T : Any> {
    var published: T? = null
        private set
    private var latest: T? = null
    private var dueAt: Long? = null
    private var earliest = 0L
    private var transportUntil = 0L

    // A lyric timer may already be due when the user presses a transport control.
    // The caller removes that timer and immediately offers the new player state.
    fun beginTransport(now: Long) {
        cancelPending()
        transportUntil = now + 750L
    }

    fun inTransport(now: Long) = now < transportUntil

    // A null result leaves the existing timer alone. Repeated events cannot postpone a flush.
    fun offer(frame: T?, now: Long): Long? {
        latest = frame
        if (dueAt != null || frame == published) return null
        val due = maxOf(earliest, transportUntil, now + if (frame == null) 1_200L else 260L)
        dueAt = due
        return due
    }

    fun flush(now: Long, emit: (T?) -> Unit) {
        if (now < (dueAt ?: return)) return
        dueAt = null
        val next = latest
        if (next == published) return
        earliest = now + 1_500L
        published = next
        emit(next)
    }

    fun cancelPending() {
        latest = published
        dueAt = null
    }

    fun clear(): Boolean {
        val wasVisible = published != null
        published = null
        cancelPending()
        return wasVisible
    }
}
