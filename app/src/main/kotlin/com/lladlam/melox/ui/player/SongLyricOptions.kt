package com.lladlam.melox.ui.player

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.provider.bilibili.BilibiliLyricOffsetStore
import com.lladlam.melox.core.provider.bilibili.lyricOffsetKey
import com.lladlam.melox.playback.PlaybackTrackIdentity
import com.lladlam.melox.ui.glass.MeloXIosListRow
import com.lladlam.melox.ui.glass.MeloXLiquidSlider
import com.lladlam.melox.ui.glass.MeloXSettingsDropdown
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

internal val songLyricSources = listOf(
    "" to "跟随全局", "Auto" to "智能匹配", "Current" to "仅当前音源",
    "QQMusic" to "QQ 音乐", "Netease" to "网易云音乐",
    "Kugou" to "酷狗音乐", "AmlL" to "AMLL 逐字库",
)

internal fun songSourceKey(id: MusicResourceId): String =
    id.sourceId.value.length.toString() + ":" + id.sourceId.value + ":" + id.value

internal fun MusicResourceId.songTimingKey(): String =
    lyricOffsetKey() ?: "provider:" + songSourceKey(this)

// null means no external search. Auto is an explicit per-recording choice even
// when automatic lookup is disabled globally.
internal fun resolveSongLookup(override: String?, enabled: Boolean, global: String): String? =
    override?.takeIf { key -> key.isNotEmpty() && songLyricSources.any { it.first == key } }
        ?: global.takeIf { enabled }

internal object SongLyricChoices {
    private var preferences: SharedPreferences? = null
    var revision by mutableIntStateOf(0)
        private set

    fun initialize(context: Context) {
        preferences = context.applicationContext.getSharedPreferences("song_lyric_source", Context.MODE_PRIVATE)
    }

    fun choice(id: MusicResourceId): String {
        revision // observable for the current song's sheet
        return preferences?.getString(songSourceKey(id), null).orEmpty()
    }

    fun lookup(id: MusicResourceId): String? = resolveSongLookup(choice(id),
        MeloXSettingsRuntime.automaticLyricSelectionEnabled, MeloXSettingsRuntime.lyricLookup)

    fun change(id: MusicResourceId, key: String) {
        if (songLyricSources.none { it.first == key } || choice(id) == key) return
        val edit = preferences?.edit() ?: return
        if (key.isEmpty()) edit.remove(songSourceKey(id)) else edit.putString(songSourceKey(id), key)
        edit.apply()
        revision++
    }
}

@Composable
internal fun rememberSongSource(mediaId: String?): String? = remember(mediaId, SongLyricChoices.revision,
    MeloXSettingsRuntime.automaticLyricSelectionEnabled, MeloXSettingsRuntime.lyricLookup) {
    mediaId?.let(PlaybackTrackIdentity::decode)?.let(SongLyricChoices::lookup)
}

internal fun offsetLabel(value: Int) = when {
    value == 0 -> "同步"
    value > 0 -> "提前 ${value} ms"
    else -> "延后 ${-value} ms"
}

@Composable
internal fun SongLyricOptions() {
    // A standalone settings activity has its own composition. In the main
    // window reuse the existing controller, including paused playback.
    val state = LocalMeloXPlaybackState.current ?: rememberMeloXPlaybackUiState(observeVolume = false)
    val mediaId = state.mediaId
    val id = remember(mediaId) { mediaId?.let(PlaybackTrackIdentity::decode) }
    if (id == null) {
        MeloXIosListRow(
            title = "本曲歌词",
            subtitle = "选择歌曲后，可单独设置词源和时间偏移。",
            subtitleMaxLines = 3,
            showTopSeparator = false,
        )
        return
    }
    // Dispose the popup, slider gesture and pending preview together on skip.
    key(id) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        val name = listOf(state.title, state.artist).filter { it.isNotBlank() }.joinToString(" · ")
        MeloXIosListRow(
            title = "本曲歌词",
            subtitle = name.ifBlank { "单曲词源与时间微调" },
            subtitleMaxLines = 3,
            trailing = {
                Text(if (expanded) "收起" else "展开", color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
            },
            showTopSeparator = false,
            onClick = { expanded = !expanded },
        )
        AnimatedVisibility(visible = expanded) {
            SongLyricControls(id)
        }
    }
}

@Composable
private fun SongLyricControls(id: MusicResourceId) {
    Column(Modifier.fillMaxWidth()) {
        MeloXSettingsDropdown(
            title = "本曲词源",
            selected = SongLyricChoices.choice(id),
            items = songLyricSources,
            onSelected = { SongLyricChoices.change(id, it) },
            grouped = true,
        )
        SongTimingControls(id)
    }
}

@Composable
private fun SongTimingControls(id: MusicResourceId) {
    val context = LocalContext.current
    val key = remember(id) { id.songTimingKey() }
    val offset by remember(key) { BilibiliLyricOffsetStore.state(context, key) }
    var preview by remember(key, offset) { mutableIntStateOf(offset) }
    val accent = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("本曲时间", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(offsetLabel(preview), color = accent, fontSize = 13.sp)
        }
        // A preview is not a committed value. Feeding it back to the slider
        // can suppress the final write when the user releases the thumb.
        MeloXLiquidSlider(value = offset.toFloat(), onTransientValueChange = { preview = it.toInt() },
            onValueChange = {
                preview = it.toInt()
                BilibiliLyricOffsetStore.write(context, key, preview)
            }, valueRange = -5000f..5000f, stepSize = 100f, visibilityThreshold = 1f,
            modifier = Modifier.fillMaxWidth(), contentDescription = "本曲歌词时间")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (delta in listOf(-100, 0, 100)) {
                Text(when (delta) { 0 -> "归零"; -100 -> "延后"; else -> "提前" },
                    Modifier.clickable(role = Role.Button) {
                        preview = if (delta == 0) 0 else (offset + delta).coerceIn(-5000, 5000)
                        BilibiliLyricOffsetStore.write(context, key, preview)
                    }.padding(horizontal = 10.dp, vertical = 14.dp), color = accent, fontSize = 14.sp)
            }
        }
        Text(if (id.sourceId.builtIn == MusicSource.Local) "仅限本曲，手动编辑的歌词优先。" else "只对本曲生效，指定词源无结果时可切回智能匹配。",
            color = ink.copy(alpha = .64f), fontSize = 12.sp, lineHeight = 17.sp)
    }
}
