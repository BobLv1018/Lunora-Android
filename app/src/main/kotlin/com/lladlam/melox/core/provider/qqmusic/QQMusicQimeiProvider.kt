package com.lladlam.melox.core.provider.qqmusic

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import com.lladlam.melox.core.network.MeloXHttpClient
import java.io.IOException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 腾讯灯塔 QIMEI 真实设备标识获取（2026-12-06 依据开源实现 L-1124/QQMusicApi 的
 * `utils/qimei.py`、`utils/device.py` 移植）。
 *
 * ## 为什么必须「真取」
 * QQ 音乐 `LoginServer` 会拿 `comm.QIMEI36` 与自己设备指纹库比对。之前用 Build 指纹
 * 哈希伪造一个格式合规的 QIMEI36，格式对但内容对不上 ⇒ 直接被判非法客户端，
 * 换票恒定返回 104400。开源客户端能登录，靠的就是向官方 QIMEI 服务真取一次。
 *
 * ## 协议
 * `POST https://api.tencentmusic.com/tme/trpc/proxy`
 * - headers：`appid=qimei_qq_android`、`service=trpc.tme_datasvr.qimeiproxy.QimeiProxy`、
 *   `sign=md5(QIMEI_SIGN_KEY + timestamp)`
 * - body：`{app:0, os:1, qimeiParams:{key, params, time, nonce, sign, extra}}`
 *   - `key` = base64(RSA_PKCS1v15(16 位随机 hex))
 *   - `params` = base64(AES-CBC/PKCS7(key, JSON(设备指纹包)))
 *   - `sign` = md5(key, params, time*1000, nonce, SECRET, EXTRA)
 * 返回 `data` 里再套一层 JSON，含 `q16` / `q36`。
 *
 * 结果按 24 小时磁盘缓存（与上游一致），失败时调用方应回退到无 QIMEI 的旧路径。
 */
object QQMusicQimeiProvider {
    private const val PROXY_URL = "https://api.tencentmusic.com/tme/trpc/proxy"
    private const val PUBLIC_KEY_PEM =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDEIxgwoutfwoJxcGQeedgP7FG9qaIuS0qzfR8gWkrk" +
            "TZKM2iWHn2ajQpBRZjMSoSf6+KJGvar2ORhBfpDXyVtZCKpqLQ+FLkpncClKVIrBwv6PHyUvuCb0r" +
            "IarmgDnzkfQAqVufEtR64iazGDKatvJ9y6B9NMbHddGSAUmRTCrHQIDAQAB"
    private const val SECRET = com.lladlam.melox.BuildConfig.QIMEI_SECRET
    private const val APP_KEY = com.lladlam.melox.BuildConfig.QIMEI_APP_KEY
    private const val EXTRA = "{\"appKey\":\"$APP_KEY\"}"
    private const val CHANNEL_ID = "10003505"
    private const val PACKAGE_ID = "com.tencent.qqmusic"
    private const val QIMEI_SIGN_KEY = com.lladlam.melox.BuildConfig.QIMEI_QIMEI_SIGN_KEY
    private const val QIMEI_APP_VERSION = "20090008"
    private const val QIMEI_SDK_VERSION = "1.2.2"
    private const val DEVICE_TOKEN_KEY = com.lladlam.melox.BuildConfig.QIMEI_DEVICE_TOKEN_KEY
    private const val DEVICE_TOKEN_IV = com.lladlam.melox.BuildConfig.QIMEI_DEVICE_TOKEN_IV
    private const val HEX = "0123456789abcdef"
    private const val PREF_NAME = "melox_qqmusic_device"
    private const val KEY_Q16 = "qimei_q16"
    private const val KEY_Q36 = "qimei_q36"
    private const val KEY_SAVED_AT = "qimei_saved_at"
    private const val KEY_GUID = "open_udid"
    private const val KEY_GUID2 = "open_udid2"
    private const val KEY_ANDROID_ID = "android_id"
    private const val KEY_FINGERPRINT = "qimei_fingerprint"
    private const val TTL_SECONDS = 24 * 60 * 60L

    private val rsaKey by lazy {
        val body = PUBLIC_KEY_PEM.chunked(64).joinToString("\n")
        val pem = "-----BEGIN PUBLIC KEY-----\n$body\n-----END PUBLIC KEY-----\n"
        val der = android.util.Base64.decode(
            pem.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replace("\n", "")
                .trim(),
            android.util.Base64.DEFAULT,
        )
        KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
    }

    /** 每次进程内同一设备只取一次；失败也记住（避免反复打 QIMEI 接口触发风控）。 */
    private val attempts = ConcurrentHashMap<String, QQMusicQimei>()

    data class QQMusicQimei(val q16: String, val q36: String)

    /** 稳定的匿名 GUID（OpenUDID / OpenUDID2）：首启生成并落盘，之后不再变。 */
    fun openUdid(context: Context, slot2: Boolean = false): String {
        val prefs = prefs(context)
        val key = if (slot2) KEY_GUID2 else KEY_GUID
        prefs.getString(key, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val generated = randomHex(32)
        prefs.edit { putString(key, generated) }
        return generated
    }

    /**
     * 取 QIMEI36（优先读 24h 内的磁盘缓存）。失败返回 null —— 调用方继续用无 QIMEI
     * 的旧链路，不要因此阻断登录。
     */
    suspend fun qimei(context: Context): QQMusicQimei? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        attempts[app.packageName]?.let { return@withContext it }
        val prefs = prefs(app)
        val now = System.currentTimeMillis() / 1000
        val cachedAt = prefs.getLong(KEY_SAVED_AT, 0L)
        val q16 = prefs.getString(KEY_Q16, "").orEmpty()
        val q36 = prefs.getString(KEY_Q36, "").orEmpty()
        // ⚠ 缓存必须与**当前**设备指纹绑定：旧版本（0.9.10 及以前）用随机 aid 注册过
        //   QIMEI，残留的 q36 与现在的 aid/guid 对不上 ⇒ 服务器判「设备指纹不匹配」→ 20271。
        //   这里校验指纹，变了就重新注册。
        val fingerprint = deviceFingerprint(app)
        val cachedFingerprint = prefs.getString(KEY_FINGERPRINT, "").orEmpty()
        val cacheValid = q16.isNotBlank() && q36.isNotBlank() &&
            now - cachedAt < TTL_SECONDS && cachedFingerprint == fingerprint
        if (cacheValid) {
            return@withContext QQMusicQimei(q16, q36).also { attempts[app.packageName] = it }
        }
        runCatching { request(app) }
            .onSuccess { fresh ->
                prefs.edit {
                    putString(KEY_Q16, fresh.q16)
                    putString(KEY_Q36, fresh.q36)
                    putLong(KEY_SAVED_AT, now)
                    putString(KEY_FINGERPRINT, fingerprint)
                }
                attempts[app.packageName] = fresh
                return@withContext fresh
            }
            .onFailure { attempts[app.packageName] = QQMusicQimei("", "") }
        // 注册失败且旧缓存指纹不匹配 ⇒ 不复用旧值（那只会稳定触发 20271）。
        if (cacheValid) QQMusicQimei(q16, q36) else null
    }

    /** 设备指纹：aid + 两个 GUID 拼起来的稳定摘要，用于判断 QIMEI 缓存是否仍有效。 */
    private fun deviceFingerprint(context: Context): String =
        md5(stableAndroidId(context), openUdid(context), openUdid(context, slot2 = true))

    /** 清掉 QIMEI 缓存（切换设备身份 / 排查 20271 时用）。 */
    fun invalidate(context: Context) {
        attempts.remove(context.applicationContext.packageName)
        prefs(context).edit {
            remove(KEY_Q16); remove(KEY_Q36); remove(KEY_SAVED_AT); remove(KEY_FINGERPRINT)
        }
    }

    private fun request(context: Context): QQMusicQimei {
        val payload = devicePayload(context)
        val cryptKey = randomHex(16)
        val nonce = randomHex(16)
        val ts = System.currentTimeMillis() / 1000
        val keyB64 = android.util.Base64.encodeToString(rsaEncrypt(cryptKey), android.util.Base64.NO_WRAP)
        val paramsB64 = android.util.Base64.encodeToString(
            aesEncrypt(cryptKey, payload.toString().toByteArray(Charsets.UTF_8)),
            android.util.Base64.NO_WRAP,
        )
        val sign = md5(keyB64, paramsB64, (ts * 1000).toString(), nonce, SECRET, EXTRA)
        val body = JSONObject()
            .put("app", 0)
            .put("os", 1)
            .put(
                "qimeiParams",
                JSONObject()
                    .put("key", keyB64)
                    .put("params", paramsB64)
                    .put("time", ts.toString())
                    .put("nonce", nonce)
                    .put("sign", sign)
                    .put("extra", EXTRA),
            )
        val http = MeloXHttpClient.shared.newCall(
            Request.Builder()
                .url(PROXY_URL)
                .header("Host", "api.tencentmusic.com")
                .header("method", "GetQimei")
                .header("service", "trpc.tme_datasvr.qimeiproxy.QimeiProxy")
                .header("appid", "qimei_qq_android")
                .header("sign", md5(QIMEI_SIGN_KEY, ts.toString()))
                .header("user-agent", "QQMusic")
                .header("timestamp", ts.toString())
                .header("Content-Type", "application/json")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build(),
        ).execute()
        http.use { response ->
            if (!response.isSuccessful) throw IOException("QIMEI HTTP ${response.code}")
            val text = response.body.string()
            val outer = JSONObject(text)
            // 服务端是「JSON 里再套一层 JSON 字符串」。
            val inner = runCatching { JSONObject(outer.optString("data")) }.getOrNull()
            val data = inner?.optJSONObject("data") ?: inner ?: JSONObject()
            val q36 = data.optString("q36").takeIf { it.isNotBlank() }
                ?: data.optString("qimei36").takeIf { it.isNotBlank() }
                ?: throw IOException("QIMEI 响应缺少 q36")
            val q16 = data.optString("q16").takeIf { it.isNotBlank() }
                ?: data.optString("qimei").takeIf { it.isNotBlank() }
                ?: ""
            return QQMusicQimei(q16, q36)
        }
    }

    private fun devicePayload(context: Context): JSONObject {
        val androidId = androidId(context)
        val reserved = JSONObject()
            .put("harmony", if (Build.VERSION.RELEASE.contains("HarmonyOS", true)) "1" else "0")
            .put("clone", "0")
            .put("containe", "")
            .put("oz", deviceToken(androidId))
            .put("oo", deviceToken(Build.MODEL.orEmpty()))
            .put("kelong", "0")
            .put("ip", privateIp(androidId))
            .put("uptimes", uptimeString())
            .put("multiUser", "0")
            .put("bod", Build.BOARD.orEmpty())
            .put("brd", Build.BRAND.orEmpty())
            .put("dv", Build.DEVICE.orEmpty())
            .put("firstLevel", Build.VERSION.SDK_INT.toString())
            .put("manufact", Build.MANUFACTURER.orEmpty().ifBlank { Build.BRAND.orEmpty() })
            .put("name", Build.PRODUCT.orEmpty())
            .put("host", Build.HOST.orEmpty())
            .put("kernel", System.getProperty("os.version").orEmpty())
            .put("pre", "0")
            .put("av", QIMEI_APP_VERSION)
            .put("ch", "")
        return JSONObject()
            .put("androidId", androidId)
            .put("platformId", 1)
            .put("appKey", APP_KEY)
            .put("appVersion", QIMEI_APP_VERSION)
            .put("beaconIdSrc", beaconId())
            .put("brand", Build.BRAND.orEmpty())
            .put("channelId", CHANNEL_ID)
            .put("cid", "")
            .put("imei", "")
            .put("imsi", "")
            .put("mac", "")
            .put("model", Build.MODEL.orEmpty())
            .put("networkType", "wifi")
            .put("oaid", "")
            .put("osVersion", "Android ${Build.VERSION.RELEASE},level ${Build.VERSION.SDK_INT}")
            .put("qimei", "")
            .put("qimei36", "")
            .put("sdkVersion", QIMEI_SDK_VERSION)
            .put("targetSdkVersion", "30")
            .put("audit", "")
            .put("userId", "{}")
            .put("packageId", PACKAGE_ID)
            .put("deviceType", "Phone")
            .put("sdkName", "")
            .put("reserved", reserved.toString())
    }

    /**
     * 「本机启动时间」近似值：上游用当前时间 - 随机 0~4 小时。
     * 这里同样按天稳定生成，避免同一设备每次上报明显不同的 uptime。
     */
    private fun uptimeString(): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
        val offsetSeconds = (Math.abs(androidIdHash()) % 14_400L)
        return fmt.format(java.util.Date(System.currentTimeMillis() - offsetSeconds * 1000L))
    }

    private fun androidIdHash(): Long = md5("aid").take(15).toLong(16)

    private fun privateIp(androidId: String): String {
        val digest = md5(androidId).chunked(2).map { it.toInt(16) }
        return "192.168.${
            (digest.getOrElse(0) { 1 })
        }.${(digest.getOrElse(1) { 1 }) % 253 + 2}"
    }

    private fun beaconId(): String {
        val month = java.text.SimpleDateFormat("yyyy-MM-01", java.util.Locale.US).format(java.util.Date())
        val rand1 = Random.nextInt(100_000, 1_000_000)
        val rand2 = Random.nextLong(100_000_000L, 1_000_000_000L)
        val stampKeys = setOf(1, 2, 13, 14, 17, 18, 21, 22, 25, 26, 29, 30, 33, 34, 37, 38)
        return buildString {
            for (i in 1..40) {
                val value = when {
                    i in stampKeys -> "$month$rand1.$rand2"
                    i == 3 -> "0000000000000000"
                    i == 4 -> (1..16).map { HEX.drop(1).random() }.joinToString("")
                    else -> Random.nextInt(0, 10_000).toString()
                }
                append("k$i:$value;")
            }
        }
    }

    /** 上游 `calc_device_oz` / `calc_device_oo`：AES-CBC(固定 key/IV) 后 base64。 */
    private fun deviceToken(raw: String): String {
        val encrypted = aesEncrypt(
            DEVICE_TOKEN_KEY,
            raw.toByteArray(Charsets.UTF_8),
            DEVICE_TOKEN_IV.toByteArray(Charsets.UTF_8),
        ) 
        return android.util.Base64.encodeToString(encrypted, android.util.Base64.NO_WRAP)
    }

    private fun aesEncrypt(key: String, content: ByteArray, iv: ByteArray? = null): ByteArray {
        val keyBytes = key.toByteArray(Charsets.UTF_8)
        val ivBytes = iv ?: keyBytes
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
        return cipher.doFinal(content)
    }

    private fun rsaEncrypt(content: String): ByteArray {
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, rsaKey)
        return cipher.doFinal(content.toByteArray(Charsets.UTF_8))
    }

    private fun md5(vararg parts: String): String {
        val digest = MessageDigest.getInstance("MD5")
        parts.forEach { digest.update(it.toByteArray(Charsets.UTF_8)) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun randomHex(length: Int): String =
        (1..length).map { HEX.random() }.joinToString("")

    /**
     * 稳定 Android ID（comm 与 QIMEI 注册包**共用同一个值**）。
     *
     * ⚠ 2026-12-06（20271 修复）：之前 QIMEI 注册用「取不到就 randomHex」、
     *   comm 用「取不到就空串」，两者不一致 ⇒ 服务器判「设备指纹不匹配」→ 20271。
     *   现在统一走这里：真 Android ID 优先；取不到则生成一次并**落盘持久化**，
     *   保证同一台设备每次都是同一个值。
     */
    fun stableAndroidId(context: Context): String {
        val app = context.applicationContext
        val real = runCatching {
            android.provider.Settings.Secure.getString(app.contentResolver, android.provider.Settings.Secure.ANDROID_ID)
        }.getOrNull()?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }
        if (real != null) return real
        val prefs = prefs(app)
        prefs.getString(KEY_ANDROID_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val generated = randomHex(16)
        prefs.edit { putString(KEY_ANDROID_ID, generated) }
        return generated
    }

    private fun androidId(context: Context): String = stableAndroidId(context)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
}
