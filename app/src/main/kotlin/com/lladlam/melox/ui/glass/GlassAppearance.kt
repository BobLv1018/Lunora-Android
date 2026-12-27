package com.lladlam.melox.ui.glass

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import kotlin.math.cos
import kotlin.math.sin

// Page layout and glass material are independent. Preview drags never write to disk.
internal object GlassAppearance {
    internal const val STYLE = "glass_style"
    private val plain = GlassProfile(GlassStyle.Liquid)
    val rendered: GlassProfile
        get() = if (MeloXSettingsRuntime.frostedGlassEnabled ||
            (!current.soft && LanyinMotionGlobal.tier.frostedFallback)) plain else current
    private val light = GlassBank("_light")
    private val night = GlassBank("_dark")
    var dark by mutableStateOf(false)
    fun bank(dark: Boolean) = if (dark) night else light
    val current get() = bank(dark).current
    fun load(context: Context) {
        MeloXSettingsRuntime.frostedGlassEnabled = MeloXSettingsPreferences.boolean(context, "player_frosted_glass", false)
        light.load(context)
        night.load(context)
    }
}

internal class GlassBank(private val suffix: String) {
    private val STYLE = GlassAppearance.STYLE
    private fun readString(c: Context, k: String, fallback: String) =
        MeloXSettingsPreferences.string(c, k + suffix, MeloXSettingsPreferences.string(c, k, fallback))
    private fun readFloat(c: Context, k: String, fallback: Float) =
        MeloXSettingsPreferences.float(c, k + suffix, MeloXSettingsPreferences.float(c, k, fallback))
    private val FINISH = "glass_Liquid_finish"
    private val TIMING = "glass_Liquid_timing"
    private val OLD_THICKNESS = "glass_Liquid_Thickness"
    private fun key(style: GlassStyle, dial: GlassDial) =
        if (style == GlassStyle.Liquid && dial == GlassDial.Thickness) "glass_Liquid_ThicknessPct"
        else "glass_${style.name}_${dial.name}"
    var current by mutableStateOf(GlassProfile(GlassStyle.Liquid))
        private set

    fun load(context: Context) {
        val name = readString(context, STYLE, GlassStyle.Liquid.name)
        val style = GlassStyle.entries.firstOrNull { it.name == name } ?: GlassStyle.Liquid
        val initial = if (style == GlassStyle.Soft) GlassProfile(style) else {
            val finish = readString(context, FINISH, "")
            val timing = readString(context, TIMING, "")
            GlassProfile(style, finish = LiquidFinish.entries.find { it.name == finish } ?: LiquidFinish.Natural,
                timing = LiquidTiming.entries.find { it.name == timing } ?: LiquidTiming.Always)
        }
        current = GlassDial.entries.fold(initial) { profile, dial ->
            if (profile.soft && dial.liquidOnly) return@fold profile
            val fallback = if (!profile.soft && dial == GlassDial.Thickness)
                readFloat(context, OLD_THICKNESS, 160f) / 1.6f else dial.default(style)
            profile.with(dial, readFloat(context, key(style, dial), fallback))
        }
    }

    fun preset(context: Context, finish: LiquidFinish) {
        if (current.soft) return
        val timing = if (finish == LiquidFinish.Subtle) LiquidTiming.Touch else LiquidTiming.Always
        current = current.copy(finish = finish, timing = timing)
        MeloXSettingsPreferences.setString(context, FINISH + suffix, finish.name)
        MeloXSettingsPreferences.setString(context, TIMING + suffix, timing.name)
    }

    fun timing(context: Context, timing: LiquidTiming) {
        if (current.soft) return
        current = current.copy(timing = timing)
        MeloXSettingsPreferences.setString(context, TIMING + suffix, timing.name)
    }

    fun select(context: Context, style: GlassStyle) {
        if (this === GlassAppearance.bank(GlassAppearance.dark) && MeloXSettingsRuntime.frostedGlassEnabled) {
            MeloXSettingsPreferences.setBoolean(context, "player_frosted_glass", false)
        }
        MeloXSettingsPreferences.setString(context, STYLE + suffix, style.name)
        load(context)
    }

    fun update(context: Context, dial: GlassDial, value: Float) {
        val profile = current.with(dial, value)
        if (profile == current) return
        current = profile
        MeloXSettingsPreferences.setFloat(context, key(profile.style, dial) + suffix, profile[dial])
    }

    fun reset(context: Context) {
        val style = current.style
        current = GlassProfile(style)
        for (dial in GlassDial.entries) {
            if (!current.soft || !dial.liquidOnly)
                MeloXSettingsPreferences.setFloat(context, key(style, dial) + suffix, dial.default(style))
        }
        if (!current.soft) {
            MeloXSettingsPreferences.setString(context, FINISH + suffix, current.finish.name)
            MeloXSettingsPreferences.setString(context, TIMING + suffix, current.timing.name)
        }
    }
}

internal val LocalGlassPreview = compositionLocalOf<GlassProfile?> { null }

@Composable
internal fun glassProfile() = LocalGlassPreview.current ?: GlassAppearance.rendered

internal fun GlassProfile.surface(color: Color): Color {
    if (original || color == Color.Unspecified || color.alpha == 0f) return color
    // Do not wash out prominent accent actions or labels.
    if (color.alpha >= .85f && maxOf(color.red, color.green, color.blue) -
        minOf(color.red, color.green, color.blue) > .2f) return color
    return color.copy(alpha = (color.alpha * opacity / .52f).coerceIn(0f, 1f))
}

// Readability floor only for content surfaces. Bottom navigation and mini-player
// use surface() directly and retain their own backdrop sampling and tint.
internal fun GlassProfile.contentSurface(color: Color, container: Color = Color.Unspecified): Color {
    val adjusted = surface(color)
    if (!soft || color == Color.Unspecified || color.alpha == 0f ||
        maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue) > .2f) return adjusted
    // Low-alpha foreground washes (e.g. onBackground at 5%) are overlays.
    // Resolve their hue over the theme before enforcing the panel opacity floor.
    val backing = if (container != Color.Unspecified && color.alpha <= .25f)
        color.compositeOver(container.copy(alpha = 1f)) else color
    return backing.copy(alpha = maxOf(adjusted.alpha, .58f + .34f * opacity))
}

// The same lighting also covers Compose-only surfaces and devices without Xiaomi View methods.
internal fun Modifier.glassLighting(shape: Shape, profile: GlassProfile, dark: Boolean, pressure: Float = 0f): Modifier {
    if (!profile.soft && (MeloXSettingsRuntime.frostedGlassEnabled || LanyinMotionGlobal.tier.frostedFallback)) return this
    val gain = profile.reflection(pressure)
    if (gain <= .001f) return this
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val ray = Offset(sin(profile.angle).toFloat(), -cos(profile.angle).toFloat())
        val extent = (size.width * kotlin.math.abs(ray.x) + size.height * kotlin.math.abs(ray.y)) / 2f
        val offset = ray * (extent.coerceAtLeast(1f) * (.65f + profile[GlassDial.Spread] / 225f))
        val start = size.center + offset
        val end = size.center - offset
        val glow = profile.light * (if (profile.soft) .25f else .14f * gain) * (if (dark) .65f else 1f)
        val fringe = profile.dispersion
        val sheen = Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = glow),
                Color(0xFFB4CAFF).copy(alpha = glow * .26f),
                Color(0xFFFFD8EE).copy(alpha = glow * .51f),
            ), start, end,
        )
        val edge = Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = (.48f * profile.light + .47f * profile.edge)),
                Color(0xFF99D9FF).copy(alpha = fringe * .65f),
                Color.White.copy(alpha = .10f * profile.light),
                Color(0xFFFF9BCF).copy(alpha = fringe * .55f),
                if (dark) Color.White.copy(alpha = .48f * profile.edge) else Color(0xFF364661).copy(alpha = .19f + .22f * profile.edge),
            ), start, end,
        )
        val stroke = Stroke((.65f + profile[GlassDial.HighlightAngle] / 130f + fringe * 1.4f).dp.toPx())
        onDrawWithContent {
            if (!dark) drawOutline(outline, Color(0xFF405981), alpha = .065f * gain)
            drawOutline(outline, sheen)
            drawContent()
            drawOutline(outline, edge, alpha = gain, style = stroke)
        }
    }
}
