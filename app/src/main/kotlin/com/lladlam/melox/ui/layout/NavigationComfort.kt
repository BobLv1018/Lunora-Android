package com.lladlam.melox.ui.layout

import android.os.Build
import android.view.RoundedCorner
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.sqrt

/** Visible horizontal inset at the bottom of the tappable content on a circular corner. */
internal fun bottomCornerInset(radius: Float, fromBottom: Float): Float {
    if (!radius.isFinite() || !fromBottom.isFinite() || radius <= 0f) return 0f
    val h = fromBottom.coerceIn(0f, radius)
    return (radius - sqrt(h * (2f * radius - h))).coerceAtLeast(0f)
}

internal fun fittingCapsuleCount(configured: Int, availableDp: Float): Int {
    val capacity = ((availableDp - 20f) / 42f).toInt().coerceIn(2, 6)
    return if (configured in 2..6) minOf(configured, capacity) else capacity
}

/** Stable when system controls fade, but recomputes on split-screen resize / rotation.
 * Do not attach a listener to the Compose host view or consume the keyboard inset. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun stableBottomSpace(): Int {
    val density = LocalDensity.current
    val view = LocalView.current
    val bars = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density)
    val gestures = WindowInsets.mandatorySystemGestures.getBottom(density)
    val cutout = WindowInsets.displayCutout.getBottom(density)
    val fallback = remember(view, currentViewportPixels(), bars, gestures, cutout) {
        if (bars > 0) 0 else ViewCompat.getRootWindowInsets(view)
            ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
    }
    return maxOf(bars, gestures, cutout, fallback)
}

@Composable
internal fun Modifier.stableNavigationBarsPadding(horizontal: Boolean = true): Modifier {
    val bottom = WindowInsets(0, 0, 0, stableBottomSpace())
    val insets = if (horizontal) bottom.union(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)) else bottom
    return windowInsetsPadding(insets)
}

@Composable
internal fun navigationMargin(minimum: Dp, contentPadding: Dp = 6.dp): Dp {
    if (Build.VERSION.SDK_INT < 31) return minimum
    val view = LocalView.current
    val density = LocalDensity.current
    val space = stableBottomSpace()
    val radius = remember(view, currentViewportPixels(), space, density) {
        val insets = view.rootWindowInsets
        maxOf(insets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0,
            insets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0)
    }
    return with(density) {
        maxOf(minimum, bottomCornerInset(radius.toFloat(), space + contentPadding.toPx()).toDp().coerceAtMost(28.dp))
    }
}
