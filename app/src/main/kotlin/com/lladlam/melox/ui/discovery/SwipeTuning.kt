package com.lladlam.melox.ui.discovery

import android.content.Context
import com.lladlam.melox.core.dailyhistory.accountKeyOf
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.model.SourceId
import com.lladlam.melox.playback.HistoryScope
import com.lladlam.melox.playback.PlaybackHistory
import com.lladlam.melox.playback.historyBucket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

internal enum class SwipeMode(val title: String, val hint: String) {
    Mix("均衡", "从当前曲库换着听，尽量错开同一位歌手"),
    Explore("尝鲜", "优先推荐本机历史中没出现过的歌手和歌曲"),
    Replay("重温", "从这个账号在本机听过的歌里，随机挑一批"),
}

internal const val DAY_MS = 86_400_000L

internal data class SnoozedSong(val key: String, val title: String, val artist: String, val until: Long) {
    fun daysLeft(now: Long): Int = ((until - now).coerceAtLeast(0) + DAY_MS - 1).div(DAY_MS).toInt()

    companion object {
        fun from(track: MusicTrack, now: Long) =
            SnoozedSong(accountKeyOf(track.id.value), track.title.take(150), track.artistText.take(120), now + 30L * DAY_MS)
    }
}

internal fun activeSnoozes(entries: List<SnoozedSong>, now: Long) =
    entries.filter { it.key.isNotBlank() && it.until > now }
        .sortedByDescending { it.until }.distinctBy { it.key }.take(256)

internal data class SwipeProfile(val key: String, val history: HistoryScope?, val snoozed: List<SnoozedSong>)

internal object SwipePreferences {
    private const val FILE = "swipe_pauses_v1"
    private val io = Dispatchers.IO.limitedParallelism(1)

    suspend fun load(context: Context, source: SourceId, scriptId: String?): SwipeProfile {
        val history = PlaybackHistory.currentScope(context, source)
        val key = historyBucket(source, (history?.bucket ?: "guest") + "/" + scriptId.orEmpty())
        return withContext(io) {
            val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            val json = prefs.getString(key, null)
            val items = decode(json, System.currentTimeMillis())
            if (json != null && items.isEmpty()) prefs.edit().remove(key).apply()
            SwipeProfile(key, history, items)
        }
    }

    fun decode(json: String?, now: Long): List<SnoozedSong> {
        if (json == null) return emptyList()
        val data = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return activeSnoozes(buildList {
            for (i in 0 until data.length()) {
                val row = data.optJSONObject(i) ?: continue
                add(SnoozedSong(row.optString("id"), row.optString("title"), row.optString("artist"), row.optLong("until")))
            }
        }, now)
    }

    // No cookies, playable URLs or artwork credentials belong in this preference.
    fun encode(items: List<SnoozedSong>): String = JSONArray().apply {
        items.forEach { item ->
            put(JSONObject().put("id", item.key).put("title", item.title)
                .put("artist", item.artist).put("until", item.until))
        }
    }.toString()

    suspend fun save(context: Context, key: String, items: List<SnoozedSong>) = withContext(io) {
        val editor = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        if (items.isEmpty()) editor.remove(key) else editor.putString(key, encode(items))
        editor.apply()
    }
}

private fun MusicTrack.leadArtist(): String =
    artists.firstOrNull()?.name?.substringBefore(" / ")?.trim()?.lowercase().orEmpty()

// Rank first, then spread artists within each priority tier. Stop at the queue
// limit instead of repeatedly sorting the rest of a large library.
internal fun tuneSwipeQueue(
    candidates: List<MusicTrack>,
    previous: Set<MusicResourceId>,
    history: List<MusicTrack>,
    mode: SwipeMode,
    current: MusicResourceId?,
    random: Random,
): List<MusicTrack> {
    val heard = history.mapTo(hashSetOf()) { it.id }
    val familiar = history.flatMapTo(hashSetOf()) { track -> track.artists.map { it.name.trim().lowercase() } }
    val tiers = candidates.shuffled(random).groupBy { song ->
        when {
            song.id == current -> 5
            song.id in previous -> 4
            mode != SwipeMode.Explore -> 0
            song.id in heard -> 3
            song.leadArtist().isEmpty() || song.leadArtist() in familiar -> 1
            else -> 0
        }
    }
    val result = ArrayList<MusicTrack>(48)
    for (priority in 0..5) {
        val pool = tiers[priority]?.toMutableList() ?: continue
        while (pool.isNotEmpty() && result.size < 48) {
            val last = result.lastOrNull()?.leadArtist().orEmpty()
            val index = if (last.isEmpty()) 0 else pool.indexOfFirst { it.leadArtist() != last }.coerceAtLeast(0)
            result.add(pool.removeAt(index))
        }
        if (result.size == 48) break
    }
    return result
}
