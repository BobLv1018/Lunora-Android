package com.lladlam.melox.core.recognition

import android.content.Context
import android.net.Uri
import com.lladlam.melox.core.music.provider.MeloXLegacyUiBridge
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.core.provider.local.LocalTrackRecord
import com.lladlam.melox.core.provider.local.localTrackTitle
import com.lladlam.melox.core.provider.local.toMusicTrack
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One compact template per audio file, outside backups and scoped to this installation.
 * A changed snapshot cannot match an old template, even before the next training run. */
internal class LocalRecognitionModel(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.noBackupFilesDir, "song-recognition-v1")
    private val library = LocalMusicRepository(app)

    data class Progress(val total: Int, val trained: Int, val skipped: Int = 0, val title: String = "")

    private fun LocalTrackRecord.file(): File {
        val identity = listOf(fileKey, contentUri, sizeBytes, lastModifiedMs, durationMs).joinToString("\u0000")
        return File(root, UUID.nameUUIDFromBytes(identity.toByteArray()).toString() + ".model")
    }

    private fun File.validSize() = length() in 200L..(AcousticModel.MaxFrames * 8L) && length() % 8 == 0L

    suspend fun progress() = withContext(Dispatchers.IO) {
        val tracks = library.tracks()
        Progress(tracks.size, if (root.exists()) tracks.count { it.file().validSize() } else 0)
    }

    suspend fun train(report: suspend (Progress) -> Unit) = withContext(Dispatchers.IO) {
        mutation.withLock {
            if (!root.isDirectory && !root.mkdirs()) throw IOException("无法创建本机模型目录")
            val tracks = library.tracks()
            val targets = tracks.associateBy { it.file() }
            root.listFiles()?.filter { it.extension in setOf("model", "part") && it !in targets }?.forEach { it.delete() }
            val pending = targets.filterKeys { !it.validSize() }
            var trained = targets.size - pending.size
            var skipped = 0
            val job = coroutineContext
            for ((file, track) in pending) {
                job.ensureActive()
                report(Progress(tracks.size, trained, skipped, track.localTrackTitle()))
                val frames = try {
                    val pcm = LocalAudioSegmentExtractor.extract(
                        app, Uri.parse(track.contentUri), track.durationMs,
                        AcousticModel.MaxSeconds * 1000L, segmentStartMs = 0L,
                    )
                    AcousticModel.train(pcm) { job.ensureActive() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null // Revoked access, unsupported codecs and unreadable files are per-song failures.
                }
                job.ensureActive()
                if (frames == null || library.track(track.fileKey)?.matchesFileSnapshot(track) != true) {
                    skipped++
                    continue
                }
                val bytes = ByteBuffer.allocate(frames.size * 8)
                bytes.asLongBuffer().put(frames)
                val temp = File(root, file.name + ".part")
                try {
                    temp.writeBytes(bytes.array())
                    if (!temp.renameTo(file)) throw IOException("无法保存本机识曲模型，请检查存储空间")
                    trained++
                } finally {
                    temp.delete()
                }
            }
            Progress(tracks.size, trained, skipped)
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        mutation.withLock {
            root.listFiles()?.filter { it.extension in setOf("model", "part") }?.forEach {
                if (!it.delete() && it.exists()) throw IOException("部分识曲模型未能清除")
            }
        }
    }

    suspend fun identify(samples: FloatArray): SongRecognitionResult? = withContext(Dispatchers.IO) {
        if (!root.isDirectory) return@withContext null
        val candidates = root.list()?.toHashSet().orEmpty()
        if (candidates.isEmpty()) return@withContext null
        val query = AcousticModel.features(samples)
        var best: AcousticModel.Hit? = null
        var second: AcousticModel.Hit? = null
        var track: LocalTrackRecord? = null
        for (entry in library.tracks()) {
            ensureActive()
            val file = entry.file()
            if (file.name !in candidates || !file.validSize()) continue
            val bytes = try { file.readBytes() } catch (_: IOException) { continue }
            val reference = LongArray(bytes.size / 8)
            ByteBuffer.wrap(bytes).asLongBuffer().get(reference)
            val hit = AcousticModel.best(reference, query) ?: continue
            if (best == null || hit.error < best.error) {
                second = best
                best = hit
                track = entry
            } else if (second == null || hit.error < second.error) {
                second = hit
            }
        }
        if (track == null || best == null || !AcousticModel.confident(best, second)) return@withContext null
        val current = library.track(track.fileKey) ?: return@withContext null
        if (!current.matchesFileSnapshot(track) || !current.file().exists()) return@withContext null
        SongRecognitionResult(MeloXLegacyUiBridge.track(current.toMusicTrack()), best.offsetMs)
    }

    private companion object {
        val mutation = Mutex()
    }
}
