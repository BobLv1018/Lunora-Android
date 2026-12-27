package com.lladlam.melox.ui.discovery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lladlam.melox.core.weather.*
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.settings.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.*

@Composable
internal fun WeatherGreeting(
    modifier: Modifier = Modifier,
    showGreeting: Boolean = true,
    inSettings: Boolean = false,
) {
    val enabled = booleanSetting(WeatherRepository.ENABLED, true)
    val raw = stringSetting(WeatherRepository.CITY)
    val city = remember(raw) { WeatherCity.parse(raw) }
    val ink = MaterialTheme.colorScheme.onSurface
    if (!enabled && !showGreeting && !inSettings) return
    val app = LocalContext.current.applicationContext
    var dialog by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    val anchor = remember { mutableStateOf(Offset.Unspecified) }
    LaunchedEffect(enabled, city) { if (!enabled || city == null) details = false }
    var retry by remember(city) { mutableIntStateOf(0) }
    var conditions by remember(city, enabled) { mutableStateOf<Conditions?>(null) }
    var pending by remember(city, enabled) { mutableStateOf(city != null && enabled) }
    var stale by remember(city, enabled) { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, enabled, city, retry) {
        if (!enabled || city == null) return@LaunchedEffect
        var force = retry > 0
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val cached = withContext(Dispatchers.IO) { WeatherRepository.cached(app, city) }
            conditions = cached
            stale = cached != null && !cached.fresh(System.currentTimeMillis())
            while (isActive) {
                pending = true
                if (cached == null && !force) delay(450)
                val next = WeatherRepository.refresh(app, city, force)
                force = false
                conditions = next
                stale = next != null && !next.fresh(System.currentTimeMillis())
                pending = false
                val wait = if (next == null || stale) 5 * 60_000L else
                    (Conditions.REFRESH_MS - (System.currentTimeMillis() - next.fetched)).coerceIn(30_000, Conditions.REFRESH_MS)
                delay(wait)
            }
        }
    }
    val sky = conditions?.sky
    val light = conditions?.day != false
    val accent = when (sky) {
        Sky.Clear, Sky.Partly -> if (light) Color(0xFFEDA746) else Color(0xFF8D90D9)
        Sky.Rain, Sky.Drizzle, Sky.Shower -> Color(0xFF439DD8)
        Sky.Storm -> Color(0xFF8774D8)
        Sky.Snow -> Color(0xFF8FC8DD)
        else -> Color(0xFF8599B0)
    }
    val label = when {
        !enabled -> "已关闭"
        city == null -> "选择城市看天气"
        conditions != null -> conditions!!.let {
            "${it.celsius}°  ${it.sky.label}" + if (stale) " · 缓存" else ""
        }
        pending -> "更新中"
        else -> "天气暂不可用"
    }
    val title = when {
        inSettings -> "城市与天气"
        showGreeting -> currentGreeting().salutation
        else -> null
    }
    val badge: @Composable (Modifier) -> Unit = { size ->
        if (enabled || inSettings) {
            val shape = RoundedCornerShape(19.dp)
            Row(size.onGloballyPositioned { anchor.value = it.boundsInWindow().center }
                .clip(shape).controlGlass(accent.copy(alpha = if (sky == null) .08f else .16f), shape)
                .clickable(role = Role.Button, onClickLabel = if (enabled && city != null) "查看天气详情" else "设置城市") {
                    if (enabled && city != null) details = true else dialog = true
                }
                .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WeatherMark(sky ?: Sky.Partly, light, accent, ink)
                // City names can be very long. Let only the name shrink, so
                // the temperature and stale-data warning remain visible.
                if (city != null && enabled) Text(city.name, Modifier.weight(1f, fill = false),
                    color = ink.copy(alpha = .85f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(label, color = ink, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val heading: @Composable (Modifier) -> Unit = { size ->
        if (title != null) Text(title, modifier = size,
            fontWeight = if (inSettings) FontWeight.Normal else FontWeight.SemiBold,
            color = ink, fontSize = if (inSettings) 16.sp else 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (title != null && (enabled || inSettings) && maxWidth < 312.dp * scale) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                heading(Modifier)
                badge(Modifier.widthIn(max = 320.dp * scale))
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                heading(Modifier.weight(1f))
                badge(Modifier.widthIn(max = if (title != null) 188.dp * scale else 300.dp * scale))
            }
        }
    }
    if (details && city != null && enabled) WeatherDetail(
        city, conditions, anchor.value, { details = false }, { dialog = true },
    ) { update ->
        if (update.fetched >= (conditions?.fetched ?: 0L)) {
            conditions = update
            stale = !update.fresh(System.currentTimeMillis())
        }
    }
    if (dialog) WeatherPicker(city, conditions, pending, enabled, { dialog = false },
        onSelected = { details = true }) { retry++ }
}

@Composable
private fun WeatherPicker(
    city: WeatherCity?, forecast: Conditions?, pending: Boolean, enabled: Boolean,
    close: () -> Unit, onSelected: () -> Unit, retry: () -> Unit,
) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val link = LocalUriHandler.current
    var term by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(emptyList<WeatherCity>()) }
    fun find() {
        val requested = term.trim()
        if (busy || requested.length < 2) return
        focus.clearFocus()
        busy = true
        options = emptyList()
        message = ""
        scope.launch {
            try {
                options = WeatherRepository.cities(app, requested)
                if (options.isEmpty()) message = "没有找到，试试城市的拼音或英文名"
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { message = "城市查询暂不可用，请稍后重试" }
            finally { busy = false }
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("城市与天气") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("手动选择城市，无需定位。查询时向 Open-Meteo 发送城市名，选定后按城市坐标更新天气。", fontSize = 13.sp)
                if (city != null) {
                    Text(city.name + "  " + city.region, fontWeight = FontWeight.SemiBold)
                    if (enabled) {
                        val recent = forecast?.let {
                            DateTimeFormatter.ofPattern("MM-dd HH:mm").format(
                                Instant.ofEpochMilli(it.fetched).atZone(ZoneId.systemDefault()))
                        }
                        Text(if (pending) "正在更新" else if (recent == null) "天气暂不可用" else "上次更新 $recent",
                            fontSize = 13.sp)
                        TextButton(onClick = retry, enabled = !pending) { Text("刷新天气") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = term, onValueChange = { term = it.take(60); options = emptyList() },
                        label = { Text("城市") }, enabled = !busy, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { find() }))
                    TextButton(onClick = { find() }, enabled = !busy && term.trim().length >= 2) { Text("查询") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotEmpty()) Text(message, fontSize = 13.sp)
                options.forEach { place ->
                    Column(Modifier.fillMaxWidth().clickable {
                        WeatherRepository.choose(app, place)
                        onSelected()
                        close()
                    }.padding(vertical = 7.dp)) {
                        Text(place.name, fontWeight = FontWeight.SemiBold)
                        Text(place.region, fontSize = 13.sp)
                    }
                }
                if (city != null) TextButton(onClick = { WeatherRepository.forget(app); close() }) { Text("清除已选城市") }
                Text("天气代码已转换为中文描述和图标", fontSize = 12.sp)
                listOf(
                    "天气数据 · Open-Meteo" to "https://open-meteo.com/",
                    "城市资料 · GeoNames" to "https://www.geonames.org/",
                    "数据许可 · CC BY 4.0" to "https://creativecommons.org/licenses/by/4.0/",
                ).forEach { (caption, address) ->
                    Text(caption, Modifier.fillMaxWidth().clickable(role = Role.Button) {
                        runCatching { link.openUri(address) }
                            .onFailure { message = "无法打开链接，请检查浏览器设置" }
                    }.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                MeloXSettingsPreferences.setBoolean(app, WeatherRepository.ENABLED, !enabled)
                close()
            }) { Text(if (enabled) "关闭天气" else "开启天气") }
        },
        confirmButton = { TextButton(onClick = close) { Text("完成") } },
    )
}
