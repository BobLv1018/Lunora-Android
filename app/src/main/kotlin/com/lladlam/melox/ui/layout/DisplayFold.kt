package com.lladlam.melox.ui.layout

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Window coordinates, including the caption. A crease can be zero pixels wide. */
internal data class DisplayFold(val vertical: Boolean, val bounds: IntRect)
internal data class PaneGap(val leftEnd: Int, val rightStart: Int) {
    fun fits(width: Int) = leftEnd > 0 && rightStart in leftEnd until width
}
internal data class FoldLayout(val content: IntRect, val gap: PaneGap? = null)

/** An old layout event may arrive after a rotation. Only use a seam spanning this window. */
internal fun fitAroundFold(
    size: IntSize,
    density: Float,
    feature: DisplayFold?,
    allowTwoPanes: Boolean,
    captionTop: Int = 0,
): FoldLayout {
    val w = size.width
    val h = size.height
    val full = FoldLayout(IntRect(0, 0, w, h))
    if (feature == null || w == 0 || h == 0) return full
    val b = feature.bounds
    if (feature.vertical) {
        val seam = PaneGap(b.left, b.right)
        if (b.top > captionTop || b.bottom < captionTop + h || !seam.fits(w)) return full
        if (allowTwoPanes && minOf(b.left, w - b.right) >= density * 320 && h >= density * 360)
            return full.copy(gap = seam)
        return FoldLayout(if (b.left >= w - b.right) IntRect(0, 0, b.left, h)
            else IntRect(b.right, 0, w, h))
    }
    val top = b.top - captionTop
    val bottom = b.bottom - captionTop
    if (b.left > 0 || b.right < w || top <= 0 || bottom !in top until h) return full
    // Tabletop mode keeps the transport and the scrollable surface together, away from the crease.
    return FoldLayout(if (top > h - bottom) IntRect(0, 0, w, top) else IntRect(0, bottom, w, h))
}

@Composable
internal fun rememberSeparatingFold(activity: Activity?): DisplayFold? {
    val owner = activity as? LifecycleOwner ?: return null
    val fold by produceState<DisplayFold?>(null, activity) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity)
                    .map { info ->
                        info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull {
                            it.isSeparating || it.occlusionType == FoldingFeature.OcclusionType.FULL
                        }?.let {
                            val b = it.bounds
                            DisplayFold(it.orientation == FoldingFeature.Orientation.VERTICAL,
                                IntRect(b.left, b.top, b.right, b.bottom))
                        }
                    }.distinctUntilChanged().collect { value = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                value = null
            } catch (_: LinkageError) {
                // An incomplete OEM Window Extensions implementation should not prevent launch.
                value = null
            }
        }
    }
    return fold
}
