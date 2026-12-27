package com.lladlam.melox.ui.onboarding

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 设置页「继续完成设置」横幅 → 重新进入首启流程的一次性事件通道。
 *
 * [request] 自增 [revisions]；MeloXApp 收集到非零值后把 `onboardingPage` 拨回 0
 * （重新走一遍欢迎页 → 外观 → 账号页 → 条款 → 云控的完整首启）。
 */
object OnboardingReentryBus {
    private val _revisions = MutableStateFlow(0L)

    /** 每次 request() 自增一次；0 表示从未请求。 */
    val revisions: StateFlow<Long> = _revisions.asStateFlow()

    fun consume(revision: Long): Boolean = revision > 0L && _revisions.compareAndSet(revision, 0L)

    fun request() {
        _revisions.value += 1L
    }
}
