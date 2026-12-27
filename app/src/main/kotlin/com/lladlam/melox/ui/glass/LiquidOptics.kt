// Single-input GPU adaptation of Qyin Liquid Glass 3.0 GlassShader.
// Copyright (c) 2026 Qyin24, MIT. See assets/licenses/Qyin-Liquid-Glass.txt.
package com.lladlam.melox.ui.glass

import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.geometry.isSpecified
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.effects.runtimeShaderEffect
import com.kyant.shapes.RoundedRectangularShape
import kotlin.math.cos
import kotlin.math.sin

// Backdrop supplies a registered, prefiltered image. Keep the glass in its original
// coordinate space, including blur padding. Never copy a hardware layer to the CPU.
internal const val LiquidOpticsShader = """
uniform shader content;
uniform float2 halfSize;
uniform float4 corners;
uniform float2 sun;
uniform float4 lensParams;
uniform float4 lighting;
uniform float2 geometry;
uniform float2 touch;
// Qyin 3.0 material, clarity, corner smoothing and signed text protection.
uniform float4 surface;
half4 readable(half4 pixel, float2 local) {
    if (abs(surface.w) < .001 || pixel.a <= .001) return pixel;
    float2 edge = halfSize - abs(local);
    float inset = min(edge.x, edge.y) / max(1., min(halfSize.x,halfSize.y));
    float zone = smoothstep(.04, .42, inset);
    float lum = dot(float3(pixel.rgb),float3(.2126,.7152,.0722)) / max(.001,float(pixel.a));
    float risk = surface.w < 0. ? smoothstep(.18,.84,lum) : 1.-smoothstep(.16,.82,lum);
    float target = surface.w < 0. ? 0. : float(pixel.a);
    return half4(half3(mix(float3(pixel.rgb), float3(target), risk*.44*abs(surface.w)*zone)),pixel.a);
}
float band(float x, float w) {
    float t = x / w;
    return exp(-t*t);
}
half4 main(float2 pos) {
    float density = geometry.x;
    float2 local = pos - geometry.y - halfSize;
    float radius = local.y < 0.0 ? (local.x < 0.0 ? corners.x : corners.y)
                                 : (local.x < 0.0 ? corners.w : corners.z);
    float2 delta = abs(local) - halfSize + radius;
    float2 side = max(delta, float2(0.0));
    float sideLen = length(side);
    // Blend the two normals near an unrounded corner instead of crossing a
    // discontinuity when the aspect ratio or the physical pixel grid changes.
    float aa = max(.75, density*.62);
    float mixX = smoothstep(-aa, aa, delta.x-delta.y);
    float2 face = mix(float2(mixX,1.-mixX), side/max(.001,sideLen), smoothstep(0.,aa,sideLen));
    float extent = min(halfSize.x,halfSize.y);
    // Ease the optical normal near rounded shoulders. Keep true circles and
    // the carrier's clipping path unchanged, even while the window resizes.
    float ease = surface.z * smoothstep(0.,.28,1.-radius/extent) * smoothstep(0.,aa,radius);
    face = mix(face,face*face*face,.42*ease);
    float2 normal = face / max(.001, length(face));
    normal *= sign(local);
    float distanceIn = max(0.,radius - sideLen - min(0.,max(delta.x,delta.y)));
    // Keep a clear centre and stop a bent ray from crossing the medial axis
    // (particularly visible on the short side of a pill or a small button).
    float height = max(.5, min(lensParams.x * (1.-.24*surface.y), extent*.82));
    if (distanceIn > height + density * 5.) return readable(content.eval(pos),local);
    float t = clamp(1. - distanceIn/height, 0., 1.);
    // Monotone displacement. An unbounded square-root rim folds the source
    // back onto itself at high strength. The zero inner slope avoids a seam.
    float roll = t*t*(1.75-.75*t);
    float path = height * lensParams.y * roll * (1.-.34*surface.y) * (1.+.12*touch.x);
    float2 lo = float2(geometry.y + .5);
    float2 hi = 2.*halfSize + geometry.y - .5;
    float2 ray = clamp(pos - normal*path,lo,hi);
    half4 raw = content.eval(ray);
    float3 body = float3(raw.rgb);
    if (lensParams.z > 0.001 && path > .001) {
        float2 shift = normal * lensParams.z * min(path*.17, roll * density * 1.5);
        // Samples are premultiplied. Transparent neighbours must not darken
        // the rim or lend their alpha to another colour channel.
        half4 redTap = content.eval(clamp(ray+shift,lo,hi));
        half4 blueTap = content.eval(clamp(ray-shift,lo,hi));
        body.r += float(redTap.r)*float(raw.a)-body.r*float(redTap.a);
        body.b += float(blueTap.b)*float(raw.a)-body.b*float(blueTap.a);
    }
    if (lensParams.w < .001) return readable(half4(half3(clamp(body,0.,float(raw.a))),raw.a),local);
    float d = distanceIn / density;
    float nd = 1.-t;
    float alignment = dot(normal, sun);
    float head = max(0.,alignment);
    float tail = max(0.,-alignment);
    float facet = pow(min(1.,abs(alignment)), lighting.z);
    float tilt = dot(normal, float2(-sun.y,sun.x));
    float rim = band(d-.63,.43+.62/density);
    float line = band(d-1.35*(.72+.22*tilt+.23*touch.x),.48+.35/density);
    float pool = pow(tail,7.);
    float spark = pow(head,22.);
    float caustic = band(nd-.235-.035*tilt,.095) * smoothstep(1.,4.,height/density);
    float2 mirrorPoint = halfSize + clamp(local*float2(.91,-1.4)-sun*height*.48, -halfSize+.5,halfSize-.5);
    half4 reflected = content.eval(mirrorPoint+geometry.y);
    float3 field = float3(reflected.rgb)*float(raw.a) + body*(1.-float(reflected.a));
    float luma = dot(field,float3(.2126,.7152,.0722));
    float3 tint = clamp(float3(.944,.974,1.) + (field-luma)*.52,.74,1.115);
    float gain = lensParams.w * (1.-.28*surface.y);
    float daylight = smoothstep(.38,.92,luma);
    // Qyin button finish: a directional glint and a pool on the opposite
    // edge. No uniform secondary white ring around the transport icons.
    float spec = rim*(.055+.68*facet) + line*(.40*pow(head,5.)+.10*pow(tail,11.));
    spec += caustic*(.21*pool+.26*spark)*touch.y;
    spec += lighting.y * band(d-1.25, lighting.w) * (.09+.52*facet);
    float shoulder = band(nd-.25,.21)*t;
    body = mix(body, field, (.19*t*t+.20*shoulder)*gain*touch.y*(.72+.76*surface.x));
    body *= 1. - ((.065+.055*daylight)*t*t+.06*shoulder)*gain*touch.y;
    body *= 1. - .13*daylight*gain*band(d-1.05,.52+.35/density)*(.32+.68*tail);
    float3 gleam = tint*(spec*lighting.x*(1.+.28*touch.x)*(1.-.24*daylight));
    body += max(float3(0.), float(raw.a)-body) * (1.-exp(-gleam*gain*1.26));
    return readable(half4(half3(clamp(body,0.,float(raw.a))),raw.a),local);
}
"""

/** Maximum displacement in units of lens height. The largest derivative
 * of 1.75t² − .75t³ is 1.362. Including dispersion, .60 × 1.362 × 1.17 < 1. */
internal fun liquidRayFraction(depth: Float, travel: Float): Float {
    if (!depth.isFinite() || !travel.isFinite() || depth <= 0f || travel <= 0f) return 0f
    return .60f / (1f + .51f * depth / travel)
}

@Volatile private var retryOpticsAt = 0L

// Called only from meloXGlassBackdrop's hardware/API 33+ path. Failure keeps the
// existing Backdrop lens available on drivers that reject the custom program.
internal fun BackdropEffectScope.liquidOptics(
    profile: GlassProfile, height: Float, travel: Float, pressure: Float,
    readZone: Float = 0f,
): Boolean {
    if (profile.soft) return false
    // onAttach runs before onRemeasured. Size.Unspecified contains NaNs, which
    // also pass a simple '< 2' check and make CornerBasedShape throw.
    if (!size.isSpecified || !canDrawLiquidLens(size.width, size.height, density, padding, height, travel)) return true
    val contact = if (pressure.isFinite()) pressure.coerceIn(0f, 1f) else 0f
    val strength = profile.lensStrength(contact)
    if (strength <= .001f) return true
    if (retryOpticsAt != 0L && android.os.SystemClock.uptimeMillis() < retryOpticsAt) return false
    // Continuous rounded rectangles use a generic path. Read their actual
    // per-corner sizes, rather than treating every compact card as a capsule.
    val continuous = (shape as? RoundedRectangularShape)?.corners(size, layoutDirection, this)
    val outline = try {
        if (continuous == null) shape.createOutline(size, layoutDirection, this) else null
    } catch (_: IllegalArgumentException) {
        return true
    }
    val rect = (outline as? Outline.Rounded)?.roundRect
    if (outline is Outline.Generic) return true // No rectangular lens over an arbitrary path.
    val w = size.width * .5f
    val h = size.height * .5f
    val pad = padding
    val scale = density
    val depth = height * profile.radiusScale * profile.thickness
    val fraction = liquidRayFraction(depth, travel * profile.amountScale * strength)
    return try {
        runtimeShaderEffect("LunoraLiquidOpticsV3", LiquidOpticsShader, "content") {
            setFloatUniform("halfSize", w, h)
            setFloatUniform("corners", continuous?.topLeft ?: rect?.topLeftCornerRadius?.x ?: 0f,
                continuous?.topRight ?: rect?.topRightCornerRadius?.x ?: 0f,
                continuous?.bottomRight ?: rect?.bottomRightCornerRadius?.x ?: 0f,
                continuous?.bottomLeft ?: rect?.bottomLeftCornerRadius?.x ?: 0f)
            setFloatUniform("geometry", scale, pad)
            setFloatUniform("sun", sin(profile.angle).toFloat(), -cos(profile.angle).toFloat())
            setFloatUniform("lighting", profile.light*2f, profile.edge,
                (360f / profile[GlassDial.Spread]).coerceIn(2f, 36f), .7f + profile[GlassDial.HighlightAngle]/65f)
            setFloatUniform("lensParams", depth, fraction, profile.dispersion, profile.reflection(contact))
            setFloatUniform("touch", contact, profile.amountScale.coerceAtMost(1f) * strength)
            setFloatUniform("surface", profile.coat(contact), profile.originalColor, profile.smoothing,
                readZone * profile.readability * strength)
        }
        true
    } catch (e: RuntimeException) {
        retryOpticsAt = android.os.SystemClock.uptimeMillis() + 30_000L
        android.util.Log.w("LiquidOptics", "Using Backdrop lens", e)
        false
    }
}

internal fun canDrawLiquidLens(width: Float, height: Float, density: Float, padding: Float,
                              depth: Float, travel: Float): Boolean =
    width.isFinite() && width >= 2f && height.isFinite() && height >= 2f &&
        density.isFinite() && density > 0f && padding.isFinite() &&
        depth.isFinite() && depth > 0f && travel.isFinite() && travel >= 0f
