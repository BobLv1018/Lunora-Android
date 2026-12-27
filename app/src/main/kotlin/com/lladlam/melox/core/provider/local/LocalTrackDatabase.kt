package com.lladlam.melox.core.provider.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.ByteArrayOutputStream

/** A committed generation of the local catalog. All access goes through
 * LocalMusicRepository.transaction, shared by playback, plugins and screens. */
internal interface LocalTrackTable {
    fun read(token: String, accept: (ByteArray) -> Unit)
    fun update(token: String, oldSize: Int?, size: Int, changes: ((Int, ByteArray) -> Unit) -> Unit)
}

/** Never retain an activity, a cursor or an idle database connection. The in-process
 * snapshot serves normal reads. Even a long multivoice score fits in small cursor windows. */
internal class LocalTrackDatabase(private val app: Context) : LocalTrackTable {
    private class Helper(context: Context) : SQLiteOpenHelper(context, "lunora_catalog.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE catalog (token TEXT PRIMARY KEY, rows_count INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE tracks (slot INTEGER NOT NULL, piece INTEGER NOT NULL, " +
                "payload BLOB NOT NULL, PRIMARY KEY(slot, piece))")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            error("不支持的本地索引版本")
        }
    }

    private fun SQLiteDatabase.recordCount(token: String): Int =
        rawQuery("SELECT rows_count FROM catalog WHERE token=?", arrayOf(token)).use {
            check(it.moveToFirst()) { "未找到对应的本地音乐索引" }
            it.getInt(0)
        }

    // Older Android releases have close() but do not implement AutoCloseable.
    // Compiling Helper(...).use against a recent SDK would insert a failing cast.
    private inline fun withHelper(action: (Helper) -> Unit) {
        val helper = Helper(app)
        try {
            action(helper)
        } finally {
            helper.close()
        }
    }

    override fun read(token: String, accept: (ByteArray) -> Unit) {
        withHelper { helper ->
            val db = helper.readableDatabase
            val total = db.recordCount(token)
            db.rawQuery("SELECT slot, piece, payload FROM tracks ORDER BY slot, piece", null).use { cursor ->
                var row = 0
                var chunk = 0
                var extra: ByteArrayOutputStream? = null
                while (cursor.moveToNext()) {
                    val slot = cursor.getInt(0)
                    val piece = cursor.getInt(1)
                    val partial = extra
                    if (slot != row && partial != null) {
                        accept(partial.toByteArray())
                        extra = null
                        chunk = 0
                        row++
                    }
                    check(slot == row && piece == chunk) { "本地音乐索引分段不完整" }
                    val bytes = cursor.getBlob(2)
                    if (bytes.size < CHUNK && chunk == 0) {
                        accept(bytes)
                        row++
                    } else {
                        (extra ?: ByteArrayOutputStream(CHUNK).also { extra = it }).write(bytes)
                        chunk++
                    }
                }
                extra?.let { accept(it.toByteArray()); row++ }
                check(row == total) { "本地音乐索引条目数不一致" }
            }
        }
    }

    override fun update(token: String, oldSize: Int?, size: Int, changes: ((Int, ByteArray) -> Unit) -> Unit) {
        withHelper { helper ->
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                if (oldSize == null) {
                    // The first write is durable before switching the preference pointer.
                    // An interrupted import leaves the old JSON intact for the next attempt.
                    db.execSQL("DELETE FROM catalog")
                    db.execSQL("DELETE FROM tracks")
                } else {
                    check(db.recordCount(token) == oldSize) { "曲库已更改，请刷新后重试" }
                    if (size < oldSize) db.execSQL("DELETE FROM tracks WHERE slot>=?", arrayOf(size))
                }
                db.compileStatement("DELETE FROM tracks WHERE slot=?").use { remove ->
                    db.compileStatement("INSERT INTO tracks(slot, piece, payload) VALUES(?, ?, ?)").use { insert ->
                        changes { slot, bytes ->
                            if (oldSize != null && slot < oldSize) {
                                remove.bindLong(1, slot.toLong())
                                remove.execute()
                            }
                            insert.bindLong(1, slot.toLong())
                            var pos = 0
                            while (pos < bytes.size) {
                                val to = minOf(bytes.size, pos + CHUNK)
                                insert.bindLong(2, (pos / CHUNK).toLong())
                                insert.bindBlob(3, if (bytes.size <= CHUNK) bytes else bytes.copyOfRange(pos, to))
                                insert.execute()
                                pos = to
                            }
                        }
                    }
                }
                db.execSQL("INSERT OR REPLACE INTO catalog(token, rows_count) VALUES(?, ?)", arrayOf<Any>(token, size))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private companion object {
        const val CHUNK = 128 * 1024
    }
}
