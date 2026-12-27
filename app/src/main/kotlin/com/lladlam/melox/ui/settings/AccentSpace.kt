package com.lladlam.melox.ui.settings

import androidx.core.graphics.ColorUtils
import me.tatarka.google.material.hct.Hct
import kotlin.math.*

internal data class AccentPoint(val hue: Float, val x: Float, val y: Float)

// Coordinates are normalized from left to right and from bottom to top.
// Keep the requested coordinates even when the display gamut clips the RGB result.
internal enum class AccentSpace {
    HSB, HSL, HCT, Lab, LCH;

    fun point(rgb: Int): AccentPoint {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(rgb, hsl)
        val (h, s, l) = hsl
        return when (this) {
            HSB -> {
                val v = l + s * min(l, 1f - l)
                AccentPoint(h, if (v <= 0f) 0f else 2f * (1f - l / v), v)
            }
            HSL -> AccentPoint(h, s, l)
            HCT -> Hct.fromInt(rgb).let { AccentPoint(it.hue.toFloat(), (it.chroma / 150).toFloat(), (it.tone / 100).toFloat()) }
            Lab, LCH -> {
                val lab = DoubleArray(3)
                ColorUtils.colorToLAB(rgb, lab)
                val (light, a, b) = lab
                if (this == Lab) AccentPoint(light.toFloat(), ((a + 128) / 255).toFloat(), ((b + 128) / 255).toFloat())
                else AccentPoint(((Math.toDegrees(atan2(b, a)) + 360) % 360).toFloat(),
                    (hypot(a, b) / 150).toFloat(), (light / 100).toFloat())
            }
        }
    }

    fun rgb(point: AccentPoint): Int {
        val (h, s, v) = point
        return when (this) {
            HSB -> {
                val l = v * (1f - s / 2)
                val d = min(l, 1f - l)
                ColorUtils.HSLToColor(floatArrayOf(h, if (d <= 0f) 0f else (v - l) / d, l))
            }
            HSL -> ColorUtils.HSLToColor(floatArrayOf(h, s, v))
            HCT -> Hct.from(h.toDouble(), s * 150.0, v * 100.0).toInt()
            Lab -> ColorUtils.LABToColor(h.toDouble(), s * 255.0 - 128, v * 255.0 - 128)
            LCH -> {
                val angle = Math.toRadians(h.toDouble())
                ColorUtils.LABToColor(v * 100.0, s * 150 * cos(angle), s * 150 * sin(angle))
            }
        }
    }
}
