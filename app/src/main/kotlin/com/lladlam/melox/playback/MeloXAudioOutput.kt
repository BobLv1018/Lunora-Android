package com.lladlam.melox.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.MutableStateFlow

internal object OutputStatus {
    val message = MutableStateFlow("")
}

/** Keep the Media3 decoder, processors, media clock and session. Replace only the final PCM writer. */
@UnstableApi
internal class MeloXAudioOutputProvider(
    context: Context,
    private val requested: () -> OutputMode,
    private val onFailure: (OutputMode) -> Unit,
    private val report: (String) -> Unit,
) : ForwardingAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(context).build()) {

    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
        val mode = requested()
        val rate = config.sampleRate
        val channels = when (config.channelMask) {
            AudioFormat.CHANNEL_OUT_MONO -> 1
            AudioFormat.CHANNEL_OUT_STEREO -> 2
            else -> 0
        }
        val pcm = config.encoding == C.ENCODING_PCM_16BIT && !config.isTunneling &&
            !config.isOffload && !config.usePlaybackParameters
        if (pcm && mode.acceptsPcm(Build.VERSION.SDK_INT, channels, rate, 2)) {
            val pointer = try {
                NativePcm.open(mode.code, rate, channels)
            } catch (error: LinkageError) {
                Log.w("MeloXOutput", "Native output not installed", error)
                0L
            }
            if (pointer != 0L) {
                val route = when {
                    mode != OutputMode.Direct -> mode.title
                    NativePcm.exclusive(pointer) -> "Direct · 独占"
                    else -> "Direct · 共享同采样率"
                }
                report("$route · $rate Hz")
                return PcmOutput(pointer, rate, channels) { onFailure(mode) }
            }
        }
        // No encoded, float or multichannel bytes may be reinterpreted as native PCM16.
        val normal = super.getAudioOutput(config)
        report(if (mode == OutputMode.Track) "AudioTrack · $rate Hz"
            else "AudioTrack · $rate Hz（当前设备或格式不支持 ${mode.title}）")
        return normal
    }
}

@UnstableApi
private class PcmOutput(
    private var pointer: Long,
    private val rate: Int,
    channels: Int,
    private val onFailure: () -> Unit,
) : AudioOutput {
    private val bytesPerFrame = 2 * channels
    private val listeners = linkedSetOf<AudioOutput.Listener>()
    private var submitted = 0L
    private var played = 0L
    private var lastChange = 0L
    private var playing = false
    private var started = false
    private var failed = false
    private var draining = false

    private fun fail() {
        if (!failed && pointer != 0L) {
            failed = true
            onFailure()
        }
    }

    override fun play() {
        playing = true
        lastChange = SystemClock.elapsedRealtime()
        startIfBuffered()
    }

    private fun startIfBuffered() {
        if (!playing || started || failed || pointer == 0L) return
        if (!readyForNativeStart(submitted, played, rate, draining, SystemClock.elapsedRealtime() - lastChange)) return
        started = NativePcm.play(pointer)
        if (!started) fail()
    }

    override fun pause() {
        playing = false
        if (started && pointer != 0L && !NativePcm.pause(pointer)) fail()
        started = false
    }

    override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
        if (pointer == 0L || failed) throw AudioOutput.WriteException(-6, true)
        if (!buffer.hasRemaining()) return true
        val size = buffer.remaining()
        val written = if (buffer.isDirect && buffer.order() == ByteOrder.nativeOrder() &&
            size % bytesPerFrame == 0) NativePcm.write(pointer, buffer, buffer.position(), size) else -1
        if (written < 0 || written > size || written % bytesPerFrame != 0) {
            fail()
            throw AudioOutput.WriteException(-6, true)
        }
        if (written > 0) {
            if (submitted == played) lastChange = SystemClock.elapsedRealtime()
            submitted += written / bytesPerFrame
            buffer.position(buffer.position() + written)
            startIfBuffered()
        }
        return !buffer.hasRemaining()
    }

    override fun getPositionUs(): Long {
        if (pointer != 0L && !failed) {
            if (playing && !started && submitted > played) startIfBuffered()
            val now = SystemClock.elapsedRealtime()
            val current = NativePcm.frames(pointer)
            if (current < 0) {
                fail()
            } else if (current > played) {
                val first = played == 0L
                played = current.coerceAtMost(submitted)
                lastChange = now
                if (first) listeners.forEach { it.onPositionAdvancing(System.currentTimeMillis()) }
            } else if (playing && submitted > played && now - lastChange > 2_000L) {
                fail()
            }
            if (draining && played >= submitted && started) pause()
        }
        // Media3 converts this timestamp back to frames when checking end of stream.
        return playoutMicros(played, rate)
    }

    override fun stop() {
        draining = true
        startIfBuffered()
    }

    override fun flush() {
        if (pointer == 0L) return
        if (!NativePcm.flush(pointer)) fail()
        submitted = 0L
        played = 0L
        started = false
        draining = false
    }

    override fun release() {
        val handle = pointer
        if (handle == 0L) return
        pointer = 0L
        try {
            NativePcm.close(handle)
        } finally {
            listeners.forEach { it.onReleased() }
            listeners.clear()
        }
    }

    override fun addListener(listener: AudioOutput.Listener) { listeners.add(listener) }
    override fun removeListener(listener: AudioOutput.Listener) { listeners.remove(listener) }
    override fun setVolume(volume: Float) { if (pointer != 0L) NativePcm.volume(pointer, volume) }
    override fun isOffloadedPlayback() = false
    override fun getAudioSessionId() = C.AUDIO_SESSION_ID_UNSET
    override fun getSampleRate() = rate
    override fun getBufferSizeInFrames() = (rate / 6).toLong()
    override fun getPlaybackParameters() = PlaybackParameters.DEFAULT
    override fun isStalled() = failed
    // Media3 handles speed/pitch upstream. No AudioTrack effects, passthrough or offload here.
    override fun setPlaybackParameters(playbackParams: PlaybackParameters) = Unit
    override fun attachAuxEffect(effectId: Int) = Unit
    override fun setAuxEffectSendLevel(level: Float) = Unit
    override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) = Unit
    override fun setOffloadEndOfStream() = Unit
    override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) {
        if (audioDeviceInfo != null) fail() // Preserve explicit device routing via AudioTrack.
    }
}
