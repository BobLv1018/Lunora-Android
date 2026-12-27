package com.lladlam.melox.ui.glass.liquidsliderdemo

/*
 * Direct port of AndroidLiquidGlass Catalog's LiquidSlider.kt.
 * Copyright the AndroidLiquidGlass contributors, licensed under Apache-2.0.
 * https://github.com/Kyant0/AndroidLiquidGlass/blob/main/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidSlider.kt
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import com.lladlam.melox.ui.glass.sliderFraction
import com.lladlam.melox.ui.glass.draggedThumbX
import kotlin.math.abs
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.lladlam.melox.ui.glass.safeProgress
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule

@Composable
fun MeloXDemoLiquidSlider(
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    visibilityThreshold: Float,
    backdrop: Backdrop,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {},
    onCancel: () -> Unit = {},
) {
    val profile = com.lladlam.melox.ui.glass.glassProfile()
    val isLightTheme = !isSystemInDarkTheme()
    val accentColor =
        if (isLightTheme) Color(0xFF0088FF)
        else Color(0xFF0091FF)
    val trackColor =
        if (isLightTheme) Color(0xFF787878).copy(0.2f)
        else Color(0xFF787880).copy(0.36f)

    val trackBackdrop = rememberLayerBackdrop()

    val latestChange by rememberUpdatedState(onValueChange)
    val latestFinish by rememberUpdatedState(onValueChangeFinished)
    val latestCancel by rememberUpdatedState(onCancel)
    val readValue by rememberUpdatedState(value)
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    var dragging by remember { mutableStateOf(false) }
    val press by animateFloatAsState(
        if (dragging) 1f else 0f, spring(.85f, 550f, visibilityThreshold.coerceIn(.001f, .01f)),
        label = "slider press",
    )
    val span = valueRange.endInclusive - valueRange.start
    fun progress() = safeProgress((readValue() - valueRange.start) / span)

    // Use a stable coordinate space for the entire gesture. Animation never feeds back
    // into the value and a vertical scroll that wins touch slop does not commit a tap.
    val input = if (!enabled) Modifier else Modifier.pointerInput(valueRange, ltr) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val width = size.width.toFloat()
            val radius = 20.dp.toPx().coerceAtMost(width / 4f)
            val initial = progress()
            val center = radius + (width - 2f * radius) * (if (ltr) initial else 1f - initial)
            var captured = false
            var released = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                    val distance = change.position - down.position
                    if (!captured) {
                        if (abs(distance.y) > viewConfiguration.touchSlop && abs(distance.y) > abs(distance.x)) break
                        if (change.pressed && abs(distance.x) < viewConfiguration.touchSlop) continue
                        captured = true
                        dragging = true
                    }
                    change.consume()
                    val x = change.position.x
                    val adjusted = draggedThumbX(x, down.position.x, center, width, radius)
                    val fraction = sliderFraction(adjusted, width, radius, ltr)
                    latestChange(when (fraction) {
                        0f -> valueRange.start
                        1f -> valueRange.endInclusive
                        else -> valueRange.start + span * fraction
                    })
                    if (!change.pressed) {
                        released = true
                        break
                    }
                }
            } finally {
                dragging = false
                if (released) latestFinish() else if (captured) latestCancel()
            }
        }
    }

    BoxWithConstraints(
        modifier.fillMaxWidth().heightIn(min = 44.dp).then(input)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f },
        contentAlignment = Alignment.CenterStart,
    ) {
        val inset = minOf(20.dp, maxWidth / 4)
        val insetPx = with(LocalDensity.current) { inset.toPx() }
        val travel = (constraints.maxWidth - 2f * insetPx).coerceAtLeast(0f)
        Box(Modifier.padding(horizontal = inset).layerBackdrop(trackBackdrop)) {
            Box(Modifier.clip(Capsule()).background(trackColor).height(6.dp).fillMaxWidth())
            Box(
                Modifier.clip(Capsule()).background(accentColor).height(6.dp)
                    .layout { measurable, limits ->
                        val width = (limits.maxWidth * progress()).fastRoundToInt().coerceIn(0, limits.maxWidth)
                        val placeable = measurable.measure(limits.copy(minWidth = width, maxWidth = width))
                        layout(width, placeable.height) { placeable.place(0, 0) }
                    }
            )
        }
        Box(
            Modifier
                .graphicsLayer {
                    translationX = (insetPx - size.width / 2f + travel * progress()) * if (ltr) 1f else -1f
                }
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(
                        backdrop,
                        rememberBackdrop(trackBackdrop) { drawBackdrop ->
                            val progress = press
                            val scaleX = lerp(2f / 3f, 1f, progress)
                            val scaleY = lerp(0f, 1f, progress)
                            scale(scaleX, scaleY) {
                                drawBackdrop()
                            }
                        }
                    ),
                    shape = { Capsule() },
                    effects = {
                        val progress = safeProgress(press)
                        blur(profile.blurPx(8f.dp.toPx()) * (1f - progress))
                        // ⚠ 静息（progress≈0）必须**整段跳过** lens：`lens(0, 0)` 会让
                        //   shader 里 `circleMap(1.0 - -sd / refractionHeight)` 变成 0/0 ⇒ NaN
                        //   ⇒ `content.eval(NaN)`（见 MeloXGlassSafety 顶部说明）。
                        //   该动画的 press spec 是 `spring(1f, 1000f)`（临界阻尼），静息**恰好**
                        //   落在 0，所以这是每帧都会命中的路径，不是理论问题。
                        if (progress > 0.001f && profile.amountScale > .001f) {
                            lens(
                                10f.dp.toPx() * progress * profile.radiusScale,
                                14f.dp.toPx() * progress * profile.amountScale,
                                chromaticAberration = profile.original || profile.dispersion > .01f
                            )
                        }
                    },
                    highlight = {
                        val progress = safeProgress(press)
                        Highlight.Ambient.copy(
                            width = Highlight.Ambient.width / 1.5f,
                            blurRadius = Highlight.Ambient.blurRadius / 1.5f,
                            alpha = progress
                        )
                    },
                    shadow = {
                        Shadow(
                            radius = 4f.dp,
                            color = Color.Black.copy(alpha = 0.05f)
                        )
                    },
                    innerShadow = {
                        val progress = safeProgress(press)
                        InnerShadow(
                            radius = 4f.dp * progress,
                            alpha = progress
                        )
                    },
                    layerBlock = {
                        scaleX = 1f + .2f * press
                        scaleY = scaleX
                    },
                    onDrawSurface = {
                        val progress = press
                        drawRect(Color.White.copy(alpha = 1f - progress))
                    }
                )
                .size(28.dp)
        )
    }
}
