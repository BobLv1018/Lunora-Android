package com.lladlam.melox.ui.tv

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.settings.*
import com.lladlam.melox.ui.player.ArtworkDynamicPalette
import com.lladlam.melox.ui.theme.isMeloXDarkTheme

internal val TvSection.symbol: MeloXSymbol
    get() = when (this) {
        TvSection.Home -> MeloXSymbol.Home
        TvSection.Library -> MeloXSymbol.Library
        TvSection.Search -> MeloXSymbol.Search
        TvSection.Queue -> MeloXSymbol.List
        TvSection.Services -> MeloXSymbol.RadioWaves
        TvSection.Settings -> MeloXSymbol.Settings
    TvSection.History -> MeloXSymbol.Clock
    }

private val Folded = 66.dp
private val Expanded = 195.dp
private val PanelShape = RoundedCornerShape(27.dp)

/** The drawer resizes over a fixed content layout. A layer transform makes room
 * for the open panel without breaking text at new positions on every frame. */
@Composable
internal fun TvBrowseScaffold(
    focus: TvFocus, section: TvSection, source: String, onSection: (TvSection) -> Unit,
    palette: ArtworkDynamicPalette, modifier: Modifier = Modifier, railFocused: Boolean, content: @Composable RowScope.() -> Unit,
) {
    val dark = isMeloXDarkTheme()
    val tier = LanyinMotionGlobal.tier
    val left = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Ltr
    val duration = when {
        MeloXSettingsRuntime.reduceMotion -> 0
        tier == LanyinMotionTier.Low -> 145
        else -> 235
    }
    val expansion = animateFloatAsState(
        if (railFocused) 1f else 0f, tween(duration), label = "tv-drawer",
    )
    val optical = tier != LanyinMotionTier.Low && LocalView.current.isHardwareAccelerated &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val backdrop = if (optical) rememberLayerBackdrop() else null
    Box(modifier.fillMaxSize().focusGroup()) {
        Box(Modifier.matchParentSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
            TvBackdrop(BackgroundScene.Home, palette)
            Row(Modifier.fillMaxSize().padding(start = Folded + 49.dp, end = 34.dp,
                top = 24.dp, bottom = 24.dp).graphicsLayer {
                    // Move the content as one layer. Row widths and text wrapping stay stable.
                    val offset = minOf((Expanded - Folded).toPx(), size.width * .27f) * expansion.value
                    transformOrigin = TransformOrigin(if (left) 0f else 1f, .5f)
                    translationX = if (left) offset else -offset
                    val factor = 1f - offset / size.width.coerceAtLeast(1f)
                    scaleX = factor
                    scaleY = factor
                }.testTag("tv-content"),
                horizontalArrangement = Arrangement.spacedBy(28.dp), content = content)
        }
        // Keep the scrim out of the sampled layer so it never darkens the glass twice.
        Box(Modifier.matchParentSize().graphicsLayer { alpha = .19f * expansion.value }.background(Color.Black))
        CompositionLocalProvider(LocalMeloXBackdrop provides backdrop, LocalGlassPreview provides tvGlass()) {
            RememberTvFocus(focus, TvRegion.Rail, "rail") {
                TvDrawer(focus, section, source, expansion, dark, optical, tier, onSection,
                    Modifier.align(Alignment.CenterStart).padding(start = 24.dp, top = 22.dp, bottom = 22.dp))
            }
        }
    }
}

@Composable
private fun TvDrawer(
    focus: TvFocus, section: TvSection, source: String, expansion: State<Float>, dark: Boolean,
    optical: Boolean, tier: LanyinMotionTier, onSection: (TvSection) -> Unit, modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val profile = glassProfile()
    val width = androidx.compose.ui.unit.lerp(Folded, Expanded, expansion.value)
    val surface = if (dark) Color(0xff171825) else Color(0xfff8f9fe)
    val opacity = if (optical) .31f + .59f * profile.opacity else .58f + .39f * profile.opacity
    val wash = remember(surface, opacity, colors) {
        Brush.verticalGradient(listOf(lerp(surface, colors.primaryContainer, .25f).copy(alpha = opacity),
            surface.copy(alpha = opacity), lerp(surface, colors.secondaryContainer, .12f).copy(alpha = opacity)))
    }
    val rim = remember(dark, profile.edge) {
        val edge = (profile.edge * .25f).coerceIn(.15f, .50f)
        Brush.linearGradient(listOf(Color.White.copy(alpha = edge + .15f),
            (if (dark) Color.White else Color.Black).copy(alpha = .10f), Color.White.copy(alpha = edge)))
    }
    val lens = if (optical) Modifier.meloXLiquidBottomBar(
        PanelShape, tint = Color.Transparent, surfaceColor = Color.Transparent,
        lensRadius = if (tier == LanyinMotionTier.High) 20.dp else 13.dp,
        refractionHeight = if (tier == LanyinMotionTier.High) 10.dp else 7.dp,
        blurRadius = tvBlurRadius(), softBlurScale = .72f,
    ) else Modifier
    val caption = Modifier.graphicsLayer {
        alpha = ((expansion.value - .24f) / .76f).coerceIn(0f, 1f)
    }
    Column(modifier.width(width).testTag("tv-rail")
        .shadow(if (tier == LanyinMotionTier.Low) 0.dp else 10.dp, PanelShape, clip = false)
        .border(1.dp, rim, PanelShape).clip(PanelShape).then(lens).background(wash)
        .tvGroup(focus, TvRegion.Rail).verticalScroll(rememberScrollState())
        .padding(vertical = 12.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(54.dp).clip(RectangleShape), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(50.dp), contentAlignment = Alignment.Center) {
                com.lladlam.melox.ui.theme.MeloXBrandLogo(31.dp)
            }
            Column(caption.wrapContentWidth(Alignment.Start, unbounded = true).width(122.dp)) {
                Text("Lunora", fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(source, fontSize = 12.sp, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .height(1.dp).background(colors.onSurface.copy(alpha = .1f)))
        val hover = if (focus.region == TvRegion.Rail) focus.hoveringTab else null
        val target = TvSection.entries.firstOrNull { it.name == hover } ?: section
        Column(Modifier.fillMaxWidth().navigationRailLens(
            TvSection.entries.size, target.ordinal, 46.dp, colors.onSurface, colors.primary, 6.dp,
        ), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TvSection.entries.forEach { tab ->
                TvRailAction(tab, tab == section, focus, caption, onSection)
            }
        }
    }
}

@Composable
private fun TvRailAction(
    tab: TvSection, active: Boolean, focus: TvFocus, caption: Modifier, select: (TvSection) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val reduced = MeloXSettingsRuntime.reduceMotion
    val amount = animateFloatAsState(if (focused) 1f else 0f, tween(if (reduced) 0 else 145), label = "rail-focus")
    val liquid = liquidEnabled()
    val ink = if (focused && !liquid) colors.surface else colors.onSurface.copy(alpha = if (active || focused) 1f else .84f)
    val itemShape = RoundedCornerShape(18.dp)
    val tint = when {
        focused && !liquid -> colors.onSurface
        focused -> colors.primary.copy(alpha = .14f)
        active -> colors.primary.copy(alpha = if (liquid) .10f else .23f)
        else -> Color.Transparent
    }
    Row(Modifier.fillMaxWidth().height(46.dp)
        .then(if (active) Modifier.focusRequester(focus.activeTab) else Modifier)
        .tvCursor(tab.name)
        .onFocusChanged { focused = it.isFocused }
        .graphicsLayer { scaleY = if (reduced) 1f else 1f + .05f * amount.value }
        .semantics { selected = active }.clip(itemShape).background(tint)
        .border(1.4.dp, if (focused) colors.primary.copy(alpha = .72f) else Color.Transparent, itemShape)
        .clickable(role = Role.Tab) { select(tab) },
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(50.dp), contentAlignment = Alignment.Center) {
            MeloXSymbolIcon(tab.symbol, color = ink, iconSize = 22.sp)
        }
        Text(tab.label, caption.wrapContentWidth(Alignment.Start, unbounded = true).width(122.dp),
            color = ink, fontSize = 16.sp, fontWeight = if (focused || active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
