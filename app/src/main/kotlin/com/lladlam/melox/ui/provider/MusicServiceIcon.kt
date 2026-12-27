package com.lladlam.melox.ui.provider

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.lladlam.melox.R
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.ui.theme.isMeloXDarkTheme

// Transparent vector artwork. The surrounding label already supplies the accessible name.
// QQ/Kugou: https://worldvectorlogo.com/logo/qq-music-1 and /logo/kugou.
// Apple Music, Bilibili, Jellyfin, NetEase, Spotify, YouTube Music: https://simpleicons.org (v15).
@Composable
internal fun MusicServiceIcon(source: MusicSource, modifier: Modifier = Modifier.size(25.dp), onAccent: Boolean = false) {
    val dark = isMeloXDarkTheme()
    fun tint(light: Long, night: Long) = Color(if (dark) night else light)
    val (asset, color) = when (source) {
        MusicSource.QQMusic -> R.drawable.service_qq to tint(0xFF00A655, 0xFF008749)
        MusicSource.Netease -> R.drawable.service_netease to tint(0xFFE32432, 0xFFFF616A)
        MusicSource.Kugou, MusicSource.KugouLite -> R.drawable.service_kugou to tint(0xFF027BD8, 0xFF60C8FF)
        MusicSource.Kuwo -> R.drawable.service_kuwo to tint(0xFFC38800, 0xFFFFD046)
        MusicSource.AppleMusic -> R.drawable.service_applemusic to tint(0xFFE93157, 0xFFFF6D84)
        MusicSource.Bilibili -> R.drawable.service_bilibili to tint(0xFFE5477C, 0xFFFF8CB5)
        MusicSource.Spotify -> R.drawable.service_spotify to tint(0xFF149444, 0xFF1ED760)
        MusicSource.YouTubeMusic -> R.drawable.service_youtubemusic to tint(0xFFEA1423, 0xFFFF5757)
        MusicSource.Jellyfin -> R.drawable.service_jellyfin to tint(0xFF6E50CC, 0xFFAA98FF)
        MusicSource.Qishui -> R.drawable.service_qishui to tint(0xFF17191C, 0xFF222B2C)
        MusicSource.Local -> R.drawable.service_local to tint(0xFF536D91, 0xFFB4CBE6)
    }
    Box(modifier) {
        if (source == MusicSource.QQMusic || source == MusicSource.Qishui) {
            Canvas(Modifier.matchParentSize()) {
                if (source == MusicSource.QQMusic) {
                    val r = size.minDimension * (235f / 492f)
                    drawCircle(Brush.verticalGradient(if (dark) listOf(Color(0xFFFFEB56), Color(0xFFFFBD30))
                        else listOf(Color(0xFFFEDA24), Color(0xFFFBBE0A))),
                        radius = r, center = Offset(center.x, size.height - r))
                } else {
                    drawCircle(Brush.linearGradient(listOf(Color(0xFFFFEF40), Color(0xFF12FFC7))),
                        radius = size.minDimension * if (dark) .5f else .46f)
                }
            }
        }
        Icon(painterResource(asset), contentDescription = null,
            tint = if (onAccent && source == MusicSource.Netease) Color.White else color,
            modifier = Modifier.matchParentSize())
    }
}
