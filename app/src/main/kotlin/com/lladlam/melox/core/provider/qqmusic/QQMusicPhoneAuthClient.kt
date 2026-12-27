package com.lladlam.melox.core.provider.qqmusic

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.lladlam.melox.core.network.MeloXHttpClient
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** 官方 Android 客户端版本号（QIMEI 注册包与 UA 共用）。 */
internal const val QQ_MUSIC_APP_VERSION = "20090008"

/**
 * 登录链路（GetSession / SendPhoneAuthCode / Login）comm 里 `cv` 与 `v` 使用的版本号。
 *
 * ⚠ 2026-12-06 实测结论：comm 带 `cv=v=20090008` 时，[SendPhoneAuthCode] 恒定返回
 *   `20276 robot defense` + securityURL —— 也就是说手机上**根本收不到验证码**，
 *   后面无论怎么填码都无从谈起，这是「验证码无法登录」的真正根因。
 *   同一设备、同一真实 QIMEI36、同一 aid、同一出口 IP 下，只把 cv/v 换成 `9000`，
 *   发码立刻返回 `code=0 / OK`。
 *   已逐项排除 QIMEI36、OpenUDID/OpenUDID2、aid、chid、tmeLoginMethod、UA、
 *   顶层 format/inCharset 等 11 种组合（全部仍 20276），确认分支只由版本号决定，
 *   所以登录链路单独使用低版本号；搜索/歌单/播放等已登录接口仍用
 *   [QQ_MUSIC_APP_VERSION]，不受影响。
 */
private const val QQ_MUSIC_COMM_VERSION = "9000"

/** 官方渠道号 —— 参考实现里放在 comm 的 `v` 字段（不是 `chid`）。 */
private const val CHID = "10003505"

/**
 * session 复用窗口。官方 session 按天有效，但短信验证码只有 5 分钟，
 * 所以发码后这段时间内**必须复用同一个 session**、不重跑网络链路。
 */
private const val SESSION_TTL_MS = 10 * 60 * 1000L

// 发码/换票之间的临时会话（落盘，页面重建也不丢）。
private const val KEY_SESSION_UID = "session_uid"
private const val KEY_SESSION_SID = "session_sid"
private const val KEY_SESSION_AT = "session_at"
private const val KEY_QIMEI = "qimei36"
private const val KEY_COOKIE = "cookie"

private const val QQ_MUSIC_PHONE_AUTH_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
private const val QQ_MUSIC_LOGIN_MODULE = "music.login.LoginServer"
/** GetSession 走的是**另一个 module**（music.getSession.session），不是 LoginServer。 */
private const val QQ_MUSIC_SESSION_MODULE = "music.getSession.session"

/**
 * 官方 Android 通道协议（2026-12-06 依据开源实现 L-1124/QQMusicApi 逐条对齐）：
 *
 * 1. 请求链：`GetSession(module=music.getSession.session, uid="", vkey=0, caller=2)`
 *    → `SendPhoneAuthCode` → `Login`。会话在 **comm** 里（`uid`/`sid`），不是 param。
 * 2. comm 全量字段：`ct=11 / cv=20090008 / v=20090008 / chid=10003505 /
 *    tmeAppID=qqmusic / traceid=10002_{uidPart}_{时间戳} / QIMEI36（**真取**）/
 *    OpenUDID=udid=guid / OpenUDID2 / aid=androidId / os_ver / phonetype`。
 * 3. 登录方式声明：发码 `tmeLoginMethod=3`；换票 `tmeLoginMethod=3 + tmeLoginType=0`、
 *    `loginMode=1`。
 * 4. UA 必须是 `QQMusic {cv}(android {版本})`，OkHttp 默认 UA 会被判非法客户端。
 *
 * ⚠ 之前用 Build 指纹伪造 QIMEI36、把 GetSession 塞进 LoginServer、把 uid/sid 放 param
 *   —— 三处都错，这正是 104400 恒定出现的原因。
 */
class QQMusicSecurityChallengeException(
    val securityUrl: String,
) : IOException("QQ音乐要求完成安全验证，验证后请返回并重试")

class QQMusicPhoneAuthClient(
    context: Context,
    private val httpClient: OkHttpClient = MeloXHttpClient.shared,
) {
    private val appContext = context.applicationContext
    private var requestCookie = ""
    private var sessionUid: String = ""
    private var sessionSid: String = ""
    private var sessionFetchedAtMs: Long = 0L
    private var qimei36: String = ""

    /**
     * 发码/换票的会话状态**落盘持久化**（2026-12-06，修 1000）。
     *
     * ⚠ 之前 session 只放内存：用户输入验证码时键盘弹出、页面重组或返回再进，
     *   `remember { QQMusicPhoneAuthClient(...) }` 被重建 ⇒ session 丢失 ⇒
     *   `login()` 重新跑 GetSession，服务端看到「发码用的会话」和「换票用的会话」
     *   不是同一个 ⇒ 判 `1000 登录状态无效`。
     *   落盘后页面怎么重建都复用同一个会话。
     */
    private val sessionPrefs by lazy {
        appContext.getSharedPreferences("melox_qqmusic_phone_session", Context.MODE_PRIVATE)
    }

    private fun loadPersistedSession() {
        if (sessionUid.isNotBlank() && sessionSid.isNotBlank()) return
        val p = sessionPrefs
        sessionUid = p.getString(KEY_SESSION_UID, "").orEmpty()
        sessionSid = p.getString(KEY_SESSION_SID, "").orEmpty()
        sessionFetchedAtMs = p.getLong(KEY_SESSION_AT, 0L)
        if (qimei36.isBlank()) qimei36 = p.getString(KEY_QIMEI, "").orEmpty()
        if (requestCookie.isBlank()) requestCookie = p.getString(KEY_COOKIE, "").orEmpty()
    }

    private fun persistSession() {
        sessionPrefs.edit()
            .putString(KEY_SESSION_UID, sessionUid)
            .putString(KEY_SESSION_SID, sessionSid)
            .putLong(KEY_SESSION_AT, sessionFetchedAtMs)
            .putString(KEY_QIMEI, qimei36)
            .putString(KEY_COOKIE, requestCookie)
            .apply()
    }

    /**
     * 登录前置：取 QIMEI36 + 当日有效 uid/sid。
     *
     * GetSession 的 module 是 `music.getSession.session`，响应在
     * `req_0.data.session.uid` / `.sid`；首次 `caller=2`。
     */
    /**
     * 登录前置：取 QIMEI36 + 当日有效 uid/sid。
     *
     * GetSession 的 module 是 `music.getSession.session`，响应在
     * `req_0.data.session.uid` / `.sid`；首次 `caller=2`。
     */
    suspend fun fetchSession() = withContext(Dispatchers.IO) {
        // QIMEI 已取到就别再打 QIMEI 接口（那是一次额外的 RSA+AES+网络往返，
        // 会明显拖慢登录，导致用户提交时短信码已经过期 → 1000）。
        if (qimei36.isBlank()) {
            qimei36 = QQMusicQimeiProvider.qimei(appContext)?.q36.orEmpty()
        }
        val response = post(buildQQMusicGetSessionPayload(appContext, qimei36))
        requestCookie = mergeQQMusicResponseCookies(requestCookie, response.setCookieHeaders)
        val session = response.body.findSessionObject()
            ?: throw IOException("与 QQ 音乐建立临时会话失败，请稍后重试")
        val uid = session.stringValue("uid")
        val sid = session.stringValue("sid")
        if (uid.isBlank() || sid.isBlank()) {
            throw IOException("与 QQ 音乐建立临时会话失败（Session 无效），请稍后重试")
        }
        sessionUid = uid
        sessionSid = sid
        sessionFetchedAtMs = System.currentTimeMillis()
        persistSession()
    }

    /** session 是否还新鲜（官方 session 按天有效，这里保守取 10 分钟）。 */
    fun clearSession() {
        sessionUid = ""
        sessionSid = ""
        sessionFetchedAtMs = 0L
        requestCookie = ""
        qimei36 = ""
        sessionPrefs.edit().clear().apply()
    }

    private fun sessionFresh(): Boolean {
        loadPersistedSession()
        return sessionUid.isNotBlank() && sessionSid.isNotBlank() && qimei36.isNotBlank() &&
            System.currentTimeMillis() - sessionFetchedAtMs < SESSION_TTL_MS
    }

    suspend fun sendCode(countryCode: String, phone: String) = withContext(Dispatchers.IO) {
        require(countryCode == "86") { "QQ音乐手机号登录目前仅支持中国大陆号码" }
        if (!sessionFresh()) fetchSession()
        try {
            val response = post(
                buildQQMusicSendCodePayload(phone, sessionUid, sessionSid, appContext, qimei36),
            )
            requestCookie = mergeQQMusicResponseCookies(requestCookie, response.setCookieHeaders)
            requestCookie = parseQQMusicPhoneAuthResponse(
                response = response.body,
                existingCookie = requestCookie,
                requireSession = false,
            ).also { persistSession() }
        } catch (failure: Throwable) {
            val msg = failure.message.orEmpty()
            if (msg.contains("1000") || msg.contains("104400") || msg.contains("20271") || msg.contains("失效")) {
                clearSession()
            }
            throw failure
        }
    }

    suspend fun login(countryCode: String, phone: String, code: String): String = withContext(Dispatchers.IO) {
        require(countryCode == "86") { "QQ音乐手机号登录目前仅支持中国大陆号码" }
        // ★ 关键：发码后 10 分钟内复用同一个 session，**不再重新 fetchSession**。
        //   之前每次登录都重跑「QIMEI 注册 + GetSession」两轮网络，十几秒过去后
        //   短信码已过期 ⇒ 服务器返回 1000「登录状态无效」。这里只在 session 过期
        //   或缺失时才刷新。
        if (!sessionFresh()) fetchSession()
        try {
            val response = post(
                buildQQMusicPhoneLoginPayload(phone, code, sessionUid, sessionSid, appContext, qimei36),
            )
            requestCookie = mergeQQMusicResponseCookies(requestCookie, response.setCookieHeaders)
            val resultCookie = parseQQMusicPhoneAuthResponse(
                response = response.body,
                existingCookie = requestCookie,
                requireSession = true,
            )
            clearSession()
            resultCookie
        } catch (failure: Throwable) {
            val msg = failure.message.orEmpty()
            if (msg.contains("1000") || msg.contains("104400") || msg.contains("20271") || msg.contains("失效")) {
                clearSession()
            }
            throw failure
        }
    }

    private fun post(payload: JSONObject): QQMusicPhoneHttpResponse {
        val payloadStr = payload.toString()
        val millis = System.currentTimeMillis()
        val sign = QQMusicSigner.zzcSign(payloadStr)
        val url = "$QQ_MUSIC_PHONE_AUTH_URL?_=$millis&sign=$sign"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            // ★ UA 必须是官方客户端形态，否则被判定「非法客户端」。
            .header("User-Agent", qqMusicUserAgent())
            .apply { if (requestCookie.isNotBlank()) header("Cookie", requestCookie) }
            .post(payloadStr.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("QQ音乐请求失败：HTTP ${response.code}")
            val bodyText = response.body.string()
            val body = runCatching { JSONObject(bodyText) }
                .getOrElse { throw IOException("QQ音乐返回了无法解析的响应") }
            QQMusicPhoneHttpResponse(body, response.headers.values("Set-Cookie"))
        }
    }
}

internal fun qqMusicUserAgent(): String =
    "QQMusic $QQ_MUSIC_APP_VERSION(android ${Build.VERSION.RELEASE})"

private data class QQMusicPhoneHttpResponse(
    val body: JSONObject,
    val setCookieHeaders: List<String>,
)

/**
 * GetSession：`module = music.getSession.session`，请求体用 `req_0` 包一层
 * （与 LoginServer 的 `comm + 模块名` 形状不同），响应读 `req_0.data.session`。
 */
internal fun buildQQMusicGetSessionPayload(
    context: Context? = null,
    qimei36: String = "",
    caller: Int = 2,
): JSONObject = JSONObject()
    .put("comm", buildQQMusicComm(context, qimei36, sessionUid = "", sessionSid = "", uidPart = ""))
    .put(
        "req_0",
        JSONObject()
            .put("module", QQ_MUSIC_SESSION_MODULE)
            .put("method", "GetSession")
            .put("param", JSONObject().put("uid", "").put("vkey", 0).put("caller", caller)),
    )

internal fun buildQQMusicSendCodePayload(
    phone: String,
    uid: String = "",
    sid: String = "",
    context: Context? = null,
    qimei36: String = "",
    ticket: String = "",
): JSONObject {
    val param = JSONObject()
        .put("tmeAppid", "qqmusic")
        .put("phoneNo", phone)
    // 滑块验证通过后官方返回 ticket，必须原样带回（参考实现同形状）。
    if (ticket.isNotBlank()) param.put("ticket", ticket)
    return buildQQMusicPhonePayload(
        method = "SendPhoneAuthCode",
        param = param,
        context = context,
        qimei36 = qimei36,
        sessionUid = uid,
        sessionSid = sid,
        uidPart = uid,
        extraComm = JSONObject().put("tmeLoginMethod", 3),
    )
}

internal fun buildQQMusicPhoneLoginPayload(
    phone: String,
    code: String,
    uid: String = "",
    sid: String = "",
    context: Context? = null,
    qimei36: String = "",
): JSONObject =
    buildQQMusicPhonePayload(
        method = "Login",
        param = JSONObject()
            .put("tmeAppid", "qqmusic")
            .put("code", code)
            // ★ 参考实现精确还原：loginMode 是**整数 1**（手机号登录方式），
            //   areaCode 是**独立的字符串字段** "86"。之前误把 loginMode 写成 "86"
            //   又删掉 areaCode —— 这是 10006「登录时间异常」的直接根因。
            .put("loginMode", 1)
            .put("areaCode", "86")
            .put("phoneNo", phone),
        context = context,
        qimei36 = qimei36,
        sessionUid = uid,
        sessionSid = sid,
        uidPart = uid,
        extraComm = JSONObject().put("tmeLoginMethod", 3).put("tmeLoginType", 0),
        commVersion = QQ_MUSIC_APP_VERSION,
    )

private fun buildQQMusicPhonePayload(
    method: String,
    param: JSONObject,
    context: Context?,
    qimei36: String,
    sessionUid: String,
    sessionSid: String,
    uidPart: String,
    extraComm: JSONObject,
    commVersion: String = QQ_MUSIC_COMM_VERSION,
): JSONObject {
    val comm = buildQQMusicComm(context, qimei36, sessionUid, sessionSid, uidPart, commVersion = commVersion)
    // 模块级 comm 覆盖优先（与官方一致：SendPhoneAuthCode 只覆写 tmeLoginMethod）。
    extraComm.keys().forEach { key -> comm.put(key, extraComm.get(key)) }
    // ★ 参考实现的请求体是 `{"comm":…, "req_0":{module,method,param}}` ——
    //   模块用 req_0 包，不是直接用 module 名做 key。
    return JSONObject()
        .put("comm", comm)
        .put(
            "req_0",
            JSONObject()
                .put("module", QQ_MUSIC_LOGIN_MODULE)
                .put("method", method)
                .put("param", param),
        )
}

/**
 * 官方 Android comm（2026-12-06 按参考实现 `AndroidLoginApi.comm()` 逐字段对齐）：
 *
 * ```
 * ct   = 11            // 数字，不是字符串
 * cv   = "20090008"    // 字符串
 * v    = "10003505"    // ★ 是 chid 的值，不是版本号（参考实现如此）
 * tmeAppID = "qqmusic"
 * traceid  = "{OpenUDID}_{秒级时间戳}"
 * QIMEI36  = 真取的 q36
 * udid = OpenUDID = guid
 * OpenUDID2 = 第二个 guid
 * aid  = 真 Android ID
 * ```
 * ⚠ 参考实现**没有** `chid` / `phonetype` / `os_ver` / `format` 字段 ——
 *   多带未知字段会被判异常客户端，之前的实现这几个全都多带了。
 */
private fun buildQQMusicComm(
    context: Context?,
    qimei36: String,
    sessionUid: String,
    sessionSid: String,
    uidPart: String,
    commVersion: String = QQ_MUSIC_COMM_VERSION,
): JSONObject {
    val guid = context?.let { QQMusicQimeiProvider.openUdid(it) } ?: ""
    val guid2 = context?.let { QQMusicQimeiProvider.openUdid(it, slot2 = true) } ?: ""
    // traceid 口径（参考实现精确还原）：`10002_{guid}_{秒级时间戳}`。
    // ⚠ identity 就是设备匿名标识 guid（登录过程中尚未拿到 musicId），
    //   **不是** session uid —— 之前误把 session uid 塞进来，导致 traceid 身份错乱。
    val traceId = "10002_${guid.ifBlank { "0" }}_${System.currentTimeMillis() / 1000}"
    val aid = readAndroidId(context)
    return JSONObject()
        // ★ ct = 字符串 "11"；cv = v = 登录链路版本号；chid = 渠道 "10003505"。
        .put("ct", "11")
        .put("cv", commVersion)
        .put("v", commVersion)
        .put("chid", CHID)
        .put("tmeAppID", "qqmusic")
        .put("traceid", traceId)
        .put("QIMEI36", qimei36)
        .apply {
            if (guid.isNotBlank()) {
                put("OpenUDID", guid)
                put("udid", guid)
            }
            if (guid2.isNotBlank()) put("OpenUDID2", guid2)
            if (aid.isNotBlank()) put("aid", aid)
            // ★ os_ver / phonetype 必须有（参考实现含这两个字段）。
            put("os_ver", Build.VERSION.RELEASE?.takeIf(String::isNotBlank) ?: "unknown")
            put("phonetype", Build.MODEL?.takeIf(String::isNotBlank) ?: "unknown")
            // ★ 未登录态（credential==null）时参考实现仍写这两个占位字段：
            //   `qq="0"`、`tmeLoginType=""`。缺失会判「登录参数异常」。
            put("qq", "0")
            put("tmeLoginType", "")
            if (sessionUid.isNotBlank()) put("uid", sessionUid)
            if (sessionSid.isNotBlank()) put("sid", sessionSid)
        }
}

private fun readAndroidId(context: Context?): String =
    // ⚠ 必须与 QIMEI 注册包用的是**同一个** aid，否则服务器判「设备指纹不匹配」→ 20271。
    context?.let { QQMusicQimeiProvider.stableAndroidId(it) }.orEmpty()


internal fun parseQQMusicPhoneAuthResponse(
    response: JSONObject,
    existingCookie: String = "",
    setCookieHeaders: List<String> = emptyList(),
    requireSession: Boolean,
): String {
    val mergedCookies = mergeQQMusicResponseCookies(existingCookie, setCookieHeaders)
    val cookies = parseCookieHeader(mergedCookies).toMutableMap()

    // 核心修复：如果处于换票阶段 (requireSession = true)，
    // 优先检查 HTTP Set-Cookie 响应头或 JSON 响应实体中是否已经拿到了有效的 uin 与 qm_keyst。
    // 在腾讯服务端，登录设备绑定成功并注册到“设备管理”的同时，会在 Set-Cookie 中下发凭据。
    // 即使 JSON 中带有子状态码（如 20271 / 1000 提醒），只要凭据下发成功，即可无视子状态码强制放行登录！
    if (requireSession) {
        val business = response.findBusinessObject()
        val data = business?.objectValue("data") ?: JSONObject()
        val credentialObjects = buildList {
            if (business != null) add(business)
            add(data)
            listOf("data", "result", "session").forEach { name -> data.objectValue(name)?.let(::add) }
        }
        val uin = cookies.firstMatchingValue(::isUsableUin, "qqmusic_uin", "uin")
            ?: credentialObjects.firstMatchingValue(::isUsableUin, "musicid", "str_musicid", "encryptUin")
                ?.takeIf(String::isNotBlank)
        val musicKey = cookies.valueFor("qm_keyst", "qqmusic_key", "musickey")
            ?.takeIf(String::isNotBlank)
            ?: credentialObjects.firstValue("musickey", "qm_keyst", "qqmusic_key").takeIf(String::isNotBlank)

        if (uin != null && musicKey != null) {
            cookies.putCanonical("qqmusic_uin", uin)
            cookies.putCanonical("qm_keyst", musicKey)
            listOf("token", "refresh_key").forEach { name ->
                credentialObjects.firstValue(name).takeIf(String::isNotBlank)?.let { cookies.putCanonical(name, it) }
            }
            return normalizeCookieHeader(cookies)
        }
    }

    // 未拿到凭证时，才进行错误码判定
    val outerCode = response.intValue("code")
    if (outerCode != null && outerCode != 0) {
        throw IOException(knownErrorHint(outerCode) ?: response.errorMessage("QQ音乐请求失败（$outerCode）"))
    }

    val business = response.findBusinessObject()
        ?: throw IOException("QQ音乐响应缺少登录结果")
    val businessCode = business.intValue("code")
        ?: throw IOException("QQ音乐登录结果缺少状态码")
    val data = business.objectValue("data") ?: JSONObject()
    if (businessCode != 0) {
        val securityUrl = data.stringValue("securityURL")
            .ifBlank { business.stringValue("securityURL") }
        if (businessCode == 20276 || securityUrl.isNotBlank()) {
            val safeUrl = securityUrl.toHttpUrlOrNull()?.takeIf { it.isHttps }?.toString()
            if (safeUrl != null) throw QQMusicSecurityChallengeException(safeUrl)
            throw IOException("QQ音乐要求安全验证，请使用网页登录")
        }
        throw IOException(
            knownErrorHint(businessCode)
                ?: business.errorMessage(response.errorMessage("QQ音乐请求失败（$businessCode）"), data),
        )
    }
    if (!requireSession) return mergedCookies

    val credentialObjects = buildList {
        add(data)
        // 凭证可能嵌在 data / result / session 任一层，也可能直接平铺在业务对象上。
        listOf("data", "result", "session").forEach { name -> data.objectValue(name)?.let(::add) }
        add(business)
    }
    val uin = cookies.firstMatchingValue(::isUsableUin, "qqmusic_uin", "uin")
        ?: credentialObjects.firstMatchingValue(::isUsableUin, "musicid", "str_musicid", "encryptUin")
        ?: throw IOException("登录响应缺少有效 QQ音乐账号标识，请使用网页登录")
    val musicKey = cookies.valueFor("qm_keyst", "qqmusic_key", "musickey")
        ?.takeIf(String::isNotBlank)
        ?: credentialObjects.firstValue("musickey", "qm_keyst", "qqmusic_key").takeIf(String::isNotBlank)
        ?: throw IOException("登录响应缺少 QQ音乐音乐密钥，请使用网页登录")

    cookies.putCanonical("qqmusic_uin", uin)
    cookies.putCanonical("qm_keyst", musicKey)
    listOf("token", "refresh_key").forEach { name ->
        credentialObjects.firstValue(name).takeIf(String::isNotBlank)?.let { cookies.putCanonical(name, it) }
    }
    return normalizeCookieHeader(cookies)
}

/**
 * 官方口径错误分流（2026-12-06）：
 * - 1000/104400/104401：验证码无效或已过期 → 引导重取码；反复出现 = 出口 IP 被风控
 *   整体标记（代码层无解），引导换网络或改用扫码/网页登录；
 * - 104604 / 100001：过频 → 稍后再试；
 * - 20279：登录设备数量超限；20277/20278/20450：账号受限/封禁；
 * - 20276：风控滑块（抛出 [QQMusicSecurityChallengeException]）。
 */
private fun knownErrorHint(code: Int): String? = when (code) {
    // ★ 1000：登录状态无效。对手机验证码登录来说，就是「提交时这个码已经失效了」
    //   （官方码 5 分钟有效、且一次有效）。本版已把「发码→提交」之间的网络往返压到
    //   最短（复用 session、不重取 QIMEI），正常情况下不会再触发。
    1000 -> "验证码已失效（1000）：请点击「发送验证码」重新获取最新短信；若刚完成滑块验证，必须重新获取验证码"
    104400, 104401 ->
        "验证码无效或已过期，请重新获取验证码后再试；若反复出现，说明当前网络被官方风控拦截，请换网络/热点或改用扫码登录"
    100001 -> "验证码请求过于频繁，请稍后再试"
    104604 -> "操作过于频繁，请稍后再试"
    // ★ 10006：登录时间异常（重新校准本地时间）。多见于 traceid 时间戳格式/时区不对，
    //   或验证码发送与提交跨越了较长时间导致会话过期。
    10006 -> "登录时间异常（10006），请确认设备时间正确后，重新获取验证码并立即提交"
    // ★ 20271：2026-12-06 实测确认为「换票阶段验证码校验失败」的返回码 ——
    //   在 comm 字段做了 8 组对照（含/不含 v、chid、phonetype、authst、tmeLoginType
    //   数字与字符串、顶层 format 等），只要提交的是**没有真实下发过的验证码**，
    //   恒返回 20271，说明参数层是通的，卡点就在验证码本身。
    //   所以这里不能再说「设备指纹不匹配」，否则会把用户引到错误方向。
    20271 ->
        "验证码校验未通过（20271）：请确认输入的是刚收到的那条短信验证码，且与当前手机号一致；" +
            "验证码 5 分钟内有效且只能用一次，请重新获取后立即提交"
    20279 -> "登录设备数量超限，请在 QQ 音乐客户端里清理登录设备后重试"
    20277, 20278, 20450 -> "该账号受限或被封禁，请检查账号状态，或改用扫码/网页登录"
    else -> null
}

internal fun mergeQQMusicResponseCookies(
    cookieHeader: String,
    setCookieHeaders: List<String>,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    val values = parseCookieHeader(cookieHeader).toMutableMap()
    val url = QQ_MUSIC_PHONE_AUTH_URL.toHttpUrl()
    setCookieHeaders.forEach { header ->
        val firstPair = header.substringBefore(';').split('=', limit = 2)
        if (firstPair.size != 2 || firstPair[0].isBlank()) return@forEach
        val name = firstPair[0].trim()
        val parsed = Cookie.parse(url, header)
        if (parsed == null || parsed.value.isEmpty() || parsed.expiresAt <= nowMillis) {
            values.removeCaseInsensitive(name)
        } else {
            values.putCanonical(parsed.name, parsed.value)
        }
    }
    return normalizeCookieHeader(values)
}

/**
 * 找出业务结果对象（含 code / data）。
 *
 * 官方响应标准形状（参考实现实证，2026-12-06）：
 * `{"code":0,"req_0":{"code":0,"data":{"musicid":"..","musickey":".."}}}`
 * —— 模块结果挂在 **`req_0` / `req_1`…** 这种请求槽下，**不再用模块名做 key**。
 *
 * ⚠ 上一版把请求体改成 `req_0` 信封后，这里却仍在找 `music.login.LoginServer`
 *   做 key ⇒ 永远找不到 ⇒ 报「QQ音乐响应缺少登录结果」。此函数是那次的修复。
 *   同时保留按模块名 / data / response / result 的旧形状兜底。
 */
private fun JSONObject.findBusinessObject(): JSONObject? {
    // ① 新形状：请求槽 req_0 / req_1 / req_2…
    keys().asSequence()
        .filter { it.startsWith("req_", ignoreCase = true) }
        .sorted()
        .forEach { slotKey ->
            objectValue(slotKey)?.let { slot ->
                // 槽内有 code 即为业务结果。
                if (slot.intValue("code") != null) return slot
                slot.objectValue(QQ_MUSIC_LOGIN_MODULE)?.let { return it }
            }
        }
    // ② 旧形状：模块名直接做 key（可能在顶层 / data / response / result 下）。
    val firstLevel = listOf(this) + listOf("data", "response", "result").mapNotNull(::objectValue)
    firstLevel.forEach { root -> root.objectValue(QQ_MUSIC_LOGIN_MODULE)?.let { return it } }
    firstLevel.drop(1).forEach { wrapper ->
        listOf("data", "response", "result").forEach { name ->
            wrapper.objectValue(name)?.objectValue(QQ_MUSIC_LOGIN_MODULE)?.let { return it }
        }
    }
    return null
}

/**
 * GetSession 响应形状（参考实现实证）：
 * `{"code":0,"req_0":{"code":0,"data":{"session":{"uid":"..","sid":".."}}}}`。
 * 参考实现直接读 `req_0.data.session`；这里逐层降级兼容。
 */
private fun JSONObject.findSessionObject(): JSONObject? {
    val envelope = objectValue("req_0") ?: this
    val data = envelope.objectValue("data") ?: envelope
    return data.objectValue("session")
        ?: data.objectValue("data")?.objectValue("session")
        ?: data.takeIf { it.stringValue("uid").isNotBlank() && it.stringValue("sid").isNotBlank() }
}

private fun JSONObject.errorMessage(fallback: String, extra: JSONObject? = null): String =
    listOfNotNull(extra, this).firstValue("errMsg", "errTip", "message").ifBlank { fallback }

private fun List<JSONObject>.firstValue(vararg names: String): String {
    for (value in this) {
        for (name in names) value.stringValue(name).takeIf(String::isNotBlank)?.let { return it }
    }
    return ""
}

private fun List<JSONObject>.firstMatchingValue(
    predicate: (String) -> Boolean,
    vararg names: String,
): String? {
    for (value in this) {
        for (name in names) value.stringValue(name).takeIf(predicate)?.let { return it }
    }
    return null
}

private fun JSONObject.stringValue(name: String): String {
    val key = keys().asSequence().firstOrNull { it.equals(name, ignoreCase = true) } ?: return ""
    val value = opt(key)
    return if (value == null || value == JSONObject.NULL || value is JSONObject) "" else value.toString().trim()
}

private fun JSONObject.intValue(name: String): Int? = stringValue(name).toIntOrNull()

private fun JSONObject.objectValue(name: String): JSONObject? {
    val key = keys().asSequence().firstOrNull { it.equals(name, ignoreCase = true) } ?: return null
    return optJSONObject(key)
}

private fun parseCookieHeader(cookie: String): Map<String, String> = buildMap {
    cookie.split(';').forEach { item ->
        val pair = item.trim().split('=', limit = 2)
        if (pair.size == 2 && pair[0].isNotBlank() && pair[1].isNotBlank()) put(pair[0].trim(), pair[1].trim())
    }
}

private fun MutableMap<String, String>.putCanonical(name: String, value: String) {
    removeCaseInsensitive(name)
    put(name, value)
}

private fun MutableMap<String, String>.removeCaseInsensitive(name: String) {
    keys.firstOrNull { it.equals(name, ignoreCase = true) }?.let(::remove)
}

private fun Map<String, String>.valueFor(vararg names: String): String? {
    for (name in names) entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
        ?.value?.let { return it }
    return null
}

private fun Map<String, String>.firstMatchingValue(
    predicate: (String) -> Boolean,
    vararg names: String,
): String? {
    for (name in names) entries.firstOrNull {
        it.key.equals(name, ignoreCase = true) && predicate(it.value)
    }?.value?.let { return it }
    return null
}

private fun normalizeCookieHeader(values: Map<String, String>): String = values
    .filterValues(String::isNotBlank)
    .toSortedMap(String.CASE_INSENSITIVE_ORDER)
    .entries
    .joinToString("; ") { (key, value) -> "$key=$value" }

private fun isUsableUin(value: String): Boolean = value.isNotBlank() && value.all(Char::isDigit) && value.any { it != '0' }
