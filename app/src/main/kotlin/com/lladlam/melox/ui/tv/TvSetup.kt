package com.lladlam.melox.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.provider.MusicServiceIcon
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.R
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.ui.legal.*
import com.lladlam.melox.ui.theme.MeloXBrandLogo
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.account.rememberNeteaseSessionStore
import com.lladlam.melox.ui.settings.MeloXPageAppearance
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class FirstRun(val rows: Int) {
    Legal(6), Cloud(3), Appearance(3), Source(tvSetupServices.size), Access(3), Ready(2)
}

@Composable
internal fun TvSetup(
    firstLaunch: Boolean,
    needsCloudChoice: Boolean,
    acceptTerms: () -> Unit,
    chooseCloud: (Boolean) -> Unit,
    chooseSource: (MusicSource) -> Unit,
    leave: () -> Unit,
    startModifier: Modifier = Modifier,
    neteaseSession: NeteaseSessionStore = rememberNeteaseSessionStore(),
) {
    var page by rememberSaveable { mutableStateOf(FirstRun.Legal) }
    val step = if (!firstLaunch || (page != FirstRun.Legal && needsCloudChoice)) FirstRun.Cloud else page
    val colors = MaterialTheme.colorScheme
    val input = LocalInputModeManager.current
    var document by rememberSaveable { mutableStateOf<MeloXLegalDocument?>(null) }
    val context = LocalContext.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val cloudStep = rememberSaveable { needsCloudChoice }
    val total = if (!firstLaunch) 1 else FirstRun.entries.size - if (cloudStep) 0 else 1
    val position = when {
        !firstLaunch -> 1
        cloudStep || step == FirstRun.Legal -> step.ordinal + 1
        else -> step.ordinal
    }
    var source by rememberSaveable { mutableStateOf(MusicSource.Local) }
    var login by rememberSaveable { mutableStateOf<MusicSource?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var serviceRow by rememberSaveable { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { revision++ }
    fun appearance(option: MeloXPageAppearance) {
        MeloXSettingsPreferences.setString(context, "page_appearance", option.name)
        MeloXSettingsRuntime.pageAppearance = option
        MeloXSettingsPreferences.setBoolean(context, "appearance_picker_completed", true)
        page = FirstRun.Source
    }
    fun select(target: MusicSource) {
        source = target
        page = FirstRun.Access
    }
    val reduced = MeloXSettingsRuntime.reduceMotion
    val dark = colors.surface.luminance() < .45f
    val tint = if (dark) Color(0xffff97bd) else Color(0xffa0275a)
    val ink = colors.onSurface
    val sub = colors.onSurfaceVariant
    BackHandler {
        when {
            document != null -> document = null
            login != null -> login = null
            !firstLaunch || step == FirstRun.Legal -> leave()
            step == FirstRun.Access -> page = FirstRun.Source
            step == FirstRun.Ready -> page = FirstRun.Access
            step == FirstRun.Source -> page = FirstRun.Appearance
            else -> page = FirstRun.Legal
        }
    }
    val activeLogin = login
    if (step == FirstRun.Source && activeLogin != null) {
        TvSetupLogin(activeLogin, neteaseSession, dismiss = {
            if (login == activeLogin) { login = null; revision++ }
        }, connected = {
            if (login == activeLogin) {
                login = null
                revision++
                select(activeLogin)
            }
        })
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.surface).drawWithCache {
        // Paint the static ambient light once per size or theme, including older TV boxes.
        val rose = Brush.radialGradient(
            listOf(tint.copy(alpha = .19f), tint.copy(alpha = 0f)),
            center = Offset(.09f * size.width, .01f * size.height), radius = size.maxDimension * .55f,
        )
        val blue = Color(0xff8277ec)
        val glow = Brush.radialGradient(
            listOf(blue.copy(alpha = if (dark) .33f else .22f), blue.copy(alpha = 0f)),
            center = Offset(.88f * size.width, .86f * size.height), radius = size.maxDimension * .58f,
        )
        onDrawBehind { drawRect(rose); drawRect(glow) }
    }.windowInsetsPadding(WindowInsets.safeDrawing)) {
        val short = maxHeight < 460.dp || maxWidth < 820.dp
        val large = maxWidth >= 1170.dp && maxHeight >= 650.dp
        val gutter = maxWidth * .057f
        val space = if (short) 8.dp else 15.dp
        Column(Modifier.fillMaxSize().padding(horizontal = gutter, vertical = maxHeight * .052f)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MeloXBrandLogo(if (short) 42.dp else 58.dp)
                Text("Lunora", fontSize = if (short) 20.sp else 24.sp, fontWeight = FontWeight.Bold, color = ink)
                Spacer(Modifier.weight(1f))
                if (total > 1) {
                    Text("0$position  /  0$total", color = sub, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(12.dp))
                    repeat(total) { index ->
                        val paint by animateColorAsState(
                            if (index < position) tint else ink.copy(alpha = .14f),
                            tween(if (reduced) 0 else 220), label = "tv-setup-progress",
                        )
                        Box(Modifier.padding(start = 5.dp).size(if (short) 26.dp else 38.dp, 5.dp)
                            .background(paint, CircleShape))
                    }
                }
            }
            key(step) {
                val scroll = rememberScrollState()
                val longText = scroll.canScrollForward || scroll.canScrollBackward
                val choices = remember { List(step.rows) { FocusRequester() } }
                val paragraph = remember { FocusRequester() }
                var focused by rememberSaveable {
                    mutableIntStateOf(if (step == FirstRun.Source) serviceRow.coerceIn(choices.indices) else 0)
                }
                var reading by remember { mutableStateOf(false) }
                val reveal = remember { Animatable(if (reduced) 1f else .54f) }
                LaunchedEffect(Unit) { reveal.animateTo(1f, tween(if (reduced) 0 else 230)) }
                LaunchedEffect(window, document, longText, revision) {
                    if (document != null) return@LaunchedEffect
                    input.requestInputMode(InputMode.Keyboard)
                    // A dialog dismiss or a step change may precede attachment by several frames.
                    repeat(6) {
                        withFrameNanos { }
                        if (reading && longText || choices[focused.coerceIn(choices.indices)].tryFocus()) return@LaunchedEffect
                    }
                }
                val title = when (step) {
                    FirstRun.Legal -> stringResource(R.string.legal_welcome)
                    FirstRun.Cloud -> "音乐源兼容配置"
                    FirstRun.Appearance -> "选择页面外观"
                    FirstRun.Source -> "连接音乐账号"
                    FirstRun.Access -> "选择所需权限"
                    FirstRun.Ready -> if (source == MusicSource.Netease)
                        neteaseSession.profile?.nickname?.takeIf { it.isNotBlank() }?.let { "欢迎，$it" } ?: "准备好了"
                    else "准备好了"
                }
                val message = when (step) {
                    FirstRun.Legal -> stringResource(R.string.legal_welcome_body) + "\n\n" +
                        stringResource(R.string.legal_agree_note)
                    FirstRun.Cloud -> "云控仅用于音乐源及相关功能的兼容配置。启用后，每次进入前台时会检查签名配置，保持前台运行时每两小时再检查一次。\n\n" +
                        "选择“同意并启用”即同意云控隐私协议。暂不启用不影响其他独立功能。"
                    FirstRun.Appearance -> "选择你的页面风格。电视保留侧边导航和大屏布局。稍后可在“设置”中调整唱片、歌词和背景。"
                    FirstRun.Source -> "选择音乐服务并登录，或直接进入本地音乐。已登录的平台可以直接使用。\n\n按返回键可以再连接其他平台，最后选中的服务将用于首页。"
                    FirstRun.Access -> "通知权限用于显示播放控制，音频权限用于读取本地歌曲。\n\n两项都可跳过，之后也能在系统设置中授权。"
                    FirstRun.Ready -> "首页将使用${source.displayName}。\n\n向左打开侧栏，进入“音乐服务”可以切换账号、音源或扫描本地音乐。"
                }
                Row(Modifier.weight(1f).fillMaxWidth().padding(vertical = space).graphicsLayer {
                    alpha = reveal.value
                    translationX = (1f - reveal.value) * 22.dp.toPx()
                }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(gutter * .8f)) {
                    val scrollKeys = if (!longText) Modifier else Modifier.focusRequester(paragraph)
                        .onFocusChanged { reading = it.isFocused }
                        .onPreviewKeyEvent {
                            if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                                Key.DirectionRight, Key.DirectionCenter, Key.Enter -> choices[focused].tryFocus()
                                Key.DirectionDown, Key.DirectionUp -> {
                                    val dir = if (it.key == Key.DirectionDown) 1 else -1
                                    scroll.dispatchRawDelta(dir * scroll.viewportSize * .55f)
                                    true
                                }
                                else -> false
                            }
                        }.focusable()
                    Column(Modifier.weight(1.13f).fillMaxHeight().then(scrollKeys)
                        .border(1.5.dp, if (reading) tint else Color.Transparent, RoundedCornerShape(18.dp))
                        .verticalScroll(scroll).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(space, Alignment.CenterVertically)) {
                        Text(title, color = ink, fontWeight = FontWeight.Bold,
                            fontSize = if (large) 39.sp else if (short) 26.sp else 32.sp,
                            lineHeight = if (large) 49.sp else 39.sp)
                        Text(message, color = sub, fontSize = if (large) 20.sp else if (short) 15.sp else 17.sp,
                            lineHeight = if (large) 31.sp else if (short) 22.sp else 26.sp)
                    }
                    val shape = RoundedCornerShape(if (short) 22.dp else 32.dp)
                    val menu = rememberScrollState()
                    val margin = if (large) 24.dp else if (short) 13.dp else 19.dp
                    val gap = if (large) 14.dp else 10.dp
                    val inset = with(LocalDensity.current) { margin.roundToPx() }
                    val spacing = with(LocalDensity.current) { gap.roundToPx() }
                    val heights = remember { mutableStateMapOf<Int, Int>() }
                    // Explicit DPAD targets can receive focus while still outside the clip.
                    // Use measured heights, including wrapped service names and font scaling.
                    val top = (0 until focused).sumOf { (heights[it] ?: 0) + spacing }
                    val height = heights[focused] ?: 0
                    val viewport = menu.viewportSize
                    LaunchedEffect(focused, top, height, viewport, inset) {
                        if (viewport <= 0 || height == 0) return@LaunchedEffect
                        val lower = (top + height + 2 * inset - viewport).coerceIn(0, top)
                        val target = menu.value.coerceIn(lower, top).coerceAtMost(menu.maxValue)
                        if (target != menu.value) {
                            if (reduced) menu.scrollTo(target)
                            else menu.animateScrollTo(target, tween(145))
                        }
                    }
                    Column(Modifier.weight(1f).border(1.dp, ink.copy(alpha = .095f), shape)
                        .background(if (dark) Color.White.copy(alpha = .065f) else Color.White.copy(alpha = .54f), shape)
                        .clip(shape).verticalScroll(menu).focusGroup()
                        .padding(margin),
                        verticalArrangement = Arrangement.spacedBy(gap)) {
                        @Composable
                        fun choice(index: Int, label: String, icon: MeloXSymbol, source: MusicSource? = null,
                                   action: () -> Unit) {
                            val target = Modifier.fillMaxWidth().onSizeChanged { heights[index] = it.height }
                                .focusRequester(choices[index])
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        focused = index
                                        if (step == FirstRun.Source) serviceRow = index
                                    }
                                }
                                .focusProperties {
                                    up = choices.getOrNull(index - 1) ?: FocusRequester.Cancel
                                    down = choices.getOrNull(index + 1) ?: FocusRequester.Cancel
                                    left = if (longText) paragraph else FocusRequester.Cancel
                                }
                            SetupChoice(label, icon, source, large, short, target, action,
                                if (step == FirstRun.Ready && index == 0) startModifier else Modifier)
                        }
                        when (step) {
                            FirstRun.Legal -> {
                                val policy = MeloXLegalDocument.PrivacyPolicy
                                val disclaimer = MeloXLegalDocument.Disclaimer
                                choice(0, policy.localizedTitle(context), MeloXSymbol.Book) { document = policy }
                                choice(1, disclaimer.localizedTitle(context), MeloXSymbol.Info) { document = disclaimer }
                                choice(2, stringResource(R.string.legal_agree_continue), MeloXSymbol.CheckCircle) {
                                    acceptTerms()
                                    page = FirstRun.Appearance
                                }
                                choice(3, stringResource(R.string.legal_decline_exit), MeloXSymbol.Xmark, action = leave)
                                choice(4, stringResource(R.string.onboarding_licenses), MeloXSymbol.Book) {
                                    showTvProject(context, credits = true)
                                }
                                choice(5, "项目主页", MeloXSymbol.Info) { showTvProject(context, credits = false) }
                            }
                            FirstRun.Cloud -> {
                                choice(0, "查看云控隐私协议", MeloXSymbol.Book) { document = MeloXLegalDocument.CloudControlPrivacy }
                                choice(1, "暂不启用", MeloXSymbol.Clock) { chooseCloud(false) }
                                choice(2, "同意并启用", MeloXSymbol.CheckCircle) { chooseCloud(true) }
                            }
                            FirstRun.Appearance -> {
                                val restore = com.lladlam.melox.ui.settings.rememberSettingsImport {
                                    appearance(MeloXSettingsRuntime.pageAppearance)
                                }
                                choice(0, "Lunora 外观", MeloXSymbol.Sparkles) { appearance(MeloXPageAppearance.MeloX) }
                                choice(1, "Apple Music 外观", MeloXSymbol.MusicNote) { appearance(MeloXPageAppearance.Sonify) }
                                choice(2, "导入配置", MeloXSymbol.Download, action = restore)
                            }
                            FirstRun.Source -> {
                                val accounts = tvSetupAccounts(neteaseSession, revision)
                                tvSetupServices.forEachIndexed { index, target ->
                                    val signedIn = target in accounts
                                    val title = target.displayName + if (signedIn) " · 已登录" else ""
                                    choice(index, title, MeloXSymbol.MusicNote, target) {
                                        if (target == MusicSource.Local || signedIn) select(target)
                                        else login = target
                                    }
                                }
                            }
                            FirstRun.Access -> {
                                val access = tvSetupAccess(revision)
                                choice(0, "继续", MeloXSymbol.CheckCircle) { page = FirstRun.Ready }
                                choice(1, access.notificationLabel, MeloXSymbol.Message, action = access.notifications)
                                choice(2, access.audioLabel, MeloXSymbol.Storage, action = access.audio)
                            }
                            FirstRun.Ready -> {
                                choice(0, "开始使用", MeloXSymbol.Play) { chooseSource(source) }
                                choice(1, "更换音乐服务", MeloXSymbol.Switch) { page = FirstRun.Source }
                            }
                        }
                    }
                }
                Text(when {
                    reading -> "↑ ↓  阅读说明      →  返回选项"
                    longText -> "↑ ↓  移动      确认  选择      ←  阅读说明"
                    else -> "↑ ↓  移动      确认  选择"
                }, color = sub, fontSize = if (large) 17.sp else 14.sp, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
    document?.let { current -> MeloXLegalDocumentDialog(current) { document = null } }
}

@Composable
private fun SetupChoice(
    label: String, icon: MeloXSymbol, source: MusicSource?, large: Boolean, short: Boolean,
    modifier: Modifier, action: () -> Unit, surface: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val lift = animateFloatAsState(if (focused && !MeloXSettingsRuntime.reduceMotion) 1.03f else 1f,
        tween(if (MeloXSettingsRuntime.reduceMotion) 0 else 155), label = "tv-setup-focus")
    val shape = RoundedCornerShape(if (short) 12.dp else 17.dp)
    val fg = if (focused) colors.surface else colors.onSurface
    Row(modifier.graphicsLayer { scaleX = lift.value; scaleY = lift.value }
        .then(surface).onFocusChanged { focused = it.isFocused }.clip(shape)
        .background(if (focused) colors.onSurface else colors.onSurface.copy(alpha = .065f))
        .clickable(role = Role.Button, onClick = action)
        .heightIn(min = if (large) 76.dp else if (short) 48.dp else 62.dp)
        .padding(horizontal = if (short) 13.dp else 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(if (short) 9.dp else 15.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val size = if (large) 30.dp else 23.dp
        if (source == null) MeloXSymbolIcon(icon, Modifier.size(size), color = fg)
        else MusicServiceIcon(source, Modifier.size(size))
        Text(label, Modifier.weight(1f), fontSize = if (large) 21.sp else if (short) 16.sp else 18.sp,
            fontWeight = FontWeight.SemiBold, color = fg)
        if (focused) MeloXSymbolIcon(MeloXSymbol.ChevronRight, Modifier.size(18.dp), color = fg, iconSize = 15.sp)
    }
}

/** Keep non-interactive paragraphs scrollable with a remote, including long paragraphs. */
@Composable
internal fun tvDocumentKeys(state: LazyListState, close: () -> Unit): Modifier {
    if (!com.lladlam.melox.ui.layout.isLunoraTelevision()) return Modifier
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var motion by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(state) { withFrameNanos { }; first.tryFocus() }
    return Modifier.focusRequester(first).onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val direction = when (event.key) {
            Key.DirectionDown, Key.PageDown -> 1
            Key.DirectionUp, Key.PageUp -> -1
            Key.DirectionLeft -> { close(); return@onPreviewKeyEvent true }
            else -> return@onPreviewKeyEvent false
        }
        val step = state.layoutInfo.viewportSize.height * .68f
        motion?.cancel()
        motion = scope.launch { state.scrollBy(direction * step) }
        true
    }.focusable()
}
