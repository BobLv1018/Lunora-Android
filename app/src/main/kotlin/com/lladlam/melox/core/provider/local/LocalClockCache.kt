package com.lladlam.melox.core.provider.local

import com.lladlam.melox.core.music.provider.SharedLoad
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Coalesce a tag read shared by the player, media notification and next-song preview.
 * Records are immutable snapshots from LocalMusicRepository. A new file, scan or edit
 * cannot consume a stale result even if the previous call is still reading a document. */
internal class LocalClockCache(scope: CoroutineScope, now: () -> Long = { System.nanoTime()/1_000_000L }) {
    private class Key(val record: LocalTrackRecord, val revision: Long) {
        override fun hashCode() = System.identityHashCode(record) * 31 + revision.hashCode()
        override fun equals(other: Any?) = other is Key && record === other.record && revision == other.revision
    }

    private class Result(val recording: LocalRecordingLyrics?)
    private val readers = Semaphore(2)
    private val cache = SharedLoad<Key, Result>(scope, capacity = 6, lifetimeMs = 30_000L, now = now)

    suspend fun read(
        record: LocalTrackRecord, revision: Long, load: suspend () -> LocalRecordingLyrics?,
    ): LocalRecordingLyrics? {
        if (record.lyricsEdited) return null
        return cache.get(Key(record, revision)) { readers.withPermit { Result(load()) } }.recording
    }

    fun trim() = cache.trim()
}
