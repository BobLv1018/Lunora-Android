package com.lladlam.melox.core.provider.jellyfin

import android.content.Context
import com.lladlam.melox.core.network.MeloXHttpClient
import com.lladlam.melox.core.network.RestrictedHttpClient
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import okio.buffer
import okio.source

/** PEM or DER certificate selected by the owner. Never import private keys or change device trust. */
internal fun readJellyfinCertificate(input: InputStream): String {
    val bytes = input.source().buffer().use {
        require(!it.request(65_537L)) { "证书文件过大" }
        it.readByteArray()
    }
    return parseCertificate(bytes).encoded.toByteString().base64()
}

private fun parseCertificate(bytes: ByteArray): X509Certificate =
    (CertificateFactory.getInstance("X.509").generateCertificate(bytes.inputStream()) as X509Certificate)
        .also { it.checkValidity() }

internal fun jellyfinCertificateLabel(certificate: String): String =
    requireNotNull(certificate.decodeBase64()).sha256().hex().take(16).chunked(4).joinToString(" ")

internal fun jellyfinOrigin(base: String): HttpUrl {
    val url = try {
        base.toHttpUrl()
    } catch (_: IllegalArgumentException) {
        throw IOException("请检查 Jellyfin 服务器地址")
    }
    require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
        "请填写服务器地址，不要包含密码、查询参数或锚点"
    }
    return url
}

private fun HttpUrl.matches(other: HttpUrl) = scheme == other.scheme && host == other.host && port == other.port

/** Only the explicitly chosen Jellyfin endpoint may use this trust anchor. Keep hostname verification. */
internal class JellyfinTransport(base: OkHttpClient, private val media: Boolean = false) {
    private val normal = base.newBuilder().cookieJar(CookieJar.NO_COOKIES).cache(null)
        .followRedirects(media).followSslRedirects(false).build()
    private val plain by lazy { RestrictedHttpClient.create(normal, followRedirects = media) }
    private data class Custom(val origin: HttpUrl, val certificate: String, val client: OkHttpClient)
    @Volatile private var custom: Custom? = null

    fun client(baseUrl: String, allowHttp: Boolean, certificate: String?): OkHttpClient {
        val url = jellyfinOrigin(baseUrl)
        if (!url.isHttps) {
            if (!allowHttp || certificate != null) throw IOException("HTTP 连接需要单独确认")
            return plain
        }
        if (certificate == null) return normal
        return custom?.takeIf { it.origin == url && it.certificate == certificate }?.client
            ?: buildCustom(url, certificate)
    }

    @Synchronized
    private fun buildCustom(url: HttpUrl, certificate: String): OkHttpClient {
        custom?.takeIf { it.origin == url && it.certificate == certificate }?.let { return it.client }
        val anchor = parseCertificate(requireNotNull(certificate.decodeBase64()).toByteArray())
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("server", anchor)
        }
        val manager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
            init(store)
            trustManagers.filterIsInstance<X509TrustManager>().single()
        }
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(manager), null) }
        val client = normal.newBuilder().sslSocketFactory(tls.socketFactory, manager)
            .addInterceptor { chain ->
                if (!url.matches(chain.request().url)) throw IOException("Jellyfin 服务器已切换")
                try {
                    anchor.checkValidity()
                } catch (error: java.security.cert.CertificateException) {
                    throw IOException("请更新 Jellyfin 证书", error)
                }
                chain.proceed(chain.request())
            }
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                val next = response.header("Location")?.let(chain.request().url::resolve)
                if (response.code in 300..399 && next != null && !url.matches(next)) {
                    response.close()
                    throw IOException("自定义证书仅适用于当前 Jellyfin 服务器")
                }
                response
            }
            .build()
        custom = Custom(url, certificate, client)
        return client
    }
}

/** Media3 opens the resolved URL separately from the library API. Scope its trust to the same account. */
internal class JellyfinMediaCalls(
    private val sessionProvider: () -> JellyfinSession,
    private val fallback: OkHttpClient,
) : Call.Factory {
    constructor(context: Context) : this(
        context.applicationContext.let { app -> { JellyfinSessionStore.read(app) } },
        MeloXHttpClient.thirdPartyAndMedia,
    )

    private val rejected by lazy {
        // OkHttp's Call.Factory must return a Call; Media3 handles the failure when it opens this call.
        OkHttpClient.Builder().addInterceptor { throw IOException("Jellyfin 账号或服务器已切换，请重试") }.build()
    }
    private val transport by lazy {
        JellyfinTransport(OkHttpClient.Builder().readTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build(), media = true)
    }

    override fun newCall(request: Request): Call {
        val token = request.header("X-Emby-Token") ?: return fallback.newCall(request)
        val session = sessionProvider()
        val matches = session.isLoggedIn && session.accessToken == token && runCatching {
            val origin = jellyfinOrigin(session.baseUrl)
            origin.matches(request.url) &&
                (origin.isHttps || session.trustUserServer) &&
                request.url.encodedPath.startsWith(origin.encodedPath.trimEnd('/') + "/")
        }.getOrDefault(false)
        if (!matches) return rejected.newCall(request.newBuilder().removeHeader("X-Emby-Token").build())
        val media = request.newBuilder().removeHeader("Referer").build()
        if (session.certificate == null) return fallback.newCall(media)
        val client = try {
            transport.client(session.baseUrl, session.trustUserServer, session.certificate)
        } catch (error: Exception) {
            return fallback.newBuilder().addInterceptor { throw IOException("无法读取 Jellyfin 证书", error) }
                .build().newCall(media)
        }
        return client.newCall(media)
    }
}
