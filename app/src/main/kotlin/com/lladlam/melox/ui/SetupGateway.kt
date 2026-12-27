package com.lladlam.melox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lladlam.melox.ui.discovery.ServicePreparation
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** The home below this layer is real, so there is no bitmap hand-off at the end. */
@Composable
internal fun SetupGateway(
    preparing: Boolean,
    loadServices: Boolean,
    complete: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val app = LocalContext.current.applicationContext
    val reduced = MeloXSettingsRuntime.reduceMotion
    val progress = remember { Animatable(0f) }
    val path = remember { Path() }
    val completeNow by rememberUpdatedState(complete)
    var root by remember { mutableStateOf(Rect.Zero) }
    var button by remember { mutableStateOf(Rect.Zero) }
    val start = remember {
        Modifier.onGloballyPositioned { button = it.boundsInRoot() }
    }
    val tv = com.lladlam.melox.ui.layout.isLunoraTelevision()
    val outline = if (tv) MaterialTheme.colorScheme.onSurface else com.lladlam.melox.ui.theme.meloXAccent()
    val ink = if (tv) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.White
    val radius = if (tv) 17.dp else 42.dp
    val rect = if (preparing) button.translate(-root.topLeft) else Rect.Zero
    LaunchedEffect(preparing) {
        if (!preparing) return@LaunchedEffect
        // SharedLoad coalesces with the concurrently mounted homepage. A poor
        // connection must not trap the listener in setup or cancel the shared fetch.
        val work = if (loadServices) ServicePreparation.prepareLaunch(app) else null
        withFrameNanos { }
        withFrameNanos { }
        if (!reduced) delay(270)
        withTimeoutOrNull(1050L) { work?.join() }
        if (!reduced) progress.animateTo(1f, tween(510, easing = FastOutSlowInEasing))
        completeNow()
    }
    Box(Modifier.fillMaxSize().zIndex(100f).onPreviewKeyEvent { preparing }
        .onGloballyPositioned { root = it.boundsInRoot() }
        .drawWithContent {
            val p = progress.value
            if (!preparing || p <= 0f) {
                drawContent()
            } else if (p < 1f) {
                val visible = rect.intersect(Rect(0f, 0f, size.width, size.height))
                val from = if (!visible.isEmpty) visible else Rect(center, 1f)
                val end = Rect(0f, 0f, size.width, size.height)
                val bounds = androidx.compose.ui.geometry.lerp(from, end, p)
                val corner = (from.height * .5f).coerceAtMost(radius.toPx()) * (1f - p)
                path.reset()
                path.addRoundRect(RoundRect(bounds, CornerRadius(corner)))
                clipPath(path, ClipOp.Difference) { this@drawWithContent.drawContent() }
                drawPath(path, outline.copy(alpha = .48f * (1f - p)), style = Stroke(1.5.dp.toPx()))
            }
        }.background(MaterialTheme.colorScheme.background)) {
        Box(if (preparing) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize()) {
            content(start)
        }
        if (preparing) {
            BackHandler { }
            Box(Modifier.fillMaxSize().testTag("setup-preparing").pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }) {
                val density = LocalDensity.current
                val position = if (!rect.isEmpty) Modifier
                    .absoluteOffset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                    .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
                else Modifier.align(Alignment.Center).size(208.dp, 54.dp)
                Row(position.background(outline, RoundedCornerShape(radius)),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = ink, strokeWidth = 2.dp)
                    Text("播放器准备中", color = ink, fontSize = 16.sp, maxLines = 1)
                }
            }
        }
    }
}
