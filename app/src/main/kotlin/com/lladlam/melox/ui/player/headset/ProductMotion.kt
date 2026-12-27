package com.lladlam.melox.ui.player.headset

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.*
import androidx.compose.ui.unit.dp

internal class ProductAnchor {
    var frame by mutableStateOf(Rect.Zero)
    var icon by mutableStateOf(Rect.Zero)
    var brand by mutableStateOf(Rect.Zero)
    var name by mutableStateOf(Rect.Zero)
}

internal val LocalProductMotion = compositionLocalOf<ProductMotion?> { null }

internal class ProductMotion {
    var origin by mutableStateOf(ProductAnchor())
    val progress = Animatable(0f)
    private val fraction get() = progress.value.coerceIn(0f, 1f)
    private val path = Path()

    private var offset by mutableStateOf(Offset.Zero)
    fun reveal(): Modifier {
        return Modifier.onGloballyPositioned { offset = it.positionInRoot() }.drawWithContent {
            val t = fraction
            if (t >= 1f || origin.frame.isEmpty) {
                drawContent()
            } else if (t > 0f) {
                val area = lerp(origin.frame.translate(-offset), Rect(Offset.Zero, size), t)
                path.reset()
                path.addRoundRect(RoundRect(area, CornerRadius(22.dp.toPx() * (1f - t))))
                clipPath(path) { this@drawWithContent.drawContent() }
            }
        }
    }

    private var nameCenterY by mutableFloatStateOf(0f)
    fun detail(followName: Boolean = false) = Modifier.graphicsLayer {
        alpha = ((fraction - .38f) / .62f).coerceIn(0f, 1f)
        val displacement = if (followName && !origin.name.isEmpty) origin.name.center.y - nameCenterY else 0f
        translationY = (1f - fraction) * (displacement + 28.dp.toPx())
    }

    @Composable
    fun travel(isName: Boolean = false, source: ProductAnchor.() -> Rect): Modifier {
        var dest by remember { mutableStateOf(Rect.Zero) }
        return Modifier.onGloballyPositioned {
            dest = Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat()))
            if (isName) nameCenterY = dest.center.y
        }.graphicsLayer {
            val start = origin.source()
            val remaining = 1f - fraction
            if (dest.isEmpty || start.isEmpty) {
                alpha = fraction
            } else {
                val delta = start.center - dest.center
                translationX = delta.x * remaining
                translationY = delta.y * remaining
                scaleX = 1f + (minOf(start.width / dest.width, start.height / dest.height) - 1f) * remaining
                scaleY = scaleX
                alpha = (fraction * 6f).coerceIn(0f, 1f)
            }
        }
    }
}
