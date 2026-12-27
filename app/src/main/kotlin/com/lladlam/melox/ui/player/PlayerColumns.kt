@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lladlam.melox.ui.player

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.layout.LocalLunoraViewport
import com.lladlam.melox.ui.layout.PaneGap

/** Both the overlay and the content row use the same logical start edge and gutter. */
internal data class PlayerColumns(val primary: Dp, val gutter: Dp, val area: Dp) {
    val atRest: Float get() = (primary.value / (area.value.coerceAtLeast(1f) * 2)).coerceIn(0f, 1f)
}

internal fun calculatePlayerColumns(
    width: Dp,
    gap: PaneGap?,
    density: Float,
    startInset: Dp,
    rtl: Boolean,
    totalPixels: Int,
): PlayerColumns {
    if (gap != null && gap.fits(totalPixels)) {
        val before = if (rtl) totalPixels - gap.rightStart else gap.leftEnd
        val primary = (before / density).dp - startInset - 12.dp
        val gutter = ((gap.rightStart - gap.leftEnd) / density).dp + 24.dp
        if (primary >= 1.dp && primary + gutter < width) return PlayerColumns(primary, gutter, width)
    }
    val gutter = minOf(24.dp, width)
    return PlayerColumns((width - gutter) * .43f, gutter, width)
}

@Composable
internal fun playerColumns(width: Dp, margin: Dp): PlayerColumns {
    val viewport = LocalLunoraViewport.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val inset = playerHorizontalInsets().let { if (rtl) it.second else it.first }
    return calculatePlayerColumns(width, viewport?.paneGap, density.density, margin + inset, rtl,
        viewport?.pixels?.width ?: 0)
}

@Composable
internal fun playerHorizontalInsets(): Pair<Dp, Dp> {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val cutout = WindowInsets.displayCutout
    val nav = WindowInsets.navigationBarsIgnoringVisibility
    return with(density) {
        maxOf(cutout.getLeft(this, direction), nav.getLeft(this, direction)).toDp() to
            maxOf(cutout.getRight(this, direction), nav.getRight(this, direction)).toDp()
    }
}
