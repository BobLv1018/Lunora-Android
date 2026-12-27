package com.lladlam.melox.ui.artwork

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.painter.Painter

/**
 * A drawn sleeve for missing artwork. The identifier selects a colourway,
 * so a reflection and its album still match after an item moves. Only a few
 * immutable drawings are retained. No bitmap or database image is generated.
 */
internal class MoonlitCover(seed: String = "") : Painter() {
    override val intrinsicSize = Size(400f, 400f)
    private val variant = (seed.hashCode() and Int.MAX_VALUE) % skies.size

    override fun DrawScope.onDraw() {
        if (size.isEmpty()) return
        with(skies[variant].value) { paintSky() }
    }

    private companion object {
        val skies = listOf(
            lazy { Sky(0xff191638, 0xff4f4885, 0xffb07594, 0xff866396, 0xff343268) },
            lazy { Sky(0xff0e2942, 0xff21567a, 0xffdfa4a0, 0xff6883ae, 0xff154865, 156f) },
            lazy { Sky(0xff3a203b, 0xff98576c, 0xfff2b58f, 0xffb16c79, 0xff713b62, 266f) },
            lazy { Sky(0xff0b343f, 0xff367680, 0xffd6c593, 0xff529797, 0xff20666a, 126f) },
            lazy { Sky(0xff211c3a, 0xff72517a, 0xffe292a7, 0xffaa7494, 0xff544070, 194f) },
        )
    }
}

private class Sky(
    deep: Long, middle: Long, horizon: Long, surf: Long, tide: Long, x: Float = 239f,
) {
    private val sizeOfSky = Size(400f, 400f)
    private val sky = Brush.linearGradient(
        listOf(Color(deep), Color(middle), Color(horizon)),
        start = Offset(128f, 0f), end = Offset(260f, 300f),
    )
    private val moon = Offset(x, 159f)
    private val halo = Brush.radialGradient(
        listOf(Color(0xffffcfba), Color(0x77ffad9b), Color.Transparent), moon, 166f,
    )
    private val sphere = Brush.verticalGradient(
        listOf(Color(0xfffff6da), Color(0xffffa7a4)), startY = 90f, endY = 216f,
    )
    private val water = Brush.verticalGradient(
        listOf(Color(surf), Color(tide), Color(deep)), 185f, 400f,
    )
    private val shore = Path().apply {
        moveTo(0f, 190f)
        cubicTo(102f, 104f, 208f, 289f, 400f, 156f)
        lineTo(400f, 400f)
        lineTo(0f, 400f)
        close()
    }
    private val ripples = List(15) { i ->
        Path().apply {
            val y = 201f + i * 12f
            moveTo(0f, y)
            cubicTo(105f, y - 90f + i * 14f, 218f, y + 100f - i * 14f, 400f, y - 35f)
        }
    }
    private val line = Stroke(width = 1.35f)
    private val light = Brush.horizontalGradient(
        listOf(Color(0xff9687d0), Color(0xffffccb9), Color(0xff7671b8)), 10f, 390f,
    )

    fun DrawScope.paintSky() {
        scale(size.width / 400f, size.height / 400f, Offset.Zero) {
            drawRect(sky, size = sizeOfSky)
            drawRect(halo, size = sizeOfSky)
            drawCircle(sphere, 60f, moon)
            drawCircle(Color(0x50ffe3da), 70f, moon, style = line)
            drawPath(shore, water)
            ripples.forEachIndexed { index, path ->
                drawPath(path, light, alpha = .58f - index * .031f, style = line)
            }
        }
    }
}
