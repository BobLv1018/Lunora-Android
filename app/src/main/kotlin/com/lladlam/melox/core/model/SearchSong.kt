package com.lladlam.melox.core.model

import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.music.model.MusicTrack

data class SearchSong(
    val id: Long,
    val name: String,
    val artists: String,
    val album: String,
    val albumId: Long? = null,
    val artistId: Long? = null,
    val artworkUrl: String?,
    val durationMs: Long = 0L,
    /**
     * Optional provider-neutral backing track.
     *
     * This is deliberately carried by the legacy MeloX UI model instead of
     * teaching Compose screens about QQ/Kugou. Existing MeloX renderers,
     * transitions and backgrounds can therefore stay unchanged while playback
     * and data loading are dispatched by the bridge/data layer.
     */
    val providerTrack: MusicTrack? = null,
    val bestQuality: AudioQualityTier? = null,
    val bestBitrate: Int? = null,
    val playlistMemberId: String? = null,
    val vipOnly: Boolean = providerTrack?.vipOnly == true,
) {
    val playbackUrl: String
        get() = "https://music.163.com/song/media/outer/url?id=$id"
}

// Download-only fees, album purchases and the listener's own status are separate.
internal fun neteaseVipTrack(song: org.json.JSONObject): Boolean =
    song.optInt("fee", song.optJSONObject("privilege")?.optInt("fee", -1) ?: -1) == 1

internal fun qqVipTrack(song: org.json.JSONObject): Boolean {
    val pay = song.optJSONObject("pay") ?: song
    return pay.optInt("pay_play", pay.optInt("payplay", pay.optInt("payPlay", 0))) == 1
}
