package com.lladlam.melox.ui

import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

/**
 * 统一触感出口。
 *
 * 所有触感都先过 `MeloXSettingsRuntime.hapticFeedbackEnabled`，
 * 关掉「触感」开关后整层静默（与既有 Confirm/LongPress 反馈一致）。
 * 返回的是一个稳定 lambda（见 `remember`），可在手势回调里安全捕获。
 */
@Composable
fun meloXHaptic(): (HapticFeedbackType) -> Unit {
    // `LocalHapticFeedback.current` is a @Composable read and cannot live inside
    // the `remember` calculation lambda; read it first, then capture it.
    val haptic = LocalHapticFeedback.current
    return remember(haptic) {
        { type: HapticFeedbackType ->
            if (MeloXSettingsRuntime.hapticFeedbackEnabled) {
                haptic.performHapticFeedback(type)
            }
        }
    }
}

/** 选中/切换/落点：轻、短。tab 点击、翻页、手势落到目标都用它。 */
fun meloXSelectionHaptic(haptic: (HapticFeedbackType) -> Unit) =
    haptic(HapticFeedbackType.SegmentTick)

/**
 * **系统级**弹簧落定震动（2026-10-06）。
 *
 * ⚠⚠⚠ vivo（V2505A）的 `Vibrator` 系统服务**不可用**（`dumpsys vibrator` 空、
 *   `cmd vibrator` 报 "Can't find service"）⇒ `Vibrator.vibrate()` 静默失败。
 *   但 Compose 的 `performHapticFeedback` 在同一台设备上**能出震动**
 *   （tab 点击那处一直在用）。
 *
 * 走 View 层 `performHapticFeedback` —— 它经过 ROM 的兼容层，
 * vivo OriginOS 对 View 层反馈做了适配，对裸 `Vibrator` API 没做。
 *
 * @param type 触感类型，默认 `LongPress`（重、闷，适合播放器弹簧落定）。
 *   底栏 tab 展开/收缩可用 `Confirm`（中重、有"啪"的确认感，更像弹簧回弹）。
 *
 * 服从 `MeloXSettingsRuntime.hapticFeedbackEnabled`。
 */
@Composable
fun rememberSpringThump(
    type: HapticFeedbackType = HapticFeedbackType.LongPress,
): () -> Unit {
    val haptic = LocalHapticFeedback.current
    return remember(haptic, type) {
        {
            if (MeloXSettingsRuntime.hapticFeedbackEnabled) {
                haptic.performHapticFeedback(type)
            }
        }
    }
}

/** A single tick for a deliberate drag past an edge. Never vibrate during a fling or rebound. */
@Composable
fun Modifier.meloXEdgeOverscrollHaptic(
    listState: LazyListState,
    minDeltaPx: Float = 1f,
    gestureGapMs: Long = 250L,
): Modifier {
    val haptic = meloXHaptic()
    val connection = remember(listState, minDeltaPx, gestureGapMs, haptic) {
        object : NestedScrollConnection {
            private var fired = false
            private var lastTick = -1L
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput || fired) return Offset.Zero
                val top = available.y > minDeltaPx && !listState.canScrollBackward && listState.canScrollForward
                val bottom = available.y < -minDeltaPx && !listState.canScrollForward && listState.canScrollBackward
                if (top || bottom) {
                    fired = true
                    val now = SystemClock.uptimeMillis()
                    if (lastTick < 0 || now - lastTick >= gestureGapMs) {
                        lastTick = now
                        haptic(HapticFeedbackType.SegmentTick)
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                fired = false
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    return nestedScroll(connection)
}
