package com.lladlam.melox.ui.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.player.ArtworkDynamicPalette
import com.lladlam.melox.ui.player.ArtworkDynamicPaletteProvider
import com.lladlam.melox.ui.settings.*
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlinx.coroutines.delay

@Composable
internal fun rememberTvPalette(url: String?): ArtworkDynamicPalette {
    val app = LocalContext.current.applicationContext
    val reduced = LanyinMotionGlobal.tier == LanyinMotionTier.Low
    var palette by remember { mutableStateOf(ArtworkDynamicPaletteProvider.peek(url) ?: ArtworkDynamicPalette.Fallback) }
    LaunchedEffect(url, reduced) {
        val cached = ArtworkDynamicPaletteProvider.peek(url)
        palette = when {
            cached != null -> cached
            url.isNullOrBlank() -> ArtworkDynamicPalette.Fallback
            else -> {
                // Even modest TV boxes need the sleeve colour in immersion. Debounce rapid skips.
                delay(if (reduced) 320 else 100)
                ArtworkDynamicPaletteProvider.paletteFor(app, url)
            }
        }
    }
    return palette
}

/** Both sides of the shared-element flight use the same single, cached cover sample.
 * The gradient is stationary and only animates when the track or theme changes. */
@Composable
internal fun TvBackdrop(scene: BackgroundScene, palette: ArtworkDynamicPalette) {
    val colors = MaterialTheme.colorScheme
    val dark = isMeloXDarkTheme()
    val fullscreen = scene == BackgroundScene.Player
    val low = LanyinMotionGlobal.tier == LanyinMotionTier.Low
    val duration = if (MeloXSettingsRuntime.reduceMotion || low) 0 else 520
    val base = colors.background
    val slot = sceneSlot(scene)
    val wallpaper = stringSetting(slot.key)
    val intensity = if (fullscreen) .74f else .53f
    val blank = palette === ArtworkDynamicPalette.Fallback
    val one by animateColorAsState(if (blank) Color(0xff7f679d) else palette.cells.firstOrNull() ?: palette.average,
        tween(duration), label = "tv-left")
    val two by animateColorAsState(if (blank) Color(0xff353462) else palette.cells.lastOrNull() ?: palette.average,
        tween(duration), label = "tv-right")
    val average by animateColorAsState(if (blank) Color(0xff494875) else palette.average,
        tween(duration), label = "tv-average")
    SceneWallpaper(slot, wallpaper)
    Box(Modifier.fillMaxSize().drawWithCache {
        fun backdrop(color: Color, weight: Float): Color {
            val tint = if (dark) lerp(color, Color.Black, .34f) else lerp(color, Color.White, .55f)
            val opacity = if (wallpaper.isNotBlank()) .42f else 1f
            return lerp(base, tint, intensity * weight).copy(alpha = opacity)
        }
        val field = Brush.linearGradient(listOf(backdrop(one, 1f), backdrop(average, .68f), backdrop(two, .94f)))
        val glow = if (low) null else Brush.radialGradient(
            listOf(one.copy(alpha = if (dark) .17f else .10f), one.copy(alpha = 0f)),
            center = Offset(size.width * (if (fullscreen) .23f else .82f), size.height * .26f),
            radius = size.maxDimension.coerceAtLeast(1f) * .54f,
        )
        onDrawBehind {
            drawRect(field)
            if (glow != null) drawRect(glow)
        }
    })
}
