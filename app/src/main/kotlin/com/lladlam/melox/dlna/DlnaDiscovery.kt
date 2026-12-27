package com.lladlam.melox.dlna

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.time.TimeSource

internal object DlnaDiscovery {
    fun location(response: String): String? {
        val status = response.lineSequence().first().trim().split(Regex("\\s+"), limit = 3)
        if (status.first().uppercase() !in listOf("HTTP/1.1", "HTTP/1.0") || status.getOrNull(1) != "200") return null
        return response.lineSequence().firstOrNull { it.substringBefore(':').trim().equals("location", true) }
            ?.substringAfter(':')?.trim()?.takeIf { it.startsWith("http://", true) }
    }

    internal fun descriptionUrl(response: String, source: InetAddress): String? {
        val url = location(response) ?: return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        // A reply must not redirect the discovery request to an unrelated host.
        if (uri.userInfo != null || uri.host != source.hostAddress || uri.port > 65535) return null
        return url
    }

    fun scan(context: Context): Flow<DlnaDevice> = channelFlow {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching {
            wifi?.createMulticastLock("Lunora-DLNA")?.apply { setReferenceCounted(false); acquire() }
        }.getOrNull() // SSDP unicast replies can still work without a multicast lock.
        try {
            MulticastSocket().use { socket ->
                socket.timeToLive = 1
                runCatching {
                    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching
                    val network = cm.activeNetwork ?: return@runCatching
                    if (cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                        val name = cm.getLinkProperties(network)?.interfaceName ?: return@runCatching
                        NetworkInterface.getByName(name)?.let { socket.networkInterface = it }
                    }
                }
                val permits = Semaphore(4)
                search(socket) { url ->
                    launch {
                        val devices = permits.withPermit {
                            try {
                                val response = DlnaHttp.request(url)
                                if (response.code == 200) DlnaXml.devices(response.body, url) else emptyList()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }
                        devices.forEach { send(it) }
                    }
                }
            }
        } finally { runCatching { if (lock?.isHeld == true) lock.release() } }
    }.flowOn(Dispatchers.IO)

    private suspend fun search(socket: DatagramSocket, onLocation: (String) -> Unit) {
        socket.soTimeout = 200
        val group = InetAddress.getByName("239.255.255.250")
        val targets = listOf(
            "urn:schemas-upnp-org:device:MediaRenderer:1",
            "urn:schemas-upnp-org:device:MediaRenderer:2",
            "urn:schemas-upnp-org:service:AVTransport:1",
            "ssdp:all",
        )
        val seen = mutableSetOf<String>()
        val buffer = ByteArray(16 * 1024)
        val start = TimeSource.Monotonic.markNow()
        var round = 0
        while (start.elapsedNow().inWholeMilliseconds < 3_200 && seen.size < 48) {
            kotlin.coroutines.coroutineContext.ensureActive()
            if (round < 2 && start.elapsedNow().inWholeMilliseconds >= round * 800L) {
                for (target in targets) {
                    val bytes = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n").toByteArray(Charsets.US_ASCII)
                    socket.send(DatagramPacket(bytes, bytes.size, group, 1900))
                }
                round++
            }
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) { continue }
            val url = descriptionUrl(String(buffer, 0, packet.length, Charsets.UTF_8), packet.address) ?: continue
            if (seen.add(url)) onLocation(url)
        }
    }
}
