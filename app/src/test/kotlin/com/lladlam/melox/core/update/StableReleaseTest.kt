package com.lladlam.melox.core.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StableReleaseTest {
    private val client = MeloXUpdateClient()
    private val base = "https://github.com/BobLv1018/Lunora-Android/releases"
    private fun release(tag: String) = JSONObject().put("tag_name", tag)
        .put("html_url", "$base/tag/$tag").put("assets", JSONArray().put(
            JSONObject().put("name", "Lunora.apk").put("browser_download_url", "$base/download/$tag/Lunora.apk")
        ))

    @Test fun stableUpdateWaitsForDownloadableAssets() {
        val list = JSONArray().put(release("v0.10.39").put("draft", true))
            .put(release("v0.10.38").put("prerelease", true))
            .put(release("v0.10.37").put("assets", JSONArray()))
        assertNull(client.parseReleases(list.toString()))
        val next = requireNotNull(client.parseReleases(list.put(release("v0.10.34")).toString()))
        assertEquals("v0.10.34", next.version)
        assertTrue(client.isNewer(next.version, "0.10.31"))
        assertFalse(client.isNewer(next.version, "0.10.34"))
        assertEquals("$base/download/v0.10.34/Lunora.apk", next.apkUrl)
    }

    @Test fun alternateHasSeparateTagsAndAssets() {
        val alt = MeloXUpdateClient(alternate = true)
        val special = release("kugou-v0.10.35")
        val list = JSONArray().put(special).put(release("v0.10.34"))
        assertNull(alt.parseReleases(list.toString()))
        val name = "Lunora-0.10.35-kugou-arm.apk"
        special.getJSONArray("assets").getJSONObject(0).put("name", name)
            .put("browser_download_url", "$base/download/kugou-v0.10.35/$name")
        assertEquals("v0.10.35", alt.parseReleases(list.toString())?.version)
        assertEquals("v0.10.34", client.parseReleases(list.toString())?.version)
    }
}
