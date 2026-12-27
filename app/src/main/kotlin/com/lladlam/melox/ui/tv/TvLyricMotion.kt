package com.lladlam.melox.ui.tv

import com.lladlam.melox.ui.player.SourceSmoothStepEasing
import com.lladlam.melox.ui.player.SourceSpringEasing
import com.lladlam.melox.ui.player.sourceCascadeBounce
import com.lladlam.melox.ui.player.sourceCascadeLineTimings
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

/** One clock per line change, shared by visible rows including their backing voices. */
internal class TvLyricMotion(val target: Int, val distance: Float, duration: Float, count: Int) {
    private val timings = sourceCascadeLineTimings(count.coerceIn(1, 8), duration)
    private val curves = timings.indices.map { SourceSpringEasing(sourceCascadeBounce(it, timings.lastIndex)) }
    private val speed = MeloXSettingsRuntime.lyricCascadeChaseSpeedGradient
    private val durations = timings.map { (duration + (it.durationMs - duration) * speed).coerceAtLeast(1f) }
    val totalMs = timings.indices.maxOf { timings[it].delayMs + durations[it] }.toInt().coerceAtLeast(1)
    fun base(time: Float) = SourceSmoothStepEasing.transform((time / durations.first()).coerceIn(0f, 1f))
    fun shift(line: Int, time: Float): Float {
        if (time <= 0f || time >= totalMs) return 0f
        val order = ((line - target) * if (distance >= 0) 1 else -1)
        val delay = timings[order.coerceIn(timings.indices)].delayMs
        val chase = (order + 1).coerceIn(timings.indices)
        val fraction = ((time - delay) / durations[chase]).coerceIn(0f, 1f)
        return distance * (base(time) - curves[chase].transform(fraction))
    }
}
