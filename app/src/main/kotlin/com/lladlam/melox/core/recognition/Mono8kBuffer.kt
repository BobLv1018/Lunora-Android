package com.lladlam.melox.core.recognition

import java.nio.ByteBuffer

/** Use the decoder's microsecond clock, including pre-roll after seeking.
 * Average source frames in each output interval rather than keeping the last
 * sample, which aliases high frequencies and changes the fingerprint. */
internal class Mono8kBuffer(lengthMs: Long, private val startMs: Long) {
    private val data = FloatArray(lengthMs.coerceIn(1, AcousticModel.MaxSeconds * 1000L).toInt() * 8)
    private var position = -1
    private var sum = 0f
    private var count = 0
    private var end = 0

    private fun flush() {
        if (count > 0) {
            data[position] = sum / count
            end = position + 1
            count = 0
            sum = 0f
        }
    }

    fun append(buffer: ByteBuffer, sampleRate: Int, channels: Int, timeUs: Long, floating: Boolean) {
        require(channels in 1..64 && sampleRate in 1000..768000)
        val frames = buffer.remaining() / (if (floating) 4 else 2) / channels
        val initial = (timeUs - startMs * 1000L) / 125.0
        val step = 8000.0 / sampleRate
        for (i in 0 until frames) {
            val sampleTime = initial + i * step
            if (sampleTime >= data.size) break
            var mono = 0f
            repeat(channels) { mono += if (floating) buffer.float else buffer.short / 32768f }
            if (sampleTime < 0 || !mono.isFinite()) continue
            val target = sampleTime.toInt()
            if (target < position) continue
            if (target != position) {
                flush()
                position = target
            }
            sum += mono / channels
            count++
        }
    }

    fun finish(): FloatArray {
        flush()
        return if (end == data.size) data else data.copyOf(end)
    }
}
