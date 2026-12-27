package com.lladlam.melox.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import com.lladlam.melox.core.audio.AnalysisAudio
import com.lladlam.melox.core.audio.AnalysisAudioFiles
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Fills the playback cache and materializes the same bytes for native analysis. */
@OptIn(UnstableApi::class)
internal class MeloXMediaPrefetcher(
    private val analysisDirectory: File,
    private val dataSourceFactory: CacheDataSource.Factory,
    private val cache: SimpleCache,
) {
    private val firstAnalysis = AtomicBoolean(true)

    fun cache(mediaItem: MediaItem, limitBytes: Long = C.LENGTH_UNSET.toLong()) {
        CacheWriter(
            dataSourceFactory.createDataSource(),
            dataSpec(mediaItem).buildUpon().setLength(limitBytes).build(),
            null,
            null,
        ).cache()
    }

    suspend fun materialize(
        mediaItem: MediaItem,
        shouldContinue: (suspend () -> Boolean)? = null,
    ): AnalysisAudio {
        if (firstAnalysis.compareAndSet(true, false)) AnalysisAudioFiles.clearIdle(analysisDirectory)
        val spec = dataSpec(mediaItem)
        val key = AnalysisAudioFiles.identity(mediaItem.mediaId, spec.uri.toString(), spec.key.orEmpty())
        return AnalysisAudioFiles.acquire(analysisDirectory, key) { temporary ->
            val source = dataSourceFactory.createDataSource()
            try {
                val expected = source.open(spec)
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var nextCheck = android.os.SystemClock.elapsedRealtime()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (shouldContinue != null && android.os.SystemClock.elapsedRealtime() >= nextCheck) {
                            if (!shouldContinue()) throw kotlinx.coroutines.CancellationException("歌曲已切换")
                            nextCheck = android.os.SystemClock.elapsedRealtime() + 500
                        }
                        val read = source.read(buffer, 0, buffer.size)
                        if (read == C.RESULT_END_OF_INPUT) break
                        if (read <= 0) throw IOException("音频读取中断")
                        output.write(buffer, 0, read)
                    }
                }
                if (expected >= 0L && expected != temporary.length()) {
                    throw IOException("音频分析数据不完整")
                }
            } finally {
                source.close()
            }
        }
    }

    fun remove(mediaItem: MediaItem) {
        cache.removeResource(dataSpec(mediaItem).key ?: dataSpec(mediaItem).uri.toString())
    }

    private fun dataSpec(mediaItem: MediaItem): DataSpec {
        val configuration = requireNotNull(mediaItem.localConfiguration) {
            "AutoMix: media item has no local configuration"
        }
        return DataSpec.Builder()
            .setUri(configuration.uri)
            .setKey(configuration.customCacheKey ?: configuration.uri.toString())
            .setFlags(DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION)
            .build()
    }
}
