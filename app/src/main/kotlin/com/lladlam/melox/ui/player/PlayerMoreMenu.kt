package com.lladlam.melox.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Text
import androidx.compose.material3.HorizontalDivider
import com.lladlam.melox.ui.glass.meloXGlassSurface
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlin.math.min

internal val LocalMenuFlight = compositionLocalOf<State<Float>?> { null }

internal val LocalPlayerMoreAnchor = compositionLocalOf<MutableState<Rect?>?> { null }
internal val LocalPlayerMenuTarget = compositionLocalOf<MutableState<Rect?>?> { null }

@Composable
internal fun Modifier.playerMoreAnchor(): Modifier {
    val target = LocalPlayerMoreAnchor.current ?: return this
    val flight = LocalMenuFlight.current
    return semantics { contentDescription = "更多播放操作" }.onGloballyPositioned {
        val bounds = it.boundsInWindow()
        if (!bounds.isEmpty) target.value = bounds
    }.graphicsLayer {
        val t = (flight?.value ?: 0f).coerceIn(0f,1f)
        scaleX = 1f - .26f * kotlin.math.sin(t * kotlin.math.PI.toFloat())
        scaleY = scaleX
        alpha = 1f - t * .44f
    }
}

internal data class PlayerMenuPlacement(
    val left: Float, val edge: Float, val width: Float, val height: Float,
    val above: Boolean, val pivot: Float,
)

internal fun placePlayerMenu(
    width: Float, height: Float, anchor: Rect, maxWidth: Float, maxHeight: Float, gap: Float,
): PlayerMenuPlacement {
    val w = min(maxWidth, width)
    val left = (anchor.right - w).coerceIn(0f, width - w)
    val top = (anchor.top - gap).coerceIn(0f, height)
    val bottom = (anchor.bottom + gap).coerceIn(0f, height)
    val above = top > height - bottom
    val space = if (above) top else height - bottom
    // In landscape with the keyboard up, keep the menu scrollable even if the
    // original button has moved outside of the remaining safe area.
    val h = min(maxHeight, space.coerceAtLeast(height * .4f))
    val edge = if (above) maxOf(top, h) else min(bottom, height - h)
    val pivot = ((anchor.center.x - left) / w.coerceAtLeast(1f)).coerceIn(0f, 1f)
    return PlayerMenuPlacement(left, edge, w, h, above, pivot)
}

@Composable
internal fun PlayerMoreMenu(
    anchor: Rect?,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val appear = LocalMenuFlight.current ?: remember { mutableFloatStateOf(1f) }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    val density = LocalDensity.current
    var origin by remember { mutableStateOf<Offset?>(null) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = appear.value }
            .background(Color.Black.copy(alpha = .15f))
            .clickable(remember { MutableInteractionSource() }, indication = null,
                onClickLabel = "关闭更多菜单", onClick = onDismiss))
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(12.dp)
            .onGloballyPositioned { origin = it.positionInWindow() }) {
            val location = origin ?: return@BoxWithConstraints
            val placement = with(density) {
                val bounds = anchor?.translate(-location) ?: Rect(maxWidth.toPx(), 0f, maxWidth.toPx(), 0f)
                placePlayerMenu(maxWidth.toPx(), maxHeight.toPx(), bounds, 284.dp.toPx(), 378.dp.toPx(), 7.dp.toPx())
            }
            val y = with(density) { placement.edge.toDp() }
            val offsetY = if (placement.above) y - maxHeight else y
            val button = anchor?.translate(-location)
            val profile = com.lladlam.melox.ui.glass.glassProfile()
            CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                Column(Modifier
                    .align(if (placement.above) androidx.compose.ui.AbsoluteAlignment.BottomLeft else androidx.compose.ui.AbsoluteAlignment.TopLeft)
                    .absoluteOffset(x = with(density) { placement.left.toDp() }, y = offsetY)
                    .width(with(density) { placement.width.toDp() })
                    .heightIn(max = with(density) { placement.height.toDp() })
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(placement.pivot, if (placement.above) 1f else 0f)
                        val t = appear.value
                        alpha = (t * 2f).coerceAtMost(1f)
                        val pulse = kotlin.math.sin(t * kotlin.math.PI.toFloat())
                        val startX = ((button?.width ?: 0f) / size.width.coerceAtLeast(1f)).coerceIn(.09f,.5f)
                        val startY = ((button?.height ?: 0f) / size.height.coerceAtLeast(1f)).coerceIn(.06f,.5f)
                        scaleX = startX + (1f - startX) * t + .10f * pulse
                        scaleY = startY + (1f - startY) * t
                        if (button != null) {
                            val edge = if (placement.above) button.bottom else button.top
                            translationY = (edge - placement.edge) * (1f - t)
                            translationX = (button.center.x - placement.left - placement.pivot * size.width) * (1f - t)
                        }
                    }
                    .clip(shape)
                    // Pre-RenderEffect devices cannot blur high-contrast cover text under this menu.
                    .then(if (android.os.Build.VERSION.SDK_INT < 31)
                        Modifier.background(colors.surface.copy(alpha = .86f)) else Modifier)
                    .meloXGlassSurface(shape, surfaceColor = colors.surface.copy(alpha = .40f + .42f * profile.opacity))
                    .pointerInput(Unit) { detectTapGestures { } },
                    content = content,
                )
            }
        }
    }
}

@Composable
internal fun PlayerMenuRow(
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: @Composable () -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontSize = 15.sp, lineHeight = 20.sp, color = ink.copy(alpha = if (enabled) 1f else .55f))
        icon()
    }
    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = ink.copy(alpha = .10f))
}
