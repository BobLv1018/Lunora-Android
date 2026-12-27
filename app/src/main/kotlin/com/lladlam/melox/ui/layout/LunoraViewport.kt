package com.lladlam.melox.ui.layout

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.core.app.MultiWindowModeChangedInfo
import androidx.core.util.Consumer

/** Keep structural decisions in physical window dp. The compact player must not
 * promote itself to a tablet just because its control group was made smaller. */
internal data class LunoraViewport(
    val pixels: IntSize,
    val physicalDensity: Float,
    val multiWindow: Boolean,
    val paneGap: PaneGap? = null,
    val constrainedByFold: Boolean = false,
    val tabletDevice: Boolean = false,
    val automotive: Boolean = false,
) {
    val width = pixels.width / physicalDensity
    val height = pixels.height / physicalDensity
    val compact = width < 340 || height < 360
    // A physical hinge still separates content. A continuous tablet uses one page,
    // even if the user imported a phone configuration with split mode enabled.
    val singlePageTablet = !automotive && paneGap == null &&
        (tabletDevice || minOf(width, height) >= 600f)
    val tabletRail = singlePageTablet && !constrainedByFold && width >= 600f && height >= 360f
    val splitAllowed = !singlePageTablet && (paneGap != null ||
        (!constrainedByFold && ((width >= 680 && height >= 360 && width > height && width < 2 * height) ||
            (width >= 800 && height >= 600))))
    val layoutScale = minOf(1f, width / 340f, height / 260f).coerceAtLeast(.68f)
}

internal val LocalLunoraViewport = compositionLocalOf<LunoraViewport?> { null }

@Composable
internal fun currentViewportPixels() = LocalLunoraViewport.current?.pixels ?: LocalWindowInfo.current.containerSize

// Configuration can describe the activity while the actual composable occupies a
// portrait pane or a resized freeform window inside it. Match the measured content.
@Composable
internal fun currentPanePixels(): IntSize = LocalMeloXPaneSize.current ?: currentViewportPixels()

@Composable
internal fun currentPaneSizeDp(): DpSize {
    val size = currentPanePixels()
    return with(LocalDensity.current) {
        DpSize(size.width.coerceAtLeast(1).toDp(), size.height.coerceAtLeast(1).toDp())
    }
}

/** The caption belongs to the OS and can appear while the Activity stays alive. */
@Composable
internal fun LunoraWindowFrame(activity: Activity?, content: @Composable () -> Unit) {
    if (LocalLunoraViewport.current != null) {
        content()
        return
    }
    var multiWindow by remember(activity) { mutableStateOf(activity?.isInMultiWindowMode == true) }
    DisposableEffect(activity) {
        val owner = activity as? ComponentActivity
        val listener = Consumer<MultiWindowModeChangedInfo> { multiWindow = it.isInMultiWindowMode }
        owner?.addOnMultiWindowModeChangedListener(listener)
        onDispose { owner?.removeOnMultiWindowModeChangedListener(listener) }
    }
    val fold = rememberSeparatingFold(activity)
    val dual = activity is MeloXDetailPageOwner &&
        com.lladlam.melox.ui.settings.MeloXSettingsRuntime.splitScreenEnabled
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.captionBar)) {
        val density = LocalDensity.current
        val size = IntSize(constraints.maxWidth, constraints.maxHeight)
        val layout = fitAroundFold(size, density.density, fold, dual, WindowInsets.captionBar.getTop(density))
        val bounds = layout.content
        val config = LocalConfiguration.current
        val viewport = LunoraViewport(bounds.size, density.density, multiWindow, layout.gap, bounds.size != size,
            tabletDevice = config.smallestScreenWidthDp >= 600,
            automotive = (config.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_CAR ||
                activity?.packageManager?.hasSystemFeature(android.content.pm.PackageManager.FEATURE_AUTOMOTIVE) == true)
        val scale = if (activity?.isInPictureInPictureMode == true) 1f else viewport.layoutScale
        val adjusted = remember(density, scale) {
            if (scale == 1f) density else Density(density.density * scale, density.fontScale)
        }
        // Keep the same content node across fold/unfold so page state and animation owners survive.
        val frame = with(density) {
            Modifier.fillMaxSize().absolutePadding(
                left = bounds.left.toDp(), top = bounds.top.toDp(),
                right = (size.width - bounds.right).toDp(), bottom = (size.height - bounds.bottom).toDp(),
            )
        }
        Box(frame, propagateMinConstraints = true) {
            CompositionLocalProvider(
                LocalLunoraViewport provides viewport,
                LocalTelevisionShell provides rememberTelevisionShell(viewport),
                LocalDensity provides adjusted,
                content = content,
            )
        }
    }
}

// Leave space for the header, artwork/lyrics, seek bar, transport, volume and page selector.
// Use one coordinate system for the floating artwork and the controls during resizing.
internal fun playerFitScale(width: Float, height: Float, landscape: Boolean): Float =
    if (landscape) minOf(1f, width / 560f, height / 364f).coerceAtLeast(.4f)
    else minOf(1f, width / 340f, height / 550f).coerceAtLeast(.4f)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun LunoraPlayerFrame(content: @Composable () -> Unit) {
    val size = currentViewportPixels()
    val density = LocalDensity.current
    val cutout = WindowInsets.displayCutout
    val direction = LocalLayoutDirection.current
    val landscape = size.width > size.height || LocalLunoraViewport.current?.paneGap != null
    val top = maxOf(if (landscape) 0 else WindowInsets.statusBarsIgnoringVisibility.getTop(density), cutout.getTop(density))
    val bottom = maxOf(WindowInsets.navigationBarsIgnoringVisibility.getBottom(density),
        WindowInsets.mandatorySystemGestures.getBottom(density), cutout.getBottom(density))
    val nav = WindowInsets.navigationBarsIgnoringVisibility
    val width = (size.width - maxOf(cutout.getLeft(density, direction), nav.getLeft(density, direction)) -
        maxOf(cutout.getRight(density, direction), nav.getRight(density, direction))) / density.density
    val height = (size.height - top - bottom) / density.density
    val mode = rememberMeloXWindowInfo()
    val scale = if (landscape && mode.supportsPlayerTwoPane && !mode.ultrawidePlayer)
        minOf(1f, width / 680f, height / 590f).coerceAtLeast(.4f)
    else playerFitScale(width, height, landscape)
    val adjusted = remember(density, scale) {
        if (scale == 1f) density else Density(density.density * scale, density.fontScale)
    }
    CompositionLocalProvider(LocalDensity provides adjusted, content = content)
}
