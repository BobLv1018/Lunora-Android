package com.lladlam.melox.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import com.lladlam.melox.core.lyrics.LyricAgentAlignment
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.lyrics.LyricLine

@Composable
internal fun MeloXUnsynchronizedLyrics(
    lines: List<LyricLine>, modifier: Modifier = Modifier, onLongPress: ((Int) -> Unit)? = null,
) {
    fun alignment(side: LyricAgentAlignment?) = when (side) {
        LyricAgentAlignment.Flipped -> TextAlign.Right
        LyricAgentAlignment.Center -> TextAlign.Center
        else -> TextAlign.Left
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 28.dp, vertical = 32.dp)) {
        item {
            Text("歌词暂无时间轴 · 可手动滚动", color = Color.White.copy(alpha = .55f),
                fontSize = 14.sp, modifier = Modifier.padding(bottom = 24.dp))
        }
        itemsIndexed(lines) { index, line ->
            val gestures = if (onLongPress == null) Modifier else Modifier.pointerInput(index, onLongPress) {
                detectTapGestures(onLongPress = { onLongPress(index) })
            }
            Column(Modifier.fillMaxWidth().then(gestures).padding(bottom = 16.dp)) {
                Text(line.text, color = Color.White.copy(alpha = .85f),
                    fontSize = if (line.agent?.id == "local:bg") 17.sp else 25.sp,
                    lineHeight = 36.sp, modifier = Modifier.fillMaxWidth(), textAlign = alignment(line.agent?.alignment))
                line.accompaniment.forEach { voice ->
                    Text(voice.text, color = Color.White.copy(alpha = .7f), fontSize = 17.sp,
                        lineHeight = 24.sp, modifier = Modifier.fillMaxWidth(), textAlign = alignment(voice.agent?.alignment))
                }
            }
        }
    }
}
