package com.lladlam.melox.core.provider.local

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.lladlam.melox.core.lyrics.LyricFileParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.lladlam.melox.core.network.readBoundedBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.io.File

class LocalMediaScanner(
    context: Context,
    private val repository: LocalMusicRepository = LocalMusicRepository(context),
) {
    private val context = context.applicationContext
    private companion object {
        val scanLock = Mutex()
        val artworkScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var extraction: Job? = null
        var lastSuccess: Long? = null
    }

    suspend fun scanAll(background: Boolean = false): List<LocalTrackRecord> = withContext(Dispatchers.IO) {
        scanLock.withLock {
            val now = android.os.SystemClock.elapsedRealtime()
            if (background && lastSuccess?.let { now - it in 0L..300_000L } == true)
                return@withLock repository.tracks()

            val roots = repository.scanRoots().map { it.uri }
            val permission = if (android.os.Build.VERSION.SDK_INT >= 33)
                android.Manifest.permission.READ_MEDIA_AUDIO else android.Manifest.permission.READ_EXTERNAL_STORAGE
            val canRead = context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (background && !canRead && roots.isEmpty()) return@withLock repository.tracks()
            val atStart = repository.tracks()
            val scans = (listOf<String?>(null) + roots).scanMap(2) { root ->
                val files = try {
                    if (root != null) {
                        val tree = Uri.parse(root)
                        scanTree(tree, tree)
                    } else if (canRead) scanMediaStore() else null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) { null }
                ScannedSource(root, files)
            }
            ensureActive()
            val indexed = LocalAudioTagWriter.publishScan {
                repository.transaction {
                    check(roots == repository.scanRoots().map { it.uri }) { "扫描目录已变更，请重新扫描" }
                    val previous = repository.tracks()
                    val records = mergeScannedSources(previous, scans, atStart)
                    if (scans.none { it.files != null })
                        throw java.io.IOException("没有可读取的目录，请确认音乐权限或重新选择文件夹")
                    repository.replaceTracks(records).also {
                        if (it != previous) LocalLibraryRevision.bump()
                    }
                }
            }
            if (scans.all { it.files != null || (it.root == null && !canRead) }) lastSuccess = now
            extraction?.cancelAndJoin()
            extraction = artworkScope.launch {
                try {
                    extractMissingArtwork(indexed.filter { row -> scans.any { it.root == row.sourceRootUri && it.files != null } })
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (e: Exception) { android.util.Log.w("LunoraLocal", "Artwork scan interrupted", e) }
            }
            indexed
        }
    }

    // A second encoding may have been added after the last library scan. Query only
    // this title, with the existing permission, without updating the user's library.
    internal fun otherEncodingsOf(track: LocalTrackRecord): List<LocalTrackRecord> {
        if (!track.contentUri.startsWith("content://media/")) return emptyList()
        return runCatching { scanMediaStore(track) }.getOrDefault(emptyList())
    }

    private fun scanMediaStore(match: LocalTrackRecord? = null): List<LocalTrackRecord> {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
        )
        val music = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val extra = buildList {
            add(MediaStore.Audio.Media.YEAR)
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
                add(MediaStore.MediaColumns.VOLUME_NAME)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Audio.Media.DATA)
            }
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                add(MediaStore.Audio.AudioColumns.ALBUM_ARTIST)
                add(MediaStore.Audio.AudioColumns.GENRE)
            }
        }
        val selection = if (match == null) music else
            "$music AND ${MediaStore.Audio.Media.TITLE} = ? AND ${MediaStore.Audio.Media.DURATION} BETWEEN ? AND ?"
        val args = match?.let {
            arrayOf(it.title, (it.durationMs - SameRecordingToleranceMs).toString(),
                (it.durationMs + SameRecordingToleranceMs).toString())
        }
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        // Some vendor media stores reject optional columns. Retry the original
        // projection, keeping permission and IO errors visible to scanAll.
        return try {
            queryRecords(uri, projection + extra, selection, args, null, null)
        } catch (_: IllegalArgumentException) {
            queryRecords(uri, projection, selection, args, null, null)
        } catch (_: android.database.sqlite.SQLiteException) {
            queryRecords(uri, projection, selection, args, null, null)
        }
    }

    private suspend fun scanTree(treeUri: Uri, documentUri: Uri, depth: Int = 0,
        visited: MutableSet<String> = mutableSetOf(), directoryName: String? = null,
    ): List<LocalTrackRecord> = coroutineScope {
        if (depth > 8) return@coroutineScope emptyList()
        val documentId = if (depth == 0) {
            DocumentsContract.getTreeDocumentId(treeUri)
        } else {
            DocumentsContract.getDocumentId(documentUri)
        }
        ensureActive()
        if (!visited.add(documentId)) return@coroutineScope emptyList()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val directories = mutableListOf<Pair<Uri, String>>()
        val parentKey = localIndexDigest("tree:${treeUri.authority}/$documentId")
        val parentTitle = directoryName?.trim()?.takeIf(String::isNotEmpty)
            ?: documentId.substringAfterLast('/').substringAfterLast(':').trim()
                .takeIf { treeUri.authority == "com.android.externalstorage.documents" && it.isNotBlank() }
            ?: "授权的音乐目录"
        val files = mutableListOf<DocumentAudio>()
        val lyricFiles = mutableListOf<Pair<Uri, String>>()
        val children = context.contentResolver.query(childrenUri, projection, null, null, null)
            ?: throw java.io.IOException("音乐目录读取失败")
        children.use { cursor ->
            while (cursor.moveToNext()) {
                ensureActive()
                val childId = cursor.string(projection, DocumentsContract.Document.COLUMN_DOCUMENT_ID) ?: continue
                val name = cursor.string(projection, DocumentsContract.Document.COLUMN_DISPLAY_NAME).orEmpty()
                val mime = cursor.string(projection, DocumentsContract.Document.COLUMN_MIME_TYPE).orEmpty()
                val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    directories += childUri to name
                } else if (isAudio(name, mime)) {
                    files += DocumentAudio(
                        childUri, name, mime,
                        cursor.long(projection, DocumentsContract.Document.COLUMN_SIZE),
                        cursor.long(projection, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                    )
                } else if (name.substringAfterLast('.', "").lowercase() in setOf("lrc", "krc", "qrc", "ttml", "lys", "lyl", "txt")) {
                    lyricFiles += childUri to name
                }
            }
        }
        val byName = lyricFiles.groupBy { (_, name) -> name.substringBeforeLast('.').lowercase() }
        val current = files.scanMap(2) { (uri, name, mime, size, modified) ->
            val record = readMetadata(uri, name, mime, treeUri.toString(), size, modified) ?: return@scanMap null
            val lyrics = byName[name.substringBeforeLast('.').lowercase()].orEmpty().asSequence()
                .mapNotNull { (lyricUri, _) ->
                    try {
                        context.contentResolver.openInputStream(lyricUri)?.use {
                            LyricFileParser.parse(it.readBoundedBytes(4 * 1024 * 1024))
                        }?.takeIf { it.lines.isNotEmpty() }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                }
                .maxByOrNull { document ->
                    document.lines.count { it.syllables.isNotEmpty() } * 100 + document.lines.size
                }
            record.copy(cachedLyrics = lyrics, folderKey = parentKey, folderName = parentTitle)
        }
        // Visit children with a bounded depth. No job tree proportional to all files or directories.
        buildList {
            addAll(current)
            for ((child, title) in directories) {
                ensureActive()
                addAll(scanTree(treeUri, child, depth + 1, visited, title))
            }
        }
    }

    private fun queryRecords(
        uri: Uri,
        projection: Array<String>,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
        rootUri: String?,
    ): List<LocalTrackRecord> {
        val result = mutableListOf<LocalTrackRecord>()
        val rows = context.contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)
            ?: throw java.io.IOException("系统音乐索引暂时不可用")
        val parentKeys = hashMapOf<String, String>()
        rows.use { cursor ->
            val folderColumn = cursor.getColumnIndex(
                if (android.os.Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH
                else @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA
            )
            val volumeColumn = if (android.os.Build.VERSION.SDK_INT >= 29)
                cursor.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME) else -1
            val artistColumn = if (android.os.Build.VERSION.SDK_INT >= 30)
                cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM_ARTIST) else -1
            val genreColumn = if (android.os.Build.VERSION.SDK_INT >= 30)
                cursor.getColumnIndex(MediaStore.Audio.AudioColumns.GENRE) else -1
            fun value(index: Int) = if (index < 0) null else cursor.getString(index)?.trim()
                ?.takeUnless { it.isEmpty() || it == "<unknown>" }
            while (cursor.moveToNext()) {
                val dir = value(folderColumn)?.let {
                    if (android.os.Build.VERSION.SDK_INT >= 29) it.trimEnd('/')
                    else it.substringBeforeLast('/', "")
                }?.takeIf(String::isNotBlank)
                val key = dir?.let {
                    val identity = "media:${value(volumeColumn).orEmpty()}/$it"
                    parentKeys.getOrPut(identity) { localIndexDigest(identity) }
                }
                val id = cursor.string(projection, MediaStore.Audio.Media._ID) ?: continue
                val contentUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.buildUpon().appendPath(id).build()
                val name = cursor.string(projection, MediaStore.Audio.Media.DISPLAY_NAME).orEmpty()
                result += LocalTrackRecord(
                    fileKey = localFileKey(contentUri.toString()),
                    contentUri = contentUri.toString(),
                    displayName = name,
                    title = cursor.string(projection, MediaStore.Audio.Media.TITLE).orEmpty().ifBlank { name.substringBeforeLast('.') },
                    artist = cursor.string(projection, MediaStore.Audio.Media.ARTIST).orEmpty().ifBlank { "未知歌手" },
                    album = cursor.string(projection, MediaStore.Audio.Media.ALBUM).orEmpty(),
                    durationMs = cursor.long(projection, MediaStore.Audio.Media.DURATION),
                    mimeType = cursor.string(projection, MediaStore.Audio.Media.MIME_TYPE),
                    sizeBytes = cursor.long(projection, MediaStore.Audio.Media.SIZE),
                    lastModifiedMs = cursor.long(projection, MediaStore.Audio.Media.DATE_MODIFIED) * 1_000L,
                    sourceRootUri = rootUri,
                    folderName = dir?.substringAfterLast('/'), folderKey = key,
                    year = cursor.string(projection, MediaStore.Audio.Media.YEAR)
                        ?.takeIf { (it.toIntOrNull() ?: 0) in 1..9999 },
                    albumArtist = value(artistColumn), genre = value(genreColumn),
                    artworkUri = null,
                )
            }
        }
        return result
    }

    private data class DocumentAudio(val uri: Uri, val name: String, val mime: String, val size: Long, val modified: Long)

    private fun readMetadata(uri: Uri, displayName: String, mimeType: String, rootUri: String,
        sizeBytes: Long, lastModifiedMs: Long): LocalTrackRecord? {
        val retriever = MediaMetadataRetriever()
        return runCatching {
            retriever.setDataSource(context, uri)
            LocalTrackRecord(
                fileKey = localFileKey(uri.toString()),
                contentUri = uri.toString(),
                displayName = displayName,
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf(String::isNotBlank) ?: displayName.substringBeforeLast('.'),
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf(String::isNotBlank) ?: "未知歌手",
                album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(),
                albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE),
                year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR),
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                lastModifiedMs = lastModifiedMs,
                sourceRootUri = rootUri,
                artworkUri = null,
            )
        }.getOrNull().also { runCatching { retriever.release() } }
    }

    private fun isAudio(name: String, mimeType: String): Boolean =
        mimeType.startsWith("audio/") || name.substringAfterLast('.', "").lowercase() in setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "ape", "amr")

    private suspend fun extractMissingArtwork(records: List<LocalTrackRecord>) {
        val missing = records.filter { it.artworkUri.isNullOrBlank() }
        if (missing.isEmpty()) return
        val extracted = missing.scanMap(2) { record ->
            val uri = runCatching { Uri.parse(record.contentUri) }.getOrNull() ?: return@scanMap null
            readEmbeddedArtwork(uri)?.let { record to it }
        }
        if (extracted.isNotEmpty() && repository.updateArtwork(extracted)) LocalLibraryRevision.bump()
    }

    private fun readEmbeddedArtwork(uri: Uri): String? {
        val retriever = MediaMetadataRetriever()
        return runCatching {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture?.takeIf { it.size in 1..(16 * 1024 * 1024) } ?: return@runCatching null
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
            val file = File(context.filesDir, "local-artwork-$digest.jpg")
            if (!file.isFile) {
                val temp = File.createTempFile("local-artwork-", ".tmp", context.filesDir)
                try {
                    temp.writeBytes(bytes)
                    check(temp.renameTo(file) || file.isFile)
                } finally {
                    temp.delete()
                }
            }
            Uri.fromFile(file).toString()
        }.getOrNull().also { runCatching { retriever.release() } }
    }

    private fun Cursor.string(projection: Array<String>, column: String): String? =
        getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)

    private fun Cursor.long(projection: Array<String>, column: String): Long =
        getColumnIndex(column).takeIf { it >= 0 }?.let(::getLong) ?: 0L
}
