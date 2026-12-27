package com.lladlam.melox.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.lladlam.melox.core.audio.MusicQuality
import com.lladlam.melox.core.audio.MusicQualityPreferences
import com.lladlam.melox.core.audio.MusicQualityRuntime
import com.lladlam.melox.core.download.MeloXDownloadStore
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.network.MeloXNetworkAvailability
import com.lladlam.melox.core.recommendation.MeloXHomeRecommendationPool
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.Executor
import java.util.UUID
import com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy

object PlaybackCommands {
    private const val TAG = "MeloXPlayback"
    const val QUEUE_ORIGIN_KEY = "melox.queue.origin"
    const val QUEUE_ORIGIN_BASE = "base"
    const val QUEUE_ORIGIN_MANUAL = "manual"
    const val QUEUE_ORIGINAL_INDEX_KEY = "melox.queue.original_index"
    const val QUEUE_ENTRY_ID_KEY = "melox.queue.entry_id"
    const val QUEUE_ORIGINAL_INDEX_UNSET = -1
    const val HEART_MODE_KEY = "melox.playback.heart_mode"
    const val PLAYLIST_ID_KEY = "melox.queue.playlist_id"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { command -> mainHandler.post(command) }
    private val cloudShuffleScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )

    @Volatile
    private var cloudShuffleGeneration = 0L

    @Volatile
    private var activeController: MediaController? = null

    // All providers share one pending selection. Superseded requests must not replace a newer queue.
    private val queueScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)
    private var pendingQueue: Job? = null
    private val manualEdits = Mutex()
    private val connecting = Mutex()
    private var replacementRevision = 0L
    internal var queueRevision = 0L
        private set
    internal val isQueuePending get() = pendingQueue?.isActive == true || manualEdits.isLocked

    private val retireController = object : Runnable {
        override fun run() {
            if (isQueuePending || connecting.isLocked) mainHandler.postDelayed(this, 60_000L)
            else releaseQueueController()
        }
    }

    internal fun releaseQueueController() {
        mainHandler.removeCallbacks(retireController)
        val old = activeController
        activeController = null
        old?.release()
    }
    private var paletteWarmup: Job? = null

    // A replay gesture also supersedes any queue still being built for a previous tap.
    internal fun cancelPendingQueue() {
        queueRevision++
        replacementRevision++
        pendingQueue?.cancel()
        paletteWarmup?.cancel()
        cloudShuffleGeneration++
    }

    internal fun submitQueue(context: Context, artwork: String?, onFailure: ((Throwable) -> Unit)?, action: suspend () -> Unit) {
        queueScope.launch {
            cancelPendingQueue()
            if (!artwork.isNullOrBlank() && com.lladlam.melox.ui.settings.MeloXSettingsRuntime.playerBackgroundMode ==
                com.lladlam.melox.ui.settings.MeloXPlayerBackgroundMode.FlowingLight) {
                paletteWarmup = queueScope.launch(Dispatchers.IO) {
                    try {
                        com.lladlam.melox.ui.player.ArtworkDynamicPaletteProvider.paletteFor(context, artwork)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        Log.w(TAG, "Artwork warm-up failed, continuing playback", error)
                    }
                }
            }
            pendingQueue = launch {
                try {
                    action()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    ensureActive()
                    Log.e(TAG, "Queue dispatch failed", error)
                    MeloXPlaybackNotice.show(context, MeloXPlaybackNotice.describe(
                        error, offline = !MeloXNetworkAvailability.isOnline(context)))
                    onFailure?.invoke(error)
                }
            }
        }
    }

    internal suspend fun queueController(context: Context): MediaController = connecting.withLock {
        val controller = acquireController(context.applicationContext)
        mainHandler.removeCallbacks(retireController)
        mainHandler.postDelayed(retireController, 60_000L)
        controller
    }

    private suspend fun acquireController(context: Context): MediaController {
        activeController?.takeIf { it.isConnected }?.let { return it }
        val token = SessionToken(context, ComponentName(context, MeloXPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        val ready = CompletableDeferred<Unit>()
        var adopted = false
        try {
            future.addListener({ ready.complete(Unit) }, mainExecutor)
            if (withTimeoutOrNull(8_000L) { ready.await() } == null) throw IOException("连接播放服务超时")
            val controller = future.get()
            check(controller.isConnected) { "播放服务已断开" }
            adoptController(controller)
            adopted = true
            return controller
        } finally {
            if (!adopted) MediaController.releaseFuture(future)
        }
    }

    // Restored queues may not have an active controller. Read the complete
    // localConfiguration directly from the in-process session in that case.
    internal var qualitySession: java.lang.ref.WeakReference<androidx.media3.session.MediaSession>? = null

    // Secondary activities may have no LocalMeloXPlaybackState. Handle direct row
    // requests here too, without interfering with play-all, seeking or transport controls.
    internal fun keepCurrentTrack(target: MusicResourceId, script: String? = null): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        val local = qualitySession?.get()?.player
        val player = local ?: activeController?.takeIf { it.isConnected } ?: return false
        if (player.applicationLooper != Looper.myLooper() || !PlaybackTrackIdentity.isActiveTrack(player, target)) return false
        val uri = local?.currentMediaItem?.localConfiguration?.uri
        if (uri != null && uri.isHierarchical && uri.getQueryParameter("lxOnly") != script) return false
        cancelPendingQueue()
        return true
    }

    suspend fun currentSongId(): Long? = withContext(Dispatchers.Main.immediate) {
        (qualitySession?.get()?.player ?: activeController?.takeIf { it.isConnected })
            ?.currentMediaItem?.mediaId?.toLongOrNull()
    }

    /**
     * Existing MeloX screens keep calling this legacy entry point. Provider-backed
     * bridge models are detected here and dispatched without teaching the UI
     * anything about QQ Music/Kugou. This is the compatibility seam that allows
     * future iOS UI migrations to reuse the same actions unchanged.
     */
    fun playQueue(
        context: Context,
        songs: List<SearchSong>,
        selectedSongId: Long,
        startPositionMs: Long = C.TIME_UNSET,
        heartMode: Boolean = false,
        onFailure: ((Throwable) -> Unit)? = null,
        playlistId: Long? = null,
        selectedOccurrence: Int? = null,
    ) {
        // Every queue played from the app feeds the Sonify-style recommendation
        // pool. A playlist/album play or shuffle therefore contributes all of
        // its songs, not only the selected row.
        val appContext = context.applicationContext
        val selectedIndex = selectedOccurrence?.takeIf { songs.getOrNull(it)?.id == selectedSongId }
            ?: songs.indexOfFirst { it.id == selectedSongId }
        val selectedProviderTrack = songs.getOrNull(selectedIndex)?.providerTrack
        if (selectedProviderTrack != null) {
            val providerTracks = songs.mapNotNull(SearchSong::providerTrack)
            if (providerTracks.isEmpty()) {
                MeloXPlaybackNotice.show(appContext, MeloXPlaybackNotice.EMPTY_QUEUE)
                return
            }
            ProviderPlaybackCommands.playQueueAt(
                context = context,
                tracks = providerTracks,
                selectedIndex = songs.take(selectedIndex).count { it.providerTrack != null },
                startPositionMs = startPositionMs,
                onFailure = onFailure,
            )
            return
        }

        // 云端随机：播放网易云歌单且开关打开时，先请求服务端随机顺序，
        // 失败就回退本地随机（与 Mei 行为一致）。
        if (songs.isEmpty()) {
            MeloXPlaybackNotice.show(appContext, MeloXPlaybackNotice.EMPTY_QUEUE)
            return
        }
        if (selectedIndex >= 0 && !heartMode && startPositionMs == C.TIME_UNSET &&
            keepCurrentTrack(MusicResourceId(MusicSource.Netease, selectedSongId.toString()))) return
        MeloXHomeRecommendationPool.appendSongs(songs)
        val selection = songs.toList()
        submitQueue(appContext, selection.getOrNull(selectedIndex.coerceAtLeast(0))?.artworkUrl, onFailure) {
            val quality = MeloXNetworkQualityPolicy.effectiveQuality(appContext)
            val smartQueue = MeloXPlaybackModePreferences.autoMix(appContext) &&
                MeloXPlaybackModePreferences.smartQueue(appContext) && selection.size > 1
            val shuffle = MeloXPlaybackModePreferences.shuffle(appContext) && !smartQueue
            val (queue, startIndex) = withContext(Dispatchers.IO) {
                val downloads = MeloXDownloadStore.get(appContext)
                val offline = !MeloXNetworkAvailability.isOnline(appContext)
                val start = selectedIndex.takeIf { it in selection.indices } ?: 0
                val playable = selection.withIndex().filter { (_, song) -> !offline || downloads.contains(song.id) }
                if (playable.isEmpty()) throw IOException("离线状态下没有可播放的已下载歌曲")
                val selected = playable.indexOfFirst { it.index >= start }.coerceAtLeast(0)
                val items = playable.map { (index, song) ->
                    ensureActive()
                    song.toMediaItem(quality, QUEUE_ORIGIN_BASE, index, downloads.localArtworkUri(song.id),
                        heartMode, playlistId)
                }
                if (shuffle) {
                    val rest = items.filterIndexed { index, _ -> index != selected }.shuffled()
                    (listOf(items[selected]) + rest) to 0
                } else items to selected
            }
            val controller = queueController(appContext)
            MusicQualityRuntime.selected = quality
            MusicQualityRuntime.clear()
            CrossProviderPlaybackRuntime.clear()
            if (smartQueue && queue.size > 1) MeloXSmartQueueBuilder.begin(queue, startIndex)
            else MeloXSmartQueueBuilder.reset()
            controller.shuffleModeEnabled = false
            val start = if (startPositionMs == C.TIME_UNSET && selectedIndex in selection.indices) 0L else startPositionMs
            controller.setMediaItems(queue, startIndex, start)
            MeloXPlaybackModeRuntime.heartModeActive = heartMode
            controller.prepare()
            controller.play()
            // Reorder only the future queue once the server replies. Never hold the first song for it.
            if (shuffle && playlistId != null && queue.size > 1) requestCloudShuffle(appContext, controller)
        }
    }

    /**
     * 「播放全部 / 随机播放」按钮的入口。以前 UI 侧写的是
     * `songs.firstOrNull()?.let { playQueue(...) }`，列表为空时整个点击被吞掉，
     * 用户看不到任何反馈。这里把空列表补成一句提示。
     */
    fun playAll(
        context: Context,
        songs: List<SearchSong>,
        shuffle: Boolean = false,
        heartMode: Boolean = false,
        onFailure: ((Throwable) -> Unit)? = null,
        playlistId: Long? = null,
    ) {
        val queue = if (shuffle) songs.shuffled() else songs
        val first = queue.firstOrNull()
        if (first == null) {
            MeloXPlaybackNotice.show(context.applicationContext, MeloXPlaybackNotice.EMPTY_QUEUE)
            return
        }
        playQueue(
            context = context,
            songs = queue,
            selectedSongId = first.id,
            startPositionMs = 0L,
            heartMode = heartMode,
            onFailure = onFailure,
            playlistId = playlistId,
        )
    }

    fun addToQueue(context: Context, song: SearchSong) = enqueue(context.applicationContext, song, next = false)

    fun playNext(context: Context, song: SearchSong) = enqueue(context.applicationContext, song, next = true)

    private fun enqueue(app: Context, song: SearchSong, next: Boolean) {
        queueScope.launch {
            try {
                // Wait for an earlier tap and any cold queue restore. Adding an item never replaces
                // the queue or starts playback, including after a process restart.
                val pending = pendingQueue
                val version = replacementRevision
                queueRevision++
                manualEdits.withLock {
                    pending?.join()
                    if (version != replacementRevision) return@withLock
                    val connection = queueController(app)
                    val ready = withTimeoutOrNull(8_000L) {
                        androidx.compose.runtime.snapshotFlow { MeloXPlaybackService.initialQueueReady }.first { it }
                    }
                    if (ready != true || !connection.isConnected) throw IOException("播放队列尚未就绪，请重试")
                    val item = withContext(Dispatchers.IO) {
                        val quality = MeloXNetworkQualityPolicy.effectiveQuality(app)
                        val cover = if (song.providerTrack == null) {
                            val downloads = MeloXDownloadStore.get(app)
                            if (!MeloXNetworkAvailability.isOnline(app) && !downloads.contains(song.id)) {
                                throw IOException(MeloXPlaybackNotice.OFFLINE_NO_DOWNLOADS)
                            }
                            downloads.localArtworkUri(song.id)
                        } else null
                        mediaItemFor(song, quality, QUEUE_ORIGIN_MANUAL, artworkOverride = cover, heartMode = false)
                    }
                    if (version != replacementRevision) return@withLock
                    check(connection.isConnected) { "播放服务已断开" }
                    insertManual(qualitySession?.get()?.player ?: connection, item, next)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                MeloXPlaybackNotice.show(app, error.message ?: "无法添加到播放队列")
            }
        }
    }

    internal fun insertManual(player: Player, item: MediaItem, next: Boolean) {
        if (player.mediaItemCount == 0) {
            if (player.playWhenReady) player.pause()
            player.addMediaItem(0, item)
            return
        }
        prioritizeManualQueue(player)
        val start = (player.currentMediaItemIndex + 1).coerceIn(0, player.mediaItemCount)
        var index = start
        if (!next) {
            while (index < player.mediaItemCount && player.getMediaItemAt(index).queueOrigin() == QUEUE_ORIGIN_MANUAL) index++
        }
        player.addMediaItem(index, item)
    }

    fun changeQuality(context: Context, quality: MusicQuality) {
        applyQuality(context, quality, persist = true)
    }

    /** Network policy changes the effective tier without overwriting the user's saved default. */
    internal fun changeCurrentQuality(context: Context, quality: MusicQuality) {
        if (MeloXNetworkQualityPolicy.isEnabled(context)) {
            when (MeloXNetworkQualityPolicy.isCellular(context)) {
                true -> MeloXNetworkQualityPolicy.setMobileQuality(context, quality)
                false -> MeloXNetworkQualityPolicy.setWifiQuality(context, quality)
                null -> return changeQuality(context, quality)
            }
            applyNetworkQuality(context, quality)
        } else {
            changeQuality(context, quality)
        }
    }

    internal fun applyNetworkQuality(context: Context, quality: MusicQuality) {
        applyQuality(context, quality, persist = false)
    }

    private fun applyQuality(context: Context, quality: MusicQuality, persist: Boolean) {
        val appContext = context.applicationContext
        if (persist) MusicQualityPreferences.write(appContext, quality)
        // The saved default and the network-aware preset stay separate: while
        // the policy is on, the effective tier comes from the Wi-Fi/mobile
        // preset, not from the default the user just changed.
        val effective = if (persist && MeloXNetworkQualityPolicy.isEnabled(appContext)) {
            MeloXNetworkQualityPolicy.effectiveQuality(appContext)
        } else {
            quality
        }
        MusicQualityRuntime.selected = effective
        MusicQualityRuntime.clear()
        CrossProviderPlaybackRuntime.clear()
        ProviderPlaybackQualityRuntime.clear()
        val controller: Player = qualitySession?.get()?.player ?: activeController?.takeIf { it.isConnected } ?: return
        val currentIndex = controller.currentMediaItemIndex.coerceAtLeast(0)
        val currentPosition = controller.currentPosition.coerceAtLeast(0L)
        val shouldResume = controller.playWhenReady
        val items = List(controller.mediaItemCount) { index ->
            val item = controller.getMediaItemAt(index)
            val songId = item.mediaId.toLongOrNull()
            val uri = item.localConfiguration?.uri
            if (uri != null && ProviderPlaybackResolver.isProviderTrackUri(uri)) {
                item.buildUpon().setUri(ProviderPlaybackResolver.withQuality(uri, effective.toCommonTier())).build()
            } else if (songId == null) item else MediaItem.Builder()
                .setMediaId(item.mediaId)
                .setUri(
                    NeteasePlaybackResolver.uriForSong(
                        songId = songId,
                        quality = effective,
                        title = item.mediaMetadata.title?.toString(),
                        artist = item.mediaMetadata.artist?.toString(),
                        durationMs = item.mediaMetadata.extras
                            ?.getLong(PlaybackTrackIdentity.DurationMsExtra, 0L),
                    ),
                )
                .setMediaMetadata(item.mediaMetadata)
                .build()
        }
        if (items.isEmpty()) return
        controller.setMediaItems(items, currentIndex.coerceIn(0, items.lastIndex), currentPosition)
        controller.prepare()
        if (shouldResume) controller.play()
    }

    /**
     * Shuffle is represented by the real future timeline. We move existing items
     * instead of rebuilding the player, so the currently playing decoder/position
     * stays untouched. Manual queue items always remain before base items.
     */
    fun setExplicitShuffle(context: Context, player: Player, enabled: Boolean) {
        val count = player.mediaItemCount
        if (count <= 0 || player.currentMediaItemIndex !in 0 until count) {
            MeloXPlaybackModePreferences.setShuffle(context, enabled)
            player.shuffleModeEnabled = false
            return
        }
        val currentIndex = player.currentMediaItemIndex
        val items = List(count) { player.getMediaItemAt(it) }
        val future = items.drop(currentIndex + 1)
        val manual = future.filter { it.queueOrigin() == QUEUE_ORIGIN_MANUAL }
        val base = future.filter { it.queueOrigin() != QUEUE_ORIGIN_MANUAL }
        val orderedBase = if (enabled) {
            base.shuffled()
        } else {
            base.sortedWith(
                compareBy<MediaItem> { item ->
                    item.mediaMetadata.extras
                        ?.getInt(QUEUE_ORIGINAL_INDEX_KEY, QUEUE_ORIGINAL_INDEX_UNSET)
                        ?.takeIf { it >= 0 } ?: Int.MAX_VALUE
                }.thenBy { it.mediaId },
            )
        }
        reorderFutureInPlace(player, manual + orderedBase)
        player.shuffleModeEnabled = false
        MeloXPlaybackModePreferences.setShuffle(context, enabled)
        // 云端随机：本地顺序先落地（即时反馈），服务端随机回来后再覆盖未来部分。
        if (enabled) requestCloudShuffle(context, player) else cloudShuffleGeneration++
    }

    /**
     * Applies NetEase server-side shuffle to the current playlist queue. Any
     * failure keeps the local shuffle that was just applied.
     */
    private fun requestCloudShuffle(appContext: Context, player: Player) {
        if (!MeloXSettingsPreferences.boolean(appContext, "playback_cloud_shuffle", true)) return
        val playlistId = player.currentMediaItem
            ?.mediaMetadata?.extras
            ?.getLong(PLAYLIST_ID_KEY, -1L)
            ?.takeIf { it > 0L } ?: return
        val seedSongId = player.currentMediaItem?.mediaId?.toLongOrNull()?.takeIf { it > 0L } ?: return
        val generation = ++cloudShuffleGeneration
        cloudShuffleScope.launch {
            val serverOrder = runCatching {
                com.lladlam.melox.core.library.NeteaseLibraryClient(
                    cookieProvider = { com.lladlam.melox.core.account.NeteaseSessionStore.readCookie(appContext) },
                ).randomPlaylistIds(playlistId, seedSongId)
            }.getOrNull()
            if (serverOrder == null || generation != cloudShuffleGeneration) return@launch
            mainHandler.post {
                if ((player is MediaController && !player.isConnected) || generation != cloudShuffleGeneration ||
                    !MeloXSettingsPreferences.boolean(appContext, "playback_cloud_shuffle", true)
                ) return@post
                if (player.currentMediaItem?.mediaMetadata?.extras?.getLong(PLAYLIST_ID_KEY, -1L) != playlistId) return@post
                val currentIndex = player.currentMediaItemIndex
                val count = player.mediaItemCount
                if (currentIndex !in 0 until count) return@post
                val items = List(count) { player.getMediaItemAt(it) }
                val manual = items.drop(currentIndex + 1).filter {
                    it.mediaMetadata.extras?.getString(QUEUE_ORIGIN_KEY) == QUEUE_ORIGIN_MANUAL
                }
                val base = items.drop(currentIndex + 1).filter {
                    it.mediaMetadata.extras?.getString(QUEUE_ORIGIN_KEY) != QUEUE_ORIGIN_MANUAL
                }
                reorderFutureInPlace(player, manual + orderByServerIds(base, serverOrder))
                Log.d(TAG, "Applied cloud shuffle for playlist=$playlistId, order=${serverOrder.size}")
            }
        }
    }

    fun prioritizeManualQueue(player: Player) {
        val currentIndex = player.currentMediaItemIndex
        if (currentIndex !in 0 until player.mediaItemCount) return
        val items = List(player.mediaItemCount) { player.getMediaItemAt(it) }
        val future = items.drop(currentIndex + 1)
        val manual = future.filter { it.queueOrigin() == QUEUE_ORIGIN_MANUAL }
        val base = future.filter { it.queueOrigin() != QUEUE_ORIGIN_MANUAL }
        if (manual.isEmpty()) return
        reorderFutureInPlace(player, manual + base)
    }

    internal fun adoptController(controller: MediaController) {
        activeController?.takeIf { it !== controller }?.release()
        activeController = controller
    }

    internal fun mediaItemFor(
        song: SearchSong,
        quality: MusicQuality = MusicQualityRuntime.selected,
        queueOrigin: String = QUEUE_ORIGIN_BASE,
        originalIndex: Int = QUEUE_ORIGINAL_INDEX_UNSET,
        artworkOverride: Uri? = null,
        heartMode: Boolean = MeloXPlaybackModeRuntime.heartModeActive,
    ): MediaItem = song.providerTrack?.let { track ->
        ProviderPlaybackCommands.mediaItemFor(
            track = track,
            neteaseQuality = quality,
            queueOrigin = queueOrigin,
            originalIndex = originalIndex,
        )
    } ?: song.toMediaItem(quality, queueOrigin, originalIndex, artworkOverride, heartMode)

    /** Server-order ranking with a local-shuffle fallback for ids it did not return. */
    private fun orderByServerIds(items: List<MediaItem>, order: List<Long>): List<MediaItem> {
        val rank = order.withIndex().associate { (index, id) -> id to index }
        val matched = items.filter { (it.mediaId.toLongOrNull() ?: -1L) in rank }
            .sortedBy { rank[it.mediaId.toLongOrNull()] ?: Int.MAX_VALUE }
        val missing = items.filterNot { (it.mediaId.toLongOrNull() ?: -1L) in rank }.shuffled()
        return matched + missing
    }

    private fun reorderFutureInPlace(player: Player, desiredFuture: List<MediaItem>) {
        val start = player.currentMediaItemIndex + 1
        if (start < 0 || desiredFuture.isEmpty()) return
        val count = player.mediaItemCount
        val current = List(count) { player.getMediaItemAt(it) }
        // 快路径：目标顺序已与当前一致 -> 无操作，零扰动。
        if (desiredFuture.size == count - start &&
            (start until count).all { current[it] === desiredFuture[it - start] }
        ) {
            return
        }
        // 快路径：目标顺序覆盖整个未来区间 -> 一条批量 replaceMediaItems 命令
        //（单次时间线更新）替代至多 N 条 moveMediaItem——后者每条都是一次
        // O(N) 更新 + 事件派发，累计 O(N²) 命令风暴（随机/循环连点卡顿根因）。
        if (desiredFuture.size == count - start) {
            player.replaceMediaItems(start, count, desiredFuture)
            return
        }
        // 部分区间兜底：按模拟出的目标顺序逐条 move。
        val simulated = MutableList(count) { player.getMediaItemAt(it) }
        desiredFuture.forEachIndexed { offset, wanted ->
            val target = start + offset
            if (target !in simulated.indices) return@forEachIndexed
            val from = (target until simulated.size).firstOrNull { simulated[it] === wanted }
                ?: (target until simulated.size).firstOrNull { simulated[it] == wanted }
                ?: return@forEachIndexed
            if (from != target) {
                player.moveMediaItem(from, target)
                val moved = simulated.removeAt(from)
                simulated.add(target, moved)
            }
        }
    }

    private fun MediaItem.queueOrigin(): String =
        mediaMetadata.extras?.getString(QUEUE_ORIGIN_KEY) ?: QUEUE_ORIGIN_BASE

    private fun SearchSong.toMediaItem(
        quality: MusicQuality,
        queueOrigin: String,
        originalIndex: Int = QUEUE_ORIGINAL_INDEX_UNSET,
        artworkOverride: Uri? = null,
        heartMode: Boolean = MeloXPlaybackModeRuntime.heartModeActive,
        playlistId: Long? = null,
    ): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(name)
            .setArtist(artists)
            .setAlbumTitle(album)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(
                Bundle().apply {
                    putString(QUEUE_ORIGIN_KEY, queueOrigin)
                    putInt(QUEUE_ORIGINAL_INDEX_KEY, originalIndex)
                    putString(QUEUE_ENTRY_ID_KEY, UUID.randomUUID().toString())
                    putBoolean(HEART_MODE_KEY, heartMode)
                    putLong(PlaybackTrackIdentity.DurationMsExtra, durationMs.coerceAtLeast(0L))
                    putBoolean(PlaybackTrackIdentity.IsFavoriteExtra, false)
                    playlistId?.let { putLong(PLAYLIST_ID_KEY, it) }
                },
            )
            .apply {
                artworkOverride?.let(::setArtworkUri) ?: artworkUrl
                    ?.takeIf(String::isNotBlank)
                    ?.let { setArtworkUri(Uri.parse(it)) }
            }
            .build()

        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(
                NeteasePlaybackResolver.uriForSong(
                    songId = id,
                    quality = quality,
                    title = name,
                    artist = artists,
                    durationMs = durationMs,
                ),
            )
            .setMediaMetadata(metadata)
            .build()
    }
}
