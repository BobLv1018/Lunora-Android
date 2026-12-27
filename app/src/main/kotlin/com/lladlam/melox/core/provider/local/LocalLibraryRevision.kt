package com.lladlam.melox.core.provider.local

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Shared invalidation signal for committed scans, playlist and song edits.
 * Playback uses the edit stream to update queue metadata without restarting a track. */
object LocalLibraryRevision {
    @Volatile internal var activeFile: String? = null
    internal val edits = kotlinx.coroutines.flow.MutableSharedFlow<LocalTrackRecord>(extraBufferCapacity = 16)
    private val _revision = MutableStateFlow(0L)

    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun bump() {
        do {
            val old = _revision.value
        } while (!_revision.compareAndSet(old, old + 1L))
    }
}
