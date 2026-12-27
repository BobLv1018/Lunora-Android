@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.lladlam.melox.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lladlam.melox.ui.animation.MeloXCardPressSpring
import com.lladlam.melox.ui.animation.MeloXContainerSourceEnter
import com.lladlam.melox.ui.animation.MeloXContainerSourceExit
import com.lladlam.melox.ui.animation.MeloXContainerTargetEnter
import com.lladlam.melox.ui.animation.MeloXContainerTargetExit
import com.lladlam.melox.ui.animation.MeloXMotion
import com.lladlam.melox.ui.animation.MeloXPageBoundsTransform
import com.lladlam.melox.ui.animation.MeloXPageEasing
import com.lladlam.melox.ui.animation.MeloXPageSpec
import com.lladlam.melox.ui.animation.folmeSpring
import com.lladlam.melox.ui.animation.meloXAuxBounceSpring
import com.lladlam.melox.ui.animation.meloXContainerCloseSpring
import com.lladlam.melox.ui.animation.meloXContainerOpenSpring
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import com.lladlam.melox.ui.layout.LocalMeloXListDetail
import com.lladlam.melox.ui.layout.currentPanePixels
import com.lladlam.melox.ui.layout.LocalMeloXInDetailPane
import com.lladlam.melox.ui.layout.MeloXAdaptiveDetail
import com.lladlam.melox.ui.layout.openMeloXDetailPage
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import com.lladlam.melox.ui.glass.finiteOrZero
import com.lladlam.melox.ui.player.LocalMeloXPlayerOrigin
import com.lladlam.melox.ui.player.LocalSongArtworkFlight
import com.lladlam.melox.ui.player.SongArtworkFlight
import com.lladlam.melox.ui.player.artworkArc
import com.lladlam.melox.ui.player.isSongPoster
import com.lladlam.melox.ui.player.songElementBounds
import com.lladlam.melox.ui.player.songArtworkOrigin
import com.lladlam.melox.ui.player.songArtworkKey
import com.lladlam.melox.ui.player.songContainerOrigin
import androidx.compose.ui.graphics.rememberGraphicsLayer
import com.lladlam.melox.ui.player.LocalMeloXPlayerTransition
import com.lladlam.melox.ui.player.MeloSmoothCornerShape
import com.lladlam.melox.ui.player.meloXPlayerSharedBoundsTransform
import com.lladlam.melox.ui.player.rememberMeloXDisplayCornerPx
import com.lladlam.melox.ui.player.sharedPlayerOriginArtworkKey
import com.lladlam.melox.ui.player.sharedPlayerShellKey
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.settings.MeloXThemeMode
import com.lladlam.melox.ui.theme.DarkColors
import com.lladlam.melox.ui.theme.LightColors
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalMeloXSharedTransitionScope = androidx.compose.runtime.compositionLocalOf<SharedTransitionScope?> { null }

val LocalAnimatedVisibilityScope = androidx.compose.runtime.compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Card/row exit hold duration: keeps the exiting source card in composition past the
 * 350ms morph window while visually finishing alpha fade at 350ms, so rapid back/return
 * always finds the live shared element without 1-frame layout jumps.
 */
internal const val MeloXCardExitHoldMillis = 1200

/**
 * Source card/row enter hold transition: keeps the returning card's `AnimatedVisibility`
 * transition active for the full [MeloXMotion.PageTransitionMillis] window (instead of
 * snapping in 0ms via `EnterTransition.None`), so Compose's `sharedBounds` ALWAYS finds
 * an active target and runs the full collapse morph back into the card even after staying
 * on the detail page past [MeloXCardExitHoldMillis].
 */
internal fun meloXCardEnterTransition(): EnterTransition =
    fadeIn(
        tween(
            durationMillis = MeloXMotion.PageTransitionMillis,
            easing = Easing { 1f },
        ),
    )

internal fun meloXCardExitTransition(): ExitTransition {
    val fadeWindowRatio = (MeloXMotion.PageTransitionMillis.toFloat() / MeloXCardExitHoldMillis)
        .coerceIn(0.1f, 1f)
    return fadeOut(
        tween(
            durationMillis = MeloXCardExitHoldMillis,
            easing = Easing { f ->
                FastOutSlowInEasing.transform((f / fadeWindowRatio).coerceAtMost(1f))
            },
        ),
    )
}

/**
 * 120fps Draw-Phase Container Transform 源坐标 + GPU 快照注册表（HyperOS Calendar `ActivityOptionsHelper.captureSnapshot` 口径）：
 * - 平时滚动/静止零开销，仅记录元素 Root 坐标与圆角；
 * - 手指按下的瞬间单次录制 GPU `GraphicsLayer` 快照（无 CPU `Bitmap` 读回，耗时 <0.2ms），
 *   供展开与完整收回动画在硬件裁剪圆角容器内做「源元素快照 ↔ 目标页面」双层无缝变形。
 */
internal data class MeloXMorphOriginSnapshot(
    val rectInRoot: Rect,
    val cornerRadiusPx: Float,
    val attached: Boolean = true,
    val updatedAtMs: Long = SystemClock.uptimeMillis(),
    val coordsRef: WeakReference<LayoutCoordinates>? = null,
    val visibleRectInRoot: Rect = rectInRoot,
    val viewportTop: (() -> Float)? = null,
    val snapshotLayer: GraphicsLayer? = null,
    val snapshotWidthPx: Float = 0f,
    val snapshotHeightPx: Float = 0f,
) {
    val hasValidSnapshot: Boolean
        get() = snapshotLayer != null && !snapshotLayer.isReleased && snapshotWidthPx > 1f && snapshotHeightPx > 1f
}

internal object MeloXMorphOriginRegistry {
    private const val MAX_SNAPSHOT_LAYERS = 8

    private class StoredSnapshotLayer(
        val layer: GraphicsLayer,
        val graphicsContext: GraphicsContext,
    )

    private val origins = ConcurrentHashMap<String, MeloXMorphOriginSnapshot>()
    private val snapshotLru = LinkedHashMap<String, StoredSnapshotLayer>(16, 0.75f, true)
    private val flightRefCounts = HashMap<String, Int>()
    private val retiredSnapshotLayers = HashMap<String, MutableList<StoredSnapshotLayer>>()

    /** Read only in Draw-phase `graphicsLayer` on origin elements — hides real card while morph container flies. */
    var activeFlightKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    @Volatile var lastTappedKey: String? = null
        private set
    @Volatile var lastTappedAtMs: Long = 0L
        private set

    fun beginFlight(key: String?) {
        if (key.isNullOrBlank()) return
        val next = (flightRefCounts[key] ?: 0) + 1
        flightRefCounts[key] = next
        if (next == 1) {
            activeFlightKeys = activeFlightKeys + key
        }
    }

    fun endFlight(key: String?) {
        if (key.isNullOrBlank()) return
        val cur = flightRefCounts[key] ?: return
        if (cur <= 1) {
            flightRefCounts.remove(key)
            activeFlightKeys = activeFlightKeys - key
            retiredSnapshotLayers.remove(key)?.forEach { releaseSnapshot(it) }
            val origin = origins[key]
            if (origin != null && !origin.attached && !origin.hasValidSnapshot && origins.remove(key, origin)) {
                MeloXContainerMorphRegistry.forgetSourceHeight(key)
            }
            trimSnapshotCache()
        } else {
            flightRefCounts[key] = cur - 1
        }
    }

    fun isInFlight(key: String?): Boolean {
        if (key.isNullOrBlank()) return false
        return key in activeFlightKeys
    }

    fun storeSnapshotLayer(
        key: String,
        layer: GraphicsLayer,
        graphicsContext: GraphicsContext,
        widthPx: Float,
        heightPx: Float,
    ) {
        if (key.isBlank() || widthPx <= 1f || heightPx <= 1f) {
            runCatching { graphicsContext.releaseGraphicsLayer(layer) }
            return
        }
        val previous = snapshotLru.put(key, StoredSnapshotLayer(layer, graphicsContext))
        if (previous != null && previous.layer !== layer) {
            if (isInFlight(key)) {
                retiredSnapshotLayers.getOrPut(key) { mutableListOf() }.add(previous)
            } else {
                releaseSnapshot(previous)
            }
        }
        origins.compute(key) { _, existing ->
            val base = existing ?: MeloXMorphOriginSnapshot(
                rectInRoot = Rect(0f, 0f, widthPx, heightPx),
                cornerRadiusPx = 36f,
                attached = true,
            )
            base.copy(
                snapshotLayer = layer,
                snapshotWidthPx = widthPx,
                snapshotHeightPx = heightPx,
                updatedAtMs = SystemClock.uptimeMillis(),
            )
        }
        trimSnapshotCache(keepKey = key)
    }

    private fun releaseSnapshot(snapshot: StoredSnapshotLayer) {
        runCatching { snapshot.graphicsContext.releaseGraphicsLayer(snapshot.layer) }
    }

    fun trimIdleLayers() = trimSnapshotCache(limit = 0)

    private fun trimSnapshotCache(keepKey: String? = null, limit: Int = MAX_SNAPSHOT_LAYERS) {
        if (snapshotLru.size > limit) {
            val iterator = snapshotLru.entries.iterator()
            while (snapshotLru.size > limit && iterator.hasNext()) {
                val entry = iterator.next()
                val candidateKey = entry.key
                if (candidateKey == keepKey || isInFlight(candidateKey)) continue
                iterator.remove()
            origins.computeIfPresent(candidateKey) { _, existing ->
                if (!existing.attached && existing.snapshotLayer === entry.value.layer) {
                    MeloXContainerMorphRegistry.forgetSourceHeight(candidateKey)
                    null
                } else if (existing.snapshotLayer === entry.value.layer) {
                        existing.copy(snapshotLayer = null, snapshotWidthPx = 0f, snapshotHeightPx = 0f)
                    } else {
                        existing
                    }
                }
                releaseSnapshot(entry.value)
            }
        }
    }

    // A coordinate handle stays live when a list scrolls. Resolving its clipped
    // and unclipped bounds walks the ancestor chain, so do it only on demand.
    fun recordCoordinates(
        key: String,
        coords: LayoutCoordinates,
        cornerRadiusPx: Float,
        viewportTop: () -> Float,
    ) {
        if (!coords.isAttached) return
        val existing = origins[key]
        if (existing != null && existing.coordsRef?.get() === coords && existing.cornerRadiusPx == cornerRadiusPx &&
            existing.viewportTop === viewportTop
        ) return
        origins[key] = (existing ?: MeloXMorphOriginSnapshot(Rect.Zero, cornerRadiusPx)).copy(
            cornerRadiusPx = cornerRadiusPx.coerceAtLeast(0f),
            coordsRef = WeakReference(coords),
            viewportTop = viewportTop,
            attached = true,
        )
    }

    private fun MeloXMorphOriginSnapshot.withCoordinates(
        coords: LayoutCoordinates,
        viewportTopInRoot: Float,
    ): MeloXMorphOriginSnapshot {
        val full = coords.findRootCoordinates().localBoundingBoxOf(coords, clipBounds = false)
        val clipped = coords.boundsInRoot()
        // Opaque sibling headers are outside the Compose ancestor clip chain.
        val visible = Rect(
            clipped.left,
            maxOf(clipped.top, viewportTopInRoot).coerceAtMost(clipped.bottom),
            clipped.right,
            clipped.bottom,
        )
        return copy(
            rectInRoot = full,
            visibleRectInRoot = visible,
            attached = true,
            updatedAtMs = SystemClock.uptimeMillis(),
        )
    }

    fun recordBounds(key: String, rectInRoot: Rect, cornerRadiusPx: Float) {
        if (rectInRoot.width > 1f && rectInRoot.height > 1f) {
            val existing = origins[key]
            origins[key] = MeloXMorphOriginSnapshot(
                rectInRoot = rectInRoot,
                cornerRadiusPx = cornerRadiusPx.coerceAtLeast(0f),
                attached = true,
                updatedAtMs = SystemClock.uptimeMillis(),
                coordsRef = existing?.coordsRef,
                viewportTop = existing?.viewportTop,
                snapshotLayer = existing?.snapshotLayer,
                snapshotWidthPx = existing?.snapshotWidthPx ?: 0f,
                snapshotHeightPx = existing?.snapshotHeightPx ?: 0f,
            )
            MeloXContainerMorphRegistry.recordSourceHeight(key, rectInRoot.height)
        }
    }

    fun markDetached(key: String, coordinates: LayoutCoordinates?) {
        if (coordinates == null) return
        val existing = origins[key] ?: return
        if (existing.coordsRef?.get() !== coordinates) return
        if (existing.hasValidSnapshot || isInFlight(key)) {
            origins[key] = existing.copy(attached = false, coordsRef = null, viewportTop = null)
        } else {
            origins.remove(key)
            MeloXContainerMorphRegistry.forgetSourceHeight(key)
        }
    }

    fun recordTap(key: String) {
        lastTappedKey = key
        lastTappedAtMs = SystemClock.uptimeMillis()
        // Immediately refresh live bounds on tap so scrollable lists never use stale pre-scroll rects.
        snapshot(key)
    }

    fun cancelTap(key: String) {
        if (lastTappedKey == key) {
            lastTappedKey = null
            lastTappedAtMs = 0L
        }
    }

    fun snapshot(key: String?): MeloXMorphOriginSnapshot? {
        if (key.isNullOrBlank()) return null
        val stored = origins[key] ?: return null
        val liveCoords = stored.coordsRef?.get()
        val current = if (liveCoords != null && liveCoords.isAttached) {
            val top = stored.viewportTop?.invoke() ?: Float.NEGATIVE_INFINITY
            try {
                stored.withCoordinates(liveCoords, top)
            } catch (_: IllegalStateException) {
                return null
            } catch (_: IllegalArgumentException) {
                return null
            }.also {
                origins[key] = it
                MeloXContainerMorphRegistry.recordSourceHeight(key, it.rectInRoot.height)
            }
        } else if (stored.coordsRef != null) return null else stored
        return current.takeIf {
            isUsableMorphRect(it.rectInRoot) && isUsableMorphRect(it.visibleRectInRoot)
        }
    }

    fun isAttached(key: String?): Boolean {
        if (key.isNullOrBlank()) return false
        val stored = origins[key] ?: return false
        return stored.attached && (stored.coordsRef?.let { it.get()?.isAttached == true } ?: true)
    }

    fun recentTappedKey(maxAgeMs: Long = 600L): String? {
        val key = lastTappedKey ?: return null
        return if (SystemClock.uptimeMillis() - lastTappedAtMs in 0L..maxAgeMs &&
            snapshot(key) != null) key else null
    }


}

/**
 * Blocks unconsumed scroll/fling deltas inside full-screen overlays from leaking
 * into underlying scrollable lists or collapsing/expanding parent chrome.
 */
private val MeloXOverlayNestedScrollBlocker = object : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = available

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity = available
}

/**
 * Hardware-accelerated rounded-rect clip shape for Android HWUI `RenderNode.setOutline`.
 * Using integer pixel bounds with a uniform corner radius maps directly to
 * `android.graphics.Outline.setRoundRect(...)` — 100% GPU shader clip with zero
 * arbitrary `Path` tessellation or stencil mask overhead.
 */
private data class MeloXMorphClipRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val radius: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = Outline.Rounded(
        RoundRect(
            left = left.toFloat(),
            top = top.toFloat(),
            right = right.toFloat(),
            bottom = bottom.toFloat(),
            cornerRadius = CornerRadius(radius, radius),
        ),
    )
}

internal class MeloXMorphHostState {
    var originKey: String? = null
    var fallbackCornerPx: Float = 0f
    var overlayRootOffset by mutableStateOf(Offset.Zero)
    var closing by mutableStateOf(false)
    var velocity = 0f
    var cachedOrigin by mutableStateOf<MeloXMorphOriginSnapshot?>(null)
        private set
    var explicitOriginKey: String? = null

    fun bindOrigin(key: String, cornerPx: Float) {
        if (key.isBlank() || (explicitOriginKey != null && key != explicitOriginKey)) return
        fallbackCornerPx = cornerPx
        if (originKey == key) return
        originKey = key
        cachedOrigin = null
    }

    /** Refresh source bounds and its current snapshot at the start of a flight. */
    fun captureLiveOrigin(allowRecentTap: Boolean) {
        if (originKey == null && allowRecentTap) {
            originKey = MeloXMorphOriginRegistry.recentTappedKey()
        }
        // A tapped source may detach while the new page is being created.
        // On return only live, visible coordinates can serve as a landing pad.
        val registry = MeloXMorphOriginRegistry
        cachedOrigin = registry.snapshot(originKey)?.takeIf {
            it.attached || (!closing && it.hasValidSnapshot && originKey == registry.recentTappedKey())
        }
    }

    fun finishExit() {
        originKey = null
        cachedOrigin = null
        velocity = 0f
    }

    fun resolveOrigin(fullWidth: Float, fullHeight: Float): MeloXMorphOriginSnapshot {
        cachedOrigin?.let { return it }
        // No live source (removed item, recycled row or an external deep link).
        // Fade in place without flying to an unrelated position in the list.
        val w = (fullWidth * .96f).coerceAtLeast(1f)
        val h = (fullHeight * .96f).coerceAtLeast(1f)
        val left = (fullWidth - w) * 0.5f + overlayRootOffset.x
        val top = (fullHeight - h) * .5f + overlayRootOffset.y
        return MeloXMorphOriginSnapshot(
            rectInRoot = Rect(left, top, left + w, top + h),
            cornerRadiusPx = fallbackCornerPx.coerceAtLeast(36f),
            attached = false,
        )
    }
}

internal val LocalMeloXMorphHostState = androidx.compose.runtime.compositionLocalOf<MeloXMorphHostState?> { null }
internal val LocalMeloXMorphSourceViewportTop =
    androidx.compose.runtime.compositionLocalOf<() -> Float> { { Float.NEGATIVE_INFINITY } }

internal fun isUsableMorphRect(bounds: Rect): Boolean =
    bounds.left.isFinite() && bounds.top.isFinite() && bounds.width.isFinite() && bounds.height.isFinite() &&
        bounds.width > 1f && bounds.height > 1f

private fun morphSmoothStep(value: Float, edge0: Float, edge1: Float): Float {
    val span = (edge1 - edge0).takeIf { it > 1e-5f } ?: return if (value >= edge1) 1f else 0f
    val t = ((value - edge0) / span).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * 共享容器源高度注册表（兼容既有调用点）。
 */
internal object MeloXContainerMorphRegistry {
    private val sourceHeightsPx = ConcurrentHashMap<String, Float>()

    fun recordSourceHeight(key: String, heightPx: Float) {
        if (heightPx > 1f) {
            sourceHeightsPx[key] = heightPx
        }
    }

    fun forgetSourceHeight(key: String) {
        sourceHeightsPx.remove(key)
    }

    fun sourceHeight(key: String): Float? = sourceHeightsPx[key]
}

/**
 * 共享封面图片请求构造器：强制对齐起始卡片与目标详情页的 Coil `memoryCacheKey` 与
 * `placeholderMemoryCacheKey`，并禁用 `crossfade`，消除一镜到底首帧白闪/闪烁。
 */
@Composable
internal fun meloXSharedArtworkRequest(
    url: String?,
    sharedKey: String? = null,
    sizePx: Int? = null,
): Any? {
    val context = LocalContext.current
    val resolvedKey = sharedKey?.takeIf { it.isNotBlank() } ?: url
    return remember(context, url, resolvedKey, sizePx) {
        if (url.isNullOrBlank()) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(url)
                .apply {
                    if (sizePx != null && sizePx > 0) {
                        size(sizePx)
                        precision(Precision.INEXACT)
                    }
                    if (!resolvedKey.isNullOrBlank()) {
                        memoryCacheKey(resolvedKey)
                        placeholderMemoryCacheKey(resolvedKey)
                    }
                }
                .crossfade(false)
                .build()
        }
    }
}

/**
 * HyperOS Calendar Folme 按压前导反馈：
 * 手指按下瞬间卡片轻盈微缩至 [pressedScale]（默认 0.965f），抬手/滑走立刻以 Folme 弹簧回弹；
 * 仅观察 `PointerEventPass.Initial` 不消费事件，绝不干扰 `clickable` 与 `LazyRow`/`HorizontalPager` 滑动。
 */
@Composable
fun Modifier.meloXCardPressScale(
    pressedScale: Float = 0.965f,
    enabled: Boolean = true,
): Modifier {
    if (!enabled || MeloXSettingsRuntime.reduceMotion) return this
    var pressed by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = MeloXCardPressSpring,
        label = "melox-card-press",
    )
    return this
        .pointerInput(enabled) {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Initial)
                    val start = down.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                    pressed = true
                    try {
                        while (pressed) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val touch = event.changes.firstOrNull { it.id == start.id } ?: break
                            // A drag must not repeatedly arm the press spring on every move.
                            if (!touch.pressed || touch.isConsumed ||
                                (touch.position - start.position).getDistance() > viewConfiguration.touchSlop) break
                        }
                    } finally {
                        pressed = false
                    }
                }
            }
        }
        .graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
        }
}

/**
 * 在共享容器展开期间按目标终态尺寸测量内部文本/标题，彻底杜绝容器拉宽时的逐帧折行抖动。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.meloXSkipToLookaheadSize(): Modifier {
    val sharedScope = LocalMeloXSharedTransitionScope.current ?: return this
    return with(sharedScope) {
        this@meloXSkipToLookaheadSize.skipToLookaheadSize()
    }
}

/**
 * 双向对称的连续圆角插值 `OverlayClip`（HyperOS Calendar 容器变换口径）：
 * - 在展开与收起两个方向均根据 [MeloXContainerMorphRegistry] 记录的源高度与当前屏高计算精确进度；
 * - 默认将全屏终态圆角对齐到手机真实物理屏幕圆角 `displayCornerPx`（如 32~46dp），
 *   使卡片展开至满屏边缘时自然贴合机身圆角，落定后自动交还无裁剪渲染（亮色页零黑角）。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun rememberMeloXContainerOverlayClip(
    sourceRadius: Dp,
    targetRadius: Dp = Dp.Unspecified,
    morphKey: String? = null,
): SharedTransitionScope.OverlayClip {
    val density = LocalDensity.current
    val displayCornerPx = rememberMeloXDisplayCornerPx()
    val screenHeightPx = currentPanePixels().height.coerceAtLeast(1).toFloat()
    val resolvedTargetRadiusPx = remember(targetRadius, displayCornerPx, density) {
        if (targetRadius == Dp.Unspecified) {
            displayCornerPx
        } else {
            with(density) { targetRadius.toPx() }.coerceAtLeast(0f)
        }
    }
    val sourceRadiusPx = remember(sourceRadius, density) {
        with(density) { sourceRadius.toPx() }.coerceAtLeast(0f)
    }
    return remember(morphKey, sourceRadiusPx, resolvedTargetRadiusPx, screenHeightPx) {
        object : SharedTransitionScope.OverlayClip {
            private var fallbackMinHeightPx = Float.MAX_VALUE

            override fun getClipPath(
                sharedContentState: SharedTransitionScope.SharedContentState,
                bounds: Rect,
                layoutDirection: LayoutDirection,
                density: Density,
            ): Path {
                val h = bounds.height.coerceAtLeast(1f)
                val recordedLow = morphKey?.let { MeloXContainerMorphRegistry.sourceHeight(it) }
                if (recordedLow == null && h < fallbackMinHeightPx && h < screenHeightPx * 0.72f) {
                    fallbackMinHeightPx = h
                }
                val low = (recordedLow ?: fallbackMinHeightPx.takeIf { it < screenHeightPx * 0.72f } ?: (screenHeightPx * 0.14f))
                    .coerceAtMost(screenHeightPx * 0.75f)
                val high = screenHeightPx
                val span = (high - low).coerceAtLeast(1f)
                val progress = ((h - low) / span).coerceIn(0f, 1f)
                val radiusPx = (sourceRadiusPx + (resolvedTargetRadiusPx - sourceRadiusPx) * progress)
                    .coerceIn(0f, minOf(bounds.width, bounds.height) * 0.5f)
                return Path().apply {
                    addRoundRect(RoundRect(rect = bounds, cornerRadius = CornerRadius(radiusPx)))
                }
            }
        }
    }
}

private const val MorphViewportRevealEnd = 0.42f

private data class MeloXMorphViewportClip(val bounds: Rect) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(bounds)
}

private fun GraphicsLayerScope.clipToMorphSourceViewport(
    source: MeloXMorphOriginSnapshot,
    offsetX: Float,
    offsetY: Float,
    progress: Float,
) {
    val full = source.rectInRoot
    val visible = source.visibleRectInRoot
    if (full == visible) {
        clip = false
        shape = RectangleShape
        return
    }

    val reveal = morphSmoothStep(progress, 0f, MorphViewportRevealEnd)
    // Keep the full snapshot at its original scale and reveal only its clipped edges.
    val left = if (visible.left > full.left + 0.5f) (visible.left - offsetX) * (1f - reveal) else 0f
    val top = if (visible.top > full.top + 0.5f) (visible.top - offsetY) * (1f - reveal) else 0f
    val right = if (visible.right < full.right - 0.5f) {
        size.width - (size.width - visible.right + offsetX) * (1f - reveal)
    } else size.width
    val bottom = if (visible.bottom < full.bottom - 0.5f) {
        size.height - (size.height - visible.bottom + offsetY) * (1f - reveal)
    } else size.height
    clip = true
    shape = MeloXMorphViewportClip(Rect(left, top, right, bottom))
}

/**
 * Draws the recorded GPU `GraphicsLayer` snapshot of the tapped card/row inside the hardware-clipped
 * morph container (HyperOS Calendar `ActivityOptionsHelper.captureSnapshot` + `MaterialContainerTransform`
 * dual-layer cross-morph).
 * - Square / portrait cards (`aspect <= 1.65f`): uniform cover scale (zero artwork/face distortion).
 * - Wide horizontal rows / buttons (`aspect > 1.65f`): theme surface fill + width-matched uniform scale
 *   centered vertically (zero vertical stretching, exact 1:1 pixel match at `p = 0`).
 */
private fun DrawScope.drawMorphSourceSnapshot(
    snapshot: MeloXMorphOriginSnapshot,
    curLeft: Float,
    curTop: Float,
    curW: Float,
    curH: Float,
    backdropColor: Color,
    progress: Float,
    headerReveal: Boolean = false,
) {
    val layer = snapshot.snapshotLayer
    val srcW = snapshot.snapshotWidthPx
    val srcH = snapshot.snapshotHeightPx
    if (layer == null || layer.isReleased || srcW <= 1f || srcH <= 1f) return
    val srcAspect = srcW / srcH
    // For wide horizontal rows (which often have transparent backgrounds over the page),
    // paint the page backdrop color behind the 1:1 width-matched snapshot so nothing bleeds through.
    // For square/portrait cards, the cover-scaled GPU layer already fills 100% of the container.
    if (headerReveal || srcAspect > 1.65f || progress > .055f) {
        drawRect(
            color = backdropColor.copy(alpha = backdropColor.alpha * morphSmoothStep(progress, .055f, .20f)),
            topLeft = Offset(curLeft, curTop),
            size = Size(curW, curH),
        )
    }
    val drawScale = if (headerReveal) 1f + progress * .16f else if (srcAspect <= 1.65f) {
        maxOf(curW / srcW, curH / srcH)
    } else {
        curW / srcW
    }.coerceAtLeast(0.01f)
    val drawW = srcW * drawScale
    val drawH = srcH * drawScale
    val tx = curLeft + (curW - drawW) * 0.5f
    val ty = curTop + (curH - drawH) * 0.5f
    // Snapshots contain the original caption. Fade the snapshot in a local
    // layer so its opacity is never retained by the shared cached RenderNode.
    val ink = morphOriginInk(progress)
    if (ink <= 0f) return
    val canvas = drawContext.canvas
    val fade = ink < 1f
    if (fade) canvas.saveLayer(Rect(curLeft, curTop, curLeft + curW, curTop + curH),
        androidx.compose.ui.graphics.Paint().apply { alpha = ink })
    try {
        translate(left = tx, top = ty) {
            scale(scaleX = drawScale, scaleY = drawScale, pivot = Offset.Zero) {
                drawLayer(layer)
            }
        }
    } finally {
        if (fade) canvas.restore()
    }
}

/**
 * Origin tracker shared by [meloXMorphOrigin] and
 * [meloXContainerTransform] (`isSource = true`):
 * 1. Idle/scrolling: ZERO `GraphicsLayer` allocation, ZERO offscreen cost (`drawWithContent` just runs `drawContent()`).
 * 2. Fresh finger press-down (`PointerEventPass.Initial`): triggers a 1-shot unscaled GPU `GraphicsLayer.record`
 *    (<0.2ms on GPU, zero CPU readback) BEFORE `onClick` fires.
 * 3. While the morph container for [key] is in flight, hides the real underlying card via pure RenderNode `alpha = 0f`
 *    so there is never a duplicate card underneath, then restores `alpha = 1f` on the exact landing frame.
 */
@Composable
private fun Modifier.meloXOriginTracker(
    key: String,
    cornerPx: Float,
    applyPressScale: Boolean,
    pressScale: Float = 0.965f,
): Modifier {
    val graphicsContext = LocalGraphicsContext.current
    val viewportTop = LocalMeloXMorphSourceViewportTop.current
    val latestCoords = remember(key) { arrayOfNulls<LayoutCoordinates>(1) }
    var captureRequestToken by remember(key) { mutableIntStateOf(0) }
    val lastCapturedToken = remember(key) { intArrayOf(0) }
    val flying = remember(key) { derivedStateOf { MeloXMorphOriginRegistry.isInFlight(key) } }

    DisposableEffect(key) {
        onDispose {
            MeloXMorphOriginRegistry.markDetached(key, latestCoords[0])
            latestCoords[0] = null
        }
    }

    return this
        .onPlaced { coords ->
            latestCoords[0] = coords
            MeloXMorphOriginRegistry.recordCoordinates(key, coords, cornerPx, viewportTop)
        }
        .pointerInput(key, cornerPx) {
            awaitPointerEventScope {
                var wasPressed = false
                var down = Offset.Zero
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val anyPressed = event.changes.any { it.pressed }
                    if (anyPressed && !wasPressed) {
                        down = event.changes.first().position
                        MeloXMorphOriginRegistry.recordTap(key)
                        if (!MeloXMorphOriginRegistry.isInFlight(key)) {
                            captureRequestToken++
                        }
                    }
                    if ((wasPressed || anyPressed) && (event.changes.size != 1 ||
                            (event.changes.first().position - down).getDistance() > viewConfiguration.touchSlop)) {
                        MeloXMorphOriginRegistry.cancelTap(key)
                    }
                    wasPressed = anyPressed
                }
            }
        }
        .graphicsLayer {
            alpha = if (flying.value) 0f else 1f
        }
        .then(
            if (applyPressScale) Modifier.meloXCardPressScale(pressedScale = pressScale) else Modifier,
        )
        .drawWithContent {
            val token = captureRequestToken
            if (token != lastCapturedToken[0]) {
                lastCapturedToken[0] = token
                val w = size.width.roundToInt()
                val h = size.height.roundToInt()
                if (w > 1 && h > 1) {
                    val layer = runCatching { graphicsContext.createGraphicsLayer() }.getOrNull()
                    val recorded = layer != null && runCatching {
                        // Use DrawScope.record so drawContent targets the snapshot layer.
                        layer.record(size = IntSize(w, h)) { this@drawWithContent.drawContent() }
                    }.isSuccess
                    if (layer != null && recorded) {
                        MeloXMorphOriginRegistry.storeSnapshotLayer(
                            key = key,
                            layer = layer,
                            graphicsContext = graphicsContext,
                            widthPx = size.width,
                            heightPx = size.height,
                        )
                        drawLayer(layer)
                        return@drawWithContent
                    }
                    if (layer != null) runCatching { graphicsContext.releaseGraphicsLayer(layer) }
                }
            }
            drawContent()
        }
}

/** The full card/row and its artwork share a clock but have separate bounds. */
@Composable
internal fun MeloXSongOriginContainer(
    originId: String,
    sourceCornerRadius: Dp = 6.dp,
    sourceBackground: Color = MaterialTheme.colorScheme.background,
    modifier: Modifier = Modifier,
    content: @Composable (artworkModifier: Modifier) -> Unit,
) {
    Box(modifier.meloXCardPressScale().songContainerOrigin(originId, sourceCornerRadius, sourceBackground)) {
        content(Modifier.songArtworkOrigin(originId, sourceCornerRadius))
    }
}

/**
 * Zero-allocation Draw-Phase `ArcBelow` curved container geometry calculator shared by
 * [MeloXInlinePage] and [MeloXSongOriginPlayerHost].
 *
 * Writes 7 floats into [out]:
 * `[0]=curLeft, [1]=curTop, [2]=curRight, [3]=curBottom, [4]=contentScale, [5]=contentTx, [6]=contentTy`.
 *
 * Combines:
 * 1. **ArcBelow curved center trajectory**: downward + outward perpendicular Bezier bow so cards
 *    sweep cleanly along an organic curve instead of moving on a straight chord.
 * 2. **Asymmetric width-leads-height unfolding**: container blossoms organically rather than scaling
 *    like a rigid rectangle.
 * 3. **Unclamped spring overshoot**: preserves `rawP > 1f` (elastic landing bounce on open) and
 *    `rawP < 0f` (subtle settle compression on close).
 */
internal fun computeArcBelowMorphGeometry(
    srcLeft: Float,
    srcTop: Float,
    srcRight: Float,
    srcBottom: Float,
    dstLeft: Float,
    dstTop: Float,
    dstRight: Float,
    dstBottom: Float,
    canvasW: Float,
    canvasH: Float,
    rawP: Float,
    out: FloatArray,
    artworkFocusFraction: Float = 0f,
    headerReveal: Boolean = false,
) {
    val p = rawP.coerceIn(0f, 1f)
    if (headerReveal) {
        // Header buttons expand in place horizontally, then uncover the list below.
        // Keep the field and results near their final size instead of zooming the icon.
        val x = 1f - (1f - p) * (1f - p)
        val y = p * p * (2f - p)
        out[0] = srcLeft + (dstLeft - srcLeft) * x
        out[1] = srcTop + (dstTop - srcTop) * p
        out[2] = srcRight + (dstRight - srcRight) * x
        out[3] = srcBottom + (dstBottom - srcBottom) * y
        out[4] = (dstRight - dstLeft) / canvasW.coerceAtLeast(1f)
        out[5] = dstLeft
        out[6] = dstTop + (srcBottom - srcTop) * .28f * (1f - p)
        return
    }
    val overshoot = rawP - p
    val arcBell = 4f * p * (1f - p)

    val srcW = (srcRight - srcLeft).coerceAtLeast(1f)
    val srcH = (srcBottom - srcTop).coerceAtLeast(1f)
    val dstW = (dstRight - dstLeft).coerceAtLeast(1f)
    val dstH = (dstBottom - dstTop).coerceAtLeast(1f)

    val srcCx = (srcLeft + srcRight) * 0.5f
    val srcCy = (srcTop + srcBottom) * 0.5f
    val dstCx = (dstLeft + dstRight) * 0.5f
    val dstCy = (dstTop + dstBottom) * 0.5f

    val dx = dstCx - srcCx
    val dy = dstCy - srcCy
    val dist = hypot(dx, dy)

    // ArcBelow normal bow: curves gracefully downward (+Y) and laterally outward along
    // the lower arc tangent when the tapped card is off horizontal center, while staying
    // strictly inside the [src ∪ dst] envelope so expanding pages NEVER slam off-edge.
    val lateralWeight = (dx / (canvasW * 0.22f).coerceAtLeast(1f)).coerceIn(-1f, 1f)
    val arcX = (-dy * 0.14f * lateralWeight * arcBell).coerceIn(-canvasW * 0.10f, canvasW * 0.10f)
    val arcY = ((abs(dx) * 0.18f + dist * 0.08f).coerceAtMost(canvasH * 0.065f)) * arcBell

    // Organic asymmetric unfolding: width opens slightly ahead of height.
    val pW = (p + 0.07f * arcBell).coerceIn(0f, 1f)
    val pH = (p - 0.04f * arcBell).coerceIn(0f, 1f)

    val curW = (srcW + (dstW - srcW) * pW).coerceAtLeast(1f)
    val curH = (srcH + (dstH - srcH) * pH).coerceAtLeast(1f)
    val rawCx = srcCx + dx * p + arcX
    val rawCy = srcCy + dy * p + arcY

    val minL = minOf(srcLeft, dstLeft)
    val maxR = maxOf(srcRight, dstRight)
    val minT = minOf(srcTop, dstTop)
    val maxB = maxOf(srcBottom, dstBottom)
    val curLeft = (rawCx - curW * 0.5f).coerceIn(minL, (maxR - curW).coerceAtLeast(minL))
    val curTop = (rawCy - curH * 0.5f).coerceIn(minT, (maxB - curH).coerceAtLeast(minT))
    val curRight = curLeft + curW
    val curBottom = curTop + curH
    val curCy = (curTop + curBottom) * 0.5f

    val baseWidthScale = (srcW / canvasW.coerceAtLeast(1f)).coerceIn(0.32f, 1f)
    val fullScale = (dstW / canvasW.coerceAtLeast(1f)).coerceIn(0.5f, 1f)
    val openOvershootBoost = if (overshoot > 0f) (overshoot * 0.22f).coerceAtMost(0.025f) else 0f
    val contentScale = (baseWidthScale + (fullScale - baseWidthScale) * pW + openOvershootBoost)
        .coerceAtLeast(0.01f)

    val scaledW = canvasW * contentScale
    val scaledH = canvasH * contentScale
    val contentTx = curLeft + (curW - scaledW) * 0.5f
    // For Full Player (`artworkFocusFraction > 0f`), smoothly frame the album artwork region
    // inside the shrinking rounded container instead of cropping to the dark top grabber bar.
    val topAlignedTy = if (openOvershootBoost > 0f) {
        curTop - (scaledH - curH).coerceAtLeast(0f) * 0.5f
    } else {
        curTop
    }
    val contentTy = if (artworkFocusFraction > 0f && p < 1f) {
        val artworkCenteredTy = curCy - scaledH * artworkFocusFraction
        artworkCenteredTy + (topAlignedTy - artworkCenteredTy) * p
    } else {
        topAlignedTy
    }

    out[0] = curLeft
    out[1] = curTop
    out[2] = curRight
    out[3] = curBottom
    out[4] = contentScale
    out[5] = contentTx
    out[6] = contentTy
}

/** Independently transform the player shell and the cover above its clipping layer. */
/** Pair the exact registered key with its release. Reading a delegated animation
 * flag again from onDispose can observe the next frame and leak the old flight. */
@Composable
private fun RegisterMorphFlight(key: String?) {
    DisposableEffect(key) {
        MeloXMorphOriginRegistry.beginFlight(key)
        onDispose { MeloXMorphOriginRegistry.endFlight(key) }
    }
}

@Composable
internal fun MeloXSongOriginPlayerHost(
    originId: String?,
    progress: () -> Float,
    isRunning: () -> Boolean,
    closing: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Both routes share the same content node so a lost source cannot dispose a live drag.
    val owner = checkNotNull(LocalMeloXPlayerOrigin.current)
    val destination = rememberGraphicsLayer()
    val flight = remember(originId, destination) { SongArtworkFlight(destination, owner, originId.orEmpty()) }
    val displayCornerPx = rememberMeloXDisplayCornerPx()
    val clipGeomOut = remember { FloatArray(7) }
    val innerGeomOut = remember { FloatArray(7) }
    val rootOffsetHolder = remember { floatArrayOf(0f, 0f) }
    val elementGeomOut = remember { FloatArray(7) }
    val closingNow = closing()
    // Freeze both origins together per direction, including any scroll since opening.
    val cachedOrigin = remember(originId, closingNow) { MeloXMorphOriginRegistry.snapshot(originId) }
    val artworkOrigin = remember(originId, closingNow) {
        originId?.let { MeloXMorphOriginRegistry.snapshot(songArtworkKey(it)) }
    }
    val poster = cachedOrigin != null && artworkOrigin != null &&
        isSongPoster(cachedOrigin.rectInRoot, artworkOrigin.rectInRoot)
    val surfaceFadeEnd = if (poster) .58f else .36f
    val inFlight by remember(originId, cachedOrigin, progress, closing, isRunning) {
        derivedStateOf {
            val rawP = progress().finiteOrZero()
            cachedOrigin != null && (closing() || isRunning() || rawP < 0.999f)
        }
    }

    // One flight suppresses both nested source draws until the landing frame.
    RegisterMorphFlight(if (inFlight) originId else null)

    fun geometry(origin: MeloXMorphOriginSnapshot, size: Size, progress: Float, out: FloatArray): MeloXMorphOriginSnapshot {
        val rect = origin.rectInRoot.translate(-rootOffsetHolder[0], -rootOffsetHolder[1])
        computeArcBelowMorphGeometry(
            rect.left, rect.top, rect.right, rect.bottom,
            0f, 0f, size.width, size.height,
            size.width, size.height, progress, out, artworkFocusFraction = if (poster) 0f else .24f,
        )
        return origin
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    val pos = coords.positionInRoot()
                    rootOffsetHolder[0] = pos.x
                    rootOffsetHolder[1] = pos.y
                }
            },
    ) {
        // Lightweight scrim behind the morphing container
        if (inFlight) Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val rawP = progress().finiteOrZero()
                    val p = rawP.coerceIn(0f, 1f)
                    val running = isRunning()
                    val settled = !running && !closing() && abs(rawP - 1f) < 0.002f
                    if (!settled && p > 0.002f) {
                        drawRect(Color.Black.copy(alpha = 0.28f * p))
                    }
                },
        )

        // Outer RenderNode: 100% opaque hardware Outline.Rounded clip throughout the entire flight
        Box(
            modifier = if (!inFlight || cachedOrigin == null) Modifier.fillMaxSize() else Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress().finiteOrZero().coerceIn(0f, 1f)
                    if (p >= MorphViewportRevealEnd) {
                        clip = false
                        shape = RectangleShape
                    } else {
                        clipToMorphSourceViewport(
                            cachedOrigin,
                            rootOffsetHolder[0],
                            rootOffsetHolder[1],
                            p,
                        )
                    }
                }
                .graphicsLayer {
                    val rawP = progress().finiteOrZero()
                    val p = rawP.coerceIn(0f, 1f)
                    val running = isRunning()
                    val isClosingNow = closing()
                    val settled = !running && !isClosingNow && abs(rawP - 1f) < 0.002f
                    if (settled) {
                        clip = false
                        shape = RectangleShape
                        return@graphicsLayer
                    }
                    val snapshot = geometry(cachedOrigin, size, rawP, clipGeomOut)
                    val l = clipGeomOut[0].coerceIn(0f, size.width).roundToInt()
                    val t = clipGeomOut[1].coerceIn(0f, size.height).roundToInt()
                    val r = clipGeomOut[2].coerceIn(l + 1f, size.width.coerceAtLeast(l + 1f)).roundToInt()
                    val b = clipGeomOut[3].coerceIn(t + 1f, size.height.coerceAtLeast(t + 1f)).roundToInt()
                    val curW = (r - l).coerceAtLeast(1).toFloat()
                    val curH = (b - t).coerceAtLeast(1).toFloat()
                    val radiusT = p * p
                    val curRadius = (snapshot.cornerRadiusPx + (displayCornerPx - snapshot.cornerRadiusPx) * radiusT)
                        .coerceIn(0f, minOf(curW, curH) * 0.5f)
                        .roundToInt()
                        .toFloat()

                    clip = true
                    shape = MeloXMorphClipRect(l, t, r, b, curRadius)
                }
                .drawWithContent {
                    val p = progress().finiteOrZero().coerceIn(0f, 1f)
                    // Fade in the source surface under the player so adjacent rows don't
                    // show through the expanding clip. At rest the original pixels win.
                    if (owner.elementOwner == originId && p > 0f && p < surfaceFadeEnd) {
                        drawRect(owner.elementBackground, alpha = morphSmoothStep(p, 0f, .09f))
                    }
                    drawContent()
                    val layer = owner.element
                    if (p >= (if (poster) .34f else .20f) || owner.elementOwner != originId || layer.isReleased ||
                        layer.size.width <= 0 || layer.size.height <= 0
                    ) return@drawWithContent

                    val origin = geometry(cachedOrigin, size, p, elementGeomOut)
                    val shell = Rect(elementGeomOut[0], elementGeomOut[1], elementGeomOut[2], elementGeomOut[3])
                    val row = origin.rectInRoot.translate(-rootOffsetHolder[0], -rootOffsetHolder[1])
                    val cover = artworkOrigin?.rectInRoot?.translate(-rootOffsetHolder[0], -rootOffsetHolder[1])
                    val movingCover = cover?.let { artworkArc(it, flight.targetBounds() ?: it, p) }
                    val bounds = songElementBounds(row, shell, cover, movingCover)
                    val factor = bounds.width / layer.size.width
                    layer.alpha = if (poster) 1f - morphSmoothStep(p, .18f, .34f) else morphOriginInk(p)
                    translate(bounds.left, bounds.top) {
                        scale(factor, pivot = Offset.Zero) { drawLayer(layer) }
                    }
                },
        ) {
            // Transform the player below the independent cover.
            Box(
                modifier = if (!inFlight || cachedOrigin == null) Modifier.fillMaxSize() else Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val rawP = progress().finiteOrZero()
                        val p = rawP.coerceIn(0f, 1f)
                        val running = isRunning()
                        val isClosingNow = closing()
                        val settled = !running && !isClosingNow && abs(rawP - 1f) < 0.002f
                        if (settled) {
                            transformOrigin = TransformOrigin.Center
                            scaleX = 1f
                            scaleY = 1f
                            translationX = 0f
                            translationY = 0f
                            alpha = 1f
                            return@graphicsLayer
                        }
                        val captured = owner.elementOwner == originId && !owner.element.isReleased
                        alpha = morphSmoothStep(p, if (poster) .34f else if (captured) .20f else 0f, surfaceFadeEnd)
                        geometry(cachedOrigin, size, rawP, innerGeomOut)
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = innerGeomOut[4]
                        scaleY = innerGeomOut[4]
                        translationX = innerGeomOut[5]
                        translationY = minOf(innerGeomOut[6], innerGeomOut[1])
                    },
            ) {
                Box(Modifier.fillMaxSize().onGloballyPositioned { flight.container = it }) {
                    CompositionLocalProvider(LocalSongArtworkFlight provides if (inFlight && artworkOrigin != null) flight else null) {
                        content()
                    }
                }
            }
        }
        if (inFlight && artworkOrigin != null) {
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer {
                        clipToMorphSourceViewport(
                            artworkOrigin,
                            rootOffsetHolder[0], rootOffsetHolder[1], progress().coerceIn(0f, 1f),
                        )
                    }
                    .drawBehind {
                        val source = artworkOrigin.rectInRoot.translate(-rootOffsetHolder[0], -rootOffsetHolder[1])
                        flight.draw(this, source, artworkOrigin.cornerRadiusPx, progress().finiteOrZero())
                    },
            )
        }
    }
}

/**
 * Lightweight universal origin tagger for ANY clickable button / card / row that opens an inline page.
 * Captures live [LayoutCoordinates] + 1-shot GPU snapshot on press-down so scrollable lists
 * (`LazyColumn` / `LazyRow` / `HorizontalPager` / `verticalScroll`) always morph seamlessly from
 * and back into the EXACT real-time card/row.
 */
@Composable
fun Modifier.meloXMorphOrigin(
    key: String,
    sourceCornerRadius: Dp = 14.dp,
    pressScale: Float = 0.965f,
): Modifier {
    val density = LocalDensity.current
    val cornerPx = remember(sourceCornerRadius, density) { with(density) { sourceCornerRadius.toPx() } }
    return this.meloXOriginTracker(
        key = key,
        cornerPx = cornerPx,
        applyPressScale = true,
        pressScale = pressScale,
    )
}

/**
 * Unified 120fps Draw-Phase Container Transform (`meloXContainerTransform`):
 * - `isSource = true`: records live [LayoutCoordinates] + 1-shot GPU snapshot into [MeloXMorphOriginRegistry]
 *   with zero Lookahead / `SharedTransitionLayout` overhead while scrolling.
 * - `isSource = false`: binds the clicked element's `key` + corner radius directly into the
 *   enclosing [MeloXInterruptiblePage] GPU morph host so the entire destination screen expands
 *   visibly out of the clicked element and collapses straight back into it at locked 120fps.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.meloXContainerTransform(
    key: String,
    sourceCornerRadius: Dp = 14.dp,
    targetCornerRadius: Dp = Dp.Unspecified,
    isSource: Boolean = false,
    sharedTransitionScope: SharedTransitionScope? = LocalMeloXSharedTransitionScope.current,
    animatedVisibilityScope: AnimatedVisibilityScope? = LocalAnimatedVisibilityScope.current,
): Modifier {
    if (LocalMeloXListDetail.current) return this
    val density = LocalDensity.current
    val cornerPx = remember(sourceCornerRadius, density) { with(density) { sourceCornerRadius.toPx() } }
    return if (isSource) {
        this.meloXOriginTracker(
            key = key,
            cornerPx = cornerPx,
            applyPressScale = false,
        )
    } else {
        val hostState = LocalMeloXMorphHostState.current
        hostState?.bindOrigin(key, cornerPx)
        this
    }
}

/**
 * Keep list items immediately crisp during container morph without spawning 6 concurrent
 * per-item Animatable coroutines mid-flight that compete with the 120fps container spring.
 */
@Composable
fun Modifier.meloXStaggeredEntrance(
    index: Int,
    visible: Boolean = true,
    stepDelayMs: Int = 32,
): Modifier = this

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
fun MeloXSharedTransitionHost(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.animation.SharedTransitionScope.() -> Unit,
) {
    val existing = LocalMeloXSharedTransitionScope.current
    if (existing != null) {
        existing.content()
    } else {
        androidx.compose.animation.SharedTransitionLayout(modifier = modifier) {
            androidx.compose.runtime.CompositionLocalProvider(LocalMeloXSharedTransitionScope provides this) {
                content()
            }
        }
    }
}

/**
 * **所有「自右侧推入 / 退回」页面的公共几何**：水平位移 + 0.92 缩放 + **系统屏幕圆角**。
 *
 * 原先是每个页面各写一段内联 `graphicsLayer { translationX / scale / transformOrigin }`
 * （设置详情、搜索子页、搜索详情、首页详情、播客详情，共 5 处），**全都只做位移和缩放、
 * 没有形状** —— 页面在半路是一条直角边横切过屏幕（用户报障「pop 和 push 页面是直角，
 * 没有读取系统屏幕圆角」）。集中到一处后不会再各改各的。
 *
 * ### 圆角取值
 * 用 [rememberMeloXDisplayCornerPx]（= 系统屏幕圆角真值，iQOO 15 = 184px = 46dp），
 * **与播放页下沉背板、播放器外壳共用同一个值**（这是既有约定：同一屏里两个圆角差一点点
 * 就肉眼对不上）。⚠ **全程不收半径** —— 不要再按「与屏幕圆角同心」去缩（2026-09-28 那版
 * 184→105px 已被用户否掉）。
 *
 * 形状用 [MeloSmoothCornerShape]（Lamé 超椭圆、连续曲率）而不是正圆弧：正圆弧曲率在直边
 * 处跳变，肉眼读成「生硬」。与播放页背板同一个 shape，两者不会在屏幕上读成两种角。
 * `scaleX/scaleY` 传进去做**分轴补偿**，保证缩放之后**可见**半径仍是 displayCornerPx。
 *
 * ### ⚠⚠ `clip` 只在「有动画进程」时开（2026-10-03 改）
 * 旧实现是 `clip = true` **恒开**，理由是「静止时页面铺满全屏，裁掉的正好落在物理屏幕圆角
 * 外侧（系统本就遮住那块），观感零变化」。**这个前提不成立**：它要求「ROM 实际遮罩半径 ==
 * 上报半径」且形状一致，实测真机不是 —— 页面四角会被切出一条**看得见**的屏幕圆角缺口，
 * 缺口露出的是窗口底色/黑背板 ⇒ **亮色页面（如歌单详情）四角发黑**，正是用户报障
 * 「在某些界面，比如歌单，**应该表现为直角（没有任何动画进程）**，但是异常表现为了屏幕圆角」。
 *
 * 而这条裁剪在静止时**根本不需要** —— 它唯一的用途是「页面半露在屏上时，让露出来的那条边
 * 读成系统圆角」（2026-09-28 用户口径「pop 和 push 页面是直角，没有读取系统屏幕圆角」
 * 指的是**动画中**那条边，见 [MeloXInterruptiblePage]）。⇒ 判据 = **有动画进程才裁**：
 * - 容器还在推入 / 退回（调用方给的 `settled == false`）⇒ 裁；
 * - 跟手退回 `p > 0`（页面确实在位移 / 缩小）⇒ 裁；
 * - **静止（已 settle 且 `p == 0`）⇒ 不裁**，页面四角就是直角。
 *
 * ⚠ 跟手退回的位移是**逐帧长出来**的，拖动刚开始时进度还很小 —— 「跟手」这一条必须挂在
 *   `p > 0` 上（哪怕 p 只有 0.001），否则页面左边缘会以直角横切过屏幕。
 *
 * ⚠ 整页推入/退回的位移**不在这里** —— 已交给 [MeloXInterruptiblePage] 里的 `AnimatedContent`
 *   （`slideIntoContainer` / `slideOutOfContainer`）。本修饰符现在只负责**预测式返回手势**
 *   那一条通道（带 0.92 缩放的跟手位移），叠加在 `AnimatedContent` 的内容**内部**；
 *   但**裁剪**要同时覆盖「容器推入/退回中」这一段（那一段 `p` 恒为 0）。
 *
 * @param progress 跟手退回的进度 0→1（只有预测式返回会用到）。非跟手场景传默认的常量 0。
 * @param settled 容器自己的过渡是否已经结束（`currentState == targetState`）。
 *   ⚠ 默认 `false` = 保持旧行为（恒裁）；调用方漏传只会「多裁」不会「少裁」，
 *     不会把动画中那条圆角边弄丢。
 */
@Composable
internal fun Modifier.meloXPageSlideGeometry(
    progress: () -> Float = { 0f },
    settled: Boolean = false,
): Modifier {
    val displayCornerPx = rememberMeloXDisplayCornerPx()
    val shapeCache = remember { MeloXSlideShapeCache() }
    return this.graphicsLayer {
        // 进度会进 HWUI 矩阵与 Shape 半径，NaN/±Inf 不可逆 ⇒ 出口按项目约定清洗。
        val p = progress().finiteOrZero().coerceIn(0f, 1f)
        translationX = size.width * p
        // 缩放只在「跟手退回」时生效：手势把页面推出去的过程中页面轻微缩小。
        val scale = 1f - MeloXPageSlideScaleDrop * p
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(0f, 0.5f)
        // 静止时不裁（见上）；`shape` 只在真的要裁时喂，免得白白重建 outline。
        val clipping = !settled || p > 0.0005f
        clip = clipping
        if (clipping) shape = shapeCache.of(displayCornerPx, meloXQuantizedScale(scale))
    }
}

/**
 * `MeloSmoothCornerShape` 的**实例缓存**（按「半径 + 量化缩放」命中）。
 *
 * ⚠ 为什么必须缓存：`MeloSmoothCornerShape` 是普通 class、**没有实现 `equals`**（引用相等），
 * 所以 `graphicsLayer { shape = MeloSmoothCornerShape(...) }` 每帧都会喂进一个"新"形状 ⇒
 * 图层实现每次都 `RenderNode.setOutline(shape.createOutline(...))`，而
 * `RenderNode.setOutline` 又是按**引用**判等（新 `Outline` 必然不等）⇒
 * **节点每帧被标脏、裁剪每帧重建**，页面越大越贵。
 *
 * 缩放已经过 [meloXQuantizedScale] 吸附到 1/64 ⇒ 整段推入（p = 0，缩放恒为 1）
 * 只会产出 **1 个**实例 ⇒ outline 从「每帧重建」降到「整段 1 次」；
 * 跟手/退回整段也只有个位数次。
 *
 * ⚠ 只在绘制期（`graphicsLayer` 的 lambda）里用，**不参与 Compose 快照** ——
 *   因此故意用普通字段而不是 `mutableStateOf`（在那里写状态是非法且会引入额外失效）。
 *   每个调用点各自 `remember` 一个实例，不存在跨图层串用。
 */
internal class MeloXSlideShapeCache {
    private var cachedRadius = Float.NaN
    private var cachedScaleX = Float.NaN
    private var cachedScaleY = Float.NaN
    private var cachedShape: Shape? = null

    fun of(radiusPx: Float, scale: Float): Shape = ofXY(radiusPx, scale, scale)

    /**
     * **分轴版**：页面退让层（`MeloXApp` 里 recede 的 `graphicsLayer`）挂的是
     * **sx ≠ sy 的非等比缩放**（见那边的 `sx` / `syFull` 推导），进不了单轴入口。
     *
     * ⚠ 为什么这里必须也走缓存：同一个坑在两个调用点都存在 —— 早前只有推入/退回
     *   这一条是被认真优化过的（`of` + [meloXQuantizedScale]），而播放页打开时
     *   **外壳 morph 与后方页面退让是同时跑的**（两边的 master fraction 严格同拍），
     *   漏掉的那一边照样每帧喂一个新 shape ⇒ 一边便宜一边贵，总成本并没降下来。
     */
    fun ofXY(radiusPx: Float, scaleX: Float, scaleY: Float): Shape {
        val hit = cachedShape
        if (hit != null && cachedRadius == radiusPx && cachedScaleX == scaleX && cachedScaleY == scaleY) {
            return hit
        }
        return MeloSmoothCornerShape(radiusPx, scaleX, scaleY).also {
            cachedRadius = radiusPx
            cachedScaleX = scaleX
            cachedScaleY = scaleY
            cachedShape = it
        }
    }
}

/** 推入/退回页面在跟手退让到屏外时的缩放落点（= 原先各处内联的 `0.08f`）。 */
private const val MeloXPageSlideScaleDrop = 0.08f

/**
 * 把喂给 [MeloSmoothCornerShape] 的**缩放吸附到 1/64 步长**（性能用，不是观感用）。
 *
 * 形状的 `scaleX/scaleY` 是**分轴半径补偿**（rx = span/sx），所以它一变，outline 就是一条
 * 新路径 ⇒ RenderNode 的 `setOutline` 一次、裁剪层重栅格化一次。而推入/退回每帧都在改这个
 * 值 ⇒ **一层 128 点的路径裁剪被每帧重建**（进入页 + 旧页 = 两层）。
 * 吸附后一段 0.92→1.0 的过渡里 outline 只重建 ~6 次。
 *
 * 代价：可见半径误差 ≤ 0.85%（184px → ±1.6px），肉眼不可辨；观感与不吸附等价。
 */
internal fun meloXQuantizedScale(scale: Float): Float =
    if (!scale.isFinite()) 1f else (scale * 64f).roundToInt() / 64f

/**
 * **「被盖住的下层页」的退让几何：只做一件事 —— 向左让出 1/3 屏宽。**
 *
 * ### ⚠ 为什么只有位移（2026-10-01 重做，用户：「重做这部分动画，iOS 风格的 push 和 pop」）
 * iOS `UINavigationController` 的 push/pop 里旧页**只有水平位移**：新页满宽从右侧压上来，
 * 旧页以大约 **1/3 的速度**向左走，两页之间始终留着一条缝 —— 纵深是从**那道缝 + 内容错位**
 * 里读出来的，不是从「往上面叠了什么」里读出来的。所以这里刻意**不缩放、不压暗、不裁剪**：
 *
 * - **不缩放**：一缩就读成「原地变小」，与「被新页顶走」是两回事（用户：重点不是下沉）。
 * - **不压暗**：整页压暗会把旧页内容吃掉，而那道缝恰恰要靠旧页内容**还在动**才成立。
 * - **不裁剪**：旧页左缘全程在屏外，右缘全程被新页盖住（新页左缘 `(1-p)·W` 恒 **小于**
 *   旧页右缘 `(1-p/3)·W`，两页永不脱开）⇒ 旧页四个圆角**一次都不会露在屏上**，
 *   裁剪纯属白付一层离屏缓冲（页面自身露在外面的那条边由**推入页**的
 *   [meloXPageSlideGeometry] 负责系统圆角，那才是需要裁的那个）。
 *
 * 与 [meloXPageSlideGeometry]（推入页自身）配对使用，且**必须同拍**：
 * 两页用同一个时长 + 同一个缓动（[com.lladlam.melox.ui.animation.MeloXMotion.PageTransitionMillis]
 * + `MeloXPageSlideSpec`）时，`旧页位移 = -W/3 · p` 与 `新页位移 = (1-p)·W` 在任意时刻都严格互补；
 * 任何一侧换了时长/缓动，缝就会忽宽忽窄，读成「两页各走各的」。
 *
 * ### ⚠ 跟手退回时**必须由手指驱动**，不能只跟 `route != null`
 * 预测式返回拖到一半松手 / 取消，旧页要跟着手指走。调用点的写法是
 * `min(动画值, 1 - backProgress)`：推入时取动画值，跟手与收尾时取手指那一项，
 * 且在 `route = null` 的交界处两项都已经是 0 ⇒ 不会跳。
 *
 * ### ⚠ 只能用在「无 hero morph」的 push
 * 旧页一旦位移/缩放，它内部卡片的**屏幕坐标就变了** —— 从卡片 morph 出来的共享元素封面
 * 会在半路错位。所以 discovery 详情 / podcast 详情 / 搜索详情（**有 hero**）的旧页
 * **必须保持静止**，只有「整页推入、无 hero」的两处（设置详情、搜索子页）能用它。
 *
 * ### ⚠ `progress` 的来源（调用方约定）
 * 由调用方用 `animateFloatAsState(animationSpec = MeloXPageSpec, ...)` 跑
 * （临界阻尼**形状**的缓动，推入/退回同一条），
 * 再与跟手进度取 `minOf(动画值, 1f - backProgress)`：
 * - 推入：`1 - backProgress` 恒为 1 ⇒ 取动画值，0→1 平滑展开；
 * - 跟手退回 / 收尾：`backProgress > 0` ⇒ 取手指那一项，旧页**严格跟着手指**（无滞后）；
 * - `route` 翻转（详情被移除）的那一帧，两项都已经是 0 ⇒ 不会跳帧。
 * ⚠ 固定时长（不是渐近收敛的弹簧）⇒ 旧页与新页**在同一个时刻精确到位**，不会出现
 *   「新页已经停了、旧页还在爬」的收尾错位。代价是目前被中断时从 0 速度重开
 *   （tween 的固有性质，中断点会有一次轻微顿挫）—— 换来的是收尾不再有长尾。
 *
 * ⚠ 跟手进度**归零的时机**在调用方（下次打开时清零），不在这里 —— 提前清零会让
 *   `1 - backProgress` 重新变回 1，旧页瞬移回屏内。
 *
 * @param progress 被覆盖的程度：0 = 前台，1 = 完全退到后面。
 */
internal fun Modifier.meloXPageRecede(progress: () -> Float): Modifier =
    composed {
        if (LocalMeloXListDetail.current && !LocalMeloXInDetailPane.current) return@composed this
    // ⚠⚠ **必须是布局期位移，不能是 `graphicsLayer { translationX }`**（2026-10-02 改）。
    //   共享元素 morph 的两端 bounds 取自 `SharedTransitionLayout` 的 **lookahead 布局坐标**，
    //   而 `graphicsLayer` 的绘制期变换**不进 lookahead** ⇒ 旧页动了、卡片在屏上的实际位置变了，
    //   但 morph 读到的起点没变 ⇒ 封面留在原地、与卡片脱开（就是「半路错位」）。
    //   改成布局期 place 偏移后，卡片 bounds 每帧跟着旧页更新 ⇒ 封面**跟着卡片一起左移**，
    //   于是「旧页让出 1/3 + 封面一镜到底」可以同时成立。
    //   ⚠ 代价：状态读取落在 place 阶段（每帧重新 place 本图层，**不重新测量子树**、也不重组）。
    this.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            // 进度会进 place 偏移 ⇒ 出口清洗。
            val p = progress().finiteOrZero().coerceIn(0f, 1f)
            // ⚠ 用 `place`（绝对坐标）而不是 `placeRelative`：原 `translationX` 是绝对左移，
            //   RTL 下不镜像。
            placeable.place((-placeable.width * MeloXPageRecedeParallax * p).roundToInt(), 0)
        }
    }
        // ⚠⚠⚠ **图层隔离，不能删**（2026-10-19 修「左侧推入一顿一顿」）。
        //   上面的布局期 `place` 每帧都会改本节点在父显示列表里的 translate。Compose 的
        //   `AndroidComposeView.dispatchDraw` 在布局变化后要**重录显示列表**，而重录的粒度
        //   取决于是不是有独立 RenderNode：
        //   · **没有** `graphicsLayer` ⇒ 本节点整棵子树的绘制指令（每段文本、每张
        //     `drawBitmap`、每个圆角矩形…）都内联在父显示列表里 ⇒ 位移一变就要把**整页**
        //     重新录一遍。首页/发现页一屏几百条指令，120Hz 下 8.3ms 预算直接爆掉，
        //     肉眼就是「旧页往左走时一顿一顿」。
        //   · **有** `graphicsLayer` ⇒ 本节点被提升为独立 RenderNode，父显示列表里只剩
        //     「translate + drawRenderNode」两条指令，位移变化只改这两条，子树**零重录**。
        //   ⚠ 位置：必须挂在 `layout` 的**内侧**（链上更靠后）。`graphicsLayer` 在外侧时，
        //     layer 的内容就是「子树按旧坐标画出来的结果」，平移仍会让 layer 内容失效重录。
        //   ⚠⚠ **绝不能写 `CompositingStrategy.Offscreen`**（2026-10-19 三次修，
        //     用户报「底栏液态玻璃变成半透明了」）：
        //     本轮一度改成 `Offscreen`，理由是「trace 里没有 1440x3168 的 `drawLayer`
        //     ⇒ 层没建」。**那条推论是错的** —— `drawLayer` 是 HWUI 真的去开一块离屏
        //     surface 才会出现的 slice，而"父显示列表里只有一条 `drawRenderNode`"这件事
        //     与它无关：只要 coordinator 挂了 `graphicsLayer`，Compose 就给了它独立的
        //     `RenderNode` / 独立 display list，`alpha = 1f` 这种"无属性"的层照样是独立的，
        //     只是 HWUI 走 fast path 直接把它画进当前画布、不开 surface。
        //     ⇒ `alpha = 1f` 已经满足「位移只改 op 的 translate、子树零重录」，这就够了。
        //     而 `Offscreen` 会把这个整页节点变成**离屏合成层**，它正好坐在
        //     `bottomChromeBackdrop` 的**录制内容里**（`MeloXApp` 里 recede Box 的
        //     `Modifier.layerBackdrop`）：底栏玻璃把这个 layer 当 shader 的 `content`
        //     采样，嵌套的离屏层在这里被清成**全透明** ⇒ 玻璃只剩 `surfaceColor`
        //     那 52% 涂层 + 高光 ⇒ 用户看到的「半透明」。
        .graphicsLayer { alpha = 1f }
    }

/**
 * **旧页向左让出的视差（屏宽比例）= 1/3**。
 * 与 iOS `UINavigationController` push 里旧视图的落点同量级（`-width/3`）。
 * ⚠ 用户 2026-10-01 定调：「**重点不是下沉，是旧页面左移**」——这个值就是这套效果的全部，
 *   只许加大，不许用缩放/压暗去「补」层次。
 */
private const val MeloXPageRecedeParallax = 1f / 3f

/**
 * **整页推入 / 退回容器 —— 直接用 `AnimatedContent`（Compose 自带的 push/pop 原语）**。
 *
 * ### 为什么换掉手写方案
 * 之前是「手动 `Animatable` 驱动位移 + `AnimatedVisibility` 当 350ms 时长载体」。它有两个
 * 结构性缺陷，都不是调参能治的：
 * 1. **打断时丢速度**：位移由 `LaunchedEffect(visible)` 里的 `animateTo` 驱动，翻转会把上一个
 *    协程**取消**掉 —— 弹簧只能从当前**位置**、以 **0 速度**重开 ⇒ 页面先「一滞」再加速
 *    （用户报「顿挫」）。
 * 2. **打断语义得自己维护**：退回途中点击要能被正确接管、返回键不能穿透…… 一堆手写分支。
 *
 * `AnimatedContent` 是框架自带的「按状态切换内容」原语，正好就是 push/pop：
 * - 目标翻转时它**不重建动画**，而是把同一条 `TransitionAnimationState` 改向 ⇒ 用
 *   [meloXPagePushSpec]（临界阻尼弹簧）时**位置与速度双连续**，反转如 iOS 般顺滑；
 * - `slideIntoContainer` / `slideOutOfContainer` 就是官方为整页推入/退回提供的 API；
 * - `AnimatedContentScope : AnimatedVisibilityScope`（Compose 1.7）⇒ 内部的 `sharedElement`
 *   一镜到底照常接入同一个 `SharedTransitionLayout`。
 *
 * ### 与「被盖住的下层页」的关系
 * 本容器**只装覆盖层**（详情/子页），下层页在容器之外、全程不动 —— 这正是 hero morph 的
 * 硬要求（旧页一动，从卡片 morph 出来的封面就会半路错位）。有退让需求的旧页走
 * [meloXPageRecede]，与本容器无关。
 *
 * ### 返回键
 * `AnimatedContent` 只在「该内容存在」时组合它 —— 退场途中被滑走的那一页**仍在组合**
 * （退出过渡没跑完），所以把 `BackHandler` 挂在 `shown == true` 的分支里，它就自动满足：
 * 前台按=关闭；**退出途中按=被本页吞掉、不穿透**到下层/Activity；退场结束组件注销 ⇒
 * 返回键自动交还。不需要任何手写的 in-flight 判断。
 *
 * ### 预测式返回手势
 * 仍由调用方持有并驱动 [retreatProgress]（带 0.92 缩放的跟手位移），叠加在**内容内部**的
 * [meloXPageSlideGeometry] 上；与容器自身的推入/退回位移互不干扰（手势只在容器已静止时发生）。
 *
 * ### ⚠⚠ 「推入期间不要组合重内容」= 调用方的义务（2026-10-09，修播客页一顿一顿）
 * 本容器只负责把内容**推入**，管不了内容有多重。而推入期的目标帧率是 **120fps（8.3ms/帧）**
 * 子页只要在推入那几帧里组合自己的重脚手架，
 * 就会和滑动/下层退让抢 UI 线程，帧一顶过 16.7ms 就被肉眼读成「一顿一顿」。
 *
 * 已知的重脚手架（按代价排序）：
 * - **嵌套 `SharedTransitionLayout`** —— 本页通常已在外层某个 STL 里，再套一层 = 每帧多跑
 *   一次 lookahead 遍历；
 * - `PullToRefreshBox`（自带一条无限进度动画）；
 * - 其它无限动画（`CircularProgressIndicator` 等），每条都在逐帧请求新帧；
 * - 长列表 + 图片解码 / 同步构造的网络客户端。
 *
 * 判据只有一条：**这次推入里有没有 `sharedElement` 的两端？**
 * - **有**（卡片↔详情 hero morph、分类页里可点开的歌单行）⇒ 内容必须**全程在场**，
 *   晚组合一步共享元素就配不上对、morph 直接断。此时只能靠「先组合、但延后拉数据」
 *   缓解（`MeloXPodcastScreen(deferLoadMillis = …)` 那种半套补救）。
 * - **没有** ⇒ 应当把**内容的组合整体推迟到推入落定之后**，动画窗口里只放一个轻量占位。
 *   参考实现：`SearchScreen` 的 `subPageComposed` + `MeloXSubPagePlaceholder`
 *   （落定判据走 `meloXSettledMillis(PageEnterMillis, 余量)`，自动跟随系统动画缩放）。
 *
 * @param visible 是否显示（= 详情/子页是否打开）。
 * @param retreatProgress 预测式返回手势进度 0→1（调用方持有并驱动）；无手势的页面传 `{ 0f }`。
 * @param onBack 非 null 时由本容器接管返回键（调用方应删掉自己的 `BackHandler`）。
 * @param content 内容；其 receiver 即 `AnimatedVisibilityScope`，供内部 `sharedElement` 接入
 *   同一 `SharedTransitionLayout` 做一镜到底。
 */
@Composable
internal fun MeloXInterruptiblePage(
    visible: Boolean,
    modifier: Modifier = Modifier,
    retreatProgress: () -> Float = { 0f },
    hasSharedContainer: Boolean = true,
    originKey: String? = null,
    originCornerRadius: Dp = 14.dp,
    // 非 null 时由本容器统一接管返回键（调用方应删掉自己的 BackHandler）：
    //  · 前台按返回 ⇒ onBack()（关闭）；
    //  · 退出途中再按返回 ⇒ 吞掉不穿透（否则会穿透到下层/Activity，表现为「连点把页面整个关掉」）。
    onBack: (() -> Unit)? = null,
    headerFlight: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null,
    onExitFinished: (() -> Unit)? = null,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    MeloXAdaptiveDetail(visible, onDismiss = onBack) { shown ->
        MeloXInlinePage(
            visible = shown,
            modifier = modifier,
            retreatProgress = retreatProgress,
            hasSharedContainer = hasSharedContainer,
            originKey = originKey,
            originCornerRadius = originCornerRadius,
            headerFlight = headerFlight,
            onBack = onBack,
            onExitFinished = onExitFinished,
            content = content,
        )
    }
}

internal fun morphOriginInk(progress: Float): Float =
    1f - morphSmoothStep(progress, .055f, .20f)

internal fun meloXInlineDestinationAlpha(progress: Float): Float =
    morphSmoothStep(progress, .20f, .42f)

@Composable
private fun MeloXInlinePage(
    visible: Boolean,
    modifier: Modifier,
    retreatProgress: () -> Float,
    hasSharedContainer: Boolean,
    originKey: String?,
    originCornerRadius: Dp,
    onBack: (() -> Unit)?,
    onExitFinished: (() -> Unit)?,
    headerFlight: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>?,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    val density = LocalDensity.current
    val fallbackCornerPx = remember(originCornerRadius, density) { with(density) { originCornerRadius.toPx() } }
    val displayCornerPx = rememberMeloXDisplayCornerPx()
    val backdropColor = MaterialTheme.colorScheme.background
    val progress = headerFlight ?: remember { Animatable(if (visible && MeloXSettingsRuntime.reduceMotion) 1f else 0f) }
    var keptMounted by remember { mutableStateOf(visible) }
    var activeFlightKey by remember { mutableStateOf<String?>(null) }
    val hostState = remember { MeloXMorphHostState() }
    val currentOnExitFinished by rememberUpdatedState(onExitFinished)
    val currentRetreatProgress by rememberUpdatedState(retreatProgress)
    var closingRetreat by remember { mutableFloatStateOf(0f) }
    val interruptedRetreat = remember { Animatable(0f) }
    fun retreatFraction(): Float = if (hostState.closing) {
        closingRetreat
    } else {
        maxOf(interruptedRetreat.value, currentRetreatProgress().finiteOrZero().coerceIn(0f, 1f))
    }
    val clipGeomOut = remember { FloatArray(7) }
    val snapGeomOut = remember { FloatArray(7) }
    val innerGeomOut = remember { FloatArray(7) }

    hostState.explicitOriginKey = originKey?.takeIf { it.isNotBlank() }
    if (!originKey.isNullOrBlank()) {
        hostState.bindOrigin(originKey, fallbackCornerPx)
    } else if (hostState.fallbackCornerPx <= 0f) {
        hostState.fallbackCornerPx = fallbackCornerPx
    }

    if (visible && !keptMounted) {
        keptMounted = true
    }

    // Hide the real underlying card/row ONLY while this morph overlay is actively flying.
    RegisterMorphFlight(activeFlightKey)

    val reduceMotion = MeloXSettingsRuntime.reduceMotion
    LaunchedEffect(visible, reduceMotion) {
        if (visible) {
            val wasClosing = hostState.closing
            interruptedRetreat.snapTo(if (wasClosing && progress.value > 0.002f) closingRetreat else 0f)
            hostState.closing = false
            if (reduceMotion) {
                activeFlightKey = null
                interruptedRetreat.snapTo(0f)
                progress.snapTo(1f)
            } else {
                if (progress.value <= 0.002f) {
                    withFrameNanos { }
                    withFrameNanos { }
                    hostState.captureLiveOrigin(allowRecentTap = hasSharedContainer)
                } else if (hostState.cachedOrigin == null) {
                    hostState.captureLiveOrigin(allowRecentTap = false)
                }
                if (interruptedRetreat.value > 0f) {
                    launch { interruptedRetreat.animateTo(0f, meloXContainerOpenSpring()) }
                }
                activeFlightKey = hostState.originKey.takeIf { hostState.cachedOrigin?.hasValidSnapshot == true }
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = meloXContainerOpenSpring(),
                    initialVelocity = hostState.velocity,
                ) { hostState.velocity = velocity }
                activeFlightKey = null
            }
            hostState.velocity = 0f
        } else if (keptMounted) {
            closingRetreat = retreatFraction()
            hostState.closing = true
            if (progress.value >= 0.998f) hostState.captureLiveOrigin(allowRecentTap = false)
            if (reduceMotion || progress.value <= 0.002f) {
                progress.snapTo(0f)
            } else {
                activeFlightKey = hostState.originKey.takeIf { hostState.cachedOrigin?.hasValidSnapshot == true }
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = meloXContainerCloseSpring(),
                    initialVelocity = hostState.velocity,
                ) {
                    hostState.velocity = velocity
                    // Repaint the live glass before the captured layer disappears.
                    if (value <= .085f && activeFlightKey != null) activeFlightKey = null
                }
            }
            keptMounted = false
            activeFlightKey = null
            hostState.finishExit()
            currentOnExitFinished?.invoke()
        }
    }

    if (!keptMounted) return

    if (onBack != null) {
        BackHandler(enabled = keptMounted) {
            if (visible) onBack()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    hostState.overlayRootOffset = coords.positionInRoot()
                }
            }
            // Isolate nested scroll so scrolling inside a detail page never drags or shifts the underlying list.
            .nestedScroll(MeloXOverlayNestedScrollBlocker)
            // The full-size pointer node excludes siblings from hit testing. Once
            // settled, leave sub-slop deltas untouched for child drag detectors.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val initialEvent = awaitPointerEvent(PointerEventPass.Initial)
                        val p = progress.value
                        if (hostState.closing || progress.isRunning || p < 0.998f || retreatFraction() > 0.001f) {
                            initialEvent.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        // Lightweight background scrim outside the clipped RenderNode
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val rawP = progress.value.finiteOrZero()
                    val p = rawP.coerceIn(0f, 1f)
                    val retreat = retreatFraction()
                    val settled = !progress.isRunning && !hostState.closing && abs(rawP - 1f) < 0.002f && retreat <= 0.001f
                    if (!settled && p > 0.002f) {
                        val scrimAlpha = 0.22f * p * (1f - morphSmoothStep(p, 0.82f, 1f)) * (1f - retreat)
                        if (scrimAlpha > 0.002f) {
                            drawRect(Color.Black.copy(alpha = scrimAlpha))
                        }
                    }
                },
        )

        // Outer RenderNode: 100% opaque hardware Outline.Rounded clip all the way from p = 1 -> 0
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress.value.finiteOrZero().coerceIn(0f, 1f)
                    if (p >= MorphViewportRevealEnd) {
                        clip = false
                        shape = RectangleShape
                    } else {
                        clipToMorphSourceViewport(
                            hostState.resolveOrigin(size.width, size.height),
                            hostState.overlayRootOffset.x,
                            hostState.overlayRootOffset.y,
                            p,
                        )
                    }
                }
                .graphicsLayer {
                    val rawP = progress.value.finiteOrZero()
                    val p = rawP.coerceIn(0f, 1f)
                    val retreat = retreatFraction()
                    if (!hostState.closing && !progress.isRunning && rawP <= 0.002f) {
                        alpha = 0f
                        clip = false
                        shape = RectangleShape
                        return@graphicsLayer
                    }
                    val settled = !progress.isRunning && !hostState.closing && abs(rawP - 1f) < 0.002f && retreat <= 0.001f
                    if (settled) {
                        alpha = 1f
                        clip = false
                        shape = RectangleShape
                        return@graphicsLayer
                    }

                    val origin = hostState.resolveOrigin(size.width, size.height)
                    val localRect = origin.rectInRoot.translate(
                        -hostState.overlayRootOffset.x,
                        -hostState.overlayRootOffset.y,
                    )

                    val fullLeft = size.width * retreat
                    val fullScale = 1f - MeloXPageSlideScaleDrop * retreat
                    val fullW = size.width * fullScale
                    val fullH = size.height * fullScale
                    val fullTop = (size.height - fullH) * 0.5f

                    computeArcBelowMorphGeometry(
                        srcLeft = localRect.left,
                        srcTop = localRect.top,
                        srcRight = localRect.right,
                        srcBottom = localRect.bottom,
                        dstLeft = fullLeft,
                        dstTop = fullTop,
                        dstRight = fullLeft + fullW,
                        dstBottom = fullTop + fullH,
                        canvasW = size.width,
                        canvasH = size.height,
                        rawP = rawP,
                        out = clipGeomOut,
                        headerReveal = headerFlight != null,
                    )

                    val l = clipGeomOut[0].coerceIn(0f, size.width).roundToInt()
                    val t = clipGeomOut[1].coerceIn(0f, size.height).roundToInt()
                    val r = clipGeomOut[2].coerceIn(l + 1f, size.width.coerceAtLeast(l + 1f)).roundToInt()
                    val b = clipGeomOut[3].coerceIn(t + 1f, size.height.coerceAtLeast(t + 1f)).roundToInt()
                    val curW = (r - l).coerceAtLeast(1).toFloat()
                    val curH = (b - t).coerceAtLeast(1).toFloat()
                    val radiusT = p * p
                    val curRadius = (origin.cornerRadiusPx + (displayCornerPx - origin.cornerRadiusPx) * radiusT)
                        .coerceIn(0f, minOf(curW, curH) * 0.5f)
                        .roundToInt()
                        .toFloat()

                    // Keep the morphing container 100% opaque throughout the entire open & shrink-back flight
                    // when a GPU source snapshot is present (HyperOS Calendar makeScaleUpDown fidelity).
                    alpha = when {
                        hostState.cachedOrigin == null -> morphSmoothStep(p, .01f, .85f)
                        origin.hasValidSnapshot -> 1f
                        else -> morphSmoothStep(p, 0f, .16f)
                    }
                    clip = true
                    shape = MeloXMorphClipRect(l, t, r, b, curRadius)
                },
        ) {
            // Base Layer: Recorded GPU snapshot of the clicked card/row/button (skipped when dest is fully opaque)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val rawP = progress.value.finiteOrZero()
                        val p = rawP.coerceIn(0f, 1f)
                        val retreat = retreatFraction()
                        val settled = !progress.isRunning && !hostState.closing && abs(rawP - 1f) < 0.002f && retreat <= 0.001f
                        if (settled || (!hostState.closing && !progress.isRunning && rawP <= 0.002f)) return@drawBehind
                        val origin = hostState.resolveOrigin(size.width, size.height)
                        if (!origin.hasValidSnapshot) return@drawBehind
                        val destAlpha = meloXInlineDestinationAlpha(p)
                        if (destAlpha >= 0.995f) return@drawBehind

                        val localRect = origin.rectInRoot.translate(
                            -hostState.overlayRootOffset.x,
                            -hostState.overlayRootOffset.y,
                        )
                        val fullLeft = size.width * retreat
                        val fullScale = 1f - MeloXPageSlideScaleDrop * retreat
                        val fullW = size.width * fullScale
                        val fullH = size.height * fullScale
                        val fullTop = (size.height - fullH) * 0.5f

                        computeArcBelowMorphGeometry(
                            srcLeft = localRect.left,
                            srcTop = localRect.top,
                            srcRight = localRect.right,
                            srcBottom = localRect.bottom,
                            dstLeft = fullLeft,
                            dstTop = fullTop,
                            dstRight = fullLeft + fullW,
                            dstBottom = fullTop + fullH,
                            canvasW = size.width,
                            canvasH = size.height,
                            rawP = rawP,
                            out = snapGeomOut,
                            headerReveal = headerFlight != null,
                        )
                        val curW = (snapGeomOut[2] - snapGeomOut[0]).coerceAtLeast(1f)
                        val curH = (snapGeomOut[3] - snapGeomOut[1]).coerceAtLeast(1f)
                        drawMorphSourceSnapshot(
                            snapshot = origin,
                            curLeft = snapGeomOut[0],
                            curTop = snapGeomOut[1],
                            curW = curW,
                            curH = curH,
                            backdropColor = backdropColor,
                            progress = p,
                            headerReveal = headerFlight != null,
                        )
                    },
            )

            // Transform the player below the independent cover.
            AnimatedVisibility(
                visible = true,
                enter = EnterTransition.None,
                exit = ExitTransition.None,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val rawP = progress.value.finiteOrZero()
                        val p = rawP.coerceIn(0f, 1f)
                        val retreat = retreatFraction()
                        val settled = !progress.isRunning && !hostState.closing && abs(rawP - 1f) < 0.002f && retreat <= 0.001f
                        if (settled || (!hostState.closing && !progress.isRunning && rawP <= 0.002f)) {
                            transformOrigin = TransformOrigin.Center
                            scaleX = 1f
                            scaleY = 1f
                            translationX = 0f
                            translationY = 0f
                            alpha = 1f
                            return@graphicsLayer
                        }

                        val origin = hostState.resolveOrigin(size.width, size.height)
                        val localRect = origin.rectInRoot.translate(
                            -hostState.overlayRootOffset.x,
                            -hostState.overlayRootOffset.y,
                        )
                        val fullLeft = size.width * retreat
                        val fullScale = 1f - MeloXPageSlideScaleDrop * retreat
                        val fullW = size.width * fullScale
                        val fullH = size.height * fullScale
                        val fullTop = (size.height - fullH) * 0.5f

                        computeArcBelowMorphGeometry(
                            srcLeft = localRect.left,
                            srcTop = localRect.top,
                            srcRight = localRect.right,
                            srcBottom = localRect.bottom,
                            dstLeft = fullLeft,
                            dstTop = fullTop,
                            dstRight = fullLeft + fullW,
                            dstBottom = fullTop + fullH,
                            canvasW = size.width,
                            canvasH = size.height,
                            rawP = rawP,
                            out = innerGeomOut,
                            headerReveal = headerFlight != null,
                        )

                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = innerGeomOut[4]
                        scaleY = innerGeomOut[4]
                        translationX = innerGeomOut[5]
                        translationY = innerGeomOut[6]
                        alpha = if (origin.hasValidSnapshot) {
                            meloXInlineDestinationAlpha(p)
                        } else {
                            1f
                        }
                    },
            ) {
                CompositionLocalProvider(
                    LocalAnimatedVisibilityScope provides this,
                    LocalMeloXMorphHostState provides hostState,
                ) {
                    content()
                }
            }
        }
    }
}

/**
 * 主窗口内的详情交给自适应导航；从其它 Activity 打开时仍使用原生页面。
 *
 * ⚠⚠ **不要在这里做任何转场定制** —— `overridePendingTransition` / `ActivityOptions
 *   .makeCustomAnimation` / 主题里的 `windowAnimationStyle` 一个都不要用。转场是平台的活：
 *   窗口的位置与速度连续性由 WindowManager 保证，快速连续点按、转场途中反向都不会
 *   「中途接上」也不会「从头重放」，并且天然带系统屏幕圆角与预测式返回。
 *
 * 这个结论是从 Orange（`com.baron.orange`）的设置页转场反推出来的（报告：
 * `tmp/orange-page-transition-recon.md`）：它那套手感是**零 App 代码**的系统 Activity 转场
 * —— 全包没有 `res/anim*`、没有 `overrideActivityTransition`、主题也没覆盖
 * `windowAnimationStyle`。
 */
internal fun Context.startMeloXPage(intent: Intent) {
    if (!openMeloXDetailPage(intent)) startActivity(intent)
}

/** 关闭一个页面 Activity。转场同样交给平台，配对地不要配 `overridePendingTransition`。 */
internal fun Activity.finishMeloXPage() {
    finish()
}

/**
 * **页面 Activity 的窗口准备**：把窗口底色设成「App 当前真实配色」下的页面底色。
 *
 * ### 为什么需要运行时覆盖
 * `Theme.MeloX.Page` 里的 `@color/melox_page_background` 是**静态**资源，只能表达
 * 「跟随系统深/浅色」；而 MeloX 的「主题模式」是**应用级**的（`MeloXSettingsRuntime`，不走
 * AppCompatDelegate / uiMode）—— 用户在系统浅色下选了「深色」时，静态色就是错的。
 * 窗口不透明 ⇒ 转场第一帧起就要用这个底色作画，色不对会看到一次明显的闪变。
 *
 * ⚠ 必须在 `setContent` **之前**调用（越早越好）：窗口在 onCreate 走完前就可能已经上屏。
 * ⚠ 只能设成**不透明**色：不透明窗口 + 透明底 = 先画一帧纯黑。
 *
 * 颜色取 [LightColors] / [DarkColors] 的 `background`（与 Compose 侧同一个事实来源，
 * 不是另抄一组十六进制字面量）。
 */
internal fun Activity.prepareMeloXPageWindow() {
    val dark = when (MeloXSettingsRuntime.themeMode) {
        MeloXThemeMode.Dark -> true
        MeloXThemeMode.Light -> false
        MeloXThemeMode.System ->
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
    }
    window.setBackgroundDrawable(
        ColorDrawable((if (dark) DarkColors.background else LightColors.background).toArgb()),
    )
}

/**
 * **页面 Activity 的内容宿主 —— 转场完全交给平台，这里一帧动画都不做。**
 *
 * ### ⚠ 为什么这不是原来的 `MeloXPredictiveBackPage`
 * 原来这里挂了两样东西，现在都删了。成因不同，但同源 —— 都是「在应用内把系统已经做得更好的
 * 事又重放了一遍」：
 *
 * 1. **入场**：`AnimatedVisibility(enter = meloXPageEnter(...))` 在 Compose 里跑整页位移，
 *    与 `Theme.MeloX.Page` 给的原生窗口转场**叠加** —— 同一次推入被播两遍；而且 Compose 位移
 *    挂在组合/绘制帧上，被打断时必然有顿挫（Position 与 Velocity 不能双连续）。
 * 2. **退回**：`PredictiveBackHandler { progress.snapTo(...) }` 自研跟手位移。真实 Activity +
 *    `android:enableOnBackInvokedCallback="true"` **本来就支持**预测式返回：系统会把上一个
 *    Activity 拉出来做跟手与取消回弹。自研那一份只是跟系统抢同一个手势。
 *
 * 现在整页的推入 / 退回 / 打断 / 预测式返回**全部**由 WindowManager 负责，与 [startMeloXPage]、
 * [prepareMeloXPageWindow] 的约定一致。
 *
 * ### 与 [MeloXInterruptiblePage] 的分工
 * - **跨 Activity**（本宿主）：整页跳转、且没有 hero 封面需要 morph 的页面。转场走平台。
 * - **同 Activity**（[MeloXInterruptiblePage]）：需要共享元素一镜到底的页面（首页 / 搜索 /
 *   播客详情）。共享元素跨 Activity 代价太高，只能留在同一棵组合里。
 *
 * @param content 页面内容。⚠ 返回键不需要在这里接线：默认就是 Activity 的 `finish()`。
 */
@Composable
internal fun MeloXPageHost(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
    }
}
