package com.lladlam.melox.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.settings.*
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier

@Composable
internal fun TvTrackText(state: MeloXPlaybackUiState, flight: TvFlight, large: Boolean = false) {
    // Keep the shared title on the same baseline while fitting album editions
    // and multiple credited artists. Bound extreme titles to two lines.
    val sizing = remember(large) {
        TextAutoSize.StepBased(if (large) 18.sp else 15.sp, if (large) 25.sp else 19.sp, 1.sp)
    }
    Text(state.title.ifBlank { "Lunora" }, modifier = flight.title, autoSize = sizing,
        lineHeight = if (large) 28.sp else 23.sp, fontWeight = FontWeight.Bold,
        maxLines = if (large && state.title.length > 32) 2 else 1, overflow = TextOverflow.Ellipsis)
    Text(state.artist.ifBlank { "选一首歌，开始听吧" }, modifier = flight.artist, fontSize = if (large) 18.sp else 14.sp,
        maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
}

private fun tvTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

internal class TvSeekPreview(private val length: Long) {
    var position by mutableLongStateOf(-1L)
        private set
    private var owner = 0

    fun press(direction: Int, current: Long) {
        owner = direction
        val base = if (position >= 0) position else current.coerceIn(0, length)
        position = if (direction < 0) (base - 10_000L).coerceAtLeast(0L)
            else base + minOf(length - base, 10_000L)
    }

    fun release(direction: Int): Long? {
        if (owner != direction || position < 0L) return null
        return position.also { cancel() }
    }

    fun cancel() {
        position = -1L
        owner = 0
    }
}

@Composable
private fun TvProgress(state: MeloXPlaybackUiState, focus: TvFocus) {
    val length = state.durationMs
    val accent = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = .19f)
    var seeking by remember(length > 0L) { mutableStateOf(false) }
    val preview = remember(state.mediaId, length) { TvSeekPreview(length.coerceAtLeast(0L)) }
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused, preview) { if (!windowFocused) preview.cancel() }
    val position by remember(state, state.mediaId, length) { derivedStateOf {
        if (preview.position >= 0L) preview.position else state.positionMs.coerceIn(0L, length.coerceAtLeast(0L))
    } }
    val second by remember(state, state.mediaId, length) { derivedStateOf { position / 1000 } }
    val keys = if (length <= 0L) Modifier else Modifier
        .focusProperties { down = focus.nowPlaying }
        .onFocusChanged { seeking = it.isFocused; if (!seeking) preview.cancel() }
        .onPreviewKeyEvent { key ->
            val direction = when (key.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (!windowFocused || key.nativeKeyEvent.isCanceled) {
                preview.cancel()
            } else if (key.type == KeyEventType.KeyDown) {
                preview.press(direction, position)
            } else if (key.type == KeyEventType.KeyUp) {
                // A held key previews locally and issues at most one actual seek on release.
                preview.release(direction)?.let { state.seekTo(it) }
            }
            true
        }.focusable()
    Column(Modifier.fillMaxWidth().then(keys)) {
        Box(Modifier.fillMaxWidth().height(12.dp).drawBehind {
            val radius = (if (seeking) 3.dp else 2.dp).toPx()
            val left = androidx.compose.ui.geometry.Offset(radius, center.y)
            val end = androidx.compose.ui.geometry.Offset((size.width - radius).coerceAtLeast(radius), center.y)
            drawLine(track, left, end, 2 * radius, androidx.compose.ui.graphics.StrokeCap.Round)
            val fraction = (position.toFloat() / length.coerceAtLeast(1L)).coerceIn(0f, 1f)
            val point = left + (end - left) * fraction
            if (fraction > 0f) drawLine(accent, left, point, 2 * radius, androidx.compose.ui.graphics.StrokeCap.Round)
            if (seeking) drawCircle(accent, 6.dp.toPx(), point)
        })
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tvTime(second * 1000), fontSize = 13.sp)
            if (seeking) Text("‹  左右快进退 10 秒  ›", Modifier.weight(1f), fontSize = 13.sp, color = accent,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (length > 0L) "−" + tvTime(length - second * 1000L) else "—", fontSize = 13.sp)
        }
    }
}

// Fade whole inactive lines before they meet the edge. Reuse each line's existing layer,
// avoiding a second full-viewport offscreen texture on 4K displays.
private fun LazyListState.edgeOpacity(index: Int): Float {
    val info = layoutInfo
    val row = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return 0f
    val height = info.viewportEndOffset - info.viewportStartOffset
    if (height <= 0) return 1f
    if (row.size > height * .75f) return 1f
    // Suppress cut-off glyphs while retaining the previous and next complete verses.
    val inset = minOf(row.offset - info.viewportStartOffset, info.viewportEndOffset - row.offset - row.size)
    val softness = (height * .056f).coerceAtLeast(1f)
    val fraction = ((inset + softness * .27f) / softness).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}

@Composable
internal fun TvPlayer(state: MeloXPlaybackUiState, focus: TvFocus, flight: TvFlight, palette: ArtworkDynamicPalette, close: () -> Unit, queue: () -> Unit) {
    val reduced = MeloXSettingsRuntime.reduceMotion || MeloXSettingsRuntime.lyricReduceMotion
    val lyrics = rememberAlternativeLyrics(state, active = state.hasMedia)
    val lines = lyrics.lines
    val index = lyrics.activeRows.minOrNull() ?: lyrics.index
    val inkClock = rememberLineInkClock(state, lyrics, flight.active)
    val layout = key(state.mediaId) { rememberLazyListState() }
    val unsynced = lyrics.isUnsynchronized
    val manual = unsynced || !MeloXSettingsRuntime.lyricAutoFollowEnabled
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val readingActive = flight.active && windowFocused
    val edge = remember(layout, manual, readingActive, reduced) { Animatable(0f) }
    val steps = remember(layout, manual, readingActive) { Channel<Int>(Channel.CONFLATED) }
    LaunchedEffect(layout, steps, reduced, flight.active) {
        if (!manual || !readingActive) return@LaunchedEffect
        for (direction in steps) {
            // A very long line can be taller than the window. Move by visible distance,
            // keep key repeat bounded and stop receiving events when the song changes.
            val distance = layout.layoutInfo.viewportSize.height * .20f * direction
            launch {
                if (reduced) layout.scrollBy(distance) else {
                    val moved = layout.animateScrollBy(distance, tween(145))
                    if (kotlin.math.abs(distance - moved) > 1f) {
                        edge.animateTo((moved - distance) * .12f, tween(65))
                        edge.animateTo(0f, spring(.68f, 460f))
                    }
                }
            }.join()
        }
    }
    fun read(key: Key): Boolean {
        val step = when (key) {
            Key.DirectionDown -> 1
            Key.DirectionUp -> -1
            else -> return false
        }
        if (!manual || !readingActive || lines.isEmpty()) return false
        steps.trySend(step)
        return true
    }
    var focused by remember { mutableStateOf(false) }
    var immersive by rememberSaveable { mutableStateOf(false) }
    var restoreControls by remember { mutableStateOf(true) }
    var controlsPlaced by remember { mutableStateOf(false) }
    BackHandler(immersive && flight.active) { immersive = false }
    val returnKeys = remember { androidx.compose.ui.focus.FocusRequester() }
    TvStudio(palette, immersive) { amount, tone ->
        val colors = MaterialTheme.colorScheme
        BoxWithConstraints(Modifier.fillMaxSize().onFocusChanged { focused = it.hasFocus }.focusGroup()) {
            val width = maxWidth
            val height = maxHeight
            val start = width * .09f
            val top = height * .094f
            val dock = maxOf(height * .23f, 120.dp)
            LaunchedEffect(focus, windowFocused, focused, flight.active, immersive, controlsPlaced) {
                if (!controlsPlaced) return@LaunchedEffect
                if (immersive) restoreControls = true
                if (!windowFocused || !flight.active || immersive || (focused && !restoreControls)) return@LaunchedEffect
                repeat(8) {
                    withFrameNanos { }
                    if (focus.nowPlaying.tryFocus()) {
                        restoreControls = false
                        return@LaunchedEffect
                    }
                }
            }
            val hidden = if (immersive) Modifier.clearAndSetSemantics { }
                .focusProperties { onEnter = { cancelFocusChange() } } else Modifier
            val fading = Modifier.graphicsLayer {
                val fade = (amount.value * 2.6f).coerceAtMost(1f)
                alpha = 1f - fade
                translationY = 18.dp.toPx() * fade
            }.then(hidden)
            Column(Modifier.padding(start = start, top = top, bottom = dock + height * .031f)
                .width(width * .306f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                TvStudioArtwork(state, flight, amount, width, height, start, top,
                    Modifier.fillMaxWidth().weight(1f))
                Column(Modifier.fillMaxWidth().then(fading).padding(top = height * .032f),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(state.title.ifBlank { "Lunora" }, modifier = flight.title, autoSize = TextAutoSize.StepBased(17.sp, 24.sp, 1.sp),
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(state.artist, modifier = flight.artist, fontSize = 16.sp, maxLines = 1,
                        color = colors.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
                }
            }
            TvStudioBlend(amount, tone)
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(dock)
                .padding(horizontal = start).padding(bottom = height * .048f).then(fading).focusGroup()
                .onGloballyPositioned { controlsPlaced = true },
                verticalArrangement = Arrangement.SpaceBetween) {
                TvProgress(state, focus)
                TvTransport(state, focus, { immersive = true }, queue)
            }
            BoxWithConstraints(Modifier.fillMaxSize()
                .padding(start = width * StudioLyricsStart, end = width * .045f)
                .graphicsLayer {
                    val p = amount.value
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationY = size.height * (if (lines.isEmpty()) -.045f else -.037f) * (1f - p)
                    scaleX = .78f + .22f * p
                    scaleY = scaleX
                    translationX = size.width * .077f * (1f - p)
                }, contentAlignment = Alignment.CenterStart) {
                if (lines.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.hasMedia && immersive) {
                            Text(state.title, fontWeight = FontWeight.ExtraBold, fontSize = 37.sp,
                                lineHeight = 45.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            if (state.artist.isNotBlank()) Text(state.artist, fontSize = 22.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(when {
                            !state.hasMedia -> "暂未选择歌曲"
                            lyrics.loading -> "正在载入歌词…"
                            lyrics.error != null -> "歌词暂不可用"
                            else -> lyrics.emptyMessage
                        }, color = colors.onSurfaceVariant, fontSize = 20.sp)
                    }
                } else {
                    var lastIndex by remember(layout, lines) { mutableIntStateOf(-1) }
                    val clock = remember(layout) { Animatable(0f) }
                    var motion by remember(layout) { mutableStateOf<TvLyricMotion?>(null) }
                    val duration = MeloXSettingsRuntime.lyricCascadeDurationMs
                    val bounce = MeloXSettingsRuntime.lyricCascadeBounceEnabled
                    LaunchedEffect(layout, index, lines, manual, reduced, readingActive, maxHeight, maxWidth, duration, bounce) {
                        if (manual || !readingActive) {
                            lastIndex = -1
                            return@LaunchedEffect
                        }
                        val current = index.coerceIn(lines.indices)
                        val previous = lastIndex
                        lastIndex = current
                        val rows = layout.layoutInfo.visibleItemsInfo
                        val distance = rows.firstOrNull { it.index == current }?.offset?.toFloat()
                        if (reduced || previous < 0 || distance == null || kotlin.math.abs(current - previous) > 3) {
                            layout.scrollToItem(current)
                        } else if (kotlin.math.abs(distance) > .5f) {
                            val budget = if (LanyinMotionGlobal.tier == LanyinMotionTier.Low) 3 else 6
                            val plan = TvLyricMotion(current, distance, duration,
                                (rows.last().index - current + 1).coerceIn(2, budget))
                            clock.snapTo(0f)
                            motion = plan
                            try {
                                layout.scroll {
                                    var last = 0f
                                    clock.animateTo(plan.totalMs.toFloat(), tween(plan.totalMs, easing = LinearEasing)) {
                                        val next = plan.base(value) * distance
                                        scrollBy(next - last)
                                        last = next
                                    }
                                }
                            } finally { motion = null }
                        }
                    }
                    var reading by remember { mutableStateOf(false) }
                    val remote = if (manual) Modifier
                        .focusProperties { canFocus = !immersive }
                        .onFocusChanged { reading = it.isFocused }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionLeft -> focus.nowPlaying.tryFocus()
                                else -> read(event.key)
                            }
                        }.border(2.dp, if (reading) colors.primary else Color.Transparent, RoundedCornerShape(12.dp))
                        .focusable().padding(horizontal = 12.dp)
                    else Modifier
                    // Type and wrap positions do not change when the controller disappears.
                    val textScale = minOf(maxWidth / 345.dp, maxHeight / 365.dp).coerceIn(.85f, 2.15f)
                    val effects = if (unsynced) null else rememberWideLyricBlur()
                    LazyColumn(state = layout,
                        modifier = Modifier.fillMaxSize().graphicsLayer { translationY = edge.value }.then(remote).testTag("tv-lyrics"),
                        userScrollEnabled = manual,
                        verticalArrangement = Arrangement.spacedBy(maxHeight * .067f),
                        contentPadding = PaddingValues(top = if (manual) maxHeight * .05f else maxHeight * .336f,
                            bottom = if (manual) maxHeight * .05f else maxHeight * .664f)) {
                        itemsIndexed(lines) { i, line ->
                            val bright = unsynced || i == lyrics.index || i in lyrics.activeRows
                            val distance = if (bright) 0 else lyricRowDistance(i, lyrics.index, lyrics.activeRows)
                            Box(Modifier.fillMaxWidth().graphicsLayer {
                                translationY = motion?.shift(i, clock.value) ?: 0f
                            }) {
                                WideLyricDepth(effects, distance, immersive, tvFallback = !unsynced) {
                                    SyncedLyricRow(line, bright, lyrics.timed && !unsynced, inkClock,
                                        sizeMultiplier = textScale, television = true,
                                        viewportAlpha = if (bright && !unsynced) null else ({ layout.edgeOpacity(i) * (.78f + .22f * amount.value) }))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (immersive) {
            // Entering consumes the whole press. Use a dedicated focus target
            // so a second press cannot inadvertently start or pause a track.
            Box(Modifier.fillMaxSize().focusRequester(returnKeys)
                .testTag("tv-immersive")
                .pointerInput(Unit) { detectTapGestures { immersive = false } }
                .semantics { contentDescription = "沉浸歌词，按确认返回控制条" }
                .onPreviewKeyEvent { event ->
                    if (manual && lines.isNotEmpty() && (event.key == Key.DirectionDown || event.key == Key.DirectionUp)) {
                        if (event.type == KeyEventType.KeyDown) read(event.key)
                        return@onPreviewKeyEvent true
                    }
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter,
                        Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight -> {
                            if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) immersive = false
                            true
                        }
                        else -> false
                    }
                }.focusable())
            LaunchedEffect(windowFocused, flight.active) {
                if (flight.active && windowFocused) {
                    repeat(8) {
                        withFrameNanos { }
                        if (returnKeys.tryFocus()) return@LaunchedEffect
                    }
                }
            }
        }
    }
}
