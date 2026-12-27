package com.lladlam.melox.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.glass.MeloXGlassButtonStyle
import com.lladlam.melox.ui.layout.LocalLunoraViewport
import com.lladlam.melox.ui.layout.WindowPresentation
import com.lladlam.melox.ui.layout.presentation
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.theme.MeloXBrandLogo

// Cloud control is optional. Treat it as part of the privacy step, never a skipped page.
private val SetupStep.index: Int get() = when (this) {
    SetupStep.Welcome -> 0
    SetupStep.Appearance -> 1
    SetupStep.Account -> 2
    SetupStep.Legal, SetupStep.Cloud -> 3
    SetupStep.Ready -> 4
}

@Composable
internal fun SetupSurface(
    step: SetupStep,
    title: String,
    primary: String,
    secondary: String?,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
    primaryModifier: Modifier = Modifier,
    body: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val night = colors.surface.luminance() < .45f
    val ink = colors.onSurface
    val wash = if (night) Color(0xff301928) else Color(0xffffe5e8)
    val paper = if (night) Color(0xff14131b) else Color(0xfffaf9fc)
    val viewport = LocalLunoraViewport.current
    val density = LocalDensity.current
    val reduced = MeloXSettingsRuntime.reduceMotion
    val visible = remember { Animatable(if (reduced || step != SetupStep.Welcome) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) visible.snapTo(1f) else visible.animateTo(1f, tween(440))
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(paper)
            .background(Brush.linearGradient(listOf(wash, paper, if (night) Color(0xff161524) else Color(0xfff0effc))))
            .graphicsLayer {
                alpha = visible.value
                translationY = 12.dp.toPx() * (1f - visible.value)
            },
    ) {
        val seam = viewport?.paneGap?.takeIf { it.fits(constraints.maxWidth) }
        val large = com.lladlam.melox.ui.layout.launchPresentation() == WindowPresentation.Large
        val wide = large || (maxWidth >= 620.dp && maxWidth > maxHeight)
        val short = maxHeight < 470.dp || maxHeight.value / density.fontScale < 410f
        val hero = step == SetupStep.Welcome || step == SetupStep.Ready
        val gutter = if (maxWidth < 360.dp) 18.dp else 24.dp
        val actions: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                MeloXGlassButton(
                    modifier = primaryModifier.fillMaxWidth().heightIn(min = 52.dp)
                        .then(if (step == SetupStep.Ready) Modifier.testTag("setup-start") else Modifier),
                    style = MeloXGlassButtonStyle.BorderedProminent,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp), onClick = onPrimary,
                ) { Text(primary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
                if (secondary != null) {
                    Spacer(Modifier.height(4.dp))
                    MeloXGlassButton(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        style = MeloXGlassButtonStyle.Plain,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), onClick = onSecondary,
                    ) { Text(secondary, fontSize = 14.sp, textAlign = TextAlign.Center) }
                }
            }
        }
        val contentPanel: @Composable (Modifier, Boolean) -> Unit = { outer, tablet ->
            Column(outer, horizontalAlignment = Alignment.CenterHorizontally) {
                if (!tablet) SetupHeader(step)
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                        .padding(vertical = if (short) 12.dp else 20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (hero && !tablet) {
                        RecordIllustration(Modifier.widthIn(max = if (short) 180.dp else 330.dp).fillMaxWidth())
                        Spacer(Modifier.height(if (short) 14.dp else 30.dp))
                    }
                    Text(title, Modifier.fillMaxWidth(), color = ink,
                        fontSize = if (hero) 30.sp else 26.sp, lineHeight = if (hero) 39.sp else 34.sp,
                        fontWeight = FontWeight.Bold, textAlign = if (hero) TextAlign.Center else TextAlign.Start)
                    Spacer(Modifier.height(14.dp))
                    body()
                    // On short displays the action row must never squeeze out the scrollable content.
                    if (short) actions()
                }
                if (!short) actions()
            }
        }
        if (wide) {
            // Use physical offsets for the hinge before consuming the system insets in each pane.
            val left = with(density) { seam?.leftEnd?.toDp() } ?: maxWidth * .435f
            val right = with(density) { seam?.rightStart?.toDp() } ?: left
            val remainingWidth = maxWidth - left
            val compactPanel = maxWidth - right < 370.dp
            Box(Modifier.fillMaxSize().testTag("setup-tablet")) {
                Column(Modifier.fillMaxSize().absolutePadding(right = remainingWidth)
                    .safeDrawingPadding().padding(horizontal = gutter, vertical = 16.dp)) {
                    SetupHeader(step)
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        RecordIllustration(Modifier.widthIn(max = if (short) 210.dp else 410.dp).fillMaxWidth())
                        Spacer(Modifier.height(if (short) 10.dp else 26.dp))
                        Text(when (step) {
                            SetupStep.Welcome -> "音乐，从这里开始"
                            SetupStep.Appearance -> "你的播放器"
                            SetupStep.Account -> "你的音乐服务"
                            SetupStep.Legal, SetupStep.Cloud -> "隐私与选择"
                            SetupStep.Ready -> "准备就绪"
                        }, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, textAlign = TextAlign.Center)
                    }
                }
                Box(Modifier.fillMaxSize().absolutePadding(left = right).safeDrawingPadding()
                    .padding(if (short) 10.dp else 20.dp), contentAlignment = Alignment.Center) {
                    val shape = RoundedCornerShape(28.dp)
                    contentPanel(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 880.dp).fillMaxHeight()
                        .clip(shape).background(colors.surface.copy(alpha = .82f))
                        .border(1.dp, ink.copy(alpha = .07f), shape)
                        .padding(horizontal = if (compactPanel) 16.dp else 28.dp, vertical = 18.dp), true)
                }
            }
        } else {
            Box(Modifier.fillMaxSize().safeDrawingPadding().testTag("setup-phone"), contentAlignment = Alignment.Center) {
                contentPanel(Modifier.widthIn(max = 500.dp).fillMaxSize()
                    .padding(horizontal = gutter, vertical = if (short) 6.dp else 14.dp), false)
            }
        }
    }
}

@Composable
private fun SetupHeader(step: SetupStep) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MeloXBrandLogo(44.dp)
        Text("Lunora", Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = ink)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(5) { index ->
                Box(Modifier.size(if (index == step.index) 23.dp else 8.dp, 5.dp)
                    .background(if (index <= step.index) com.lladlam.melox.ui.theme.meloXAccent() else ink.copy(alpha = .14f), CircleShape))
            }
        }
    }
}

/** Original sleeve illustration. Its proportions stay constant while panes are resized. */
@Composable
private fun RecordIllustration(modifier: Modifier) {
    Canvas(modifier.aspectRatio(1.34f)) {
        val s = size.width
        val pivot = Offset(.658f * s, .365f * s)
        drawCircle(Brush.sweepGradient(listOf(
            Color(0xff161420), Color(0xff494155), Color(0xff181724), Color(0xff141321),
            Color(0xff635c7b), Color(0xff15131d), Color(0xff161420),
        ), center = pivot), radius = s * .325f, center = pivot)
        repeat(24) {
            drawCircle(Color.White.copy(alpha = if (it % 7 == 0) .18f else .064f),
                s * (.144f + it * .0073f), pivot, style = Stroke(.002f * s))
        }
        drawCircle(Color(0xfffc556c), .132f * s, pivot)
        drawCircle(Color(0xffffb884), .105f * s, pivot, style = Stroke(.004f * s))
        drawCircle(Color(0xff1c1125), .019f * s, pivot)
        rotate(-8f, Offset(.365f * s, .38f * s)) {
            val top = Offset(.065f * s, .08f * s)
            val side = s * .60f
            val corners = CornerRadius(s * .04f)
            val sleeve = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(androidx.compose.ui.geometry.Rect(top, Size(side, side)), corners))
            }
            clipPath(sleeve) {
                drawRect(Brush.verticalGradient(listOf(Color(0xff5b3076),Color(0xffe84c76),
                    Color(0xffff956f),Color(0xfffcd080)), startY = top.y, endY = .53f * s))
                val center = Offset(.404f * s, .363f * s)
                drawCircle(Color(0xffffe5b2), s * .142f, center)
                repeat(9) { layer ->
                    val y = s * (.408f + .034f * layer)
                    val k = if (layer % 2 == 0) .07f else -.07f
                    val hill = Path().apply {
                        moveTo(0f, y)
                        cubicTo(s * .18f, y + k * s, s * .29f, y - k * s, s * .43f, y)
                        cubicTo(.57f * s, y + k * s, .72f * s, y - k * s, s, y)
                        lineTo(s, s)
                        lineTo(0f, s)
                        close()
                    }
                    drawPath(hill, Color(0xff321b60).copy(alpha = .21f + .055f * layer))
                    drawPath(hill, Color(0xffffc984).copy(alpha = .48f), style = Stroke(.002f * s))
                }
                repeat(20) { i ->
                    drawCircle(Color.White.copy(alpha = .64f), s * (.0015f + i % 3 * .001f),
                        Offset((.121f + (i * 13 % 47) * .01f) * s, (.12f + i * 7 % 15 * .01f) * s))
                }
            }
        }
    }
}
