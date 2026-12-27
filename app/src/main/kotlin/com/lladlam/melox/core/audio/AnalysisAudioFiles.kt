package com.lladlam.melox.core.audio

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A reader owns a reference until decoding finishes, including on cancellation. */
internal class AnalysisAudio internal constructor(
    val file: File,
    val identity: String,
    private val release: () -> Unit,
) : Closeable {
    private val closed = AtomicBoolean()
    override fun close() {
        if (closed.compareAndSet(false, true)) release()
    }
}

/** Shared by AutoMix, playlist analysis and AutoSync, including overlapping service lifetimes. */
internal object AnalysisAudioFiles {
    private class Entry {
        val writer = Mutex()
        var readers = 0
        var complete: File? = null
    }

    private val active = mutableMapOf<Pair<File, String>, Entry>()

    // Use separate length-prefixed fields because media ids and URLs can contain separators.
    fun identity(vararg parts: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for (part in parts) {
            val bytes = part.toByteArray()
            digest.update(bytes.size.toString().toByteArray())
            digest.update(':'.code.toByte())
            digest.update(bytes)
        }
        return java.math.BigInteger(1, digest.digest()).toString(16).padStart(64, '0')
    }

    suspend fun acquire(directory: File, key: String, write: suspend (File) -> Unit): AnalysisAudio {
        currentCoroutineContext().ensureActive()
        val id = directory to key
        val entry = synchronized(active) {
            active.getOrPut(id) { Entry() }.also { it.readers++ }
        }
        fun release() {
            val discard = synchronized(active) {
                if (--entry.readers == 0) {
                    active.remove(id)
                    entry.complete
                } else null
            }
            discard?.delete()
        }
        try {
            val audio = entry.writer.withLock {
                entry.complete?.let { return@withLock it }
                check(directory.isDirectory || directory.mkdirs() || directory.isDirectory) {
                    "无法创建音频分析缓存"
                }
                // A unique file avoids the last old reader unlinking the next copy.
                val tmp = File.createTempFile("analysis-", ".media", directory)
                try {
                    write(tmp)
                    currentCoroutineContext().ensureActive()
                    if (tmp.length() == 0L) throw IOException("音频源为空")
                    entry.complete = tmp
                    tmp
                } finally {
                    if (entry.complete == null) tmp.delete()
                }
            }
            currentCoroutineContext().ensureActive()
            return AnalysisAudio(audio, key, ::release)
        } catch (failure: Throwable) {
            release()
            throw failure
        }
    }

    /** Called on IO. This directory also contains PCM windows in use by the decoder. */
    fun clearIdle(directory: File): Boolean = synchronized(active) {
        if (active.keys.any { it.first == directory }) return false
        if (!directory.exists()) return true
        val files = directory.listFiles() ?: return false
        var success = true
        for (file in files) {
            if (file.isFile && file.extension in setOf("part", "media", "tmp")) {
                if (!file.delete() && file.exists()) success = false
            }
        }
        success
    }
}
