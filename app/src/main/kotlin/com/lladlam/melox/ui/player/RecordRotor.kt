package com.lladlam.melox.ui.player

import kotlin.math.exp

internal fun recordRevealFraction(progress: Float): Float {
    if (!progress.isFinite()) return 0f
    val t = ((progress - .44f) / .5f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Only change the phase while the player is fully revealed. On the way
 * back, blend the shortest arc through the entire shape change. */
internal fun recordRotation(degrees: Float, amount: Float): Float {
    if (!degrees.isFinite() || !amount.isFinite()) return 0f
    val d = degrees % 360f
    val arc = when {
        d > 180f -> d - 360f
        d < -180f -> d + 360f
        else -> d
    }
    val t = amount.coerceIn(0f, 1f)
    return arc * (t * t * (3f - 2f * t))
}

/** A miniature already shows a complete disc. Only a square song card
 * needs a reveal. Compact lyric headers return to the disc on the way down. */
internal fun recordSurfaceFraction(expansion: Float, header: Float, fromCard: Boolean): Float {
    val travel = recordRevealFraction(expansion)
    val compact = if (header.isFinite()) header.coerceIn(0f, 1f) else 0f
    return ((if (fromCard) travel else 1f) - travel * compact).coerceIn(0f, 1f)
}

internal enum class RecordStyle(val title: String, val labelScale: Float) {
    Cover("原始封面", 1f), Vinyl("经典黑胶", .61f), Disc("镭射光碟", .82f), Picture("全幅彩胶", 1f);

    companion object {
        fun parse(value: String) = entries.firstOrNull { it.name == value } ?: Cover
    }
}

internal const val RECORD_STYLE = "appearance_record"
internal const val RECORD_SPIN = "appearance_spin"
internal const val RECORD_PERIOD = "appearance_period"

/** Change angular velocity, never the phase, when pausing or switching speed. */
internal class RecordRotor {
    var degrees = 0f
        private set
    var speed = 0f
        private set
    val stopped get() = speed == 0f

    fun advance(seconds: Float, playing: Boolean, period: Float): Float {
        if (!seconds.isFinite() || seconds <= 0f) return degrees
        // Ignore time spent with a stopped frame clock, e.g. the lock screen.
        val dt = seconds.coerceAtMost(.09f)
        val target = if (playing) 360f / (if (period.isFinite()) period.coerceIn(8f, 48f) else 22f) else 0f
        val next = target + (speed - target) * exp(-dt * if (playing) 6.5f else 10f)
        degrees = (degrees + dt * .5f * (next + speed)) % 360f
        speed = if (next < .05f) 0f else next
        return degrees
    }
}
