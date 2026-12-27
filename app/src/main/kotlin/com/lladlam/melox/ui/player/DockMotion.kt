@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.lladlam.melox.ui.player

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale

internal enum class DockPart { Header, Artist, Favorite, More, Progress, Previous, Play, Next, Queue }

internal class DockMotion(
    val shared: SharedTransitionScope,
    val visibility: AnimatedVisibilityScope,
    val expanded: Boolean,
    val full: Boolean,
    val progress: State<Float>,
)

internal val LocalDockMotion = compositionLocalOf<DockMotion?> { null }

// Lift out of the title lane before widening, then retrace the same path on return.
internal fun dockArtworkBounds(from: Rect, to: Rect, fraction: Float): Rect {
    val t = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
    if (t == 0f) return from
    if (t == 1f) return to
    // On a tablet the two covers may share the same center line. Use a stable tie
    // break so reversing a horizontal flight retraces the same arc.
    val opening = when {
        from.center.y != to.center.y -> from.center.y > to.center.y
        from.width != to.width -> from.width < to.width
        from.height != to.height -> from.height < to.height
        else -> from.left <= to.left
    }
    val p = if (opening) t else 1f - t
    val small = if (opening) from else to
    val large = if (opening) to else from
    val rect = lerp(small, large, p * p)
    // Follow the top edge of the shell. Leading with the centre would let
    // half the growing image protrude above a compact card.
    val lead = minOf(small.width * .24f, (small.top - large.top).coerceAtLeast(0f) * .18f,
        large.top.coerceAtLeast(0f) * .25f)
    val top = small.top + (large.top - small.top) * p - lead * 4f * p * (1f - p)
    return rect.translate(0f, top - rect.top)
}

internal val dockArtworkTransform = meloXPlayerSharedBoundsTransform(
    sinkPeakPx = 0f, sinkEnabled = { false }, artworkPath = ::dockArtworkBounds,
)

private val partTransform = BoundsTransform { _, _ ->
    tween(meloXPlayerTweenDurationMillis(), easing = MeloXPlayerAppleEasing)
}

// Crossfade each pair around mid-flight, using travelled distance so drag and
// reversal stay in phase. Only the cover takes an arc. Labels keep their baseline.
internal val dockHandoff = Easing { time ->
    dockReveal(MeloXPlayerAppleEasing.transform(time), .36f, .64f)
}

// Keep a single caption and a single set of time labels visible, even if
// the user holds the drag precisely at the handover.
internal val dockSwap = Easing { time ->
    if (MeloXPlayerAppleEasing.transform(time) < .5f) 0f else 1f
}

// seekTo consumes *time*. A drag supplies *distance*, so invert the bounds
// easing here instead of running the finger through the opening spring.
internal fun dockSeekFraction(distance: Float): Float {
    if (!distance.isFinite() || distance <= 0f) return 0f
    val target = distance.coerceAtMost(.999f)
    var start = 0f
    var end = 1f
    repeat(14) {
        val mid = (start + end) * .5f
        if (MeloXPlayerAppleEasing.transform(mid) < target) start = mid else end = mid
    }
    return (start + end) * .5f
}

// The expanded heart starts *below* the seek bar and finishes *above*
// it. Hide it while crossing the track, including on a partial reverse.
internal fun dockPartAlpha(part: DockPart, expanded: Boolean, full: Boolean, progress: Float): Float {
    val p = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    if (expanded && part == DockPart.Favorite) {
        return if (full) dockReveal(p, .87f, .99f) else 1f - dockReveal(p, .01f, .24f)
    }
    // Use one owner for the caption and the controls. Interrupted Compose
    // fades can otherwise retain two independently visible overlay copies.
    // Compact dock only has three slots. Retire the flanking controls
    // before their moving bounds intersect the heart and queue.
    if (!expanded && (part == DockPart.Previous || part == DockPart.Next)) {
        return if (full == (p >= .72f)) 1f else 0f
    }
    val amount = if (part == DockPart.Progress && !expanded) dockReveal(p, .36f, .64f)
        else if (p >= .5f) 1f else 0f
    return if (full) amount else 1f - amount
}

@Composable
internal fun Modifier.dockPart(part: DockPart, motion: DockMotion? = LocalDockMotion.current): Modifier {
    motion ?: return this
    val label = part == DockPart.Header || part == DockPart.Artist
    val alignment = if (label) Alignment.CenterStart else Alignment.Center
    return with(motion.shared) {
        this@dockPart.sharedBounds(
            rememberSharedContentState(part), motion.visibility,
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            boundsTransform = partTransform,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, alignment),
            zIndexInOverlay = 5f,
        ).graphicsLayer {
            alpha = dockPartAlpha(part, motion.expanded, motion.full, motion.progress.value)
        }
    }
}


