package com.lladlam.melox.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import java.util.UUID
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.lladlam.melox.core.audio.MusicQuality
import com.lladlam.melox.core.audio.MusicQualityPreferences
import com.lladlam.melox.core.audio.MusicQualityRuntime
import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.model.ProviderTrackMetadata
import com.lladlam.melox.core.music.model.TrackAvailability
import com.lladlam.melox.core.music.provider.MusicCapability
import com.lladlam.melox.core.download.MeloXProviderDownloadStore
import com.lladlam.melox.core.provider.applemusic.AppleMusicSdkBridge
import com.lladlam.melox.core.recommendation.MeloXHomeRecommendationPool
import com.lladlam.melox.core.provider.applemusic.AppleMusicSessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Queue entry point for QQ/Kugou and future mixed-provider results. */
object ProviderPlaybackCommands {
    fun playQueue(
        context: Context,
        tracks: List<MusicTrack>,
        selectedTrackId: MusicResourceId,
        startPositionMs: Long = C.TIME_UNSET,
        onFailure: ((Throwable) -> Unit)? = null,
    ) {
        playQueueAt(context, tracks, tracks.indexOfFirst { it.id == selectedTrackId }, startPositionMs, onFailure)
    }

    internal fun playQueueAt(
        context: Context,
        tracks: List<MusicTrack>,
        selectedIndex: Int,
        startPositionMs: Long = C.TIME_UNSET,
        onFailure: ((Throwable) -> Unit)? = null,
    ) {
        dispatchQueue(context, tracks, selectedIndex, startPositionMs, onFailure)
    }

    internal fun playExclusive(context: Context, tracks: List<MusicTrack>, index: Int, scriptId: String) {
        dispatchQueue(context, tracks, index, C.TIME_UNSET, null, scriptId)
    }

    internal fun playSwipeQueue(
        context: Context, tracks: List<MusicTrack>, index: Int, scriptId: String?, onFailure: (Throwable) -> Unit,
    ) {
        dispatchQueue(context, tracks, index, C.TIME_UNSET, onFailure, scriptId, fixedOrder = true)
    }

    private fun dispatchQueue(
        context: Context,
        tracks: List<MusicTrack>,
        selectedIndex: Int?,
        startPositionMs: Long,
        onFailure: ((Throwable) -> Unit)?,
        scriptId: String? = null,
        fixedOrder: Boolean = false,
    ) {
        val appContext = context.applicationContext
        if (tracks.isEmpty()) {
            MeloXPlaybackNotice.show(appContext, MeloXPlaybackNotice.EMPTY_QUEUE)
            return
        }
        val originalSelection = selectedIndex?.let { it.takeIf { index -> index in tracks.indices } ?: 0 }
        val keepCurrent = originalSelection != null && startPositionMs == C.TIME_UNSET &&
            PlaybackCommands.keepCurrentTrack(tracks[originalSelection].id, scriptId)
        if (keepCurrent && !fixedOrder) return
        val playableTracks = if (tracks.any { it.id.sourceId.builtIn == null }) {
            ProviderPlaybackRuntime.initialize(appContext)
            val registry = ProviderPlaybackRuntime.registryOrNull()
            val downloads = MeloXProviderDownloadStore.get(appContext)
            tracks.withIndex().filter { (_, track) ->
                track.id.sourceId.builtIn != null || downloads.isDownloaded(track.id) ||
                    (registry?.get(track.id.sourceId)?.supports(MusicCapability.Playback) == true &&
                        track.availability != TrackAvailability.Unavailable &&
                        track.availability != TrackAvailability.CopyrightRestricted)
            }
        } else tracks.withIndex().toList()
        val startIndex = if (originalSelection == null) 0 else playableTracks.indexOfFirst { it.index == originalSelection }
        if (playableTracks.isEmpty() || startIndex < 0) {
            MeloXPlaybackNotice.show(appContext, MeloXPlaybackNotice.NO_SOURCE)
            return
        }
        MeloXHomeRecommendationPool.appendTracks(playableTracks.map { it.value })
        if (playableTracks.all { it.value.id.sourceId.builtIn == MusicSource.AppleMusic }) {
            // MusicKit playback bypasses Media3, so Media3-backed lyrics remain
            // unavailable for this hidden source until the backend is unified.
            val session = AppleMusicSessionStore.read(appContext)
            if (AppleMusicSdkBridge.playCatalogQueue(
                    context = appContext,
                    session = session,
                    catalogIds = playableTracks.map { it.value.id.value },
                    startIndex = startIndex,
                )
            ) {
                return
            }
            val failure = IllegalStateException("Apple Music 官方 DRM SDK 未安装或授权未完成")
            MeloXPlaybackNotice.show(appContext, MeloXPlaybackNotice.NO_SOURCE)
            onFailure?.invoke(failure)
            return
        }
        ProviderPlaybackRuntime.initialize(appContext)
        PlaybackCommands.submitQueue(appContext, playableTracks[startIndex].value.artworkUrl, onFailure) {
            val neteaseQuality = com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy.effectiveQuality(appContext)
            val qualityTier = neteaseQuality.toCommonTier()
            val smartQueue = !fixedOrder && MeloXPlaybackModePreferences.autoMix(appContext) &&
                MeloXPlaybackModePreferences.smartQueue(appContext) && playableTracks.size > 1
            val shuffle = !fixedOrder && MeloXPlaybackModePreferences.shuffle(appContext) && !smartQueue && playableTracks.size > 1
            val items = withContext(Dispatchers.IO) {
                val ordered = if (shuffle) {
                    val rest = playableTracks.filterIndexed { index, _ -> index != startIndex }.shuffled()
                    listOf(playableTracks[startIndex]) + rest
                } else playableTracks
                ordered.map { (index, track) ->
                    ensureActive()
                    track.toMediaItem(neteaseQuality = neteaseQuality, qualityTier = qualityTier,
                        originalIndex = index, scriptId = scriptId)
                }
            }
            val controller = PlaybackCommands.queueController(appContext)
            MusicQualityRuntime.selected = neteaseQuality
            controller.shuffleModeEnabled = false
            if (smartQueue) MeloXSmartQueueBuilder.begin(items, startIndex)
            else MeloXSmartQueueBuilder.reset()
            // Entering a new swipe batch can select a song already in progress. Replace
            // only its neighbours so that subsequent next/previous follow the new order.
            if (keepCurrent && PlaybackTrackIdentity.isActiveTrack(controller, playableTracks[startIndex].value.id)) {
                val current = controller.currentMediaItemIndex
                controller.replaceMediaItems(current + 1, controller.mediaItemCount, items.drop(startIndex + 1))
                controller.replaceMediaItems(0, current, items.take(startIndex))
                return@submitQueue
            }
            val start = if (startPositionMs == C.TIME_UNSET && selectedIndex != null) 0L else startPositionMs
            controller.setMediaItems(items, if (shuffle) 0 else startIndex, start)
            controller.prepare()
            controller.play()
        }
    }
    fun playAll(
        context: Context,
        tracks: List<MusicTrack>,
        shuffle: Boolean = false,
        startPositionMs: Long = C.TIME_UNSET,
        onFailure: ((Throwable) -> Unit)? = null,
    ) {
        val queue = if (shuffle) tracks.shuffled() else tracks
        dispatchQueue(context, queue, selectedIndex = null, startPositionMs, onFailure)
    }

    internal fun mediaItemFor(
        track: MusicTrack,
        neteaseQuality: MusicQuality = MusicQuality.Standard,
        qualityTier: AudioQualityTier = neteaseQuality.toCommonTier(),
        queueOrigin: String = PlaybackCommands.QUEUE_ORIGIN_BASE,
        originalIndex: Int = PlaybackCommands.QUEUE_ORIGINAL_INDEX_UNSET,
    ): MediaItem = track.toMediaItem(neteaseQuality, qualityTier, queueOrigin, originalIndex)

    private fun MusicTrack.toMediaItem(
        neteaseQuality: MusicQuality,
        qualityTier: AudioQualityTier,
        queueOrigin: String = PlaybackCommands.QUEUE_ORIGIN_BASE,
        originalIndex: Int,
        scriptId: String? = null,
    ): MediaItem {
        val extras = Bundle().apply {
            putString(PlaybackCommands.QUEUE_ORIGIN_KEY, queueOrigin)
            putInt(PlaybackCommands.QUEUE_ORIGINAL_INDEX_KEY, originalIndex)
            putString(PlaybackCommands.QUEUE_ENTRY_ID_KEY, UUID.randomUUID().toString())
            putBoolean(PlaybackCommands.HEART_MODE_KEY, false)
            putString(PlaybackTrackIdentity.SourceExtra, id.sourceId.value)
            putString(PlaybackTrackIdentity.ResourceIdExtra, id.value)
            putLong(PlaybackTrackIdentity.DurationMsExtra, normalizedQueueDurationMs(durationMs))
            putString(PlaybackTrackIdentity.TitleExtra, title)
            putString(PlaybackTrackIdentity.ArtistExtra, artistText)
            putString(PlaybackTrackIdentity.AlbumExtra, album?.name.orEmpty())
            putString(PlaybackTrackIdentity.ArtworkExtra, artworkUrl.orEmpty())
            if (id.sourceId.builtIn == null) putString(PlaybackTrackIdentity.TrackJsonExtra,
                com.lladlam.melox.core.music.model.MeloXTrackJson.encode(this@toMediaItem).toString())
            // Seed value for MediaSession FAVORITE custom action toggle state.
            // Providers read the *current* favorite state via FavoriteCapability
            // on demand; the extras copy is what external controllers (vivo
            // 原子随身听, Wear, Android Auto) see until the app updates it.
            (providerMetadata as? com.lladlam.melox.core.music.model.ProviderTrackMetadata.QQMusic)?.let { qq ->
                qq.numericSongId?.let { putLong(PlaybackTrackIdentity.QQNumericSongIdExtra, it) }
                qq.mediaMid?.let { putString(PlaybackTrackIdentity.QQMediaMidExtra, it) }
            }
            putBoolean(PlaybackTrackIdentity.IsFavoriteExtra, false)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artistText)
            .setAlbumTitle(album?.name.orEmpty())
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .apply {
                artworkUrl?.takeIf(String::isNotBlank)?.let {
                    setArtworkUri(android.net.Uri.parse(it))
                }
            }
            .build()

        val neteaseId = id.value.toLongOrNull()
            ?.takeIf { id.sourceId.builtIn == MusicSource.Netease && it > 0L }
        return MediaItem.Builder()
            .setMediaId(neteaseId?.toString() ?: PlaybackTrackIdentity.encode(id))
            .setUri(
                if (scriptId != null) {
                    ProviderPlaybackResolver.uriForTrack(this, qualityTier).buildUpon()
                        .appendQueryParameter("lxOnly", scriptId).build()
                } else if (neteaseId != null) {
                    NeteasePlaybackResolver.uriForSong(
                        songId = neteaseId,
                        quality = neteaseQuality,
                        title = title,
                        artist = artistText,
                        durationMs = durationMs,
                    )
                } else {
                    ProviderPlaybackResolver.uriForTrack(this, qualityTier)
                },
            )
            .setMediaMetadata(metadata)
            .build()
    }
}

internal fun MusicQuality.toCommonTier(): AudioQualityTier = when (this) {
    MusicQuality.Standard -> AudioQualityTier.Standard
    MusicQuality.High -> AudioQualityTier.High
    MusicQuality.Lossless -> AudioQualityTier.Lossless
    MusicQuality.HiResolution -> AudioQualityTier.HiResolution
    MusicQuality.HighDefinitionSurround,
    MusicQuality.ImmersiveSurround -> AudioQualityTier.Immersive
    MusicQuality.UltraClearMaster -> AudioQualityTier.Master
}

internal fun normalizedQueueDurationMs(durationMs: Long?): Long = durationMs?.coerceAtLeast(0L) ?: 0L
