package com.lladlam.melox.ui.discovery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.lladlam.melox.core.weather.*
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

private val frost = Color(0xFFC3E9FF)
private val quiet = Color.White.copy(alpha = .78f)
private val hourFormat = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun WeatherDetail(
    city: WeatherCity, summary: Conditions?, anchor: Offset, close: () -> Unit,
    choose: () -> Unit, onCurrent: (Conditions) -> Unit,
) {
    val app = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var data by remember(city) { mutableStateOf<WeatherForecast?>(null) }
    var failed by remember(city) { mutableStateOf(false) }
    var busy by remember(city) { mutableStateOf(true) }
    var reload by remember(city) { mutableIntStateOf(0) }
    var closing by remember { mutableStateOf(false) }
    val motion = !MeloXSettingsRuntime.reduceMotion
    val progress = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(closing) {
        progress.animateTo(if (closing) 0f else 1f, tween(if (!motion) 0 else if (closing) 205 else 345))
        if (closing) close()
    }
    LaunchedEffect(city, reload, lifecycle) {
        var force = reload > 0
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                busy = true
                data = withContext(Dispatchers.IO) { WeatherRepository.cachedForecast(app, city) }
                try {
                    val update = WeatherRepository.forecast(app, city, force)
                    if (update != null) {
                        data = update
                        onCurrent(update.current)
                    }
                    failed = update == null
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { failed = true }
                finally { busy = false }
                force = false
                val age = data?.let { System.currentTimeMillis() - it.current.fetched } ?: 0L
                val wait = if (failed) 300_000L else (Conditions.REFRESH_MS - age).coerceIn(30_000L, Conditions.REFRESH_MS)
                val midnight = data?.untilMidnight(System.currentTimeMillis()) ?: wait
                delay(minOf(wait, midnight.coerceAtLeast(1000L)))
            }
        }
    }
    Dialog(onDismissRequest = { closing = true }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            val t = progress.value
            if (anchor.isSpecified && size.width > 0 && size.height > 0) {
                transformOrigin = TransformOrigin((anchor.x / size.width).coerceIn(0f, 1f),
                    (anchor.y / size.height).coerceIn(0f, 1f))
            }
            scaleX = .54f + .46f * t
            scaleY = .30f + .70f * t
            alpha = (t * 1.65f).coerceAtMost(1f)
            shape = RoundedCornerShape((1f - t) * 54.dp.value * density)
            clip = t < 1f
        }) {
            WeatherPage(city, data, summary, busy, failed, { closing = true }, choose, { reload++ })
        }
    }
}

@Composable
internal fun WeatherPage(
    city: WeatherCity, data: WeatherForecast?, summary: Conditions?, busy: Boolean,
    failed: Boolean, close: () -> Unit, choose: () -> Unit, reload: () -> Unit,
) {
    val current = listOfNotNull(data?.current, summary).maxByOrNull { it.fetched }
    val backdrop = if (LocalView.current.isHardwareAccelerated) rememberLayerBackdrop() else null
    Box(Modifier.fillMaxSize()) {
        SkyLandscape(current, Modifier.matchParentSize().then(if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop)))
        CompositionLocalProvider(LocalMeloXBackdrop provides backdrop) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                val split = maxWidth >= 740.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                val gutter = if (split) 32.dp else 18.dp
                Column(Modifier.widthIn(max = 1120.dp).fillMaxWidth().padding(horizontal = gutter)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        SkyButton("返回", back = true, onClick = close)
                        var focused by remember { mutableStateOf(false) }
                        Row(Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                            .background(if (focused) Color.White.copy(.18f) else Color.Transparent)
                            .onFocusChanged { focused = it.isFocused }
                            .clickable(role = Role.Button, onClickLabel = "更换城市", onClick = choose)
                            .padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(city.name, Modifier.weight(1f, fill = false), color = Color.White, fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Canvas(Modifier.padding(start = 8.dp).size(10.dp)) {
                                drawLine(quiet, Offset(0f, size.height * .3f), Offset(center.x, size.height * .78f), 1.6.dp.toPx(), StrokeCap.Round)
                                drawLine(quiet, Offset(center.x, size.height * .78f), Offset(size.width, size.height * .3f), 1.6.dp.toPx(), StrokeCap.Round)
                            }
                        }
                        SkyButton("刷新天气", busy = busy, onClick = reload)
                    }
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 26.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (split && data != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                Column(Modifier.weight(.92f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    WeatherHero(current, data, failed, busy, reload)
                                    DetailsGrid(data)
                                }
                                Column(Modifier.weight(1.16f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    ForecastCards(data)
                                }
                            }
                        } else {
                            WeatherHero(current, data, failed, busy, reload)
                            if (data != null) {
                                ForecastCards(data)
                                DetailsGrid(data)
                            }
                        }
                        Text("城市与天气设置   ›", Modifier.align(Alignment.CenterHorizontally)
                            .clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = choose)
                            .padding(horizontal = 18.dp, vertical = 12.dp), color = Color.White, fontSize = 15.sp)
                        Text("Open-Meteo   ·   CC BY 4.0   ·   时间为城市当地时间", Modifier.align(Alignment.CenterHorizontally),
                            fontSize = 12.sp, color = quiet)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherHero(current: Conditions?, data: WeatherForecast?, failed: Boolean, busy: Boolean, reload: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 9.dp, top = 22.dp, bottom = 18.dp)) {
        if (current != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WeatherMark(current.sky, current.day, frost, Color.White, 25.dp)
                Text(current.sky.label, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                if (data != null) Text(hourFormat.format(data.localTime), color = quiet, fontSize = 14.sp)
            }
            Text("${current.celsius}°", color = Color.White, fontSize = 86.sp, lineHeight = 100.sp,
                letterSpacing = (-4).sp, fontWeight = FontWeight.Light)
            val today = data?.days?.firstOrNull { it.date == data.localTime.toLocalDate() }
            val status = listOfNotNull(today?.let { "最高 ${it.high}°     最低 ${it.low}°" },
                data?.feels?.let { "体感 $it°" }).joinToString("     ")
            if (status.isNotEmpty()) Text(status, color = Color.White, fontSize = 16.sp, lineHeight = 23.sp)
        } else if (busy) Text("正在获取天气…", color = Color.White, fontSize = 18.sp)
        if (failed && !busy) Text(if (data != null) "刷新失败，显示缓存预报  ·  重试" else "预报暂不可用  ·  点击重试",
            Modifier.padding(top = 12.dp).clickable(role = Role.Button, onClick = reload).padding(vertical = 8.dp),
            color = Color.White, fontSize = 15.sp)
    }
}

@Composable
private fun Modifier.skyGlass(radius: Int = 26): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return meloXLiquidBottomBar(shape, Color.Transparent, Color(0x53243C62),
        lensRadius = 15.dp, refractionHeight = 7.dp, blurRadius = 5.dp)
        .background(Brush.verticalGradient(listOf(Color(0x220a1c40),Color(0x4a081733))), shape)
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.32f), Color.White.copy(.055f),
            Color.White.copy(.14f))), shape)
}

@Composable
private fun SkyButton(label: String, back: Boolean = false, busy: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.size(46.dp).skyGlass().clip(RoundedCornerShape(50))
        .background(if (focused) Color.White.copy(.32f) else Color.Transparent)
        .semantics { contentDescription = label }
        .onFocusChanged { focused = it.isFocused }
        .clickable(enabled = !busy, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
        else Canvas(Modifier.size(22.dp)) {
            val width = 2.dp.toPx()
            fun point(x: Float, y: Float) = Offset(size.width * x, size.height * y)
            fun line(a: Offset, b: Offset) = drawLine(Color.White, a, b, width, StrokeCap.Round)
            if (back) {
                line(point(.64f, .11f), point(.27f, .5f))
                line(point(.27f, .5f), point(.64f, .89f))
            } else {
                drawArc(Color.White, -42f, 292f, false, point(.11f, .11f), size * .78f, style = Stroke(width, cap = StrokeCap.Round))
                line(point(.84f, .08f), point(.84f, .31f))
                line(point(.84f, .31f), point(.61f, .31f))
            }
        }
    }
}

@Composable
private fun ForecastCards(data: WeatherForecast) {
    if (data.hours.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().skyGlass().padding(vertical = 17.dp)) {
            Text("逐小时预报", Modifier.padding(horizontal = 19.dp), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(18.dp))
                .horizontalScroll(rememberScrollState()).padding(horizontal = 9.dp)) {
                for (hour in data.hours) {
                    Column(Modifier.widthIn(min = 66.dp).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(hourFormat.format(hour.time), color = quiet, fontSize = 13.sp)
                        WeatherMark(hour.sky, hour.daylight ?: true, frost, Color.White, 24.dp)
                        Text("${hour.temperature}°", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 17.sp)
                        RainChance(hour.rain)
                    }
                }
            }
        }
    }
    if (data.days.isNotEmpty()) {
        val low = data.days.minOf { it.low }
        val span = (data.days.maxOf { it.high } - low).coerceAtLeast(1).toFloat()
        Column(Modifier.fillMaxWidth().skyGlass().padding(horizontal = 19.dp, vertical = 16.dp)) {
            Text(if (data.days.size == 7) "七日预报" else "每日预报", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            for (day in data.days) {
                val name = when (day.date) {
                    data.localTime.toLocalDate() -> "今天"
                    data.localTime.toLocalDate().plusDays(1) -> "明天"
                    else -> "周" + "一二三四五六日"[day.date.dayOfWeek.value - 1]
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 47.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1.05f), color = Color.White, fontSize = 15.sp)
                    Box(Modifier.weight(.65f)) { WeatherMark(day.sky, true, frost, Color.White, 22.dp) }
                    Box(Modifier.weight(1.15f)) { RainChance(day.rain) }
                    Text("${day.low}°", Modifier.weight(.85f), color = quiet, fontSize = 15.sp)
                    Canvas(Modifier.weight(1.7f).height(6.dp)) {
                        val start = (day.low - low) / span * size.width
                        val end = (day.high - low) / span * size.width
                        drawLine(Color.White.copy(.16f), Offset(0f, center.y), Offset(size.width, center.y), size.height, StrokeCap.Round)
                        val brush = Brush.horizontalGradient(listOf(Color(0xff72dffc), Color(0xff91e5cf), Color(0xffffdf87)))
                        drawLine(brush, Offset(start, center.y), Offset(end, center.y), size.height, StrokeCap.Round)
                    }
                    Text("${day.high}°", Modifier.weight(1f), color = Color.White, fontSize = 15.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        }
    }
}

@Composable
private fun RainChance(rain: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        if (rain != null && rain > 0) {
            Canvas(Modifier.size(8.dp, 11.dp)) {
                val r = size.width / 2
                drawCircle(frost, r, Offset(r, size.height - r))
                drawPath(Path().apply {
                    moveTo(r, 0f); lineTo(0f, size.height - r); lineTo(size.width, size.height - r); close()
                }, frost)
            }
            Text("$rain%", color = frost, fontSize = 12.sp)
        }
    }
}

@Composable
private fun DetailsGrid(data: WeatherForecast) {
    val today = data.days.firstOrNull { it.date == data.localTime.toLocalDate() }
    val items = listOfNotNull(
        data.humidity?.let { "相对湿度" to "$it%" },
        data.wind?.let { "风速" to "$it km/h" },
        today?.sunrise?.let { "日出" to hourFormat.format(it) },
        today?.sunset?.let { "日落" to hourFormat.format(it) },
        data.pressure?.let { "海平面气压" to "$it hPa" },
        today?.rain?.let { "降水概率" to "$it%" },
    )
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().skyGlass().padding(horizontal = 22.dp, vertical = 9.dp)) {
        for (pair in items.chunked(2)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 11.dp)) {
                for ((label, value) in pair) Column(Modifier.weight(1f)) {
                    Text(label, color = quiet, fontSize = 13.sp)
                    Text(value, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

