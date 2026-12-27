package com.lladlam.melox.core.provider.local

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.lladlam.melox.core.limitedBytes
import com.lladlam.melox.core.lyrics.editableLyrics
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Only files created by the editor can be replayed into physical tags. Never
 * follow a foreign file URI, stream cover, or arbitrary path from a backup. */
internal object LocalArtworkStore {
    private val managed = Regex("local-artwork-[0-9a-f]{64}\\.jpg")
    private const val MAX_COVER = 5 * 1024 * 1024

    private fun fileName(bytes: ByteArray) =
        "local-artwork-" + MessageDigest.getInstance("SHA-256").digest(bytes).toHexString() + ".jpg"

    fun persist(context: Context, bytes: ByteArray): String {
        require(bytes.size in 3..MAX_COVER) { "请选择 5 MB 以内的封面" }
        val file = File(context.filesDir, fileName(bytes))
        if (!file.isFile || file.length() != bytes.size.toLong() ||
            !file.inputStream().use { it.limitedBytes(MAX_COVER) }.contentEquals(bytes)) {
            val temp = File.createTempFile("local-artwork-", ".tmp", context.filesDir)
            try {
                temp.outputStream().use { it.write(bytes); it.fd.sync() }
                // Keep the old file present until the complete new image is ready, including
                // on filesystems where File.renameTo refuses to replace an existing target.
                if (!temp.renameTo(file)) {
                    check(Build.VERSION.SDK_INT >= 26 && file.isFile) { "封面保存失败" }
                    Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING)
                }
            } finally { temp.delete() }
        }
        return Uri.fromFile(file).toString()
    }

    /** Reopening a library-only edit and enabling file writes must also transfer
     * the user's previous art and lyric changes. Null leaves original tags alone;
     * an explicit empty lyric clears the edited field. */
    fun forAudioFile(context: Context, record: LocalTrackRecord, fields: LocalMetadataPayload): LocalMetadataPayload {
        val tags = if (fields.lyrics == null && record.lyricsEdited)
            fields.copy(lyrics = record.cachedLyrics?.editableLyrics().orEmpty()) else fields
        if (tags.artworkBytes != null || !record.artworkEdited) return tags
        val uri = record.artworkUri?.let(Uri::parse) ?: return tags
        // Always reconstruct the destination under our private directory. The path
        // string is only a source of the filename and may contain escaped separators.
        val name = uri.schemeSpecificPart?.let { File(it).name } ?: return tags
        if (uri.scheme != "file" || !managed.matches(name)) return tags
        val file = File(context.filesDir, name)
        if (uri != Uri.fromFile(file)) return tags
        check(file.isFile && file.canonicalFile.parentFile == context.filesDir.canonicalFile &&
            file.length() in 3L..MAX_COVER.toLong()) { "已编辑的封面无法读取，请重新选择图片" }
        val bytes = file.inputStream().use { it.limitedBytes(MAX_COVER) }
        check(name == fileName(bytes)) { "本地封面有变化，请重新选择图片" }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        check(size.outMimeType == "image/jpeg" && size.outHeight > 0 && size.outWidth > 0) {
            "已编辑的封面不可用，请重新选择图片"
        }
        return tags.copy(artworkBytes = bytes, width = size.outWidth, height = size.outHeight)
    }
}
