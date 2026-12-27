package com.lladlam.melox.ui.onboarding

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lladlam.melox.core.account.rememberNeteaseSessionStore
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.ui.account.NeteaseLoginScreen
import com.lladlam.melox.ui.account.QQMusicLoginScreen
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import kotlinx.coroutines.launch

/**
 * 首启向导（五屏）· 元素级一镜到底。
 *
 * ## 分层原则（这是本版的关键修正）
 *
 * 上一版把**整页内容**当成一个图层从按钮 rect 缩放出去，结果标题/说明/卡片被一起拉伸，
 * 文字变形、比例失真——看起来不是"按钮长成整屏"，而是"整页被捏扁再放大"。
 *
 * 本版按"主元素 / 辅助元素"分层：
 *
 * | 图层 | 角色 | 处理 |
 * |---|---|---|
 * | 承载面（纯 surface，不含内容） | **主元素** | 唯一做几何变形：rect 从按钮 rect 插值到全屏，圆角 28dp→0 |
 * | 新页内容 | 辅助 | **不缩放**（1/scale 抵消，上限 2.5 倍），只由 progress 驱动 alpha 与 8dp 位移 |
 * | 按钮文字「↓」 | 辅助 | 随承载面移动，前 25% 内 alpha 归零 |
 * | 旧页内容 | 辅助 | 只做 alpha 1→0（前 45%），不参与缩放 |
 *
 * ## 音源是真切换的
 *
 * 上一版向导只把选择写进一个没人读的偏好项。本版直接把主音源写进
 * [MusicProviderSelectionStore]——那是 MeloX 全应用读音源的唯一真源，
 * 所以向导选完立刻生效，音乐库/搜索/播放全部跟着变。
 *
 * QQ 音乐与网易云的登录页是 MeloX 自带的（扫码/手机号），这里直接复用，
 * 不重写一套——重写只会让两套登录状态打架。
 */
enum class LanyinOnbStep {
    Welcome,
    Source,
    Permissions,
    Performance,
    Ready,
    ;

    companion object {
        fun fromOrdinal(value: Int): LanyinOnbStep {
            val all = LanyinOnbStep.entries
            return all[value.coerceIn(0, all.lastIndex)]
        }
    }
}

/**
 * 音源选项。
 *
 * [meloxSource] 是它对应的 MeloX 音源；[supportsLogin] 决定是否显示「登录」按钮。
 * JS 脚本音源在 MeloX 里是插件（不占 MusicSource），所以它只作为"提示去设置里导入"存在。
 */
enum class LanyinSourceOption(
    val title: String,
    val subtitle: String,
    val meloxSource: MusicSource,
    val supportsLogin: Boolean,
    val isPlugin: Boolean = false,
) {
    Local("本地音乐", "扫描手机里的音频文件，完全离线", MusicSource.Local, supportsLogin = false),
    Netease("网易云音乐", "登录后同步歌单、每日推荐与云盘", MusicSource.Netease, supportsLogin = true),
    QqMusic("QQ 音乐", "登录后同步我喜欢、歌单与排行榜", MusicSource.QQMusic, supportsLogin = true),
    JsPlugin("JS 音源插件", "在「设置 → 音源管理」的「管理音乐源插件」里导入 LX 风格脚本", MusicSource.Local, supportsLogin = false, isPlugin = true),
}

data class LanyinOnboardingResult(
    /** 主音源：向导结束时写进 MusicProviderSelectionStore。 */
    val primarySource: MusicSource,
    val tier: LanyinMotionTier,
    val loggedInSources: Set<MusicSource>,
)

private val OnbEasing = CubicBezierEasing(0.22f, 0f, 0.12f, 1f)

/** 内容淡入区间：承载面长到 45% 才开始出现，85% 已完全可见。 */
private const val CONTENT_FADE_START = 0.45f
private const val CONTENT_FADE_END = 0.85f

/** 旧页淡出区间。 */
private const val OUTGOING_FADE_END = 0.45f

/** 按钮文字消失区间：很快，因为它要"变成"承载面。 */
private const val LABEL_FADE_END = 0.25f

/**
 * 内容反向缩放的上限。
 *
 * 承载面在 p 很小时只有按钮大小（不到屏幕 1%），1/scale 会到几十上百倍；
 * 即使 alpha=0，图层仍会按该倍率申请离屏缓冲。上一代用 500 倍时实测 p90 从 32ms 恶化到 1150ms。
 */
private const val MAX_COUNTER_SCALE = 2.5f

@Composable
fun LanyinOnboardingHost(
    tier: LanyinMotionTier,
    onFinish: (LanyinOnboardingResult) -> Unit,
    onOpenLicenses: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val neteaseSession = rememberNeteaseSessionStore()

    var stepIndex by remember { mutableIntStateOf(LanyinOnbStep.Welcome.ordinal) }
    var previousIndex by remember { mutableIntStateOf(-1) }
    var chosenSource by remember { mutableStateOf(LanyinSourceOption.Local) }
    val loggedIn = remember { mutableStateListOf<MusicSource>() }
    var tierOverride by remember { mutableStateOf(tier) }

    // 登录页覆盖层：QQ / 网易云复用 MeloX 自带实现（扫码 + 手机号），不另写一套。
    var loginTarget by remember { mutableStateOf<MusicSource?>(null) }

    val progress = remember { Animatable(1f) }
    var settled by remember { mutableStateOf(true) }
    var originRect by remember { mutableStateOf<Rect?>(null) }
    val buttonRects = remember { mutableMapOf<Int, Rect>() }

    val durationMillis = when (tierOverride) {
        LanyinMotionTier.High -> 520
        LanyinMotionTier.Low -> 320
        else -> 420
    }

    fun travelTo(targetIndex: Int, fromIndex: Int) {
        if (targetIndex == stepIndex || !settled) return
        originRect = buttonRects[fromIndex]
        previousIndex = stepIndex
        stepIndex = targetIndex
        settled = false
        scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = durationMillis, easing = OnbEasing))
            settled = true
            previousIndex = -1
        }
    }

    fun goNext() {
        if (stepIndex >= LanyinOnbStep.entries.lastIndex) return
        travelTo(stepIndex + 1, fromIndex = stepIndex)
    }

    fun goBack() {
        if (stepIndex <= 0) return
        travelTo(stepIndex - 1, fromIndex = stepIndex - 1)
    }

    BackHandler(enabled = stepIndex > 0 && loginTarget == null) { goBack() }

    // ── 登录覆盖层 ─────────────────────────────────────────────────────────
    when (loginTarget) {
        MusicSource.QQMusic -> {
            QQMusicLoginScreen(
                onDismiss = { loginTarget = null },
                onLoggedIn = {
                    loginTarget = null
                    if (!loggedIn.contains(MusicSource.QQMusic)) loggedIn.add(MusicSource.QQMusic)
                    chosenSource = LanyinSourceOption.QqMusic
                },
            )
            return
        }
        MusicSource.Netease -> {
            NeteaseLoginScreen(
                session = neteaseSession,
                onDismiss = { loginTarget = null },
                onLoggedIn = {
                    loginTarget = null
                    if (!loggedIn.contains(MusicSource.Netease)) loggedIn.add(MusicSource.Netease)
                    chosenSource = LanyinSourceOption.Netease
                },
            )
            return
        }
        else -> Unit
    }

    val current = LanyinOnbStep.fromOrdinal(stepIndex)
    val previous = previousIndex.takeIf { it >= 0 }?.let { LanyinOnbStep.fromOrdinal(it) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val p = progress.value
        val cornerStartPx = with(density) { 28.dp.toPx() }
        val shape = RoundedCornerShape(28.dp)

        Box(Modifier.fillMaxSize().background(BASE_COLOR)) {

            // ── 层 1：旧页。只降 alpha，不缩放。 ────────────────────────────
            if (previous != null) {
                val outgoingAlpha = (1f - (p / OUTGOING_FADE_END)).coerceIn(0f, 1f)
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = outgoingAlpha }) {
                    StepContent(
                        step = previous,
                        tier = tierOverride,
                        chosen = chosenSource,
                        loggedIn = loggedIn,
                        onChoose = {},
                        onLogin = {},
                        onButtonRect = {},
                        onNext = {},
                        onBack = {},
                        onFinish = {},
                        interactive = false,
                    )
                }
            }

            // ── 层 2：承载面（主元素）+ 内容（辅助，不缩放） ─────────────────
            val origin = originRect
            if (origin == null || p >= 0.999f) {
                Box(Modifier.fillMaxSize().clip(shape)) {
                    StepContent(
                        step = current,
                        tier = tierOverride,
                        chosen = chosenSource,
                        loggedIn = loggedIn,
                        onChoose = { chosenSource = it },
                        onLogin = { loginTarget = it },
                        onButtonRect = { buttonRects[stepIndex] = it },
                        onNext = ::goNext,
                        onBack = ::goBack,
                        onFinish = {
                            onFinish(
                                LanyinOnboardingResult(
                                    primarySource = chosenSource.meloxSource,
                                    tier = tierOverride,
                                    loggedInSources = loggedIn.toSet(),
                                ),
                            )
                        },
                        interactive = settled,
                    )
                }
            } else {
                val startW = origin.width.coerceAtLeast(1f)
                val startH = origin.height.coerceAtLeast(1f)
                val curW = startW + (widthPx - startW) * p
                val curH = startH + (heightPx - startH) * p
                val scaleX = (curW / widthPx).coerceAtLeast(0.02f)
                val scaleY = (curH / heightPx).coerceAtLeast(0.02f)
                val counter = (1f / scaleX).coerceAtMost(MAX_COUNTER_SCALE)
                val counterY = (1f / scaleY).coerceAtMost(MAX_COUNTER_SCALE)

                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            transformOrigin = TransformOrigin.Center
                            this.scaleX = scaleX
                            this.scaleY = scaleY
                            val curLeft = origin.left + (0f - origin.left) * p
                            val curTop = origin.top + (0f - origin.top) * p
                            translationX = curLeft + (curW - widthPx) / 2f
                            translationY = curTop + (curH - heightPx) / 2f
                            val radiusPx = cornerStartPx * (1f - p)
                            this.shape = RoundedCornerShape((radiusPx / scaleX.coerceAtLeast(0.02f)).toDp())
                            clip = true
                        }
                        .background(BASE_COLOR)
                        // 转场期间吞掉所有输入：不允许在动画中途点下一屏
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        },
                ) {
                    val contentAlpha = smoothstep(
                        ((p - CONTENT_FADE_START) / (CONTENT_FADE_END - CONTENT_FADE_START)).coerceIn(0f, 1f),
                    )
                    if (contentAlpha > 0.01f) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    this.scaleX = counter
                                    this.scaleY = counterY
                                    alpha = contentAlpha
                                    translationY = with(density) { (8f * (1f - contentAlpha)).dp.toPx() }
                                },
                        ) {
                            StepContent(
                                step = current,
                                tier = tierOverride,
                                chosen = chosenSource,
                                loggedIn = loggedIn,
                                onChoose = {},
                                onLogin = {},
                                onButtonRect = {},
                                onNext = {},
                                onBack = {},
                                onFinish = {},
                                interactive = false,
                            )
                        }
                    }

                    val labelAlpha = (1f - (p / LABEL_FADE_END)).coerceIn(0f, 1f)
                    if (labelAlpha > 0.01f) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    this.scaleX = counter
                                    this.scaleY = counterY
                                    alpha = labelAlpha
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("↓", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = ACCENT)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepContent(
    step: LanyinOnbStep,
    tier: LanyinMotionTier,
    chosen: LanyinSourceOption,
    loggedIn: List<MusicSource>,
    onChoose: (LanyinSourceOption) -> Unit,
    onLogin: (MusicSource) -> Unit,
    onButtonRect: (Rect) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onFinish: () -> Unit,
    interactive: Boolean,
) {
    when (step) {
        LanyinOnbStep.Welcome -> WelcomePage(tier, onButtonRect, onNext, interactive)
        LanyinOnbStep.Source -> SourcePage(tier, chosen, loggedIn, onChoose, onLogin, onButtonRect, onBack, onNext, interactive)
        LanyinOnbStep.Permissions -> OnboardingPermissionsPage(
            tier, onButtonRect, onBack, onNext, interactive,
        )
        LanyinOnbStep.Performance -> PerformancePage(tier, onButtonRect, onBack, onNext, interactive)
        LanyinOnbStep.Ready -> ReadyPage(chosen, tier, loggedIn, onBack, onFinish, interactive)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 页 1：欢迎
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun WelcomePage(
    tier: LanyinMotionTier,
    onButtonRect: (Rect) -> Unit,
    onNext: () -> Unit,
    interactive: Boolean,
) {
    Box(Modifier.fillMaxSize()) {
        LanyinFlowBackdrop(tier = tier, modifier = Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.padding(top = 40.dp)) {
                Text("Lunora", fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("L A N Y I N", fontSize = 12.sp, color = Color.White.copy(alpha = 0.55f))
                Spacer(Modifier.height(18.dp))
                Text("把喜欢的音乐，留在自己的设备里。", fontSize = 15.sp, color = Color.White.copy(alpha = 0.78f))
                Spacer(Modifier.height(28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("本地优先")
                    Pill("液态玻璃")
                    Pill("多音源")
                }
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("向下继续", fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
                Spacer(Modifier.height(12.dp))
                NextButton(onButtonRect, "开始设置", onNext, interactive)
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 页 2：音源（真切换 + 登录）
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SourcePage(
    tier: LanyinMotionTier,
    chosen: LanyinSourceOption,
    loggedIn: List<MusicSource>,
    onChoose: (LanyinSourceOption) -> Unit,
    onLogin: (MusicSource) -> Unit,
    onButtonRect: (Rect) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    interactive: Boolean,
) {
    PageScaffold(
        tier = tier,
        title = "选择音源",
        subtitle = "选一个作为主音源；登录后可以同步歌单与收藏。",
        onBack = onBack,
        interactable = interactive,
        footer = { NextButton(onButtonRect, "继续", onNext, interactive) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing12)) {
            LanyinSourceOption.entries.forEach { option ->
                val isLoggedIn = loggedIn.contains(option.meloxSource)
                SourceCard(
                    option = option,
                    selected = chosen == option,
                    loggedIn = isLoggedIn,
                    enabled = interactive,
                    onClick = { if (!option.isPlugin) onChoose(option) },
                    onLogin = if (option.supportsLogin && interactive) {
                        { onLogin(option.meloxSource) }
                    } else {
                        null
                    },
                )
            }
            Text(
                "提示：JS 音源插件请在「设置 → 音源管理」→「管理音乐源插件」里导入 .js 脚本。",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.45f),
            )
        }
    }
}

@Composable
private fun SourceCard(
    option: LanyinSourceOption,
    selected: Boolean,
    loggedIn: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLogin: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) ACCENT.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (selected) ACCENT else Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
            .clickable(enabled = enabled && !option.isPlugin, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    option.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = Color.White.copy(alpha = if (option.isPlugin) 0.6f else 1f),
                )
                if (loggedIn) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "已登录",
                        fontSize = 11.sp,
                        color = ACCENT,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(ACCENT.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(option.subtitle, fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.55f))
        }
        Spacer(Modifier.width(10.dp))
        if (onLogin != null && !loggedIn) {
            Text(
                "登录",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = ACCENT,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ACCENT.copy(alpha = 0.12f))
                    .clickable(onClick = onLogin)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (selected) ACCENT else Color.Transparent)
                .border(1.5.dp, if (selected) ACCENT else Color.White.copy(alpha = 0.2f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(ON_ACCENT))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 页 3：权限
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun OnboardingPermissionsPage(
    tier: LanyinMotionTier,
    onButtonRect: (Rect) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    interactive: Boolean,
) {
    PageScaffold(
        tier = tier,
        title = "授予权限",
        subtitle = "只申请真正会用到的权限，随时可以在系统设置里收回。",
        onBack = onBack,
        interactable = interactive,
        footer = { NextButton(onButtonRect, "继续", onNext, interactive) },
    ) {
        SetupPermissionRows(interactive, touch = false)
    }
}

@Composable
internal fun SetupPermissionRows(interactive: Boolean = true, touch: Boolean = true) {
    val context = LocalContext.current
    var notificationsGranted by remember { mutableStateOf(isNotificationGranted(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsGranted = isNotificationGranted(context)
    }

    // 本地音乐读取权限：授予后 MediaStore 扫描立即可用，用户不必再跑去设置页
    var audioGranted by remember { mutableStateOf(isAudioAccessGranted(context)) }
    val audioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        audioGranted = isAudioAccessGranted(context)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsGranted = isNotificationGranted(context)
                audioGranted = isAudioAccessGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Spacing12)) {
        PermissionRow(
            touch = touch,
            title = "通知权限",
            subtitle = "显示正在播放的通知与播放控制",
            granted = notificationsGranted,
            interactive = interactive,
            onGrant = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    val opened = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }.isSuccess
                    if (!opened) runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.fromParts("package", context.packageName, null)),
                        )
                    }
                }
            },
        )
        PermissionRow(
            touch = touch,
            title = "读取本地音乐",
            subtitle = "授予后自动扫描手机里的音频文件，不上传任何内容",
            granted = audioGranted,
            interactive = interactive,
            onGrant = {
                audioLauncher.launch(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Manifest.permission.READ_MEDIA_AUDIO
                    } else {
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    },
                )
            },
        )
        PermissionRow(
            touch = touch,
            title = "自定义音乐目录",
            subtitle = "在「设置 → 存储管理」里添加目录，不申请全盘权限",
            granted = false,
            onGrant = null,
        )
    }
}

@Composable
private fun PermissionRow(
    touch: Boolean,
    title: String,
    subtitle: String,
    granted: Boolean,
    onGrant: (() -> Unit)?,
    interactive: Boolean = true,
) {
    val ink = if (touch) androidx.compose.material3.MaterialTheme.colorScheme.onSurface else Color.White
    val success = if (touch) androidx.compose.material3.MaterialTheme.colorScheme.primary else ACCENT
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(ink.copy(alpha = 0.05f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = ink)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 12.5.sp, color = ink.copy(alpha = 0.66f))
        }
        if (onGrant != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                if (granted) "已授予" else "去授予",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (granted) success else ink,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (granted) success.copy(alpha = 0.12f) else ink.copy(alpha = 0.06f))
                    .clickable(enabled = interactive && !granted, onClick = onGrant)
                    .padding(horizontal = 14.dp, vertical = if (touch) 13.dp else 7.dp),
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 页 4：性能档位
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun PerformancePage(
    tier: LanyinMotionTier,
    onButtonRect: (Rect) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    interactive: Boolean,
) {
    PageScaffold(
        tier = tier,
        title = "画面与性能",
        subtitle = "已按这台设备实测分档：${tier.label()}。只影响动画，不影响音质。",
        onBack = onBack,
        interactable = interactive,
        footer = { NextButton(onButtonRect, "继续", onNext, interactive) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing12)) {
            LanyinMotionTier.entries.forEach { option ->
                val active = option == tier
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (active) ACCENT.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.04f))
                        .border(
                            1.dp,
                            if (active) ACCENT else Color.White.copy(alpha = 0.10f),
                            RoundedCornerShape(20.dp),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(option.label(), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Color.White)
                            if (active) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "当前",
                                    fontSize = 11.sp,
                                    color = ACCENT,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(ACCENT.copy(alpha = 0.12f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(option.description(), fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.55f))
                    }
                }
            }
            Text(
                "档位随时可以在「设置 → 外观」里再次修改。",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.45f),
            )
        }
    }
}

private fun LanyinMotionTier.label(): String = when (this) {
    LanyinMotionTier.High -> "流畅"
    LanyinMotionTier.Mid -> "均衡"
    LanyinMotionTier.Low -> "省电"
}

private fun LanyinMotionTier.description(): String = when (this) {
    LanyinMotionTier.High -> "460ms 一镜到底 · 流光背景 · 玻璃折射"
    LanyinMotionTier.Mid -> "360ms 一镜到底 · 流光放慢 · 关闭折射"
    LanyinMotionTier.Low -> "270ms 位移+缩放 · 静态背景"
}

// ─────────────────────────────────────────────────────────────────────────────
// 页 5：开始使用
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ReadyPage(
    chosen: LanyinSourceOption,
    tier: LanyinMotionTier,
    loggedIn: List<MusicSource>,
    onBack: () -> Unit,
    onFinish: () -> Unit,
    interactive: Boolean,
) {
    PageScaffold(
        tier = tier,
        title = "准备好了",
        subtitle = "Lunora不会上传你的任何播放记录。",
        onBack = onBack,
        interactable = interactive,
        footer = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(if (interactive) ACCENT else Color(0xFF1C242D))
                    .clickable(enabled = interactive, onClick = onFinish),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "进入Lunora",
                    color = if (interactive) ON_ACCENT else Color(0xFF6B7885),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SummaryRow("主音源", chosen.title)
            SummaryRow(
                "已登录",
                loggedIn.joinToString("、") { it.displayName }.ifBlank { "未登录（可稍后在设置里登录）" },
            )
            SummaryRow("动画档位", tier.label())
            SummaryRow("数据", "全部保存在本机")
            Spacer(Modifier.height(6.dp))
            Text(
                "继续即表示你已阅读并同意开源许可证与免责声明。Lunora是非官方开源项目，与任何音乐平台无隶属关系。",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.55f),
            )
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f))
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 公共组件
// ─────────────────────────────────────────────────────────────────────────────

private val Spacing12 = 12.dp

@Composable
private fun PageScaffold(
    tier: LanyinMotionTier,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    interactable: Boolean,
    footer: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // 与欢迎页同一套流光，只压低强度：整段向导是"同一个场景在推进"。
        LanyinFlowBackdrop(tier = tier, intensity = 0.22f, modifier = Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Transparent, BASE_COLOR.copy(alpha = 0.86f), BASE_COLOR))),
        )
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(8.dp))
            Text(
                "返回",
                fontSize = 13.sp,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = interactable, onClick = onBack)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Spacer(Modifier.height(18.dp))
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text(subtitle, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
            Spacer(Modifier.height(20.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                content()
                Spacer(Modifier.height(20.dp))
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { footer() }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/**
 * 「下一步」按钮：普通 clickable，只上报自己相对窗口的 rect。
 * **它不是共享元素**——承载面把它的 rect 当作放大起点，所以不存在共享元素的 pointer 转发问题。
 */
@Composable
private fun NextButton(
    onButtonRect: (Rect) -> Unit,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    Row(
        Modifier
            .onGloballyPositioned { onButtonRect(it.boundsInWindow()) }
            .height(56.dp)
            .clip(CircleShape)
            .background(if (enabled) ACCENT else Color(0xFF1C242D))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            color = if (enabled) ON_ACCENT else Color(0xFF6B7885),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(8.dp))
        Text("↓", color = if (enabled) ON_ACCENT else Color(0xFF6B7885), fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Pill(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        color = Color.White.copy(alpha = 0.7f),
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

private fun Float.toDp(): Dp = Dp(this)

private fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private val BASE_COLOR = Color(0xFF05070B)
private val ACCENT = Color(0xFF5BE3C6)
private val ON_ACCENT = Color(0xFF04211B)

internal fun isNotificationGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    return androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED &&
        androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
}

/** 本地音乐读取权限：Android 13 起是细分媒体权限，之前是外部存储读权限。 */
internal fun isAudioAccessGranted(context: Context): Boolean {
    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return androidx.core.content.ContextCompat.checkSelfPermission(context, permission) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
}

