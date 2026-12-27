package com.lladlam.melox.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.settings.*
import kotlin.math.roundToInt

@Composable
internal fun recordStyle() = RecordStyle.parse(stringSetting(RECORD_STYLE))

// A shared transition can compose both surfaces at once. They must read the
// same clock, even if one of them has just been recreated on a reverse drag.
internal val LocalRecordPhase = staticCompositionLocalOf<FloatState?> { null }

@Composable
internal fun rememberPlaybackPhase(state: MeloXPlaybackUiState): FloatState {
    val spinning = state.hasMedia && !MeloXSettingsRuntime.reduceMotion &&
        MeloXSettingsRuntime.artworkMotionEnabled && recordStyle() != RecordStyle.Cover &&
        booleanSetting(RECORD_SPIN, true)
    return rememberRecordPhase(spinning, spinning && state.isPlaying)
}

@Composable
private fun rememberRecordPhase(enabled: Boolean, playing: Boolean): FloatState {
    val angle = remember { mutableFloatStateOf(0f) }
    val rotor = remember { RecordRotor() }
    if (enabled) {
        val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
        val visible = lifecycle.isAtLeast(Lifecycle.State.STARTED)
        val period = rememberSetting(RECORD_PERIOD) { MeloXSettingsPreferences.float(it, RECORD_PERIOD, 22f) }
        val intervalNs = when (LanyinMotionGlobal.tier) {
            LanyinMotionTier.High -> 15_000_000L
            LanyinMotionTier.Mid -> 30_000_000L
            LanyinMotionTier.Low -> 48_000_000L
        }
        LaunchedEffect(playing, visible, period, intervalNs) {
            if (!visible || (!playing && rotor.stopped)) return@LaunchedEffect
            var last = withFrameNanos { it }
            while (playing || !rotor.stopped) {
                val now = withFrameNanos { it }
                if (now - last < intervalNs) continue
                angle.floatValue = rotor.advance((now - last) / 1_000_000_000f, playing, period)
                last = now
            }
        }
    }
    return angle
}

/** Keep one artwork node and the same shared-element bounds for all materials.
 * Only the centre image rotates. The grooves and specular light stay in screen space. */
@Composable
internal fun RecordArtwork(
    url: String?,
    modifier: Modifier,
    playing: Boolean,
    model: Any? = url,
    style: RecordStyle = recordStyle(),
    reveal: Float = 1f,
    preview: Boolean = false,
    placeholder: androidx.compose.ui.graphics.painter.Painter? = null,
) {
    val motion = !MeloXSettingsRuntime.reduceMotion && MeloXSettingsRuntime.artworkMotionEnabled
    val duration = if (motion) 340 else 0
    val circle by animateFloatAsState(if (style == RecordStyle.Cover) 0f else 1f, tween(duration), label = "圆形封面")
    val label by animateFloatAsState(style.labelScale, tween(duration), label = "唱片标签")
    val weight = reveal.coerceIn(0f, 1f)
    val disc = circle * weight
    val scale = 1f + (label - 1f) * weight
    val spin = style != RecordStyle.Cover && motion && !preview && booleanSetting(RECORD_SPIN, true)
    val phase = animateFloatAsState(if (spin) 1f else 0f, tween(duration), label = "恢复封面方向")
    val angle = LocalRecordPhase.current ?: rememberRecordPhase(spin && disc >= 1f, playing)
    // Keep the same Artwork node mounted for every style. A late Coil result
    // or a reversal at the endpoints should not tear down a shared element.
    val mask = remember(disc) { RoundedCornerShape((disc * 50f).roundToInt().coerceIn(0, 50)) }
    val surface = if (disc > .001f) Modifier.graphicsLayer { shape = mask; clip = true }
        .recordFinish(style, disc, scale) else Modifier
    val turn = if (disc > .001f) Modifier.graphicsLayer {
        shape = mask
        clip = true
        scaleX = scale
        scaleY = scale
        rotationZ = recordRotation(angle.floatValue, disc * phase.value)
    } else Modifier
    Box(modifier.then(surface)) {
        Artwork(url = url, model = model, modifier = Modifier.fillMaxSize().then(turn), placeholder = placeholder)
    }
}

private fun Modifier.recordFinish(style: RecordStyle, disc: Float, scale: Float) = drawWithCache {
    val r = size.minDimension / 2f
    val metallic = style == RecordStyle.Disc
    val labelRadius = scale * r
    val shadow = if (metallic) Color(0xff8c929d) else Color(0xff101014)
    val base = Brush.radialGradient(listOf(shadow, if (metallic) Color(0xffe9ecf0) else Color(0xff232428), shadow),
        radius = r.coerceAtLeast(1f))
    val shine = if (metallic) Brush.sweepGradient(listOf(
        Color.White, Color(0xff98d9fa), Color(0xfff3c1f9), Color.White, Color(0xff9db1bf),
        Color(0xffa9ece3), Color(0xfffcdda0), Color(0xffa5bded), Color.White,
    )) else Brush.sweepGradient(
        0f to Color.Transparent, .12f to Color.White, .18f to Color.Transparent,
        .48f to Color.Transparent, .62f to Color.White, .72f to Color.Transparent, 1f to Color.Transparent,
    )
    val groove = Stroke(width = .38.dp.toPx().coerceAtLeast(.66f))
    val edge = Stroke(width = .85.dp.toPx())
    val steps = ((r - labelRadius) / 1.6.dp.toPx()).toInt().coerceIn(0, 40)
    onDrawWithContent {
        if (r <= 1f) return@onDrawWithContent
        if (labelRadius < r) {
            drawCircle(base, r, alpha = disc)
            for (i in 1 until steps) {
                val ring = labelRadius + (r - labelRadius)*i/steps
                drawCircle(Color.White.copy(alpha = (if (i % 5 == 0) .13f else .065f)*disc), ring, style = groove)
            }
            drawCircle(shine, r, alpha = (if (metallic) .66f else .18f)*disc)
        }
        drawContent()
        drawCircle(shine, labelRadius, alpha = (if (metallic) .13f else .06f)*disc)
        drawCircle(Color.White.copy(alpha = .26f*disc), (r-edge.width/2).coerceAtLeast(0f), style = edge)
        if (style != RecordStyle.Cover && style != RecordStyle.Picture) {
            drawCircle(Color.White.copy(alpha = .21f*disc), labelRadius, style = groove)
            val hub = if (metallic) .094f else .029f
            drawCircle(Color(0xff08090d), r*hub, alpha = disc)
            drawCircle(Color.White.copy(alpha = .5f*disc), r*hub, style = edge)
        }
    }
}
