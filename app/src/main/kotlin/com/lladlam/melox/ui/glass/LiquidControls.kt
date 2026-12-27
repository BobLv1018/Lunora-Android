// Based on Qyin Liquid Glass 3.0, Copyright (c) 2026 Qyin24, MIT.
// See assets/licenses/Qyin-Liquid-Glass.txt.
package com.lladlam.melox.ui.glass

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.qyin.liquidglass.compose.GlassState
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.theme.meloXAccent
import com.qyin.liquidglass.GlassLens
import com.qyin.liquidglass.GlassMotion
import com.qyin.liquidglass.GlassStyle as QyinStyle
import com.qyin.liquidglass.compose.rememberGlass

@Composable
internal fun liquidEnabled(profile: GlassProfile = glassProfile()): Boolean =
    !profile.soft && !MeloXSettingsRuntime.frostedGlassEnabled && !LanyinMotionGlobal.tier.frostedFallback

@Composable
internal fun liquidStyle(
    ink: Color = MaterialTheme.colorScheme.onSurface,
    accentColor: Color = meloXAccent(),
    interactionOnly: Boolean = false,
    drawTrack: Boolean = true,
    playButton: Boolean = false,
): QyinStyle {
    val p = glassProfile()
    val reduced = MeloXSettingsRuntime.reduceMotion
    val tier = LanyinMotionGlobal.tier
    return remember(p, ink, accentColor, interactionOnly, drawTrack, playButton, reduced, tier) {
        QyinStyle().apply {
            reflection = when (p.finish) {
                LiquidFinish.Natural -> QyinStyle.Reflection.SOFT
                LiquidFinish.Subtle -> QyinStyle.Reflection.SUBTLE
                LiquidFinish.Crystal -> QyinStyle.Reflection.CRYSTAL
            }
            appearance = if (p.touchOnly || interactionOnly) QyinStyle.Appearance.INTERACTION
                else QyinStyle.Appearance.PERSISTENT
            foreground = ink.toArgb()
            accent = accentColor.toArgb()
            // Let the existing tabs retain their own active colours and glyphs.
            tabAccent = false
            tabMode = when {
                reduced || !p.tabZoom -> QyinStyle.TabMode.ORIGINAL
                p[GlassDial.TabMode] == 1f -> QyinStyle.TabMode.LENS
                else -> QyinStyle.TabMode.SMOOTH
            }
            tabIconScale = p[GlassDial.IconScale] / 100f
            tabTextScale = p[GlassDial.TextScale] / 100f
            highlight = tabMode != QyinStyle.TabMode.ORIGINAL
            quality = when (tier) {
                LanyinMotionTier.Low -> QyinStyle.Quality.LIGHT
                LanyinMotionTier.Mid -> QyinStyle.Quality.STANDARD
                else -> QyinStyle.Quality.AUTO
            }
            material = p.coat() * if (playButton) .5f else 1f
            clarity = p.originalColor
            smoothing = p.smoothing
            damping = p[GlassDial.Damping] / 100f
            shine = (p.light * 2.25f).coerceAtMost(2f)
            glint = !reduced && tier != LanyinMotionTier.Low
            drawBase = drawTrack
            play = playButton
            reduceMotion = reduced
            opacity = (p.opacity / .52f).coerceIn(0f, 2f)
            thickness = p.thickness
            refraction = p.bend.coerceAtMost(2f)
            frost = p.frost
            elasticity = p[GlassDial.Elasticity] / 100f
            stretch = p[GlassDial.Stretch] / 100f
            follow = p[GlassDial.Follow] / 100f
            release = p[GlassDial.Release] / 100f
        }
    }
}

// The strip alone owns the moving colour mask. Buttons keep their real
// selection for accessibility and for hosts that opt out of the mask.
@Composable
internal fun navigationGlass(ink: Color, accent: Color): QyinStyle {
    val base = liquidStyle(ink = ink, accentColor = accent, drawTrack = false)
    return remember(base) {
        QyinStyle(base).apply {
            navigation = true
            // The moving highlight is independent of icon magnification.
            highlight = true
            tabAccent = true
        }
    }
}

internal fun QyinStyle.staticTabTint(): Boolean =
    !highlight || appearance == QyinStyle.Appearance.INTERACTION

// Share the same lens between the interactive settings scene and actual playback.
// The player provides the flowing artwork layer, never its own controls.
@Composable
internal fun Modifier.controlGlass(
    wash: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = .085f),
    shape: Shape = CircleShape,
    enabled: Boolean = true,
): Modifier {
    val profile = glassProfile()
    // Inline controls can be inside the capture layer. Sampling it again here
    // would feed their own image back into the lens.
    return liquidPress(enabled, paintLens = false, shape = shape)
        .background(profile.surface(wash), shape)
        .glassLighting(shape, profile, isMeloXDarkTheme())
}

@Composable
internal fun Modifier.playerControlGlass(
    wash: Color, shape: Shape = CircleShape, enabled: Boolean = true,
): Modifier {
    val profile = glassProfile()
    // Only player chrome has a dedicated artwork-only capture. Inline list
    // controls must not sample a backdrop that includes themselves.
    if (!meloXGlassAvailable() || !liquidEnabled(profile) || profile.touchOnly) {
        return controlGlass(wash, shape, enabled)
    }
    val touch = rememberLensPress()
    return liquidPress(enabled, paintLens = false, shape = shape, pressState = touch)
        .meloXLiquidBottomBar(shape, Color.Transparent, wash, opticalPressure = touch::pressureForDraw,
            lensRadius = 12.dp, refractionHeight = 7.dp, blurRadius = 2.dp)
}

@Composable
internal fun Modifier.liquidTransportLens(side: Dp, ink: Color, enabled: Boolean, play: Boolean = false): Modifier {
    if (glassProfile().soft) {
        val wash = if (ink == Color.White) Color.Black.copy(alpha = .28f) else Color.White.copy(alpha = .36f)
        if (!meloXGlassAvailable()) return controlGlass(wash, enabled = enabled)
        return meloXLiquidBottomBar(CircleShape, Color.Transparent, wash, lensEnabled = false,
            blurRadius = 6.dp, softBlurScale = .6f)
    }
    if (!liquidEnabled()) return this
    if (glassProfile().touchOnly || !meloXGlassAvailable()) {
        return liquidPress(enabled, persistent = true, play = play, ink = ink)
    }
    val touch = rememberLensPress(ink, play)
    return liquidPress(enabled, play = play, paintLens = false, shape = CircleShape, pressState = touch)
        .meloXLiquidBottomBar(CircleShape, Color.Transparent,
            if (ink == Color.White) Color.Black.copy(alpha = .09f) else Color.White.copy(alpha = .14f),
            lensRadius = side * .36f, refractionHeight = side * .26f, blurRadius = if (play) 1.5.dp else 2.dp,
            opticalPressure = touch::pressureForDraw)
}

@Composable
internal fun rememberLensPress(ink: Color = MaterialTheme.colorScheme.onSurface, play: Boolean = false) =
    rememberGlass(GlassMotion.BUTTON, liquidStyle(ink, playButton = play))

internal fun GlassState.pressureForDraw(): Float {
    frame // subscribe during drawing, not composition
    return motion.pressure
}

// Passive observer only. The original clickable/long-press, focus, accessibility and
// player shared elements continue to own the hit target, even during spring overshoot.
@Composable
internal fun Modifier.liquidPress(
    enabled: Boolean = true,
    persistent: Boolean = false,
    play: Boolean = false,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    paintLens: Boolean = true,
    shape: Shape = MeloXShapes.capsule,
    pressState: GlassState? = null,
): Modifier {
    if (!enabled || !liquidEnabled()) return this
    val state = pressState ?: rememberGlass(GlassMotion.BUTTON,
        liquidStyle(ink, interactionOnly = !persistent, playButton = play))
    val style = state.style
    val spot = remember(state) { mutableStateOf(Offset.Unspecified) }
    val motion = state.motion
    val edge = if (paintLens) Modifier else Modifier.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val stroke = Stroke(density * (.4f + .22f * style.thickness))
        val rim = when (style.reflection) {
            QyinStyle.Reflection.CRYSTAL -> .92f
            QyinStyle.Reflection.SUBTLE -> .32f
            else -> .6f
        }
        onDrawWithContent {
            drawContent()
            state.frame
            if (motion.pressure > 0f) {
                val at = spot.value
                if (at != Offset.Unspecified && style.glint && size.minDimension > 0f) {
                    val glint = Brush.radialGradient(listOf(Color.White, Color.Transparent),
                        at, size.minDimension * .93f)
                    drawOutline(outline, glint, alpha = (.17f * rim * motion.pressure * style.shine).coerceAtMost(.4f))
                }
                drawOutline(outline, Color.White, alpha = .34f * rim * motion.pressure, style = stroke)
            }
        }
    }
    return pointerInput(state) {
        try {
            awaitEachGesture {
                val down = awaitFirstDown(false, PointerEventPass.Initial)
                if (down.isConsumed) return@awaitEachGesture
                spot.value = down.position
                motion.begin(state.style.reduced())
                state.wake()
                val span = minOf(size.width, size.height).coerceAtLeast(1).toDouble()
                var moved = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val c = event.changes.singleOrNull()
                    if (c == null || c.id != down.id || c.isConsumed) {
                        state.cancel()
                        break
                    }
                    val delta = c.position - down.position
                    moved = moved || delta.getDistance() > viewConfiguration.touchSlop
                    if (!c.pressed) {
                        val tap = !moved && c.position.x in 0f..size.width.toFloat() &&
                            c.position.y in 0f..size.height.toFloat()
                        motion.end(tap, !tap, state.style)
                        state.wake()
                        break
                    }
                    if (moved && awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) {
                        state.cancel()
                        break
                    }
                    spot.value = c.position
                    motion.drag(delta.x / span, delta.y / span, state.style)
                    state.wake()
                }
            }
        } finally { state.cancel() }
    }.then(if (paintLens && state.outer?.source != null) state.anchor else Modifier).drawWithContent {
        state.frame
        val span = size.minDimension
        if (span < 1f) { drawContent(); return@drawWithContent }
        val x = span * motion.dx
        val y = span * motion.dy
        val round = kotlin.math.abs(size.width - size.height) < 1f
        val sx = if (round) (motion.sx + motion.sy) * .5f + .045f * motion.pulse * style.elasticity
            else 1f + (motion.sx - 1f) * span / size.width.coerceAtLeast(1f)
        val sy = if (round) sx else motion.sy
        if (paintLens) {
            state.lens.draw(drawContext.canvas.nativeCanvas, center.x+x, center.y+y,
                size.width, size.height, sx, sy, motion.pressure, motion.dx*4,
                motion.dy*4, motion.pulse, GlassLens.BUTTON, style, density, state.background(null))
        }
        withTransform({
            translate(x, y)
            if (paintLens) scale(motion.glyph, motion.glyph, center)
            else scale(sx, sy, center)
        }) { this@drawWithContent.drawContent() }
    }.then(edge)
}
