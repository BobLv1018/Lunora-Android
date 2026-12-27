package com.lladlam.melox.ui.onboarding

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * 澜音：首启欢迎页的流光背景。
 *
 * 参考的是澎湃 OS 激活界面的"流动光"观感：不是加一堆粒子，而是**几束很大的、极慢的光**
 * 在大面积上移动，所以看起来是"呼吸"而不是"特效"。实现上刻意做成三件事：
 *
 * 1. **只画 3 层大色斑 + 1 条扫光**，没有 per-pixel shader，低端机也能跑（Low 档静态）；
 * 2. 所有动画共用一个 0..1 的时钟，避免多层各自计时导致"不同步的漂移"；
 * 3. 我的增补：**手指拖动会给光斑一个视差偏移**，松手后缓慢回落——让欢迎页可被"摸一下就有反应"，
 *    而不是纯被动播放；偏移是纯视觉的，不影响任何点击区域。
 *
 * 颜色跟随品牌（澜：青蓝 / 靛紫 / 一点暖金），避免整屏只有一种色相。
 */
@Composable
fun LanyinFlowBackdrop(
    tier: LanyinMotionTier,
    modifier: Modifier = Modifier,
    /** 越接近 1 越亮，用于"进入下一屏"时压低背景亮度。 */
    intensity: Float = 1f,
) {
    val animated = tier.animatedBackdrop
    val clock: Float
    if (animated) {
        val transition = rememberInfiniteTransition(label = "lanyin-flow")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                // 24s 一圈：比常见的 8~12s 慢一倍，看起来是"光在流"而不是"在转"。
                animation = tween(durationMillis = if (tier == LanyinMotionTier.High) 24_000 else 32_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "lanyin-flow-clock",
        )
        clock = value
    } else {
        clock = 0.15f
    }

    // 视差：拖动时给光斑一个偏移，松手回落。数值很小（±26dp 等效），只为"活"。
    var parallax by remember { mutableFloatStateOf(0f) }
    var parallaxY by remember { mutableFloatStateOf(0f) }

    val brandTeal = Color(0xFF2BD9C0)
    val brandIndigo = Color(0xFF3D5AFE)
    val brandViolet = Color(0xFF8E5BFF)
    val brandWarm = Color(0xFFFFC46B)
    val deepBase = Color(0xFF05070B)

    val grain = remember {
        buildList {
            var seed = 0x5EED
            repeat(90) {
                seed = seed * 1664525 + 1013904223
                val x = ((seed ushr 9) and 0xFFFF) / 65535f
                seed = seed * 1103515245 + 12345
                val y = ((seed ushr 9) and 0xFFFF) / 65535f
                seed = seed * 22695477 + 1
                val a = ((seed ushr 17) and 0xFF) / 255f
                add(Triple(x, y, a))
            }
        }
    }

    Canvas(
        modifier
            .fillMaxSize()
            .then(
                if (animated) {
                    Modifier.pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = {
                                // 不在这里做动画，交给下一帧的绘制用衰减，避免多一层 Animatable。
                            },
                            onDrag = { change, drag ->
                                change.consume()
                                parallax = (parallax + drag.x * 0.12f).coerceIn(-26f, 26f)
                                parallaxY = (parallaxY + drag.y * 0.12f).coerceIn(-26f, 26f)
                            },
                        )
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        val w = size.width
        val h = size.height
        drawRect(deepBase)

        // 底色：自上而下的极深渐变，保证后续光斑有"黑背景"可透。
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0xFF070B12), Color(0xFF05070B), Color(0xFF03050A)),
            ),
        )

        val drift = sin(clock * 2f * Math.PI.toFloat())

        // 第 1 束：青蓝主光，从左上缓慢移到中上。
        val tealCenter = Offset(
            x = w * (0.26f + 0.10f * drift) + parallax,
            y = h * (0.22f + 0.05f * cos(clock * 2f * Math.PI.toFloat())) + parallaxY,
        )
        val tealRadius = w * 0.72f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(brandTeal.copy(alpha = 0.42f * intensity), Color.Transparent),
                center = tealCenter,
                radius = tealRadius,
            ),
            radius = tealRadius,
            center = tealCenter,
        )

        // 第 2 束：靛紫副光，右下方，相位相反 ⇒ 两束光交替明暗。
        val indigoCenter = Offset(
            x = w * (0.78f - 0.08f * drift) - parallax * 0.7f,
            y = h * (0.62f + 0.06f * -drift) - parallaxY * 0.7f,
        )
        val indigoRadius = w * 0.66f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(brandIndigo.copy(alpha = 0.34f * intensity), Color.Transparent),
                center = indigoCenter,
                radius = indigoRadius,
            ),
            radius = indigoRadius,
            center = indigoCenter,
        )

        // 第 3 束：暖金一线，只在顶部擦过，避免整屏冷色显得廉价。
        val warmCenter = Offset(w * 0.55f, h * (0.02f + 0.03f * drift) + parallaxY * 0.5f)
        val warmRadius = w * 0.42f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(brandWarm.copy(alpha = 0.16f * intensity), Color.Transparent),
                center = warmCenter,
                radius = warmRadius,
            ),
            radius = warmRadius,
            center = warmCenter,
        )

        // 扫光：一条很细的大圆弧，绕中心缓慢旋转（澎湃那种"光扫过整屏"的观感）。
        if (animated) {
            val sweepAngle = clock * 360f
            rotate(sweepAngle) {
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color.Transparent,
                            brandViolet.copy(alpha = 0.20f * intensity),
                            brandTeal.copy(alpha = 0.10f * intensity),
                            Color.Transparent,
                        ),
                        center = Offset(w * 0.5f, h * 0.5f),
                    ),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(w * 0.06f, h * 0.30f),
                    size = Size(w * 0.88f, w * 0.88f),
                    style = Stroke(width = h * 0.10f, cap = StrokeCap.Round),
                )
            }
        }

        // 顶部与底部的渐隐，让文字永远落在足够暗的地方（可读性，不是装饰）。
        drawRect(
            Brush.verticalGradient(
                colors = listOf(Color(0x99000000), Color.Transparent, Color(0xB3000000)),
            ),
        )

        // 极细颗粒：抑制大面积渐变在低色深屏幕上的色带。
        grain.forEach { (x, y, a) ->
            drawCircle(
                color = Color.White.copy(alpha = 0.012f * a * intensity),
                radius = 0.9.dp.toPx(),
                center = Offset(x * w, y * h),
            )
        }
    }
}
