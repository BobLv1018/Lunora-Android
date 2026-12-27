package com.lladlam.melox.ui.glass.publicdemo

/* Port of AndroidLiquidGlass' public DampedDragAnimation helper (Apache-2.0). */

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

class PublicDampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float,
    val initialScale: Float,
    val pressedScale: Float,
    val onDragStarted: PublicDampedDragAnimation.(position: Offset) -> Unit = {},
    val onDragStopped: PublicDampedDragAnimation.() -> Unit = {},
    val onDragCancelled: PublicDampedDragAnimation.() -> Unit = {},
    val onTap: PublicDampedDragAnimation.(position: Offset) -> Unit = {},
    val onDrag: PublicDampedDragAnimation.(size: IntSize, dragAmount: Offset) -> Unit,
    val reduced: Boolean = false,
) {
    private val position = Animatable(initialValue, visibilityThreshold)
    private val pressure = Animatable(0f, .001f)
    private var follow: Job? = null
    private var press: Job? = null
    private var goal = initialValue
    private val dragDistance = mutableFloatStateOf(0f)
    val offset: Float get() = dragDistance.floatValue * pressProgress
    private var touching = false
    private val range = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1f)
    val value: Float get() = position.value.coerceIn(valueRange)
    val progress: Float get() = (value - valueRange.start) / range
    val targetValue: Float get() = goal
    val pressProgress: Float get() = pressure.value.coerceIn(0f, 1f)
    val scaleX: Float get() = initialScale + (pressedScale - initialScale) * pressProgress
    val scaleY: Float get() = initialScale + (pressedScale - initialScale) * pressProgress * .65f
    val velocity: Float get() = if (reduced) 0f else position.velocity / range

    // Only a horizontal drag past touch slop commits to a different slot. Detach,
    // vertical slop, a second pointer and cancellation all restore the selected tab.
    val modifier = Modifier.pointerInput(this) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.isConsumed) return@awaitEachGesture
            down.consume()
            dragDistance.floatValue = 0f
            touching = true
            val entry = goal
            var delta = Offset.Zero
            var moved = false
            var finished = false
            try {
                onDragStarted(down.position)
                setPressed(true)
                while (true) {
                    val c = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (c.id != down.id || c.isConsumed) break
                    val step = c.positionChange()
                    delta += step
                    dragDistance.floatValue = delta.x
                    if (abs(delta.y) > size.height + viewConfiguration.touchSlop) break
                    if (!moved && delta.getDistance() > viewConfiguration.touchSlop) {
                        if (abs(delta.y) > abs(delta.x)) break
                        moved = true
                        onDrag(size, delta)
                    } else if (moved && step.x != 0f) onDrag(size, step)
                    c.consume()
                    if (!c.pressed) {
                        finished = true
                        if (moved) onDragStopped() else onTap(down.position)
                        break
                    }
                }
            } finally {
                touching = false
                if (!finished) {
                    animateToValue(entry)
                    onDragCancelled()
                }
                setPressed(false)
            }
        }
    }

    private fun setPressed(held: Boolean) {
        press?.cancel()
        if (reduced) return
        press = animationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            pressure.animateTo(if (held) 1f else 0f, spring(if (held) .9f else .78f, if (held) 600f else 430f))
        }
    }

    private fun move(to: Float, direct: Boolean, bouncy: Boolean) {
        if (!to.isFinite()) return
        val next = to.coerceIn(valueRange)
        if (next == goal && !direct && !touching && follow?.isActive == true) return
        goal = next
        follow?.cancel()
        follow = animationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (direct || reduced) position.snapTo(next)
            else position.animateTo(next, spring(if (bouncy) .72f else .86f, 490f, visibilityThreshold))
        }
    }

    fun updateValue(value: Float) = move(value, true, false)
    fun animateToValue(value: Float) = move(value, false, false)
    fun animateToValueBouncy(value: Float) = move(value, false, true)
}
