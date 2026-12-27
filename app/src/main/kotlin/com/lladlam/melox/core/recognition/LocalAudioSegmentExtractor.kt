package com.lladlam.melox.core.recognition

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import android.media.AudioFormat
import kotlinx.coroutines.ensureActive

/** Decodes a short mono 8 kHz segment from a local content/file URI. */
internal object LocalAudioSegmentExtractor {
    suspend fun extract(
        context: Context,
        uri: Uri,
        durationMs: Long,
        segmentMs: Long = 10_000L,
        segmentStartMs: Long? = null,
    ): FloatArray =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val extractor = MediaExtractor()
            var decoder: MediaCodec? = null
            try {
                extractor.setDataSource(context, uri, null)
                val track = (0 until extractor.trackCount).firstOrNull { index ->
                    extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: error("本地文件没有音轨")
                extractor.selectTrack(track)
                val inputFormat = extractor.getTrackFormat(track)
                val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("音频格式未知")
                val sourceDurationMs = durationMs.takeIf { it > 0L }
                    ?: if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                        inputFormat.getLong(MediaFormat.KEY_DURATION) / 1_000L
                    } else segmentMs
                val lengthMs = segmentMs.coerceAtMost(sourceDurationMs.coerceAtLeast(1L))
                val startMs = (segmentStartMs ?: ((sourceDurationMs - lengthMs) / 2L))
                    .coerceIn(0L, (sourceDurationMs - lengthMs).coerceAtLeast(0L))
                extractor.seekTo(startMs * 1_000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

                val codec = MediaCodec.createDecoderByType(mime)
                decoder = codec
                codec.configure(inputFormat, null, null, 0)
                codec.start()
                val output = Mono8kBuffer(lengthMs, startMs)
                val info = MediaCodec.BufferInfo()
                var inputEnded = false
                var outputEnded = false
                var format = inputFormat
                while (!outputEnded) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (!inputEnded) {
                        val inputIndex = codec.dequeueInputBuffer(10_000L)
                        if (inputIndex >= 0) {
                            val buffer = codec.getInputBuffer(inputIndex) ?: continue
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0 || extractor.sampleTime >= (startMs + lengthMs) * 1_000L) {
                                codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEnded = true
                            } else {
                                codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000L)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> format = codec.outputFormat
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        else -> if (outputIndex >= 0) {
                            codec.getOutputBuffer(outputIndex)?.let { buffer ->
                                if (info.size > 0) {
                                    buffer.position(info.offset)
                                    buffer.limit(info.offset + info.size)
                                    val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                        format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                    } else AudioFormat.ENCODING_PCM_16BIT
                                    require(encoding == AudioFormat.ENCODING_PCM_16BIT ||
                                        encoding == AudioFormat.ENCODING_PCM_FLOAT) { "不支持的 PCM 格式" }
                                    output.append(
                                        buffer.slice().order(ByteOrder.LITTLE_ENDIAN),
                                        format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                                        format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                                        info.presentationTimeUs,
                                        encoding == AudioFormat.ENCODING_PCM_FLOAT,
                                    )
                                }
                            }
                            outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
                output.finish()
            } finally {
                runCatching { decoder?.stop() }
                runCatching { decoder?.release() }
                extractor.release()
            }
        }

}
