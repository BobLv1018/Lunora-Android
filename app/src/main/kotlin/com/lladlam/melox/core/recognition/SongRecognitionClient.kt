package com.lladlam.melox.core.recognition

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import com.lladlam.melox.core.model.SearchSong
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class SongRecognitionResult(
    val song: SearchSong,
    val startTimeMs: Long,
)

/** Android port of MeloX's NetEase audio-fingerprint recognition pipeline. */
class SongRecognitionClient(
    private val context: Context,
    private val httpClient: OkHttpClient = com.lladlam.melox.core.network.MeloXHttpClient.shared,
) : AutoCloseable {
    private val fingerprintRuntime = FingerprintRuntime(context.applicationContext)

    companion object {
        const val SampleRate = 8_000
    }

    suspend fun recognize(durationSeconds: Int, offlineOnly: Boolean = false): List<SongRecognitionResult> {
        require(durationSeconds in 3..15)
        val samples = capture(durationSeconds)
        return recognizePcm(samples, durationSeconds, offlineOnly)
    }

    suspend fun recognizeLocal(uri: Uri, durationMs: Long, segmentStartMs: Long? = null): List<SongRecognitionResult> =
        recognizeLocalAt(uri, durationMs, segmentStartMs, seconds = 9)

    /**
     * Extract an arbitrary random segment from the actual audio file and send
     * that fragment's fingerprint to the recognizer. Used by the two-segment
     * lyric fallback so it never records through the microphone.
     */
    suspend fun recognizeLocalAt(
        uri: Uri,
        durationMs: Long,
        segmentStartMs: Long?,
        seconds: Int = 3,
    ): List<SongRecognitionResult> {
        require(seconds in 3..15)
        val samples = LocalAudioSegmentExtractor.extract(
            context,
            uri,
            durationMs,
            seconds * 1_000L,
            segmentStartMs,
        )
        // Metadata and lyric repair need a provider ID, never the local file's own label.
        val normalized = prepareRecording(samples) ?: return emptyList()
        val length = minOf(seconds, normalized.size / SampleRate)
        if (length < 3) return emptyList()
        return match(fingerprintRuntime.generate(normalized.copyOf(length * SampleRate)), length)
    }

    suspend fun recognizePcm(
        samples: FloatArray, durationSeconds: Int, offlineOnly: Boolean = false,
    ): List<SongRecognitionResult> = withContext(Dispatchers.Default) {
        require(durationSeconds in 3..15)
        require(samples.size == durationSeconds * SampleRate)
        val pcm = prepareRecording(samples) ?: return@withContext emptyList()
        val local = LocalRecognitionModel(context).identify(pcm)
        if (local != null) return@withContext listOf(local)
        if (offlineOnly) return@withContext emptyList()
        val full = match(fingerprintRuntime.generate(pcm), durationSeconds)
        if (full.size == 1 || durationSeconds < 6) return@withContext full
        val seconds = if (durationSeconds >= 9) 6 else 3
        val start = activeSliceStart(pcm, seconds)
        val part = pcm.copyOfRange(start, start + seconds * SampleRate)
        val retry = try {
            match(fingerprintRuntime.generate(part), seconds)
        } catch (e: IOException) {
            if (full.isEmpty()) throw e else return@withContext full
        }
        combineRecognitionResults(full, retry, start * 1000L / SampleRate)
    }

    suspend fun recognizePlayback(
        resultCode: Int,
        data: android.content.Intent,
        durationSeconds: Int,
        offlineOnly: Boolean = false,
    ): List<SongRecognitionResult> {
        val samples = PlaybackAudioCapture.capture(context, resultCode, data, durationSeconds)
        return recognizePcm(samples, durationSeconds, offlineOnly)
    }

    override fun close() {
        fingerprintRuntime.close()
    }

    @SuppressLint("MissingPermission")
    private suspend fun capture(durationSeconds: Int): FloatArray = withContext(Dispatchers.IO) {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(SampleRate, channel, encoding)
        if (minimum <= 0) throw IOException("当前设备不支持听歌识曲所需的 8 kHz 录音")
        val recorder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SampleRate)
                    .setChannelMask(channel)
                    .setEncoding(encoding)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minimum * 2, 4_096))
            .build()
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IOException("麦克风初始化失败")
        }

        val target = durationSeconds * SampleRate
        val pcm = ShortArray(target)
        var offset = 0
        try {
            recorder.startRecording()
            var stalls = 0
            while (offset < target) {
                ensureActive()
                val count = recorder.read(pcm, offset, minOf(2_048, target - offset), AudioRecord.READ_BLOCKING)
                if (count < 0) throw IOException("录音读取失败：$count")
                if (count == 0) {
                    if (++stalls > 40) throw IOException("麦克风未返回音频，请检查占用和录音权限")
                    kotlinx.coroutines.delay(20)
                    continue
                }
                stalls = 0
                offset += count
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
        if (offset < SampleRate) throw IOException("没有收到足够的麦克风音频")
        FloatArray(offset) { pcm[it] / 32768f }
    }

    private suspend fun match(fingerprint: String, durationSeconds: Int): List<SongRecognitionResult> =
        withContext(Dispatchers.IO) {
            if (fingerprint.isBlank()) throw IOException("音频指纹为空")
            val url = "https://interface.music.163.com/api/music/audio/match".toHttpUrl()
                .newBuilder()
                .addQueryParameter("sessionId", "0123456789abcdef")
                .addQueryParameter("algorithmCode", "shazam_v2")
                .addQueryParameter("duration", durationSeconds.toString())
                .addQueryParameter("rawdata", fingerprint)
                .addQueryParameter("times", "1")
                .addQueryParameter("decrypt", "1")
                .build()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android) MeloX/1.0")
                .get()
                .build()
            val call = httpClient.newCall(request)
            call.timeout().timeout(9, java.util.concurrent.TimeUnit.SECONDS)
            val body = suspendCancellableCoroutine<String> { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : okhttp3.Callback {
                    override fun onFailure(call: okhttp3.Call, e: IOException) {
                        continuation.resumeWithException(e)
                    }
                    override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                        continuation.resumeWith(runCatching {
                            response.use {
                                if (!it.isSuccessful) throw IOException("听歌识曲请求失败：HTTP ${it.code}")
                                it.body.string()
                            }
                        })
                    }
                })
            }
            run {
                val root = JSONObject(body)
                if (root.optInt("code", 200) != 200) {
                    throw IOException(root.optString("message").ifBlank { "网易云听歌识曲服务返回错误" })
                }
                val candidates = root.optJSONObject("data")?.optJSONArray("result") ?: JSONArray()
                buildList {
                    val seen = mutableSetOf<Long>()
                    for (index in 0 until candidates.length()) {
                        val candidate = candidates.optJSONObject(index) ?: continue
                        val song = parseSong(candidate.optJSONObject("song")) ?: continue
                        if (!seen.add(song.id)) continue
                        add(SongRecognitionResult(song, candidate.optLong("startTime", 0L).coerceAtLeast(0L)))
                    }
                }
            }
        }

    private fun parseSong(value: JSONObject?): SearchSong? {
        value ?: return null
        val id = value.optLong("id", -1L)
        if (id <= 0L) return null
        val album = value.optJSONObject("al") ?: value.optJSONObject("album")
        val artwork = album?.optString("picUrl")
            ?.takeIf(String::isNotBlank)
            ?: album?.optString("blurPicUrl")?.takeIf(String::isNotBlank)
            ?: value.optString("picUrl").takeIf(String::isNotBlank)
        val artistArray = value.optJSONArray("ar") ?: value.optJSONArray("artists") ?: JSONArray()
        val artists = buildList {
            for (index in 0 until artistArray.length()) {
                artistArray.optJSONObject(index)?.optString("name")?.takeIf(String::isNotBlank)?.let(::add)
            }
        }.joinToString(" / ").ifBlank { "未知歌手" }
        val artistId = if (artistArray.length() > 0) artistArray.optJSONObject(0)?.optLong("id")?.takeIf { it > 0 } else null
        val albumId = album?.optLong("id")?.takeIf { it > 0 }
        return SearchSong(
            id = id,
            name = value.optString("name").ifBlank { "未知歌曲" },
            artists = artists,
            album = album?.optString("name").orEmpty(),
            albumId = albumId,
            artistId = artistId,
            artworkUrl = artwork?.replace("http://", "https://"),
            durationMs = value.optLong("dt", value.optLong("duration", 0L)).coerceAtLeast(0L),
        )
    }
}

internal fun combineRecognitionResults(
    full: List<SongRecognitionResult>, part: List<SongRecognitionResult>, offsetMs: Long,
): List<SongRecognitionResult> {
    if (full.isEmpty()) return part.map { it.copy(startTimeMs = (it.startTimeMs - offsetMs).coerceAtLeast(0)) }
    // A second window is evidence only when the track and timeline both agree.
    return full.sortedByDescending { candidate ->
        part.any { it.song.id == candidate.song.id &&
            kotlin.math.abs(it.startTimeMs - candidate.startTimeMs - offsetMs) <= 1200L }
    }
}

private class FingerprintRuntime(private val context: Context) {
    private val generationMutex = Mutex()
    private var webView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    suspend fun generate(samples: FloatArray): String = generationMutex.withLock {
        val pcm = withContext(Dispatchers.Default) {
            val bytes = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            bytes.asFloatBuffer().put(samples)
            Base64.encodeToString(bytes.array(), Base64.NO_WRAP)
        }
        withTimeoutOrNull(8000L) { generateOnMain(pcm) } ?: throw IOException("生成音频指纹超时，请重试")
    }

    private suspend fun generateOnMain(pcm: String): String = withContext(Dispatchers.Main) {
        try {
            suspendCancellableCoroutine<String> { continuation ->
                val completed = AtomicBoolean(false)
                val runtimeView = webView ?: WebView(context).also {
                    it.settings.javaScriptEnabled = true
                    it.settings.allowFileAccess = true
                    webView = it
                }
                fun finish(result: Result<String>) {
                    if (!completed.compareAndSet(false, true)) return
                    result.onSuccess(continuation::resume).onFailure(continuation::resumeWithException)
                }
                continuation.invokeOnCancellation {
                    completed.set(true)
                }
                runtimeView.addJavascriptInterface(object {
                    @JavascriptInterface fun onFingerprint(value: String) = finish(
                        if (value.isBlank()) Result.failure(IOException("音频指纹生成失败")) else Result.success(value),
                    )
                    @JavascriptInterface fun onError(message: String) = finish(
                        Result.failure(IOException("音频指纹生成失败：$message")),
                    )
                }, "MeloXNative")
                runtimeView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        if (completed.get()) return
                        val script = """
                        (async function() {
                          try {
                            const bytes = Uint8Array.from(atob('$pcm'), c => c.charCodeAt(0));
                            const input = new Float32Array(bytes.buffer, bytes.byteOffset, Math.floor(bytes.byteLength / 4));
                            const result = await GenerateFP(input);
                            MeloXNative.onFingerprint(String(result || ''));
                          } catch (error) {
                            MeloXNative.onError(String(error && (error.stack || error.message) || error));
                          }
                        })();
                        """.trimIndent()
                        view.evaluateJavascript(script, null)
                    }
                }
                runtimeView.loadUrl("file:///android_asset/AudioFingerprint/runtime.html")
            }
        } finally {
            webView?.apply {
                stopLoading()
                removeJavascriptInterface("MeloXNative")
                webViewClient = WebViewClient()
            }
        }
    }

    fun close() {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val runtimeView = webView ?: return@post
            webView = null
            runtimeView.stopLoading()
            runtimeView.removeJavascriptInterface("MeloXNative")
            runtimeView.destroy()
        }
    }
}
