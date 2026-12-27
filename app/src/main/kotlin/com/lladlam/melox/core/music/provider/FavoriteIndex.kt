package com.lladlam.melox.core.music.provider

/** A single confirmed edit is not a complete list. Keep edits that raced a list read. */
internal class FavoriteIndex<K> private constructor(
    private val ids: Set<K>?,
    private val edits: Map<K, Edit>,
) {
    constructor() : this(null, emptyMap())
    private class Edit(val liked: Boolean, val confirmedAt: Long)

    fun lookup(id: K): Boolean? = edits[id]?.liked ?: ids?.contains(id)

    fun confirm(id: K, liked: Boolean) = confirmAt(id, liked, System.nanoTime())

    internal fun confirmAt(id: K, liked: Boolean, now: Long) =
        FavoriteIndex(ids, edits + (id to Edit(liked, now)))

    fun merge(start: FavoriteIndex<K>, remote: Set<K>) =
        FavoriteIndex(remote, edits.filter { (key, edit) -> start.edits[key] !== edit })

    // Provider lists can lag behind a successful write. Keep only conflicting
    // recent writes for a bounded grace period, then let external changes win.
    val awaitingCloud: Boolean get() = edits.isNotEmpty()

    fun mergeCloud(start: FavoriteIndex<K>, remote: Set<K>, now: Long = System.nanoTime()) =
        FavoriteIndex(remote, edits.filter { (key, edit) ->
            start.edits[key] !== edit ||
                (edit.liked != remote.contains(key) && now - edit.confirmedAt < 30_000_000_000L)
        })
}
