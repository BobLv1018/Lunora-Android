package com.lladlam.melox.core.provider.local

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Nullable extended values mean preserve the existing field. Empty means explicitly clear it. */
internal data class LocalMetadataPayload(
    val title: String, val artist: String, val album: String,
    val albumArtist: String? = null, val genre: String? = null, val date: String? = null,
    val lyrics: String? = null, val artworkBytes: ByteArray? = null,
    val width: Int = 0, val height: Int = 0,
)

internal data class TagPlan(val audioOffset: Long, val header: ByteArray)

/** Parse only a bounded prefix. Don't transcode audio, discard unknown metadata or guess at corrupt sizes. */
internal object LocalTagCodec {
    private const val MAX = 16 * 1024 * 1024
    private val latin = Charsets.ISO_8859_1

    fun plan(source: InputStream, values: LocalMetadataPayload): TagPlan {
        require(values.title.isNotBlank() && values.title.length <= 4096)
        require(listOf(values.artist, values.album, values.albumArtist, values.genre, values.date).all {
            it == null || it.length <= 4096 && '\u0000' !in it
        } && '\u0000' !in values.title)
        require((values.lyrics?.toByteArray()?.size ?: 0) <= 512 * 1024) { "歌词超过 512 KB" }
        values.artworkBytes?.let { image ->
            require(image.size in 3..(5 * 1024 * 1024) && image[0] == (-1).toByte() && image[1] == (-40).toByte()) {
                "封面需要有效的 JPEG 图片"
            }
        }
        val input = DataInputStream(source)
        val marker = input.readInt()
        return when {
            marker == 0x664c6143 -> flac(input, values)
            marker ushr 8 == 0x494433 -> mp3(input, marker and 255, values)
            else -> {
                checkFrame(marker)
                mp3(input, 0, values)
            }
        }
    }

    private fun checkFrame(marker: Int) {
        // MPEG Layer III only. An AAC ADTS frame may also start with 0xff.
        require(marker ushr 21 == 0x7ff && (marker ushr 19 and 3) != 1 &&
            (marker ushr 17 and 3) == 1 && (marker ushr 12 and 15) != 15 && (marker ushr 10 and 3) != 3
        ) { "不是支持的 MP3 或 FLAC 音频，请选择仅存曲库" }
    }

    private fun safe(value: Int): Int {
        require(value and 0x80808080.toInt() == 0) { "ID3 标签长度无效" }
        return ((value ushr 24) shl 21) or ((value ushr 16 and 127) shl 14) or
            ((value ushr 8 and 127) shl 7) or (value and 127)
    }

    private fun pack(n: Int) = ((n ushr 21) shl 24) or ((n ushr 14 and 127) shl 16) or
        ((n ushr 7 and 127) shl 8) or (n and 127)

    private inline fun bytes(write: DataOutputStream.() -> Unit): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { it.write() }
        return buffer.toByteArray()
    }

    private fun mp3(input: DataInputStream, version: Int, value: LocalMetadataPayload): TagPlan {
        require(version == 0 || version == 3 || version == 4) { "此 ID3 版本只支持曲库编辑" }
        val v4 = version == 4
        var offset = 0L
        val fields = mapOf(
            "TIT2" to value.title, "TPE1" to value.artist, "TALB" to value.album,
            "TPE2" to value.albumArtist, "TCON" to value.genre, (if (v4) "TDRC" else "TYER") to value.date,
        )
        val body = bytes {
            if (version != 0) {
                require(input.readUnsignedShort() == 0) { "此 ID3 标签带有特殊标记，只支持曲库编辑" }
                val length = safe(input.readInt())
                require(length <= MAX)
                val original = ByteArray(length).also(input::readFully)
                offset = 10L + length
                checkFrame(input.readInt())
                val frames = ByteBuffer.wrap(original)
                var count = 0
                while (frames.hasRemaining()) {
                    val start = frames.position()
                    if (original[start] == 0.toByte()) {
                        require((start until length).all { original[it] == 0.toByte() }) { "ID3 填充区异常" }
                        break
                    }
                    require(frames.remaining() >= 10 && ++count <= 8192)
                    val id = String(original, start, 4, latin)
                    require(id.all { it in '0'..'9' || it in 'A'..'Z' })
                    frames.position(start + 4)
                    val size = frames.int.let { if (v4) safe(it) else it }
                    val flags = frames.short.toInt()
                    require(size in 1..frames.remaining()) { "ID3 数据不完整" }
                    val replace = when {
                        id == "USLT" -> value.lyrics != null
                        id == "TXXX" && value.lyrics != null && flags and 255 == 0 ->
                            EmbeddedLyrics.customLyrics(original, start + 10, size)
                        id == "APIC" && value.artworkBytes != null -> {
                            require(flags and 255 == 0)
                            val end = start + 10 + size
                            val zero = (start + 11 until end).firstOrNull { original[it].toInt() == 0 }
                            require(zero != null && zero + 1 < end)
                            original[zero + 1].toInt() in listOf(0, 3)
                        }
                        else -> fields[id] != null
                    }
                    if (replace) {
                        require((flags and (if (v4) 0x1000 else 0x2000)) == 0) { "此 ID3 字段为只读" }
                    } else write(original, start, 10 + size)
                    frames.position(start + 10 + size)
                }
            }
            fun frame(id: String, body: ByteArray) {
                writeBytes(id)
                writeInt(if (v4) pack(body.size) else body.size)
                writeShort(0)
                write(body)
            }
            val encoding = if (v4) Charsets.UTF_8 else Charsets.UTF_16
            val prefix: Byte = if (v4) 3 else 1
            for ((id, text) in fields) if (!text.isNullOrEmpty()) frame(id, byteArrayOf(prefix) + text.toByteArray(encoding))
            value.lyrics?.takeIf { it.isNotBlank() }?.let {
                frame("USLT", byteArrayOf(prefix) + "und".toByteArray() + ByteArray(if (v4) 1 else 2) + it.toByteArray(encoding))
            }
            value.artworkBytes?.let { frame("APIC", byteArrayOf(0) + "image/jpeg".toByteArray() + byteArrayOf(0, 3, 0) + it) }
            write(ByteArray(256))
        }
        require(body.size <= MAX)
        return TagPlan(offset, bytes {
            writeBytes("ID3")
            writeByte(if (v4) 4 else 3)
            writeShort(0)
            writeInt(pack(body.size))
            write(body)
        })
    }

    private fun flac(input: DataInputStream, value: LocalMetadataPayload): TagPlan {
        val blocks = mutableListOf<Pair<Int, ByteArray>>()
        var offset = 4L
        var hasComments = false
        var count = 0
        do {
            val header = input.readInt()
            val kind = header ushr 24 and 127
            val size = header and 0xffffff
            offset += size + 4
            require(offset <= MAX && ++count <= 2048 && kind != 127)
            require(if (count == 1) kind == 0 && size == 34 else kind != 0) { "FLAC 流信息异常" }
            val data = ByteArray(size).also(input::readFully)
            when {
                kind == 1 -> Unit // Padding is regenerated.
                kind == 4 -> {
                    require(!hasComments)
                    blocks += 4 to comments(data, value)
                    hasComments = true
                }
                kind == 6 && value.artworkBytes != null && ByteBuffer.wrap(data).int in listOf(0, 3) -> Unit
                else -> blocks += kind to data
            }
        } while (header >= 0)
        require(input.readUnsignedShort() and 0xfffe == 0xfff8) { "FLAC 音频帧不完整" }
        if (!hasComments) blocks += 4 to comments(null, value)
        value.artworkBytes?.let { jpeg ->
            blocks += 6 to bytes {
                writeInt(3)
                writeInt(10)
                writeBytes("image/jpeg")
                writeInt(0)
                writeInt(value.width)
                writeInt(value.height)
                writeInt(24)
                writeInt(0)
                writeInt(jpeg.size)
                write(jpeg)
            }
        }
        blocks += 1 to ByteArray(256)
        require(blocks.sumOf { it.second.size + 4 } + 4 <= MAX)
        return TagPlan(offset, bytes {
            writeBytes("fLaC")
            blocks.forEachIndexed { index, (type, data) ->
                writeInt(((type or if (index == blocks.lastIndex) 128 else 0) shl 24) or data.size)
                write(data)
            }
        })
    }

    private fun comments(raw: ByteArray?, value: LocalMetadataPayload): ByteArray {
        val fields = linkedMapOf(
            "TITLE" to value.title, "ARTIST" to value.artist, "ALBUM" to value.album,
            "ALBUMARTIST" to value.albumArtist, "GENRE" to value.genre, "DATE" to value.date, "LYRICS" to value.lyrics,
        )
        val entries = arrayListOf<ByteArray>()
        var vendor = "Lunora".toByteArray()
        if (raw != null) {
            val src = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            fun field(): ByteArray {
                val length = src.int
                require(length in 0..src.remaining())
                return ByteArray(length).also { src.get(it) }
            }
            vendor = field()
            repeat(src.int.also { require(it in 0..8192) }) {
                val data = field()
                val name = String(data, 0, data.indexOf(61.toByte()).coerceAtLeast(0), latin).uppercase()
                val key = when (name) {
                    "ALBUM ARTIST" -> "ALBUMARTIST"
                    "UNSYNCEDLYRICS", "SYNCEDLYRICS", "UNSYNCED LYRICS" -> "LYRICS"
                    "YEAR" -> "DATE"
                    else -> name
                }
                if (fields[key] == null) entries += data
            }
            require(!src.hasRemaining())
        }
        fields.forEach { (name, text) -> if (!text.isNullOrBlank()) entries += "$name=$text".toByteArray() }
        return bytes {
            fun field(data: ByteArray) { writeInt(Integer.reverseBytes(data.size)); write(data) }
            field(vendor)
            writeInt(Integer.reverseBytes(entries.size))
            entries.forEach { field(it) }
        }
    }
}
