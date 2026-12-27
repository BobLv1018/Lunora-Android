package com.lladlam.melox.core.provider.local

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Only create as many jobs as readers. The allocation order of the result is independent of IO completion. */
internal suspend fun <T, R : Any> List<T>.scanMap(
    readers: Int,
    transform: suspend (T) -> R?,
): List<R> = coroutineScope {
    require(readers > 0)
    if (isEmpty()) return@coroutineScope emptyList()
    val cursor = AtomicInteger()
    val slots = MutableList<R?>(size) { null }
    coroutineScope {
        repeat(minOf(size, readers)) {
            launch {
                while (true) {
                    ensureActive()
                    val i = cursor.getAndIncrement()
                    if (i >= size) break
                    slots[i] = transform(this@scanMap[i])
                }
            }
        }
    }
    slots.filterNotNull()
}

/** A failed read is different from an authorized, successfully read, empty folder. */
internal data class ScannedSource(val root: String?, val files: List<LocalTrackRecord>?)

internal fun mergeScannedSources(
    previous: List<LocalTrackRecord>,
    scans: List<ScannedSource>,
    atStart: List<LocalTrackRecord> = previous,
): List<LocalTrackRecord> {
    val unreadable = scans.filter { it.files == null }.map { it.root }.toSet()
    // A physical tag write may replace a file while its directory is being enumerated.
    // Preserve that newer edit even if the provider returned stale size/mtime or temporarily hid the row.
    val edits = if (atStart === previous) emptyMap() else {
        val revisions = atStart.associate { it.fileKey to it.editRevision }
        previous.filter { it.editRevision > (revisions[it.fileKey] ?: 0L) }
            .associateBy(LocalTrackRecord::fileKey)
    }
    return (scans.asSequence().flatMap { it.files.orEmpty() }.map { edits[it.fileKey] ?: it } +
        previous.asSequence().filter { it.sourceRootUri in unreadable || it.fileKey in edits })
        .distinctBy(LocalTrackRecord::fileKey).toList()
}
