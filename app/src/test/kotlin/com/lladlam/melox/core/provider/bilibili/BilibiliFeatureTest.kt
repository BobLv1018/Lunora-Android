package com.lladlam.melox.core.provider.bilibili

import com.lladlam.melox.core.account.bilibiliMembership
import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.music.model.PlaybackResolution
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BilibiliFeatureTest {
    @Test fun membershipRequiresCurrentAccountAndExplicitSuper() {
        val data = JSONObject("""{"mid":123,"vipStatus":1,"vipType":2}""")
        assertNull(bilibiliMembership(data, "321"))
        assertFalse(requireNotNull(bilibiliMembership(data, "123")).superVip)
        data.put("vipLabel", JSONObject().put("text", "超级大会员"))
        assertTrue(requireNotNull(bilibiliMembership(data, "123")).superVip)
        data.put("vipStatus", 0)
        assertFalse(requireNotNull(bilibiliMembership(data, "123")).active)
        assertFalse(BilibiliSessionStore.hasRequiredCookies("SESSDATA=; bili_jct=x; DedeUserID=123"))
    }

    @Test fun rankedFeedAndAudioSelection() = runBlocking {
        var loggedIn = true
        var flac = """{"id":30251,"base_url":"https://example.org/hi.m4s","bandwidth":1200000,"mime_type":"audio/mp4"}"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val body = when (chain.request().url.encodedPath) {
                "/x/web-interface/ranking/v2" -> """{"list":[
                    {"title":"first","bvid":"BV0000000001","cid":11,"stat":{"view":2}},
                    {"title":"second","bvid":"BV0000000002","cid":22,"stat":{"view":45}},
                    {"title":"invalid","bvid":"BV0000000003","cid":0,"stat":{"view":90}},
                    {"title":"duplicate","bvid":"BV0000000002","cid":22,"stat":{"view":1}}]}"""
                "/x/web-interface/nav" -> """{"wbi_img":{"img_url":"https://example.org/abcdefghijklmnopqrstuvwxyz.png","sub_url":"https://example.org/zyxwvutsrqponmlkjihgfedcba.png"}}"""
                "/x/player/wbi/playurl" -> """{"dash":{"audio":[{"id":30280,"base_url":"https://example.org/a.m4s","bandwidth":320000,"mime_type":"audio/mp4"}],"flac":{"audio":$flac}}}"""
                else -> error("unexpected network request")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"code":0,"data":$body}""".toResponseBody()).build()
        }.build()
        val provider = BilibiliProvider({
            BilibiliSessionStore.parse(if (loggedIn) "SESSDATA=test; bili_jct=x; DedeUserID=123" else "")
        }, client)
        val songs = provider.homeFeed(0, 5, 0).newSongs
        assertEquals(listOf("second","first"), songs.map { it.title })
        suspend fun actual(q: AudioQualityTier) =
            (provider.resolvePlayback(songs.first(), q) as PlaybackResolution.Playable).actualQuality
        assertEquals(AudioQualityTier.HiResolution, actual(AudioQualityTier.HiResolution))
        assertEquals(AudioQualityTier.High, actual(AudioQualityTier.High))
        loggedIn = false
        assertEquals(AudioQualityTier.High, actual(AudioQualityTier.HiResolution))
        loggedIn = true
        flac = "null"
        assertEquals(AudioQualityTier.High, actual(AudioQualityTier.HiResolution))
    }
}
