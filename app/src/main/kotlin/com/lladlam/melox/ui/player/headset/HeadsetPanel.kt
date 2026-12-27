package com.lladlam.melox.ui.player.headset

import androidx.activity.compose.BackHandler
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

private val HeadsetModel.glyph get() = if (isOpen) OutputIcon.Open else bluetoothIcon(title)
private val HeadsetModel.accent get() = if (huawei) Color(0xff51c9c7) else Color(0xffffa566)

@Composable
internal fun HeadsetButtons(list: HeadsetList, motion: ProductMotion, settings: Boolean = false, open: (ConnectedHeadset) -> Unit) {
    if (list.needsPermission || list.restricted || list.displayOnly != null) {
        ProductButton(list.displayOnly, list.displayOnly?.title ?: if (list.needsPermission) "识别已连接的耳机" else "重新检测耳机",
            if (list.restricted) "蓝牙访问受限，请检查附近设备权限" else if (list.needsPermission) "允许访问附近设备以查看产品信息" else "暂时无法读取连接，点击重试", settings = settings, open = list.request)
    }
    list.devices.forEach { item ->
        key(item.device) {
            val anchor = remember { ProductAnchor() }
            ProductButton(item.model, item.model.brand.title + " · 产品信息",
                item.routeLabel.takeIf { it.isNotBlank() && it != item.model.title }?.let { item.model.title + " · " + it }
                    ?: item.model.title, anchor, motion, settings) { motion.origin = anchor; open(item) }
        }
    }
}

@Composable
internal fun ProductButton(model: HeadsetModel?, title: String, detail: String, anchor: ProductAnchor? = null, motion: ProductMotion? = null, settings: Boolean = false, open: () -> Unit) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val ink = if (settings) scheme.onSurface else Color.White
    val surface = if (settings) scheme.surface else Color.Black.copy(alpha = .62f)
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp)
        .onGloballyPositioned { anchor?.frame = it.boundsInRoot() }
        .graphicsLayer { alpha = if (motion != null && motion.origin === anchor) (1f - motion.progress.value * 7).coerceIn(0f, 1f) else 1f }
        .clip(shape)
        .meloXLiquidButton(shape = shape, surfaceColor = surface)
        .clickable(role = Role.Button, onClick = open).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutputGlyph(model?.glyph ?: OutputIcon.Headphones, model?.accent ?: ink, Modifier.size(31.dp).onGloballyPositioned { anchor?.icon = it.boundsInRoot() })
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.onGloballyPositioned { anchor?.brand = it.boundsInRoot() }, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(detail, Modifier.onGloballyPositioned { anchor?.name = it.boundsInRoot() }, color = ink.copy(alpha = .74f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        MeloXSymbolIcon(MeloXSymbol.ChevronRight, Modifier.size(18.dp), ink, iconSize = 15.sp)
    }
}

@Composable
internal fun ProductOverlay(
    target: ConnectedHeadset?, list: HeadsetList, motion: ProductMotion, state: MeloXPlaybackUiState?,
    outputSheet: Boolean = true, close: () -> Unit,
) {
    val duration = if (MeloXSettingsRuntime.reduceMotion) 0 else meloXPlayerTweenDurationMillis()
    var shown by remember { mutableStateOf<ConnectedHeadset?>(null) }
    val device = target ?: list.devices.singleOrNull()?.takeIf { outputSheet }
    val session = device?.let { list.slots[it.device] }
    DisposableEffect(session) {
        session?.attach()
        onDispose { session?.detach() }
    }
    BackHandler(target != null || shown != null) { if (target != null) close() }
    LaunchedEffect(target?.device) {
        if (target != null) shown = target
        if (shown != null) {
            motion.progress.animateTo(if (target == null) 0f else 1f, tween(duration, easing = MeloXPlayerAppleEasing))
            if (target == null) shown = null
        }
    }
    val item = shown ?: return
    val live = if (device?.device == item.device && list.active) session?.state?.collectAsState()?.value else null
    var last by remember(item.device) { mutableStateOf(PanelState()) }
    if (live != null && !live.loading) SideEffect { last = live }
    val data = when {
        target == null -> last.copy(writable = false, pending = null)
        live == null -> PanelState(last.report)
        live.loading && last.report.detected -> live.copy(report = last.report, writable = false)
        else -> live
    }
    CompositionLocalProvider(LocalProductMotion provides motion) {
        Box(Modifier.fillMaxSize().then(motion.reveal())) {
            ProductPage(item.model, data, state, close, { session?.refresh() }, {
                if (target?.device == item.device && data.writable) session?.select(it)
            })
            if (motion.progress.isRunning || target == null) {
                Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, indication = null) {})
            }
        }
    }
}

@Composable
private fun PanelIcon(symbol: MeloXSymbol, label: String, action: () -> Unit) {
    Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha=.07f))
        .semantics { contentDescription = label }.clickable(role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center) {
        MeloXSymbolIcon(symbol, Modifier.size(22.dp), MaterialTheme.colorScheme.onSurface, iconSize = 19.sp)
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(ink.copy(alpha = .055f)).border(1.dp, ink.copy(alpha = .08f), RoundedCornerShape(24.dp))
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = ink)
        content()
    }
}

@Composable
private fun BatteryRow(items: Map<String, Battery>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (label, value) ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .055f))
                .padding(horizontal = 10.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, fontSize = 13.sp)
                Text(value.percent.toString() + "%", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(7.dp))
                Box(Modifier.widthIn(max = 64.dp).fillMaxWidth().height(5.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .14f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(value.percent / 100f)
                        .background(if (value.percent <= 15) Color(0xffdf5c47) else Color(0xff21ad80)))
                }
                if (value.charging) Text("充电中", fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(label: String, selected: Int, values: Map<Int, String>, enabled: Boolean, select: (Int) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = ink.copy(alpha = .76f), fontSize = 14.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            values.forEach { (id, name) ->
                val active = selected == id
                val tint = if (active) MaterialTheme.colorScheme.primary else ink.copy(alpha = .065f)
                Text(name, fontSize = 14.sp, color = if (active) MaterialTheme.colorScheme.onPrimary else ink,
                    modifier = Modifier.clip(CircleShape).background(tint).semantics { this.selected = active }
                        .clickable(enabled = enabled && !active, role = Role.RadioButton) { select(id) }
                        .padding(horizontal = 15.dp, vertical = 11.dp))
            }
        }
    }
}

@Composable
internal fun ProductPage(
    model: HeadsetModel, data: PanelState, playback: MeloXPlaybackUiState?,
    close: () -> Unit, refresh: () -> Unit, onSelect: (Change) -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val surface = MaterialTheme.colorScheme.surface
    val motion = LocalProductMotion.current
    val detail = motion?.detail() ?: Modifier
    val result = data.report
    val controls = result.controls
    CompositionLocalProvider(LocalContentColor provides ink) {
        Column(Modifier.fillMaxSize().background(surface)
            .background(Brush.verticalGradient(listOf(model.accent.copy(alpha=.19f), Color.Transparent), endY =
                with(androidx.compose.ui.platform.LocalDensity.current) { 380.dp.toPx() }))
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().widthIn(max=620.dp).padding(horizontal=16.dp,vertical=8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(detail) { PanelIcon(MeloXSymbol.ChevronLeft, "返回设备列表", close) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(model.brand.title + " · 产品信息", motion?.travel { brand } ?: Modifier, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(detail) { if (data.loading || data.pending != null) {
                    Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
                } else PanelIcon(MeloXSymbol.Refresh, "重新读取耳机", refresh) }
            }
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(112.dp).then(motion?.travel { icon } ?: Modifier).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(model.accent.copy(alpha=.36f),model.accent.copy(alpha=.08f)))),
                    contentAlignment = Alignment.Center) { OutputGlyph(model.glyph,ink,Modifier.size(76.dp)) }
                Text(model.title, motion?.travel(isName = true) { name } ?: Modifier, fontSize=23.sp,fontWeight=FontWeight.Bold, maxLines=1, overflow=TextOverflow.Ellipsis)
                Column((motion?.detail(followName = true) ?: Modifier).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(data.status, fontSize=14.sp, color=ink.copy(alpha=.74f))
                    if (result.battery.isNotEmpty()) BatteryRow(result.battery)
                    if (data.loading && !result.detected) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(3) {
                                Box(Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(22.dp)).background(ink.copy(alpha = .055f)))
                            }
                        }
                    } else {
                            val sections = listOf(
                            "声音与降噪" to listOf(Setting.Mute,Setting.Noise,Setting.Depth,Setting.Ambient,Setting.AutoNoise,Setting.Eq,Setting.Spatial,Setting.Tracking,Setting.Surround,Setting.Adaptive),
                            "佩戴与连接" to listOf(Setting.Wear,Setting.Latency,Setting.Quality,Setting.Dual),
                            "手势操作" to listOf(Setting.SingleLeft,Setting.SingleRight,Setting.DoubleLeft,Setting.DoubleRight,Setting.TripleLeft,Setting.TripleRight,Setting.HoldLeft,Setting.HoldRight,Setting.SlideLeft,Setting.SlideRight),
                        )
                        sections.forEach { (section,keys) ->
                            if (keys.any { it in controls }) Group(section) {
                                keys.forEach { key ->
                                    controls[key]?.let { option ->
                                        Choices(key.title, option.current, option.choices, data.writable && data.pending == null) {
                                            onSelect(Change(key,it))
                                        }
                                    }
                                }
                            }
                        }
                        Group("设备信息") {
                            Info("连接方式", if (result.vendorLink) "小米耳机 · 蓝牙控制" else "蓝牙")
                            result.volume?.let { Info("耳机音量", ((it * 100 + 127) / 255).toString() + "%") }
                            if (result.modelCode.isNotBlank()) Info("设备型号",result.modelCode)
                            else if (model.variants.isNotBlank()) Info(if ("/" in model.variants) "系列型号" else "设备型号",model.variants)
                            if (result.hardware.isNotBlank()) Info("硬件版本",result.hardware)
                            if (result.firmware.isNotBlank()) Info("固件版本",result.firmware)
                            Text(if (model.huawei || result.vendorLink) "仅显示耳机已回传的功能。未返回的电量、固件或设置不会显示。" else "当前仅使用标准蓝牙服务。如其他应用正在管理耳机，请关闭其设备页后重试。", color=ink.copy(alpha=.63f),fontSize=13.sp)
                        }
                        if (playback != null) Group("Lunora 播放设置") {
                            Text("仅作用于播放器和当前音频输出，不写入耳机。", color=ink.copy(alpha=.68f),fontSize=13.sp)
                            Text("播放音量 · " + (playback.volume * 100).toInt() + "%",fontSize=14.sp)
                            Slider(value = playback.volume.coerceIn(0f,1f), onValueChange = {
                                playback.beginVolumeDrag()
                                playback.changeVolume(it)
                            }, onValueChangeFinished = playback::endVolumeDrag)
                            PlayerEq()
                        }
                            }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically){
        Text(label, fontSize=14.sp, color=MaterialTheme.colorScheme.onSurface.copy(alpha=.7f))
        Spacer(Modifier.width(18.dp))
        Text(value, Modifier.weight(1f), fontSize=14.sp, textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun PlayerEq() {
    val app = LocalContext.current.applicationContext
    val prefs = MeloXSettingsPreferences
    val ids = listOf("Off","Flat","Bass","Vocal","Treble","Electronic","Rock","Classical","Custom")
    val labels = listOf("关闭","原声","低音","人声","高音","电子","摇滚","古典","自定义")
    var index by remember {
        mutableIntStateOf(if (prefs.boolean(app,"equalizer_enabled",false))
            ids.indexOf(prefs.string(app,"equalizer_preset","Flat")) else 0)
    }
    Choices("播放器均衡器",index, labels.indices.associateWith { labels[it] },true) { next ->
        if (next != 0) prefs.setString(app,"equalizer_preset",ids[next])
        prefs.setBoolean(app,"equalizer_enabled",next != 0)
        index=next
    }
}
