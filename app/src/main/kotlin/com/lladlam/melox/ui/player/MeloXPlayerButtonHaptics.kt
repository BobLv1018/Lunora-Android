package com.lladlam.melox.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

/**
 * 播放器按钮触感反馈设置键（设置 → 外观 →「播放器按钮触感反馈」），默认开。
 */
const val PLAYER_HAPTIC_FEEDBACK_KEY = "player_haptic_feedback"

/**
 * 播放器按钮点击触感（2026-12 用户报障「播放器按钮没有触感」）。
 *
 * 三重门：
 *  1. 全局触感总开关 `general_haptic_feedback`（与工程既有 haptic 惯例一致，
 *     见 `ui/MeloXHaptics.kt` 的 `meloXHaptic()`）；
 *  2. 播放器专属开关 [PLAYER_HAPTIC_FEEDBACK_KEY]（默认开，设置 → 外观）；
 *  3. 动画档位：省电（Low）不触发（[LanyinMotionGlobal.tier] 的 `hapticsEnabled`）。
 *
 * 返回稳定 lambda，可在各播放器按钮的 onClick 里直接调用；
 * 专属开关在点击时实时读 SharedPreferences（进程内缓存，开销可忽略），
 * 设置页改完立即生效，无需重组同步。
 */
@Composable
fun rememberPlayerButtonHaptic(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    return remember(haptic, context) {
        {
            if (MeloXSettingsRuntime.hapticFeedbackEnabled &&
                LanyinMotionGlobal.tier.hapticsEnabled &&
                MeloXSettingsPreferences.boolean(context, PLAYER_HAPTIC_FEEDBACK_KEY, true)
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            }
        }
    }
}
