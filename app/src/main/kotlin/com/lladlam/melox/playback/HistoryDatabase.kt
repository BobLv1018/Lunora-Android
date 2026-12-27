package com.lladlam.melox.playback

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lladlam.melox.core.music.model.MeloXTrackJson
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.SourceId
import org.json.JSONObject
import java.security.MessageDigest

internal data class HistoryScope(
    val source: SourceId,
    val bucket: String,
    val title: String,
    val legacyBucket: String? = null,
)

internal fun historyBucket(source: SourceId, owner: String): String {
    require(owner.isNotBlank())
    val digest = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray())
    return source.value + ":" + digest.take(16).joinToString("") { "%02x".format(it) }
}

internal data class HistoryEntry(val track: MusicTrack, val playedAt: Long, val section: String? = null)

/** One recency list per source and signed-in account. Called only on the history dispatcher. */
internal class HistoryDatabase(context: Context) : SQLiteOpenHelper(context, "listening_history.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE plays (
            sequence INTEGER PRIMARY KEY, bucket TEXT NOT NULL, resource TEXT NOT NULL,
            played_at INTEGER NOT NULL, track TEXT NOT NULL, UNIQUE(bucket, resource))""")
        db.execSQL("CREATE INDEX plays_recent ON plays(bucket, sequence DESC)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Old Jellyfin covers include a session key. Retain the song and rebuild the URL on read.
        if (oldVersion < 2) {
            val updates = db.rawQuery("SELECT sequence,track FROM plays WHERE bucket LIKE 'jellyfin:%'", null)
                .use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) {
                            val row = runCatching { JSONObject(cursor.getString(1)) }.getOrNull() ?: continue
                            add(cursor.getLong(0) to withoutCover(row).toString())
                        }
                    }
                }
            for ((sequence, json) in updates) {
                db.execSQL("UPDATE plays SET track=? WHERE sequence=?", arrayOf<Any>(json, sequence))
            }
        }
    }

    private fun withoutCover(row: JSONObject): JSONObject = row.apply {
        remove("artwork")
        optJSONObject("album")?.remove("artworkUrl")
    }

    // Old installations may start playing offline before the first successful profile refresh.
    private fun migrate(db: SQLiteDatabase, scope: HistoryScope) {
        val legacy = scope.legacyBucket ?: return
        // Keep the most recent play when a provisional session is linked to a known account.
        db.execSQL("""DELETE FROM plays WHERE bucket=? AND EXISTS (
            SELECT 1 FROM plays newer WHERE newer.bucket=? AND newer.resource=plays.resource
            AND newer.sequence > plays.sequence)""", arrayOf(legacy, scope.bucket))
        db.execSQL("UPDATE OR REPLACE plays SET bucket=? WHERE bucket=?", arrayOf(scope.bucket, legacy))
    }

    fun record(scope: HistoryScope, track: MusicTrack, time: Long) {
        require(track.id.sourceId == scope.source)
        val values = ContentValues().apply {
            put("bucket", scope.bucket)
            put("resource", track.id.value)
            put("played_at", time)
            val json = MeloXTrackJson.encode(track)
            if (scope.source.builtIn == MusicSource.Jellyfin) withoutCover(json)
            put("track", json.toString())
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            migrate(db, scope)
            db.replaceOrThrow("plays", null, values)
            db.execSQL("""DELETE FROM plays WHERE bucket=? AND sequence <=
                (SELECT sequence FROM plays WHERE bucket=? ORDER BY sequence DESC LIMIT 1 OFFSET 500)""",
                arrayOf(scope.bucket, scope.bucket))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun read(scope: HistoryScope): List<HistoryEntry> {
        val db = writableDatabase
        migrate(db, scope)
        return db.rawQuery("SELECT track, played_at FROM plays WHERE bucket=? ORDER BY sequence DESC LIMIT 500",
            arrayOf(scope.bucket)).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val track = runCatching { MeloXTrackJson.decode(JSONObject(cursor.getString(0))) }.getOrNull()
                    if (track != null && track.id.sourceId == scope.source) add(HistoryEntry(track, cursor.getLong(1)))
                }
            }
        }
    }

    fun remove(scope: HistoryScope, resource: String?) {
        val db = writableDatabase
        migrate(db, scope)
        if (resource == null) db.delete("plays", "bucket=?", arrayOf(scope.bucket))
        else db.delete("plays", "bucket=? AND resource=?", arrayOf(scope.bucket, resource))
    }
}
