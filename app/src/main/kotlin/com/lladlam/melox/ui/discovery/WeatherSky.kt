package com.lladlam.melox.ui.discovery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lladlam.melox.core.weather.*
import kotlin.math.*
import kotlin.random.Random

private fun DrawScope.spark(p: Offset, radius: Float, color: Color) {
    val s = Path()
    repeat(8) { i ->
        val r = if (i % 2 == 0) radius else radius * .26f
        val x = p.x + cos(i * PI / 4).toFloat() * r * .81f
        val y = p.y + sin(i * PI / 4).toFloat() * r
        if (i == 0) s.moveTo(x, y) else s.lineTo(x, y)
    }
    s.close()
    drawPath(s, color)
}

// One continuous silhouette. The inner edge leaves the sky and its glow intact.
private fun DrawScope.crescent(o: Offset, r: Float, tint: Color) {
    val x = o.x
    val y = o.y
    val moon = Path().apply {
        moveTo(x + .19f*r, y - .98f*r)
        cubicTo(x - .55f*r, y - 1.14f*r, x - 1.18f*r, y - .5f*r, x - .96f*r, y + .26f*r)
        cubicTo(x - .70f*r, y + 1.22f*r, x + .72f*r, y + 1.29f*r, x + .99f*r, y + .06f*r)
        cubicTo(x + .22f*r, y + .48f*r, x - .46f*r, y - .39f*r, x + .19f*r, y - .98f*r)
        close()
    }
    drawPath(moon, Brush.linearGradient(listOf(Color.White, tint), o - Offset(0f,r), o + Offset(.45f,1f)*r))
    spark(o + Offset(.61f,-.56f)*r, .24f*r, tint)
}

private fun DrawScope.sun(o: Offset, r: Float) {
    drawCircle(Brush.radialGradient(listOf(Color(0xfffffff6),Color(0xffffdc7b),Color(0xffffaa52)),
        o - Offset(.22f,.28f)*r, r*1.48f), r, o)
}

private fun DrawScope.cloud(o: Offset, r: Float, color: Color) {
    val p = Path().apply {
        moveTo(o.x-r*.62f, o.y+r*.36f)
        cubicTo(o.x-r*1.15f,o.y+r*.36f,o.x-r*1.15f,o.y-r*.4f,o.x-r*.53f,o.y-r*.38f)
        cubicTo(o.x-r*.34f,o.y-r*1.05f,o.x+r*.54f,o.y-r*.96f,o.x+r*.6f,o.y-r*.29f)
        cubicTo(o.x+r*1.12f,o.y-r*.29f,o.x+r*1.11f,o.y+r*.36f,o.x+r*.62f,o.y+r*.36f)
        close()
    }
    drawPath(p, Brush.verticalGradient(listOf(lerp(color, Color.White,.42f), color), o.y-r*.7f,o.y+r*.35f))
}

@Composable
internal fun WeatherMark(sky: Sky, light: Boolean, accent: Color, ink: Color, side: Dp = 20.dp) {
    Canvas(Modifier.size(side)) {
        val w = size.minDimension
        val dark = ink.luminance() < .4f
        val cool = if (dark) lerp(ink, accent, .47f) else Color(0xffafe6ff)
        fun point(x: Float, y: Float) = Offset(x*w,y*w)
        if (sky == Sky.Clear || sky == Sky.Partly) {
            val origin = if (sky == Sky.Clear) center else point(.67f,.32f)
            val r = if (sky == Sky.Clear) .45f*w else .29f*w
            if (!light) crescent(origin,r,if (dark) Color(0xff6067b8) else Color(0xffd1dfff))
            else {
                repeat(8) {
                    val ray = Offset(cos(it*PI/4).toFloat(), sin(it*PI/4).toFloat())*r
                    drawLine(Color(0xffffcf65),origin+ray*.82f,origin+ray,r*.135f, StrokeCap.Round)
                }
                sun(origin,r*.63f)
            }
        }
        if (sky == Sky.Clear) return@Canvas
        val wet = sky !in listOf(Sky.Cloud,Sky.Partly,Sky.Overcast)
        if (sky == Sky.Cloud || sky == Sky.Overcast) cloud(point(.62f,.45f),w*.36f, cool.copy(.65f))
        cloud(point(.5f, if (wet) .46f else .67f),w*.49f, if (dark) cool else lerp(cool,Color.White,.55f))
        when(sky) {
            Sky.Storm -> drawPath(Path().apply {
                moveTo(w*.5f,w*.54f); lineTo(w*.34f,w*.8f); lineTo(w*.49f,w*.8f)
                lineTo(w*.43f,w); lineTo(w*.74f,w*.69f); lineTo(w*.58f,w*.69f); lineTo(w*.66f,w*.54f); close()
            },Color(0xffffcf56))
            Sky.Fog -> repeat(2) { drawLine(cool,point(.14f+it*.1f,.73f+it*.15f),
                point(.85f-it*.1f,.73f+it*.15f), w*.072f, StrokeCap.Round) }
            Sky.Snow -> repeat(3) { spark(point(.26f+it*.24f, .8f+(it%2)*.08f),w*.116f,cool) }
            Sky.Rain, Sky.Drizzle, Sky.Shower -> repeat(if(sky==Sky.Drizzle) 2 else 3) {
                val p = point(.32f+it*.22f,.74f+(it%2)*.04f)
                drawLine(cool,p,p+point(-.066f, if (sky==Sky.Drizzle) .075f else .145f),w*.073f,StrokeCap.Round)
            }
            else -> Unit
        }
    }
}

@Composable
internal fun SkyLandscape(current: Conditions?, modifier: Modifier) {
    val threshold = 740.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val night = current?.day == false
    val sky = current?.sky
    val rain = sky in listOf(Sky.Rain,Sky.Storm,Sky.Shower,Sky.Drizzle)
    val snow = sky == Sky.Snow
    val hazy = rain || snow || sky == Sky.Fog || sky == Sky.Overcast
    val zenith = Color(if(night) 0xff0c163a else if(hazy) 0xff2d4561 else 0xff144b89)
    val mid = Color(if(night) 0xff374c94 else if(hazy) 0xff648397 else 0xff4ca6cf)
    val rim = Color(if(night) 0xffac89b8 else if(hazy) 0xffbbd2dc else 0xffffdeb1)
    val base = Color(if(night) 0xff08102a else 0xff0a2846)
    Canvas(modifier) {
        val random = Random(531)
        val w = size.width
        val h = size.height
        val wide = w >= threshold.toPx()
        val horizon = min(h*.61f, if(wide) 355.dp.toPx() else 390.dp.toPx())
        val x = if(wide) w*.5f - min(1120.dp.toPx(),w)*.18f else w*.788f
        val orb = Offset(x,horizon*.435f)
        val r = min(min(w*.089f,horizon*.13f),43.dp.toPx())
        drawRect(Brush.verticalGradient(0f to zenith,.47f to mid,.84f to rim,1f to mid,endY=horizon))
        if(night && !hazy) repeat(125) {
            val p = Offset(random.nextFloat()*w, random.nextFloat()*horizon*.83f)
            if ((p-orb).getDistance()>r*1.28f) {
                if (it%13==0) spark(p, (1.6f+random.nextFloat()*2).dp.toPx(),Color.White.copy(.84f))
                else drawCircle(Color.White.copy(random.nextFloat()*.56f+.17f),(.33f+random.nextFloat()*.72f).dp.toPx(),p)
            }
        }
        if(current!=null && !hazy) {
            val tint = if(night) Color(0xffbfe3ff) else Color(0xffffedaf)
            drawCircle(Brush.radialGradient(listOf(tint.copy(.44f),tint.copy(.21f),tint.copy(0f)),orb,r*3.35f),r*3.35f,orb)
            if(night) crescent(orb,r,Color(0xffdaedff)) else sun(orb,r)
        }
        if (sky != null && sky != Sky.Clear) {
            val tint = if (night) Color(0xff869ccc) else Color(0xffcce4f3)
            if (hazy) cloud(orb + Offset(.56f,-.06f)*r,r*.98f,tint.copy(.58f))
            cloud(orb + Offset(-.34f,if (hazy) .42f else .85f)*r, r*1.14f, tint.copy(.88f))
        }
        if(rain || snow) repeat(82) {
            val p = Offset(random.nextFloat()*w,random.nextFloat()*horizon)
            if(snow) drawCircle(Color.White.copy(.62f),(.55f+random.nextFloat()*1.65f).dp.toPx(),p)
            else drawLine(Color(0x6699dcff),p,p+Offset(-3.dp.toPx(),10.dp.toPx()),1.dp.toPx())
        }
        // Layered ridges, with a scattering of evergreens on the nearest silhouette.
        repeat(4) { layer ->
            val ridge = Path().apply { moveTo(0f,h) }
            val shade = lerp(mid,base,.32f+layer*.2f)
            var px = 0f
            while(px <= w + 4.dp.toPx()) {
                val t = px/horizon
                val y = horizon*(.72f+layer*.102f + .077f*sin(6*t+layer*1.72f) +
                    .036f*sin(17*t+layer) + .012f*sin(51*t) + .008f*random.nextFloat())
                if(layer==3) {
                    val tree = horizon*(.018f+.076f*random.nextFloat())
                    ridge.lineTo(px-tree*.19f,y)
                    ridge.lineTo(px,y-tree)
                    ridge.lineTo(px+tree*.19f,y)
                }
                ridge.lineTo(px,y)
                px += 3.dp.toPx()
            }
            ridge.lineTo(w,h);ridge.close()
            drawPath(ridge, Brush.verticalGradient(listOf(shade,base),horizon*.85f,horizon*1.49f))
        }
        drawRect(Brush.horizontalGradient(listOf(Color(0x79010a25),Color.Transparent),endX=x))
    }
}
