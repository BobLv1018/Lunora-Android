package com.lladlam.melox.ui.library

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import com.lladlam.melox.ui.glass.MeloXGlassSelectionItem
import com.lladlam.melox.ui.glass.MeloXGlassSelectionPopup
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// Persist only presentation IDs, never titles of songs or account information.
internal fun shelfOrder(available: List<String>, promoted: List<String>): List<String> =
    (promoted.filter { it in available } + available).distinct()

internal fun moveShelf(ids: List<String>, from: String, to: String): List<String> {
    val target = ids.indexOf(to)
    if (from !in ids || target < 0 || from == to) return ids
    return ids.toMutableList().apply { remove(from); add(target, from) }
}

@Stable
internal class ShelfLayout(val list: LazyListState, initial: List<String>,
    private val homeOrder: List<String>?, private val saveOrder: (List<String>) -> Unit,
    private val save: (List<String>) -> Unit) {
    var cards by mutableStateOf(initial)
        private set
    var dragged by mutableStateOf<String?>(null)
    val home = homeOrder != null
    var order by mutableStateOf(homeOrder ?: emptyList())
        private set
    fun preview(next: List<String>) { if (home) order = next else cards = next }
    fun commit() { if (home) saveOrder(order) else save(cards) }
    fun move(ids: List<String>, from: String, to: String) {
        val sequence = if (home) {
            val moved = moveShelf(ids, from, to)
            val rest = moved.iterator()
            order.map { if (it in ids) rest.next() else it } + rest.asSequence().toList()
        } else moveShelf(cards, from, to)
        preview(sequence)
    }
    fun update(next: List<String>) {
        if (cards == next) return
        cards = next
        save(next)
    }
    fun key(id: String) = "section-$id"
}

@Composable
internal fun rememberShelfLayout(page: String, list: LazyListState, defaults: List<String> = emptyList(), home: Boolean = false): ShelfLayout {
    val app = LocalContext.current.applicationContext
    return remember(app, page, list, home) {
        val key = "shelves_v1_$page"
        val initial = MeloXSettingsPreferences.string(app, key, defaults.joinToString("|"))
            .split('|').filter(String::isNotBlank).distinct()
        val orderKey = "home_order_v1_$page"
        val order = if (home) MeloXSettingsPreferences.string(app, orderKey, initial.joinToString("|"))
            .split('|').filter(String::isNotBlank).distinct() else null
        ShelfLayout(list, initial, order, { MeloXSettingsPreferences.setString(app, orderKey, it.joinToString("|")) }) { MeloXSettingsPreferences.setString(app, key, it.joinToString("|")) }
    }
}

// One keyed LazyColumn item per section. Keep the item under the pointer by
// compensating layout changes when neighbours swap or the viewport scrolls.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ShelfRegion(layout: ShelfLayout, id: String, available: List<String>,
                         modifier: Modifier = Modifier, body: @Composable (Boolean) -> Unit) {
    val card = id in layout.cards
    val list = layout.list
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val current by rememberUpdatedState(available)
    var anchor by remember { mutableStateOf(IntRect.Zero) }
    var menu by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(0f) }
    var handle by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val reduced = MeloXSettingsRuntime.reduceMotion
    val promoted = if (layout.home) available else layout.cards.filter { it in available }
    fun toggle() {
        layout.update(if (card) layout.cards - id else layout.cards + id)
        val slot = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == layout.key(id) }
        if (!layout.home && !card && slot != null && available.size > 1) {
            val first = slot.index - available.indexOf(id)
            val next = (first + promoted.size).coerceAtLeast(0)
            scope.launch {
                withFrameNanos { }
                if (reduced) list.scrollToItem(next) else list.animateScrollToItem(next)
            }
        }
    }
    val settle = remember { androidx.compose.animation.core.Animatable(0f) }
    // The card stays under the pointer. Only its neighbours use lazy placement animation.
    fun reorder(): Boolean {
        val rows = list.layoutInfo.visibleItemsInfo
        val item = rows.firstOrNull { it.key == layout.key(id) } ?: return false
        val delta = position - item.offset
        val step = if (delta > 0) 1 else -1
        val active = if (layout.home) current else layout.cards.filter { it in current }
        val target = active.getOrNull(active.indexOf(id) + step) ?: return false
        val peer = rows.firstOrNull { it.key == layout.key(target) } ?: return false
        // Wait for the last swap to be measured before testing the next midpoint.
        if (peer.index != item.index + step) return false
        val leading = if (step > 0) position + item.size else position
        if ((leading - peer.offset - peer.size / 2f) * step < maxOf(1f, peer.size * .055f)) return false
        val first = list.firstVisibleItemIndex
        if (first == item.index || first == peer.index)
            list.requestScrollToItem(first, list.firstVisibleItemScrollOffset)
        layout.move(active, id, target)
        return true
    }
    LaunchedEffect(dragging) {
        if (!dragging) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val seconds = ((now - previous) / 1e9f).coerceIn(0f, .035f)
            previous = now
            if (reorder()) continue
            val info = list.layoutInfo
            val y = position + handle
            val start = info.viewportStartOffset.toFloat()
            val end = info.viewportEndOffset.toFloat()
            val band = minOf(with(density) { 76.dp.toPx() }, (end - start) * .25f)
            if (band <= 0f) continue
            val speed = ((y - y.coerceIn(start + band, end - band)) / band).coerceIn(-1f, 1f)
            val active = if (layout.home) current else layout.cards.filter { it in current }
            val index = active.indexOf(id)
            if ((speed < 0 && index > 0) || (speed > 0 && index < active.lastIndex))
                list.scrollBy(speed * seconds * with(density) { 680.dp.toPx() })
        }
    }
    Box(modifier.fillMaxWidth().zIndex(if (dragging || settle.isRunning) 5f else 0f).onGloballyPositioned { c ->
            if (!menu) {
                val point = c.positionInWindow().round()
                anchor = with(density) { IntRect(point, IntSize((c.size.width - 16.dp.roundToPx()).coerceAtLeast(1), 44.dp.roundToPx())) }
            }
        }.semantics { onLongClick("更改列表样式") { menu = true; true } }
        .pointerInput(layout, id, card) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == layout.key(id) }
                val startY = row?.offset?.toFloat() ?: 0f
                position = startY
                handle = press.position.y
                val original = if (layout.home) layout.order else layout.cards
                var released = false
                val x = anchor.left + press.position.x.roundToInt()
                val y = anchor.top + press.position.y.roundToInt()
                val r = 18.dp.roundToPx()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                // Claim UP before the nested card's clickable can open a destination.
                // Before the timeout, scrolling and regular taps stay with the child.
                var moved = false
                var last = press.position
                try {
                    while (true) {
                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == press.id } ?: break
                        if (change.isConsumed || event.changes.size != 1) break
                        val delta = change.position - change.previousPosition
                        change.consume()
                        if (!change.pressed) {
                            released = true
                            if (!moved) {
                                anchor = IntRect(x-r,y-r,x+r,y+r)
                                menu = true
                            }
                            break
                        }
                        position += delta.y
                        last += delta
                        if ((last - press.position).getDistance() > viewConfiguration.touchSlop) moved = true
                        if (moved && !dragging && (if (layout.home) current.size > 1 else card && original.count { it in current } > 1) && row != null) {
                            layout.dragged = id
                            dragging = true
                        }
                    }
                } finally {
                    if (dragging) {
                        val slot = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == layout.key(id) }
                        val offset = position - (slot?.offset ?: position.roundToInt())
                        if (!released) layout.preview(original) else if (original != (if (layout.home) layout.order else layout.cards)) layout.commit()
                        layout.dragged = null
                        dragging = false
                        if (released && !reduced) scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                            settle.snapTo(offset)
                            settle.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 560f))
                        }
                    }
                }
            }
        }.graphicsLayer {
            val slot = if (dragging) list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == layout.key(id) } else null
            translationY = if (slot != null) position - slot.offset else settle.value
            scaleX = if (dragging && !reduced) .97f else 1f
            scaleY = scaleX
            alpha = if (dragging) .94f else 1f
        }) {
        body(card)
        MeloXGlassSelectionPopup(menu, anchor, buildList {
            add(MeloXGlassSelectionItem(if (card) "恢复普通列表" else "转换为 3D 卡片") { toggle() })
            if ((layout.home || card) && promoted.size > 1) {
                val i = promoted.indexOf(id)
                if (i > 0) add(MeloXGlassSelectionItem("上移") { layout.move(promoted, id, promoted[i-1]); layout.commit() })
                if (i in 0 until promoted.lastIndex) add(MeloXGlassSelectionItem("下移") { layout.move(promoted, id, promoted[i+1]); layout.commit() })
            }
        }, onDismiss = { menu = false })
    }
}

/** Standalone lists keep their own paging, swipe actions and row long-press menus. */
@Composable
internal fun ListPresentation(layout: ShelfLayout, count: Int,
                              ink: androidx.compose.ui.graphics.Color = LocalContentColor.current, unit: String = "首") {
    ShelfRegion(layout, "tracks", listOf("tracks")) { flow ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("$count $unit", Modifier.weight(1f), fontSize = 13.sp, color = ink.copy(alpha = .68f))
            TextButton(onClick = { layout.update(if (flow) emptyList() else listOf("tracks")) }) {
                Text(if (flow) "切换列表" else "3D 卡片", color = ink, fontSize = 13.sp)
            }
        }
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.trackFlow(
    layout: ShelfLayout, songs: List<com.lladlam.melox.core.model.SearchSong>,
    prefix: String, play: (Int) -> Unit,
) {
    item("display-style") { ListPresentation(layout, songs.size) }
    if ("tracks" in layout.cards) item(layout.key("tracks")) {
        ShelfRegion(layout, "tracks", listOf("tracks")) {
            Column { CoverFlow(remember(songs) { songs.map { it.shelfEntry() } }, prefix) { i, _ -> play(i) } }
        }
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.mediaFlow(
    layout: ShelfLayout, entries: List<ShelfEntry>, open: (Int) -> Unit
) {
    item("display-style") { ListPresentation(layout, entries.size, unit = "项") }
    if ("tracks" in layout.cards) item(layout.key("tracks")) {
        ShelfRegion(layout, "tracks", listOf("tracks")) {
            Column { CoverFlow(entries, "search-media", origin = { it.id }) { i, _ -> open(i) } }
        }
    }
}
