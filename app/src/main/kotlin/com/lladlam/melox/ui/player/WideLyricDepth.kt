package com.lladlam.melox.ui.player

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.settings.*

/** Match the phone's distance curve without filtering the entire 4K lyrics pane.
 * Live voices, their translations and unsynchronised scrolling always stay sharp. */
@Composable
internal fun rememberWideLyricBlur(): LyricBlurEffects? {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    if (LanyinMotionGlobal.tier == LanyinMotionTier.Low || android.os.Build.VERSION.SDK_INT < 31 || !MeloXSettingsRuntime.lyricBlurEnabled ||
        !androidx.compose.ui.platform.LocalView.current.isHardwareAccelerated) return null
    return remember(density) { LyricBlurEffects(density) }
}

@Composable
internal fun WideLyricDepth(
    effects: LyricBlurEffects?, distance: Int, immersive: Boolean, tvFallback: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (effects == null && (!tvFallback || !MeloXSettingsRuntime.lyricBlurEnabled)) {
        Box(Modifier.fillMaxWidth()) { content() }
        return
    }
    val quality = when (LanyinMotionGlobal.tier) {
        LanyinMotionTier.Low -> MeloXLyricsRenderingQuality.Low
        LanyinMotionTier.Mid -> MeloXLyricsRenderingQuality.Balanced
        LanyinMotionTier.High -> MeloXLyricsRenderingQuality.High
    }
    val strength = MeloXSettingsRuntime.lyricBlurStrength * if (immersive)
        MeloXSettingsRuntime.lyricHiddenInterfaceBlurScale else MeloXSettingsRuntime.lyricDistanceBlurScale
    val radius = lyricRowBlurDp(distance, 0f, strength, quality)
    val depth = androidx.compose.animation.core.animateFloatAsState(radius,
        tween(if (MeloXSettingsRuntime.reduceMotion || MeloXSettingsRuntime.lyricReduceMotion || quality == MeloXLyricsRenderingQuality.Low) 0 else 185),
        label = "wide lyric depth")
    if (effects == null) {
        // Replay one recorded row, never nine text layouts. Keep the same node on focus changes.
        val layer = rememberGraphicsLayer()
        Box(Modifier.fillMaxWidth().drawWithContent {
            if (distance == 0 || radius <= 0f) {
                drawContent()
            } else {
                val step = (depth.value * 1.2f).coerceIn(.65f, 2.2f).dp.toPx()
                layer.record { this@drawWithContent.drawContent() }
                val cross = tvFallback && quality != MeloXLyricsRenderingQuality.High
                layer.alpha = if (cross) .21f else .125f
                for (y in -1..1) for (x in -1..1) {
                    if (cross && x != 0 && y != 0) continue
                    translate(x * step, y * step) { drawLayer(layer) }
                }
            }
        }) { content() }
        return
    }
    Box(Modifier.fillMaxWidth().graphicsLayer {
        renderEffect = if (distance == 0) null else effects.forRadius(depth.value)
    }) { content() }
}
