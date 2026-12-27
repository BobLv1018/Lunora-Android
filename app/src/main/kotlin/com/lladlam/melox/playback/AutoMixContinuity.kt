package com.lladlam.melox.playback

import androidx.media3.common.Player
import kotlin.math.abs
import kotlin.math.roundToLong

/** Media3's "next" is the manual skip destination, even with REPEAT_MODE_ONE. */
internal fun autoMixTarget(
    current: Int, count: Int, repeatMode: Int, next: Int, mixLoops: Boolean,
): Int? {
    if (current !in 0 until count) return null
    if (repeatMode == Player.REPEAT_MODE_ONE || (count == 1 && repeatMode == Player.REPEAT_MODE_ALL)) {
        return current.takeIf { mixLoops }
    }
    return next.takeIf { it in 0 until count && it != current }
        ?: 0.takeIf { repeatMode == Player.REPEAT_MODE_ALL && current == count - 1 }
}

/** All positions are media milliseconds, including at non-default playback speeds. */
internal object AutoMixContinuity {
    const val MIN_TRACK_MS = 6_000L
    const val END_RESERVE_MS = 120L
    private const val MIN_MIX = MeloXAutoMixPlanner.MIN_DURATION_MS
    private val none = MeloXAutoMixPlan(0L, 0L)

    // Repeat the recording itself. Never apply DJ tail cuts, skip a verse, or time-stretch
    // the same track against itself. Use a whole number of bars when tempo is reliable.
    fun loop(
        settings: MeloXAutoMixSettings, durationMs: Long, analysis: MeloXAutoMixTrackAnalysis? = null,
    ): MeloXAutoMixPlan {
        if (!settings.mixLoops || durationMs < MIN_TRACK_MS) return none
        val smart = settings.mode == MeloXAutoMixMode.Smart
        val audio = analysis?.takeIf {
            smart && it.firstAudibleMs in 0 until it.lastAudibleMs &&
                it.lastAudibleMs <= durationMs + 500 &&
                it.frames.lastOrNull()?.let { frame -> abs(frame.timeMs - durationMs) < 1_500 } != false
        }
        val head = if (audio != null && settings.skipQuietOpening)
            (audio.firstAudibleMs - 80L).coerceIn(0L, durationMs / 8) else 0L
        val tail = if (audio == null) 0L else
            (durationMs - audio.lastAudibleMs - 80L).coerceIn(0L, durationMs / 8)
        val span = durationMs - tail - head
        if (span < MIN_TRACK_MS) return none
        val maxOverlap = minOf(span / 4, settings.fixedDurationMs, if (smart) 6_000L else 20_000L)
        val tempo = audio?.takeIf { it.confidence >= settings.minimumConfidence && it.bpm in 50.0..220.0 }
        val overlap = if (tempo == null) {
            if (smart) minOf(maxOverlap, 3_000L) else maxOverlap
        } else {
            val barMs = 240_000.0 / tempo.bpm
            val bars = (maxOverlap / barMs).toInt().coerceIn(0, minOf(settings.transitionBars, 2))
            (barMs * bars).roundToLong().takeIf { it >= MIN_MIX } ?: maxOverlap
        }
        // Place the first incoming beat over a real outgoing beat. Keep the
        // audible endpoint fixed, adjusting the overlap by at most half a beat.
        val desired = durationMs - tail - overlap
        val beats = tempo?.beatTimesMs
        val first = beats?.firstOrNull { it >= head }
        val aligned = if (tempo == null || beats == null || first == null || first - head > overlap / 2) null else {
            val phase = first - head
            val limit = (30_000.0 / tempo.bpm).roundToLong()
            beats.asSequence().map { it - phase }
                .filter { abs(it - desired) <= limit && durationMs - tail - it in MIN_MIX..maxOverlap }
                .minByOrNull { abs(it - desired) }
        }
        val start = aligned ?: desired
        return MeloXAutoMixPlan(
            durationMs = durationMs - tail - start, incomingStartMs = head, outgoingEndOffsetMs = tail,
            outgoingStartMs = start, usedSmartAnalysis = audio != null,
        )
    }

    /** Plan against the recording length, not a shrinking "remaining" value on each poll. */
    fun between(
        settings: MeloXAutoMixSettings, durationMs: Long, incomingMs: Long,
        analyzed: MeloXAutoMixPlan?,
    ): MeloXAutoMixPlan {
        if (durationMs < MIN_TRACK_MS || incomingMs < MIN_TRACK_MS) return none
        val candidate = analyzed ?: MeloXAutoMixPlanner.plan(settings, durationMs)
        if (!candidate.performsTransition) return none
        val head = candidate.incomingStartMs
        if (head !in 0..incomingMs / 3) return between(settings, durationMs, incomingMs, null)
        val length = minOf(candidate.durationMs, durationMs / 4, (incomingMs - head) / 3)
        if (length < MIN_MIX) return none
        val start = if (candidate.usedSmartAnalysis) {
            candidate.outgoingStartMs.coerceAtLeast(durationMs / 2)
        } else {
            durationMs - length - candidate.outgoingEndOffsetMs.coerceAtMost(durationMs / 4)
        }
        if (start > durationMs - MIN_MIX && analyzed != null) return between(settings, durationMs, incomingMs, null)
        return candidate.copy(durationMs = length, outgoingStartMs = start)
    }

    // Warp the gain curve only. Moving the rate ramp too would break beat phase.
    // Coherent seams use constant-sum gain. The model can choose a less attenuated
    // curve for unrelated head/tail passages. Unmeasured loops retain peak safety.
    fun gains(progress: Double, curve: MeloXAutoMixFadeCurve, loop: Boolean,
        bias: Double = 0.0, coherence: Double = 1.0): MeloXAutoMixEnvelope.Gains {
        val p = progress.coerceIn(0.0, 1.0)
        val warped = if (curve == MeloXAutoMixFadeCurve.EqualPower)
            p + 4 * p * (1 - p) * bias.coerceIn(-.18, .18) else p
        val gains = MeloXAutoMixEnvelope.gains(warped, curve)
        if (!loop || curve != MeloXAutoMixFadeCurve.EqualPower) return gains
        val scale = kotlin.math.sqrt(1.0 + 2 * coherence.coerceIn(.25, 1.0) *
            gains.outgoing * gains.incoming).toFloat()
        return MeloXAutoMixEnvelope.Gains(gains.outgoing / scale, gains.incoming / scale)
    }

    /** Leave the native timeline intact if preparation finished too late to overlap safely. */
    fun start(plan: MeloXAutoMixPlan, positionMs: Long, durationMs: Long, speed: Float): Long {
        if (!plan.performsTransition || positionMs < plan.outgoingStartMs) return 0
        val reserve = (END_RESERVE_MS * speed.coerceAtLeast(1f)).roundToLong()
        val remaining = durationMs - positionMs - plan.outgoingEndOffsetMs
        val available = minOf(remaining, durationMs - positionMs - reserve)
        val minimum = maxOf(MIN_MIX / 2, minOf(plan.durationMs * 2 / 3, 3_000L))
        return minOf(plan.durationMs, available).takeIf { it >= minimum } ?: 0
    }

    // A weak tempo estimate still contains useful RMS and silence information.
    // Keep the selected fallback, and trim only silence at the recording edges.
    fun analyzedFallback(settings: MeloXAutoMixSettings, duration: Long,
        tail: MeloXAutoMixTrackAnalysis, head: MeloXAutoMixTrackAnalysis): MeloXAutoMixPlan? {
        val incomingLength = head.frames.lastOrNull()?.timeMs ?: return null
        if (abs((tail.frames.lastOrNull()?.timeMs ?: return null) - duration) > 1_500L) return null
        val base = between(settings, duration, incomingLength, null)
        if (!base.performsTransition || tail.lastAudibleMs !in 1..duration + 500L) return null
        val trim = maxOf(base.outgoingEndOffsetMs, (duration - tail.lastAudibleMs - 80L).coerceIn(0L, duration / 8))
        val cue = if (settings.skipQuietOpening) (head.firstAudibleMs - 80L).coerceIn(0L, incomingLength / 8) else 0L
        return base.copy(incomingStartMs = cue, outgoingEndOffsetMs = trim,
            outgoingStartMs = duration - trim - base.durationMs, usedSmartAnalysis = true)
    }

    // Both decks must actually advance. Allow time for the incoming decoder to prime,
    // then compress the remaining envelope smoothly so it finishes before the boundary.
    fun progress(previous: Double, outgoingMs: Long, incomingMs: Long, durationMs: Long): Double {
        if (incomingMs <= 0 || outgoingMs <= 0 || durationMs <= 0) return previous
        val lag = (outgoingMs - incomingMs).coerceIn(0L, durationMs / 3)
        return maxOf(previous, minOf(outgoingMs, incomingMs).toDouble() / (durationMs - lag))
            .coerceIn(0.0, 1.0)
    }
}
