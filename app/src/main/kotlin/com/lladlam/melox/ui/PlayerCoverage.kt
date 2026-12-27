package com.lladlam.melox.ui

/** Normalise the independent artwork and dock layers when a seek loses its owner. */
internal fun dockPlayerProgress(
    hasMedia: Boolean,
    fromSong: Boolean,
    current: Boolean,
    target: Boolean,
    fraction: Float,
    running: Boolean = false,
    closingEnvelope: Float = 1f,
): Float = when {
    !hasMedia || fromSong || (!current && !target) -> 0f
    current && target && !running -> 1f
    // Shared bounds may reach the small endpoint before the independent tween.
    current && !target -> minOf(fraction, closingEnvelope).coerceIn(0f, 1f)
    else -> fraction.coerceIn(0f, 1f)
}

// A shared child can be remeasured to the dock while the transition clock
// is still near full size. Use its measured height, independent of which
// shared-bounds spec Compose chose after an interruption.
internal fun dockFrameLimit(height: Float, dockHeight: Float, windowHeight: Float): Float {
    if (!height.isFinite() || !dockHeight.isFinite() || !windowHeight.isFinite() ||
        dockHeight <= 0 || windowHeight <= dockHeight + 1 || height <= 0) return 1f
    val ratio = ((height - dockHeight) / (windowHeight - dockHeight)).coerceIn(0f, 1f)
    return (ratio * 1.5f).coerceAtMost(1f)
}

// A seek can hit the end of its time range before sharedBounds has filled the window.
// In that interval the underlying page is still part of the visible frame.
internal fun playerCanOccludePage(
    hasMedia: Boolean,
    current: Boolean,
    target: Boolean,
    opening: Boolean,
    transitioning: Boolean,
    coversWindow: Boolean,
    progress: Float,
): Boolean = hasMedia && current && target && opening && !transitioning &&
    coversWindow && progress >= 1f
