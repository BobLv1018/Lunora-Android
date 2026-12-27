package com.lladlam.melox.ui.glass

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qyin.liquidglass.GlassMotion
import com.qyin.liquidglass.GlassStrip
import com.qyin.liquidglass.compose.glassDrag
import com.qyin.liquidglass.compose.rememberGlass

/** Use Qyin's horizontal spring in rail coordinates. Only the lens canvas
 * rotates. Focus, accessibility and the slot contents stay in window space. */
@Composable
internal fun Modifier.navigationRailLens(
    count: Int, selected: Int, rowHeight: Dp, ink: Color, accent: Color,
    spacing: Dp = 0.dp, dragTo: ((Int) -> Unit)? = null,
): Modifier {
    if (selected !in 0 until count || !liquidEnabled()) return this
    val style = navigationGlass(ink, accent)
    val state = rememberGlass(GlassMotion.TABS, style)
    val stride = with(LocalDensity.current) { rowHeight.roundToPx() + spacing.roundToPx() }
    val gap = with(LocalDensity.current) { spacing.roundToPx() }
    val strip = remember(state, count, stride, gap) {
        GlassStrip(state.motion, state.lens).apply {
            resize(count)
            stacked(true)
            repeat(count) { slot(it, it * stride - gap / 2f, stride.toFloat(), true, false) }
            sync(selected)
        }
    }
    DisposableEffect(strip) { onDispose { strip.release() } }
    LaunchedEffect(strip, selected, style) { strip.sync(selected); state.wake() }
    return drawWithContent {
        state.frame
        val native = drawContext.canvas.nativeCanvas
        val save = native.save()
        try {
            native.translate(size.width, 0f)
            native.rotate(90f)
            strip.sync(selected)
            strip.draw(native, size.height, size.width, density, style, state.background(null))
        } finally { native.restoreToCount(save) }
        drawContent()
    }.glassDrag(state, dragTo != null, strip, vertical = true,
        begin = { y, _, _, _ -> strip.begin(y, selected, style) },
        move = { y, delta -> strip.move(y, delta) },
        finish = { y, _, dragged, valid ->
            val target = strip.finish(y, valid, selected, style)
            if (target in 0 until count && (target != selected || !dragged)) dragTo?.invoke(target)
        })
}
