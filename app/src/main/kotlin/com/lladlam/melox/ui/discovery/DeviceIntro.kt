package com.lladlam.melox.ui.discovery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.layout.*
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.theme.isMeloXDarkTheme
import kotlinx.coroutines.delay
import java.time.LocalDateTime

internal fun launchGreeting(hour: Int, tv: Boolean): String = when (hour) {
    in 5..8 -> if (tv) "早安，让音乐唤醒客厅" else "早安，带首歌出发"
    in 9..11 -> if (tv) "上午好，给家里添点旋律" else "上午好，听点轻快的吧"
    in 12..13 -> if (tv) "午安，沙发上听首歌吧" else "午安，留一首歌的空闲"
    in 14..17 -> if (tv) "下午好，阳光正好开场" else "下午好，听一段好心情"
    in 18..22 -> if (tv) "晚上好，客厅音乐会开场了" else "晚上好，让今天慢下来"
    else -> if (tv) "夜深了，听一场轻声的演奏" else "夜深了，听首歌再晚安"
}

/** The clock survives window resizing. The presentation is always read from the live frame. */
@Composable
internal fun DeviceIntro(presentation: WindowPresentation, seconds: Int, dismiss: () -> Unit) {
    val tv = presentation == WindowPresentation.Television
    val dark = tv || isMeloXDarkTheme()
    val reduce = MeloXSettingsRuntime.reduceMotion
    val opacity = remember { Animatable(if (reduce) 1f else 0f) }
    val rotation = remember { Animatable(0f) }
    var skipping by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(dismiss)
    val ms = seconds.coerceIn(0, 5) * 1000
    LaunchedEffect(ms, reduce) {
        if (!reduce) rotation.animateTo(68f, tween(ms))
    }
    LaunchedEffect(skipping, ms) {
        if (!skipping && ms > 0) {
            if (!reduce) opacity.animateTo(1f, tween(240))
            delay((ms - if (reduce) 0 else 440).coerceAtLeast(0).toLong())
        }
        leaving = true
        if (!reduce) opacity.animateTo(0f, tween(200))
        done()
    }
    BackHandler { skipping = true }
    val ink = if (dark) Color.White else Color(0xff2e1732)
    val tint = if (tv) Color(0xffb6caff) else if (dark) Color(0xffffb2c9) else Color(0xffa62759)
    val base = when {
        tv -> listOf(Color(0xff0c1021), Color(0xff1b2546), Color(0xff402446))
        dark -> listOf(Color(0xff311526), Color(0xff19131f), Color(0xff11111f))
        else -> listOf(Color(0xffffe6ec), Color(0xfffff7f4), Color(0xffe9e6ff))
    }
    val hour = remember { LocalDateTime.now().hour }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("launch-$presentation")
        .graphicsLayer { alpha = if (leaving) opacity.value else 1f }
        .background(Brush.linearGradient(base))
        .pointerInput(Unit) { detectTapGestures { skipping = true } }
        .safeDrawingPadding()) {
        val split = (maxWidth > maxHeight && maxWidth >= 440.dp) || presentation == WindowPresentation.Large
        val compact = maxHeight < 330.dp || maxWidth < 340.dp
        val seam = LocalLunoraViewport.current?.paneGap
        val density = androidx.compose.ui.platform.LocalDensity.current
        val left = if (seam != null) with(density) { seam.leftEnd.toDp() }.coerceAtMost(maxWidth) else maxWidth * (if (tv) .54f else .50f)
        val right = (maxWidth - left - if (seam == null) 0.dp else with(density) { (seam.rightStart - seam.leftEnd).toDp() }).coerceAtLeast(1.dp)
        val diameter = minOf(if (tv) 410.dp else 288.dp,
            if (split) right * .72f else maxWidth * .58f, maxHeight * if (split) .74f else .32f)
        val sideText = if (split) left * .85f else maxWidth * .91f
        val text: @Composable () -> Unit = {
            Column(Modifier.width(sideText).graphicsLayer { alpha = opacity.value }, horizontalAlignment = if (tv) Alignment.Start else Alignment.CenterHorizontally) {
                val align = if (tv) TextAlign.Start else TextAlign.Center
                Text("Lunora", color = ink, fontWeight = FontWeight.Bold, letterSpacing = (-1.8).sp,
                    fontSize = if (tv && !compact) 54.sp else if (compact) 29.sp else 40.sp, maxLines = 1)
                Spacer(Modifier.height(if (compact) 6.dp else 14.dp))
            Text(currentGreeting().festival?.title ?: launchGreeting(hour, tv), fontSize = if (tv && !compact) 23.sp else 17.sp,
                    color = ink.copy(.93f), fontWeight = FontWeight.Medium, textAlign = align,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!compact) {
                    Spacer(Modifier.height(if (tv) 36.dp else 22.dp))
                    Text(if (tv) "按遥控器确认键跳过" else "轻触跳过", color = tint, fontSize = if (tv) 15.sp else 13.sp)
                }
            }
        }
        val record: @Composable () -> Unit = {
            LaunchDisc(Modifier.size(diameter).graphicsLayer {
                rotationZ = rotation.value
                scaleX = .90f + .10f * opacity.value
                scaleY = scaleX
            }, tv)
        }
        if (split) {
            Box(Modifier.width(left).fillMaxHeight().align(Alignment.CenterStart), contentAlignment = Alignment.Center) { text() }
            Box(Modifier.width(right).fillMaxHeight().align(Alignment.CenterEnd), contentAlignment = Alignment.Center) { record() }
        } else {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                record()
                Spacer(Modifier.height(if (compact) 12.dp else 32.dp))
                text()
            }
        }
    }
}

@Composable
private fun LaunchDisc(modifier: Modifier, tv: Boolean) {
    val light = if (tv) Color(0xff82efff) else Color(0xffffbd8c)
    val core = if (tv) Color(0xff7166ff) else Color(0xffec2864)
    Canvas(modifier) {
        val r = size.minDimension * .495f
        if (r < 1f) return@Canvas
        drawCircle(Brush.sweepGradient(listOf(Color(0xff191526), Color(0xff46425a), Color(0xff131321),
            Color(0xff211932), Color(0xff514966), Color(0xff191526))), r)
        repeat(32) { drawCircle(Color.White.copy(.10f), r * (.48f + it * .016f), style = Stroke(.62.dp.toPx())) }
        drawCircle(Brush.sweepGradient(listOf(Color.Transparent, light.copy(.54f), Color.Transparent,
            Color.Transparent, core.copy(.52f), Color.Transparent)), r)
        drawCircle(Color.White.copy(.46f), r, style = Stroke(1.dp.toPx()))
        drawCircle(Brush.linearGradient(listOf(light, core, Color(0xff641792))), r * .435f)
        for (i in -4..4) {
            val d = r * (.06f + .14f * kotlin.math.abs(kotlin.math.cos(i * 1.14)).toFloat())
            val x = center.x + i * r * .069f
            drawLine(Color.White, Offset(x, center.y - d), Offset(x, center.y + d), r * .035f, StrokeCap.Round)
        }
    }
}
