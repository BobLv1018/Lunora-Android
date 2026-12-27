package com.lladlam.melox.ui.player

import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.math.hypot

/** A quadratic bow normal to the line of travel. Both directions use the same control point. */
internal fun artworkArc(from: Rect, to: Rect, fraction: Float): Rect {
    val p = fraction.coerceIn(0f, 1f)
    if (p == 0f) return from
    if (p == 1f) return to
    val dx = to.center.x - from.center.x
    val dy = to.center.y - from.center.y
    val distance = hypot(dx, dy).coerceAtLeast(1f)
    val width = maxOf(from.width, to.width)
    // Move sideways even when the cover starts directly below its destination.
    val direction = if (abs(dy) >= abs(dx)) {
        val towardRight = if (from.width == to.width) true else (to.width - from.width) * dx >= 0f
        if ((dy < 0f) == towardRight) 1f else -1f
    } else if (dx > 0f) 1f else -1f
    val bow = direction * minOf(.21f, width * .25f / distance) * (4f * p * (1f - p))
    val x = -dy * bow
    val y = dx * bow
    return Rect(
        from.left + (to.left - from.left) * p + x,
        from.top + (to.top - from.top) * p + y,
        from.right + (to.right - from.right) * p + x,
        from.bottom + (to.bottom - from.bottom) * p + y,
    )
}

internal fun isSongPoster(source: Rect, artwork: Rect): Boolean = artwork.width >= source.width * .8f

/**
 * Lay out the non-artwork part of the tapped element. Rows keep their original
 * gap to the right of the moving cover. On a poster card the caption stays
 * directly below the cover. Never stretch the text to the height of the player.
 */
internal fun songElementBounds(
    source: Rect,
    shell: Rect,
    artwork: Rect?,
    movingArtwork: Rect?,
): Rect {
    if (artwork == null || movingArtwork == null || artwork.width <= 0f) {
        val height = source.height * (shell.width / source.width.coerceAtLeast(1f))
        return Rect(shell.left, shell.center.y - height / 2f, shell.right, shell.center.y + height / 2f)
    }
    val stacked = isSongPoster(source, artwork)
    val scale = if (stacked) movingArtwork.width / artwork.width
        else shell.width / source.width.coerceAtLeast(1f)
    val left = if (stacked) movingArtwork.left - (artwork.left - source.left) * scale
        else movingArtwork.right - (artwork.right - source.left) * scale
    val top = if (stacked) movingArtwork.bottom - (artwork.bottom - source.top) * scale
        else movingArtwork.center.y - (artwork.center.y - source.top) * scale
    return Rect(left, top, left + source.width * scale, top + source.height * scale)
}
