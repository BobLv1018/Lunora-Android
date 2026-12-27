package com.lladlam.melox.core.provider.lxuser

import com.lladlam.melox.core.music.model.*
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

// Match only explicit catalog actions. Preserve the exact wire spelling for dispatch.
internal fun lxActionName(raw: String): String? = when (raw.trim().lowercase()) {
    "recommend", "recommendations", "recommendsongs", "recommendmusic", "getrecommend",
    "getrecommendsongs", "dailyrecommend", "recommendlist" -> "recommend"
    "search", "searchmusic", "searchsongs", "musicsearch" -> "search"
    "musicurl" -> "musicUrl"
    "lyric", "pic" -> raw.trim().lowercase()
    else -> null
}

internal fun lxCatalogArgs(args: Map<String, Any?>): Map<String, Any?> = buildMap {
    putAll(args)
    args["limit"]?.let { put("pageSize", it); put("size", it) }
    args["keyword"]?.let { put("key", it); put("searchText", it); put("keywords", it) }
}

private fun rows(value: Any?, depth: Int = 0): JSONArray? {
    if (depth > 4) return null
    if (value is JSONArray) return value
    if (value !is JSONObject) return null
    for (key in listOf("songs", "list", "tracks", "items", "musicList", "songList", "recommend", "recommendations",
        "data", "result", "body", "song")) {
        val child = value.opt(key)
        if (child is JSONArray || child is JSONObject) {
            rows(child, depth + 1)?.takeIf { it.length() > 0 }?.let { return it }
        }
    }
    return null
}

private fun JSONObject.field(vararg keys: String): String? = keys.firstNotNullOfOrNull {
    val value = opt(it)
    if (value is String || value is Number) value.toString().trim()
        .takeIf { text -> text.isNotBlank() && !text.equals("null", true) } else null
}

private fun JSONObject.artistNames(): List<MusicArtistRef> {
    for (key in listOf("singer", "artists", "ar", "singers", "artist", "artistName", "singerName", "author")) {
        val list = optJSONArray(key)
        if (list != null) {
            val names = (0 until minOf(list.length(), 20)).mapNotNull { i ->
                val name = list.optJSONObject(i)?.field("name", "title", "singerName") ?: (list.opt(i) as? String)
                name?.takeIf { it.isNotBlank() }?.let { MusicArtistRef(name = it) }
            }
            if (names.isNotEmpty()) return names
        }
        (field(key) ?: optJSONObject(key)?.field("name"))?.let { return listOf(MusicArtistRef(name = it)) }
    }
    return emptyList()
}

internal fun lxCatalogTracks(raw: String, source: MusicSource): List<MusicTrack> {
    require(raw.length <= 4_000_000)
    val list = rows(JSONTokener(raw).nextValue()) ?: return emptyList()
    return (0 until minOf(100, list.length())).mapNotNull { i ->
        val item = list.optJSONObject(i) ?: return@mapNotNull null
        val row = item.optJSONObject("musicInfo") ?: item.optJSONObject("track_info") ?: item.optJSONObject("song") ?: item
        val meta = row.optJSONObject("meta")
        val code = when (source) {
            MusicSource.QQMusic -> "tx"
            MusicSource.Netease -> "wy"
            MusicSource.KugouLite, MusicSource.Kugou -> "kg"
            MusicSource.Kuwo -> "kw"
            else -> return@mapNotNull null
        }
        val declared = row.field("source") ?: item.field("source")
        if (declared in setOf("tx","wy","kg","kw","mg","local") && declared != code) return@mapNotNull null
        val rawId = row.field("songmid","songMid","mid","songId","songid","id","rid")
            ?: meta?.field("songId","songmid","id")
        val id = when (code) {
            "kg" -> row.field("hash","FileHash","fileHash") ?: meta?.field("hash") ?: rawId
            "kw" -> rawId?.removePrefix("MUSIC_")
            else -> rawId
        }?.takeIf { it.length <= 256 && it.none(Char::isISOControl) } ?: return@mapNotNull null
        val metadata = when (code) {
            "wy" -> ProviderTrackMetadata.Netease(id.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null)
            "tx" -> ProviderTrackMetadata.QQMusic(id, row.field("strMediaMid","mediaMid","media_mid")
                ?: row.optJSONObject("file")?.field("media_mid") ?: meta?.field("strMediaMid","mediaMid"),
                row.field("songid","songId","id")?.toLongOrNull())
            "kg" -> ProviderTrackMetadata.Kugou(id, row.field("album_audio_id","albumAudioId")?.toLongOrNull(), row.field("albumId","album_id"))
            else -> ProviderTrackMetadata.Kuwo(id.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null)
        }
        val cover = row.field("pic","artworkUrl","picUrl","img","cover","imgUrl") ?: meta?.field("picUrl","pic")
            ?: (row.optJSONObject("al") ?: row.optJSONObject("album"))?.field("picUrl","cover")
        val seconds = row.field("interval","duration") ?: meta?.field("interval")
        val duration = row.field("durationMs","dt")?.toLongOrNull() ?: seconds?.let {
            val parts = it.split(':')
            if (parts.size > 3 || parts.any { p -> (p.toLongOrNull() ?: -1L) !in 0L..86400L }) null
            else parts.fold(0L) { total, n -> total * 60 + n.toLong() } * 1000
        }
        MusicTrack(
            id = MusicResourceId(source, id),
            title = row.field("name","title","songname","songName","SongName") ?: return@mapNotNull null,
            artists = row.artistNames(), providerMetadata = metadata,
            artworkUrl = cover?.takeIf { it.startsWith("https://") },
            durationMs = duration?.takeIf { it in 1..86_400_000L }
        )
    }.distinctBy { it.id }.take(50)
}
