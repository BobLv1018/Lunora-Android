package com.lladlam.melox.ui.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.MeloXAppVisibility
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.playback.MeloXAutoMixAudioAnalyzer
import com.lladlam.melox.playback.PlaybackTrackIdentity
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import java.nio.ByteOrder
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal fun classicTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

internal fun classicSeekPosition(fraction: Float, duration: Long): Long? {
    if (duration <= 0L || !fraction.isFinite()) return null
    return (fraction.toDouble().coerceIn(0.0, 1.0) * duration).roundToLong()
}

@Composable
internal fun ClassicSeek(
    state: MeloXPlaybackUiState, ink: Color, accent: Color, enabled: Boolean, quality: () -> Unit, height: Dp,
) {
    val id = state.mediaId
    val duration = state.durationMs
    var scrub by remember(id, duration) { mutableStateOf<Long?>(null) }
    val available = enabled && duration > 0 && !state.isInTransition && id != null
    val foreground = MeloXAppVisibility.isForeground
    val samples = rememberClassicSamples(id, duration, enabled && foreground)
    val shown = scrub ?: state.presentationPositionMs()
    val progress = if (duration > 0) (shown.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val phase = remember { mutableFloatStateOf(0f) }
    val animate = samples == null && enabled && foreground && state.isPlaying && !MeloXSettingsRuntime.reduceMotion
    LaunchedEffect(animate) {
        if (animate) while (isActive) {
            phase.floatValue = (SystemClock.elapsedRealtime() % 1600L) / 1600f
            delay(42)
        }
    }
    Column(Modifier.fillMaxWidth().height(height).dockPart(DockPart.Progress)) {
        Canvas(Modifier.fillMaxWidth().weight(1f)
            .semantics {
                contentDescription = "播放进度"
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                if (available) setProgress { value ->
                    val target = classicSeekPosition(value, duration)
                    target != null && state.mediaId == id && state.trySeekTo(target)
                }
            }
            .pointerInput(id, available, duration) {
                if (!available) return@pointerInput
                try {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        scrub = classicSeekPosition(down.position.x / size.width, duration)
                        while (true) {
                            val event = awaitPointerEvent()
                            val p = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (p.isConsumed || event.changes.size > 1) break
                            scrub = classicSeekPosition(p.position.x / size.width, duration)
                            p.consume()
                            if (!p.pressed) {
                                if (state.mediaId == id && !state.isInTransition) scrub?.let(state::trySeekTo)
                                break
                            }
                        }
                        scrub = null
                    }
                } finally { scrub = null }
            }
        ) {
            val pad = min(5.dp.toPx(), size.width / 2)
            val w = size.width - pad * 2
            val y = center.y
            val tick = pad + w * progress
            if (w <= 0f || y <= 0f) return@Canvas
            if (samples != null) {
                val gap = w / samples.size
                samples.forEachIndexed { i, amplitude ->
                    val x = pad + gap * (i + .5f)
                    val r = max(1.dp.toPx(), y * .82f * amplitude)
                    drawLine(if (x < tick) accent else ink.copy(.26f),
                        Offset(x, y - r), Offset(x, y + r), gap * .64f, StrokeCap.Round)
                }
            } else {
                drawLine(ink.copy(.24f), Offset(tick, y), Offset(pad + w, y), 3.dp.toPx(), StrokeCap.Round)
                val path = Path().apply { moveTo(pad, y) }
                val a = min(y * .44f, 4.dp.toPx())
                val shift = phase.floatValue * 2 * PI
                var x = pad
                while (x < tick) {
                    val envelope = min(1f, min(x - pad, tick - x) / 8.dp.toPx())
                    path.lineTo(x, y + a * envelope * sin((x - pad) / 24.dp.toPx() * 2 * PI - shift).toFloat())
                    x += 1.4.dp.toPx()
                }
                path.lineTo(tick, y)
                drawPath(path, accent, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }
            drawCircle(accent, pad, Offset(tick, y))
        }
        Row(Modifier.fillMaxWidth().height(if (height < 64.dp) 22.dp else 30.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(classicTime(shown), color = ink.copy(.76f), fontSize = 12.sp, maxLines = 1)
            Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                if (scrub != null) Text(classicTime(shown), color = ink, fontSize = 14.sp)
                else SceneQualityChip(state, quality, Modifier.background(ink.copy(.09f), CircleShape)
                    .padding(horizontal = 6.dp), classicInk = ink.copy(.85f))
            }
            Text(if (duration > 0) classicTime(duration) else "--:--", color = ink.copy(.76f), fontSize = 12.sp, maxLines = 1)
        }
    }
}

// Reuse analyses without downloading a second audio stream. Local decoding is
// serialized, bounded, cancellable and never uses the player's audio session.
private const val BINS = 96
private val samplesCache = LruCache<String, FloatArray>(16)
private val decodeGate = Semaphore(1)

@Composable
private fun rememberClassicSamples(mediaId: String?, duration: Long, active: Boolean): FloatArray? {
    val context = LocalContext.current.applicationContext
    val resource = remember(mediaId) { mediaId?.let(PlaybackTrackIdentity::decode) } ?: return null
    val source = resource.sourceId.builtIn
    val local = rememberPlaybackRecord(context, resource.value.takeIf { source == MusicSource.Local })
    val key = "$mediaId/$duration/${local?.lastModifiedMs}/${local?.sizeBytes}"
    var result by remember(key) { mutableStateOf(samplesCache.get(key)) }
    LaunchedEffect(key, active, local?.contentUri) {
        if (!active || result != null || duration !in 1000L..600_000L) return@LaunchedEffect
        if (source != MusicSource.Netease && local == null) return@LaunchedEffect
        delay(420)
        result = withContext(Dispatchers.IO) {
            try {
                val peaks = FloatArray(BINS)
                if (local != null) {
                    decodeGate.withPermit { readPeaks(context, Uri.parse(local.contentUri), duration, peaks) }
                } else {
                    val songId = resource.value.toLongOrNull() ?: return@withContext null
                    val analysis = MeloXAutoMixAudioAnalyzer(context).persistentFullAnalysis(songId) ?: return@withContext null
                    for (frame in analysis.frames) {
                        val bin = (frame.timeMs * BINS / duration).toInt().coerceIn(peaks.indices)
                        if (frame.energy.isFinite()) peaks[bin] = max(peaks[bin], frame.energy)
                    }
                }
                val peak = peaks.maxOrNull()?.takeIf { it > 0 } ?: return@withContext null
                for (i in peaks.indices) peaks[i] = sqrt(peaks[i] / peak)
                peaks.also { samplesCache.put(key, it) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }
    }
    return result
}

private suspend fun readPeaks(context: Context, uri: Uri, duration: Long, peaks: FloatArray) {
    if (uri.scheme != "content" && uri.scheme != "file") return
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    val start = SystemClock.elapsedRealtime()
    try {
        extractor.setDataSource(context, uri, null)
        val index = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return
        extractor.selectTrack(index)
        val format = extractor.getTrackFormat(index)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: return)
        codec = decoder
        decoder.configure(format, null, null, 0)
        decoder.start()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        while (true) {
            currentCoroutineContext().ensureActive()
            check(SystemClock.elapsedRealtime() - start < 9000)
            if (!inputDone) {
                val input = decoder.dequeueInputBuffer(2000)
                if (input >= 0) {
                    val bytes = extractor.readSampleData(checkNotNull(decoder.getInputBuffer(input)).apply { clear() }, 0)
                    inputDone = bytes < 0
                    decoder.queueInputBuffer(input, 0, max(0, bytes), extractor.sampleTime.coerceAtLeast(0),
                        if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    if (!inputDone) extractor.advance()
                }
            }
            val output = decoder.dequeueOutputBuffer(info, 2000)
            if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val out = decoder.outputFormat
                if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = out.getInteger(MediaFormat.KEY_PCM_ENCODING)
                if (encoding != AudioFormat.ENCODING_PCM_16BIT && encoding != AudioFormat.ENCODING_PCM_FLOAT) return
            }
            if (output < 0) continue
            try {
                val buf = decoder.getOutputBuffer(output)?.order(ByteOrder.nativeOrder())
                if (buf != null && info.size > 0) {
                    val bin = (info.presentationTimeUs * BINS / (duration * 1000)).toInt().coerceIn(peaks.indices)
                    val floats = encoding == AudioFormat.ENCODING_PCM_FLOAT
                    val stride = if (floats) 4 else 2
                    var j = info.offset
                    val end = info.offset + info.size
                    while (j <= end - stride) {
                        val v = if (floats) buf.getFloat(j) else buf.getShort(j) / 32768f
                        if (v.isFinite()) peaks[bin] = max(peaks[bin], abs(v))
                        j += stride * 31
                    }
                }
            } finally { decoder.releaseOutputBuffer(output, false) }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
    } finally {
        try { codec?.release() } finally { extractor.release() }
    }
}
