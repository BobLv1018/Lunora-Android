package com.lladlam.melox.ui.discovery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.LayoutDirection
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlin.math.sin

// Draw only on the host. Focus, IME composition, text selection and all trailing
// actions keep the same nodes and hit rectangles throughout the transition.
@Composable
internal fun Modifier.festivalSearchTrim(
    event: Festival?,
    editing: Boolean = false,
    hasQuery: Boolean = false,
    shortcut: Boolean = false,
): Modifier {
    if (event == null) return this
    val motion = !MeloXSettingsRuntime.reduceMotion && LanyinMotionGlobal.tier != LanyinMotionTier.Low
    val dark = MaterialTheme.colorScheme.onSurface.luminance() > .5f
    val tucked = animateFloatAsState(if (editing || hasQuery) 1f else 0f,
        tween(if (motion) 240 else 0), label = "festival ornaments")
    val phase = remember(event, motion) { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(phase) {
        if (motion) phase.animateTo(1f, tween(3500, easing = LinearEasing))
    }
    return drawWithCache {
        val d = density
        val w = size.width / d
        val h = size.height / d
        val winter = event.style == FestivalStyle.Winter
        val gold = if (dark) Color(0xFFFBD886) else Color(0xFFB47525)
        val pearl = if (dark) Color(0xFFECFAFF) else Color(0xFF508397)
        val red = Color(0xFFDF4344)
        val accent = when (event.style) {
            FestivalStyle.Stars -> if (dark) Color(0xFFB0C5FF) else Color(0xFF7963CC)
            FestivalStyle.Petals -> Color(0xFFED799B)
            else -> red
        }
        val inset = minOf(w * .19f, h * .42f)
        val span = w - 2 * inset
        val cord = Path().apply {
            moveTo(inset, 2.6f)
            quadraticTo(w / 2, 7.2f, w - inset, 2.6f)
        }
        val wire = Stroke(.92f, cap = StrokeCap.Round)
        val ribbon = Color(0xFFFFD580)
        val wrap = Brush.linearGradient(listOf(Color(0xFFFF7270), red, Color(0xFFA72136)), Offset(-7f,-4f), Offset(8f,7f))
        val lamps = (span / 33f).toInt().coerceIn(3, 13)
        val mirror = layoutDirection == LayoutDirection.Rtl
        onDrawWithContent {
            drawContent()
            if (w < 86f || h < 30f) return@onDrawWithContent
            val t = phase.value * 6.283185f
            // A pasted or restored query can arrive before the focus animation.
            // Immediately reserve the middle band for real characters.
            val lift = if (hasQuery) 1f else tucked.value
            val swing = sin(t) * (1f - lift)
            translate(if (mirror) size.width else 0f, 0f) {
                scale(if (mirror) -d else d, d, Offset.Zero) {
                    drawPath(cord, gold, alpha = .78f, style = wire)
                    repeat(lamps) { i ->
                        val f = (i + 1f) / (lamps + 1)
                        val bulb = Offset(inset + span * f, 3.6f + 9.2f * f * (1 - f))
                        val a = .8f + .2f * sin(t * 2 + i * 2.2f)
                        drawCircle(gold, 2.65f, bulb, .17f * a)
                        drawCircle(if (i % 3 == 0) accent else gold, 1.22f, bulb, a)
                        drawCircle(Color.White, .48f, bulb - Offset(.28f, .28f), a * .88f)
                    }
                    if (winter) {
                        repeat(2) { side ->
                            val left = side == 0
                            translate(if (left) inset else w - inset, 3f) {
                                scale(if (left) 1f else -1f, 1f, Offset.Zero) {
                                    rotate(-10f, Offset.Zero) { pineTip(dark, red, w < 175f) }
                                }
                            }
                        }
                    }
                    if (w >= 158f) {
                        val depth = if (shortcut || h < 50f) 0f else 1f - lift
                        val x = w * .54f
                        val lamp = event.style == FestivalStyle.Lantern
                        repeat(2) { i ->
                            val px = x + i * 12f
                            val center = Offset(px + swing * (1.1f + i), 8.6f + depth * (2f + i * 3.2f))
                            val radius = 2.2f + depth * (1f + i * .55f)
                            drawLine(gold, Offset(px, 4.3f), center, .8f)
                            if (winter || lamp) {
                                drawCircle(if (i == 0 && winter) gold else accent, radius, center)
                                drawCircle(Color.White, radius * .25f, center - Offset(.32f, .42f) * radius, .85f)
                                drawLine(ribbon, center - Offset(radius * .8f, 0f), center + Offset(radius * .8f, 0f), .7f)
                                if (lamp) drawLine(gold, center + Offset(0f, radius), center + Offset(0f, radius + 2f), .8f)
                            } else {
                                sparkle(center, radius, accent, event.style == FestivalStyle.Petals)
                            }
                        }
                    }
                    if (winter && w >= if (shortcut) 132f else 210f) {
                        val cx = if (shortcut) w - 23f else w - 77f + lift * 19f
                        val cy = if (shortcut) h * .53f else h * .51f * (1f - lift) + 8.4f * lift
                        val zoom = if (shortcut) .85f else 1f - lift * .48f
                        translate(cx, cy) {
                            scale(zoom, zoom, Offset.Zero) {
                                rotate(9f + swing * 4f, Offset.Zero) { parcel(wrap, ribbon, wire) }
                            }
                        }
                        if (w >= 260f) {
                            sparkle(Offset(w * .28f, 9f), 2.35f, pearl, false)
                            sparkle(Offset(w * .72f, 3.2f), 2f, pearl, false)
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.pineTip(dark: Boolean, red: Color, narrow: Boolean) {
    val green = if (dark) Color(0xFF73B69B) else Color(0xFF227264)
    val tip = if (dark) Color(0xFFC1DAC2) else Color(0xFF619879)
    val count = if (narrow) 6 else 10
    drawLine(green, Offset(-5f, 2f), Offset(count * 2f, 1f), 1.3f, StrokeCap.Round)
    repeat(count) { i ->
        val point = Offset(i * 2f, 1.3f)
        val length = 3f + 2f * sin(i * 3.14f / count)
        drawLine(green, point, point + Offset(length, -3.2f), 1.25f, StrokeCap.Round)
        drawLine(tip, point, point + Offset(length, 3.3f), 1.1f, StrokeCap.Round)
        drawLine(green, point, point + Offset(length + 1f, 1.8f), .85f, StrokeCap.Round)
    }
    drawCircle(red, 1.95f, Offset(1f, 2f))
    drawCircle(Color(0xFFFF7E65), 1.4f, Offset(4f, 3f))
}

private fun DrawScope.sparkle(at: Offset, radius: Float, tone: Color, petals: Boolean) {
    repeat(6) { i ->
        rotate(60f * i, at) {
            if (petals) drawCircle(tone, radius * .43f, at + Offset(0f, radius * .7f))
            else drawLine(tone, at, at + Offset(0f, radius), .85f, StrokeCap.Round)
        }
    }
    drawCircle(Color.White, radius * .32f, at)
}

private fun DrawScope.parcel(wrap: Brush, ribbon: Color, wire: Stroke) {
    drawRoundRect(wrap, Offset(-8f,-4f), Size(16f,12f), CornerRadius(1.5f))
    drawRoundRect(Color(0xFFFC6055), Offset(-9f,-5f), Size(18f,4f), CornerRadius(1f))
    drawLine(Color(0xFF9B2331), Offset(-8f,-1f), Offset(8f,-1f), .65f)
    drawRect(ribbon, Offset(-1.65f,-5f), Size(3.3f,13f))
    repeat(2) { side ->
        rotate(if (side == 0) 27f else -27f, Offset(0f, -5f)) {
            drawOval(ribbon, Offset(if (side == 0) -7f else 0f, -8.8f), Size(7f,3.8f), style = wire)
        }
    }
    drawCircle(ribbon, 1.35f, Offset(0f,-5f))
}
