package com.lladlam.melox.playback

import androidx.annotation.Keep
import java.nio.ByteBuffer

@Keep
internal object NativePcm {
    init { System.loadLibrary("melox_output") }
    external fun open(mode: Int, sampleRate: Int, channels: Int): Long
    external fun write(handle: Long, data: ByteBuffer, position: Int, bytes: Int): Int
    external fun play(handle: Long): Boolean
    external fun pause(handle: Long): Boolean
    external fun flush(handle: Long): Boolean
    external fun volume(handle: Long, gain: Float)
    external fun frames(handle: Long): Long
    external fun exclusive(handle: Long): Boolean
    external fun close(handle: Long)
}
