package com.lladlam.melox.core.provider.local

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** The backup lives on private persistent storage until the entire destination was read back.
 * Only one block of the recording is held in memory. input and output may share a file offset. */
internal object TagReplacement {
    private const val BLOCK = 128 * 1024

    fun replace(
        input: FileChannel,
        output: FileChannel,
        backup: File,
        payload: LocalMetadataPayload,
        expectedBytes: Long,
        beforeCommit: () -> Unit = {},
        afterWrite: () -> Unit = {},
        afterVerified: () -> Unit = {},
    ) {
        require(!backup.exists()) { "上次写入未完成，请先恢复原文件" }
        val size = input.size()
        require(size > 4L && (expectedBytes <= 0 || expectedBytes == size)) { "音频已改变，请重新扫描曲库" }
        val directory = requireNotNull(backup.absoluteFile.parentFile) { "备份目录不可用" }
        require(directory.usableSpace > size + 16L * 1024 * 1024) { "可用空间不足，无法建立安全备份" }
        val temporary = File(directory, backup.name + ".part")
        val plan: TagPlan
        try {
            temporary.outputStream().use {
                input.position(0)
                copy(input, it.channel, size)
                it.fd.sync()
            }
            plan = temporary.inputStream().buffered().use { LocalTagCodec.plan(it, payload) }
            require(plan.audioOffset in 0 until size)
            check(matches(input, temporary, null)) { "备份校验失败，原文件未修改" }
            beforeCommit()
            check(temporary.renameTo(backup)) { "建立备份失败，原文件未修改" }
        } finally {
            temporary.delete()
        }
        try {
            commit(output, backup, plan)
            afterWrite()
            check(matches(input, backup, plan)) { "音频回读校验失败" }
            // Preserve the original until the companion catalog write is durable.
            afterVerified()
        } catch (error: Exception) {
            try {
                if (!matches(input, backup, null)) {
                    commit(output, backup, null)
                    check(matches(input, backup, null))
                }
            } catch (rollback: Exception) {
                error.addSuppressed(rollback)
                throw IOException("写入未完成，已保留原文件备份，请重新打开编辑页恢复", error)
            }
            backup.delete()
            throw IOException("写入失败，原文件已恢复", error)
        }
        check(backup.delete()) { "音频已写入，清理备份失败" }
    }

    fun restore(input: FileChannel, output: FileChannel, backup: File) {
        require(backup.isFile && backup.length() > 4)
        commit(output, backup, null)
        check(matches(input, backup, null)) { "恢复校验失败，已保留备份" }
        check(backup.delete())
    }

    private fun copy(input: FileChannel, output: FileChannel, size: Long) {
        val buffer = ByteBuffer.allocate(BLOCK)
        var count = size
        while (count > 0) {
            buffer.clear()
            buffer.limit(minOf(BLOCK.toLong(), count).toInt())
            val n = input.read(buffer)
            if (n <= 0) throw IOException("音频读取不完整")
            count -= n
            buffer.flip()
            write(output, buffer)
        }
    }

    private fun write(output: FileChannel, buffer: ByteBuffer) {
        while (buffer.hasRemaining()) if (output.write(buffer) <= 0) throw IOException("无法写入音频")
    }

    private fun commit(output: FileChannel, original: File, plan: TagPlan?) {
        output.position(0)
        if (plan != null) write(output, ByteBuffer.wrap(plan.header))
        original.inputStream().use { file ->
            val offset = plan?.audioOffset ?: 0L
            file.channel.position(offset)
            copy(file.channel, output, original.length() - offset)
        }
        output.truncate(output.position())
        output.force(true)
    }

    private fun matches(input: FileChannel, original: File, plan: TagPlan?): Boolean {
        val offset = plan?.audioOffset ?: 0L
        val header = plan?.header
        if (input.size() != original.length() - offset + (header?.size ?: 0)) return false
        input.position(0)
        val actual = ByteBuffer.allocate(BLOCK)
        fun match(bytes: ByteArray, length: Int): Boolean {
            var pos = 0
            while (pos < length) {
                actual.clear()
                actual.limit(minOf(BLOCK, length - pos))
                val read = input.read(actual)
                if (read <= 0) return false
                actual.flip()
                if (actual != ByteBuffer.wrap(bytes, pos, read)) return false
                pos += read
            }
            return true
        }
        if (header != null && !match(header, header.size)) return false
        original.inputStream().use { file ->
            file.channel.position(offset)
            val expected = ByteArray(BLOCK)
            while (true) {
                val count = file.read(expected)
                if (count < 0) return input.position() == input.size()
                if (!match(expected, count)) return false
            }
        }
    }
}
