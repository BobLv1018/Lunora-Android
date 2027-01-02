package com.lladlam.melox.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lladlam.melox.ui.artwork.MoonlitCover
import com.lladlam.melox.ui.glass.playerControlGlass
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
internal fun LandscapeQueue(state: MeloXPlaybackUiState, active: Boolean) {
    val queue = state.queue
    var covers by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        if (queue.size > 1) {
            Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.selectableGroup().playerControlGlass(Color.Black.copy(.16f), enabled = false)
                    .background(Color(0x80111520), CircleShape)
                    .padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (wall in listOf(false, true)) {
                        val selected = wall == covers
                        Box(Modifier.testTag(if (wall) "wide-queue-covers" else "wide-queue-list")
                            .clip(CircleShape).background(if (selected) Color.White.copy(.93f) else Color.Transparent)
                            .selectable(selected, enabled = active, role = Role.Tab, onClick = { covers = wall })
                            .height(32.dp).widthIn(min = 60.dp).padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center) {
                            Text(if (wall) "3D 封面" else "列表", fontSize = 13.sp, maxLines = 1,
                                fontWeight = FontWeight.SemiBold, color = if (selected) Color(0xff1b1c21) else Color.White)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("${queue.size} 首", color = LocalQueueInk.current.copy(.7f), fontSize = 12.sp, maxLines = 1)
            }
        }
        if (covers && queue.size > 1) {
            QueueCoverWall(state, queue, active)
        } else {
            MeloXQueuePanel(state = state, modifier = Modifier.fillMaxSize(), showSongHeader = false,
                interactive = active, compact = true)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun QueueCoverWall(state: MeloXPlaybackUiState, entries: List<MeloXQueueEntry>, active: Boolean) {
    val current = state.currentIndex
    val position = current.coerceIn(entries.indices)
    val row = rememberLazyListState(position)
    val reduced = MeloXSettingsRuntime.reduceMotion
    val scope = rememberCoroutineScope()
    suspend fun centerItem(index: Int) {
        if (reduced || abs(row.firstVisibleItemIndex - index) > 5) row.scrollToItem(index)
        else row.animateScrollToItem(index)
    }
    val center by remember(row) { derivedStateOf {
        row.layoutInfo.visibleItemsInfo.minByOrNull { abs(it.offset) }?.index ?: row.firstVisibleItemIndex
    } }
    val focused = entries[center.coerceIn(entries.indices)]
    val ink = LocalQueueInk.current

    BoxWithConstraints(Modifier.fillMaxSize().testTag("wide-queue-wall")) {
        // Measure against the lyrics pane itself, after header, controls and cutouts.
        val labelHeight = with(LocalDensity.current) { 21.sp.toDp() }
        val artist = maxHeight >= 78.dp + labelHeight * 2
        val caption = labelHeight * (if (artist) 2 else 1)
        val edge = minOf(206.dp, maxWidth * .45f, maxHeight - caption - 10.dp).coerceAtLeast(1.dp)
        val shape = RoundedCornerShape(minOf(13.dp, edge * .1f))
        val inset = (maxWidth - edge) / 2
        LaunchedEffect(active, position, entries[position].entryId, edge) {
            if (active) centerItem(position)
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().height(edge),
                state = row, userScrollEnabled = active,
                contentPadding = PaddingValues(horizontal = inset),
                horizontalArrangement = Arrangement.spacedBy(-edge * .31f),
                flingBehavior = rememberSnapFlingBehavior(row),
            ) {
                itemsIndexed(entries, key = { _, entry -> entry.entryId }) { index, entry ->
                    val isCurrent = index == current
                    Box(Modifier.size(edge).zIndex(-abs(index - center).toFloat()).graphicsLayer {
                        val x = row.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset ?: 0
                        val offset = x / (size.width * .69f).coerceAtLeast(1f)
                        val near = offset.coerceIn(-1f, 1f)
                        val far = (abs(offset) - 1f).coerceIn(0f, 1f)
                        cameraDistance = 7f * density
                        rotationY = if (reduced) 0f else -near * 38f
                        scaleX = 1f - abs(near) * .21f - far * .15f
                        scaleY = scaleX
                        alpha = 1f - abs(near) * .25f - far * .3f
                    }.clip(shape).border(1.dp, Color.White.copy(if (isCurrent) .66f else .14f), shape)
                        .semantics { contentDescription = listOf(entry.title, entry.artist).filter { it.isNotBlank() }.joinToString("，") }
                        .clickable(enabled = active, role = Role.Button, onClickLabel = if (isCurrent) "定位当前歌曲" else "播放") {
                            // Re-resolve the occurrence after a queue edit, including repeated tracks.
                            val target = state.queue.indexOfFirst {
                                it.entryId == entry.entryId && it.mediaId == entry.mediaId
                            }
                            if (target < 0) return@clickable
                            if (target == state.currentIndex) {
                                scope.launch { centerItem(target) }
                            } else {
                                state.playQueueIndex(target, entry.mediaId)
                            }
                        }) {
                        Artwork(entry.artworkUrl, Modifier.fillMaxSize(),
                            placeholder = remember(entry.title) { MoonlitCover(entry.title) })
                        if (isCurrent) {
                            Row(Modifier.align(Alignment.BottomEnd).padding(5.dp).size(22.dp)
                                .background(Color.Black.copy(.62f), CircleShape).semantics { contentDescription = "当前歌曲" },
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                for (bar in listOf(6, 12, 9)) {
                                    Box(Modifier.padding(horizontal = 1.dp).width(2.dp).height(bar.dp)
                                        .background(Color.White, CircleShape))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(focused.title, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = ink)
            if (artist) Text(focused.artist, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = ink.copy(.72f))
        }
    }
}
