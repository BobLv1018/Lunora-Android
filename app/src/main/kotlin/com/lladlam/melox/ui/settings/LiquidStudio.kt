package com.lladlam.melox.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.theme.meloXAccent
import com.qyin.liquidglass.compose.GlassSlider
import com.qyin.liquidglass.compose.GlassSwitch
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import com.qyin.liquidglass.GlassLens
import com.qyin.liquidglass.GlassMotion
import com.qyin.liquidglass.compose.GlassParent
import com.qyin.liquidglass.compose.GlassTabsWithIcons
import com.qyin.liquidglass.compose.LocalGlassParent
import com.qyin.liquidglass.compose.rememberGlass
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class StudioPage(val label: String, vararg val dials: GlassDial) {
    Surface("材质", GlassDial.Material, GlassDial.OriginalColor, GlassDial.Clarity, GlassDial.Readability, GlassDial.Frost, GlassDial.Thickness, GlassDial.Refraction),
    Feel("手感", GlassDial.Elasticity, GlassDial.Stretch, GlassDial.Follow, GlassDial.Release, GlassDial.Damping),
    Light("光照", GlassDial.Direction, GlassDial.Intensity, GlassDial.Spread, GlassDial.EdgeLight, GlassDial.HighlightAngle),
    Optics("细节", GlassDial.Smoothing, GlassDial.SmallBlur, GlassDial.LargeBlur, GlassDial.Depth, GlassDial.Curve, GlassDial.Dispersion),
    Tabs("导航", GlassDial.IconScale, GlassDial.TextScale)
}

@Composable
internal fun LiquidStudio(profile: GlassProfile, bank: GlassBank) {
    val context = LocalContext.current
    val accent = meloXAccent()
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = ink.copy(alpha = .74f)
    var page by rememberSaveable { mutableStateOf(StudioPage.Surface) }
    var preview by remember(profile, page) { mutableStateOf<GlassProfile?>(null) }
    val shown = preview ?: profile
    val inset = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
    Row(inset, verticalAlignment = Alignment.CenterVertically) {
        Text("青音玻璃 3.0", Modifier.weight(1f), color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("恢复默认值", Modifier.clickable {
            preview = null
            bank.reset(context)
        }.padding(vertical = 12.dp), color = accent, fontSize = 14.sp)
    }
    CompositionLocalProvider(LocalGlassPreview provides shown) {
        StudioScene()
    }
    Text("轻按换图，按住轻拖试回弹。预览不影响播放。",
        inset.padding(vertical = 8.dp), fontSize = 12.sp, color = secondary)
    MeloXGlassSegmentedControl(
        LiquidFinish.entries.map { it.title }, profile.finish.ordinal,
        { bank.preset(context, LiquidFinish.entries[it]) }, inset,
    )
    Spacer(Modifier.height(8.dp))
    MeloXGlassSegmentedControl(
        listOf("常驻显示", "仅交互时"), profile.timing.ordinal,
        { bank.timing(context, LiquidTiming.entries[it]) }, inset,
    )
    Spacer(Modifier.height(14.dp))
    MeloXGlassSegmentedControl(StudioPage.entries.map { it.label }, page.ordinal,
        { page = StudioPage.entries[it] }, inset)
    key(page) {
        if (page == StudioPage.Tabs) {
            Spacer(Modifier.height(10.dp))
            MeloXGlassSegmentedControl(
                listOf("平滑放大", "镜片放大", "原始大小"), profile[GlassDial.TabMode].toInt(),
                { bank.update(context, GlassDial.TabMode, it.toFloat()) }, inset,
            )
            Text("拖动上方预览的切换栏，松手确认。长标题会自动限制放大幅度。",
                inset.padding(top = 8.dp), fontSize = 12.sp, color = secondary)
        }
        for (dial in page.dials) {
            if (page == StudioPage.Tabs && !profile.tabZoom) continue
            val clarity = dial == GlassDial.Clarity
            val thick = dial == GlassDial.Thickness
            val label = when (dial) {
                GlassDial.Clarity -> "透明度"
                GlassDial.Material -> "水晶  →  磨砂"
                else -> dial.title
            }
            val raw = shown[dial]
            val valueText = when {
                clarity -> "${liquidTransparency(raw).roundToInt()}%"
                thick -> "${raw.roundToInt()}%"
                dial.step < 1f -> String.format(Locale.ROOT, "%.2f", raw) + dial.unit
                else -> raw.roundToInt().toString() + dial.unit
            }
            Row(inset.padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, color = ink, fontSize = 14.sp)
                Text(valueText, color = secondary, fontSize = 14.sp)
            }
            fun rawValue(v: Float) = if (clarity) liquidClarity(v) else v
            MeloXLiquidSlider(
                value = if (clarity) liquidTransparency(profile[dial]) else profile[dial],
                valueRange = when {
                    clarity -> 0f..200f
                    thick -> 20f..200f
                    else -> dial.min..dial.max
                },
                stepSize = dial.step, contentDescription = label, modifier = inset,
                onTransientValueChange = { preview = profile.with(dial, rawValue(it)) },
                onValueChange = { bank.update(context, dial, rawValue(it)) },
                onValueChangeFinished = { preview = null },
            )
        }
    }
}

// Preserve the previous setting and endpoints. Studio uses 100% as the neutral coating.
internal fun liquidTransparency(clarity: Float) =
    if (clarity <= 48f) clarity * 100f / 48f else 100f + (clarity - 48f) * 100f / 52f

internal fun liquidClarity(percent: Float) =
    if (percent <= 100f) percent * .48f else 48f + (percent - 100f) * .52f

@Composable
private fun StudioScene() {
    var surface by rememberSaveable { mutableIntStateOf(0) }
    var scene by rememberSaveable { mutableIntStateOf(0) }
    var photo by remember { mutableStateOf<android.net.Uri?>(null) }
    var brightness by rememberSaveable { mutableFloatStateOf(.84f) }
    var loop by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            photo = uri
            surface = 0
            loop = false
        }
    }
    val backdrop = rememberLayerBackdrop()
    val light = surface == 3 && brightness > .56f
    val ink = if (light) Color(0xff18243b) else Color.White
    val labels = listOf("画面", "纯黑", "深灰", "浅色")
    fun shift(delta: Int) {
        surface = 0
        photo = null
        scene = (scene + delta + 3) % 3
    }
    val resumed = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(loop, resumed) {
        if (loop) resumed.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                delay(3200)
                shift(1)
            }
        }
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(224.dp).clip(RoundedCornerShape(22.dp))) {
        // The preview owns its vector scene, so legacy controls can replay only
        // that drawing. No screen capture, readback of text, or stale photo.
        var bounds by remember { mutableStateOf(IntSize.Zero) }
        val density = LocalDensity.current
        val dir = LocalLayoutDirection.current
        val style = liquidStyle(ink)
        val anchor = rememberGlass(GlassMotion.SURFACE, style)
        val sample = remember(scene, brightness, surface, photo, bounds, density, dir) {
            if (photo != null || bounds.width <= 0 || bounds.height <= 0) null else {
                val picture = android.graphics.Picture()
                val recording = picture.beginRecording(bounds.width, bounds.height)
                try {
                    CanvasDrawScope().draw(density, dir, androidx.compose.ui.graphics.Canvas(recording), bounds.toSize()) {
                        drawLandscape(scene, surface)
                        drawShade(surface, brightness)
                    }
                } finally { picture.endRecording() }
                GlassLens.Backdrop { canvas -> canvas.drawPicture(picture) }
            }
        }
        val carrier = remember(style, sample, anchor) { GlassParent(style, sample, anchor) }
        Box(Modifier.matchParentSize().onSizeChanged { bounds = it }.then(anchor.anchor).layerBackdrop(backdrop)) {
            Canvas(Modifier.fillMaxSize()) { drawLandscape(scene, surface) }
            if (surface == 0 && photo != null) AsyncImage(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Canvas(Modifier.fillMaxSize()) { drawShade(surface, brightness) }
        }
        CompositionLocalProvider(LocalMeloXBackdrop provides backdrop, LocalGlassParent provides carrier) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("选择图片", Modifier.clickable { pick.launch("image/*") }
                        .padding(vertical = 6.dp), color = ink, fontSize = 13.sp)
                    Spacer(Modifier.weight(1f))
                    Text("循环", color = ink, fontSize = 13.sp)
                    GlassSwitch(loop, { loop = it }, Modifier.padding(start = 6.dp).size(52.dp, 32.dp)
                        .semantics { contentDescription = "循环预览" }, style = liquidStyle(ink))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically) {
                    StudioKey(MeloXSymbol.Previous, "上一张", ink) { shift(-1) }
                    StudioKey(MeloXSymbol.Play, "切换画面", ink) { shift(1) }
                    StudioKey(MeloXSymbol.Next, "下一张", ink) { shift(1) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("亮度", color = ink, fontSize = 13.sp)
                    GlassSlider(brightness, { brightness = it }, Modifier.weight(1f).height(38.dp)
                        .semantics { contentDescription = "预览亮度" }, style = liquidStyle(ink, ink))
                    Text("${(brightness * 100).roundToInt()}%", color = ink, fontSize = 12.sp)
                }
                GlassTabsWithIcons(labels.size, surface, { surface = it; loop = false },
                    Modifier.fillMaxWidth().height(46.dp)
                        .meloXLiquidBottomBar(CircleShape, Color.Transparent,
                            if (light) Color.White.copy(alpha = .16f) else Color.Black.copy(alpha = .18f),
                            lensRadius = 15.dp, refractionHeight = 9.dp, blurRadius = 3.dp),
                    style = liquidStyle(ink, drawTrack = false),
                    caption = { i ->
                        Text(labels[i], color = ink.copy(alpha = if (surface == i) 1f else .76f),
                            fontWeight = if (surface == i) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
                    }) { i ->
                    val symbol = when (i) {
                        0 -> MeloXSymbol.Landscape
                        1 -> MeloXSymbol.Moon
                        2 -> MeloXSymbol.Cloud
                        else -> MeloXSymbol.Sparkles
                    }
                    MeloXSymbolIcon(symbol, Modifier.size(18.dp), ink, iconSize = 16.sp)
                }
            }
        }
    }
}

@Composable
private fun StudioKey(symbol: MeloXSymbol, label: String, ink: Color, onClick: () -> Unit) {
    val play = symbol == MeloXSymbol.Play
    val side = if (play) 72.dp else 54.dp
    Box(Modifier.size(side)
        .liquidTransportLens(side, ink, enabled = true, play = play)
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
            role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        MeloXSymbolIcon(symbol, Modifier.size(if (play) 30.dp else 22.dp), ink,
            variant = MeloXSymbolVariant.Fill, iconSize = if (play) 28.sp else 20.sp, contentDescription = label)
    }
}

private fun DrawScope.drawShade(surface: Int, brightness: Float) {
    drawRect(Color.Black.copy(alpha = 1f - brightness))
    if (surface == 0) drawRect(Brush.verticalGradient(
        listOf(Color.Black.copy(alpha = .28f), Color.Transparent, Color.Black.copy(alpha = .42f))))
}

private fun DrawScope.drawLandscape(scene: Int, surface: Int) {
    if (surface == 0) {
        val colors = when (scene) {
            0 -> listOf(Color(0xff272873), Color(0xfff08d96), Color(0xffffcf87), Color(0xff8151ae))
            1 -> listOf(Color(0xff151d47), Color(0xff168d98), Color(0xff9cf6dd), Color(0xff116387))
            else -> listOf(Color(0xff340e63), Color(0xff724cce), Color(0xfffe539b), Color(0xff4b2d82))
        }
        drawRect(Brush.verticalGradient(colors))
        val w = size.width
        val h = size.height
        val x = w * (.3f + scene*.18f)
        drawCircle(Color(0xfffff3cc), h*.21f, Offset(x, h*.40f))
        repeat(4) { i ->
            val y = h*(.5f + i*.085f)
            val ridge = Path().apply {
                moveTo(0f, y)
                cubicTo(w*.25f, y-h*.34f, w*.46f, y+h*.21f, w*.7f, y-h*.06f)
                lineTo(w, y-h*.16f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(ridge, colors[if (i%2==0) 0 else 3].copy(alpha = .34f + i*.15f))
        }
    } else {
        drawRect(when (surface) {
            1 -> Color.Black
            2 -> Color(0xff25262c)
            else -> Color(0xfff1f3f8)
        })
    }
}
