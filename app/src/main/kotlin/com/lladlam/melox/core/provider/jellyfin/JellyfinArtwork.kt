package com.lladlam.melox.core.provider.jellyfin

import android.content.Context
import android.graphics.BitmapFactory
import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.lladlam.melox.core.network.MeloXHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okio.Buffer

/** Queue, history, media sessions and logs only get an opaque artwork reference. */
internal class JellyfinArtwork private constructor(
    private val app: Context, private val data: String, private val options: Options,
) : Fetcher {
    override suspend fun fetch(): SourceFetchResult = slots.withPermit {
        runInterruptible(Dispatchers.IO) {
            val session = JellyfinSessionStore.read(app)
            val itemId = data.substringAfterLast('/')
            check(session.isLoggedIn && session.artwork(itemId) == data) { "Jellyfin 账号已切换" }
            val url = session.baseUrl.toHttpUrl().newBuilder()
                .addPathSegment("Items").addPathSegment(itemId).addPathSegments("Images/Primary")
                .addQueryParameter("maxWidth", "1280").build()
            val request = Request.Builder().url(url).header("X-Emby-Token", session.accessToken).build()
            val client = transport.client(session.baseUrl, session.trustUserServer, session.certificate)
            val bytes = client.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "Jellyfin 图片加载失败" }
                val source = response.body.source()
                require(!source.request(6L * 1024 * 1024 + 1)) { "Jellyfin 封面过大" }
                source.readByteArray()
            }
            check(JellyfinSessionStore.read(app) == session) { "Jellyfin 账号已切换" }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096 &&
                bounds.outWidth.toLong() * bounds.outHeight <= 8_000_000)
            SourceFetchResult(ImageSource(Buffer().write(bytes), options.fileSystem), bounds.outMimeType, DataSource.NETWORK)
        }
    }

    // Coil may serve memory hits without calling fetch(). Check ownership before and after those as well.
    class Guard(private val app: Context) : coil3.intercept.Interceptor {
        override suspend fun intercept(chain: coil3.intercept.Interceptor.Chain): coil3.request.ImageResult {
            val data = chain.request.data.toString()
            if (!data.startsWith("lunora-jellyfin://")) return chain.proceed()
            val session = kotlinx.coroutines.withContext(Dispatchers.IO) { JellyfinSessionStore.read(app) }
            check(session.artwork(data.substringAfterLast('/')) == data) { "Jellyfin 账号已切换" }
            val result = chain.proceed()
            check(kotlinx.coroutines.withContext(Dispatchers.IO) { JellyfinSessionStore.read(app) } == session) {
                "Jellyfin 账号已切换"
            }
            return result
        }
    }

    class Factory(private val app: Context) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == "lunora-jellyfin") JellyfinArtwork(app, data.toString(), options) else null
    }

    private companion object {
        val slots = Semaphore(3)
        val transport by lazy { JellyfinTransport(MeloXHttpClient.shared) }
    }
}
