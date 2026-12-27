package com.lladlam.melox.core.provider.local

import android.content.Context
import android.net.Uri
import com.lladlam.melox.core.lyrics.LyricFileParser
import com.lladlam.melox.core.lyrics.LyricsDocument
import java.io.DataInputStream
import java.io.InputStream

/** Read only bounded metadata. Never decode the audio or allocate a buffer for an album image. */
internal object EmbeddedLyrics {
    private const val MaxTag = 16 * 1024 * 1024
    private const val MaxText = 512 * 1024

    fun read(context: Context, record: LocalTrackRecord, includePlain: Boolean = false): LyricsDocument? = runCatching {
        context.contentResolver.openInputStream(Uri.parse(record.contentUri))?.buffered()?.use { input ->
            read(input, includePlain)
        }
    }.getOrNull()

    fun read(input: InputStream): LyricsDocument? = read(input, false)

    fun read(input: InputStream, includePlain: Boolean): LyricsDocument? = runCatching {
        val found = Candidates(includePlain)
        val data = DataInputStream(input)
        val id = data.readInt()
        when {
            (id ushr 8) == 0x494433 -> id3(data, id and 255, found)
            id == 0x664c6143 -> flac(data, found)
            else -> null
        } ?: found.plain
    }.getOrNull()

    // Keep plain lyrics available to the editor. Playback only consumes
    // synchronized content, even when an untimed tag comes first in the file.
    private class Candidates(private val includePlain: Boolean) {
        var plain: LyricsDocument? = null
            private set

        fun timed(text: String): LyricsDocument? {
            val value = text.trim('\u0000', '\uFEFF', '\r', '\n', ' ')
            if (value.isEmpty() || value.length > MaxText) return null
            val parsed = LyricFileParser.parse(value)
            if (parsed.lines.isEmpty() || parsed.lines.size > 5000) return null
            if (!parsed.isUnsynchronized) return parsed
            if (includePlain && plain == null) plain = parsed
            return null
        }
    }

    // Some taggers write lyrics as TXXX:LYRICS. Match only that exact
    // description, leaving other custom fields and user comments untouched.
    internal fun customLyrics(bytes: ByteArray, start: Int, length: Int): Boolean {
        if (length < 8 || start < 0 || start > bytes.size - length) return false
        val charset = when (bytes[start].toInt()) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> return false
        }
        return String(bytes, start + 1, minOf(length - 1, 18), charset)
            .substringBefore('\u0000', "").equals("lyrics", ignoreCase = true)
    }

    private fun DataInputStream.skipFully(length: Int) {
        var left = length
        while (left > 0) {
            val skipped = skipBytes(left)
            if (skipped == 0) readByte()
            left -= maxOf(skipped, 1)
        }
    }

    private fun Int.syncSafe(): Int {
        require(this and 0x80808080.toInt() == 0)
        return ((this ushr 24) shl 21) or (((this ushr 16) and 127) shl 14) or
            (((this ushr 8) and 127) shl 7) or (this and 127)
    }

    private fun id3(input: DataInputStream, version: Int, found: Candidates): LyricsDocument? {
        if (version !in 3..4) return null
        input.readUnsignedByte()
        val flags = input.readUnsignedByte()
        var remaining = input.readInt().syncSafe()
        if (remaining !in 10..MaxTag) return null
        if (flags and 0x40 != 0) {
            val size = input.readInt()
            val extra = if (version == 4) size.syncSafe() - 4 else size
            if (extra !in 0..remaining - 4) return null
            input.skipFully(extra)
            remaining -= 4 + extra
        }
        while (remaining >= 10) {
            val frame = input.readInt()
            if (frame == 0) return null
            val size = input.readInt().let { if (version == 4) it.syncSafe() else it }
            val format = input.readUnsignedShort() and 255
            if (size !in 0..remaining - 10) return null
            remaining -= 10 + size
            val uslt = frame == 0x55534c54
            val txxx = frame == 0x54585858
            if ((!uslt && !txxx) || format != 0 || size !in 5..(2 * MaxText + 256)) {
                input.skipFully(size)
                continue
            }
            val bytes = ByteArray(size).also(input::readFully)
            val charset = when (bytes[0].toInt()) {
                0 -> Charsets.ISO_8859_1
                1 -> Charsets.UTF_16
                2 -> Charsets.UTF_16BE
                3 -> Charsets.UTF_8
                else -> continue
            }
            val start = if (uslt) 4 else 1
            val text = String(bytes, start, size - start, charset)
            if (txxx && !customLyrics(bytes, 0, size)) continue
            // Older versions of the editor omitted the empty description terminator.
            found.timed(text.trimEnd('\u0000').substringAfter('\u0000'))?.let { return it }
        }
        return null
    }

    private fun flac(input: DataInputStream, found: Candidates): LyricsDocument? {
        var remaining = MaxTag
        while (remaining >= 4) {
            val header = input.readInt()
            val size = header and 0xffffff
            if (size > remaining - 4) return null
            remaining -= size + 4
            if ((header ushr 24) and 127 == 4) {
                var left = size
                fun length(): Int {
                    require(left >= 4)
                    left -= 4
                    return Integer.reverseBytes(input.readInt()).also { require(it in 0..left) }
                }
                val vendor = length()
                input.skipFully(vendor)
                left -= vendor
                val count = length()
                if (count > left / 4) return null
                repeat(count) {
                    val len = length()
                    left -= len
                    if (len > MaxText + 32) input.skipFully(len)
                    else {
                        val value = String(ByteArray(len).also(input::readFully), Charsets.UTF_8)
                        when (value.substringBefore('=').uppercase()) {
                            "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "SYNCEDLYRICS" ->
                                found.timed(value.substringAfter('='))?.let { return it }
                        }
                    }
                }
                return null
            }
            if (header < 0) break
            input.skipFully(size)
        }
        return null
    }
}
