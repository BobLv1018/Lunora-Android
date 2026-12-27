package com.lladlam.melox.ui.player

import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import com.lladlam.melox.ui.settings.MeloXLyricsRenderingQuality
import kotlin.math.abs
import kotlin.math.roundToInt

/** Use the playback timeline, not the animated scroll position, to identify sharp rows. */
internal fun lyricRowDistance(index: Int, highlighted: Int, activeLines: Set<Int>): Int {
    if (activeLines.isEmpty()) return if (highlighted < 0) 0 else abs(index - highlighted)
    return activeLines.minOf { abs(index - it) }
}

internal fun lyricRowBlurDp(
    distance: Int,
    edgeDp: Float,
    strength: Float,
    quality: MeloXLyricsRenderingQuality,
): Float {
    if (distance <= 0 || strength <= 0f || !strength.isFinite()) return 0f
    val radius = maxOf(1.5f + (distance - 1) * 1.25f, edgeDp)
    val scale = when (quality) {
        MeloXLyricsRenderingQuality.Low -> .5f
        MeloXLyricsRenderingQuality.Balanced -> .75f
        MeloXLyricsRenderingQuality.High -> 1f
    }
    val limit = if (quality == MeloXLyricsRenderingQuality.Low) 2.5f else 6f
    return (radius * strength * scale).coerceIn(.5f, limit)
}

// A shared half-dp palette keeps fractional animation frames from allocating new filters.
internal class LyricBlurEffects(density: Float) {
    private val filters = Array(12) { i ->
        val radius = (i + 1) * .5f * density
        BlurEffect(radius, radius, TileMode.Decal)
    }

    fun forRadius(dp: Float): BlurEffect? = filters.getOrNull((dp * 2f).roundToInt() - 1)
}
