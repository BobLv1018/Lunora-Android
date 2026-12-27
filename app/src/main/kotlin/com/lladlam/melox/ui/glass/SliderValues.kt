package com.lladlam.melox.ui.glass

import kotlin.math.roundToInt

/** Fade out the original grab offset near the ends to avoid a last-pixel jump. */
internal fun draggedThumbX(x: Float, down: Float, center: Float, width: Float, inset: Float): Float {
    val offset = down - center
    if (kotlin.math.abs(offset) > inset || offset == 0f) return x
    if (x == down) return center
    val distance = if (x > down) width - inset - down else down - inset
    if (distance <= 0f) return x
    val remaining = (1f - kotlin.math.abs(x - down) / distance).coerceIn(0f, 1f)
    return x - offset * remaining
}

/** Map the finger to the same travel as the thumb, including the two end caps. */
internal fun sliderFraction(x: Float, width: Float, thumbRadius: Float, ltr: Boolean): Float {
    if (!width.isFinite() || width <= 0f || !x.isFinite()) return 0f
    val inset = thumbRadius.coerceIn(0f, width / 4f)
    val fraction = ((x - inset) / (width - 2 * inset)).coerceIn(0f, 1f)
    return if (ltr) fraction else 1f - fraction
}

internal fun quantizeMeloXSliderValue(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    stepSize: Float,
): Float {
    if (!value.isFinite() || value <= range.start) return range.start
    if (value >= range.endInclusive) return range.endInclusive
    if (stepSize <= 0f || !stepSize.isFinite()) return value
    val ticks = ((value - range.start) / stepSize).roundToInt()
    val snapped = range.start + ticks * stepSize
    return if (value >= range.endInclusive - stepSize / 2) range.endInclusive
        else snapped.coerceIn(range)
}
