package com.lladlam.melox.ui.tablet

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.playback.PlaybackTrackIdentity
import com.lladlam.melox.core.lyrics.seekPositionMs
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.theme.MeloXBrandLogo
import kotlinx.coroutines.delay

/** The passive half of a tablet, until a detail page takes its place.
 * Shares the controller and metadata with the phone. It never starts or restores a queue. */
@Composable
internal fun TabletListeningPane(
    state: MeloXPlaybackUiState,
    active: Boolean,
    lyrics: Boolean,
    selectLyrics: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val media = state.mediaId
    val reduction = MeloXSettingsRuntime.reduceMotion
    val tint = remember(colors) {
        Brush.verticalGradient(listOf(colors.primary.copy(alpha = .085f), colors.background))
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(tint).testTag("tablet-listening")
        .windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
        val tight = maxWidth < 365.dp || maxHeight < 515.dp
        if (media == null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MeloXBrandLogo(if (tight) 75.dp else 94.dp)
                Text("正在播放", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text("选一首歌，在这里看歌词和队列", fontSize = 15.sp, color = colors.onSurfaceVariant)
            }
            return@BoxWithConstraints
        }
        val id = remember(media) { PlaybackTrackIdentity.decode(media) }
        val open = LocalMeloXOpenPlayerFromSong.current
        val origin = remember(media) { "tablet-listening:$media" }
        val bottomPad = if (MeloXSettingsRuntime.splitMiniPlayerPosition.let { it.right && it.vertical == 1 } ||
            splitNavigation().let { it.right && it.vertical == 1 }) 83.dp else 8.dp
        val gutter = if (tight) 13.dp else 24.dp
        Column(Modifier.widthIn(max = 740.dp).fillMaxWidth().fillMaxHeight()
            .padding(start = gutter, end = gutter, top = gutter, bottom = bottomPad),
            verticalArrangement = Arrangement.spacedBy(if (tight) 8.dp else 16.dp)) {
            val card = colors.surfaceContainerHigh
            Row(Modifier.fillMaxWidth().songContainerOrigin(origin, 22.dp, card)
                .clip(RoundedCornerShape(22.dp)).background(card)
                .clickable(enabled = id != null && open != null, role = Role.Button, onClickLabel = "打开全屏播放器") {
                    if (id != null) open?.invoke(origin, id)
                }.padding(if (tight) 10.dp else 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (tight) 10.dp else 16.dp)) {
                Artwork(state.artworkUrl, Modifier.size(if (tight) 64.dp else 98.dp)
                    .songArtworkOrigin(origin, 12.dp).clip(RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (!tight) Text(if (state.isPlaying) "正在播放" else "当前歌曲", color = colors.primary,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(state.title.ifBlank { "Lunora" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Bold, color = colors.onSurface, fontSize = if (tight) 17.sp else 21.sp)
                    Text(state.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = colors.onSurfaceVariant, fontSize = 14.sp)
                }
                MeloXSymbolIcon(MeloXSymbol.ChevronRight, Modifier.size(18.dp), colors.onSurfaceVariant, iconSize = 16.sp)
            }
            MeloXGlassSegmentedControl(listOf("播放队列", "歌词"), if (lyrics) 1 else 0,
                { selectLyrics(it == 1) }, Modifier.fillMaxWidth())
            Crossfade(lyrics, Modifier.weight(1f).fillMaxWidth(),
                animationSpec = tween(if (reduction) 0 else 190), label = "tablet-details") { text ->
                if (text) TabletLyrics(state, active && lyrics, tight)
                else CompositionLocalProvider(LocalQueueInk provides colors.onSurface) {
                    MeloXQueuePanel(state, Modifier.fillMaxSize().testTag("tablet-queue"),
                        showSongHeader = false, interactive = active && !lyrics, compact = tight)
                }
            }
        }
    }
}

@Composable
private fun TabletLyrics(state: MeloXPlaybackUiState, active: Boolean, compact: Boolean) {
    val lyrics = rememberAlternativeLyrics(state, active)
    val clock = rememberLineInkClock(state, lyrics, active)
    val colors = MaterialTheme.colorScheme
    val reduced = MeloXSettingsRuntime.reduceMotion || MeloXSettingsRuntime.lyricReduceMotion
    BoxWithConstraints(Modifier.fillMaxSize().testTag("tablet-lyrics"), contentAlignment = Alignment.Center) {
        if (lyrics.lines.isEmpty()) {
            Text(when {
                lyrics.loading -> "正在读取歌词…"
                lyrics.error != null -> "暂时无法读取歌词"
                else -> lyrics.emptyMessage
            }, color = colors.onSurfaceVariant)
            return@BoxWithConstraints
        }
        val list = key(state.mediaId) { rememberLazyListState() }
        val dragging by list.interactionSource.collectIsDraggedAsState()
        val unsynced = lyrics.isUnsynchronized
        val target = (lyrics.activeRows.minOrNull() ?: lyrics.index).coerceIn(lyrics.lines.indices)
        var following by remember(state.mediaId) { mutableStateOf(true) }
        LaunchedEffect(dragging, list, list.isScrollInProgress, active) {
            if (!active) return@LaunchedEffect
            if (dragging) following = false
            else if (!following && !list.isScrollInProgress) {
                delay(3_500)
                following = true
            }
        }
        val auto = !unsynced && MeloXSettingsRuntime.lyricAutoFollowEnabled
        val effects = if (auto && following) rememberWideLyricBlur() else null
        LaunchedEffect(state.mediaId, list, active, target, following, auto, reduced, dragging, maxHeight, maxWidth) {
            if (!active || dragging || !following || !auto) return@LaunchedEffect
            if (reduced || kotlin.math.abs(list.firstVisibleItemIndex - target) > 3) list.scrollToItem(target)
            else list.animateScrollToItem(target)
        }
        val space = if (!auto) 8.dp else maxHeight * .3f
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(
            top = space, bottom = if (!auto) space else maxHeight * .69f),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(lyrics.lines) { i, line ->
                val highlighted = unsynced || i == lyrics.index || i in lyrics.activeRows
                Box(Modifier.fillMaxWidth().clickable(enabled = active && !unsynced, onClickLabel = "跳到这一句") {
                    state.seekTo(line.seekPositionMs(lyrics.advanceMs))
                    following = true
                }.padding(vertical = 3.dp)) {
                    val distance = if (highlighted) 0 else lyricRowDistance(i, lyrics.index, lyrics.activeRows)
                    WideLyricDepth(effects, distance, false) {
                        SyncedLyricRow(line, highlighted, lyrics.timed && !unsynced, clock,
                            sizeMultiplier = if (compact) .72f else .85f)
                    }
                }
            }
        }
    }
}
