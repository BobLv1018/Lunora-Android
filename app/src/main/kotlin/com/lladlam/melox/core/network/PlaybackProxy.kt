package com.lladlam.melox.core.network

import android.net.ConnectivityManager
import android.net.Uri
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import okhttp3.OkHttpClient

internal data class PlaybackProxy(val host: String?, val port: Int, val exclusions: List<String>, val pac: String?) {
    fun route(destination: String): Proxy? {
        val address = host?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (pac != null || port !in 1..65535) return null
        val name = destination.trimEnd('.')
        if (exclusions.any {
                val rule = it.trim().trimEnd('.')
                rule == "*" || name.equals(rule, true) ||
                    (rule.startsWith("*.") && name.endsWith(rule.drop(1), true))
            }) return Proxy.NO_PROXY
        return Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(address, port))
    }
}

// Android can replace the process selector after Wi-Fi or PAC changes. Do not
// capture its startup instance in a long-lived player or provider client.
internal class PlaybackProxySelector(
    private val current: () -> PlaybackProxy?,
    private val platform: () -> ProxySelector? = { ProxySelector.getDefault() },
) : ProxySelector() {
    override fun select(uri: URI): List<Proxy> {
        val host = uri.host ?: return listOf(Proxy.NO_PROXY)
        current()?.route(host)?.let { return listOf(it) }
        return platform()?.select(uri)?.takeIf { it.isNotEmpty() } ?: listOf(Proxy.NO_PROXY)
    }

    override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) {
        platform()?.connectFailed(uri, sa, ioe)
    }
}

internal object PlaybackRouting {
    @Volatile var connectivity: ConnectivityManager? = null

    private fun snapshot(): PlaybackProxy? {
        val info = try { connectivity?.defaultProxy } catch (_: SecurityException) { null } ?: return null
        return PlaybackProxy(info.host, info.port, info.exclusionList.orEmpty().toList(),
            info.pacFileUrl?.takeUnless { it == Uri.EMPTY }?.toString())
    }

    fun configure(builder: OkHttpClient.Builder, media: Boolean = false): OkHttpClient.Builder {
        val selector = PlaybackProxySelector(::snapshot)
        val pool = okhttp3.ConnectionPool()
        var previous: PlaybackProxy? = null
        return builder.connectionPool(pool).proxySelector(selector).addInterceptor { chain ->
            val config = snapshot()
            // OkHttp can reuse a pooled connection before consulting ProxySelector.
            synchronized(pool) {
                if (previous != config) {
                    previous = config
                    pool.evictAll()
                }
            }
            val request = chain.request()
            val url = request.url
            // The restricted cleartext transport resolves synthetic hosts locally.
            // Only upgrade first-party CDNs, never arbitrary user/server URLs.
            val upgrade = media && !url.isHttps && url.port == 80 &&
                (url.host.endsWith(".music.126.net") || url.host.endsWith(".qqmusic.qq.com")) &&
                selector.select(url.toUri()).first().type() == Proxy.Type.HTTP
            chain.proceed(if (upgrade) request.newBuilder()
                .url(url.newBuilder().scheme("https").port(443).build()).build() else request)
        }
    }
}
