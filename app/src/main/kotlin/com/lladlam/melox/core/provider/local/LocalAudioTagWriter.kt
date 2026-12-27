package com.lladlam.melox.core.provider.local

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.system.Os
import com.lladlam.melox.core.lyrics.LyricsDocument
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class TagWritePermission(val request: IntentSender) : Exception("需要系统授权修改这首歌曲")

internal object LocalAudioTagWriter {
    private val edits = Mutex()

    // Enumeration stays parallel with editing. A scan must never publish the file's
    // transient size or timestamp between truncating the audio and updating the index.
    suspend fun <T> publishScan(block: () -> T): T = edits.withLock { block() }

    fun supports(record: LocalTrackRecord) = record.displayName.substringAfterLast('.').lowercase() in
        setOf("flac", "mp3") || record.mimeType?.lowercase() in setOf("audio/mpeg", "audio/flac", "audio/x-flac")

    private fun backup(context: Context, record: LocalTrackRecord): File {
        val name = MessageDigest.getInstance("SHA-256").digest(record.contentUri.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(context.noBackupFilesDir, "original-$name.audio")
    }

    fun needsRecovery(context: Context, record: LocalTrackRecord) = backup(context, record).isFile

    fun readExtras(context: Context, record: LocalTrackRecord): List<String> {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(context, Uri.parse(record.contentUri))
            listOf(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST, MediaMetadataRetriever.METADATA_KEY_GENRE,
                MediaMetadataRetriever.METADATA_KEY_YEAR).map { reader.extractMetadata(it).orEmpty() }
        } finally { reader.release() }
    }

    private fun open(context: Context, uri: Uri): ParcelFileDescriptor {
        require(uri.scheme == "content") { "不支持写入此位置，仍可仅存曲库" }
        try {
            return context.contentResolver.openFileDescriptor(uri, "rw") ?: throw IOException("设备不支持文件读写")
        } catch (denied: SecurityException) {
            val sender = when {
                Build.VERSION.SDK_INT >= 30 && uri.authority == MediaStore.AUTHORITY ->
                    MediaStore.createWriteRequest(context.contentResolver, listOf(uri)).intentSender
                Build.VERSION.SDK_INT >= 29 && denied is RecoverableSecurityException ->
                    denied.userAction.actionIntent.intentSender
                else -> throw IOException("没有歌曲写入权限，可仅存曲库或重新授权音乐目录")
            }
            throw TagWritePermission(sender)
        }
    }

    // The critical section must complete even if the editor is closed or the window is recreated.
    suspend fun save(
        context: Context, record: LocalTrackRecord, payload: LocalMetadataPayload, artworkUri: String?,
        document: LyricsDocument?, lyricsChanged: Boolean, match: Long?, writeFile: Boolean, recover: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        edits.withLock {
            val repository = LocalMusicRepository(app)
            fun checkVersion() {
                check(repository.track(record.fileKey)?.sameEditVersion(record) == true) { "歌曲已更改，请重开编辑页" }
            }
            checkVersion()
            withContext(NonCancellable) {
                var updated: LocalTrackRecord? = null
                fun saveIndex(bytes: Long, modified: Long) {
                    updated = checkNotNull(repository.applyEdit(
                        record, payload, artworkUri, document, lyricsChanged, match, bytes, modified,
                    )) { "曲库已变更，请重新打开后保存" }
                }
                if (writeFile || recover) {
                    check(record.fileKey != LocalLibraryRevision.activeFile) { "播放器正在使用此文件。可先仅存曲库，切到其他歌曲后再写文件" }
                    val original = backup(app, record)
                    require(recover || supports(record))
                    val tags = if (recover) payload else LocalArtworkStore.forAudioFile(app, record, payload)
                    open(app, Uri.parse(record.contentUri)).use { file ->
                        val fd = file.fileDescriptor
                        val stat = Os.fstat(fd)
                        if (!recover) require(record.matchesStorage(stat.st_size, stat.st_mtime)) {
                            "文件大小或修改时间已改变，请重新扫描后再编辑"
                        }
                        require(android.system.OsConstants.S_ISREG(stat.st_mode)) { "仅支持可随机读写的本地文件" }
                        ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd)).use { input ->
                            ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(fd)).use { output ->
                                if (recover) TagReplacement.restore(input.channel, output.channel, original)
                                else TagReplacement.replace(input.channel, output.channel, original, tags, record.sizeBytes, beforeCommit = {
                                    checkVersion()
                                    check(record.fileKey != LocalLibraryRevision.activeFile) { "播放器正在使用此文件" }
                                    val current = Os.fstat(fd)
                                    check(stat.st_size == current.st_size && stat.st_mtime == current.st_mtime) {
                                        "音频已改变，取消保存"
                                    }
                                }, afterVerified = {
                                    val saved = Os.fstat(fd)
                                    saveIndex(saved.st_size, saved.st_mtime * 1_000)
                                })
                            }
                        }
                    }
                } else {
                    saveIndex(record.sizeBytes, record.lastModifiedMs)
                }
                updated?.let {
                    LocalLibraryRevision.edits.emit(it)
                    com.lladlam.melox.playback.PlaybackHistory.localMetadataChanged()
                }
                LocalLibraryRevision.bump()
            }
        }
    }
}
