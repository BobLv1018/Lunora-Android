package com.lladlam.melox.core.provider.qqmusic

import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.model.PlaybackResolution
import com.lladlam.melox.core.music.model.ProviderTrackMetadata
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * QQ Music playback resolver following the current music.vkey.GetVkey/UrlGetVkey
 * request shape. The candidate list is ordered from the requested tier down to a
 * safe fallback and the returned PlaybackResolution reports the tier that really
 * produced a purl instead of pretending the requested tier succeeded.
 */
class QQMusicPlaybackVkeyClient(
    private val sessionProvider: () -> QQMusicSession,
    private val httpClient: OkHttpClient = com.lladlam.melox.core.network.MeloXHttpClient.shared,
) {
    suspend fun resolve(
        track: MusicTrack,
        requestedQuality: AudioQualityTier,
    ): PlaybackResolution = withContext(Dispatchers.IO) {
        require(track.id.source == MusicSource.QQMusic)
        val metadata = (track.providerMetadata as? ProviderTrackMetadata.QQMusic)
            ?: ProviderTrackMetadata.QQMusic(songMid = track.id.value)
        val songMid = metadata.songMid.trim().takeUnless { it.isBlank() || it.equals("null", true) }
            ?: track.id.value.trim()
        val session = sessionProvider()
        val candidates = requestedQuality.qqPlaybackCandidates()
        // Album editions can have a file MID different from the song MID at
        // every tier. Old history entries often contain only the song MID.
        val deadline = System.nanoTime() + 17_000_000_000L
        val storedMid = metadata.mediaMid?.trim()?.takeUnless { it.isEmpty() || it.equals("null", true) }
        var refreshed = false
        fun refresh(): String? {
            refreshed = true
            return try {
                lookupMediaMid(songMid, session, deadline)
            } catch (_: IOException) {
                null
            } catch (_: org.json.JSONException) {
                null
            }
        }
        var mediaMid = if (session.isLoggedIn && (storedMid == null || storedMid == songMid))
            refresh() ?: storedMid else storedMid

        var lastReason: String? = null
        val businessCodes = linkedSetOf<Int>()
        var transient: IOException? = null
        var responseReceived = false
        for (candidate in candidates) {
            ensureActive()
            if (System.nanoTime() >= deadline) throw IOException("QQ音乐音源请求超时")
            fun attempt() = runCatching {
                requestUrl(
                    songMid = songMid,
                    mediaMid = mediaMid ?: songMid.takeIf { candidate.actualTier == AudioQualityTier.Master },
                    candidate = candidate,
                    session = session,
                    deadline = deadline,
                )
            }
            var result = attempt()
            ensureActive()
            // A cached album file can be replaced. Refresh once on a missing file,
            // never on an entitlement denial or a transport failure.
            if (!refreshed && session.isLoggedIn && shouldRefreshQQFile(result)) {
                val fresh = refresh()
                ensureActive()
                if (fresh != null && fresh != mediaMid && System.nanoTime() < deadline) {
                    mediaMid = fresh
                    result = attempt()
                    ensureActive()
                }
            }
            val url = result.getOrNull()
            if (!url.isNullOrBlank()) {
                val served = candidate.servedBy(url)
                return@withContext PlaybackResolution.Playable(
                    url = url,
                    requestedQuality = requestedQuality,
                    actualQuality = served.actualTier,
                    bitrate = served.bitrate,
                    format = served.extension.removePrefix("."),
                )
            }
            when (val failure = result.exceptionOrNull()) {
                is QQVkeyBusinessException -> {
                    businessCodes += failure.businessCode
                    if (failure.businessCode == 104013) break
                    lastReason = failure.message
                }
                null -> responseReceived = true
                is java.util.concurrent.CancellationException -> throw failure
                is IOException -> {
                    transient = failure
                    lastReason = failure.message
                    if (failure is java.net.UnknownHostException || failure is java.net.SocketTimeoutException) break
                }
                else -> {
                    transient = IOException("QQ音乐音源响应格式异常", failure)
                    lastReason = failure.message ?: lastReason
                }
            }
        }

        // An unreachable API is not a declaration that the song has no source.
        if (!responseReceived && businessCodes.isEmpty()) transient?.let { throw it }
        if (!session.isLoggedIn) {
            PlaybackResolution.LoginRequired
        } else {
            PlaybackResolution.Unavailable(
                reason = businessCodes.qqVkeyFinalReason()
                    ?: lastReason
                    ?: "QQ音乐没有返回可播放的 ${requestedQuality.qqDisplayName()} 音源",
            )
        }
    }

    private fun requestUrl(
        songMid: String,
        mediaMid: String?,
        candidate: QQPlaybackCandidate,
        session: QQMusicSession,
        deadline: Long,
    ): String? {
        val guid = Random.nextLong(1_000_000_000L, 9_999_999_999L).toString()
        val filename = candidate.fileName(songMid, mediaMid)
        val param = JSONObject()
            .put("uin", session.uin.ifBlank { "0" })
            .put("filename", JSONArray().put(filename))
            .put("guid", guid)
            .put("songmid", JSONArray().put(songMid))
            .put("songtype", JSONArray().put(0))
            .put("loginflag", if (session.isLoggedIn) 1 else 0)
            .put("ctx", 0)
        val data = requestData("music.vkey.GetVkey", "UrlGetVkey", param, session, deadline)
        val entries = data.optJSONArray("midurlinfo") ?: return null
        val midUrl = (0 until entries.length()).mapNotNull(entries::optJSONObject)
            .firstOrNull { it.optString("filename") == filename }
            ?: entries.optJSONObject(0)?.takeIf { entries.length() == 1 } ?: return null
        val businessCode = midUrl.optInt("result", 0)
        if (businessCode != 0) throw QQVkeyBusinessException(businessCode)
        val sip = data.optJSONArray("sip") ?: JSONArray()
        return qqStreamUrl(midUrl.optString("purl"), List(sip.length()) { sip.optString(it) })
    }

    private fun lookupMediaMid(songMid: String, session: QQMusicSession, deadline: Long): String? {
        val param = JSONObject().put("ctx", 0).put("client", 1)
            .put("types", JSONArray().put(0)).put("modify_stamp", JSONArray().put(0))
            .put("mids", JSONArray().put(songMid))
        val data = requestData("music.trackInfo.UniformRuleCtrl", "CgiGetTrackInfo", param, session,
            minOf(deadline, System.nanoTime() + 2_500_000_000L))
        return qqTrackFileMid(data, songMid)
    }

    private fun requestData(module: String, method: String, param: JSONObject, session: QQMusicSession,
        deadline: Long = System.nanoTime() + 2_500_000_000L): JSONObject {
        val payload = JSONObject()
            .put(
                "comm",
                JSONObject()
                    .put("ct", 11)
                    .put("cv", 14_090_008)
                    .put("v", 14_090_008)
                    .put("qq", session.uin.ifBlank { "0" })
                    .put("authst", session.musicKey)
                    .put("tmeAppID", "qqmusic")
                    .apply {
                        if (session.isLoggedIn) put("tmeLoginType", qqMusicLoginType(session.musicKey))
                    }
                    .put("format", "json"),
            )
            .put(
                "req_0",
                JSONObject()
                    .put("module", module)
                    .put("method", method)
                    .put("param", param),
            )

        val payloadStr = payload.toString()
        val sign = QQMusicSigner.zzcSign(payloadStr)
        val request = Request.Builder()
            .url("https://u.y.qq.com/cgi-bin/musicu.fcg?sign=$sign")
            .header("User-Agent", "QQMusic 14090008(android 15)")
            .header("Accept", "application/json, text/plain, */*")
            .apply { if (session.cookie.isNotBlank()) header("Cookie", session.cookie) }
            .post(payloadStr.toRequestBody(JsonMediaType))
            .build()

        val call = httpClient.newCall(request)
        call.timeout().timeout((deadline - System.nanoTime()).coerceIn(1L, 5_000_000_000L),
            java.util.concurrent.TimeUnit.NANOSECONDS)
        call.execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) throw IOException("QQ音乐音源请求失败：HTTP ${response.code}")
            if (body.isBlank()) throw IOException("QQ音乐音源返回空响应")
            val root = JSONObject(body)
            val req = root.optJSONObject("req_0") ?: throw IOException("QQ音乐音源响应缺少 req_0")
            val code = req.optInt("code", 0)
            if (code != 0) {
                throw IOException(
                    req.optString("message")
                        .ifBlank { req.optString("msg") }
                        .ifBlank { "QQ音乐音源错误码 $code" },
                )
            }
            return req.optJSONObject("data") ?: throw IOException("QQ音乐音源响应没有数据")
        }
    }

    private companion object {
        val JsonMediaType = "application/json; charset=utf-8".toMediaType()
    }
}

internal fun shouldRefreshQQFile(result: Result<String?>): Boolean =
    if (result.isSuccess) result.getOrNull().isNullOrBlank()
    else (result.exceptionOrNull() as? QQVkeyBusinessException)?.businessCode == 104004

internal fun qqTrackFileMid(data: JSONObject, songMid: String): String? {
    fun id(item: JSONObject) = sequenceOf("mid", "songmid", "songMid", "song_mid")
        .map { item.optString(it).trim() }.firstOrNull { it.isNotBlank() && !it.equals("null", true) }
    fun read(item: JSONObject, single: Boolean): String? {
        val inner = item.optJSONObject("track_info") ?: item.optJSONObject("trackInfo") ?: item
        val ids = listOfNotNull(id(item), id(inner))
        if ((!single && ids.isEmpty()) || ids.any { it != songMid }) return null
        return qqMediaMid(inner) ?: qqMediaMid(item)
    }
    for (key in listOf("tracks", "track_list", "songlist")) {
        val tracks = data.optJSONArray(key) ?: continue
        for (index in 0 until tracks.length()) {
            val item = tracks.optJSONObject(index) ?: continue
            read(item, tracks.length() == 1)?.let { return it }
        }
    }
    return read(data, true)
}

internal fun qqStreamUrl(purl: String, hosts: List<String>): String? {
    val path = purl.trim()
    if (path.isEmpty() || path.equals("null", true)) return null
    fun https(value: String) = (if (value.startsWith("//")) "https:$value" else value)
        .toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
        ?.newBuilder()?.scheme("https")?.build()
    if (path.startsWith("//") || "://" in path.substringBefore('?')) return https(path)?.toString()
    val domains = hosts.mapNotNull { https(it.trim()) }
    val base = domains.firstOrNull { !it.host.startsWith("ws") } ?: domains.firstOrNull()
    val url = (base?.toString() ?: "https://isure.stream.qqmusic.qq.com/").trimEnd('/') + "/" + path.trimStart('/')
    return https(url)?.toString()
}

internal class QQVkeyBusinessException(
    val businessCode: Int,
) : IOException(qqVkeyBusinessReason(businessCode))

internal fun qqVkeyBusinessReason(code: Int): String = when (code) {
    104003 -> "当前 QQ音乐账号没有该音源的播放权限（104003）"
    104004 -> "QQ音乐 VKey 获取失败（104004）"
    104013 -> "QQ音乐当前播放设备受限（104013）"
    else -> "QQ音乐音源授权失败（$code）"
}

internal fun Set<Int>.qqVkeyFinalReason(): String? = when {
    104013 in this -> qqVkeyBusinessReason(104013)
    104003 in this -> qqVkeyBusinessReason(104003)
    104004 in this -> qqVkeyBusinessReason(104004)
    isNotEmpty() -> qqVkeyBusinessReason(first())
    else -> null
}

internal data class QQPlaybackCandidate(
    val prefix: String,
    val extension: String,
    val actualTier: AudioQualityTier,
    val bitrate: Int? = null,
) {
    /**
     * Current QQMusicApi semantics:
     * - with media_mid: prefix + media_mid + extension
     * - without media_mid: prefix + songMid + songMid + extension
     */
    fun servedBy(url: String): QQPlaybackCandidate {
        val name = url.substringBefore('?').substringAfterLast('/')
        return knownFiles.firstOrNull { name.startsWith(it.prefix, true) && name.endsWith(it.extension, true) } ?: this
    }

    fun fileName(songMid: String, mediaMid: String?): String {
        val media = mediaMid?.takeIf(String::isNotBlank)
        return if (media != null) {
            "$prefix$media$extension"
        } else {
            "$prefix$songMid$songMid$extension"
        }
    }
}

private val knownFiles by lazy {
    AudioQualityTier.entries.flatMap { it.qqPlaybackCandidates() }.distinctBy { it.prefix }
}

internal fun AudioQualityTier.qqPlaybackCandidates(): List<QQPlaybackCandidate> = when (this) {
    AudioQualityTier.Standard -> listOf(
        QQPlaybackCandidate("M500", ".mp3", AudioQualityTier.Standard, 128_000),
    )
    AudioQualityTier.High -> listOf(
        QQPlaybackCandidate("M800", ".mp3", AudioQualityTier.High, 320_000),
        QQPlaybackCandidate("M500", ".mp3", AudioQualityTier.Standard, 128_000),
    )
    AudioQualityTier.Lossless -> listOf(
        QQPlaybackCandidate("F000", ".flac", AudioQualityTier.Lossless),
        QQPlaybackCandidate("M800", ".mp3", AudioQualityTier.High, 320_000),
        QQPlaybackCandidate("M500", ".mp3", AudioQualityTier.Standard, 128_000),
    )
    AudioQualityTier.HiResolution -> listOf(
        QQPlaybackCandidate("RS01", ".flac", AudioQualityTier.HiResolution),
        QQPlaybackCandidate("F000", ".flac", AudioQualityTier.Lossless),
        QQPlaybackCandidate("M800", ".mp3", AudioQualityTier.High, 320_000),
        QQPlaybackCandidate("M500", ".mp3", AudioQualityTier.Standard, 128_000),
    )
    AudioQualityTier.Immersive -> listOf(
        QQPlaybackCandidate("Q001", ".flac", AudioQualityTier.Immersive),
        QQPlaybackCandidate("Q000", ".flac", AudioQualityTier.Immersive),
        QQPlaybackCandidate("F000", ".flac", AudioQualityTier.Lossless),
        QQPlaybackCandidate("M800", ".mp3", AudioQualityTier.High, 320_000),
        QQPlaybackCandidate("M500", ".mp3", AudioQualityTier.Standard, 128_000),
    )
    AudioQualityTier.Master -> listOf(
        QQPlaybackCandidate("AI00", ".flac", AudioQualityTier.Master),
        QQPlaybackCandidate("RS01", ".flac", AudioQualityTier.HiResolution),
        QQPlaybackCandidate("F000", ".flac", AudioQualityTier.Lossless),
        QQPlaybackCandidate("M800", ".mp3", AudioQualityTier.High, 320_000),
        QQPlaybackCandidate("M500", ".mp3", AudioQualityTier.Standard, 128_000),
    )
}

private fun AudioQualityTier.qqDisplayName(): String = when (this) {
    AudioQualityTier.Standard -> "标准"
    AudioQualityTier.High -> "高品质"
    AudioQualityTier.Lossless -> "无损"
    AudioQualityTier.HiResolution -> "Hi-Res"
    AudioQualityTier.Immersive -> "沉浸/臻品"
    AudioQualityTier.Master -> "母带"
}
