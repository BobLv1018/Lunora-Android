package com.lladlam.melox.lan

internal fun validLanAddress(text: String): Boolean {
    val parts = text.split('.')
    if (parts.size != 4) return false
    val octets = parts.map { part ->
        val value = part.toIntOrNull() ?: return false
        if (value !in 0..255 || value.toString() != part) return false
        value
    }
    return octets[0] == 10 || octets[0] == 172 && octets[1] in 16..31 ||
        octets[0] == 192 && octets[1] == 168
}

/** One missed announcement is not a disconnect. Owned by the visible output sheet. */
internal class LanPeers {
    private val peers = linkedMapOf<String, Pair<MeloXLanDevice, Long>>()

    fun update(found: List<MeloXLanDevice>, now: Long, target: String? = null): List<MeloXLanDevice> {
        // A directed lookup must never fall back to the broadcast cache on failure.
        if (target != null) return found.filter { it.address == target }
        for (peer in found) peers[peer.deviceId] = peer to now
        peers.entries.removeAll { now - it.value.second >= 12_000L }
        return peers.values.map { it.first }
    }
}
