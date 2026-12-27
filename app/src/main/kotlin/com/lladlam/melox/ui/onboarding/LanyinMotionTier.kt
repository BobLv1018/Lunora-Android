package com.lladlam.melox.ui.onboarding

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 澜音：设备性能分级。
 *
 * 首次激活时测一次并持久化，之后可直接从设置里覆盖。分级的唯一用途是决定"首启向导与页面转场
 * 是否跑重动画"——低端机上跑玻璃折射 + 流光背景就是掉帧，用户不会觉得"精致"，只会觉得卡。
 *
 * 判定不看跑分数值，而看三件确定性的事：
 * 1. [ActivityManager.isLowRamDevice] / 真实物理内存（低端机通常 <= 3GB）；
 * 2. CPU 可用核心数、入门 SoC、应用堆预算和窗口像素开销；
 * 3. 首屏 90 帧真实耗时采样（jank 比例），这是唯一"实测"信号。
 *
 * 采样在 CompositionLocal 之外完成，避免把测量本身变成掉帧源。
 */
enum class LanyinMotionTier {
    /** 全量动画：共享元素一镜到底 460ms、流光背景、玻璃折射。 */
    High,

    /** 中间档：保留共享元素，时长 360ms，流光改慢速、折射降级。 */
    Mid,

    /** 低端：位移+缩放 270ms，关闭流光与折射（仍不是淡入淡出）。 */
    Low,
    ;

    /** 播放器展开/收起时长，数值与 MeloX 的五档时间线同源，避免两套时间观。 */
    val playerTransitionMillis: Int
        get() = when (this) {
            High -> 460
            Mid -> 360
            Low -> 270
        }

    val onboardingTransitionMillis: Int
        get() = when (this) {
            High -> 520
            Mid -> 420
            Low -> 300
        }

    /** 流光背景是否运行（Low 直接静态，省电省帧）。 */
    val animatedBackdrop: Boolean get() = this != Low

    /**
     * Low 档下液态玻璃整体回落**应用自带的毛玻璃**（与既有「毛玻璃」设置同一条
     * 渲染分支，只模糊、无折射——不是自创效果）。Mid 不改折射强度。
     */
    val frostedFallback: Boolean get() = this == Low

    /** 触感反馈是否可用：省电（Low）档不触发。 */
    val hapticsEnabled: Boolean get() = this != Low
}

/** 90 帧采样的结果，0f = 完美，1f = 每帧都超时。 */
@Stable
data class LanyinFrameSample(val jankRatio: Float, val averageMillis: Float, val frames: Int) {
    val reliable: Boolean get() = frames >= 45
}

object LanyinPerformance {
    /** 已持久化的档位；首次启动返回 null，调用方应先跑 [detectOnce]。 */
    fun storedTier(context: Context): LanyinMotionTier? {
        val raw = MeloXSettingsPreferences.string(context, MeloXSettingsPreferences.PREF_TIER, "")
        return raw.takeIf { it.isNotBlank() }?.let { runCatching { LanyinMotionTier.valueOf(it) }.getOrNull() }
    }

    fun isManual(context: Context): Boolean = MeloXSettingsPreferences.boolean(context, MeloXSettingsPreferences.PREF_TIER_MANUAL, false)

    fun store(context: Context, tier: LanyinMotionTier, manual: Boolean) {
        MeloXSettingsPreferences.persistMotionTier(context, tier.name, manual)
    }

    /** Activity recreation can cancel an in-flight benchmark. A manual choice
     * or another window's result must win, even during the first 90 frames. */
    @androidx.annotation.MainThread
    internal suspend fun detectOnce(context: Context): LanyinMotionTier {
        storedTier(context)?.let { return it }
        if (isManual(context)) return LanyinMotionGlobal.tier
        val sample = try {
            sampleFrames()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            null
        }
        currentCoroutineContext().ensureActive()
        storedTier(context)?.let { return it }
        if (isManual(context)) return LanyinMotionGlobal.tier
        return combine(context, sample).also {
            store(context, it, manual = false)
        }
    }

    /**
     * 静态判定：CPU、内存和显示负载。不联网、不读任何硬件标识符。
     */
    fun staticTier(context: Context): LanyinMotionTier {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val lowRamDevice = activityManager?.isLowRamDevice == true
        val totalRamMb = activityManager?.let { am ->
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            (info.totalMem / (1024L * 1024L)).toInt()
        } ?: 4096

        val display = context.resources.displayMetrics

        val soc = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else "")
            .lowercase()

        // 已知的入门级 SoC：内存可能够，但 GPU 顶不住整屏折射。命中即降到 Mid，
        // 但只有当内存也一般时才降到 Low（下面 already handled）。
        val entrySocMarkers = listOf("helio g", "mt676", "snapdragon 4", "sm4", "ums", "unisoc", "t3")
        val entrySoc = entrySocMarkers.any { marker -> soc.contains(marker) }

        return hardwareTier(
            totalRamMb, lowRamDevice, Runtime.getRuntime().availableProcessors(),
            activityManager?.memoryClass ?: 0, display.widthPixels.toLong() * display.heightPixels, entrySoc,
        )
    }

    internal fun hardwareTier(
        ramMb: Int, lowRam: Boolean, cores: Int, heapMb: Int, pixels: Long, entrySoc: Boolean,
    ): LanyinMotionTier {
        // Full-resolution backdrop layers scale with pixels, even on a low-density TV.
        val largeSurface = pixels >= 4_000_000L
        return when {
            lowRam || ramMb in 1..3072 || cores in 1..2 || heapMb in 1..128 -> LanyinMotionTier.Low
            largeSurface && (cores in 1..4 || heapMb in 1..192) -> LanyinMotionTier.Low
            entrySoc || cores < 6 || ramMb < 6144 || heapMb < 256 || pixels <= 0 -> LanyinMotionTier.Mid
            largeSurface && (ramMb < 8192 || heapMb < 384) -> LanyinMotionTier.Mid
            else -> LanyinMotionTier.High
        }
    }

    /**
     * 采样 [frameCount] 帧的真实耗时。必须在主线程调度（Choreographer），
     * 本身只记录时间戳，不做任何布局，开销可以忽略。
     */
    suspend fun sampleFrames(frameCount: Int = 90): LanyinFrameSample {
        val deltas = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val choreographer = Choreographer.getInstance()
            val collected = ArrayList<Long>(frameCount)
            val started = SystemClock.elapsedRealtime()
            var lastVsync = 0L
            lateinit var callback: Choreographer.FrameCallback
            callback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (!cont.isActive) return
                    if (lastVsync != 0L) collected += (frameTimeNanos - lastVsync) / 1_000_000
                    lastVsync = frameTimeNanos
                    if (collected.size >= frameCount || SystemClock.elapsedRealtime() - started > 6_000) {
                        if (cont.isActive) cont.resumeWith(Result.success(collected))
                    } else {
                        choreographer.postFrameCallback(this)
                    }
                }
            }
            choreographer.postFrameCallback(callback)
            // Cancellation can be delivered from an IO worker without a Looper.
            cont.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
        }
        if (deltas.isEmpty()) return LanyinFrameSample(0f, 0f, 0)
        val overBudget = deltas.count { it > 20L }
        return LanyinFrameSample(
            jankRatio = overBudget.toFloat() / deltas.size,
            averageMillis = deltas.average().toFloat(),
            frames = deltas.size,
        )
    }

    /** 静态判定 + 实测采样合并成最终档位。采样不可靠时只用静态判定。 */
    fun combine(context: Context, sample: LanyinFrameSample?): LanyinMotionTier {
        return refineTier(staticTier(context), sample)
    }

    internal fun refineTier(base: LanyinMotionTier, sample: LanyinFrameSample?): LanyinMotionTier {
        if (sample == null || !sample.reliable) return base
        return when {
            sample.jankRatio >= 0.35f -> LanyinMotionTier.Low
            sample.jankRatio >= 0.15f -> maxOf(base, LanyinMotionTier.Mid)
            // An idle first screen cannot establish spare CPU/GPU capacity.
            else -> base
        }
    }
}

/** 当前生效的档位。默认 Mid：宁可在第一次采样前保守一点。 */
val LocalLanyinMotionTier = compositionLocalOf { LanyinMotionTier.Mid }

/**
 * 全局档位快照：非组合上下文（动画 spec 等）从这里读。
 *
 * `MeloXApp` 启动时用 [LanyinPerformance.storedTier] 初始化一次；
 * 设置里手动改档位时同步更新。默认 Mid。
 *
 * ★ 2026-12：`tier` 改为 **Compose 快照状态**（`by mutableStateOf`）——
 *   所有在组合期读它的组合点（玻璃材质 / 流光背景 / 设置下拉 / 动画 spec）
 *   会在档位切换时自动重组，切换立即生效；非组合上下文照旧直接取值。
 */
object LanyinMotionGlobal {
    var tier: LanyinMotionTier by mutableStateOf(LanyinMotionTier.Mid)
}

/** 播放器/页面动画的时长缩放：低端档缩短总时长（帧数少、主线程压力小，观感更顺）。 */
val LanyinMotionTier.durationScale: Float
    get() = when (this) {
        LanyinMotionTier.High -> 1f
        LanyinMotionTier.Mid -> 0.85f
        LanyinMotionTier.Low -> 0.7f
    }

/** 便捷读取：当前档位下的播放器时长。 */
@Composable
fun lanyinPlayerDurationMillis(): Int = LocalLanyinMotionTier.current.playerTransitionMillis

@Composable
fun LanyinTierProvider(tier: LanyinMotionTier, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLanyinMotionTier provides tier, content = content)
}

/** 在向导里跑一次采样，结果回传；不阻塞 UI。 */
@Composable
fun rememberOnboardingTier(context: Context = LocalContext.current): LanyinMotionTier {
    var tier by remember { mutableStateOf(LanyinPerformance.storedTier(context) ?: LanyinMotionTier.Mid) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        tier = LanyinPerformance.detectOnce(context)
    }
    return tier
}
