package com.lladlam.melox.ui.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.theme.meloXAccent

@Composable
internal fun SwipeTuningSheet(
    visible: Boolean, mode: SwipeMode, track: MusicTrack?, paused: List<SnoozedSong>, historyAvailable: Boolean,
    onMode: (SwipeMode) -> Unit, onSnooze: (MusicTrack) -> Unit, onRestore: (SnoozedSong) -> Unit,
    onDismiss: () -> Unit,
) {
    val accent = meloXAccent()
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = ink.copy(alpha = .66f)
    var managing by remember { mutableStateOf(false) }
    LaunchedEffect(visible) { if (visible) managing = false }
    MeloXGlassSheet(visible = visible, onDismiss = { if (managing) managing = false else onDismiss() }) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (managing) "暂停推荐" else "刷歌偏好", Modifier.weight(1f), fontSize = 22.sp,
                fontWeight = FontWeight.Bold, color = ink)
            TextButton(onClick = { if (managing) managing = false else onDismiss() }) {
                Text(if (managing) "返回" else "完成", color = accent)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), contentPadding = PaddingValues(16.dp, 6.dp, 16.dp, 18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (managing) {
                item {
                    Text(if (paused.isEmpty()) "没有暂停推荐的歌曲" else "恢复后，歌曲可以再次出现在下一批里。",
                        fontSize = 14.sp, color = secondary, modifier = Modifier.padding(6.dp))
                }
                items(paused, key = { it.key }) { song ->
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(song.title, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("还剩 ${song.daysLeft(System.currentTimeMillis())} 天  ·  ${song.artist}",
                                color = secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { onRestore(song) }) { Text("恢复", color = accent) }
                    }
                }
            } else {
                items(SwipeMode.entries) { option ->
                    val chosen = mode == option
                    val enabled = option != SwipeMode.Replay || historyAvailable
                    val hint = when {
                        !enabled -> "需要开启播放历史，在线服务还需登录"
                        option == SwipeMode.Explore && !historyAvailable -> "优先选上一批没出现过的歌曲"
                        else -> option.hint
                    }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp))
                        .background(if (chosen) accent.copy(alpha = .12f) else ink.copy(alpha = .045f))
                        .semantics { selected = chosen }
                        .clickable(enabled = enabled, role = Role.RadioButton) { onMode(option) }
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val symbol = when (option) {
                            SwipeMode.Mix -> MeloXSymbol.AutoMix
                            SwipeMode.Explore -> MeloXSymbol.Sparkles
                            SwipeMode.Replay -> MeloXSymbol.Clock
                        }
                        MeloXSymbolIcon(symbol, Modifier.size(24.dp), if (chosen) accent else secondary)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(option.title, color = if (enabled) ink else secondary, fontWeight = FontWeight.SemiBold)
                            Text(hint, color = secondary, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                        if (chosen) MeloXSymbolIcon(MeloXSymbol.Check, Modifier.size(20.dp), accent, iconSize = 18.sp)
                    }
                }
                if (track != null) item {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                        .clickable { onSnooze(track) }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(32.dp).background(ink.copy(alpha = .06f), CircleShape), contentAlignment = Alignment.Center) {
                            MeloXSymbolIcon(MeloXSymbol.Moon, Modifier.size(19.dp), ink, iconSize = 17.sp)
                        }
                        Column(Modifier.padding(start = 10.dp)) {
                            Text("这首歌暂停推荐 30 天", color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(track.title + " · " + track.artistText, color = secondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("仅对刷歌生效，不影响收藏", color = secondary,
                            fontSize = 12.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { managing = true }) { Text("已暂停 ${paused.size} 首", color = accent) }
                    }
                }
            }
        }
    }
}
