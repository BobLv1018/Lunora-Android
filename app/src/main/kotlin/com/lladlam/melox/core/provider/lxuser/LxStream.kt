package com.lladlam.melox.core.provider.lxuser

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class LxStream(val url: String, val headers: Map<String, String>)

/** Accept common script shapes without letting a script override Range or send credentials. */
internal fun lxStream(value: Any?): LxStream? {
    val root = value as? Map<*, *>
    val inner = root?.get("data")
    val nested = inner as? Map<*, *>
    val url = sequenceOf(value, root?.get("url"), inner, nested?.get("url"))
        .filterIsInstance<String>().mapNotNull {
            val raw = it.trim()
            (if (raw.startsWith("//")) "https:$raw" else raw).toHttpUrlOrNull()
                ?.takeIf { u -> u.username.isEmpty() && u.password.isEmpty() }
        }.firstOrNull() ?: return null
    val allowed = listOf("User-Agent", "Referer", "Origin", "Accept")
    val headers = buildMap {
        for (obj in listOfNotNull(root, nested)) {
            val entries = (obj["headers"] ?: obj["header"]) as? Map<*, *> ?: continue
            for ((key, item) in entries) {
                val name = allowed.firstOrNull { it.equals(key as? String, ignoreCase = true) } ?: continue
                if (item is String && item.length in 1..1024 && item.all { it in ' '..'~' }) put(name, item)
            }
        }
    }
    return LxStream(url.toString(), headers)
}
