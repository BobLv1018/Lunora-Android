@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.lladlam.melox.ui.player

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.layout.rememberMeloXWindowInfo

// Use Compose's shared inset stream. Installing a separate listener on LocalView for
// each copy of the scene would replace the host listener, including during a morph.
// Ignore transient bar visibility and the IME, but keep live cutout/gesture changes.
fun Modifier.meloXPlayerStatusBarsPadding(): Modifier = composed {
    val landscape = rememberMeloXWindowInfo().isLandscape
    val density = LocalDensity.current
    val top = maxOf(
        if (landscape) 0 else WindowInsets.statusBarsIgnoringVisibility.getTop(density),
        WindowInsets.displayCutout.getTop(density),
    )
    padding(top = with(density) { top.toDp() })
}

fun Modifier.meloXPlayerDisplayCutoutPadding(): Modifier = composed {
    val (left, right) = playerHorizontalInsets()
    val rtl = LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    padding(start = if (rtl) right else left, end = if (rtl) left else right)
}

@Composable
internal fun playerBottomInset(): Dp {
    val density = LocalDensity.current
    val landscape = rememberMeloXWindowInfo().isLandscape
    val bottom = maxOf(
        WindowInsets.navigationBarsIgnoringVisibility.getBottom(density),
        WindowInsets.mandatorySystemGestures.getBottom(density),
        WindowInsets.displayCutout.getBottom(density),
    )
    return with(density) { if (landscape) bottom.toDp() else maxOf(8.dp, bottom.toDp() + 4.dp) }
}

fun Modifier.meloXPlayerNavigationBarsPadding(): Modifier = composed {
    padding(bottom = playerBottomInset())
}
