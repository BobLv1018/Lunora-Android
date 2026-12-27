package com.lladlam.melox.core.provider.jellyfin

import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.ProviderAccountChanges
import android.content.Context
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** Stores the single Jellyfin session encrypted with an Android Keystore key. */
object JellyfinSessionStore {
    private const val PreferencesName = "melox_jellyfin_session"
    private const val SessionKey = "encrypted_session"
    private const val KeyAlias = "melox_jellyfin_session_key"

    private var loaded: Pair<String, JellyfinSession>? = null

    @Synchronized
    fun read(context: Context): JellyfinSession {
        val data = snapshot(context) ?: return JellyfinSession().also { loaded = null }
        loaded?.takeIf { it.first == data }?.let { return it.second }
        return decode(data).also { if (it.isLoggedIn) loaded = data to it }
    }

    internal fun snapshot(context: Context): String? = preferences(context).getString(SessionKey, null)

    internal fun decode(encoded: String?): JellyfinSession {
        if (encoded == null) return JellyfinSession()
        return runCatching {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            val json = JSONObject(String(openJellyfinSession(packed, key()), StandardCharsets.UTF_8))
            JellyfinSession(
                serverUrl = json.optString("serverUrl"),
                accessToken = json.optString("accessToken"),
                userId = json.optString("userId"),
                serverId = json.optString("serverId"),
                userName = json.optString("userName"),
                trustUserServer = json.optBoolean("trustUserServer", json.optString("serverUrl").startsWith("http://", true)),
                certificate = json.optString("certificate").takeIf { it.isNotBlank() && it != "null" },
            )
        }.getOrDefault(JellyfinSession())
    }

    @Synchronized
    fun write(context: Context, session: JellyfinSession, expected: String? = snapshot(context)) {
        check(snapshot(context) == expected) { "Jellyfin 账号已切换，请重试" }
        require(session.isLoggedIn) { "Jellyfin 未返回完整账号信息" }
        val json = JSONObject()
            .put("serverUrl", session.serverUrl)
            .put("accessToken", session.accessToken)
            .put("userId", session.userId)
            .put("serverId", session.serverId)
            .put("userName", session.userName)
            .put("trustUserServer", session.trustUserServer)
            .put("certificate", session.certificate)
        val packed = sealJellyfinSession(json.toString().toByteArray(StandardCharsets.UTF_8), key())
        val data = Base64.encodeToString(packed, Base64.NO_WRAP)
        preferences(context).edit().putString(SessionKey, data).apply()
        loaded = data to session
        ProviderAccountChanges.changed(MusicSource.Jellyfin)
    }

    @Synchronized
    internal fun clearIfCurrent(context: Context, expected: String?): Boolean {
        if (snapshot(context) != expected) return false
        clear(context)
        return true
    }

    @Synchronized
    fun clear(context: Context) {
        loaded = null
        preferences(context).edit().clear().apply()
        ProviderAccountChanges.changed(MusicSource.Jellyfin)
    }

    private fun preferences(context: Context) = context.applicationContext
        .getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)

    @Synchronized
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KeyAlias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(android.security.keystore.KeyGenParameterSpec.Builder(
                KeyAlias,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                    android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }
}

// The Keystore generates the IV. The stored layout stays compatible with existing sessions.
internal fun sealJellyfinSession(cleartext: ByteArray, key: SecretKey): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    val iv = cipher.iv
    require(iv.size == 12)
    return iv + cipher.doFinal(cleartext)
}

internal fun openJellyfinSession(packed: ByteArray, key: SecretKey): ByteArray {
    require(packed.size >= 12 + 16)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, packed, 0, 12))
    return cipher.doFinal(packed, 12, packed.size - 12)
}
