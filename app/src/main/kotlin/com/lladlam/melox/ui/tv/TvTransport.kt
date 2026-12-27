package com.lladlam.melox.ui.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.player.MeloXPlaybackUiState
import com.lladlam.melox.ui.player.rememberTrackFavorite
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

@Composable
internal fun TvTransport(
    state: MeloXPlaybackUiState, focus: TvFocus,
    immersive: () -> Unit, queue: () -> Unit,
) {
    val lyricsKey = remember { androidx.compose.ui.focus.FocusRequester() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 660.dp
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            TransportPill {
                TvKey(MeloXSymbol.Previous, "上一首") { if (state.hasMedia) state.previousTrack() }
                TvKey(if (state.isPlaying) MeloXSymbol.Pause else MeloXSymbol.Play,
                    if (state.isPlaying) "暂停" else "播放",
                    Modifier.focusRequester(focus.nowPlaying).focusProperties { down = lyricsKey }, large = true) {
                    if (state.hasMedia) state.togglePlayPause()
                }
                TvKey(MeloXSymbol.Next, "下一首") { if (state.hasMedia) state.next() }
            }
            TransportPill {
                TvKey(MeloXSymbol.Lyrics, "沉浸歌词", Modifier.focusRequester(lyricsKey)
                    .focusProperties { left = focus.nowPlaying; down = focus.nowPlaying },
                    caption = !narrow, action = immersive)
                TvKey(MeloXSymbol.Queue, "播放队列", action = queue)
                if (state.hasMedia) TvFavorite(state)
                TvKey(MeloXSymbol.Shuffle, if (state.shuffleEnabled) "关闭随机播放" else "随机播放",
                    on = state.shuffleEnabled) { state.toggleShuffle() }
                TvKey(if (state.repeatMode == Player.REPEAT_MODE_ONE) MeloXSymbol.RepeatOne else MeloXSymbol.Repeat,
                    state.repeatModeTitle, on = state.repeatMode != Player.REPEAT_MODE_OFF) { state.cycleRepeatMode() }
            }
        }
    }
}

@Composable
internal fun TransportPill(content: @Composable RowScope.() -> Unit) {
    val profile = glassProfile()
    val glass = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(
        androidx.compose.ui.graphics.Color.White.copy(alpha = .07f + profile.opacity * .31f),
        androidx.compose.ui.graphics.Color.White.copy(alpha = .025f + profile.opacity * .15f)))
    val rim = androidx.compose.ui.graphics.Brush.linearGradient(listOf(
        androidx.compose.ui.graphics.Color.White.copy(alpha = .12f + .62f * profile.light),
        androidx.compose.ui.graphics.Color.White.copy(alpha = .08f),
        androidx.compose.ui.graphics.Color.White.copy(alpha = .07f + .34f * profile.light)))
    Row(Modifier.clip(CircleShape).border(1.dp, rim, CircleShape)
        .meloXLiquidBottomBar(CircleShape, androidx.compose.ui.graphics.Color.Transparent,
            androidx.compose.ui.graphics.Color.Transparent, lensRadius = 15.dp, refractionHeight = 8.dp,
            blurRadius = tvBlurRadius()).background(glass)
        .height(58.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun TvFavorite(state: MeloXPlaybackUiState) {
    val current = rememberTrackFavorite(state)
    val liked = current.liked == true
    TvKey(MeloXSymbol.Heart, if (liked) "取消收藏" else "收藏", on = liked, action = current.toggle)
}

@Composable
private fun TvKey(
    symbol: MeloXSymbol, label: String, modifier: Modifier = Modifier, on: Boolean = false,
    large: Boolean = false, caption: Boolean = false, action: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val lift = animateFloatAsState(if (focused && !MeloXSettingsRuntime.reduceMotion) 1.08f else 1f,
        animationSpec = spring(.88f, 490f), label = "tv-button")
    val color = when {
        focused -> c.surface
        on -> c.primary
        else -> c.onSurface.copy(alpha = if (caption) .8f else 1f)
    }
    val size = if (large) 52.dp else 44.dp
    Row(
        modifier.graphicsLayer { scaleX = lift.value; scaleY = lift.value }
            .onFocusChanged { focused = it.isFocused }.clip(CircleShape)
            .background(if (focused) c.onSurface else c.onSurface.copy(alpha = when {
                large -> .15f
                caption || on -> .085f
                else -> 0f
            }))
            .then(if (focused) Modifier.border(2.dp, c.primary, CircleShape) else Modifier)
            .clickable(role = Role.Button, onClick = action)
            .then(if (caption) Modifier.heightIn(min = 38.dp).padding(horizontal = 10.dp)
                else if (large) Modifier.size(76.dp, 48.dp) else Modifier.size(size))
            .clearAndSetSemantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MeloXSymbolIcon(symbol, Modifier.size(if (caption) 17.dp else if (large) 26.dp else 22.dp),
            color = color,
            variant = if (symbol == MeloXSymbol.Heart && on) MeloXSymbolVariant.Fill else MeloXSymbolVariant.Regular,
            iconSize = when {
            caption -> 14.sp
            large -> 23.sp
            else -> 20.sp
        })
        if (caption) Text(label, color = color, fontSize = 13.sp, maxLines = 1)
    }
}
