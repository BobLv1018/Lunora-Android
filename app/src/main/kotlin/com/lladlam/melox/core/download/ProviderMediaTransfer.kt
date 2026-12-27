package com.lladlam.melox.core.download

import java.io.File
import java.io.InputStream
import java.io.InterruptedIOException
import okhttp3.Response

/** Native providers return complete files. Plugin range/resume requests have a different contract. */
internal object ProviderMediaTransfer {
    fun copyResponse(response: Response, target: File, budget: Long, active: () -> Boolean) {
        val body = response.body
        val type = body.contentType()
        check(response.isSuccessful && response.code != 204 && response.code != 205) { "DOWNLOAD_FAILED" }
        check(type?.subtype !in setOf("html", "json", "xml", "problem+json", "vnd.apple.mpegurl", "x-mpegurl")) {
            "DOWNLOAD_FAILED"
        }
        val prefix = response.peekBody(128).string().trimStart().lowercase()
        check(!prefix.startsWith("<!doctype html") && !prefix.startsWith("<html") &&
            !prefix.startsWith("<?xml") && !prefix.startsWith("#extm3u") && !prefix.startsWith("{\"")) {
            "DOWNLOAD_FAILED"
        }
        val length = body.contentLength()
        if (response.code == 206) {
            // A full-range response is valid but never save just the beginning of a track as complete.
            check(length > 0 && response.header("Content-Range") == "bytes 0-${length - 1}/$length") {
                "DOWNLOAD_FAILED"
            }
        }
        copyStream(body.byteStream(), target, length, budget, active)
    }

    fun copyStream(input: InputStream, target: File, length: Long, budget: Long, active: () -> Boolean) {
        check(length != 0L) { "DOWNLOAD_FAILED" }
        check(budget > 0L && length <= budget) { "DOWNLOAD_STAGING_FULL" }
        val buffer = ByteArray(32 * 1024)
        fun ensureCurrent() {
            if (!active() || Thread.currentThread().isInterrupted) throw InterruptedIOException("download cancelled")
        }
        // The existing index never sees a partial file. Only this download owns the staging name.
        val staging = File(target.parentFile, target.name + ".transfer")
        try {
            staging.outputStream().buffered().use { output ->
                var total = 0L
                while (true) {
                    ensureCurrent()
                    val count = input.read(buffer)
                    if (count == -1) break
                    check(count > 0) { "DOWNLOAD_FAILED" }
                    check(count <= budget - total) { "DOWNLOAD_STAGING_FULL" }
                    total += count
                    output.write(buffer, 0, count)
                }
                check(total > 0 && (length < 0 || total == length)) { "DOWNLOAD_FAILED" }
            }
            ensureCurrent()
            check(staging.renameTo(target)) { "PERSISTENCE_FAILED" }
        } finally {
            if (staging.exists()) staging.delete()
        }
    }
}
