package com.lladlam.melox.playback

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Small nonnegative ridge ranker. Coefficients and feature order are reproduced by
 * tools/train-automix.cjs. Scoring runs on the analysis worker, never on the envelope
 * timer. Inputs are normalized RMS, band fractions and onsets, not unscaled dB.
 */
internal object AutoMixSeamModel {
    private const val N = 32
    private val biasOptions = doubleArrayOf(0.0, .06, -.06, .12, -.12, .18, -.18)
    private val loopOptions = doubleArrayOf(1.0, .55, .25)
    private val differentTracks = doubleArrayOf(0.0)
    private data class Option(val plan: MeloXAutoMixPlan, val cost: Double)

    fun tune(
        plan: MeloXAutoMixPlan, tail: MeloXAutoMixTrackAnalysis, head: MeloXAutoMixTrackAnalysis,
        loop: Boolean, settings: MeloXAutoMixSettings,
    ): MeloXAutoMixPlan {
        if (!plan.performsTransition || settings.mode != MeloXAutoMixMode.Smart ||
            settings.fadeCurve != MeloXAutoMixFadeCurve.EqualPower ||
            tail.frames.size < N || head.frames.size < N) return plan
        val end = plan.outgoingStartMs + plan.durationMs
        val last = tail.frames.last().timeMs
        if (end > last + 500L || head.frames.first().timeMs > plan.incomingStartMs + 250L) return plan
        val lengths = linkedSetOf(plan.durationMs)
        if (loop) {
            // Try alternative whole-beat overlaps around the same audible endpoint.
            // Without reliable beats, compare several lengths instead of forcing 3s.
            val max = minOf(settings.fixedDurationMs, 6_000L, (end - plan.incomingStartMs) / 4)
            val min = minOf(max, maxOf(2_500L, plan.durationMs * 2 / 3))
            if (tail.confidence >= settings.minimumConfidence && tail.bpm in 50.0..220.0) {
                val phase = tail.beatTimesMs.firstOrNull { it >= plan.incomingStartMs }?.minus(plan.incomingStartMs)
                if (phase != null && phase <= min / 2) {
                    tail.beatTimesMs.asSequence().map { end - it + phase }.filter { it in min..max }
                        .take(16).forEach { lengths.add(it) }
                }
            } else {
                for (ms in min..max step 500L) lengths.add(ms)
            }
        }
        var best: Option? = null
        for (length in lengths) {
            if (length < MeloXAutoMixPlanner.MIN_DURATION_MS || length > head.frames.last().timeMs - plan.incomingStartMs) continue
            val option = evaluate(plan.copy(outgoingStartMs = end - length, durationMs = length), tail, head, loop)
                ?: continue
            // Prefer the original beat-aligned length when the audio scores are close.
            val cost = option.cost + .021 * abs(length - plan.durationMs) / plan.durationMs
            if (cost < (best?.cost ?: Double.POSITIVE_INFINITY)) best = option.copy(cost = cost)
        }
        return best?.plan ?: plan
    }

    // Integral of the smoothstep tempo ramp used by the deck. At p=1 the
    // consumed content equals the overlap times the average endpoint rate.
    internal fun offset(length: Long, from: Float, to: Float, p: Double): Long =
        (length * (p * from + (to - from) * p * p * p * (1.0 - .5 * p))).toLong()

    private fun evaluate(plan: MeloXAutoMixPlan, a: MeloXAutoMixTrackAnalysis,
        b: MeloXAutoMixTrackAnalysis, loop: Boolean): Option? {
        val left = Array(N + 1) { i ->
            a.frameAt(plan.outgoingStartMs + offset(plan.durationMs, 1f, plan.outgoingEndRate, i.toDouble() / N))
                ?: return null
        }
        val right = Array(N + 1) { i ->
            b.frameAt(plan.incomingStartMs + offset(plan.durationMs, plan.incomingStartRate, 1f, i.toDouble() / N))
                ?: return null
        }
        val begin = (0..3).sumOf { left[it].energy.toDouble() } / 4
        val finish = (N - 3..N).sumOf { right[it].energy.toDouble() } / 4
        if (maxOf(begin, finish) < .03) return null
        var best = Double.POSITIVE_INFINITY
        var chosen = plan
        for (rho in if (loop) loopOptions else differentTracks) for (bias in biasOptions) {
            var error = 0.0
            var dip = 0.0
            var step = 0.0
            var bass = 0.0
            var body = 0.0
            var hit = 0.0
            var over = 0.0
            var last = 0.0
            for (i in 0..N) {
                val p = i.toDouble() / N
                val gains = AutoMixContinuity.gains(p, MeloXAutoMixFadeCurve.EqualPower, loop, bias, rho)
                val l = left[i]
                val r = right[i]
                val u = l.energy.toDouble() * gains.outgoing
                val v = r.energy.toDouble() * gains.incoming
                val target = begin + (finish - begin) * p
                val rms = sqrt(u * u + v * v)
                error += abs(rms - target)
                dip = maxOf(dip, target - rms)
                if (i != 0) step += abs(rms - last)
                last = rms
                bass += min(l.lowRatio * u, r.lowRatio * v)
                body += min(l.midRatio * u, r.midRatio * v)
                hit += min(l.onset * u, r.onset * v)
                over += maxOf(0.0, u + v - .78)
            }
            val cost = (.975812 * error + .537193 * bass + .489141 * body + .074546 * hit +
                .391142 * over) / (N + 1) + .165389 * dip + .545960 * step / N + .35 * bias * bias
            if (cost < best) {
                best = cost
                chosen = plan.copy(fadeBias = bias, loopCoherence = rho, usedSmartAnalysis = true)
            }
        }
        return Option(chosen, best)
    }
}
