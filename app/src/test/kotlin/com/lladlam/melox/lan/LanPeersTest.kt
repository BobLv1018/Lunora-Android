package com.lladlam.melox.lan

import org.junit.Assert.*
import org.junit.Test

class LanPeersTest {
    private fun peer(id: String, ip: String = "192.168.0.4", port: Int = 47831) =
        MeloXLanDevice(id, "speaker", "android", address = ip, port = port)

    @Test fun addressLookupOnlyAcceptsCanonicalPrivateIpv4() {
        for (ip in listOf("10.4.2.1", "172.16.0.1", "172.31.255.10", "192.168.200.1")) {
            assertTrue(ip, validLanAddress(ip))
        }
        for (ip in listOf("172.15.1.1", "172.32.1.1", "192.169.0.1", "127.0.0.1", "::1", "169.254.1.2",
            "10.1.1.256", "10.-1.1.2", "10.0.0.01", "10.01", "10.2.3.4:80", "10.2.3.", "example.org")) {
            assertFalse(ip, validLanAddress(ip))
        }
    }

    @Test fun transientLossKeepsPeersAndExpiryIsPerDevice() {
        val peers = LanPeers()
        peers.update(listOf(peer("a"), peer("b")), 100)
        assertEquals(2, peers.update(emptyList(), 4000).size)
        peers.update(listOf(peer("b")), 5000)
        assertEquals(listOf("b"), peers.update(emptyList(), 12100).map { it.deviceId })
        assertTrue(peers.update(emptyList(), 17000).isEmpty())
    }

    @Test fun directedFailureNeverReturnsAnotherDevice() {
        val cache = LanPeers()
        val a = peer("a")
        val b = peer("b", "10.0.0.12")
        cache.update(listOf(a), 0)
        assertTrue(cache.update(emptyList(), 50, b.address).isEmpty())
        assertEquals(listOf(b), cache.update(listOf(a, b), 100, b.address))
        assertEquals(listOf(a), cache.update(emptyList(), 150))
    }

    @Test fun newestEndpointSupersedesCachedAddressWithoutReordering() {
        val peers = LanPeers()
        peers.update(listOf(peer("a"), peer("b")), 0)
        val newer = peer("a", "10.0.0.12", 50000)
        val results = peers.update(listOf(newer, newer), 1200)
        assertEquals(listOf("a", "b"), results.map { it.deviceId })
        assertEquals(newer, results.first())
    }
}
