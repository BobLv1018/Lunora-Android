package com.lladlam.melox.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.playback.OutputStatus
import com.lladlam.melox.ui.glass.playerControlGlass
import androidx.compose.ui.platform.LocalDensity
import com.lladlam.melox.playback.PlaybackTrackIdentity

@Composable
internal fun OutputRouteButton(
    state: MeloXPlaybackUiState, modifier: Modifier = Modifier, compact: Boolean = false,
    ink: Color = if (MaterialTheme.colorScheme.surface.luminance() < .5f) Color.White else Color(0xffe6edf7),
) {
    val device = rememberPlayerRoute()
    val shape = RoundedCornerShape(50)
    val enabled = LocalMeloXPlayerControlsEnabled.current
    val density = LocalDensity.current
    Column(modifier.width(if (compact) 76.dp else 88.dp).height(if (compact) 40.dp else 48.dp)
        .playerControlGlass(Color.White.copy(alpha = .06f), shape, enabled)
        .clip(shape)
        .semantics { contentDescription = "播放设备，" + device.path + "，" + device.name }
        .clickable(enabled = enabled, role = Role.Button) { state.showOutputPicker = true }
        .padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        OutputGlyph(device.icon, ink.copy(alpha = .91f), Modifier.size(if (compact) 21.dp else 25.dp))
        Text(device.name, color = ink.copy(alpha = .81f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Medium,
            fontSize = with(density) { minOf(if (compact) 10.sp.toDp() else 11.sp.toDp(), 13.dp).toSp() },
            lineHeight = with(density) { 15.dp.toSp() })
    }
}

@Composable
internal fun OutputPath(state: MeloXPlaybackUiState, color: Color, fallbackName: String) {
    val device = rememberPlayerRoute()
    val backend by OutputStatus.message.collectAsState()
    val service = remember(state.mediaId) { state.mediaId?.let(PlaybackTrackIdentity::decode)?.sourceId?.displayName }
    val path = listOfNotNull(service, backend.takeIf { !device.remote && it.isNotBlank() }, device.path)
        .joinToString("  ›  ")
    OutputGlyph(device.icon, color, Modifier.size(26.dp))
    Column(Modifier.padding(start = 14.dp)) {
        Text(device.name.ifBlank { fallbackName }, color = color, fontWeight = FontWeight.Medium, fontSize = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(path, color = color.copy(alpha = .72f), fontSize = 12.sp, lineHeight = 16.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

// Transparent vector silhouettes in a 32-unit view box. Cutouts are unpainted.
@Composable
internal fun OutputGlyph(icon: OutputIcon, ink: Color, modifier: Modifier) {
    Canvas(modifier) {
        scale(size.minDimension / 32f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 2.5f, cap = StrokeCap.Round)
            fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, outline: Boolean = false) {
                val corner = CornerRadius(r)
                if (outline) drawRoundRect(ink, Offset(x,y), Size(w,h),corner, style = stroke)
                else drawRoundRect(ink, Offset(x,y), Size(w,h),corner)
            }
            fun line(x: Float, y: Float, X: Float, Y: Float) =
                drawLine(ink, Offset(x, y), Offset(X, Y), 2.5f, StrokeCap.Round)
            when (icon) {
                OutputIcon.Stems, OutputIcon.Buds, OutputIcon.Open, OutputIcon.Wired -> {
                    for (side in listOf(1f, -1f)) scale(side, 1f, Offset(16f, 16f)) {
                        when (icon) {
                            OutputIcon.Buds -> {
                                rect(2f, 7f, 11f, 15f, 5.5f, true)
                                drawCircle(ink, 2f, Offset(7.5f, 13f))
                                line(9f, 22f, 11f, 25f)
                            }
                            OutputIcon.Open -> {
                                drawArc(ink, 80f, 275f, false, Offset(2f, 5f), Size(11f, 21f), style = stroke)
                                rect(7f, 11f, 7f, 9f, 3.5f)
                                rect(6f, 23f, 7f, 5f, 2.5f)
                            }
                            else -> {
                                rect(2f, 4f, 10f, 10f, 5f, true)
                                rect(12f, 6f, 3f, 6f, 1.5f)
                                rect(6f, 13f, 4.5f, 14f, 2.25f)
                                line(5f, 8f, 6f, 7f)
                                if (icon == OutputIcon.Wired) line(8f, 24f, 10f, 31f)
                            }
                        }
                    }
                }
                OutputIcon.Headphones -> {
                    drawArc(ink, 180f, 180f, false, Offset(3f, 3f), Size(26f, 28f), style = stroke)
                    rect(2f, 15f, 8f, 13f, 3.5f)
                    rect(22f, 15f, 8f, 13f, 3.5f)
                }
                OutputIcon.Phone -> {
                    rect(8f, 2f, 16f, 28f, 4f, true)
                    line(14f, 6f, 18f, 6f)
                    line(14f, 26f, 18f, 26f)
                }
                OutputIcon.Speaker -> {
                    rect(6f, 2f, 20f, 28f, 4f, true)
                    drawCircle(ink, 5f, Offset(16f, 20f), style = stroke)
                    drawCircle(ink, 2f, Offset(16f, 8f))
                }
                OutputIcon.Car -> {
                    rect(3f, 13f, 26f, 11f, 3f, true)
                    line(5f, 13f, 9f, 6f)
                    line(9f, 6f, 23f, 6f)
                    line(23f, 6f, 27f, 13f)
                    for (x in listOf(8f, 24f)) {
                        line(x, 25f, x, 27f)
                        drawCircle(ink, 1.7f, Offset(x, 18f))
                    }
                }
                OutputIcon.Usb -> {
                    rect(9f, 10f, 14f, 14f, 3f, true)
                    line(12f, 4f, 12f, 9f)
                    line(20f, 4f, 20f, 9f)
                    line(16f, 24f, 16f, 30f)
                }
            }
        }
    }
}
