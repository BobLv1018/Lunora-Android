package com.lladlam.melox.core.autosync

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request

/** Resume only exact byte ranges. A mirror that ignores Range replaces the partial file. */
internal suspend fun downloadAutoSyncFile(
    client: OkHttpClient, url: String, target: File, bytes: Long, sha256: String,
    progress: (Long) -> Unit,
) {
    val transfer = client.newBuilder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
    val partial = File(target.parentFile, target.name + ".part")
    repeat(2) { attempt ->
        currentCoroutineContext().ensureActive()
        try {
            if (partial.length() >= bytes) partial.delete()
            val offset = partial.length()
            val request = Request.Builder().url(url).header("User-Agent", "MeloX-Android")
                .header("Accept-Encoding", "identity").apply {
                    if (offset > 0) header("Range", "bytes=$offset-")
                }.build()
            transfer.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    if (response.code == 416) partial.delete()
                    throw IOException("HTTP ${response.code}")
                }
                val resume = response.code == 206
                if (resume && response.header("Content-Range") != "bytes $offset-${bytes-1}/$bytes") {
                    partial.delete()
                    throw IOException("下载区间不匹配")
                }
                var written = if (resume) offset else 0L
                val length = response.body.contentLength()
                if (length >= 0 && length != bytes - written) throw IOException("文件大小不符")
                val input = response.body.byteStream()
                java.io.FileOutputStream(partial, resume).buffered(65536).use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        written += count
                        if (written > bytes) throw IOException("文件超出预期大小")
                        output.write(buffer, 0, count)
                        progress(written)
                    }
                }
                if (written != bytes) throw IOException("文件下载中断")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            partial.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            if (!digest.digest().joinToString("") { "%02x".format(it) }.equals(sha256, true)) {
                partial.delete()
                throw IOException("文件校验失败")
            }
            if (!partial.renameTo(target)) throw IOException("无法保存下载文件")
            return
        } catch (error: IOException) {
            if (attempt > 0 || partial.length() == 0L) throw error
        }
    }
}
