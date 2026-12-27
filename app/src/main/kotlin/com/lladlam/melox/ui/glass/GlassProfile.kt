package com.lladlam.melox.ui.glass

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.roundToInt

internal enum class GlassStyle { Liquid, Soft }

internal enum class LiquidFinish(val title: String, val gain: Float) {
    Natural("自然融合", .56f), Subtle("低调微光", .29f), Crystal("晶莹通透", 1f)
}

internal enum class LiquidTiming { Always, Touch }

internal enum class GlassDial(
    val title: String, val min: Float, val max: Float,
    val liquid: Float, val soft: Float, val step: Float = 1f, val unit: String = "%",
) {
    Clarity("通透度", 0f, 100f, 48f, 68f),
    Refraction("玻璃折射率", 1f, 2.5f, 1.52f, 2f, .01f, ""),
    SmallBlur("小模糊半径", 0f, 400f, 6f, 60f, unit = " px"),
    LargeBlur("大模糊半径", 0f, 400f, 24f, 16f, unit = " px"),
    Direction("光照方向", 0f, 359f, 315f, 315f, unit = "°"),
    Intensity("光照强度", 0f, 100f, 50f, 50f),
    Spread("光照扩散", 1f, 180f, 90f, 90f, unit = "°"),
    Depth("边缘深度", 1f, 100f, 50f, 50f, unit = ""),
    Thickness("玻璃厚度", 1f, 200f, 100f, 160f, unit = ""),
    Curve("边缘曲率", .1f, 4f, 1f, 1f, .05f, ""),
    Dispersion("色散", 0f, 100f, 0f, 12f),
    EdgeLight("边缘提亮", 0f, 100f, 0f, 32f),
    HighlightAngle("提亮角域", 1f, 180f, 30f, 30f, unit = "°"),
    Frost("磨砂强度", 0f, 200f, 100f, 100f),
    Elasticity("按压弹性", 0f, 200f, 100f, 100f),
    Stretch("拖动拉伸", 0f, 200f, 100f, 100f),
    Follow("跟手速度", 35f, 200f, 100f, 100f),
    Release("回弹时长", 35f, 200f, 100f, 100f),
    Material("材质混合", 0f, 100f, 36f, 0f),
    OriginalColor("背景原色保留", 0f, 100f, 22f, 0f),
    Smoothing("圆角柔和度", 0f, 100f, 38f, 0f),
    Readability("文字衬底", 0f, 100f, 55f, 0f),
    Damping("回弹阻尼", 65f, 150f, 100f, 100f),
    TabMode("导航镜片", 0f, 2f, 0f, 0f, unit = ""),
    IconScale("图标放大", 100f, 120f, 112f, 100f),
    TextScale("文字放大", 100f, 115f, 106f, 100f);

    val liquidOnly get() = ordinal >= Frost.ordinal

    fun default(style: GlassStyle) = if (style == GlassStyle.Soft) soft else liquid
    fun normalize(value: Float, style: GlassStyle): Float {
        if (!value.isFinite()) return default(style)
        val increment = if (style == GlassStyle.Liquid && this == Clarity) .01f else step
        val ticks = ((value.coerceIn(min, max) - min) / increment).roundToInt()
        return ((min + ticks * increment) * 100f).roundToInt().div(100f).coerceIn(min, max)
    }
}

internal data class GlassProfile(
    val style: GlassStyle,
    private val overrides: Map<GlassDial, Float> = emptyMap(),
    val finish: LiquidFinish = LiquidFinish.Natural,
    val timing: LiquidTiming = LiquidTiming.Always,
) {
    operator fun get(dial: GlassDial): Float = overrides[dial] ?: dial.default(style)
    fun with(dial: GlassDial, value: Float): GlassProfile {
        if (soft && dial.liquidOnly) return this
        val valid = dial.normalize(value, style)
        return copy(overrides = if (valid == dial.default(style)) overrides - dial else overrides + (dial to valid))
    }

    val soft get() = style == GlassStyle.Soft
    val touchOnly get() = !soft && timing == LiquidTiming.Touch
    val frost get() = if (soft) 1f else get(GlassDial.Frost) / 100f
    val originalColor get() = if (soft) 0f else get(GlassDial.OriginalColor) / 100f
    val smoothing get() = if (soft) 0f else get(GlassDial.Smoothing) / 100f
    val readability get() = if (soft) 0f else get(GlassDial.Readability) / 100f
    val tabZoom get() = !soft && get(GlassDial.TabMode) != 2f
    fun tabScale(icon: Boolean, pressure: Float): Float {
        if (!tabZoom || !pressure.isFinite()) return 1f
        val dial = if (icon) GlassDial.IconScale else GlassDial.TextScale
        val p = pressure.coerceIn(0f, 1f)
        val progress = if (get(GlassDial.TabMode) == 1f) p else p * p * (3f - 2f * p)
        return 1f + progress * (get(dial) * .01f - 1f)
    }
    // A pressed control clears a portion of its coating without changing the
    // blur of its parent, the clipping path, or the physical target.
    fun coat(pressure: Float = 0f): Float {
        val contact = if (pressure.isFinite()) pressure.coerceIn(0f, 1f) else 0f
        return if (soft) 1f else get(GlassDial.Material) * .01f * (1f - .62f * contact)
    }

    fun liquidBlurPx(base: Float, pressure: Float): Float {
        if (soft) return blurPx(base)
        return (blurPx(base) * (.43f + 1.57f * coat(pressure)) *
            (1f - .34f * originalColor)).coerceIn(0f, 100f)
    }
    val thickness get() = get(GlassDial.Thickness) / (if (soft) 160f else 100f)
    val bend get() = ((get(GlassDial.Refraction) - 1f) / (if (soft) 1.55f else .52f))
    fun reflection(pressure: Float): Float = when {
        soft -> 1f
        touchOnly -> finish.gain * pressure.coerceIn(0f, 1f)
        else -> finish.gain
    }
    val original get() = !soft && overrides.isEmpty()
    val opacity get() = 1f - get(GlassDial.Clarity) / 100f
    val light get() = get(GlassDial.Intensity) / 100f
    val edge get() = get(GlassDial.EdgeLight) / 100f
    val angle get() = Math.toRadians(get(GlassDial.Direction).toDouble())
    val dispersion get() = get(GlassDial.Dispersion) / 100f
    val radiusScale = (sqrt(get(GlassDial.Depth) / 50f) / sqrt(get(GlassDial.Curve))).coerceIn(.1f, 1.35f)
    val amountScale = if (original) 1f else (bend * thickness).coerceIn(0f, 2f)

    // Apply the same interaction envelope to refraction, colour separation and lighting.
    fun lensStrength(pressure: Float): Float = when {
        soft -> 0f
        touchOnly -> if (pressure.isFinite()) pressure.coerceIn(0f, 1f) else 0f
        else -> 1f
    }

    // The app renderer samples one layer. Keep the stock per-control radii at liquid defaults.
    fun blurPx(base: Float): Float {
        if (original) return base
        val small = get(GlassDial.SmallBlur)
        val large = get(GlassDial.LargeBlur)
        val mix = .7f * small + .3f * large
        return if (soft) (mix * .65f).coerceAtMost(100f) else (base * mix * frost / 11.4f).coerceAtMost(100f)
    }

    // Xiaomi View.setMiGlass(float[42]). The direction is a unit vector, RGB and alpha
    // use separate slots, and the spread is measured in half turns.
    // The background sampler is specified in dp, independently of the two material radii.
    fun samplingRadius(density: Float): Int {
        val scale = maxOf(get(GlassDial.SmallBlur) / 60f, get(GlassDial.LargeBlur) / 16f).coerceIn(0f, 1f)
        return (40f * density * scale).roundToInt().coerceIn(0, 400)
    }
    fun material(dark: Boolean): FloatArray {
        val tint = if (dark) .22f else .98f
        return floatArrayOf(
            0f, 1f / 3, 2f / 3, 1f, 0f, 1f, 0f, 0f, 0f, 1f, 0f,
            tint, tint, tint, 0f, 0f, 0f, 1f, 1f,
            get(GlassDial.Depth), get(GlassDial.Curve), get(GlassDial.Thickness),
            0f, 0f, 0f, sin(angle).toFloat(), cos(angle).toFloat(), 1f,
            light, 0f, get(GlassDial.Spread) / 180f, 1.17647f, get(GlassDial.Refraction),
            1f, 0f, 1f, opacity, 0f, 0f, 0f, 0f, 0f,
        )
    }

    fun bloom() = floatArrayOf(
        get(GlassDial.HighlightAngle), 1f, sin(angle).toFloat(), cos(angle).toFloat(),
        1f, light * .2f, 0f, get(GlassDial.Spread) / 180f, 0f, 0f, 0f, 0f,
    )
}
