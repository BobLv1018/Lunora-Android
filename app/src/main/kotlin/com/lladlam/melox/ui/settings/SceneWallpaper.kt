package com.lladlam.melox.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.transformations
import kotlin.math.roundToInt
import coil3.size.Precision
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.theme.isMeloXDarkTheme

@Composable
internal fun sceneValue(key: String, fallback: Float, max: Float = 1f) =
    rememberSetting(key) { MeloXSettingsPreferences.float(it, key, fallback) }
        .takeIf { it.isFinite() }?.coerceIn(0f, max) ?: fallback

@Composable
internal fun sceneSlot(scene: BackgroundScene, dark: Boolean = isMeloXDarkTheme()) =
    remember(scene, dark) { SceneSlot(scene, dark) }

/** Separate layer from the foreground glass. Never sample the layer that
 * receives the shader, and never render the live player backdrop underneath. */
@Composable
internal fun SceneWallpaper(
    slot: SceneSlot,
    name: String = stringSetting(slot.key),
    preview: Boolean = false,
    fallback: @Composable () -> Unit = {},
) {
    val app = LocalContext.current.applicationContext
    var failed by remember(name) { mutableStateOf(false) }
    val file = remember(app, name) { SceneGallery.file(app, name) }
    if (failed || file == null) {
        fallback()
        return
    }
    val player = slot.scene == BackgroundScene.Player
    val classic = player && MeloXSettingsRuntime.playerShell == MeloXPlayerShell.Classic
    val wash = if (player && !classic) Color(0xff101116)
        else if (slot.dark) Color(0xff101116) else Color(0xfffaf9fd)
    val opacity = sceneValue(slot.opacity, 1f)
    val mask = sceneValue(slot.mask, slot.defaultMask)
    val blur = sceneValue(slot.blur, slot.defaultBlur, 32f)
    val lens = booleanSetting(slot.glass, false)
    val low = LanyinMotionGlobal.tier == LanyinMotionTier.Low
    val legacy = android.os.Build.VERSION.SDK_INT < 31
    val radius = minOf(blur, if (low) 10f else 32f)
    val bakedRadius = if (legacy) radius.roundToInt().coerceIn(0, 32) else 0
    val edge = if (bakedRadius > 0) 512 else if (preview) 640 else if (low) 1024 else 1920
    val model = remember(app, file, edge, bakedRadius) {
        ImageRequest.Builder(app).data(file).size(edge, edge)
            .precision(if (bakedRadius > 0) Precision.EXACT else Precision.INEXACT)
            .apply { if (bakedRadius > 0) allowHardware(false).transformations(SceneBlur(bakedRadius)) }
            .build()
    }
    val liveLens = lens && !low && android.os.Build.VERSION.SDK_INT >= 33
    val backdrop = if (liveLens) rememberLayerBackdrop() else null
    val hardwareBlur = if (legacy) 0f else radius * if (preview) .42f else 1f
    val accent = MaterialTheme.colorScheme.primary
    val base = remember(wash, accent) { Brush.verticalGradient(listOf(lerp(wash, accent, .28f), wash)) }
    Box(Modifier.fillMaxSize().clipToBounds().background(base)) {
        AsyncImage(model, contentDescription = null, contentScale = ContentScale.Crop,
            onError = { failed = true }, modifier = Modifier.fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .graphicsLayer { alpha = opacity }
                .then(if (hardwareBlur > 0f) Modifier.blur(hardwareBlur.dp) else Modifier))
        if (backdrop != null) CompositionLocalProvider(LocalMeloXBackdrop provides backdrop) {
            Box(Modifier.fillMaxSize().meloXLiquidBottomBar(
                RectangleShape, Color.Transparent, Color.Transparent,
                lensRadius = 28.dp, refractionHeight = 24.dp, blurRadius = 3.dp,
                backdropOverride = backdrop,
            ))
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            wash.copy(alpha = mask), wash.copy(alpha = mask * .84f), wash.copy(alpha = mask),
        ))))
    }
}
