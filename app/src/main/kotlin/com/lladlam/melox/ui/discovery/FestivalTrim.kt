package com.lladlam.melox.ui.discovery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlin.math.cos
import kotlin.math.sin

// Decoration stays outside click handling and shared-element measurements.
@Composable
internal fun Modifier.festivalTrim(event: Festival?, compact: Boolean = false): Modifier {
    if (event == null) return this
    val animate = !MeloXSettingsRuntime.reduceMotion && LanyinMotionGlobal.tier != LanyinMotionTier.Low
    val phase = remember(event, animate) { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(phase) {
        if (animate) phase.animateTo(1f, tween(3200, easing = LinearEasing))
    }
    return drawWithCache {
        val d = 1.dp.toPx()
        val width = size.width
        val mid = width / 2f
        val span = if (compact) width * .31f else (mid - 18*d).coerceAtLeast(0f)
        val y = if (compact) 6*d else 1.8f*d
        val winter = event.style == FestivalStyle.Winter
        val gold = Color(0xFFF6C46A)
        val ruby = Color(0xFFE34C44)
        val green = Color(0xFF51957C)
        val accent = when (event.style) {
            FestivalStyle.Stars -> Color(0xFFB5A9FF)
            FestivalStyle.Petals -> Color(0xFFFF95AC)
            else -> ruby
        }
        val cord = Path().apply {
            moveTo(mid-span,y)
            quadraticTo(mid, y + 4*d, mid+span, y)
        }
        val thread = Stroke(d*.9f, cap = StrokeCap.Round)
        onDrawWithContent {
            drawContent()
            if (span < 4*d) return@onDrawWithContent
            val t = phase.value
            val wave = sin(t*6.283185f)
            drawPath(cord,gold.copy(.82f),style=thread)
            if (winter) {
                for (dir in -1..1 step 2) {
                    val tip = mid + dir * span
                    val count = if (compact) 4 else 10
                    repeat(count) { i ->
                        val x = tip - dir * (i*1.9f*d)
                        val stem = Offset(x,y+1*d)
                        drawLine(green,stem,Offset(x-dir*4*d,y-1*d),1.2f*d,StrokeCap.Round)
                        drawLine(Color(0xFF8FBC98),stem,Offset(x-dir*3*d,y+4*d),1.1f*d,StrokeCap.Round)
                    }
                    drawCircle(ruby,1.9f*d,Offset(tip-dir*3*d,y+2*d))
                }
            }
            if (compact) return@onDrawWithContent
            repeat(7) { i ->
                val pos = (i-3)*.23f
                val glitter = .69f+.28f*sin((t*2+i*.21f)*6.283185f)
                drawCircle(if(i%3==0) accent else gold,1.25f*d,
                    Offset(mid+span*pos,y+(3-2*pos*pos)*d),alpha=glitter)
            }
            if (width < 108*d) return@onDrawWithContent
            val lamp = event.style == FestivalStyle.Lantern
            if (winter && width >= 200*d && size.height >= 38*d) {
                val box = Offset(mid + span*.75f, y + (8f+wave)*d)
                drawRoundRect(ruby, box, Size(12*d,10*d), androidx.compose.ui.geometry.CornerRadius(d,d))
                drawLine(gold,box+Offset(6*d,0f),box+Offset(6*d,10*d),2*d)
                drawLine(gold,box+Offset(0f,3*d),box+Offset(12*d,3*d),1.5f*d)
                for (side in -1..1 step 2)
                    drawCircle(gold,2*d,box+Offset((6+side*2)*d,-1.7f*d),style=thread)
            }
            if (lamp || winter) {
                repeat(2) { i ->
                    val x = mid+span*.35f+i*10*d
                    val at = Offset(x + (i+1)*d*wave, y+(if(i==0) 8 else 11)*d)
                    drawLine(gold,Offset(x,y+1.5f*d),at,d*.75f)
                    val tone = if(i==0 && !lamp) gold else ruby
                    drawOval(tone,at-Offset(3.7f*d,3.2f*d),Size(7.4f*d,6.4f*d))
                    drawLine(Color.White.copy(.8f),at-Offset(2*d,d),at+Offset(-d,-2*d),d)
                    if (lamp) drawLine(gold,at+Offset(0f,2*d),at+Offset(0f,5*d),d)
                }
            } else {
                repeat(2) { i ->
                    val at = Offset(mid+span*(.35f+i*.25f),y+(7+wave*2)*d)
                    val petals = event.style == FestivalStyle.Petals
                    repeat(6) { k ->
                        val angle = k*1.0472f + wave*.3f
                        val vector = Offset(cos(angle),sin(angle))*d
                        if (petals) drawCircle(accent,1.6f*d,at+vector*2.2f)
                        else drawLine(if(k%2==0)gold else accent, at+vector*1.6f,at+vector*(4f+wave),d,StrokeCap.Round)
                    }
                    drawCircle(gold,d,at)
                }
            }
        }
    }
}
