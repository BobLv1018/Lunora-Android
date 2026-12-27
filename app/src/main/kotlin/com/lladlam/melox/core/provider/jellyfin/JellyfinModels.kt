package com.lladlam.melox.core.provider.jellyfin

import okio.ByteString.Companion.encodeUtf8

private val artworkId = Regex("[a-zA-Z0-9_-]{1,192}")

/** Local credentials required to address one Jellyfin server. */
data class JellyfinSession(
    val serverUrl: String = "",
    val accessToken: String = "",
    val userId: String = "",
    val serverId: String = "",
    val userName: String = "",
    val trustUserServer: Boolean = false,
    val certificate: String? = null,
) {
    val isLoggedIn: Boolean
        get() = serverUrl.isNotBlank() && accessToken.isNotBlank() && userId.isNotBlank()

    val baseUrl: String
        get() = serverUrl.trimEnd('/')

    private val artworkScope by lazy {
        listOf(baseUrl, serverId, userId).joinToString("\u0000").encodeUtf8().sha256().hex()
    }

    internal fun artwork(item: String): String? =
        if (isLoggedIn && artworkId.matches(item)) "lunora-jellyfin://$artworkScope/$item" else null

    override fun toString(): String = "JellyfinSession(loggedIn=$isLoggedIn)"
}

data class JellyfinServerInfo(
    val id: String,
    val name: String,
    val version: String,
)
