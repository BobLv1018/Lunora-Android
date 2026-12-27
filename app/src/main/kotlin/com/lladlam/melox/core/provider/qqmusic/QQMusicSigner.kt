package com.lladlam.melox.core.provider.qqmusic

import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

/**
 * QQ 音乐 `zzc_sign` 签名（2026-12-06 从参考实现《拾音 1.0.2》的
 * `com.marvis.music.auth.Signer.zzcSign` 逐指令还原）。
 *
 * ## 算法（完全对应字节码）
 * ```
 * hex = SHA-1(payload).toHex()                 // 40 位小写 hex
 * p1  = hex[PART_1]                            // 按下标取出 7 个字符
 * p2  = hex[PART_2]                            // 按下标取出 8 个字符
 * buf = ByteArray(20)
 * for i in 0..19:
 *     buf[i] = (hex.substring(i*2, i*2+2).toInt(16) xor SCRAMBLE[i]).toByte()
 * b64 = Base64.encodeToString(buf, Base64.NO_WRAP)   // flag=2
 * b64 = b64.filter { it != '\\' && it != '/' && it != '+' && it != '=' }
 * return ("zzc" + p1 + b64 + p2).lowercase(Locale.ROOT)
 * ```
 *
 * ⚠ 注意 `Base64.NO_WRAP = 2`，正是字节码里 `const/4 v9, #int 2` 传的值；
 *   URL 不安全字符（`\\ / + =`）被逐个剔除，所以结果可直接拼进 query。
 *
 * ## 用在哪
 * `LoginServer` 的 `SendPhoneAuthCode` / `Login` 走**未签名**端点
 * `https://u.y.qq.com/cgi-bin/musicu.fcg`（参考实现传 `signed=false`）；
 * 只有极少数接口才切到
 * `https://u.y.qq.com/cgi-bin/musics.fcg?_={millis}&sign={zzcSign(payload)}`。
 *
 * 之前我们的实现完全没带签名 / 端点也选错了形态，是 20271 的直接原因之一。
 */
internal object QQMusicSigner {
    private val PART_1 = intArrayOf(23, 14, 6, 36, 16, 7, 19)
    private val PART_2 = intArrayOf(16, 1, 32, 12, 19, 27, 8, 5)
    private val SCRAMBLE = intArrayOf(
        89, 39, 179, 150, 218, 82, 58, 252, 177, 52,
        186, 123, 120, 64, 242, 133, 143, 161, 121, 179,
    )
    private const val HEX = "0123456789abcdef"
    private val STRIPPED = charArrayOf('\\', '/', '+', '=')

    /** 对整段请求体 JSON 字符串签名。 */
    fun zzcSign(payload: String): String {
        val sha1 = MessageDigest.getInstance("SHA-1")
            .digest(payload.toByteArray(Charsets.UTF_8))
        val hex = buildString(40) {
            sha1.forEach {
                val v = it.toInt() and 0xFF
                append(HEX[v ushr 4])
                append(HEX[v and 0x0F])
            }
        }
        val part1 = buildString(PART_1.size) { PART_1.forEach { append(hex[it]) } }
        val part2 = buildString(PART_2.size) { PART_2.forEach { append(hex[it]) } }
        val scrambled = ByteArray(SCRAMBLE.size)
        SCRAMBLE.indices.forEach { i ->
            val value = hex.substring(i * 2, i * 2 + 2).toInt(16)
            scrambled[i] = (value xor SCRAMBLE[i]).toByte()
        }
        // 与 android.util.Base64.encodeToString(buf, NO_WRAP) 逐字节等价；
        // 用 java.util.Base64 是为了让 JVM 单测也能跑（android.* 在本地单测是空桩）。
        val b64 = Base64.getEncoder().encodeToString(scrambled)
            .filterNot { it in STRIPPED }
        return ("zzc" + part1 + b64 + part2).lowercase(Locale.ROOT)
    }
}
