package com.lladlam.melox.core.recognition

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A compact, frame-aligned classifier for recordings in the user's library.
 * Each label owns a sequence of binary spectral contrasts and a learned reliability
 * mask. Each Long holds 32 comparisons (low) and 32 informative bits (high).
 * Training and inference take mono PCM at 8 kHz. No audio is persisted.
 */
internal object AcousticModel {
    private const val Window = 1024
    private const val Hop = 512
    const val FrameMs = 64L
    const val MaxSeconds = 600
    const val MaxFrames = MaxSeconds * 8000 / Hop
    private val hann = FloatArray(Window) { (.5 - .5 * cos(2 * PI * it / Window)).toFloat() }
    private val cosine = FloatArray(Window / 2) { cos(2 * PI * it / Window).toFloat() }
    private val sine = FloatArray(Window / 2) { -sin(2 * PI * it / Window).toFloat() }
    private val reversed = IntArray(Window) { Integer.reverse(it) ushr 22 }
    // 33 non-overlapping bands from 125 Hz to ~3.6 kHz.
    private val edges = IntArray(34) { (16 * 29.0.pow(it / 33.0)).roundToInt() }

    fun features(pcm: FloatArray, checkActive: () -> Unit = {}): LongArray {
        if (pcm.size < Window) return LongArray(0)
        val re = FloatArray(Window)
        val im = FloatArray(Window)
        val power = FloatArray(33)
        return LongArray(1 + (pcm.size - Window) / Hop) { frame ->
            if (frame % 64 == 0) checkActive()
            for (i in 0 until Window) re[reversed[i]] = pcm[frame * Hop + i] * hann[i]
            im.fill(0f)
            var half = 1
            while (half < Window) {
                val stride = Window / (2 * half)
                for (base in 0 until Window step (2 * half)) {
                    for (k in 0 until half) {
                        val a = base + k
                        val b = a + half
                        val c = cosine[k * stride]
                        val s = sine[k * stride]
                        val x = c * re[b] - s * im[b]
                        val y = s * re[b] + c * im[b]
                        re[b] = re[a] - x
                        im[b] = im[a] - y
                        re[a] += x
                        im[a] += y
                    }
                }
                half *= 2
            }
            var peak = 0f
            for (band in power.indices) {
                var sum = 0f
                for (bin in edges[band] until edges[band + 1]) {
                    sum += re[bin] * re[bin] + im[bin] * im[bin]
                }
                power[band] = sum / (edges[band + 1] - edges[band])
                peak = maxOf(peak, power[band])
            }
            var signature = 0
            var mask = 0
            if (peak > 1e-5f) {
                for (i in 0 until 32) {
                    val a = power[i]
                    val b = power[i + 1]
                    if (a > b) signature = signature or (1 shl i)
                    if (a + b > peak * .0007f && abs(a - b) > .25f * (a + b)) {
                        mask = mask or (1 shl i)
                    }
                }
            }
            (mask.toLong() shl 32) or (signature.toLong() and 0xffffffffL)
        }
    }

    private fun Long.mask() = (this ushr 32).toInt()

    /**
     * Learn which comparisons are discriminative for this song. Suppress stationary
     * bands (hum, device EQ) and unstable edges that change with sub-frame alignment.
     * Keep the original signature for matching when the query has the cleaner mask.
     */
    fun train(pcm: FloatArray, checkActive: () -> Unit = {}): LongArray? {
        val frames = features(pcm, checkActive)
        val active = frames.count { it.mask().countOneBits() >= 3 }
        if (active < 30) return null
        val ones = IntArray(32)
        for (frame in frames) {
            if (frame.mask().countOneBits() < 3) continue
            for (i in ones.indices) ones[i] += (frame.toInt() ushr i) and 1
        }
        var informative = 0
        for (i in ones.indices) {
            if (min(ones[i], active - ones[i]) * 10 >= active) informative = informative or (1 shl i)
        }
        var useful = 0
        for (i in frames.indices) {
            val frame = frames[i]
            val previous = frames.getOrNull(i - 1) ?: frame
            val next = frames.getOrNull(i + 1) ?: frame
            val transient = (previous xor frame).toInt() and (next xor frame).toInt()
            val reliable = frame.mask() and informative and transient.inv()
            frames[i] = (reliable.toLong() shl 32) or (frame and 0xffffffffL)
            if (reliable.countOneBits() >= 3) useful++
        }
        return frames.takeIf { useful >= 25 }
    }

    data class Hit(val offsetMs: Long, val error: Float)

    // Compare only informative frames. Requiring a spread of evidence prevents a
    // single loud transient or an all-zero capture from matching a long silence.
    fun best(reference: LongArray, query: LongArray): Hit? {
        if (query.size < 25 || reference.size < query.size) return null
        var best = .235f
        var winner = -1
        val required = maxOf(22, query.size / 2)
        for (offset in 0..reference.size - query.size) {
            var errors = 0
            var bits = 0
            var used = 0
            // Probe every fourth frame before spending time on the rest.
            for (phase in 0..3) {
                var i = phase
                while (i < query.size) {
                    val ref = reference[offset + i]
                    val sample = query[i]
                    if (ref.mask() != 0 && sample.mask() != 0) {
                        val confidence = ref.mask() and sample.mask()
                        val mask = ref.mask()
                        val diff = (ref xor sample).toInt()
                        errors += (diff and mask).countOneBits() + (diff and confidence).countOneBits()
                        bits += mask.countOneBits() + confidence.countOneBits()
                        used++
                    }
                    i += 4
                }
                if (phase == 0 && bits > 32 && errors > bits * .35f) break
                if (phase == 3 && used >= required && bits >= required * 6 && errors < bits * best) {
                    best = errors.toFloat() / bits
                    winner = offset
                }
            }
        }
        return if (winner < 0) null else Hit(winner * FrameMs, best)
    }

    /** Reject near ties (duplicate releases, shared backing track or sample). */
    fun confident(best: Hit, runnerUp: Hit?): Boolean =
        best.error < .205f && (runnerUp == null || runnerUp.error - best.error >= .035f)
}

/** Remove DC offset and normalize without clipping. Silence must not become a loud query. */
internal fun prepareRecording(samples: FloatArray): FloatArray? {
    if (samples.isEmpty()) return null
    val mean = samples.average().toFloat()
    var energy = 0.0
    var peak = 0f
    for (sample in samples) {
        val centered = sample - mean
        energy += centered * centered
        peak = maxOf(peak, abs(centered))
    }
    val rms = sqrt(energy / samples.size).toFloat()
    if (!rms.isFinite() || rms < .00008f) return null
    val gain = min(.12f / rms, .96f / peak)
    return FloatArray(samples.size) { (samples[it] - mean) * gain }
}

/** Quiet intros, speech and impacts should not determine the retry. Count sustained
 * energy in 100 ms blocks, with a cap on each block so one click cannot win. */
internal fun activeSliceStart(pcm: FloatArray, seconds: Int): Int {
    val block = 800
    val width = seconds * 10
    require(seconds > 0 && pcm.size >= width * block)
    val prefix = DoubleArray(pcm.size / block + 1)
    for (i in 1 until prefix.size) {
        var power = 0.0
        for (n in (i - 1) * block until i * block) power += pcm[n] * pcm[n]
        prefix[i] = prefix[i - 1] + min(.15, sqrt(power / block))
    }
    return (0..prefix.lastIndex - width).maxBy { prefix[it + width] - prefix[it] } * block
}
