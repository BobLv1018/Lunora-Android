package com.lladlam.melox.ui.tv

import com.lladlam.melox.ui.player.SongLyricChoices
import com.lladlam.melox.ui.player.songLyricSources
import com.lladlam.melox.ui.player.songTimingKey
import com.lladlam.melox.ui.player.offsetLabel
import com.lladlam.melox.core.provider.bilibili.BilibiliLyricOffsetStore

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.playback.MeloXPlaybackModePreferences
import com.lladlam.melox.playback.MeloXAutoMixSettings
import com.lladlam.melox.playback.MeloXAutoMixMode
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.settings.*
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class PlayerTab(val title: String) { Record("唱片"), Lyrics("歌词"), Background("背景"), Glass("玻璃"), Mix("混音") }

/** Keep one set of controls per tab. Images and the live preview never enter D-pad traversal. */
@Composable
internal fun TvPlayerSettings(state: MeloXPlaybackUiState, palette: ArtworkDynamicPalette, back: () -> Unit) {
    BackHandler(onBack = back)
    var tab by rememberSaveable { mutableStateOf(PlayerTab.Record) }
    var scene by rememberSaveable { mutableStateOf(BackgroundScene.Player) }
    val night = isMeloXDarkTheme()
    var dark by rememberSaveable { mutableStateOf(night) }
    val slot = sceneSlot(scene, dark)
    val tabs = remember { PlayerTab.entries.map { FocusRequester() } }
    val first = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    val foreground = colors.onSurface
    var tabsPlaced by remember { mutableStateOf(false) }
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(tabsPlaced, windowFocused) {
        if (!tabsPlaced || !windowFocused) return@LaunchedEffect
        repeat(6) {
            withFrameNanos { }
            if (tabs[tab.ordinal].tryFocus()) return@LaunchedEffect
        }
    }
    Box(Modifier.fillMaxSize().background(colors.surface).testTag("tv-player-settings")) {
        TvBackdrop(BackgroundScene.Home, palette)
        Column(Modifier.fillMaxSize().background(colors.surface.copy(alpha = .72f))
            .padding(horizontal = 40.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("播放器设置", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = foreground,
                    modifier = Modifier.weight(1f))
                TvAction("返回", onClick = back)
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                Column(Modifier.weight(1.08f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val minTab = 32.dp + with(androidx.compose.ui.platform.LocalDensity.current) { 32.sp.toDp() }
                        val width = maxOf(minTab, (maxWidth - 8.dp * (PlayerTab.entries.size - 1)) / PlayerTab.entries.size)
                        Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup().onGloballyPositioned { tabsPlaced = true },
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlayerTab.entries.forEach { current ->
                                TvAction(current.title, Modifier.width(width).focusRequester(tabs[current.ordinal])
                                    .focusProperties { down = first }
                                    .onFocusChanged { if (it.isFocused) tab = current },
                                    selected = tab == current) {
                                    if (tab == current) first.tryFocus() else tab = current
                                }
                            }
                        }
                    }
                    key(tab) {
                        val entry = Modifier.focusRequester(first).focusProperties { up = tabs[tab.ordinal] }
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).focusGroup()
                            .padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            when (tab) {
                                PlayerTab.Record -> RecordOptions(entry)
                                PlayerTab.Mix -> MixOptions(entry, state)
                                PlayerTab.Lyrics -> LyricOptions(entry, state)
                                PlayerTab.Glass -> GlassOptions(entry)
                                PlayerTab.Background -> WallpaperOptions(entry, slot,
                                    { scene = it }, { dark = !dark })
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val shape = RoundedCornerShape(24.dp)
                    Box(Modifier.fillMaxWidth().weight(1f).clip(shape)
                        .background(colors.surface).border(1.dp, foreground.copy(alpha = .14f), shape)) {
                        if (tab == PlayerTab.Background && stringSetting(slot.key).isNotEmpty()) {
                            SceneWallpaper(slot, preview = true)
                        } else {
                            TvStudio(palette, false, glassPreview = tab == PlayerTab.Glass) { _, _ ->
                                if (tab == PlayerTab.Glass) PreviewGlass()
                                else if (tab == PlayerTab.Lyrics) PreviewLyrics()
                                else Column(Modifier.fillMaxSize().padding(22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        TvArtwork(state.artworkUrl, Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true)
                                            .clip(RoundedCornerShape(14.dp)), playing = state.isPlaying)
                                    }
                                    Text(state.title.ifBlank { "Lunora" }, color = Color.White, fontWeight = FontWeight.Bold,
                                        fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    val hint = when (tab) {
                        PlayerTab.Record -> when {
                            recordStyle() == RecordStyle.Cover -> "原始封面保持静止，切换唱片样式可开启旋转。"
                            MeloXSettingsRuntime.reduceMotion || !MeloXSettingsRuntime.artworkMotionEnabled ->
                                "当前动态效果设置使唱片保持静止。"
                            else -> "旋转效果在播放音乐时生效。"
                        }
                        PlayerTab.Mix -> "智能模式按节拍衔接。单曲循环会预载本曲开头，短音频和独占输出保留原始播放。"
                        PlayerTab.Lyrics -> if (Build.VERSION.SDK_INT < 31) "使用轻量模糊，正在演唱的声部保持清晰。"
                            else "示例歌词。翻译、音译及逐字时间需由歌词提供。"
                        PlayerTab.Glass -> when {
                            !tvCanRefract() -> "当前设备使用轻量材质，保留通透度与边缘高光。"
                            MeloXSettingsRuntime.frostedGlassEnabled -> "磨砂模式已开启，关闭后可调整折射。"
                            else -> "应用于电视侧栏与全屏播放控制键。"
                        }
                        PlayerTab.Background -> slot.scene.label + " · " + (if (dark) "深色" else "浅色") +
                            if (stringSetting(slot.key).isEmpty()) " · 跟随封面配色" else " · 自定义背景"
                    }
                    Text(hint, fontSize = 14.sp, lineHeight = 19.sp, color = foreground.copy(alpha = .8f))
                }
            }
            Text("↑ ↓ 选择项目      ← → 调整数值      确认 切换或打开      返回 退出设置",
                color = foreground.copy(alpha = .72f), fontSize = 14.sp)
        }
    }
}

@Composable
private fun PreviewLyrics() {
    val lines = remember { listOf(
        LyricLine(0, text = "暮色将至", translation = "Dusk draws near", romanization = "mù sè jiāng zhì"),
        LyricLine(3000, text = "星河落在海上", translation = "Stars drift over the sea", romanization = "xīng hé luò zài hǎi shàng")
    ) }
    Column(Modifier.fillMaxSize().padding(26.dp), verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically)) {
        val effects = rememberWideLyricBlur()
        lines.forEachIndexed { i, line ->
            WideLyricDepth(effects, 1 - i, false, tvFallback = true) {
                SyncedLyricRow(line, i == 1, false, { 0L }, .94f, television = true)
            }
        }
    }
}

@Composable
private fun Choice(label: String, value: String, modifier: Modifier = Modifier, move: (Int) -> Unit) {
    var focus by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(modifier.fillMaxWidth().onFocusChanged { focus = it.isFocused }.onPreviewKeyEvent { event ->
        val delta = when (event.key) {
            Key.DirectionLeft -> -1
            Key.DirectionRight -> 1
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) move(delta)
        true
    }.clip(shape).background(if (focus) c.onSurface else c.onSurface.copy(alpha = .075f))
        .border(2.dp, if (focus) c.primary else Color.Transparent, shape)
        .clickable(role = Role.Button) { move(1) }.heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val text = if (focus) c.surface else c.onSurface
        Text(label, Modifier.weight(1f), color = text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text("‹  $value  ›", color = text.copy(alpha = .86f), fontSize = 16.sp)
    }
}

@Composable
private fun Switch(label: String, key: String, default: Boolean, modifier: Modifier = Modifier) {
    val app = LocalContext.current
    val value = booleanSetting(key, default)
    Choice(label, if (value) "开启" else "关闭", modifier) {
        MeloXSettingsPreferences.setBoolean(app, key, !value)
    }
}

@Composable
private fun NumberOption(label: String, key: String, fallback: Float, range: IntRange,
    step: Int, unit: String, percent: Boolean = false, modifier: Modifier = Modifier) {
    val app = LocalContext.current
    val factor = if (percent) 100f else 1f
    val value = (sceneValue(key, fallback, range.last / factor) * factor).roundToInt().coerceIn(range)
    Choice(label, "$value$unit", modifier) { direction ->
        val next = value + direction * step
        val adjusted = when {
            value == range.last && direction > 0 -> range.first
            value == range.first && direction < 0 -> range.last
            else -> next.coerceIn(range)
        }
        MeloXSettingsPreferences.setFloat(app, key, adjusted / factor)
    }
}

@Composable
private fun MixOptions(entry: Modifier, state: MeloXPlaybackUiState) {
    val app = LocalContext.current
    var settings by remember { mutableStateOf(MeloXAutoMixSettings.read(app)) }
    Choice("AutoMix 无缝过渡", if (state.autoMixEnabled) "开启" else "关闭", entry) {
        state.toggleAutoMix()
    }
    if (!state.autoMixEnabled) return
    val smart = settings.mode == MeloXAutoMixMode.Smart
    Choice("混音模式", if (smart) "智能" else "固定时长") {
        val mode = if (smart) MeloXAutoMixMode.Fixed else MeloXAutoMixMode.Smart
        MeloXPlaybackModePreferences.setAutoMixString(app, "automix_mode", mode.name)
        settings = MeloXAutoMixSettings.read(app)
    }
    Choice("单曲循环无缝衔接", if (settings.mixLoops) "开启" else "关闭") {
        MeloXPlaybackModePreferences.setAutoMixBoolean(app, "automix_loop", !settings.mixLoops)
        settings = MeloXAutoMixSettings.read(app)
    }
    Choice("淡化时长", "${settings.fixedDurationMs / 1000} 秒") { delta ->
        val times = listOf(3000L, 6000L, 8000L, 12000L, 16000L, 20000L)
        val next = (times.indexOf(settings.fixedDurationMs) + delta + times.size) % times.size
        MeloXPlaybackModePreferences.setAutoMixLong(app, "automix_fixed_duration_ms", times[next])
        settings = MeloXAutoMixSettings.read(app)
    }
    if (smart) Choice("分析在线歌曲", if (settings.analyzeStreaming) "开启" else "关闭") {
        MeloXPlaybackModePreferences.setAutoMixBoolean(app, "automix_analyze_streaming", !settings.analyzeStreaming)
        settings = MeloXAutoMixSettings.read(app)
    }
}

@Composable
private fun RecordOptions(entry: Modifier) {
    val app = LocalContext.current
    val style = recordStyle()
    Choice("唱片样式", style.title, entry) { delta ->
        val all = RecordStyle.entries
        val next = all[(style.ordinal + delta + all.size) % all.size]
        MeloXSettingsPreferences.setString(app, RECORD_STYLE, next.name)
    }
    Switch("唱片旋转", RECORD_SPIN, true)
    NumberOption("每圈时长", RECORD_PERIOD, 22f, 8..48, 2, " 秒")
    Switch("封面动画", "player_artwork_motion", true)
    Switch("减少动态效果", "reduce_motion", false)
}

@Composable
private fun LyricOptions(entry: Modifier, state: MeloXPlaybackUiState) {
    val app = LocalContext.current
    NumberOption("歌词大小", "lyrics_font_scale", 1f, 80..125, 5, "%", true, entry)
    run {
        val context = LocalContext.current
        val enabled = MeloXSettingsRuntime.lyricBlurEnabled
        Choice("非当前行模糊", if (enabled) "开启" else "关闭") {
            MeloXSettingsPreferences.setBoolean(context, "lyrics_non_current_blur", !enabled)
        }
        if (enabled) NumberOption("模糊强度", "lyrics_blur_strength", 1f, 25..150, 5, "%", true)
    }
    val identity = remember(state.mediaId) {
        state.mediaId?.let(com.lladlam.melox.playback.PlaybackTrackIdentity::decode)
    }
    if (identity != null) {
        val position = songLyricSources.indexOfFirst { it.first == SongLyricChoices.choice(identity) }.coerceAtLeast(0)
        Choice("本曲词源", songLyricSources[position].second) { step ->
            val next = (position + step + songLyricSources.size) % songLyricSources.size
            SongLyricChoices.change(identity, songLyricSources[next].first)
        }
        val key = remember(identity) { identity.songTimingKey() }
        val offset by remember(key) { BilibiliLyricOffsetStore.state(app, key) }
        Choice("本曲时间", offsetLabel(offset)) { step ->
            BilibiliLyricOffsetStore.write(app, key, offset + step * 100)
        }
    }
    Switch("歌词回弹", "lyrics_cascade_bounce_enabled", true)
    if (MeloXSettingsRuntime.lyricCascadeBounceEnabled)
        NumberOption("回弹强度", "lyrics_cascade_bounce", .26f, 0..80, 2, "%", true)
    NumberOption("换行时长", "lyrics_cascade_duration_ms", 740f, 200..1200, 20, " ms")
    Switch("逐字高亮", "lyrics_word_by_word", true)
    Switch("歌词翻译", "lyrics_translation", true)
    if (MeloXSettingsRuntime.showLyricTranslation)
        NumberOption("译文字号", "lyrics_translation_font_scale", .65f, 50..80, 5, "%", true)
    val mode = MeloXSettingsRuntime.lyricTranslationDisplayMode
    val all = mode == MeloXLyricAnnotationDisplayMode.AllLines
    Choice("译文范围", if (all) "全部歌词" else "仅当前行") {
        val next = if (all) MeloXLyricAnnotationDisplayMode.FocusedLine else MeloXLyricAnnotationDisplayMode.AllLines
        MeloXSettingsPreferences.setString(app, "lyrics_translation_display_mode", next.name)
    }
    NumberOption("译文不透明度", "lyrics_translation_opacity", .9f, 40..90, 5, "%", true)
    Switch("歌词音译", "lyrics_romanization", false)
    if (MeloXSettingsRuntime.showLyricRomanization) {
        NumberOption("音译字号", "lyrics_romanization_font_scale", .65f, 50..80, 5, "%", true)
        val showAll = MeloXSettingsRuntime.lyricRomanizationDisplayMode == MeloXLyricAnnotationDisplayMode.AllLines
        Choice("音译范围", if (showAll) "全部歌词" else "仅当前行") {
            val next = if (showAll) MeloXLyricAnnotationDisplayMode.FocusedLine else MeloXLyricAnnotationDisplayMode.AllLines
            MeloXSettingsPreferences.setString(app, "lyrics_romanization_display_mode", next.name)
        }
    }
    Switch("自动选择歌词", "lyrics_auto_select", true)
    if (MeloXSettingsRuntime.automaticLyricSelectionEnabled) {
        val index = globalLyricSources.indexOfFirst { it.first == MeloXSettingsRuntime.lyricLookup }.coerceAtLeast(0)
        Choice("歌词搜索来源", globalLyricSources[index].second) { step ->
            val next = (index + step + globalLyricSources.size) % globalLyricSources.size
            MeloXSettingsPreferences.setString(app, "lyrics_lookup", globalLyricSources[next].first)
        }
    }
    Switch("自动跟随进度", "lyrics_auto_follow", true)
    Switch("对唱与和声分栏", "lyrics_vocal_layout", true)
    if (MeloXSettingsRuntime.lyricVocalLayout) {
        Switch("未标注的多人歌曲交替显示", "lyrics_estimate_sides", true)
        Switch("识别括号和声", "lyrics_qq_bracket_backing", true)
    }
    Switch("估算逐字时间", "lyrics_pseudo_timing", false)
    Switch("减少歌词动态效果", "lyrics_reduce_motion", false)
    Switch("歌词辉光", "lyrics_glow_enabled", true)
    if (MeloXSettingsRuntime.lyricGlowEnabled) {
        NumberOption("辉光强度", "lyrics_glow_strength", 1f, 0..150, 5, "%", true)
        Switch("仅长音辉光", "lyrics_glow_long_tones_only", true)
    }
}

@Composable
private fun GlassOptions(entry: Modifier) {
    NumberOption("通透度", TvClarity, 58f, 0..100, 5, "%", modifier = entry)
    NumberOption("边缘高光", TvLight, 55f, 0..100, 5, "%")
    if (tvCanRefract()) {
        val frost = MeloXSettingsRuntime.frostedGlassEnabled
        val app = LocalContext.current
        Choice("材质", if (frost) "磨砂玻璃" else "液态玻璃") {
            MeloXSettingsPreferences.setBoolean(app, "player_frosted_glass", !frost)
        }
        if (!frost) {
            NumberOption("折射强度", TvBend, 52f, 0..100, 5, "%")
            NumberOption("材质混合", TvMaterial, 36f, 0..100, 2, "%")
            NumberOption("背景原色保留", TvOriginalColor, 22f, 0..100, 2, "%")
            NumberOption("背景模糊", TvBlur, 6f, 0..(if (LanyinMotionGlobal.tier == LanyinMotionTier.High) 18 else 9), 1, " dp")
        }
    }
}

@Composable
private fun PreviewGlass() {
    val symbols = listOf(MeloXSymbol.Previous, MeloXSymbol.Play, MeloXSymbol.Next)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        TransportPill {
            symbols.forEachIndexed { i, symbol ->
                val active = i == 1
                Box(Modifier.size(if (active) 68.dp else 46.dp, 46.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(if (active) Color.White else Color.Transparent), contentAlignment = Alignment.Center) {
                    MeloXSymbolIcon(symbol, Modifier.size(22.dp),
                        color = if (active) Color.Black else Color.White, iconSize = 20.sp)
                }
            }
        }
    }
}

@Composable
private fun WallpaperOptions(entry: Modifier, slot: SceneSlot, select: (BackgroundScene) -> Unit, toggle: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var pending by rememberSaveable { mutableStateOf<BackgroundScene?>(null) }
    var pendingNight by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val name = stringSetting(slot.key)
    fun message(text: String) = android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_LONG).show()
    fun save(target: SceneSlot, uri: android.net.Uri?) {
        if (busy) return
        busy = true
        scope.launch {
            try { SceneGallery.replace(app, target, uri) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { message("背景保存失败，请检查文件和剩余空间") }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = pending
        pending = null
        if (uri != null && target != null) save(SceneSlot(target, pendingNight), uri)
    }
    Choice("使用页面", slot.scene.label, entry) {
        select(if (slot.scene == BackgroundScene.Home) BackgroundScene.Player else BackgroundScene.Home)
    }
    Choice("外观", if (slot.dark) "深色" else "浅色") { toggle() }
    val importKey = remember { FocusRequester() }
    TvAction(when {
        busy -> "正在处理图片…"
        name.isEmpty() -> "选择背景图片"
        else -> "更换背景图片"
    }, Modifier.fillMaxWidth().focusRequester(importKey)) {
        if (!busy && pending == null) {
            pending = slot.scene
            pendingNight = slot.dark
            try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            catch (_: android.content.ActivityNotFoundException) {
                pending = null
                message("这台电视没有图片选择器")
            } catch (_: SecurityException) {
                pending = null
                message("系统未允许访问所选图片")
            }
        }
    }
    if (name.isNotEmpty()) {
        val low = LanyinMotionGlobal.tier == LanyinMotionTier.Low
        NumberOption("图片不透明度", slot.opacity, 1f, 0..100, 5, "%", true)
        NumberOption("遮罩强度", slot.mask, slot.defaultMask, 0..100, 5, "%", true)
        NumberOption("背景模糊", slot.blur, slot.defaultBlur, 0..(if (low) 10 else 32), 2, " dp")
        if (Build.VERSION.SDK_INT >= 33 && !low) Switch("玻璃折射", slot.glass, false)
        TvAction("恢复封面配色", Modifier.fillMaxWidth(), details = "只清除当前页面和明暗模式的背景") {
            if (!busy) {
                importKey.tryFocus()
                save(slot, null)
            }
        }
    }
}
