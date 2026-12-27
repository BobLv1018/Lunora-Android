package com.lladlam.melox.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONException
import org.json.JSONTokener
import org.json.JSONObject

internal data class MeloXPersistedQueue(
    val items: List<MediaItem>,
    val index: Int,
    val positionMs: Long,
)

internal object MeloXPlaybackQueueStore {
    private const val PREFS = "melox_playback_queue"
    private const val QUEUE = "queue"
    private const val REVISION = "revision"
    private const val CURSOR = "playback_queue_cursor"
    private const val INDEX = "index"
    private const val POSITION = "position"
    private const val CURRENT_ID = "current_id"

    // The current timeline is immutable. Snapshot it once on the application looper
    // and walk it on the encoder thread rather than reading N items on the UI thread.
    private class QueueItems(private val timeline: Timeline) : AbstractList<MediaItem>() {
        override val size: Int get() = timeline.windowCount
        override fun get(index: Int): MediaItem = timeline.getWindow(index, Timeline.Window()).mediaItem
    }

    fun encode(items: List<MediaItem>): String = encode(items) {}

    private inline fun encode(items: List<MediaItem>, checkActive: () -> Unit): String = buildString {
        append('[')
        for ((index, item) in items.withIndex()) {
            if (index % 32 == 0) checkActive()
            if (index != 0) append(',')
            val metadata = item.mediaMetadata
            val extras = metadata.extras
            append(JSONObject().apply {
                put("id", item.mediaId)
                put("uri", item.localConfiguration?.uri?.toString())
                put("title", extras?.getString(MeloXPlaybackService.SYSTEM_ORIGINAL_TITLE_KEY) ?: metadata.title?.toString().orEmpty())
                put("artist", extras?.getString(MeloXPlaybackService.SYSTEM_ORIGINAL_ARTIST_KEY) ?: metadata.artist?.toString().orEmpty())
                put("album", extras?.getString(MeloXPlaybackService.SYSTEM_ORIGINAL_ALBUM_KEY) ?: metadata.albumTitle?.toString().orEmpty())
                put("artwork", metadata.artworkUri?.toString())
                put("origin", extras?.getString(PlaybackCommands.QUEUE_ORIGIN_KEY))
                put("originalIndex", extras?.getInt(PlaybackCommands.QUEUE_ORIGINAL_INDEX_KEY, -1) ?: -1)
                put("entryId", extras?.getString(PlaybackCommands.QUEUE_ENTRY_ID_KEY))
                put("durationMs", extras?.getLong(PlaybackTrackIdentity.DurationMsExtra, 0L) ?: 0L)
                put("standardTrack", extras?.getString(PlaybackTrackIdentity.TrackJsonExtra))
                put("qqSongId", extras?.getLong(PlaybackTrackIdentity.QQNumericSongIdExtra)?.takeIf { it > 0L })
                put("qqMediaMid", extras?.getString(PlaybackTrackIdentity.QQMediaMidExtra))
                put("source", extras?.getString(PlaybackTrackIdentity.SourceExtra))
                put("resourceId", extras?.getString(PlaybackTrackIdentity.ResourceIdExtra))
            })
        }
        append(']')
    }

    // Snapshot ExoPlayer only on its application looper. Keep the encoder independent of a
    // particular service instance so a task removal cannot cancel the final queue snapshot.
    private val writer by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    @Volatile private var pendingSave: Job? = null
    private var latest: MeloXPersistedQueue? = null
    @Volatile private var change = 0L

    @androidx.annotation.MainThread
    fun save(context: Context, player: Player) {
        val count = player.mediaItemCount
        if (count == 0) return
        val app = context.applicationContext
        val timeline = player.currentTimeline
        val items = if (timeline.windowCount == count) QueueItems(timeline)
            else List(count, player::getMediaItemAt)
        val index = player.currentMediaItemIndex.coerceIn(items.indices)
        pendingSave?.cancel()
        latest = MeloXPersistedQueue(items, index, player.currentPosition.coerceAtLeast(0L))
        pendingSave = writer.launch {
            try {
                val encoded = withContext(Dispatchers.Default) { encode(items) { ensureActive() } }
                val snapshot = latest?.takeIf { it.items === items } ?: return@launch
                val preferences = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                preferences.edit()
                    .putString(QUEUE, encoded)
                    .putLong(REVISION, preferences.getLong(REVISION, 0L) + 1L)
                    .putInt(INDEX, snapshot.index)
                    .putLong(POSITION, snapshot.positionMs)
                    .putString(CURRENT_ID, items[snapshot.index].mediaId)
                    .apply()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("LunoraQueue", "Unable to save queue", failure)
            } finally {
                if (latest?.items === items) latest = null
            }
        }
        change++
    }

    @androidx.annotation.MainThread
    fun clear(context: Context) {
        pendingSave?.cancel()
        pendingSave = null
        latest = null
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        context.getSharedPreferences(CURSOR, Context.MODE_PRIVATE).edit().clear().apply()
        change++
    }

    // SharedPreferences rewrites its entire XML file even on a two-key edit.
    // Keep frequent checkpoints separate from the potentially very large queue.
    fun savePosition(context: Context, index: Int, positionMs: Long, mediaId: String) {
        latest?.takeIf { it.items.getOrNull(index)?.mediaId == mediaId }?.let {
            latest = it.copy(index = index, positionMs = positionMs.coerceAtLeast(0L))
        }
        val revision = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(REVISION, 0L)
        context.getSharedPreferences(CURSOR, Context.MODE_PRIVATE)
            .edit()
            .putLong(REVISION, revision)
            .putString(CURRENT_ID, mediaId)
            .putInt(INDEX, index.coerceAtLeast(0))
            .putLong(POSITION, positionMs.coerceAtLeast(0L))
            .apply()
    }

    private fun decodeItem(value: JSONObject): MediaItem? {
        if (value.isNull("id")) return null
        val id = value.optString("id").takeIf(String::isNotBlank) ?: return null
        val extras = Bundle().apply {
            value.optString("origin").takeIf(String::isNotBlank)?.let {
                putString(PlaybackCommands.QUEUE_ORIGIN_KEY, it)
            }
            putInt(
                PlaybackCommands.QUEUE_ORIGINAL_INDEX_KEY,
                value.optInt("originalIndex", -1),
            )
            value.optString("entryId").takeIf(String::isNotBlank)?.let {
                putString(PlaybackCommands.QUEUE_ENTRY_ID_KEY, it)
            }
            putLong(PlaybackTrackIdentity.DurationMsExtra, value.optLong("durationMs", 0L))
            value.optLong("qqSongId", 0L).takeIf { it > 0L }?.let { putLong(PlaybackTrackIdentity.QQNumericSongIdExtra, it) }
            value.optString("qqMediaMid").takeIf(String::isNotBlank)?.let { putString(PlaybackTrackIdentity.QQMediaMidExtra, it) }
            value.optString("standardTrack").takeIf(String::isNotBlank)?.let { putString(PlaybackTrackIdentity.TrackJsonExtra, it) }
            value.optString("source").takeIf(String::isNotBlank)?.let { putString(PlaybackTrackIdentity.SourceExtra, it) }
            value.optString("resourceId").takeIf(String::isNotBlank)?.let { putString(PlaybackTrackIdentity.ResourceIdExtra, it) }
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .apply {
                value.optString("uri").takeIf(String::isNotBlank)?.let { stored ->
                    val identity = PlaybackTrackIdentity.decodeWithExtras(
                        id, extras.getString(PlaybackTrackIdentity.SourceExtra),
                        extras.getString(PlaybackTrackIdentity.ResourceIdExtra),
                    )
                    setUri(ProviderPlaybackResolver.routeSavedLocalUri(Uri.parse(stored), identity))
                }
            }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(value.optString("title"))
                    .setArtist(value.optString("artist"))
                    .setAlbumTitle(value.optString("album"))
                    .apply { value.optString("artwork").takeIf(String::isNotBlank)?.let { setArtworkUri(Uri.parse(it)) } }
                    .setExtras(extras)
                    .build(),
            )
            .build()
    }

    /** Preserve the existing on-disk format without allocating an intermediate tree of every track. */
    internal suspend fun decode(raw: String): List<MediaItem>? {
        val reader = JSONTokener(raw)
        val rows = ArrayList<MediaItem>()
        var scanned = 0
        try {
            if (reader.nextClean() != '[') return null
            if (reader.nextClean() != ']') {
                reader.back()
                while (true) {
                    if (scanned++ % 32 == 0) currentCoroutineContext().ensureActive()
                    (reader.nextValue() as? JSONObject)?.let(::decodeItem)?.let(rows::add)
                    when (reader.nextClean()) {
                        ']' -> break
                        ',' -> Unit
                        else -> return null
                    }
                }
            }
            if (reader.nextClean() != '\u0000') return null
        } catch (_: JSONException) {
            return null
        }
        return rows
    }

    suspend fun read(context: Context): MeloXPersistedQueue? {
        while (true) {
            val version = change
            pendingSave?.join()
            currentCoroutineContext().ensureActive()
            if (version != change) continue
            val result = readSnapshot(context)
            if (version == change) return result
        }
    }

    private suspend fun readSnapshot(context: Context): MeloXPersistedQueue? {
        // SharedPreferences.all takes one consistent snapshot, including position and revision.
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        val raw = prefs[QUEUE] as? String ?: return null
        val items = decode(raw)?.takeIf { it.isNotEmpty() } ?: return null
        val cursor = context.getSharedPreferences(CURSOR, Context.MODE_PRIVATE).all
        val savedId = cursor[CURRENT_ID] as? String
        val cursorIndex = cursor[INDEX] as? Int ?: -1
        val revision = prefs[REVISION] as? Long ?: 0L
        if (matchesCursor(revision, cursor[REVISION] as? Long ?: -1L,
                items.getOrNull(cursorIndex)?.mediaId, savedId)
        ) return MeloXPersistedQueue(items, cursorIndex, (cursor[POSITION] as? Long ?: 0L).coerceAtLeast(0L))

        // Filtering a malformed item can shift ordinals. A missing anchor must never
        // transfer the previous track's seek position to its neighbour.
        val numericIndex = (prefs[INDEX] as? Int ?: 0).coerceIn(items.indices)
        val currentId = prefs[CURRENT_ID] as? String
        val index = if (currentId == null || items[numericIndex].mediaId == currentId) numericIndex
            else items.indexOfFirst { it.mediaId == currentId }
        val position = if (index < 0) 0L else (prefs[POSITION] as? Long ?: 0L).coerceAtLeast(0L)
        return MeloXPersistedQueue(items, index.takeIf { it >= 0 } ?: numericIndex, position)
    }

    internal fun matchesCursor(revision: Long, savedRevision: Long, mediaId: String?, savedId: String?): Boolean =
        revision == savedRevision && mediaId != null && mediaId == savedId
}
