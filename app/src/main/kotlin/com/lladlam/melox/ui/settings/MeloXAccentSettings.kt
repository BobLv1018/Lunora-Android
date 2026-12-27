package com.lladlam.melox.ui.settings

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lladlam.melox.R
import com.lladlam.melox.ui.glass.MeloXIosListRow
import com.lladlam.melox.ui.theme.accessibleMeloXAccent
import com.lladlam.melox.ui.theme.parseMeloXAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val seeds = listOf(0xff29695a, 0xff407e8c, 0xff4b70a6, 0xffaa84d1, 0xffee9855).map { it.toInt() }
private fun hexCode(rgb: Int) = "#%06X".format(java.util.Locale.ROOT, rgb and 0xffffff)

@Composable
internal fun MeloXAccentSettings(context: Context) {
    var open by rememberSaveable { mutableStateOf(false) }
    val saved = MeloXSettingsRuntime.accentHex
    MeloXIosListRow(title = stringResource(R.string.settings_accent_color),
        detail = saved.ifEmpty { stringResource(R.string.settings_accent_default) }, onClick = { open = true })
    if (!open) return
    val original = parseMeloXAccent(saved)?.toArgb() ?: 0xffff3b30.toInt()
    var rgb by rememberSaveable { mutableIntStateOf(original) }
    var input by rememberSaveable { mutableStateOf(hexCode(rgb)) }
    var mode by rememberSaveable { mutableIntStateOf(1) }
    var space by rememberSaveable { mutableStateOf(AccentSpace.HSB) }
    var point by remember(space) { mutableStateOf(space.point(rgb)) }
    fun pick(next: Int) {
        rgb = next
        input = hexCode(next)
        point = space.point(next)
    }
    fun move(next: AccentPoint) {
        point = next
        rgb = space.rgb(next)
        input = hexCode(rgb)
    }
    fun save(code: String) {
        MeloXSettingsPreferences.setString(context, "theme_accent", code)
        open = false
    }
    Dialog({ open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.BottomCenter) {
            Surface(Modifier.widthIn(max = 540.dp).fillMaxWidth().wrapContentHeight(),
                shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(54.dp), contentAlignment = Alignment.Center) {
                        Text("颜色", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        IconButton({ open = false }, Modifier.align(Alignment.CenterEnd).semantics { contentDescription = "关闭" }) {
                            Text("×", fontSize = 26.sp)
                        }
                    }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Choices(listOf("网格", "色谱", "滑块"), mode) { mode = it }
                        when (mode) {
                            0 -> {
                                repeat(7) { y ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        repeat(10) { x ->
                                            val swatch = if (y == 0) Color.hsv(0f, 0f, x / 9f)
                                                else Color.hsl(x * 36f, .72f, .98f - y * .13f)
                                            Swatch(swatch.toArgb(), rgb, Modifier.weight(1f), ::pick)
                                        }
                                    }
                                }
                            }
                            1 -> {
                                Choices(AccentSpace.entries.map { it.name }, space.ordinal) { space = AccentSpace.entries[it] }
                                Spectrum(space, point, ::move)
                            }
                            else -> {
                                listOf("红", "绿", "蓝").forEachIndexed { index, label ->
                                    val shift = 16 - index * 8
                                    val channel = (rgb ushr shift) and 255
                                    Text("$label   $channel")
                                    Slider(channel.toFloat(), {
                                        pick((rgb and (255 shl shift).inv()) or (it.toInt() shl shift))
                                    }, valueRange = 0f..255f, modifier = Modifier.semantics { contentDescription = label })
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).clickable { pick(original) }
                                .semantics { contentDescription = "恢复原色" }) {
                                for (value in listOf(original, rgb)) Box(Modifier.weight(1f).fillMaxHeight().background(Color(value)))
                            }
                            OutlinedTextField(input, { text ->
                                input = text.trim().take(7)
                                parseMeloXAccent(input)?.let { rgb = it.toArgb(); point = space.point(rgb) }
                            }, Modifier.weight(1f), singleLine = true, shape = CircleShape, isError = parseMeloXAccent(input) == null,
                                label = { Text("HEX") })
                            listOf(Color.White, Color(0xff151518)).forEach { bg ->
                                Text("Aa", Modifier.background(bg, CircleShape).padding(9.dp),
                                    color = accessibleMeloXAccent(Color(rgb), bg), fontWeight = FontWeight.Bold)
                            }
                        }
                        Text("调色板", fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            seeds.forEach { Swatch(it, rgb, Modifier.size(46.dp), ::pick) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ save("") }) { Text(stringResource(R.string.settings_accent_default)) }
                        Button({ save(hexCode(rgb)) }, enabled = parseMeloXAccent(input) != null) {
                            Text(stringResource(R.string.settings_accent_apply))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Swatch(value: Int, current: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    Box(modifier.aspectRatio(1f).clip(CircleShape).clickable { onPick(value) }
        .semantics { contentDescription = hexCode(value); selected = current == value }
        .then(if (current == value) Modifier.border(2.dp, Color(value), CircleShape).padding(4.dp) else Modifier)
        .background(Color(value), CircleShape))
}

@Composable
private fun Choices(labels: List<String>, active: Int, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(colors.onSurface.copy(alpha = .07f), CircleShape).padding(3.dp)) {
        labels.forEachIndexed { i, label ->
            Box(Modifier.weight(1f).clip(CircleShape)
                .background(if (active == i) colors.surface else Color.Transparent)
                .clickable { select(i) }.semantics { selected = active == i }.heightIn(min = 39.dp),
                contentAlignment = Alignment.Center) {
                Text(label, maxLines = 1, fontWeight = if (active == i) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

private fun Modifier.probe(update: (Float, Float) -> Unit) = pointerInput(update) {
    awaitEachGesture {
        var hit = awaitFirstDown()
        while (hit.pressed) {
            hit.consume()
            update((hit.position.x / size.width).coerceIn(0f, 1f), (hit.position.y / size.height).coerceIn(0f, 1f))
            hit = awaitPointerEvent().changes.firstOrNull { it.id == hit.id } ?: break
        }
    }
}

@Composable
private fun Spectrum(space: AccentSpace, point: AccentPoint, change: (AccentPoint) -> Unit) {
    val latest by rememberUpdatedState(point)
    val move by rememberUpdatedState(change)
    val lightness = space == AccentSpace.Lab
    val maximum = if (lightness) 100f else 360f
    val axis = point.hue.toInt()
    val bitmap by produceState<ImageBitmap?>(null, space, axis) {
        value = withContext(Dispatchers.Default) {
            val n = if (space == AccentSpace.HCT) 32 else 80
            val pixels = IntArray(n * n)
            for (y in 0 until n) {
                ensureActive()
                for (x in 0 until n) pixels[y*n+x] = space.rgb(AccentPoint(axis.toFloat(), x.toFloat()/(n-1), 1f-y.toFloat()/(n-1)))
            }
            Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
    val plane = remember { { x: Float, y: Float -> move(latest.copy(x = x, y = 1f-y)) } }
    val strip = remember(maximum) { { x: Float, _: Float -> move(latest.copy(hue = x * maximum)) } }
    Canvas(Modifier.fillMaxWidth().heightIn(max = 300.dp).aspectRatio(1.25f).clip(RoundedCornerShape(18.dp)).probe(plane)) {
        bitmap?.let { drawImage(it, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())) }
        val center = Offset(point.x * size.width, (1f-point.y)*size.height)
        drawCircle(Color.Black.copy(.4f), 13.dp.toPx(), center, style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
        drawCircle(Color.White, 13.dp.toPx(), center, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(if (lightness) "明度" else "色相")
        Text(if (lightness) "$axis" else "$axis°")
    }
    val brush = remember(lightness) {
        Brush.horizontalGradient(if (lightness) listOf(Color.Black, Color.White) else (0..12).map { Color.hsv(it*30f,1f,1f) })
    }
    Canvas(Modifier.fillMaxWidth().height(34.dp).clip(CircleShape).background(brush).probe(strip)
        .semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(point.hue, 0f..maximum)
            setProgress { move(latest.copy(hue = it.coerceIn(0f, maximum))); true }
        }) {
        val r = size.height / 2 - 3.dp.toPx()
        val center = Offset(r + 3.dp.toPx() + (size.width-size.height)*point.hue/maximum, size.height/2)
        drawCircle(Color.Black.copy(.25f), r, center, style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
        drawCircle(Color.White, r, center, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }
}
