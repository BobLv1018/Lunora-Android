package com.lladlam.melox.miplay

internal data class MiPlayDevice(val id: String, val name: String, val room: String)

/** Main-thread list. MiLink can send lost/found pairs for the same speaker during a scan. */
internal class MiPlayRoster {
    private val rows = linkedMapOf<String, MiPlayDevice>()
    private val expires = mutableMapOf<String, Long>()
    val devices get() = rows.values.toList()
    val rechecking get() = expires.isNotEmpty()

    fun confirmed(id: String): Boolean = id in rows && id !in expires

    fun seen(id: String, name: String, room: String?): MiPlayDevice? {
        if (id.isBlank()) return null
        val old = rows[id]
        val current = MiPlayDevice(
            id,
            name.trim().takeUnless { it.isBlank() || it == "MiPlay" } ?: old?.name ?: "MiPlay",
            room?.trim()?.takeIf { it.isNotBlank() } ?: old?.room.orEmpty(),
        )
        expires.remove(id)
        rows[id] = current
        return current
    }

    fun lost(id: String?, now: Long) {
        if (id != null && id in rows) expires.getOrPut(id) { now + GRACE_MS }
    }

    fun invalidate(now: Long) {
        rows.keys.forEach { lost(it, now) }
    }

    fun expire(now: Long): Boolean {
        val removed = expires.filterValues { it <= now }.keys
        for (id in removed) {
            expires.remove(id)
            rows.remove(id)
        }
        return removed.isNotEmpty()
    }

    private companion object {
        const val GRACE_MS = 12_000L
    }
}
