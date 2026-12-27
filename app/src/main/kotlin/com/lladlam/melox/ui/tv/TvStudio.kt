package com.lladlam.melox.ui.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lladlam.melox.ui.artwork.MoonlitCover
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.settings.*
import kotlin.math.ceil
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.lladlam.melox.ui.glass.*

// Keep TV optics independent of the touch device's press-only and drag presets.
internal const val TvClarity = "tv_glass_clarity"
internal const val TvBend = "tv_glass_refraction"
internal const val TvBlur = "tv_glass_blur"
internal const val TvLight = "tv_glass_light"
internal const val TvMaterial = "tv_glass_material"
internal const val TvOriginalColor = "tv_glass_original_color"

@Composable
internal fun tvGlass() : GlassProfile {
    val clarity = sceneValue(TvClarity, 58f, 100f)
    val bend = sceneValue(TvBend, 52f, 100f)
    val light = sceneValue(TvLight, 55f, 100f)
    val material = sceneValue(TvMaterial, 36f, 100f)
    val original = sceneValue(TvOriginalColor, 22f, 100f)
    return remember(clarity, bend, light, material, original) {
        GlassProfile(GlassStyle.Liquid)
            .with(GlassDial.Material, material)
            .with(GlassDial.OriginalColor, original)
            .with(GlassDial.Clarity, clarity)
            .with(GlassDial.Refraction, 1f + bend / 100f)
            .with(GlassDial.Intensity, light)
            .with(GlassDial.EdgeLight, light * .52f)
    }
}

@Composable
internal fun tvBlurRadius() =
    sceneValue(TvBlur, 6f, if (LanyinMotionGlobal.tier == LanyinMotionTier.High) 18f else 9f).dp

@Composable
internal fun tvCanRefract() = android.os.Build.VERSION.SDK_INT >= 33 &&
    LanyinMotionGlobal.tier != LanyinMotionTier.Low &&
    androidx.compose.ui.platform.LocalView.current.isHardwareAccelerated

// A spread occupies the whole left edge. The unmasked centre of the square remains
// just left of the lyric column, even on 4:3 devices and very wide TV windows.
internal const val StudioLyricsStart = .429f

/** Preserve the sleeve's hue while keeping the white type legible over pale artwork. */
private fun studioTone(palette: ArtworkDynamicPalette): Color {
    if (palette === ArtworkDynamicPalette.Fallback) return Color(0xff513755)
    val cells = palette.cells
    val swatch = cells.maxByOrNull {
        val peak = maxOf(it.red, it.green, it.blue)
        val chroma = peak - minOf(it.red, it.green, it.blue)
        chroma * (1f - kotlin.math.abs(peak - .68f) * .55f)
    } ?: palette.average
    val sample = lerp(palette.average, swatch, .48f)
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(sample.toArgb(), hsl)
    hsl[1] = (hsl[1] * 1.12f).coerceAtMost(.86f)
    hsl[2] = (.14f + hsl[2] * .43f).coerceIn(.17f, .42f)
    val tone = Color(ColorUtils.HSLToColor(hsl))
    return lerp(tone, Color(0xff0a0911), (1f - .145f / tone.luminance().coerceAtLeast(.145f)) * .56f)
}

@Composable
internal fun TvStudio(
    palette: ArtworkDynamicPalette, immersive: Boolean, glassPreview: Boolean = false,
    content: @Composable (State<Float>, Color) -> Unit,
) {
    val low = LanyinMotionGlobal.tier == LanyinMotionTier.Low
    val still = MeloXSettingsRuntime.reduceMotion
    val duration = if (still) 0 else if (low) 180 else 360
    val amount = animateFloatAsState(if (immersive) 1f else 0f, tween(duration), label = "TV artwork spread")
    val tone by animateColorAsState(remember(palette) { studioTone(palette) },
        tween(if (low || still) 0 else 460), label = "TV sleeve colour")
    // Use a cinema surface in both system themes. The user-selected light/dark
    // wallpaper still comes from the actual theme's Player slot.
    val base = MaterialTheme.colorScheme
    val scheme = remember(base, tone) {
        base.copy(surface = Color(0xff170f16), onSurface = Color.White,
            onSurfaceVariant = Color.White.copy(alpha = .77f),
            primary = lerp(tone, Color.White, .76f))
    }
    MaterialTheme(colorScheme = scheme) {
        Box(Modifier.fillMaxSize()) {
            // Record only the backdrop. The lyric layers and the controls never sample themselves.
            val backdrop = if (tvCanRefract()) rememberLayerBackdrop() else null
            val withImage = stringSetting(sceneSlot(BackgroundScene.Player).key).isNotBlank()
            Box(Modifier.matchParentSize().then(if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop))) {
                TvBackdrop(BackgroundScene.Player, palette)
                Box(Modifier.matchParentSize().drawWithCache {
                    val cells = palette.cells
                    fun pool(x: Float, y: Float, color: Color) = Brush.radialGradient(
                        listOf(color.copy(alpha = .82f), color.copy(alpha = .58f), color.copy(alpha = 0f)),
                        Offset(size.width * x, size.height * y), size.width * .42f)
                    val middle = pool(.5f, .15f, cells.getOrNull(cells.size / 2) ?: tone)
                    val right = pool(1.05f, .48f, cells.lastOrNull() ?: tone)
                    val floor = pool(.36f, .82f, cells.firstOrNull() ?: tone)
                    val shade = Brush.verticalGradient(0f to Color(0x61070810), .52f to Color(0x74070810),
                        .76f to Color(0x90070810), 1f to Color(0xcc070810))
                    onDrawBehind {
                        drawRect(tone.copy(alpha = if (withImage) .15f else .54f))
                        if (!withImage) {
                            drawRect(middle)
                            drawRect(right)
                            if (!low) drawRect(floor)
                        }
                        drawRect(shade)
                    }
                })
                if (glassPreview) {
                    androidx.compose.foundation.Image(remember { MoonlitCover() }, null,
                        Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                }
            }
            CompositionLocalProvider(LocalMeloXBackdrop provides backdrop, LocalGlassPreview provides tvGlass()) {
                content(amount, tone)
            }
        }
    }
}

/** This wash is above the expanding sleeve, underneath the text. Its opaque
 * seam occurs before the right edge of the square. No full-screen blur target. */
@Composable
internal fun TvStudioBlend(amount: State<Float>, tone: Color) {
    val low = LanyinMotionGlobal.tier == LanyinMotionTier.Low
    Box(Modifier.fillMaxSize().drawWithCache {
        val seam = Brush.horizontalGradient(
            0f to tone.copy(alpha = 0f),
            .245f to tone.copy(alpha = 0f),
            .305f to tone.copy(alpha = .10f),
            .36f to tone.copy(alpha = .47f),
            .418f to tone.copy(alpha = .91f),
            .456f to tone,
            .72f to lerp(tone, Color.Black, .05f),
            1f to lerp(tone, Color.Black, .20f),
        )
        val bloom = if (low) null else Brush.radialGradient(
            listOf(lerp(tone, Color.White, .36f).copy(alpha = .55f), tone.copy(alpha = 0f)),
            center = Offset(size.width * .88f, size.height * .19f), radius = size.width * .48f)
        val shadow = Brush.linearGradient(
            listOf(Color.Transparent, Color(0x120b030e), Color(0x9a090211)),
            start = Offset(size.width * .59f, size.height * .38f),
            end = Offset(size.width, size.height))
        onDrawBehind {
            val opacity = amount.value
            if (opacity > 0f) {
                drawRect(seam, alpha = opacity)
                if (bloom != null) drawRect(bloom, alpha = opacity)
                drawRect(shadow, alpha = opacity)
            }
        }
    })
}

/** One image and one shared-element endpoint. An explicit request stays at the
 * final resolution so Coil never has to decode a larger frame halfway through. */
@Composable
internal fun TvStudioArtwork(
    state: MeloXPlaybackUiState, flight: TvFlight, amount: State<Float>,
    width: Dp, height: Dp, inset: Dp, top: Dp, modifier: Modifier,
) {
    val context = LocalContext.current.applicationContext
    val source = state.artworkUrl
    val tier = LanyinMotionGlobal.tier
    val limit = when (tier) {
        LanyinMotionTier.Low -> 960
        LanyinMotionTier.Mid -> 1440
        LanyinMotionTier.High -> 2048
    }
    val still = MeloXSettingsRuntime.reduceMotion || tier == LanyinMotionTier.Low
    val spread = maxOf(height, width * .55f)
    val px = with(androidx.compose.ui.platform.LocalDensity.current) {
        (ceil(spread.toPx() / 64f).toInt() * 64).coerceIn(256, limit)
    }
    val request = remember(context, source, px, still) {
        source?.takeIf(String::isNotBlank)?.let {
            ImageRequest.Builder(context).data(it).size(px, px)
                .scale(coil3.size.Scale.FILL).crossfade(if (still) 0 else 180).build()
        }
    }
    val fallback = remember { MoonlitCover() }
    val style = recordStyle()
    BoxWithConstraints(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
        val edge = minOf(maxWidth * .78f, maxHeight).coerceAtLeast(1.dp)
        val dx = width * .205f - (inset + maxWidth * .5f)
        val dy = height * .5f - (top + maxHeight * .5f)
        val zoom = spread / edge
        // No rotation while the artwork is part of the background.
        val reveal = if (style == RecordStyle.Cover) 1f else (1f - amount.value * 1.65f).coerceAtLeast(0f)
        RecordArtwork(source, flight.artwork.size(edge).graphicsLayer {
            val p = amount.value
            scaleX = 1f + (zoom - 1f) * p
            scaleY = scaleX
            translationX = dx.toPx() * p
            translationY = dy.toPx() * p
            shape = RoundedCornerShape(17.dp * (1f - p))
            clip = true
            shadowElevation = if (tier == LanyinMotionTier.Low || style != RecordStyle.Cover) 0f
                else 12.dp.toPx() * (1f - p)
        }, playing = state.isPlaying, model = request, style = style, reveal = reveal, placeholder = fallback)
    }
}
