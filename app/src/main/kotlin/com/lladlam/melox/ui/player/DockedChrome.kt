package com.lladlam.melox.ui.player

import com.lladlam.melox.ui.meloXMorphOrigin
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.meloXHaptic
import com.lladlam.melox.core.account.NeteaseAccountProfile
import com.lladlam.melox.ui.settings.dockButtonSlots
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.ui.account.QQAccountHomeScreen
import androidx.compose.material3.MaterialTheme
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.glass.MeloXSymbolVariant
import com.lladlam.melox.ui.glass.HyperOsGlassLayer
import com.lladlam.melox.ui.layout.navigationMargin
import com.lladlam.melox.ui.layout.stableNavigationBarsPadding
import com.lladlam.melox.ui.glass.bottomBarTone
import com.lladlam.melox.ui.glass.LocalBottomBarLuminanceLayer
import com.lladlam.melox.ui.glass.glassProfile
import com.lladlam.melox.ui.glass.liquidEnabled
import com.lladlam.melox.ui.glass.navigationGlass
import com.lladlam.melox.ui.glass.navigationSlotDrag
import com.lladlam.melox.ui.glass.staticTabTint
import com.lladlam.melox.ui.glass.liquidPress
import com.lladlam.melox.ui.glass.meloXLiquidBottomBar
import com.lladlam.melox.ui.glass.meloXGlassSurface
import com.lladlam.melox.ui.settings.availableDockTabs
import com.lladlam.melox.ui.settings.defaultDockTabs
import com.lladlam.melox.ui.settings.BottomTabStyle
import com.lladlam.melox.ui.LocalHeartTab
import com.lladlam.melox.ui.tabLabel
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown

internal enum class DockPanel {
    Closed, Player, Queue, ExpandedQueue, Mine;

    val isQueue get() = this == Queue || this == ExpandedQueue
    val isSheet get() = isQueue || this == Mine

    // Remember the invoking card, not the song. Selecting another track should
    // preserve the return destination, but changing tabs must discard it.
    fun openQueue() = when (this) {
        Closed -> Queue
        Player -> ExpandedQueue
        else -> this
    }

    fun dismiss() = if (this == ExpandedQueue) Player else Closed
}

internal fun AppTab.dockSymbol() = when (this) {
    AppTab.Home -> MeloXSymbol.Home
    AppTab.Swipe -> MeloXSymbol.RadioWaves
    AppTab.Library -> MeloXSymbol.Library
    AppTab.History -> MeloXSymbol.Clock
    AppTab.Settings -> MeloXSymbol.Settings
    AppTab.Search -> MeloXSymbol.Search
    AppTab.Cloud -> MeloXSymbol.Cloud
    AppTab.Downloads -> MeloXSymbol.Download
    AppTab.Podcasts -> MeloXSymbol.Microphone
    AppTab.Explore -> MeloXSymbol.Explore
}

internal fun dockDestinations(tabs: List<AppTab>, pinned: List<String> = defaultDockTabs, hidden: Set<String> = emptySet()) =
    (listOf(AppTab.Library, AppTab.History, AppTab.Search, AppTab.Explore) + tabs)
        .distinct().filter { (it == AppTab.Search || it in tabs) && it.name !in pinned && it.name !in hidden }

internal fun needsDockSettingsButton(pinned: List<String>, more: List<AppTab>) =
    AppTab.Settings.name !in pinned && AppTab.Settings !in more

private val dockShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
private val flatDockShape = RoundedCornerShape(0.dp)

// Native glass draws on top of the Compose background, so the readability tint
// belongs above both renderers. Keep it local to the dock and respect the dial.
internal fun dockTintAlpha(opacity: Float, dark: Boolean): Float =
    (if (dark) .32f else .38f) + .44f * opacity.coerceIn(0f, 1f)

@Composable
private fun DockGlass(
    modifier: Modifier, shape: RoundedCornerShape, base: Color, dark: Boolean, lensRadius: Dp, sample: Boolean = false,
) {
    val profile = glassProfile()
    val edge = if (dark) Color.White else Color(0xff232631)
    val frosted = MeloXSettingsRuntime.frostedGlassEnabled
    val liquid = liquidEnabled(profile)
    val reflection = if (liquid) profile.reflection(0f) else 1f
    val outline = remember(dark, shape == flatDockShape, profile.light, profile.edge, reflection) {
        val top = if (shape == flatDockShape) .26f else (.27f + (.16f + .34f * profile.light + .18f * profile.edge) * reflection).coerceAtMost(1f)
        Brush.linearGradient(listOf(
            Color.White.copy(alpha = top),
            edge.copy(alpha = if (dark) .19f else .16f),
            Color.White.copy(alpha = top * .74f),
            edge.copy(alpha = .12f),
        ))
    }
    val contrast = if (sample) (if (dark) 1f - bottomBarTone() else bottomBarTone()) else 0f
    val tint = base.copy(alpha = when {
        frosted -> .76f
        profile.soft -> ((if (dark) .25f else .30f) + .43f * profile.opacity + .13f * contrast).coerceIn(.26f, .85f)
        liquid -> (dockTintAlpha(profile.opacity, dark) * (1f - .12f * reflection) + .20f * contrast).coerceIn(if (dark) .28f else .38f, .89f)
        else -> dockTintAlpha(profile.opacity, dark)
    })
    val wash = remember(tint, dark, profile.light, profile.soft) {
        Brush.verticalGradient(
            0f to lerp(tint, Color.White.copy(alpha = tint.alpha), (if (dark) .32f else .48f) * profile.light),
            .16f to tint,
            .7f to tint,
            1f to lerp(tint, Color.Black.copy(alpha = tint.alpha), if (dark) .11f else if (profile.soft) .13f else .065f),
        )
    }
    val legacyTablet = android.os.Build.VERSION.SDK_INT < 31 &&
        com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.singlePageTablet == true
    Box(modifier.clip(shape).border(.8.dp, outline, shape)
        .then(if (legacyTablet) Modifier.background(base.copy(alpha = .84f), shape) else Modifier)
        .meloXLiquidBottomBar(shape, tint = Color.Transparent, surfaceColor = Color.Transparent,
            luminanceLayer = if (sample) LocalBottomBarLuminanceLayer.current else null,
            lensRadius = lensRadius, refractionHeight = 11.dp, blurRadius = 4.5.dp,
            minimumBlur = if (liquid) 0.dp else 1.5.dp, softBlurScale = .82f, systemCarrier = true)) {
        HyperOsGlassLayer(capsule = false)
        Box(Modifier.matchParentSize().background(wash))
        if (profile.soft && !frosted) {
            val rim = remember(dark, profile) {
                Brush.linearGradient(listOf(
                    Color.White.copy(.33f + .48f * profile.light),
                    edge.copy(.13f + .15f * profile.edge),
                    Color.White.copy(.22f),
                    edge.copy(.19f + .23f * profile.edge)
                ))
            }
            Box(Modifier.matchParentSize().border(1.dp, rim, shape))
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun DockedChrome(
    state: MeloXPlaybackUiState, selected: AppTab, tabs: List<AppTab>, onSelect: (AppTab) -> Unit,
    dark: Boolean, hasMedia: Boolean, fullPlayer: Boolean, openPlayer: () -> Unit,
    transition: Transition<Boolean>, shared: SharedTransitionScope,
    playerProgress: State<Float>,
    hitRect: MutableState<Rect?>, modifier: Modifier, netease: NeteaseAccountProfile? = null,
    playerOnly: Boolean = false,
) {
    // The shared exit must keep its original bounds until the reverse trip completes.
    val tabHaptic = meloXHaptic()
    var panel by remember(selected, playerOnly, MeloXSettingsRuntime.bottomTabStyle,
        MeloXSettingsRuntime.activeDockTabs, MeloXSettingsRuntime.activeDockCount,
        MeloXSettingsRuntime.dockMineVisible, MeloXSettingsRuntime.dockMoreVisible) { mutableStateOf(DockPanel.Closed) }
    if (!hasMedia && panel != DockPanel.Mine && panel != DockPanel.Closed) {
        SideEffect { panel = DockPanel.Closed }
    }
    val accountSource = com.lladlam.melox.ui.discovery.LocalWelcomeAvatar.current?.source
    val app = LocalContext.current.applicationContext
    val showMine = MeloXSettingsRuntime.dockMineVisible
    val showMore = MeloXSettingsRuntime.dockMoreVisible
    var viewingAccount by remember(selected, accountSource, showMine, playerOnly) { mutableStateOf(false) }
    val order = MeloXSettingsRuntime.activeDockTabs
    val count = MeloXSettingsRuntime.activeDockCount
    val cloud = MeloXSettingsRuntime.bottomTabStyle == BottomTabStyle.Cloud
    val heart = LocalHeartTab.current
    val pinned = remember(order, tabs, count, showMine, showMore) {
        dockButtonSlots(availableDockTabs(order, tabs.map { it.name }.toSet(), count, showMine), showMine, showMore)
    }
    val hidden = MeloXSettingsRuntime.dockMoreHidden
    val more = if (MeloXSettingsRuntime.dockMoreVisible) remember(tabs, pinned, hidden) {
        dockDestinations(tabs, pinned, hidden)
    } else emptyList()
    val background = if (dark) Color(0xff141416) else Color(0xfffbfbfc)
    val ink = if (dark) Color.White else Color(0xff19191c)
    val songOrigin = LocalMeloXPlayerOrigin.current?.isSongOriginActive == true
    val current = panel
    val opened = current != DockPanel.Closed
    val card = current == DockPanel.Player
    val reset = { panel = DockPanel.Closed }
    val select: (AppTab) -> Unit = { tab ->
        // A different root tab already gets one pulse in selectRootTab.
        if (panel == DockPanel.Mine && selected == tab) tabHaptic(HapticFeedbackType.LongPress)
        reset()
        viewingAccount = false
        onSelect(tab)
    }
    val dismiss = { if (panel == current) panel = current.dismiss() }
    BackHandler(enabled = viewingAccount && !fullPlayer && !opened) { viewingAccount = false }
    BackHandler(enabled = opened && !fullPlayer, onBack = dismiss)
    if (!hasMedia || panel.isSheet) SideEffect { hitRect.value = null }
    DisposableEffect(hitRect) { onDispose { hitRect.value = null } }
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        val dockWidth = maxWidth
        val short = maxHeight < 500.dp
        val motionOff = MeloXSettingsRuntime.reduceMotion
        val backdrop = Modifier.graphicsLayer {
            alpha = 1f - dockReveal(playerProgress.value, .02f, .34f)
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = viewingAccount, modifier = Modifier.matchParentSize(),
            enter = if (motionOff) EnterTransition.None else fadeIn(tween(145)),
            exit = if (motionOff) ExitTransition.None else fadeOut(tween(115))
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .pointerInput(Unit) { detectTapGestures { } }) {
                CompositionLocalProvider(com.lladlam.melox.ui.glass.LocalMeloXBackdrop provides null) {
                    val qq = if (accountSource == MusicSource.QQMusic) remember(app) {
                        QQMusicSessionStore.read(app).takeIf { it.isLoggedIn }?.uin
                    } else null
                    when {
                        qq != null -> QQAccountHomeScreen(qq, embedded = true) { viewingAccount = false }
                        netease != null && (accountSource == MusicSource.Netease || accountSource == null) ->
                            com.lladlam.melox.ui.account.AccountHomeScreen(netease.userId, { viewingAccount = false }, embedded = true)
                        else -> Column(Modifier.fillMaxSize().statusBarsPadding().padding(20.dp)) {
                            Text("个人中心", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = ink)
                            Spacer(Modifier.height(20.dp))
                            DockMineContent(ink, netease)
                        }
                    }
                }
            }
        }
        if (opened) Box(Modifier.matchParentSize()
            .background(Color.Black.copy(alpha = if (card) .08f else .28f))
            .semantics { contentDescription = "收起底部面板" }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClickLabel = "收起", onClick = dismiss))
        // Some legacy tablet shells draw a gesture handle above the three-button navbar.
        val handleSpace = if (!short && android.os.Build.VERSION.SDK_INT <= 28 &&
            com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.singlePageTablet == true) 26.dp else 0.dp
        val tabsHeight = if (playerOnly) 0.dp else if (short) 50.dp else 60.dp
        val panelHeight = minOf(maxHeight * .64f, 470.dp)
        // Keep the expanded geometry while its queue is open. Only the card reads
        // the per-frame progress. The parent switches glass at the flat endpoint.
        val expansion = key(selected, hasMedia) {
            animateFloatAsState(if (card || current == DockPanel.ExpandedQueue) 1f else 0f,
                tween(if (MeloXSettingsRuntime.reduceMotion) 0 else 310, easing = FastOutSlowInEasing),
                label = "dock expansion")
        }
        val separate = if (hasMedia && !current.isSheet) dockReveal(expansion.value, 0f, .18f) else 1f
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            // One sample, one outer contour, including the system gesture inset.
            // Do not clip this Box: artwork still flies to the full-screen player.
            if (separate < 1f) DockGlass(Modifier.matchParentSize().then(backdrop)
                .graphicsLayer { alpha = 1f - separate }, dockShape, background, dark, 14.dp, sample = separate < .5f)
            Column(Modifier.fillMaxWidth().then(if (playerOnly) Modifier.stableNavigationBarsPadding(horizontal = false)
                .padding(bottom = handleSpace) else Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
                if (hasMedia && !panel.isSheet) {
                    Box(Modifier.fillMaxWidth().heightIn(min = if (short) 46.dp else 54.dp)) {
                        transition.AnimatedVisibility(
                            visible = { !it || songOrigin },
                            enter = EnterTransition.None, exit = ExitTransition.None,
                        ) {
                            DockPlayer(state, card, expansion, short, dark, ink, background, shared, this, backdrop, playerProgress,
                                hitRect, openPlayer, { panel = DockPanel.Player }, reset, { panel = panel.openQueue() })
                        }
                    }
                }
                if (!playerOnly) Box(Modifier.fillMaxWidth().then(backdrop)) {
                    if (separate < 1f) Box(Modifier.fillMaxWidth().height(.6.dp)
                        .background(ink.copy(alpha = (if (dark) .16f else .12f) * (1f - separate))))
                    if (separate > 0f) {
                        DockGlass(Modifier.matchParentSize().graphicsLayer { alpha = separate },
                            if (current.isSheet || hasMedia) flatDockShape else dockShape,
                            background, dark, 14.dp, sample = separate >= .5f)
                    }
                    val bar = Modifier.fillMaxWidth()
                        .stableNavigationBarsPadding(horizontal = false)
                        .padding(bottom = handleSpace)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .height(tabsHeight).padding(horizontal = navigationMargin(8.dp))
                        .graphicsLayer {
                            if (!motionOff) translationY = 12.dp.toPx() * playerProgress.value
                        }
                    val active = pinned.indexOf(when {
                        panel == DockPanel.Mine -> "More"
                        viewingAccount -> "Mine"
                        selected.name in pinned -> selected.name
                        else -> "More"
                    })
                    val pick: (Int) -> Unit = pick@{ index ->
                        when (val name = pinned.getOrNull(index) ?: return@pick) {
                            "More" -> {
                                tabHaptic(HapticFeedbackType.LongPress)
                                panel = if (panel == DockPanel.Mine) DockPanel.Closed else DockPanel.Mine
                            }
                            "Mine" -> {
                                tabHaptic(HapticFeedbackType.LongPress)
                                reset()
                                viewingAccount = true
                            }
                            else -> select(AppTab.valueOf(name))
                        }
                    }
                    fun tabAt(i: Int) = pinned[i].takeUnless { it == "Mine" || it == "More" }?.let(AppTab::valueOf)
                    fun symbolAt(i: Int) = when {
                        pinned[i] == "More" -> MeloXSymbol.Ellipsis
                        heart && tabAt(i) == AppTab.Swipe -> MeloXSymbol.HeartPulse
                        else -> tabAt(i)?.dockSymbol() ?: MeloXSymbol.Person
                    }
                    @Composable fun label(i: Int) = tabAt(i)?.tabLabel() ?: if (pinned[i] == "Mine") "我的" else "更多"
                    @Composable fun origin(i: Int, base: Modifier) =
                        if (heart && tabAt(i) == AppTab.Swipe) base.meloXMorphOrigin("service_bottom_Swipe", 18.dp)
                        else base
                    if (liquidEnabled() && active >= 0) {
                        // GlassTabs remembers the measured slots and the previous drag.
                        // Never carry the old coordinate system across a window resize.
                        key(pinned, cloud, dockWidth, short, LocalDensity.current.density) {
                            val accent = if (!cloud) MaterialTheme.colorScheme.primary else if (ink == Color.White) Color(0xffff828c) else Color(0xffb6082a)
                            val glass = navigationGlass(ink, accent)
                            val style = remember(glass, cloud) {
                                com.qyin.liquidglass.GlassStyle(glass).apply {
                                    // Preserve the user's optics and motion settings. The QQ
                                    // selection must still contrast with a bright glass surface.
                                    if (!cloud) shine = maxOf(shine, .72f)
                                }
                            }
                            @Composable fun tabInk(i: Int) = if (style.staticTabTint()) dockInk(ink, cloud, i == active)
                                else ink.copy(alpha = .84f)
                            com.qyin.liquidglass.compose.GlassTabsWithIcons(
                                pinned.size, active, pick, bar,
                                style = style, onReselect = pick,
                                slotModifier = { origin(it, Modifier) },
                                caption = { i -> DockCaption(label(i), i == active, tabInk(i)) },
                            ) { i -> DockGlyph(symbolAt(i), i == active, tabInk(i)) }
                        }
                    } else Row(bar.navigationSlotDrag(pinned.size, select = pick)) {
                        pinned.forEachIndexed { i, name ->
                            key(name) {
                                DockTab(label(i), symbolAt(i), i == active, ink,
                                    origin(i, Modifier.weight(1f)), cloud) { pick(i) }
                            }
                        }
                    }
                }
            }
        }
        // Overlay the returning card instead of measuring the outgoing sheet
        // into the glass. This keeps the dock fixed even on short screens.
        androidx.compose.animation.AnimatedVisibility(
            visible = current.isSheet,
            modifier = Modifier.stableNavigationBarsPadding(horizontal = false)
                .padding(bottom = tabsHeight + handleSpace),
            enter = if (motionOff) EnterTransition.None else
                fadeIn(tween(160)) + expandVertically(tween(220), expandFrom = Alignment.Bottom),
            exit = if (motionOff) ExitTransition.None else
                fadeOut(tween(130)) + shrinkVertically(tween(160), shrinkTowards = Alignment.Bottom),
        ) {
            var lastSheet by remember { mutableStateOf(panel) }
            val showing = if (panel.isSheet) panel else lastSheet
            SideEffect { lastSheet = showing }
            val queue = showing.isQueue
            val tint = ink
            Box(Modifier.fillMaxWidth().heightIn(max = panelHeight).clip(dockShape)) {
                DockGlass(Modifier.matchParentSize(), dockShape, background, dark, 16.dp)
                Column(Modifier.fillMaxWidth()
                .pointerInput(Unit) { detectTapGestures { } }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (queue) "播放队列" else "更多", modifier = Modifier.weight(1f), color = tint,
                        fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    if (!queue && needsDockSettingsButton(pinned, more)) {
                        DockAction(MeloXSymbol.Settings, stringResource(AppTab.Settings.titleRes), tint) {
                            select(AppTab.Settings)
                        }
                    }
                    DockAction(MeloXSymbol.Xmark, "关闭", tint) {
                        // AnimatedVisibility keeps this button alive during exit.
                        if (panel == showing) dismiss()
                    }
                }
                if (queue) {
                    CompositionLocalProvider(LocalQueueInk provides tint) {
                    MeloXQueuePanel(state, Modifier.fillMaxWidth().weight(1f), showSongHeader = false,
                        interactive = panel == showing, compact = true, fadeTop = 6.dp, fadeBottom = 8.dp)
                    }
                } else {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
                        if (more.isEmpty()) Text("暂无其他页面", color = ink.copy(alpha = .7f), modifier = Modifier.padding(12.dp))
                        more.chunked(3).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { tab ->
                                    DockTab(tab.tabLabel(), if (heart && tab == AppTab.Swipe) MeloXSymbol.HeartPulse else tab.dockSymbol(),
                                        selected == tab && !viewingAccount, ink, Modifier.weight(1f).height(64.dp)) { select(tab) }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun dockInk(ink: Color, cloud: Boolean, active: Boolean): Color {
    val target = if (cloud && active) {
        if (ink == Color.White) Color(0xffff828c) else Color(0xffb6082a)
    } else ink.copy(alpha = if (active) 1f else .78f)
    val duration = if (MeloXSettingsRuntime.reduceMotion) 0 else 190
    val color by animateColorAsState(target, tween(duration), label = "dock tab")
    return color
}

@Composable
private fun DockGlyph(symbol: MeloXSymbol, active: Boolean, color: Color) {
    val duration = if (MeloXSettingsRuntime.reduceMotion) 0 else 190
    val activation = animateFloatAsState(if (active) 1f else 0f, tween(duration), label = "dock selection")
    val density = LocalDensity.current
    Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).graphicsLayer {
            scaleX = .94f + .06f * activation.value
            scaleY = scaleX
        }, contentAlignment = Alignment.Center) {
            Crossfade(active, animationSpec = tween(duration), label = "dock glyph") { filled ->
                MeloXSymbolIcon(symbol, Modifier.fillMaxSize(), color, iconSize = with(density) { 20.dp.toSp() },
                    variant = if (filled) MeloXSymbolVariant.Fill else MeloXSymbolVariant.Regular)
            }
        }
    }
}

@Composable
private fun DockCaption(label: String, active: Boolean, color: Color) {
    val duration = if (MeloXSettingsRuntime.reduceMotion) 0 else 190
    val activation = animateFloatAsState(if (active) 1f else 0f, tween(duration), label = "dock selection")
    val density = LocalDensity.current
    val labelSize = with(density) { minOf(11.sp.toDp(), if (label.length > 3) 11.dp else 13.dp).toSp() }
    Box(Modifier.height(18.dp).graphicsLayer {
        scaleX = .97f + .03f * activation.value
        scaleY = scaleX
    }, contentAlignment = Alignment.Center) {
        val minimum = with(density) { 9.dp.toSp() }
        val sizing = remember(minimum, labelSize) {
            if (labelSize > minimum) androidx.compose.foundation.text.TextAutoSize.StepBased(minimum, labelSize, .5.sp) else null
        }
        Text(label, fontSize = labelSize, autoSize = sizing, lineHeight = with(density) { 16.dp.toSp() },
            color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun DockTab(label: String, symbol: MeloXSymbol, active: Boolean, ink: Color, modifier: Modifier,
                     cloud: Boolean = false, action: (() -> Unit)?) {
    val color = dockInk(ink, cloud, active)
    val click = if (action == null) Modifier else Modifier.semantics { selected = active }
        .clickable(role = Role.Tab, onClick = action)
    Column(modifier.fillMaxHeight().clip(RoundedCornerShape(12.dp)).then(click), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        DockGlyph(symbol, active, color)
        DockCaption(label, active, color)
    }
}

@Composable
private fun DockAction(
    symbol: MeloXSymbol, label: String, color: Color, filled: Boolean = false,
    ring: Float = 0f, modifier: Modifier = Modifier.size(DockActionSize), onClick: () -> Unit,
) {
    Box(modifier.liquidPress(ink = color).clip(CircleShape)
        .then(if (ring > 0f) Modifier.border(1.2.dp, color.copy(alpha = ring), CircleShape) else Modifier)
        .semantics { contentDescription = label }
        .clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        if (symbol == MeloXSymbol.Queue) {
            DockQueueIcon(color)
        } else if (symbol == MeloXSymbol.Previous || symbol == MeloXSymbol.Next) {
            Canvas(Modifier.size(24.dp).graphicsLayer { scaleX = if (symbol == MeloXSymbol.Previous) -1f else 1f }) {
                val w = size.width
                drawPath(androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * .19f, w * .24f)
                    quadraticTo(w * .19f, w * .17f, w * .26f, w * .21f)
                    lineTo(w * .68f, w * .46f)
                    quadraticTo(w * .75f, w * .5f, w * .68f, w * .54f)
                    lineTo(w * .26f, w * .79f)
                    quadraticTo(w * .19f, w * .83f, w * .19f, w * .76f)
                    close()
                }, color)
                drawLine(color, Offset(w * .8f, w * .19f), Offset(w * .8f, w * .81f),
                    1.8.dp.toPx(), StrokeCap.Round)
            }
        } else {
            MeloXSymbolIcon(symbol, Modifier.size(24.dp), color,
                variant = if (filled) MeloXSymbolVariant.Fill else MeloXSymbolVariant.Regular,
                iconSize = (21f - 3f * ring).sp)
        }
    }
}

// Two equal strokes above a short baseline and a small play mark.
@Composable
private fun DockQueueIcon(ink: Color) {
    Canvas(Modifier.size(24.dp)) {
        val unit = size.minDimension / 24f
        fun line(y: Float, end: Float) {
            drawLine(ink, Offset(3f * unit, y * unit), Offset(end * unit, y * unit),
                strokeWidth = 1.45f * unit, cap = StrokeCap.Round)
        }
        line(5f, 21f)
        line(12f, 21f)
        line(19f, 14f)
        drawPath(androidx.compose.ui.graphics.Path().apply {
            moveTo(17f * unit, 16.7f * unit)
            quadraticTo(17f * unit, 15.8f * unit, 17.8f * unit, 16.25f * unit)
            lineTo(21.85f * unit, 18.5f * unit)
            quadraticTo(22.65f * unit, 19f * unit, 21.85f * unit, 19.5f * unit)
            lineTo(17.8f * unit, 21.75f * unit)
            quadraticTo(17f * unit, 22.2f * unit, 17f * unit, 21.3f * unit)
            close()
        }, ink)
    }
}

private val DockActionSize = 44.dp
private val DockSeekHeight = 46.dp

internal data class DockPlayerLayout(val height: Dp, val headerHeight: Dp, val cover: Dp)

// The artwork and title share a center line. Reserve space below them for the
// controls as they appear, so even an interrupted expansion has a positive inset.
internal fun dockPlayerLayout(short: Boolean, progress: Float): DockPlayerLayout {
    val fraction = progress.coerceIn(0f, 1f)
    val compactHeight = if (short) 46.dp else 54.dp
    val expandedHeight = if (short) 176.dp else 212.dp
    val controls = DockSeekHeight + DockActionSize + (if (short) 7.dp else 14.dp)
    val height = compactHeight + (expandedHeight - compactHeight) * fraction
    val headerHeight = height - controls * fraction
    val inset = if (short) 5.dp + 3.dp * fraction else 6.dp + 6.dp * fraction
    return DockPlayerLayout(height, headerHeight, headerHeight - inset * 2)
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)
@Composable
private fun DockPlayer(
    state: MeloXPlaybackUiState, expanded: Boolean, expansion: State<Float>, short: Boolean, dark: Boolean,
    ink: Color, background: Color,
    shared: SharedTransitionScope, visibility: AnimatedVisibilityScope, backdrop: Modifier,
    playerProgress: State<Float>,
    hitRect: MutableState<Rect?>, openPlayer: () -> Unit, expand: () -> Unit, collapse: () -> Unit, queue: () -> Unit,
) {
    val progress = expansion.value
    val layout = dockPlayerLayout(short, progress)
    val cover = layout.cover
    val inset = 18.dp * progress
    val shellTransform = remember {
        meloXPlayerSharedBoundsTransform(sinkPeakPx = 0f, publishShellGeom = true, sinkEnabled = { false })
    }
    val fromSong = LocalMeloXPlayerOrigin.current?.activeOriginId != null
    val shellModifier = if (fromSong) Modifier else with(shared) {
        Modifier.sharedBounds(rememberSharedContentState(sharedPlayerShellKey()), visibility,
            enter = EnterTransition.None, exit = fadeOut(tween(meloXPlayerTweenDurationMillis() / 2)),
            boundsTransform = shellTransform,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds, zIndexInOverlay = -1f)
    }
    val artModifier = if (fromSong) Modifier else with(shared) {
        Modifier.sharedElement(rememberSharedContentState(sharedPlayerArtworkKey(state.mediaId)), visibility,
            boundsTransform = dockArtworkTransform, renderInOverlayDuringTransition = true, zIndexInOverlay = 100f)
    }
    val motion = remember(shared, visibility, fromSong, expanded, playerProgress) {
        if (fromSong) null else DockMotion(shared, visibility, expanded, full = false, progress = playerProgress)
    }
    val app = LocalContext.current.applicationContext
    val url = state.artworkUrl
    val palette by produceState(ArtworkDynamicPaletteProvider.peek(url), url, expanded) {
        value = ArtworkDynamicPaletteProvider.peek(url)
        if (expanded && value == null && !url.isNullOrBlank()) {
            try {
                value = ArtworkDynamicPaletteProvider.paletteFor(app, url)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) { /* retain neutral card */ }
        }
    }
    val tint by animateColorAsState(palette?.cells?.maxByOrNull {
        maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue)
    } ?: if (dark) Color(0xff722238) else Color(0xffedbcc9), tween(320), label = "album tint")
    val surface = lerp(background, if (dark) Color(0xff1d1d20) else Color(0xfff2f2f6), progress)
    val shape = RoundedCornerShape(18.dp - 6.dp * progress, 18.dp - 6.dp * progress,
        10.dp * progress, 10.dp * progress)
    val favorite = rememberTrackFavorite(state)
    val play = if (state.isPlaying) MeloXSymbol.Pause else MeloXSymbol.Play
    val playLabel = if (state.isPlaying) "暂停" else "播放"
    val liked = favorite.liked == true
    val heart = if (liked) Color(0xffff4563) else ink
    val heartLabel = if (liked) "取消收藏" else "收藏"
    val tabletDock = com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.tabletRail == true
    val duration = state.durationMs
    Box(Modifier.fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .padding(horizontal = inset)
        .height(layout.height)
        .onGloballyPositioned { hitRect.value = it.boundsInWindow() }) {
        // Keep the native material at the source. It must never resize to the entire screen.
        if (progress > 0f) Box(Modifier.matchParentSize().then(backdrop)
            .graphicsLayer { alpha = dockReveal(progress, 0f, .18f) }) {
            DockGlass(Modifier.matchParentSize(), shape, surface, dark, 12.dp)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                tint.copy(alpha = (if (dark) .44f else .26f) * progress),
                surface.copy(alpha = .09f * progress), surface.copy(alpha = .13f * progress))), shape))
        }
        // Keep the shared shell at full size, independent of its hit targets.
        Box(Modifier.matchParentSize().then(shellModifier))
        Box(Modifier.matchParentSize()
            .padding(end = if (expanded) 64.dp else 0.dp)
            .semantics { contentDescription = state.title + "，" + state.artist }
            .combinedClickable(
                onClick = openPlayer,
                onClickLabel = "打开播放器",
                onLongClickLabel = if (expanded) "收起播放卡片" else "展开播放卡片",
                onLongClick = if (expanded) collapse else expand,
            ))
        Row(Modifier.fillMaxWidth().height(layout.headerHeight).padding(start = 18.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            RecordArtwork(
                url, Modifier.size(cover).then(artModifier).clip(RoundedCornerShape(5.dp + 2.dp * progress)),
                playing = state.isPlaying,
                placeholder = remember(state.title) { com.lladlam.melox.ui.artwork.MoonlitCover(state.title) },
            )
            Spacer(Modifier.width(12.dp + 4.dp * progress))
            val reveal = dockReveal(progress, .22f, .58f)
            Column(Modifier.weight(1f).padding(end = if (tabletDock) 308.dp - 264.dp * reveal else 111.dp - 67.dp * reveal)) {
                // Separate the two baselines. A single shared box would paint
                // the compact inline caption across both full-size lines.
                val atRest by remember(playerProgress) { derivedStateOf { playerProgress.value < .005f } }
                val inline = atRest && reveal < .5f && state.artist.isNotBlank()
                val title = androidx.compose.ui.text.buildAnnotatedString {
                    append(state.title)
                    if (inline) {
                        val start = length
                        append(" - ")
                        append(state.artist)
                        addStyle(androidx.compose.ui.text.SpanStyle(color = ink.copy(alpha =
                            1f - dockReveal(reveal, 0f, .5f))), start, length)
                    }
                }
                Text(title, fontSize = (14 + 2 * reveal).sp, lineHeight = (17 + 2.4f * reveal).sp,
                    fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().dockPart(DockPart.Header, motion)
                        .then(if (inline) Modifier.basicMarquee(iterations = 2) else Modifier))
                Text(state.artist, color = ink.copy(alpha = .84f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = 13.sp, lineHeight = 16.sp,
                    modifier = Modifier.fillMaxWidth().layout { measurable, constraints ->
                        val child = measurable.measure(constraints)
                        layout(child.width, (child.height * reveal).toInt()) { child.placeRelative(0, 0) }
                    }.dockPart(DockPart.Artist, motion).graphicsLayer { alpha = reveal })
                if (state.album.isNotBlank() && !short && reveal > 0f) Text(state.album,
                    color = ink.copy(alpha = .54f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = 12.sp, lineHeight = 20.sp,
                    modifier = Modifier.height(with(LocalDensity.current) { 20.sp.toDp() } * reveal)
                        .graphicsLayer { alpha = reveal * (1f - dockReveal(playerProgress.value, 0f, .28f)) })
            }
        }
        val arrow = dockReveal(progress, .32f, .66f)
        // Empty anchors have no hit targets. Full-only controls originate
        // beside the visible mini controls instead of sliding in from below.
        if (motion != null && arrow == 0f) {
            Spacer(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp)
                .dockPart(DockPart.More, motion).size(37.dp))
        }
        if (arrow > 0f) {
            Box(Modifier.align(Alignment.TopEnd).zIndex(2f)
                .padding(top = ((layout.headerHeight - 52.dp) / 2f).coerceAtLeast(0.dp), end = 8.dp)
                .size(52.dp)
                .semantics { contentDescription = "收起播放卡片" }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                    role = Role.Button, onClick = collapse), contentAlignment = Alignment.Center) {
                Canvas(Modifier.dockPart(DockPart.More, motion).size(DockActionSize)
                    .graphicsLayer { alpha = arrow }.padding((DockActionSize - 18.dp) / 2f)) {
                    drawLine(ink, Offset(0f, size.height * .28f), Offset(size.width / 2, size.height * .76f),
                        1.6.dp.toPx(), StrokeCap.Round)
                    drawLine(ink, Offset(size.width / 2, size.height * .76f), Offset(size.width, size.height * .28f),
                        1.6.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        val details = dockReveal(progress, .68f, 1f)
        if (motion != null && details == 0f) {
            Spacer(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp)
                .fillMaxWidth().height(8.dp).dockPart(DockPart.Progress, motion))
        }
        if (details > 0f) {
            Box(Modifier.padding(top = layout.headerHeight, start = 16.dp, end = 16.dp)
                .height(DockSeekHeight).dockPart(DockPart.Progress, motion)
                .graphicsLayer { alpha = details }) {
                key(state.mediaId) { DockSeek(state, duration, ink) }
            }
        }
        // One instance per button in both card sizes. A reversal only changes
        // coordinates, never the shared key, playback action or pressed state.
        @Composable fun button(part: DockPart, index: Int): Modifier {
            val side = if (tabletDock) 44.dp else 37.dp + 7.dp * progress
            return Modifier.layout { measurable, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val child = measurable.measure(constraints)
                val x = if (tabletDock) {
                    val origin = width.toDp() - 308.dp + 50.dp * index
                    origin + (dockActionLeft(width.toDp(), index, 1f) - origin) * dockReveal(progress, .25f, .85f)
                } else dockActionLeft(width.toDp(), index, progress)
                val y = layout.height - side - (if (short) 4.5.dp + 2.5.dp * progress else 8.5.dp + 5.5.dp * progress) +
                    (if (tabletDock) 3.5.dp * (1f - progress) else 0.dp)
                layout(width, height) { child.placeRelative(x.roundToPx(), y.roundToPx()) }
            }.dockPart(part, motion).size(side)
                .graphicsLayer { alpha = if (!tabletDock && index % 2 == 1) details else 1f }
        }
        DockAction(MeloXSymbol.Heart, heartLabel, heart, filled = liked,
            modifier = button(DockPart.Favorite, 0), onClick = favorite.toggle)
        if (tabletDock && progress == 0f) {
            Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp)) {
                val ratio = (state.positionMs.toFloat() / duration.coerceAtLeast(1L)).coerceIn(0f, 1f)
                drawRect(ink.copy(alpha = .12f))
                drawRect(heart, size = size.copy(width = size.width * ratio))
            }
        }
        if (!tabletDock && motion != null && details == 0f) {
            Spacer(button(DockPart.Previous, 1))
            Spacer(button(DockPart.Next, 3))
        }
        if (tabletDock || details > 0f) DockAction(MeloXSymbol.Previous, "上一曲", ink,
            modifier = button(DockPart.Previous, 1), onClick = state::previousFromMiniPlayer)
        DockAction(play, playLabel, ink, filled = true, ring = progress,
            modifier = button(DockPart.Play, 2), onClick = state::togglePlayPause)
        if (tabletDock || details > 0f) DockAction(MeloXSymbol.Next, "下一曲", ink,
            modifier = button(DockPart.Next, 3), onClick = state::nextFromMiniPlayer)
        DockAction(MeloXSymbol.Queue, "播放队列", ink,
            modifier = button(DockPart.Queue, 4), onClick = queue)
        if (tabletDock && progress == 0f) {
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(48.dp)
                .clip(CircleShape).semantics { contentDescription = "展开全屏播放器" }
                .clickable(role = Role.Button, onClick = openPlayer), contentAlignment = Alignment.Center) {
                MeloXSymbolIcon(MeloXSymbol.ArrowUp, Modifier.size(24.dp), ink)
            }
        }
    }
}

internal fun dockReveal(progress: Float, start: Float, end: Float): Float {
    val t = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun dockActionLeft(width: Dp, index: Int, progress: Float): Dp {
    val start = width - 12.dp - 37.dp * (3f - index / 2f)
    val end = 16.dp + (width - 32.dp - DockActionSize) * (index / 4f)
    return start + (end - start) * dockReveal(progress, .25f, .85f)
}

internal fun dockTime(position: Long): String {
    val seconds = position.coerceAtLeast(0) / 1000
    return (seconds / 60).toString().padStart(2, '0') + ":" + (seconds % 60).toString().padStart(2, '0')
}

@Composable
private fun DockSeek(state: MeloXPlaybackUiState, duration: Long, ink: Color) {
    var preview by remember(state.mediaId) { mutableStateOf<Float?>(null) }
    val track = state.mediaId
    val position = state.positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
    val fraction = preview ?: if (duration > 0) position.toFloat() / duration else 0f
    fun commit(value: Float) {
        if (duration > 0 && track == state.mediaId) state.seekTo((duration * value.coerceIn(0f, 1f)).toLong())
        preview = null
    }
    Column(Modifier.fillMaxWidth().height(DockSeekHeight).semantics {
        contentDescription = "播放进度"
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        if (duration > 0) setProgress { commit(it); true }
    }.pointerInput(track, duration) {
        if (duration <= 0) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val pad = 5.dp.toPx()
            fun fractionAt(x: Float) = ((x - pad) / (size.width - 2 * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
            preview = fractionAt(down.position.x)
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed || event.changes.size != 1) break
                    change.consume()
                    preview = fractionAt(change.position.x)
                    if (!change.pressed) {
                        commit(preview ?: 0f)
                        break
                    }
                }
            } finally {
                preview = null
            }
        }
    }) {
        Canvas(Modifier.fillMaxWidth().height(23.dp).padding(horizontal = 5.dp)) {
            val head = Offset(size.width * fraction, center.y)
            drawLine(ink.copy(alpha = .24f), Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), StrokeCap.Round)
            drawLine(ink, Offset(0f, center.y), head, 2.dp.toPx(), StrokeCap.Round)
            drawCircle(ink, if (preview == null) 4.dp.toPx() else 5.dp.toPx(), head)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(dockTime(if (preview == null) position else (duration * fraction).toLong()),
                color = ink.copy(alpha = .65f), fontSize = 11.sp, lineHeight = 15.sp)
            Text(dockTime(duration), color = ink.copy(alpha = .65f), fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}
