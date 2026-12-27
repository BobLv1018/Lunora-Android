package com.lladlam.melox.playback

internal enum class OutputMode(val code: Int, val title: String, val description: String) {
    Track(0, "AudioTrack", "默认系统输出，支持系统音效和均衡器。"),
    OpenSL(1, "OpenSL ES", "原生 PCM 输出，适合兼容性优先的设备。系统与第三方音效可能不可用。"),
    AAudio(2, "AAudio", "原生低延迟输出，适用于 Android 8.1 及以上。系统与第三方音效可能不可用。"),
    Direct(3, "Direct (Beta)", "优先独占，共享时须匹配硬件采样率。暂停自动混音，变速或不匹配时回退至 AudioTrack。");

    companion object {
        const val KEY = "playback_output_mode"
        fun parse(name: String) = entries.firstOrNull { it.name == name } ?: Track
    }

    fun acceptsPcm(sdk: Int, channels: Int, rate: Int, bytesPerSample: Int): Boolean =
        this != Track && (this == OpenSL || sdk >= 27) && channels in 1..2 &&
            bytesPerSample == 2 && rate in 8_000..192_000
}

internal fun playoutMicros(frames: Long, sampleRate: Int): Long =
    (frames * 1_000_000L + sampleRate - 1L) / sampleRate

// Allow a few decoder packets to accumulate before the first native callback.
// Short clips, end-of-stream and resume must never wait for a full pre-roll.
internal fun readyForNativeStart(submitted: Long, played: Long, rate: Int, draining: Boolean, waitedMs: Long): Boolean =
    submitted > played && (draining || played > 0L || submitted >= rate / 25 || waitedMs >= 80L)
