package com.lladlam.melox.playback

import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.content.pm.ServiceInfo
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import com.lladlam.melox.R
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import androidx.core.app.NotificationCompat
import com.lladlam.melox.MainActivity
import com.lladlam.melox.MeloXAppVisibility
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.lan.MeloXCastAudioProcessor
import com.lladlam.melox.lan.MeloXCastAudioTap
import com.lladlam.melox.lan.MeloXLanCastFormat
import com.lladlam.melox.lan.MeloXLanCastHandshake
import com.lladlam.melox.lan.MeloXLanCastReceiver
import com.lladlam.melox.lan.MeloXLanHost
import com.lladlam.melox.lan.MeloXLanPlayback
import com.lladlam.melox.lan.MeloXLanRelayDataSource
import com.lladlam.melox.lan.MeloXLanRuntime
import com.lladlam.melox.lan.MeloXLanTrack
import com.lladlam.melox.core.audio.MeloXPlaybackUnavailableException
import com.lladlam.melox.core.audio.MusicQualityPreferences
import com.lladlam.melox.core.audio.MusicQuality
import com.lladlam.melox.core.download.MeloXDownloadStore
import com.lladlam.melox.core.download.MeloXProviderDownloadStore
import com.lladlam.melox.core.library.NeteaseLibraryClient
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.network.MeloXNetworkAvailability
import com.lladlam.melox.core.network.NeteaseSearchClient
import com.lladlam.melox.ui.player.MeloXProviderLyricsLoader
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.lyrics.LyricHighlightStrategy
import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.music.model.MusicPage
import com.lladlam.melox.core.music.model.MusicPlaylistSummary
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.provider.local.LocalLibraryRevision
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.core.provider.local.LocalTrackRecord
import com.lladlam.melox.core.remoteconfig.MeloXRemoteConfigPolicy
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.music.provider.PlaylistCapability
import com.lladlam.melox.core.music.provider.UserLibraryCapability
import com.lladlam.melox.core.music.provider.ThirdPartyMusicSourceConsentStore
import com.lladlam.melox.platform.xiaomi.HyperOsFocusBridge
import com.lladlam.melox.platform.vivo.VivoAtomicIslandBridge
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.settings.MeloXSystemLyricTitleMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@OptIn(UnstableApi::class)
class MeloXPlaybackService : MediaSessionService(), MeloXLanHost {
    @Volatile private var player: ExoPlayer? = null
    private var pcmOutputAttached = false
    private var incomingPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    @Volatile private var outputMode = OutputMode.Track
    @Volatile private var nativeFailed = false
    @Volatile private var fallbackPending = false
    @Volatile private var directSpeedBypass = false

    private fun effectiveOutput(): OutputMode =
        if (nativeFailed || directSpeedBypass) OutputMode.Track else outputMode

    private fun readOutputMode() = OutputMode.parse(
        MeloXSettingsPreferences.string(this, OutputMode.KEY, OutputMode.Track.name),
    )

    // Keep the same ExoPlayer, queue, session and playWhenReady. Recreate only the renderer's
    // output on a user selection or a failed device, including for offline tracks.
    private fun reopenOutput(recovering: Boolean = false, forPcm: Boolean = false) {
        val active = player ?: return
        if (hasPreparedMix() || incomingPlayer != null) cancelPreparedMix(releaseStandby = true)
        if (!recovering && !forPcm) {
            nativeFailed = false
            fallbackPending = false
        }
        directSpeedBypass = outputMode == OutputMode.Direct && active.playbackParameters.speed != 1f
        sleepingForOffload = false
        equalizerController.release()
        OutputStatus.message.value = ""
        syncAudioOffloadPolicy(active)
        if (active.currentMediaItem == null || active.playbackState == Player.STATE_ENDED) return
        if (!recovering && active.playbackState == Player.STATE_IDLE) return
        val index = active.currentMediaItemIndex
        val position = active.currentPosition.coerceAtLeast(0L)
        val resume = active.playWhenReady
        active.stop()
        if (active.isCurrentMediaItemSeekable || !active.isCurrentMediaItemLive) active.seekTo(index, position)
        active.prepare()
        active.playWhenReady = resume
        lastObservedPlayingPosMs = C.TIME_UNSET
        lastObservedPlayingAdvanceAtMs = SystemClock.elapsedRealtime()
    }

    private fun handleNativeFailure(mode: OutputMode) {
        if (outputMode != mode || nativeFailed) return
        fallbackPending = true
        nativeFailed = true
        handler.post {
            if (player != null && fallbackPending && outputMode == mode) {
                fallbackPending = false
                reopenOutput(recovering = true)
            }
        }
    }

    private fun sessionPlayer(active: ExoPlayer): Player = when {
        isXiaomiDevice -> {
            // Keep HyperOS's manual-next handling outermost, including after a deck swap.
            if (supportsXiaomiRearLyrics(this)) {
                rearLyricsPublisher = runCatching { SessionLyricsPublisher(active, XIAOMI_LYRIC_KEY) }
                    .onFailure { Log.w(TAG, "Rear lyrics publisher unavailable", it) }.getOrNull()
                rearLyricsEnabled = rearLyricsPublisher != null &&
                    MeloXSettingsPreferences.boolean(this, REAR_LYRICS_SETTING, true)
            }
            HyperOsSessionPlayer(rearLyricsPublisher ?: active)
        }
        isOplusDevice -> runCatching {
            SessionLyricsPublisher(active).also { colorOsLyricsPublisher = it }
        }.getOrElse {
            Log.w(TAG, "ColorOS lyrics publisher unavailable", it)
            active
        }
        else -> active
    }

    private fun attachDeck(session: MediaSession, active: ExoPlayer) {
        val current = session.player.unwrapHyperOs()
        if (current is SessionLyricsPublisher) current.attach(active)
        else session.setPlayer(sessionPlayer(active))
    }

    private fun Player.unwrapHyperOs(): Player = if (this is HyperOsSessionPlayer) wrappedPlayer else this

    private fun sessionDeck(): Player? = when (val current = mediaSession?.player?.unwrapHyperOs()) {
        is SessionLyricsPublisher -> current.deck
        else -> current
    }
    private lateinit var mediaSourceFactory: DefaultMediaSourceFactory
    private lateinit var mediaPrefetcher: MeloXMediaPrefetcher
    private lateinit var downloadStore: MeloXDownloadStore
    private lateinit var providerDownloadStore: MeloXProviderDownloadStore
    private lateinit var playbackResolver: NeteasePlaybackResolver
    private lateinit var autoMixAnalyzer: MeloXAutoMixAudioAnalyzer
    private lateinit var equalizerController: MeloXEqualizerController
    private lateinit var playbackHistoryReporter: MeloXPlaybackHistoryReporter
    private var historySongId: Long? = null
    /**
     * 已经**真正出过声**并被记进历史/自动缓存计数的曲目。
     *
     * ⚠ 播放历史不能再在 `onMediaItemTransition` 里记（2026-09-28 修）：
     *   切到一首无音源的 VIP 歌时 transition 照样触发，于是「播过」被写进历史，
     *   而这首歌连一个字节的音频都没出来。改成进 `STATE_READY` 且真的在播时才落库。
     */
    private var startedSongId: Long? = null
    private var lastHistoryEntry: String? = null
    /** 连续跳过「无音源」曲目的次数，用来防止整队都无音源时无限打转。 */
    private var unavailableSkipStreak = 0
    private val listenedTimeTracker = MeloXListenedTimeTracker()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var fallbackNotice: android.widget.Toast? = null
    private var lastFallbackAttempt: Pair<MusicResourceId, String>? = null
    private var lastFallbackAt = 0L

    private fun clearFallbackNotice() {
        fallbackNotice?.cancel()
        fallbackNotice = null
        lastFallbackAttempt = null
    }

    private fun notifyFallbackAttempt(track: MusicResourceId, provider: String) {
        serviceScope.launch {
            val active = player ?: return@launch
            // The same resolver also runs for prefetch and background analysis.
            if (!active.playWhenReady || active.playbackState == Player.STATE_READY ||
                PlaybackTrackIdentity.fromMediaItem(active.currentMediaItem) != track) return@launch
            val attempt = track to provider
            val now = android.os.SystemClock.elapsedRealtime()
            if (lastFallbackAttempt == attempt && now - lastFallbackAt < 5_000L) return@launch
            lastFallbackAttempt = attempt
            lastFallbackAt = now
            fallbackNotice?.cancel()
            fallbackNotice = android.widget.Toast.makeText(
                this@MeloXPlaybackService, "当前音源不可用，将为你尝试${provider}音源",
                android.widget.Toast.LENGTH_SHORT,
            ).also { it.show() }
        }
    }
    private var recommendationJob: Job? = null
    private var recommendationSeed: String? = null
    private var recommendationRetrySeed: String? = null
    private var recommendationRetryAfterRealtimeMs = 0L
    private var systemLyricsJob: Job? = null
    private var systemLyricsRetryAt = 0L
    private val islandUpdates = IslandUpdates<IslandFrame>()
    private var publishedFavorite: Boolean? = null
    private var systemLyricsMediaId: String? = null
    private var systemLyricsDocument: LyricsDocument? = null
    private var lyricOverlayIndex = C.INDEX_UNSET
    private var lyricOverlayMode: MeloXSystemLyricTitleMode? = null
    private var systemLyricsLastIndex = Int.MIN_VALUE
    private var systemLyricsLastPlaying = false
    private val lyricsNotificationArtwork = LyricsNotificationArtwork()
    /** 防止高频切歌引发 ExoPlayer 状态混乱的防抖时间戳（单位：毫秒） */
    private var lastSkipRealtimeMs = 0L
    /**
     * 播放器被「用户/系统」暂停（而不是播到末尾自动停）时为 true。
     * 用于阻止 `resumeEndedAutoplayIfReady` 在后台被暂停后（音频焦点丢失、
     * 通知栏暂停等）于 STATE_ENDED 强行 seek+play——单曲循环下这会幽灵重启：
     * 进度条继续走、但 offload 音轨没有重新武装 ⇒ 没声音。
     */
    private var pausedByUserOrSystem = false

    private var notificationLeftAction = MeloXNotificationAction.PlayMode
    private var notificationRightAction = MeloXNotificationAction.Favorite
    private var notificationButtons: List<CommandButton> = emptyList()
    private val notificationFavoriteJobs = mutableMapOf<String, Job>()
    private val mixPreferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "auto_mix" || key.startsWith("automix_")) {
            cachedAutoMixSettings = MeloXAutoMixSettings.read(this)
            cachedAutoMixSettingsAt = SystemClock.elapsedRealtime()
            if (!MeloXPlaybackModeRuntime.autoMixEnabled || !cachedAutoMixSettings.analyzeStreaming) {
                backgroundAnalysisJob?.cancel()
                smartQueueJob?.cancel()
            }
            if (mixStartedAt == 0L || !MeloXPlaybackModeRuntime.autoMixEnabled ||
                (mixLoop && !cachedAutoMixSettings.mixLoops)) {
                cancelPreparedMix(releaseStandby = !MeloXPlaybackModeRuntime.autoMixEnabled)
            }
            handler.removeCallbacks(modeMonitor)
            handler.post(modeMonitor)
        }
    }

    private val notificationPreferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "playback_save_queue") {
            pendingQueueSave?.cancel()
            if (MeloXSettingsPreferences.boolean(this, key, true)) persistQueueIfEnabled()
            else MeloXPlaybackQueueStore.clear(this)
        }
        if (key == "playback_allow_other_apps") player?.let(::applyAudioFocusPolicy)
        if (key == OutputMode.KEY) {
            outputMode = readOutputMode()
            reopenOutput()
        }
        if (key == "notification_left_action" || key == "notification_right_action") refreshNotificationButtons()
        if (key == "lyrics_notifications_enabled") {
            lyricNotificationAccess.invalidate()
            if (!MeloXSettingsPreferences.boolean(this, key, false)) clearLyricsNotification()
        }
        if (key == "hyperos_super_island_enabled" && isXiaomiDevice) {
            islandAccess.invalidate()
            player?.let(::updateSuperIsland)
        }
        if (rearLyricsPublisher != null && (key == REAR_LYRICS_SETTING || key == "lyrics_advance_ms" || key == null)) {
            rearLyricsEnabled = MeloXSettingsPreferences.boolean(this, REAR_LYRICS_SETTING, true)
            if (rearLyricsEnabled) scheduleRearLyrics() else clearRearLyrics()
        }
    }

    @Volatile private var lanPlayback = MeloXLanPlayback()
    // Timeline is immutable. Build the LAN projection only if a client actually requests it.
    @Volatile private var lanQueue: Lazy<List<MeloXLanTrack>> = lazyOf(emptyList())
    private fun snapshotLanQueue(timeline: androidx.media3.common.Timeline) {
        lanQueue = lazy { readLanQueue(timeline) }
    }
    private var lanBarrier = false
    private var lanPreparing = false
    private var lanCommit: Runnable? = null
    private var lanCastReceiver: MeloXLanCastReceiver? = null
    private var lanTogetherSharesDevice = false
    private var lanTogetherLastSeekAtMs = 0L
    @Volatile private var screenInteractive = true
    @Volatile private var sleepingForOffload = false
    private var audioOffloadAllowed: Boolean? = null
    /** 当前因断流/卡死恢复而临时绕过硬件直通（AudioOffload）的曲目 mediaId，切歌即重置。 */
    private var offloadBypassedMediaId: String? = null
    /** 同一首曲目的自动断点续播恢复次数（防止死循环，最多 2 次）。 */
    private var stalledRecoveryMediaId: String? = null
    private val recoveryGuard = PlaybackRecoveryGuard()
    private var stalledRecoveryCount = 0
    private var recoveryProgressMs = 0L
    private val bufferingWatch = BufferingWatch()
    private var manualQueueDirty = true
    private var lastObservedPlayingMediaId: String? = null
    private var lastObservedPlayingPosMs = C.TIME_UNSET
    private var lastObservedPlayingAdvanceAtMs = 0L
    private var stallWatchdogScheduled = false
    private val stallWatchdog = object : Runnable {
        override fun run() {
            stallWatchdogScheduled = false
            val active = player ?: return
            if (!active.playWhenReady) return
            val item = active.currentMediaItem ?: return
            val now = SystemClock.elapsedRealtime()
            when (active.playbackState) {
                Player.STATE_BUFFERING -> {
                    val elapsed = bufferingWatch.stalledFor(now, active.totalBufferedDuration)
                    if (elapsed >= STALL_BUFFERING_TIMEOUT_MS) {
                        Log.w(TAG, "Playback stalled in STATE_BUFFERING for ${elapsed}ms, attempting seamless recovery")
                        bufferingWatch.reset()
                        retryStalledPlayback(active, buffering = true)
                        return
                    }
                    scheduleStallWatchdog()
                }
                Player.STATE_READY -> {
                    bufferingWatch.reset()
                    if (active.isPlaying) {
                        // Audio Offload 深度休眠期间 ExoPlayer 刻意不推进软件时钟，绝不误判为卡死。
                        if (sleepingForOffload || !screenInteractive) {
                            lastObservedPlayingPosMs = C.TIME_UNSET
                            lastObservedPlayingAdvanceAtMs = now
                            return
                        }
                        val pos = active.currentPosition
                        val mediaId = item.mediaId
                        if (mediaId != lastObservedPlayingMediaId || pos != lastObservedPlayingPosMs) {
                            val sameObservation = mediaId == lastObservedPlayingMediaId && lastObservedPlayingPosMs != C.TIME_UNSET
                            val previousPos = lastObservedPlayingPosMs
                            lastObservedPlayingMediaId = mediaId
                            lastObservedPlayingPosMs = pos
                            lastObservedPlayingAdvanceAtMs = now
                            // 稳定前进超过 8 秒后清零该曲目的恢复计数。
                            if (mediaId == stalledRecoveryMediaId && stalledRecoveryCount > 0) {
                                val delta = pos - previousPos
                                if (sameObservation && delta in 1..4_000L) recoveryProgressMs += delta
                                else recoveryProgressMs = 0L
                                if (recoveryProgressMs >= 8_000L) stalledRecoveryCount = 0
                            }
                        } else if (
                            lastObservedPlayingAdvanceAtMs > 0L &&
                            now - lastObservedPlayingAdvanceAtMs >= STALL_FROZEN_PLAYING_TIMEOUT_MS
                        ) {
                            Log.w(TAG, "Playback position frozen at ${pos}ms for ${now - lastObservedPlayingAdvanceAtMs}ms, disabling offload and recovering")
                            lastObservedPlayingAdvanceAtMs = now
                            retryStalledPlayback(active, buffering = false)
                            return
                        }
                        scheduleStallWatchdog()
                    }
                }
                else -> {
                    bufferingWatch.reset()
                }
            }
        }
    }
    private var screenStateReceiverRegistered = false
    private var sleepTimerScheduledEndMs = 0L
    private val sleepTimerRunnable = Runnable {
        sleepTimerScheduledEndMs = 0L
        player?.let(::enforceSleepTimer)
    }
    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    handler.removeCallbacks(flushIsland)
                    islandUpdates.cancelPending()
                    superLyricPublisher?.pauseForScreenOff()
                    // 息屏且正常播放中时立刻停掉定时看门狗，不打断 AudioOffload 深度休眠。
                    if (player?.playbackState == Player.STATE_READY) {
                        cancelStallWatchdog()
                    }
                    player?.let(::persistQueuePositionIfEnabled)
                    if (!isLanSessionActive()) {
                        handler.removeCallbacks(lanStateRunnable)
                    }
                    if (mixStartedAt == 0L && !MeloXPlaybackModePreferences.autoMix(this@MeloXPlaybackService)) {
                        handler.removeCallbacks(modeMonitor)
                        scheduleSleepTimerIfNeeded()
                    }
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    val wasOff = !screenInteractive
                    screenInteractive = true
                    lyricNotificationAccess.invalidate()
                    islandAccess.invalidate()
                    if (wasOff) {
                        player?.let(::updateSuperIsland)
                        handler.removeCallbacks(sleepTimerRunnable)
                        sleepTimerScheduledEndMs = 0L
                        handler.removeCallbacks(modeMonitor)
                        handler.post(modeMonitor)
                        if (isLanSessionActive()) {
                            handler.removeCallbacks(lanStateRunnable)
                            handler.post(lanStateRunnable)
                        } else {
                            player?.let { lanPlayback = buildLanPlayback(it) }
                        }
                        superLyricPublisher?.syncPlayback()
                        if (player?.playWhenReady == true && !sleepingForOffload) {
                            lastObservedPlayingPosMs = C.TIME_UNSET
                            lastObservedPlayingAdvanceAtMs = SystemClock.elapsedRealtime()
                            scheduleStallWatchdog()
                        }
                    }
                }
            }
        }
    }

    private fun isLanSessionActive(): Boolean =
        MeloXLanRuntime.isCasting() ||
            MeloXLanRuntime.isHostingTogether() ||
            MeloXLanRuntime.isGuestTogether() ||
            com.lladlam.melox.dlna.DlnaSession.active

    private fun scheduleSleepTimerIfNeeded() {
        val end = MeloXSettingsPreferences.long(this, SLEEP_TIMER_END_KEY, 0L)
        if (end <= 0L) {
            handler.removeCallbacks(sleepTimerRunnable)
            sleepTimerScheduledEndMs = 0L
            return
        }
        val remainingMs = (end - System.currentTimeMillis()).coerceAtLeast(0L)
        if (sleepTimerScheduledEndMs == end) return
        handler.removeCallbacks(sleepTimerRunnable)
        sleepTimerScheduledEndMs = end
        handler.postDelayed(sleepTimerRunnable, remainingMs)
    }

    private val lanStateRunnable = object : Runnable {
        override fun run() {
            val lanActive = isLanSessionActive()
            if (lanActive) {
                player?.let {
                    lanPlayback = buildLanPlayback(it)
                }
                MeloXLanRuntime.onPlaybackUpdated()
                handler.postDelayed(this, 100L)
            } else if (screenInteractive) {
                player?.let { lanPlayback = buildLanPlayback(it) }
                handler.postDelayed(this, 2_000L)
            }
        }
    }

    private val isOplusDevice: Boolean by lazy {
        val m = Build.MANUFACTURER.orEmpty()
        listOf("OPPO", "OnePlus", "realme", "OPlus").any { m.equals(it, ignoreCase = true) }
    }
    private val isXiaomiDevice: Boolean by lazy { HyperOsFocusBridge.isXiaomi() }
    private val lyricNotificationAccess = LyricNotificationAccess {
        LyricNotificationAccess.canPost(this, LYRICS_NOTIFICATION_CHANNEL)
    }
    private val islandAccess = LyricNotificationAccess {
        HyperOsFocusBridge.supportsSuperIsland(this) &&
            LyricNotificationAccess.canPost(this, HyperOsFocusBridge.SUPER_ISLAND_CHANNEL)
    }

    private fun canShowIslandLyrics(): Boolean =
        isXiaomiDevice && islandAccess.allowed(
            MeloXSettingsPreferences.boolean(this, "hyperos_super_island_enabled", false),
        )
    private val isVivoDevice: Boolean by lazy { VivoAtomicIslandBridge.isSupported() }

    private var colorOsLyricsPublisher: SessionLyricsPublisher? = null
    private var rearLyricsPublisher: SessionLyricsPublisher? = null
    private var rearLyricsEnabled = false
    private var rearAdvanceMs: Long? = null
    private var rearFormatJob: Job? = null
    private var superLyricPublisher: SuperLyricPublisher? = null
    private var systemLyricsExternalSongKey: String? = null
    private var systemLyricsLastNotificationKey: String? = null
    private var systemLyricsSessionGeneration = 0L
    private var updatingSystemLyricsMetadata = false
    private var mixAnalysisJob: Job? = null
    private var mixAnalysisSourceId: String? = null
    private var mixAnalysisTargetId: String? = null
    private var mixAnalysisTargetIndex = -1
    private var mixAnalysisSettings: MeloXAutoMixSettings? = null
    private var analyzedMixPlan: MeloXAutoMixPlan? = null
    private var preparedMixSourceId: String? = null
    private var preparedMixTargetId: String? = null
    private var autoMixRetrySourceId: String? = null
    private var autoMixRetryAfterRealtimeMs = 0L
    private var mixStartedAt = 0L
    private var mixDurationMs = 0L
    private var mixBaseVolume = 1f
    private var mixOutgoingStartPositionMs = 0L
    private var mixIncomingStartPositionMs = 0L
    private var mixLastProgress = 0.0
    private var mixLoop = false
    private var mixCueMs = 0L
    private var mixDueInMs = Long.MAX_VALUE
    private var mixLastAdvanceMs = 0L
    private var mixLastIncomingMs = 0L
    private var mixBaseParameters = androidx.media3.common.PlaybackParameters.DEFAULT
    private var applyingMixGain = false
    private var cancellingMix = false
    private val autoMixStateLock = Any()
    private var playlistAnalysisJob: Job? = null
    private var analysisForegroundStarted = false
    private var backgroundAnalysisJob: Job? = null
    private var backgroundAnalysisScheduledId: String? = null
    private var smartQueueJob: Job? = null
    private var prefetchJob: Job? = null
    private var notificationArtworkRevision = 0
    private val notificationArtworkRefresh = Runnable {
        if (notificationArtworkRevision <= 0 || !MeloXSettingsRuntime.lyricNotificationsEnabled) return@Runnable
        if (isXiaomiDevice && islandUpdates.inTransport(SystemClock.uptimeMillis())) return@Runnable
        lyricsNotificationSource?.let { (line, next, metadata) ->
            postLyricsNotification(line, next, metadata)
        }
    }
    @Volatile private var lyricsNotificationSource: Triple<String, String, MediaMetadata>? = null
    private var smartQueueJobGeneration = 0L
    private var smartQueueSourceId: String? = null
    private var smartQueueGeneration = -1L
    private var mixSettings = MeloXAutoMixSettings()
    private var cachedAutoMixSettings = MeloXAutoMixSettings()
    private var cachedAutoMixSettingsAt = 0L
    private var mixPlan = MeloXAutoMixPlan(0L, 0L)
    private val mixEqualizerEnvelope = MeloXAutoMixEqualizerEnvelope()
    private var lastMaintenanceRealtimeMs = 0L
    private var lastQueuePositionPersistRealtimeMs = 0L
    private var appliedAudioFocusPolicy: Boolean? = null

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    private val playerListener = object : Player.Listener {
        override fun onVolumeChanged(volume: Float) {
            if (mixStartedAt > 0L && !applyingMixGain && !cancellingMix) {
                mixBaseVolume = volume.coerceIn(0f, 1f)
                MeloXAutoMixTransitionRuntime.masterVolume = mixBaseVolume
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (hasPreparedMix() || mixAnalysisSourceId != null) cancelPreparedMix()
            recoveryGuard.invalidate()
            val active = player
            if (fallbackPending && isAudioTrackOrOffloadError(error)) return
            if (outputMode != OutputMode.Track && isAudioTrackOrOffloadError(error) && !nativeFailed) {
                handleNativeFailure(outputMode)
                return
            }
            // 设置 → 播放：无音频源时是否自动跳到下一首（默认开）。
            val skipUnavailable = MeloXSettingsPreferences.boolean(this@MeloXPlaybackService, "playback_skip_unavailable", true)
            val outputError = isAudioTrackOrOffloadError(error)
            if (active != null && !outputError && skipUnavailable && !MeloXNetworkAvailability.isOnline(this@MeloXPlaybackService)) {
                if (skipToNextDownloaded(active)) {
                    Log.i(TAG, "Offline playback skipped unavailable item after player error")
                    return
                }
            }
            Log.e(TAG, "Playback failed: code=${error.errorCodeName}, message=${error.message}", error)
            // ── 无音源（VIP / 会员 / 版权 / 地区 / 拿不到链接）────────────────
            // ⚠ 旧行为：**在线时什么都不做**，播放器就此卡在 STATE_IDLE + 错误态。
            //   于是迷你栏滑过去后，`MeloXIOSMiniPlayer` 的 1.5s 兜底把内容弹回原来
            //   那首 ⇒ 用户看到「怎么滑，一段时间后都会变回原来的歌曲」；而
            //   `onMediaItemTransition` 早就把这首没出声的歌写进了历史/推荐记录。
            //   这类错误**重试没有意义**（再试一万次也没有链接），正确做法是向前跳过。
            if (active == null || !isUnavailableSourceError(error)) {
                // 流媒体中途断流、URL 签名过期（HTTP 403/410）、EOF 或 Offload 异常：
                // 在线时优先自动刷新直链、清理截断缓存并从断点续播，最多重试 2 次。
                if (active != null && (outputError || MeloXNetworkAvailability.isOnline(this@MeloXPlaybackService))) {
                    val recovered = attemptPlaybackRecovery(
                        active = active,
                        reason = error.errorCodeName,
                        forceDisableOffload = outputError,
                        failure = error,
                    )
                    if (recovered) return
                }
                MeloXPlaybackNotice.show(
                    this@MeloXPlaybackService,
                    MeloXPlaybackNotice.describe(
                        error,
                        offline = !MeloXNetworkAvailability.isOnline(this@MeloXPlaybackService),
                    ),
                )
                return
            }
            val title = active.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty()
            val skipped = skipUnavailable && skipForwardFromUnavailable(active)
            Log.i(TAG, "Unavailable source: ${error.message}, skipped=$skipped")
            // 跳不过去（单曲循环 / 整队都无音源）时也必须出声，否则又是零反馈。
            val message = when {
                title.isBlank() -> if (skipped) "当前歌曲暂无可播放音源，已跳过" else "当前歌曲暂无可播放音源"
                skipped -> "《$title》暂无可播放音源，已跳过"
                else -> "《$title》暂无可播放音源"
            }
            MeloXPlaybackNotice.show(this@MeloXPlaybackService, message)
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (player === this@MeloXPlaybackService.player &&
                (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) || player.currentMediaItem?.mediaId != observedMediaId)
            ) observeFavorite()
            // A gapless transition can keep both READY and isPlaying unchanged.
            if (player === this@MeloXPlaybackService.player && player.isPlaying &&
                events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY)
            ) markSongActuallyPlayed(player)
            if (events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) &&
                outputMode == OutputMode.Direct && directSpeedBypass != (player.playbackParameters.speed != 1f)
            ) {
                handler.post {
                    if (this@MeloXPlaybackService.player === player && outputMode == OutputMode.Direct &&
                        directSpeedBypass != (player.playbackParameters.speed != 1f)) reopenOutput()
                }
            }
            lanPlayback = buildLanPlayback(player)
            if (isXiaomiDevice && player === this@MeloXPlaybackService.player && events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                )
            ) {
                // Applies to system MediaSession commands as well as the custom Focus card.
                // The player itself changes immediately. Keep old lyric/cover callbacks
                // from replacing the card while SystemUI is handling the button.
                if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                    handler.removeCallbacks(flushIsland)
                    handler.removeCallbacks(notificationArtworkRefresh)
                    islandUpdates.beginTransport(SystemClock.uptimeMillis())
                    HyperOsFocusBridge.cancelPendingCheck()
                }
                this@MeloXPlaybackService.player?.let(::updateSuperIsland)
                scheduleRearLyrics()
            }
            MeloXLanRuntime.onPlaybackUpdated()
            if (events.containsAny(
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                )
            ) {
                handler.post { refreshNotificationButtons() }
            }
            if (events.containsAny(Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                if (hasPreparedMix() || mixAnalysisSourceId != null) cancelPreparedMix()
                if (player.repeatMode == Player.REPEAT_MODE_ONE) {
                    prefetchJob?.cancel()
                    smartQueueJob?.cancel()
                    recommendationJob?.cancel()
                }
                autoMixRetrySourceId = null
            }
            // Issue #130: 播放顺序变化时持久化到 SharedPreferences
            if (events.contains(Player.EVENT_REPEAT_MODE_CHANGED)) {
                MeloXPlaybackModePreferences.setRepeatMode(this@MeloXPlaybackService, player.repeatMode)
            }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (hasPreparedMix() && (reason == Player.DISCONTINUITY_REASON_SEEK ||
                    reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT || reason == Player.DISCONTINUITY_REASON_REMOVE)) {
                cancelPreparedMix()
            }
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT ||
                reason == Player.DISCONTINUITY_REASON_REMOVE || reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                recoveryGuard.invalidate()
            }
            player?.let { active ->
                active.prepareAfterFailedSkip(
                    oldPosition.mediaItemIndex, newPosition.mediaItemIndex, reason,
                    isCurrent = { player === active },
                    post = { task -> handler.post { task() } },
                )
            }
            bufferingWatch.reset()
            if (reason == Player.DISCONTINUITY_REASON_SEEK && newPosition.positionMs == 0L) {
                lastHistoryEntry = null
            }
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                com.lladlam.melox.usb.MeloXUsbAudioSession.onSeek()
            }
            if (!lanPreparing && reason == Player.DISCONTINUITY_REASON_SEEK) MeloXLanRuntime.onTogetherSeek()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // This listener is also attached to AutoMix's standby deck; derive
            // the USB clock state from the deck that currently owns playback
            // so pausing the standby deck cannot freeze the DAC.
            com.lladlam.melox.usb.MeloXUsbAudioSession.onPlaybackChanged(player?.isPlaying == true)
            listenedTimeTracker.onPlayingChanged(SystemClock.elapsedRealtime(), isPlaying)
            Log.d(TAG, "isPlaying=$isPlaying")
            // 与 STATE_READY 那条路径互补：无缝切歌（新歌已预加载、不经过 BUFFERING）
            // 时 `onPlaybackStateChanged` 可能根本不触发，这里兜住。
            if (isPlaying) {
                player?.let {
                    markSongActuallyPlayed(it)
                    prefetchFollowing(it)
                }
                if (screenInteractive && !sleepingForOffload) scheduleStallWatchdog()
            } else {
                prefetchJob?.cancel()
                if (player?.playWhenReady != true) cancelStallWatchdog()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) recoveryGuard.invalidate()
            bufferingWatch.reset()
            if (playWhenReady) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    stalledRecoveryCount = 0
                    lastObservedPlayingPosMs = C.TIME_UNSET
                }
                if (player?.playbackState == Player.STATE_BUFFERING || (screenInteractive && !sleepingForOffload)) {
                    scheduleStallWatchdog()
                }
            } else {
                cancelStallWatchdog()
            }
            if (lanBarrier && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                player?.let { lanPlayback = buildLanPlayback(it) }
                MeloXLanRuntime.onTogetherTrackEnded()
            }
            if (!playWhenReady && !cancellingMix && hasPreparedMix()) {
                Log.i(TAG, "AutoMix cancelled because playback paused: reason=$reason")
                cancelPreparedMix()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val active = player ?: return
            if (playbackState == Player.STATE_BUFFERING && active.playWhenReady) {
                bufferingWatch.stalledFor(SystemClock.elapsedRealtime(), active.totalBufferedDuration)
                if (active.currentPosition > 0L) Log.i(TAG, "Buffering at ${active.currentPosition}ms, buffered=${active.totalBufferedDuration}ms, screen=$screenInteractive")
                scheduleStallWatchdog()
            } else {
                bufferingWatch.reset()
                if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
                    cancelStallWatchdog()
                }
            }
            if (playbackState == Player.STATE_READY && active.isPlaying) {
                markSongActuallyPlayed(active)
                if (screenInteractive && !sleepingForOffload) scheduleStallWatchdog()
            }
            if (playbackState == Player.STATE_ENDED) {
                if (lanBarrier) {
                    lanPlayback = buildLanPlayback(active)
                    MeloXLanRuntime.onTogetherTrackEnded()
                    return
                }
                historySongId?.let {
                    playbackHistoryReporter.recordDuration(
                        it,
                        elapsedMs = listenedTimeTracker.elapsedMs(
                            SystemClock.elapsedRealtime(),
                            active.duration.takeIf { value -> value != C.TIME_UNSET && value > 0L },
                        ),
                    )
                }
                historySongId = null
                listenedTimeTracker.reset(SystemClock.elapsedRealtime(), false)
                if (!MeloXNetworkAvailability.isOnline(this@MeloXPlaybackService)) {
                    if (!skipToNextDownloaded(active)) active.pause()
                    return
                }
                ensureAutoplayRecommendations()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            clearFallbackNotice()
            // A native repeat/skip that won the race invalidates both the old deck and its analysis.
            if (hasPreparedMix() || mixAnalysisSourceId != null) cancelPreparedMix()
            LocalLibraryRevision.activeFile = mediaItem?.localFileKey()
            recoveryGuard.invalidate()
            player?.let { updateWakeMode(it, mediaItem) }
            manualQueueDirty = true
            recommendationSeed = null
            recommendationRetrySeed = null
            recommendationRetryAfterRealtimeMs = 0L
            autoMixRetrySourceId = null
            autoMixRetryAfterRealtimeMs = 0L
            bufferingWatch.reset()
            lastObservedPlayingMediaId = mediaItem?.mediaId
            lastObservedPlayingPosMs = C.TIME_UNSET
            lastObservedPlayingAdvanceAtMs = SystemClock.elapsedRealtime()
            if (mediaItem?.mediaId != stalledRecoveryMediaId) {
                stalledRecoveryMediaId = mediaItem?.mediaId
                stalledRecoveryCount = 0
            }
            if (offloadBypassedMediaId != null && offloadBypassedMediaId != mediaItem?.mediaId) {
                offloadBypassedMediaId = null
                player?.let(::syncAudioOffloadPolicy)
            }
            val transitionedId = mediaItem?.mediaId?.toLongOrNull(); val previousHistoryId = historySongId
            if (previousHistoryId != null && previousHistoryId != transitionedId) {
                playbackHistoryReporter.recordDuration(previousHistoryId, elapsedMs = listenedTimeTracker.elapsedMs(SystemClock.elapsedRealtime()))
            }
            if (transitionedId != previousHistoryId) {
                startedSongId = null
                historySongId = transitionedId
                listenedTimeTracker.reset(SystemClock.elapsedRealtime(), player?.isPlaying == true)
                // ⚠ 这里**不再** recordStart / recordPlayback（2026-09-28 修）：
                //   transition 只说明「切过去了」，不说明「出声了」。无音源的歌同样
                //   会走到这里，旧实现于是把它记进了历史与自动缓存计数。
                //   落库推迟到 `onPlaybackStateChanged(STATE_READY)` → `markSongActuallyPlayed`。
            }
            MeloXAudioReactiveRuntime.select(mediaItem?.mediaId)
            mediaItem?.let(::scheduleBackgroundAnalysis)
            // Smart Queue starts with one visible item and appends exactly one
            // analyzed match at a time. It must also run for the initial item,
            // not only after a Media3 automatic transition.
            mediaItem?.let { scheduleSmartQueueNext(it.mediaId) }
            val active = player
            if (mediaItem?.mediaId != systemLyricsMediaId || (lyricOverlayIndex != C.INDEX_UNSET &&
                    lyricOverlayIndex != active?.currentMediaItemIndex)) {
                active?.let(::restoreSystemLyricsMetadata)
                resetSystemLyrics(mediaItem)
            }
            if (active != null) {
                applyLocalArtworkMetadata(active)
                prefetchFollowing(active)
                if (
                    MeloXPlaybackModePreferences.autoplay(this@MeloXPlaybackService) &&
                    active.currentMediaItemIndex >= active.mediaItemCount - 1 &&
                    MeloXNetworkAvailability.isOnline(this@MeloXPlaybackService)
                ) {
                    ensureAutoplayRecommendations()
                }
                if (!MeloXNetworkAvailability.isOnline(this@MeloXPlaybackService)) {
                    val id = active.currentMediaItem?.mediaId?.toLongOrNull()
                    if (id != null && !downloadStore.contains(id)) {
                        skipToNextDownloaded(active)
                    }
                }
            }
            // 切歌 ⇒ 当前索引变了，立即持久化索引（断点续播依赖它）。
            player?.let(::persistQueuePositionIfEnabled)
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId > 0) equalizerController.attach(audioSessionId) else equalizerController.release()
        }


        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (updatingSystemLyricsMetadata) return
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                manualQueueDirty = true
                if (!queueRestoreFinished.value) queueTouchedDuringRestore = true
                snapshotLanQueue(timeline)
            }
            // The standby owns a snapshot of the entire queue. Even a deletion
            // after its target must not be undone when we promote that snapshot.
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED &&
                (hasPreparedMix() || mixAnalysisSourceId != null)) cancelPreparedMix()
            // 队列结构变了（playQueue 全量入队 / moveMediaItem 重排 / 增删）→ 立即持久化，
            // 这样即使进程随后被系统杀掉，冷启动也能恢复整条队列而不是空的。
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                if (timeline.isEmpty) {
                    pendingQueueSave?.cancel()
                    pendingQueueSave = null
                    MeloXPlaybackQueueStore.clear(this@MeloXPlaybackService)
                } else persistQueueIfEnabled()
            }
        }
    }

    private fun allowAppActions(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean =
        controller.isTrusted || controller.uid == android.os.Process.myUid() ||
            session.isMediaNotificationController(controller)

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private val sessionCallback = object : MediaSession.Callback {
        override fun onSetRating(
            session: MediaSession, controller: MediaSession.ControllerInfo, rating: androidx.media3.common.Rating,
        ): ListenableFuture<SessionResult> {
            if (!allowAppActions(session, controller))
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            return when (rating) {
                is androidx.media3.common.HeartRating -> dispatchSystemFavorite(rating.isRated && rating.isHeart)
                is androidx.media3.common.ThumbRating -> dispatchSystemFavorite(rating.isRated && rating.isThumbsUp)
                else -> Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
        }

        override fun onSetRating(
            session: MediaSession, controller: MediaSession.ControllerInfo, mediaId: String, rating: androidx.media3.common.Rating,
        ): ListenableFuture<SessionResult> = if (player?.currentMediaItem?.mediaId == mediaId)
            onSetRating(session, controller, rating)
        else Futures.immediateFuture(SessionResult(SessionError.ERROR_INVALID_STATE))

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val result = MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            if (!allowAppActions(session, controller)) {
                return result.build()
            }
            val commands = result.build().availableSessionCommands.buildUpon()
                .add(SessionCommand(ACTION_NOTIFICATION_LEFT, Bundle.EMPTY))
                .add(SessionCommand(ACTION_NOTIFICATION_RIGHT, Bundle.EMPTY))
                .add(SessionCommand(ACTION_CUSTOM_FAVORITE, Bundle.EMPTY))
                .add(SessionCommand(ACTION_CUSTOM_LIKE, Bundle.EMPTY))
                .add(SessionCommand(ACTION_CUSTOM_GPM_FAVORITE, Bundle.EMPTY))
                .add(SessionCommand(ACTION_CUSTOM_VIVO_FAVORITE, Bundle.EMPTY))
                .apply {
                    if (rearLyricsPublisher != null) add(SessionCommand(COLOR_OS_READ_LYRICS, Bundle.EMPTY))
                    if (isOplusDevice && colorOsLyricsPublisher != null) {
                        add(SessionCommand(COLOR_OS_TRANSLATION_ACTION, Bundle.EMPTY))
                        add(SessionCommand(COLOR_OS_READ_LYRICS, Bundle.EMPTY))
                    }
                }
                .build()
            return result.setAvailableSessionCommands(commands).build()
        }

        override fun onPlayerCommandRequest(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            playerCommand: Int,
        ): Int {
            if (com.lladlam.melox.dlna.DlnaSession.active) {
                when (playerCommand) {
                    Player.COMMAND_PLAY_PAUSE -> com.lladlam.melox.dlna.DlnaSession.toggle()
                    Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> com.lladlam.melox.dlna.DlnaSession.next()
                    Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> com.lladlam.melox.dlna.DlnaSession.previous()
                    else -> return super.onPlayerCommandRequest(session, controller, playerCommand)
                }
                return SessionResult.RESULT_INFO_SKIPPED
            }
            // The in-app previous button and the notification/MediaSession
            // previous button must obey the same "restart after 5 seconds"
            // preference. Media3's default uses a 3-second threshold, which is
            // why disabling the setting only worked inside the app.
            if (playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS ||
                playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) {
                cancelPreparedMix()
                val player = session.player
                val restartAfterFiveSeconds = MeloXSettingsRuntime.previousRestartsAfterFiveSeconds
                if (restartAfterFiveSeconds && player.currentPosition >= 5_000L) {
                    player.seekTo(0L)
                } else if (player.hasPreviousMediaItem()) {
                    player.seekToPreviousMediaItem()
                } else {
                    player.seekTo(0L)
                }
                return SessionResult.RESULT_INFO_SKIPPED
            }
            return when (MeloXAutoMixTransportPolicy.action(
                command = playerCommand,
                hasPreparedMix = hasPreparedMix(),
                transitionStarted = mixStartedAt > 0L && !mixLoop,
                playWhenReady = session.player.playWhenReady,
            )) {
                MeloXAutoMixTransportAction.Allow -> SessionResult.RESULT_SUCCESS
                MeloXAutoMixTransportAction.PauseAndCancel -> {
                    pauseAllAndCancelMix()
                    SessionResult.RESULT_INFO_SKIPPED
                }
                MeloXAutoMixTransportAction.CancelThenAllow -> {
                    cancelPreparedMix()
                    SessionResult.RESULT_SUCCESS
                }
                MeloXAutoMixTransportAction.ContinueOnIncoming -> if (promoteIncomingSessionDuringMix()) {
                    SessionResult.RESULT_INFO_SKIPPED
                } else {
                    cancelPreparedMix()
                    SessionResult.RESULT_SUCCESS
                }
            }
        }

        /**
         * Handles favorite custom commands coming from external controllers.
         * vivo 原子随身听 and other system music panels look for FAVORITE-family
         * actions to render a system-level favorite button on the walkman card.
         * We register several ids in parallel because there is no public vivo
         * spec; the well-known AOSP id plus the Google Play Music legacy id plus
         * a vivo-private fallback cover every documented consumer today.
         */
        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            command: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (!allowAppActions(session, controller)) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            }
            when (command.customAction) {
                COLOR_OS_READ_LYRICS, COLOR_OS_TRANSLATION_ACTION -> {
                    return Futures.immediateFuture(handleSystemLyricsCommand(command.customAction))
                }
                ACTION_NOTIFICATION_LEFT -> {
                    Log.i(TAG, "Notification left action from ${controller.packageName}")
                    return handleNotificationAction(notificationLeftAction)
                }
                ACTION_NOTIFICATION_RIGHT -> {
                    Log.i(TAG, "Notification right action from ${controller.packageName}")
                    return handleNotificationAction(notificationRightAction)
                }
                ACTION_CUSTOM_FAVORITE,
                ACTION_CUSTOM_LIKE,
                ACTION_CUSTOM_GPM_FAVORITE,
                ACTION_CUSTOM_VIVO_FAVORITE -> {
                    Log.i(TAG, "System FAVORITE custom command from ${controller.packageName}")
                    return dispatchSystemFavorite()
                }
            }
            return super.onCustomCommand(session, controller, command, args)
        }
    }

    private fun prefetchFollowing(active: ExoPlayer) {
        prefetchJob?.cancel()
        if (active.repeatMode == Player.REPEAT_MODE_ONE) return
        val current = active.currentMediaItemIndex
        if (!active.isPlaying || current !in 0 until active.mediaItemCount - 1) return
        val playing = active.currentMediaItem?.mediaId ?: return
        // Playback already writes through the media cache. A second writer on the
        // current URI can lock the same span, especially while the first bytes arrive.
        prefetchJob = serviceScope.launch {
            delay(2_000L)
            val seen = hashSetOf(playing)
            for (offset in 1..PREFETCH_TRACK_COUNT) {
                while (true) {
                    if (player !== active || !active.isPlaying || active.currentMediaItemIndex != current ||
                        active.currentMediaItem?.mediaId != playing || current + offset >= active.mediaItemCount) return@launch
                    if (PlaybackBufferPolicy.canPrefetch(active.isLoading, active.totalBufferedDuration,
                            active.bufferedPosition, active.duration)) break
                    delay(750L)
                }
                val item = active.getMediaItemAt(current + offset)
                if (!seen.add(item.mediaId) || PlaybackTrackIdentity.fromMediaItem(item)?.sourceId?.builtIn ==
                    com.lladlam.melox.core.music.model.MusicSource.Local) continue
                try {
                    // Never finish downloading an entire lossless album at the expense
                    // of the playing track. Yield even after a speculative read starts.
                    coroutineScope {
                        val head = launch(Dispatchers.IO) {
                            runInterruptible { mediaPrefetcher.cache(item, PlaybackBufferPolicy.HEAD_BYTES) }
                        }
                        while (head.isActive) {
                            delay(250L)
                            if (head.isActive && (player !== active || active.isLoading ||
                                    !active.isPlaying || active.currentMediaItemIndex != current)) {
                                head.cancel()
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ensureActive()
                    Log.d(TAG, "Following track cache skipped: " + e.javaClass.simpleName)
                }
            }
        }
    }

    private val modeMonitor = object : Runnable {
        override fun run() {
            val active = player
            if (active != null) {
                applyAudioFocusPolicy(active)
                val uiTransitionActive = MeloXPlayerTransitionState.isActive
                runCatching {
                    active.currentMediaItem?.let(::ensureBackgroundAnalysisScheduled)
                    active.currentMediaItem?.mediaId?.let(::scheduleSmartQueueNext)
                    maybePrepareAutoplay(active)
                    maybeRunAutoMix(active)
                    syncAudioOffloadPolicy(active)
                    if (!uiTransitionActive && screenInteractive) {
                        maybeUpdateSystemLyrics(active)
                        updateAudioReactiveVisuals(active)
                    }
                    val now = SystemClock.elapsedRealtime()
                    // Keep the resume position fresh so a crash (where onDestroy
                    // never runs) still restores the right song and position.
                    if (now - lastQueuePositionPersistRealtimeMs >= QUEUE_POSITION_PERSIST_INTERVAL_MS) {
                        lastQueuePositionPersistRealtimeMs = now
                        persistQueuePositionIfEnabled(active)
                    }
                    if (now - lastMaintenanceRealtimeMs >= PLAYBACK_MAINTENANCE_INTERVAL_MS) {
                        lastMaintenanceRealtimeMs = now
                        if (!uiTransitionActive && screenInteractive) {
                            applyLocalArtworkMetadata(active)
                        }
                        if (manualQueueDirty) {
                            manualQueueDirty = false
                            PlaybackCommands.prioritizeManualQueue(active)
                        }
                        enforceSleepTimer(active)
                        equalizerController.applySettings()
                    }
                }.onFailure { error ->
                    Log.e(TAG, "Playback monitor recovered from failure", error)
                    recoverAutoMixFailure()
                }
            }
            val nextTickMs = when {
                mixStartedAt > 0L -> AUTOMIX_MONITOR_INTERVAL_MS
                hasPreparedMix() && active?.isPlaying == true && mixDueInMs in 0L..1_000L -> 32L
                hasPreparedMix() && active?.isPlaying == true && mixDueInMs <= 5_000L -> AUTOMIX_MONITOR_INTERVAL_MS
                hasPreparedMix() && active?.isPlaying == true -> ACTIVE_MONITOR_INTERVAL_MS
                !screenInteractive -> {
                    if (MeloXPlaybackModePreferences.autoMix(this@MeloXPlaybackService)) {
                        IDLE_MONITOR_INTERVAL_MS
                    } else {
                        scheduleSleepTimerIfNeeded()
                        return
                    }
                }
                active?.isPlaying == true -> ACTIVE_MONITOR_INTERVAL_MS
                active?.currentMediaItem != null -> PAUSED_MONITOR_INTERVAL_MS
                else -> IDLE_MONITOR_INTERVAL_MS
            }
            handler.postDelayed(this, nextTickMs)
        }
    }

    private fun updateAudioReactiveVisuals(active: ExoPlayer) {
        val item = active.currentMediaItem ?: return
        // Visual motion follows the lightweight playback clock. Full-track
        // MediaCodec analysis is reserved for explicitly enabled AutoMix; doing
        // a second HTTP decode for decoration competes with ExoPlayer.
        MeloXAudioReactiveRuntime.publish(item.mediaId, active.currentPosition, active.isPlaying)
    }

    /** Keep timers alive across Activity recreation by owning them in playback. */
    private fun enforceSleepTimer(active: ExoPlayer) {
        val end = MeloXSettingsPreferences.long(this, SLEEP_TIMER_END_KEY, 0L)
        if (end <= 0L || System.currentTimeMillis() < end) return
        active.pause()
        MeloXSettingsPreferences.setLong(this, SLEEP_TIMER_END_KEY, 0L)
    }

    /**
     * Keep the gain envelope independent from the slower queue/autoplay monitor.
     * Upstream MeloX advances its two-deck envelope every 20 ms; driving volume
     * from the 100 ms mode monitor made the crossfade audibly step between gains.
     */
    private val mixEnvelope = object : Runnable {
        override fun run() {
            val active = player
            val incoming = incomingPlayer
            if (mixStartedAt == 0L || active == null || incoming == null) return
            val updated = runCatching { updateAutoMixEnvelope(active, incoming) }
                .onFailure { error ->
                    Log.e(TAG, "AutoMix envelope failed; restoring normal playback", error)
                    recoverAutoMixFailure()
                }
                .isSuccess
            if (updated && mixStartedAt > 0L) {
                handler.postDelayed(this, AUTOMIX_ENVELOPE_INTERVAL_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        restoreFailed = false
        queueRestoreFinished.value = false
        outputMode = readOutputMode()
        MeloXPlaybackModePreferences.initialize(this)
        val httpFactory = OkHttpDataSource.Factory(com.lladlam.melox.core.provider.jellyfin.JellyfinMediaCalls(this))
            .setDefaultRequestProperties(
                mapOf(
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36",
                    "Referer" to "https://music.163.com/",
                ),
            )
        downloadStore = MeloXDownloadStore.get(this)
        providerDownloadStore = MeloXProviderDownloadStore.get(this)
        equalizerController = MeloXEqualizerController(this)
        playbackHistoryReporter = MeloXPlaybackHistoryReporter(this)
        ProviderPlaybackRuntime.initialize(this)
        val crossProviderFallback = CrossProviderPlaybackFallbackResolver(
            enabledProvider = {
                CrossProviderPlaybackPreferences.enabled(this@MeloXPlaybackService) &&
                    MeloXRemoteConfigPolicy.capabilityEnabled(
                        this@MeloXPlaybackService,
                        "cross_provider_fallback",
                    )
            },
            registryProvider = ProviderPlaybackRuntime::registryOrNull,
            cacheIdentityProvider = {
                CrossProviderPlaybackFallbackResolver.EligibleSources
                    .sortedBy(MusicSource::storageValue)
                    .joinToString("|") { source ->
                        "${source.storageValue}:${ProviderPlaybackRuntime.authKey(source)}"
                    }
            },
            eventLogger = { message -> Log.i(TAG, "Cross-provider fallback: $message") },
            onAttempt = ::notifyFallbackAttempt,
            fallbackConfigProvider = {
                MeloXRemoteConfigPolicy.activeConfig(this@MeloXPlaybackService).fallback
            },
        )
        val cookieProvider = { com.lladlam.melox.core.music.provider.PlaybackAccountStore.neteaseCookie(this@MeloXPlaybackService) }
        val thirdPartyResolver = ThirdPartyPlaybackResolver(
            context = this,
            enabledProvider = { ThirdPartyMusicSourceConsentStore.enabled(this@MeloXPlaybackService) },
            membershipOnlyProvider = {
                ThirdPartyMusicSourceConsentStore.membershipFallbackOnly(this@MeloXPlaybackService)
            },
            pluginResolvers = {
                ProviderPlaybackRuntime.registryOrNull()
                    ?.enabledDynamicProviders()
                    ?.filterIsInstance<com.lladlam.melox.core.plugin.PluginMusicProvider>()
                    ?.filter { it.supports(com.lladlam.melox.core.music.provider.MusicCapability.Resolver) }
                    .orEmpty()
            },
        )
        playbackResolver = NeteasePlaybackResolver(
            exclusiveSource = { com.lladlam.melox.core.provider.lxuser.LxUserSourceStore.exclusiveId(this@MeloXPlaybackService) },
            cookieProvider = cookieProvider,
            client = NeteaseSearchClient(cookieProvider = cookieProvider),
            localSourceProvider = downloadStore::localPlaybackUri,
            providerLocalSourceProvider = providerDownloadStore::localPlaybackUri,
            crossProviderFallback = crossProviderFallback,
            thirdPartyResolver = thirdPartyResolver,
            providerPlaybackEnabled = { source ->
                MeloXRemoteConfigPolicy.providerPlaybackEnabled(this@MeloXPlaybackService, source)
            },
            thirdPartySourcesEnabled = { ThirdPartyMusicSourceConsentStore.enabled(this@MeloXPlaybackService) },
        )
        autoMixAnalyzer = MeloXAutoMixAudioAnalyzer(this)
        val defaultUpstream = DefaultDataSource.Factory(this, httpFactory)
        val upstream = androidx.media3.datasource.DataSource.Factory { PluginMediaDataSource(defaultUpstream) }
        val resolving = ResolvingDataSource.Factory(
            upstream,
            playbackResolver,
        )
        val lanAware = MeloXLanRelayDataSource.Factory(resolving)
        val cached = CacheDataSource.Factory()
            .setCache(MeloXMediaCache.get(this))
            .setUpstreamDataSourceFactory(lanAware)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val playbackCache = MeloXMediaCache.get(this)
        cached.setCache(playbackCache)
        mediaPrefetcher = MeloXMediaPrefetcher(
            analysisDirectory = java.io.File(cacheDir, "automix_analysis"),
            dataSourceFactory = cached,
            cache = playbackCache,
        )
        // AutoSync aligns lyrics against the same cached bytes the analysis
        // pipeline already materialises. The resolver stays lazy: it only runs
        // when the lyric loader actually decides to generate a timeline.
        com.lladlam.melox.core.autosync.AutoSyncPlaybackBridge.isCurrentTrack = { expected ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                val id = PlaybackTrackIdentity.fromMediaItem(player?.currentMediaItem)
                id != null && "${id.sourceId.value}:${id.value}" == expected
            }
        }
        com.lladlam.melox.core.autosync.AutoSyncPlaybackBridge.audioResolver = { expected ->
            // AutoSync runs on an IO coroutine, but ExoPlayer only allows
            // `currentMediaItem` on its application thread. Reading it off-thread
            // throws, and the throw was swallowed upstream — which looked exactly
            // like "AutoSync never ran". Hop to main for the read only; the
            // (potentially long) materialise stays on the caller's dispatcher.
            val item = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                player?.currentMediaItem
            }
            val id = PlaybackTrackIdentity.fromMediaItem(item)
            if (item == null || id == null || "${id.sourceId.value}:${id.value}" != expected) {
                null
            } else {
                // Never decode the user's playback stream: a hi-res item is tens
                // of MB and takes minutes to decode, while alignment only needs
                // 16 kHz mono. Downgrade to the standard analysis source exactly
                // like the auto-mix pipeline does before materialising anything.
                val analysisItem = item.copyWithStandardAnalysisUri()
                mediaPrefetcher.materialize(analysisItem) {
                    MeloXSettingsRuntime.autoSyncWordLyricsEnabled &&
                        com.lladlam.melox.core.autosync.AutoSyncPlaybackBridge.isCurrentTrack?.invoke(expected) == true
                }
            }
        }
        val pluginAwareCache = androidx.media3.datasource.DataSource.Factory {
            PluginCacheRoutingDataSource(cached, resolving)
        }
        mediaSourceFactory = DefaultMediaSourceFactory(this).setDataSourceFactory(pluginAwareCache)

        val active = buildPlayer(managesAudioFocus = shouldManageAudioFocus(), observesSession = true)
        val offloadPreferences = androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
            .build()
        active.trackSelectionParameters = active.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(offloadPreferences)
            .build()
        player = active
        audioOffloadAllowed = false
        pcmOutputAttached = MeloXCastAudioTap.needsPcmPipeline()
        val sessionActivityIntent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_NOW_PLAYING
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            1001,
            sessionActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        mediaSession = MediaSession.Builder(this, sessionPlayer(active))
            .setSessionActivity(sessionActivity)
            .setCallback(sessionCallback)
            .build()
        PlaybackCommands.qualitySession = java.lang.ref.WeakReference(requireNotNull(mediaSession))
        publishSystemFavoriteCustomActions()
        refreshNotificationButtons()
        if (isXiaomiDevice) androidx.core.content.ContextCompat.registerReceiver(
            this, islandControlsReceiver, IntentFilter(HyperOsFocusBridge.ACTION_ISLAND_FAVORITE).apply {
                addAction(HyperOsFocusBridge.ACTION_ISLAND_TRANSPORT)
            },
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        observeFavorite()
        MeloXSettingsPreferences.registerChangeListener(this, notificationPreferenceListener)
        MeloXPlaybackModePreferences.preferences(this).registerOnSharedPreferenceChangeListener(mixPreferenceListener)
        runCatching { superLyricPublisher = SuperLyricPublisher(active, serviceScope) }
            .onFailure { Log.w(TAG, "SuperLyricApi publisher unavailable", it) }
        MeloXLanRuntime.attach(this, this)
        screenInteractive = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenStateReceiver, screenFilter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(screenStateReceiver, screenFilter)
            }
            screenStateReceiverRegistered = true
        }.onFailure { Log.w(TAG, "Unable to register screen state receiver", it) }
        MeloXCastAudioTap.setStateChangeListener {
            handler.post {
                val needsPcm = MeloXCastAudioTap.needsPcmPipeline()
                val attach = needsPcm && !pcmOutputAttached
                pcmOutputAttached = needsPcm
                player?.let(::syncAudioOffloadPolicy)
                // A processor which returned NOT_SET during configure will not be
                // called for this stream until the sink is configured again.
                if (attach) reopenOutput(forPcm = true)
                if (isLanSessionActive()) {
                    handler.removeCallbacks(lanStateRunnable)
                    handler.post(lanStateRunnable)
                }
            }
        }
        lanPlayback = buildLanPlayback(active)
        handler.post(lanStateRunnable)
        serviceScope.launch {
            LocalLibraryRevision.edits.collect { record ->
                val currentDeck = player ?: return@collect
                var changed = false
                for (index in 0 until currentDeck.mediaItemCount) {
                    val item = currentDeck.getMediaItemAt(index)
                    if (item.localFileKey() != record.fileKey) continue
                    val updated = item.withLocalTags(record)
                    if (index == currentDeck.currentMediaItemIndex) {
                        lyricOverlayIndex = C.INDEX_UNSET
                        resetSystemLyrics(updated)
                    }
                    // Keep the same URI, renderer, queue index, position and playWhenReady.
                    currentDeck.replaceMediaItem(index, updated)
                    changed = true
                }
                if (changed) persistQueueIfEnabled()
            }
        }
        serviceScope.launch {
            if (MeloXSettingsPreferences.boolean(this@MeloXPlaybackService, "playback_save_queue", true)) {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val data = MeloXPlaybackQueueStore.read(this@MeloXPlaybackService) ?: return@runCatching null
                        val local by lazy { LocalMusicRepository(this@MeloXPlaybackService).trackLookup() }
                        data.copy(items = data.items.mapIndexed { index, item ->
                            if (index % 64 == 0) ensureActive()
                            item.localFileKey()?.let { local[it] }?.takeIf { it.editRevision > 0L }
                                ?.let { item.withLocalTags(it) } ?: item
                        })
                    }
                }
                val saved = result.onFailure {
                    restoreFailed = true
                    Log.w(TAG, "Cannot read the saved queue", it)
                }.getOrNull()
                if (saved != null && !queueTouchedDuringRestore && player === active &&
                    active.mediaItemCount == 0 && !active.playWhenReady
                ) {
                    runCatching { restorePersistedQueue(active, saved) }.onFailure {
                        restoreFailed = true
                        Log.w(TAG, "Cannot restore the saved queue", it)
                    }
                }
            }
            queueRestoreFinished.value = true
        }
        createLyricsNotificationChannel()
        handler.post(modeMonitor)
        handler.postDelayed({
            player?.currentMediaItem?.let(::ensureBackgroundAnalysisScheduled)
        }, 1_000L)
    }

    /** True while the player is actually producing audio; used by PiP actions. */
    internal fun isPlaybackActive(): Boolean = player?.isPlaying == true

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PREVIOUS, ACTION_NEXT, ACTION_TOGGLE_PLAYBACK -> {
                if (!PlaybackUiCommand.fromUi(intent)) return START_NOT_STICKY
                if (intent.action == ACTION_TOGGLE_PLAYBACK) {
                    val current = player ?: return START_NOT_STICKY
                    val request = PlaybackUiCommand.desiredPlayback(intent)
                    if (!com.lladlam.melox.dlna.DlnaSession.active &&
                        !shouldApplyIslandPlayback(request, current.playWhenReady, current.playbackState)
                    ) return START_NOT_STICKY
                }
                handleTransportAction(intent.action)
            }
            ACTION_ANALYZE_PLAYLIST -> {
                if (!PlaybackUiCommand.fromUi(intent)) return START_NOT_STICKY
                val source = intent.getStringExtra(EXTRA_ANALYSIS_SOURCE)?.let(com.lladlam.melox.core.music.model.SourceId::parse)?.builtIn
                val playlistId = intent.getStringExtra(EXTRA_ANALYSIS_PLAYLIST_ID)
                if (source != null && !playlistId.isNullOrBlank()) startPlaylistAnalysis(source, playlistId)
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    // Focus / PiP PendingIntents bypass MediaSession.Callback. Keep them on
    // the same deck and transport policy as system controls during crossfades.
    private fun handleTransportAction(action: String?) {
        val active = player ?: return
        if (action != ACTION_TOGGLE_PLAYBACK) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastSkipRealtimeMs < 300L) return
            lastSkipRealtimeMs = now
        }
        if (com.lladlam.melox.dlna.DlnaSession.active) {
            when (action) {
                ACTION_PREVIOUS -> com.lladlam.melox.dlna.DlnaSession.previous()
                ACTION_NEXT -> com.lladlam.melox.dlna.DlnaSession.next()
                ACTION_TOGGLE_PLAYBACK -> com.lladlam.melox.dlna.DlnaSession.toggle()
            }
            return
        }
        when (action) {
            ACTION_PREVIOUS -> {
                if (hasPreparedMix()) cancelPreparedMix()
                if (MeloXSettingsRuntime.previousRestartsAfterFiveSeconds && active.currentPosition >= 5_000L)
                    active.seekTo(0L)
                else if (active.hasPreviousMediaItem()) active.seekToPreviousMediaItem() else active.seekTo(0L)
            }
            ACTION_NEXT -> {
                if (hasPreparedMix()) {
                    if (mixStartedAt > 0L && promoteIncomingSessionDuringMix()) return
                    cancelPreparedMix()
                }
                PlaybackCommands.prioritizeManualQueue(active)
                val target = mediaSession?.player ?: active
                if (target.hasNextMediaItem()) target.seekToNextMediaItem()
                else MeloXPlaybackNotice.show(this, "当前队列没有下一曲")
            }
            ACTION_TOGGLE_PLAYBACK -> {
                if (active.playWhenReady && active.playbackState != Player.STATE_ENDED && active.playbackState != Player.STATE_IDLE) {
                    if (hasPreparedMix()) pauseAllAndCancelMix() else active.pause()
                } else {
                    if (active.playbackState == Player.STATE_ENDED) active.seekToDefaultPosition()
                    if (active.playbackState == Player.STATE_IDLE) active.prepare()
                    active.play()
                }
            }
        }
    }

    private fun startPlaylistAnalysis(source: MusicSource, playlistId: String) {
        if (playlistAnalysisJob?.isActive == true) {
            MeloXPlaybackNotice.show(this, "正在分析另一份歌单，请稍后再试")
            return
        }
        val batch = PlaylistAnalysisBatch()
        if (player?.isPlaying != true) {
            try {
                val notification = buildPlaylistAnalysisNotification(batch.progress.value)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(ANALYSIS_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(ANALYSIS_NOTIFICATION_ID, notification)
                }
                analysisForegroundStarted = true
            } catch (error: RuntimeException) {
                Log.w(TAG, "Playlist analysis cannot run in the foreground", error)
                MeloXPlaybackNotice.show(this, "系统未允许后台分析，请回到应用后重试")
                return
            }
        }
        playlistAnalysisJob = serviceScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val items = if (source == MusicSource.Netease) {
                        val cookie = { NeteaseSessionStore.readCookie(this@MeloXPlaybackService) }
                        NeteaseLibraryClient(cookieProvider = cookie)
                            .playlistDetailBlocking(playlistId.toLong()).songs
                            .map { song -> PlaybackCommands.mediaItemFor(song, MusicQuality.Standard) }
                    } else {
                        val provider = MeloXMusicProviders.create(this@MeloXPlaybackService).require(source)
                        val summary = MusicPlaylistSummary(MusicResourceId(source, playlistId), "")
                        val capability = provider as? PlaylistCapability
                            ?: error("${source.displayName} 当前没有歌单详情能力")
                        capability.playlistDetail(summary, page = 1, pageSize = 500).tracks.map { track ->
                            ProviderPlaybackCommands.mediaItemFor(
                                track = track,
                                neteaseQuality = MusicQuality.Standard,
                                qualityTier = AudioQualityTier.Standard,
                            )
                        }
                    }
                    val pendingItems = items.filterNot { item ->
                        autoMixAnalyzer.hasPersistentFullAnalysis(item.analysisSongId())
                    }
                    ensureActive()
                    batch.start(items.size, items.size - pendingItems.size, SystemClock.elapsedRealtime())
                    if (pendingItems.isNotEmpty()) postPlaylistAnalysisNotification(batch.progress.value)
                    processAnalysisBatch(pendingItems) { item ->
                        val failed = try {
                            val standardItem = item.copyWithStandardAnalysisUri()
                            mediaPrefetcher.materialize(standardItem).use { audio ->
                                MeloXAudioAnalysisLoad.begin()
                                try {
                                    val uri = android.net.Uri.fromFile(audio.file)
                                    autoMixAnalyzer.analyze(item.analysisSongId(), uri, 0L, Long.MAX_VALUE)
                                } finally {
                                    MeloXAudioAnalysisLoad.end()
                                }
                            }
                            false
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Log.w(TAG, "Unable to analyze one playlist item", error)
                            true
                        }
                        currentCoroutineContext().ensureActive()
                        if (batch.advance(failed, SystemClock.elapsedRealtime())) {
                            postPlaylistAnalysisNotification(batch.progress.value)
                        }
                    }
                }
                postPlaylistAnalysisNotification(batch.progress.value, completed = true)
            } catch (cancelled: CancellationException) {
                batch.stop()
                runCatching { getSystemService(NotificationManager::class.java).cancel(ANALYSIS_NOTIFICATION_ID) }
                throw cancelled
            } catch (error: Exception) {
                batch.stop()
                Log.e(TAG, "Playlist audio analysis failed", error)
                postPlaylistAnalysisNotification(batch.progress.value, failed = true)
            } finally {
                if (analysisForegroundStarted && player?.isPlaying != true) {
                    stopForeground(Service.STOP_FOREGROUND_DETACH)
                }
                // Playback may have taken ownership of the foreground notification mid-batch.
                analysisForegroundStarted = false
                playlistAnalysisJob = null
            }
        }
    }

    private fun postPlaylistAnalysisNotification(
        progress: MeloXAudioAnalysisProgress,
        completed: Boolean = false,
        failed: Boolean = false,
    ) {
        try {
            getSystemService(NotificationManager::class.java).notify(
                ANALYSIS_NOTIFICATION_ID,
                buildPlaylistAnalysisNotification(progress, completed, failed),
            )
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to update playlist analysis progress", error)
        }
    }

    private fun buildPlaylistAnalysisNotification(
        progress: MeloXAudioAnalysisProgress,
        completed: Boolean = false,
        failed: Boolean = false,
    ): android.app.Notification {
        val title = when {
            failed || (completed && progress.total > 0 && progress.failed == progress.total) -> "歌曲分析失败"
            completed && progress.failed > 0 -> "部分歌曲未能分析"
            completed -> "歌曲分析完成"
            else -> "正在提前分析歌曲"
        }
        val detail = when {
            progress.total == 0 && failed -> "没有取得歌单内容，请稍后重试"
            progress.total == 0 && completed -> "没有需要分析的歌曲"
            progress.total == 0 -> "正在读取歌单…"
            completed || failed -> {
                val successful = progress.completed - progress.failed
                "成功 ${successful}/${progress.total} 首${if (progress.failed > 0) "，失败 ${progress.failed} 首" else ""}"
            }
            else -> "已处理 ${progress.completed}/${progress.total} 首"
        }
        val intent = PendingIntent.getActivity(
            this,
            ANALYSIS_NOTIFICATION_ID,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, ANALYSIS_NOTIFICATION_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_sync)
                .setContentTitle(title)
                .setContentText(detail)
                .setContentIntent(intent)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setOngoing(!completed && !failed)
                .setAutoCancel(completed || failed)
                .setProgress(
                    progress.total.coerceAtLeast(1),
                    progress.completed.coerceIn(0, progress.total.coerceAtLeast(1)),
                    !completed && !failed && progress.total == 0,
                )
                .build()
    }

    private fun scheduleBackgroundAnalysis(item: MediaItem) {
        if (!MeloXPlaybackModeRuntime.autoMixEnabled || !supportsAutoMix()) return
        val prefs = currentAutoMixSettings()
        if (prefs.mode != MeloXAutoMixMode.Smart || !prefs.analyzeStreaming ||
            !MeloXAudioAnalysisPreferences.persistentEnabled(this)) return
        backgroundAnalysisScheduledId = item.mediaId
        Log.i(TAG, "Background audio analysis scheduled: ${item.mediaId}")
        backgroundAnalysisJob?.cancel()
        backgroundAnalysisJob = serviceScope.launch(Dispatchers.IO) {
            delay(10_000L)
            val currentMediaId = withContext(Dispatchers.Main.immediate) {
                // The pair analysis already covers the head and tail.
                player?.takeIf { it.isPlaying && mixAnalysisSourceId == null }?.currentMediaItem?.mediaId
            }
            if (currentMediaId != item.mediaId) return@launch
            val analysisSongId = item.analysisSongId()
            if (autoMixAnalyzer.hasPersistentFullAnalysis(analysisSongId) ||
                autoMixAnalyzer.hasPersistentAnalysis(analysisSongId)
            ) {
                Log.i(TAG, "Background audio analysis cached: ${item.mediaId}")
                return@launch
            }
            val independent = MeloXAudioAnalysisPreferences.independentLineEnabled(this@MeloXPlaybackService)
            val analysisItem = if (independent) item.copyWithStandardAnalysisUri() else item
            runCatching {
                mediaPrefetcher.materialize(analysisItem).use { audio ->
                    try {
                        val uri = android.net.Uri.fromFile(audio.file)
                        autoMixAnalyzer.analyze(item.analysisSongId(), uri, 0L, ANALYSIS_WINDOW_MS)
                        autoMixAnalyzer.analyze(item.analysisSongId(), uri, -ANALYSIS_WINDOW_MS, ANALYSIS_WINDOW_MS)
                    } finally {
                        if (independent) mediaPrefetcher.remove(analysisItem)
                    }
                }
            }.onSuccess { Log.i(TAG, "Background audio analysis ready: ${item.mediaId}") }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    Log.w(TAG, "Background audio analysis failed: ${item.mediaId}", it)
                }
        }
    }

    private fun scheduleSmartQueueNext(sourceId: String) {
        if (!MeloXPlaybackModePreferences.smartQueue(this)) return
        if (!MeloXPlaybackModePreferences.autoMix(this)) return
        val active = player ?: return
        if (active.repeatMode == Player.REPEAT_MODE_ONE || !supportsAutoMix() ||
            currentAutoMixSettings().mode != MeloXAutoMixMode.Smart) return
        // ExoPlayer may only be queried from its application thread. Capture
        // immutable MediaItem snapshots here on main before starting IO work.
        val currentItem = active.currentMediaItem ?: return
        if (currentItem.mediaId != sourceId) return
        val snapshot = MeloXSmartQueueBuilder.snapshot()
        if (snapshot.items.isEmpty()) return
        if (smartQueueGeneration != snapshot.generation) {
            smartQueueJob?.cancel()
            smartQueueGeneration = snapshot.generation
            // 分析范围（池）：只纳入「当前这首 + 后面最靠前的 N 首」，历史条目永远不会轮到
            // 播放、不纳入。真正的下载/分析按滚动窗口进行（见 ensureSmartQueueAnalysis）——
            // 不在开播时一次性全量拉取：换一个歌单就是几十次整曲请求，既慢又容易触发上游
            // 风控/限流。没分析的条目留在时间线里按原顺序播（bestAnalyzedMatch 只认 analyses）。
            val limit = currentAutoMixSettings().smartQueueAnalysisLimit
            val targets = if (limit < 0) snapshot.futureItems else snapshot.futureItems.take(limit)
            val analysisTargets = targets.mapTo(mutableSetOf()) { it.mediaId }
            analysisTargets += currentItem.mediaId
            MeloXSmartQueueBuilder.setAnalysisTargets(snapshot.generation, analysisTargets)
            Log.i(
                TAG,
                "Smart Queue analysis pool: ${analysisTargets.size} track(s) " +
                    "of ${snapshot.items.size} remaining candidates (limit=$limit)",
            )
        }
        ensureSmartQueueAnalysis(active, snapshot.generation, sourceId)
        smartQueueSourceId = sourceId
        commitSmartQueueChain(snapshot.generation, sourceId)
    }

    /**
     * 滚动预分析：保证播放位置往后 [SMART_QUEUE_ANALYSIS_WINDOW] 首以内、尚未分析过的候选
     * 得到分析，随播放推进逐首补齐。已分析过的曲目命中持久缓存、不会重复下载，因此
     * 换歌单/开播只花窗口内几次请求，而不是按「分析上限」一次性全量请求。
     */
    private fun ensureSmartQueueAnalysis(active: ExoPlayer, generation: Long, sourceId: String) {
        // A running job only blocks the same queue generation. After a
        // generation change the old job has just been cancelled; waiting for
        // its cancellation to settle here would leave the new queue without
        // analysis until the next track transition.
        if (smartQueueJob?.isActive == true && smartQueueJobGeneration == generation) return
        val current = active.currentMediaItemIndex
        if (current !in 0 until active.mediaItemCount) return
        val end = minOf(current + SMART_QUEUE_ANALYSIS_WINDOW, active.mediaItemCount - 1)
        val window = (current..end)
            .map(active::getMediaItemAt)
            .distinctBy(MediaItem::mediaId)
            .filter { MeloXSmartQueueBuilder.needsAnalysis(generation, it.mediaId) }
        if (window.isEmpty()) return
        smartQueueJobGeneration = generation
        smartQueueJob = serviceScope.launch(Dispatchers.IO) {
            val limiter = Semaphore(SMART_QUEUE_ANALYSIS_CONCURRENCY)
            coroutineScope {
                window.forEach { item ->
                    launch {
                        limiter.withPermit {
                            runCatching { analyzeSmartQueueItem(item) }
                                .onSuccess { analysis ->
                                    MeloXSmartQueueBuilder.recordAnalysis(generation, item.mediaId, analysis)
                                    Log.i(
                                        TAG,
                                        "Smart Queue analysis ready: ${item.mediaId}, " +
                                            "bpm=${"%.1f".format(analysis.bpm)}, " +
                                            "confidence=${"%.3f".format(analysis.confidence)}",
                                    )
                                    withContext(Dispatchers.Main.immediate) {
                                        commitSmartQueueChain(generation, sourceId)
                                    }
                                }
                                .onFailure {
                                    if (it is kotlinx.coroutines.CancellationException) throw it
                                    MeloXSmartQueueBuilder.recordFailure(generation, item.mediaId)
                                    Log.w(TAG, "Smart Queue analysis failed: ${item.mediaId}", it)
                                }
                        }
                    }
                }
            }
            withContext(Dispatchers.Main.immediate) {
                commitSmartQueueChain(generation, sourceId)
            }
        }
    }

    private fun commitSmartQueueChain(expectedGeneration: Long, initialSourceId: String) {
        val active = player ?: return
        if (!MeloXPlaybackModePreferences.smartQueue(this) || !MeloXPlaybackModePreferences.autoMix(this)) return
        if (active.repeatMode == Player.REPEAT_MODE_ONE) return
        if (MeloXSmartQueueBuilder.snapshot().generation != expectedGeneration) return
        if (active.mediaItemCount == 0 || mixStartedAt > 0L) return

        // 整首歌单**已经**在时间线里（playQueue 全量 setMediaItems），这里只做重排：
        // 每次都把匹配搬进「上一首之后」，而不是往末尾堆——堆末尾的话播放仍按原顺序
        // 走，智能队列等于没生效。不再 addMediaItem：那会把候选扣在池外，队列面板
        // （按 mediaItemCount 建）看着就是空的。
        // 断点续排：`tailMediaId()` 是消费顺序的最后一首，从它的当前位置继续延伸；
        // 若用户手动跳到链之后，就丢弃旧链尾，从当前播放项重新起链。
        val current = active.currentMediaItemIndex.coerceIn(0, active.mediaItemCount - 1)
        val tailId = MeloXSmartQueueBuilder.tailMediaId()
        val tailPosition = tailId?.let { id ->
            (0 until active.mediaItemCount).indexOfFirst { active.getMediaItemAt(it).mediaId == id }
        }?.takeIf { it >= 0 } ?: current
        val chainStart = tailPosition.coerceAtLeast(current)
        var sourceId = active.getMediaItemAt(chainStart).mediaId
        var insertAt = chainStart + 1

        while (insertAt <= active.mediaItemCount - 1) {
            val match = MeloXSmartQueueBuilder.bestAnalyzedMatch(expectedGeneration, sourceId) ?: break
            val consumed = MeloXSmartQueueBuilder.consume(expectedGeneration, match.item.mediaId) ?: break
            // 当前播放项在 begin() 时就已计入 consumedIds，候选里不会出现 ⇒ from != current。
            val from = (0 until active.mediaItemCount).indexOfFirst {
                active.getMediaItemAt(it).mediaId == consumed.mediaId
            }
            if (from < 0 || from == insertAt) break
            active.moveMediaItem(from, insertAt)
            Log.i(
                TAG,
                "Smart Queue reordered ${match.reason} match: ${consumed.mediaId}, " +
                    "source=$sourceId bpm=${"%.1f".format(match.analysis.bpm)}, " +
                    "tempoDistance=${"%.1f".format(match.tempoDistance)}, " +
                    "confidence=${"%.3f".format(match.analysis.confidence)}",
            )
            sourceId = consumed.mediaId
            insertAt++
        }
    }

    private suspend fun analyzeSmartQueueItem(item: MediaItem): MeloXAutoMixTrackAnalysis {
        MeloXAudioAnalysisLoad.begin()
        return try {
            transitionAnalysis(item, MeloXAutoMixSettings.read(this@MeloXPlaybackService).analyzeStreaming)
        } finally {
            MeloXAudioAnalysisLoad.end()
        }
    }

    /**
     * 整曲分析（0..MAX 窗口）：已持久化的结果直接复用——不下载、不解码；缺失时才按
     * 标准音质落盘分析一次。已分析过的曲目重复播放/换歌单不会再产生下载请求。
     */
    private suspend fun analyzeFullTrack(item: MediaItem, songId: Long): MeloXAutoMixTrackAnalysis {
        autoMixAnalyzer.persistentFullAnalysis(songId)?.let { return it }
        return mediaPrefetcher.materialize(item).use { audio ->
            autoMixAnalyzer.analyze(
                songId = songId,
                uri = android.net.Uri.fromFile(audio.file),
                windowStartMs = 0L,
                windowDurationMs = Long.MAX_VALUE,
            )
        }
    }

    private fun ensureBackgroundAnalysisScheduled(item: MediaItem) {
        if (backgroundAnalysisScheduledId == item.mediaId) return
        scheduleBackgroundAnalysis(item)
    }

    private fun MediaItem.copyWithStandardAnalysisUri(): MediaItem {
        val uri = localConfiguration?.uri ?: return this
        if (uri.scheme != "melox") return this
        val standard = uri.buildUpon().clearQuery().apply {
            uri.queryParameterNames.forEach { name ->
                if (name != "quality" && name != "qualityTier") {
                    uri.getQueryParameters(name).forEach { value -> appendQueryParameter(name, value) }
                }
            }
            appendQueryParameter("quality", "standard")
            appendQueryParameter("qualityTier", "Standard")
        }.build()
        return buildUpon().setUri(standard).build()
    }

    private fun MediaItem.analysisSongId(): Long = mediaId.toLongOrNull() ?: mediaId.hashCode().toLong()

    private fun buildPlayer(
        managesAudioFocus: Boolean,
        observesSession: Boolean,
    ): ExoPlayer {
        // Audio focus describes coexistence with other apps. It must not disable
        // the media session or leak its callbacks to the idle crossfade deck.
        var owner: ExoPlayer? = null
        fun primary(): Boolean = owner != null && player === owner
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioOutputProvider(
                    MeloXAudioOutputProvider(
                        context,
                        requested = ::effectiveOutput,
                        onFailure = ::handleNativeFailure,
                        report = { label ->
                            if (primary()) OutputStatus.message.value = when {
                                nativeFailed -> "$label（原生输出异常，已恢复系统输出）"
                                directSpeedBypass -> "$label（变速播放）"
                                else -> label
                            }
                        },
                    ),
                )
                .setAudioProcessors(arrayOf(MeloXCastAudioProcessor(::primary)))
                // Media3's float sink bypasses the custom PCM processor chain.
                .setEnableFloatOutput(false)
                .setEnableAudioOutputPlaybackParameters(false)
                .build()

            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>,
            ) {
                // High-rate FLAC inside MP4 can exceed the platform's 32 KiB input buffer.
                // Prefer the bundled decoder only for these streams. Keep direct FLAC files
                // and other codecs on the existing platform path.
                val softwareFlac = runCatching {
                    androidx.media3.decoder.ffmpeg.FfmpegLibrary.supportsFormat("audio/flac")
                }.getOrDefault(false)
                out.add(object : androidx.media3.exoplayer.audio.MediaCodecAudioRenderer(
                    context, getCodecAdapterFactory(), QtiFlacDecoderWorkaround.mediaCodecSelector,
                    enableDecoderFallback, eventHandler, eventListener, audioSink,
                ) {
                    override fun supportsFormat(
                        selector: MediaCodecSelector, format: androidx.media3.common.Format,
                    ): Int {
                        if (softwareFlac && format.sampleMimeType == "audio/flac" && format.drmInitData == null &&
                            (format.containerMimeType == "audio/mp4" || format.containerMimeType == "video/mp4" ||
                                format.containerMimeType == null && format.sampleRate > 48000)) {
                            return androidx.media3.exoplayer.RendererCapabilities.create(
                                androidx.media3.common.C.FORMAT_UNSUPPORTED_SUBTYPE)
                        }
                        return super.supportsFormat(selector, format)
                    }
                })
                if (softwareFlac || Build.VERSION.SDK_INT <= Build.VERSION_CODES.O_MR1) {
                    out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
                }
            }
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMsForLocalPlayback(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000,
            )
            .setBufferDurationsMsForStreaming(
                PlaybackBufferPolicy.STREAM_MIN_MS, PlaybackBufferPolicy.STREAM_MAX_MS, 1_500, 4_000,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        return ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                owner = this
                setAudioAttributes(audioAttributes, managesAudioFocus)
                addAnalyticsListener(object : AnalyticsListener {
                    private var lastReport = -10_000L
                    override fun onAudioUnderrun(
                        eventTime: AnalyticsListener.EventTime, bufferSize: Int,
                        bufferSizeMs: Long, elapsedSinceLastFeedMs: Long,
                    ) {
                        if (eventTime.realtimeMs - lastReport < 10_000L) return
                        lastReport = eventTime.realtimeMs
                        Log.w(TAG, "Audio underrun: output=$outputMode, feedGap=${elapsedSinceLastFeedMs}ms, buffered=${eventTime.totalBufferedDurationMs}ms, screen=$screenInteractive")
                    }
                })
                setHandleAudioBecomingNoisy(observesSession)
                // Issue #130: 恢复上次的播放顺序
                repeatMode = MeloXPlaybackModePreferences.repeatMode(this@MeloXPlaybackService)
                if (observesSession) addListener(playerListener)
                addAudioOffloadListener(object : ExoPlayer.AudioOffloadListener {
                    override fun onSleepingForOffloadChanged(isSleepingForOffload: Boolean) {
                        if (!primary()) return
                        sleepingForOffload = isSleepingForOffload
                        if (isSleepingForOffload) {
                            cancelStallWatchdog()
                        } else if (screenInteractive && player?.playWhenReady == true) {
                            lastObservedPlayingPosMs = C.TIME_UNSET
                            lastObservedPlayingAdvanceAtMs = SystemClock.elapsedRealtime()
                            scheduleStallWatchdog()
                        }
                    }
                })
            }
    }

    /** 仅在未启用局域网投屏、未启用 USB 独占、未进行 AutoMix 淡入淡出且当前曲目未触发 Offload 兜底时允许硬件音频直通。 */
    private fun shouldAllowAudioOffload(): Boolean {
        // Keep the PCM clock on HyperOS and while crossfading. Some offloaded
        // routes stall their presentation timestamp even while audio continues.
        if (outputMode != OutputMode.Track || isXiaomiDevice || MeloXPlaybackModePreferences.autoMix(this)) return false
        val currentId = player?.currentMediaItem?.mediaId
        val bypassed = currentId != null && currentId == offloadBypassedMediaId
        return !bypassed && !MeloXCastAudioTap.needsPcmPipeline() && mixStartedAt == 0L
    }

    private fun updateWakeMode(active: ExoPlayer, item: MediaItem?) {
        val online = PlaybackBufferPolicy.needsNetwork(item?.localConfiguration?.uri?.scheme,
            PlaybackTrackIdentity.fromMediaItem(item)?.sourceId?.builtIn == MusicSource.Local)
        active.setWakeMode(if (online) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
    }

    private fun scheduleStallWatchdog() {
        if (stallWatchdogScheduled) return
        stallWatchdogScheduled = true
        handler.postDelayed(stallWatchdog, STALL_WATCHDOG_INTERVAL_MS)
    }

    private fun cancelStallWatchdog() {
        if (!stallWatchdogScheduled) return
        stallWatchdogScheduled = false
        handler.removeCallbacks(stallWatchdog)
    }

    private fun isAudioTrackOrOffloadError(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> true
        else -> false
    }

    /**
     * 播放中途断流/过期/卡死时的自动断点续播恢复：
     * - 第 1 次：作废该曲目的 URL 缓存、清理可能截断的媒体缓存分片并从断点无缝续播；
     * - 第 2 次（或显式指定）：同时临时关闭该曲目 AudioOffload 走软解兜底。
     */
    private fun retryStalledPlayback(active: ExoPlayer, buffering: Boolean) {
        val retry = attemptPlaybackRecovery(
            active, if (buffering) "buffering_timeout" else "position_frozen",
            forceDisableOffload = !buffering,
        )
        if (retry) {
            scheduleStallWatchdog()
        } else if (active.playWhenReady) {
            // Keep the queue and position, but give the user a working retry button.
            active.pause()
            active.stop()
            MeloXPlaybackNotice.show(this, MeloXPlaybackNotice.PLAYBACK_FAILED)
        }
    }

    private fun attemptPlaybackRecovery(
        active: ExoPlayer,
        reason: String,
        forceDisableOffload: Boolean,
        failure: PlaybackException? = null,
    ): Boolean {
        val item = active.currentMediaItem ?: return false
        val mediaId = item.mediaId
        if (mediaId != stalledRecoveryMediaId) {
            stalledRecoveryMediaId = mediaId
            stalledRecoveryCount = 0
        }
        if (stalledRecoveryCount >= MAX_STALL_RECOVERIES_PER_TRACK) {
            Log.w(TAG, "Recovery exhausted for mediaId=$mediaId (reason=$reason)")
            return false
        }
        if (!active.playWhenReady) return false
        val request = recoveryGuard.start()
        recoveryProgressMs = 0L
        stalledRecoveryCount++
        val attempt = stalledRecoveryCount
        val resumeIndex = active.currentMediaItemIndex
        val resumePosMs = active.currentPosition.coerceAtLeast(0L)
        val originalState = active.playbackState
        val uri = item.localConfiguration?.uri
        val disableOffload = forceDisableOffload || attempt >= 2

        Log.w(TAG, "Recovering playback mediaId=$mediaId attempt=$attempt/$MAX_STALL_RECOVERIES_PER_TRACK pos=${resumePosMs}ms reason=$reason disableOffload=$disableOffload")

        if (disableOffload) {
            offloadBypassedMediaId = mediaId
            syncAudioOffloadPolicy(active)
        }

        // 先作废失效直链缓存（内存操作极快）并异步清理可能半截损坏的磁盘缓存分片，再立刻断点续播。
        val reportedUri = if (forceDisableOffload) null else runCatching {
            uri?.let(playbackResolver::resolveReportedUri)
        }.getOrNull()
        val cacheFragments = buildList {
            uri?.lastPathSegment?.takeIf(String::isNotBlank)?.let { seg ->
                if (seg.all(Char::isDigit)) add(":$seg:")
            }
            reportedUri?.toString()?.takeIf { it.startsWith("http") }?.let(::add)
        }
        val cacheKey = item.localConfiguration?.let { it.customCacheKey ?: it.uri.toString() }
        val queueEntry = item.mediaMetadata.extras?.getString(PlaybackCommands.QUEUE_ENTRY_ID_KEY)
        fun stillRecoverable(): Boolean {
            if (player !== active) return false
            val current = active.currentMediaItem ?: return false
            val sameEntry = active.currentMediaItemIndex == resumeIndex && current.mediaId == mediaId &&
                current.localConfiguration?.uri == uri &&
                current.mediaMetadata.extras?.getString(PlaybackCommands.QUEUE_ENTRY_ID_KEY) == queueEntry
            return recoveryGuard.accepts(
                request, active.playWhenReady, sameEntry, failure, active.playerError,
                idle = active.playbackState == Player.STATE_IDLE,
                sameState = active.playbackState == originalState,
                samePosition = active.currentPosition.coerceAtLeast(0L) == resumePosMs,
            )
        }
        serviceScope.launch {
            // Let Media3 finish dispatching the error before reopening the output.
            kotlinx.coroutines.yield()
            if (!stillRecoverable()) return@launch
            if (!forceDisableOffload) {
                try {
                    playbackResolver.invalidate(uri, retryAttempt = if (resumePosMs <= 1_500L) attempt else 0)
                    // Stalling on the network does not imply the cached audio is corrupt.
                    if (reason != "buffering_timeout") withContext(Dispatchers.IO) {
                        if (cacheKey != null) MeloXMediaCache.removeKey(this@MeloXPlaybackService, cacheKey)
                        MeloXMediaCache.removeMatching(this@MeloXPlaybackService, cacheFragments)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    Log.w(TAG, "Cache cleanup failed during recovery", error)
                }
            }
            if (!stillRecoverable()) return@launch
            runCatching {
                // prepare() alone is ignored while READY or BUFFERING. Reset the
                // stalled renderer and loader without replacing the playlist.
                if (active.playbackState != Player.STATE_IDLE) active.stop()
                active.seekTo(resumeIndex, resumePosMs)
                active.prepare()
            }.onFailure {
                Log.e(TAG, "Playback recovery seek/prepare failed", it)
                MeloXPlaybackNotice.show(this@MeloXPlaybackService, MeloXPlaybackNotice.PLAYBACK_FAILED)
            }
        }
        return true
    }

    private fun syncAudioOffloadPolicy(target: ExoPlayer) {
        val allow = shouldAllowAudioOffload()
        if (audioOffloadAllowed == allow) return
        applyAudioOffloadPolicy(target, allow)
    }

    private fun applyAudioOffloadPolicy(target: ExoPlayer, allowOffload: Boolean) {
        audioOffloadAllowed = allowOffload
        val offloadPrefs = TrackSelectionParameters.AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(
                if (allowOffload) {
                    TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                } else {
                    TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
                },
            )
            .setIsGaplessSupportRequired(false)
            .setIsSpeedChangeSupportRequired(false)
            .build()
        target.trackSelectionParameters = target.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(offloadPrefs)
            .build()
        Log.i(TAG, "Audio offload policy updated: enabled=$allowOffload")
    }

    private fun buildLanPlayback(active: Player): MeloXLanPlayback {
        val item = active.currentMediaItem
        val metadata = item?.mediaMetadata
        val identity = PlaybackTrackIdentity.fromMediaItem(item)
        return MeloXLanPlayback(
            playing = active.playWhenReady,
            title = metadata?.title?.toString().orEmpty(),
            artist = metadata?.artist?.toString().orEmpty(),
            album = metadata?.albumTitle?.toString().orEmpty(),
            artworkUrl = metadata?.artworkUri?.toString(),
            positionMs = active.currentPosition.coerceAtLeast(0L),
            durationMs = active.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L,
            volume = (active.volume * 100f).toInt().coerceIn(0, 100),
            trackId = identity?.let { "${it.sourceId.value}:${it.value}" },
            source = identity?.sourceId?.value,
            index = active.currentMediaItemIndex,
            queueLength = active.mediaItemCount,
            canNext = active.hasNextMediaItem(),
            canPrevious = active.hasPreviousMediaItem() || active.currentPosition > 0L,
            ready = active.playbackState == Player.STATE_READY,
            ended = active.playbackState == Player.STATE_ENDED ||
                (!active.playWhenReady && active.duration > 0L && active.currentPosition >= active.duration - 100L),
            sampleTimeMs = System.currentTimeMillis(),
        )
    }

    override fun snapshot(): MeloXLanPlayback = lanPlayback

    override suspend fun dlnaSource(): com.lladlam.melox.dlna.DlnaMediaSource? {
        val captured = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            val active = player ?: return@withContext null
            val item = active.currentMediaItem ?: return@withContext null
            val uri = item.localConfiguration?.uri ?: return@withContext null
            Triple(item, uri, buildLanPlayback(active))
        } ?: return null
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val spec = playbackResolver.resolveDataSpec(androidx.media3.datasource.DataSpec.Builder()
                .setUri(captured.second).build())
            val state = captured.third
            val mime = captured.first.localConfiguration?.mimeType ?: when (spec.uri.lastPathSegment?.substringAfterLast('.')?.lowercase()) {
                "flac" -> "audio/flac"; "m4a", "aac" -> "audio/mp4"; "wav" -> "audio/wav"
                "ogg", "opus" -> "audio/ogg"; else -> "audio/mpeg"
            }
            com.lladlam.melox.dlna.DlnaMediaSource(spec.uri.toString(), spec.httpRequestHeaders, state.title,
                state.artist, state.album, state.artworkUrl, state.durationMs, state.positionMs,
                state.trackId ?: captured.first.mediaId, mime)
        }
    }

    override fun queueSnapshot(): List<MeloXLanTrack> = lanQueue.value

    private fun readLanQueue(timeline: androidx.media3.common.Timeline): List<MeloXLanTrack> {
        val window = androidx.media3.common.Timeline.Window()
        return buildList {
            for (index in 0 until timeline.windowCount) {
                val item = timeline.getWindow(index, window).mediaItem
                val metadata = item.mediaMetadata
                val track = com.lladlam.melox.lan.meloXLanTrackFromMediaItem(
                    mediaId = item.mediaId,
                    title = metadata.extras?.getString(SYSTEM_ORIGINAL_TITLE_KEY) ?: metadata.title?.toString().orEmpty(),
                    artist = metadata.extras?.getString(SYSTEM_ORIGINAL_ARTIST_KEY) ?: metadata.artist?.toString().orEmpty(),
                    album = metadata.extras?.getString(SYSTEM_ORIGINAL_ALBUM_KEY) ?: metadata.albumTitle?.toString().orEmpty(),
                    artworkUrl = metadata.artworkUri?.toString(),
                    durationMs = metadata.extras?.getLong(
                        PlaybackTrackIdentity.DurationMsExtra,
                        0L,
                    ) ?: 0L,
                ) ?: continue
                add(track)
            }
        }
    }

    override fun currentTrack(): MeloXLanTrack? {
        // LAN transfer calls this from IO; ExoPlayer is confined to this service's
        // main looper, so read the immutable media snapshot there.
        val player = player ?: return null
        val snapshot = if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            runCatching { player.currentMediaItem to player.duration }.getOrNull()
        } else {
            val latch = java.util.concurrent.CountDownLatch(1)
            var value: Pair<androidx.media3.common.MediaItem?, Long>? = null
            handler.post {
                value = runCatching { player.currentMediaItem to player.duration }.getOrNull()
                latch.countDown()
            }
            if (!latch.await(2, java.util.concurrent.TimeUnit.SECONDS)) return null
            value
        } ?: return null
        val item = snapshot.first ?: return null
        val metadata = item.mediaMetadata
        return com.lladlam.melox.lan.meloXLanTrackFromMediaItem(
            mediaId = item.mediaId,
            title = metadata.title?.toString().orEmpty(),
            artist = metadata.artist?.toString().orEmpty(),
            album = metadata.albumTitle?.toString().orEmpty(),
            artworkUrl = metadata.artworkUri?.toString(),
            durationMs = snapshot.second.takeIf { it > 0L && it != C.TIME_UNSET }
                ?: metadata.extras?.getLong(PlaybackTrackIdentity.DurationMsExtra, 0L)
                ?: 0L,
        )
    }

    override fun control(command: String, positionMs: Long?, volume: Int?): Boolean {
        handler.post {
            val active = player ?: return@post
            when (command) {
                "play" -> if (!active.playWhenReady) active.play()
                "pause" -> active.pause()
                "toggle" -> if (active.isPlaying) active.pause() else active.play()
                "next" -> if (active.hasNextMediaItem()) active.seekToNextMediaItem()
                "dlna.previous" -> if (active.hasPreviousMediaItem()) active.seekToPreviousMediaItem()
                "together.next" -> if (active.hasNextMediaItem()) {
                    active.seekToNextMediaItem()
                    active.playWhenReady = true
                }
                "previous" -> {
                    if (active.currentPosition >= 5_000L) {
                        active.seekTo(0L)
                    } else if (active.hasPreviousMediaItem()) {
                        active.seekToPreviousMediaItem()
                    }
                }
                "seek" -> positionMs?.let { active.seekTo(it.coerceAtLeast(0L)) }
                "volume" -> volume?.let { active.volume = it.coerceIn(0, 100) / 100f }
            }
        }
        return true
    }

    override fun transfer(
        track: MeloXLanTrack,
        queue: List<MeloXLanTrack>,
        positionMs: Long,
    ): Boolean {
        if (track.source != "netease") return false
        val song = track.toSearchSong() ?: return false
        val songs = queue.mapNotNull { it.toSearchSong() }.ifEmpty { listOf(song) }
        val selected = songs.firstOrNull { it.id == song.id } ?: song
        val fullQueue = if (songs.any { it.id == selected.id }) songs else listOf(selected) + songs
        handler.post {
            PlaybackCommands.playQueue(
                context = this,
                songs = fullQueue,
                selectedSongId = selected.id,
                startPositionMs = positionMs.coerceAtLeast(0L),
            )
        }
        return true
    }

    override fun startCast(format: MeloXLanCastFormat): MeloXLanCastHandshake? {
        lanCastReceiver?.stop()
        lanCastReceiver = null
        val receiver = MeloXLanCastReceiver(serviceScope)
        val handshake = receiver.start(format) ?: return null
        lanCastReceiver = receiver
        handler.post { player?.pause() }
        return handshake
    }

    override fun stopCast() {
        lanCastReceiver?.stop()
        lanCastReceiver = null
    }

    override fun startTogether(
        queue: List<MeloXLanTrack>,
        index: Int,
        positionMs: Long,
        playing: Boolean,
        relay: com.lladlam.melox.lan.MeloXLanRelay?,
        sameDevice: Boolean,
    ): Boolean {
        if (relay != null) {
            val items = queue.map { track ->
                val songId = track.id.toLongOrNull()?.takeIf { it > 0L } ?: return false
                val base = relay.baseUrl.removePrefix("http://").removePrefix("https://").trimEnd('/')
                val uri = "melox-lan://$base/audio?token=${java.net.URLEncoder.encode(relay.token, "UTF-8")}&songId=$songId"
                MediaItem.Builder()
                    .setUri(uri)
                    .setMediaId(track.id)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(track.title.ifBlank { "未知歌曲" })
                            .setArtist(track.artist.ifBlank { "未知歌手" })
                            .setAlbumTitle(track.album)
                            .apply { track.artworkUrl?.let { setArtworkUri(android.net.Uri.parse(it)) } }
                            .build(),
                    )
                    .build()
            }
            if (items.isEmpty()) return false
            handler.post {
                val active = player ?: return@post
                lanTogetherSharesDevice = sameDevice
                applyAudioFocusPolicy(active)
                lanTogetherLastSeekAtMs = android.os.SystemClock.elapsedRealtime()
                active.setMediaItems(items, index.coerceIn(0, items.lastIndex), positionMs.coerceAtLeast(0L))
                active.prepare()
                if (playing) active.play() else active.pause()
            }
            return true
        }
        val songs = queue.mapNotNull { it.toSearchSong() }
        if (songs.isEmpty()) return false
        handler.post {
            val active = player ?: return@post
            lanTogetherSharesDevice = sameDevice
            applyAudioFocusPolicy(active)
            lanTogetherLastSeekAtMs = android.os.SystemClock.elapsedRealtime()
            active.setMediaItems(songs.map { PlaybackCommands.mediaItemFor(it) }, index.coerceIn(0, songs.lastIndex), positionMs.coerceAtLeast(0L))
            active.prepare()
            active.playWhenReady = playing
        }
        return true
    }

    override fun stopTogether() {
        handler.post {
            lanPreparing = false
            lanCommit?.let(handler::removeCallbacks)
            lanCommit = null
            setTogetherBarrier(false)
            player?.let { active ->
                active.pause()
                active.setPlaybackSpeed(1f)
                lanTogetherSharesDevice = false
                applyAudioFocusPolicy(active)
            }
        }
    }

    override fun applyTogetherState(positionMs: Long, playing: Boolean, index: Int) {
        correctTogether(positionMs, playing, index, late = false)
    }

    override fun correctTogether(positionMs: Long, playing: Boolean, index: Int, late: Boolean, forceSeek: Boolean) {
        handler.post {
            val active = player ?: return@post
            if (lanPreparing) return@post
            val target = positionMs.coerceAtLeast(0L)
            if (!forceSeek && lanBarrier && active.duration > 0L && active.currentPosition >= active.duration - 100L) return@post
            val now = android.os.SystemClock.elapsedRealtime()
            if (forceSeek && index in 0 until active.mediaItemCount) {
                active.seekTo(index, target)
                active.setPlaybackSpeed(1f)
                lanTogetherLastSeekAtMs = now
            } else if (!late && index in 0 until active.mediaItemCount && active.currentMediaItemIndex != index) {
                active.seekTo(index, target)
                lanTogetherLastSeekAtMs = now
            } else if (!late && com.lladlam.melox.lan.shouldCorrectTogetherPosition(
                    ready = active.playbackState == Player.STATE_READY,
                    localPositionMs = active.currentPosition,
                    hostPositionMs = target,
                    elapsedSinceSeekMs = now - lanTogetherLastSeekAtMs,
                )) {
                active.seekTo(target)
                active.setPlaybackSpeed(1f)
                lanTogetherLastSeekAtMs = now
            } else {
                active.setPlaybackSpeed(if (!late && playing && active.playbackState == Player.STATE_READY) {
                    com.lladlam.melox.lan.togetherPlaybackRate(target - active.currentPosition)
                } else 1f)
            }
            if (active.playWhenReady != playing) {
                active.playWhenReady = playing
            }
        }
    }

    override fun setTogetherBarrier(enabled: Boolean) {
        if (android.os.Looper.myLooper() != handler.looper) {
            handler.post { setTogetherBarrier(enabled) }
            return
        }
        lanBarrier = enabled
        player?.pauseAtEndOfMediaItems = enabled
        if (enabled) cancelPreparedMix()
        if (!enabled) {
            lanPreparing = false
            lanCommit?.let(handler::removeCallbacks)
            lanCommit = null
            player?.setPlaybackSpeed(1f)
        }
    }

    override suspend fun prepareTogetherRound(
        queue: List<MeloXLanTrack>?, index: Int, positionMs: Long,
        relay: com.lladlam.melox.lan.MeloXLanRelay?, sameDevice: Boolean,
    ): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
        val active = player ?: return@withContext false
        setTogetherBarrier(true)
        lanCommit?.let(handler::removeCallbacks)
        lanCommit = null
        lanPreparing = true
        active.pause()
        active.setPlaybackSpeed(1f)
        if (queue != null) {
            if (!startTogether(queue, index, positionMs, false, relay, sameDevice)) return@withContext false
            // startTogether posts its queue mutation; process it before checking READY.
            kotlinx.coroutines.delay(1)
        } else {
            if (active.playbackState == Player.STATE_ENDED || active.currentMediaItemIndex != index) {
                active.seekTo(index.coerceIn(0, (active.mediaItemCount - 1).coerceAtLeast(0)), positionMs)
            }
            active.prepare()
        }
        kotlinx.coroutines.withTimeoutOrNull(30_000L) {
            while (active.playbackState != Player.STATE_READY) {
                if (active.playerError != null) return@withTimeoutOrNull false
                kotlinx.coroutines.delay(10L)
            }
            true
        } ?: false
    }

    override fun commitTogetherRound(startAtLocalMs: Long, positionMs: Long, playing: Boolean) {
        handler.post {
            lanCommit?.let(handler::removeCallbacks)
            val task = Runnable {
                lanPreparing = false
                player?.let { active ->
                    if (kotlin.math.abs(active.currentPosition - positionMs) > 100L) active.seekTo(positionMs)
                    active.setPlaybackSpeed(1f)
                    active.playWhenReady = playing
                }
                lanCommit = null
            }
            lanCommit = task
            handler.postDelayed(task, (startAtLocalMs - System.currentTimeMillis()).coerceIn(0L, 5_000L))
        }
    }

    private fun shouldManageAudioFocus(): Boolean =
        !lanTogetherSharesDevice &&
            !MeloXSettingsPreferences.boolean(this, "playback_allow_other_apps", false)

    private fun applyAudioFocusPolicy(active: ExoPlayer) {
        val managesAudioFocus = shouldManageAudioFocus()
        if (appliedAudioFocusPolicy == managesAudioFocus) return
        active.setAudioAttributes(audioAttributes, managesAudioFocus)
        active.setHandleAudioBecomingNoisy(true)
        appliedAudioFocusPolicy = managesAudioFocus
    }

    private fun maybePrepareAutoplay(active: ExoPlayer) {
        if (lanBarrier || active.repeatMode == Player.REPEAT_MODE_ONE) return
        if (MeloXPlaybackModePreferences.smartQueue(this)) return
        if (!MeloXPlaybackModePreferences.autoplay(this)) return
        if (active.mediaItemCount <= 0 || active.currentMediaItemIndex < 0) return
        val atTail = active.currentMediaItemIndex >= active.mediaItemCount - 1
        if (!atTail) return
        val duration = active.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: return
        val remaining = duration - active.currentPosition
        val preloadMs = if (MeloXPlaybackModePreferences.autoMix(this)) {
            maxOf(AUTOPLAY_PRELOAD_MS, currentAutoMixSettings().preloadLeadMs)
        } else {
            AUTOPLAY_PRELOAD_MS
        }
        if (remaining <= preloadMs && MeloXNetworkAvailability.isOnline(this)) {
            ensureAutoplayRecommendations()
        }
    }

    private fun ensureAutoplayRecommendations() {
        if (MeloXPlaybackModePreferences.smartQueue(this)) return
        if (!MeloXNetworkAvailability.isOnline(this)) return
        if (!MeloXPlaybackModePreferences.autoplay(this)) return
        val active = player ?: return
        if (active.repeatMode == Player.REPEAT_MODE_ONE) return
        val item = active.currentMediaItem ?: return
        val seed = item.mediaId
        resumeEndedAutoplayIfReady(active)
        if (recommendationJob?.isActive == true || recommendationSeed == seed) {
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (recommendationRetrySeed == seed && now < recommendationRetryAfterRealtimeMs) return
        if (recommendationRetrySeed == seed) {
            recommendationRetrySeed = null
            recommendationRetryAfterRealtimeMs = 0L
        }
        val metadata = item.mediaMetadata
        val seedSnapshot = AutoplaySeedSnapshot(
            queueIdentity = seed,
            neteaseId = PlaybackTrackIdentity.neteaseNumericId(item),
            title = metadata.extras?.getString(SYSTEM_ORIGINAL_TITLE_KEY)
                ?.takeIf(String::isNotBlank)
                ?: metadata.title?.toString().orEmpty(),
            artist = metadata.extras?.getString(SYSTEM_ORIGINAL_ARTIST_KEY)
                ?.takeIf(String::isNotBlank)
                ?: metadata.artist?.toString().orEmpty(),
            durationMs = metadata.extras?.getLong(PlaybackTrackIdentity.DurationMsExtra, 0L)
                ?.takeIf { it > 0L }
                ?: active.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                ?: 0L,
        )
        recommendationSeed = seed
        recommendationJob = serviceScope.launch {
            val cookie = { NeteaseSessionStore.readCookie(this@MeloXPlaybackService) }
            val result = runCatching {
                val neteaseSeed = seedSnapshot.neteaseId ?: findNeteaseAutoplaySeed(seedSnapshot, cookie)
                    ?: error("未找到可用于无尽播放的网易云匹配歌曲")
                withContext(Dispatchers.IO) {
                    NeteaseLibraryClient(cookieProvider = cookie).similarSongsBlocking(neteaseSeed, 30)
                }
            }
            var recommendationsCommitted = false
            try {
                if (
                    player !== active || active.repeatMode == Player.REPEAT_MODE_ONE ||
                    !MeloXPlaybackModePreferences.autoplay(this@MeloXPlaybackService) ||
                    active.currentMediaItem?.mediaId != seedSnapshot.queueIdentity
                ) return@launch
                val recommendations = result.getOrElse { error ->
                    Log.w(TAG, "Autoplay recommendations failed for ${seedSnapshot.queueIdentity}", error)
                    emptyList()
                }
                val existing = (0 until active.mediaItemCount).map { active.getMediaItemAt(it).mediaId }.toSet()
                val quality = com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy.effectiveQuality(this@MeloXPlaybackService)
                val additions = recommendations
                    .filterNot { it.id.toString() in existing }
                    .take(20)
                additions.forEach { song ->
                    active.addMediaItem(
                        PlaybackCommands.mediaItemFor(song, quality, PlaybackCommands.QUEUE_ORIGIN_BASE),
                    )
                }
                if (additions.isNotEmpty()) {
                    recommendationsCommitted = true
                    recommendationRetrySeed = null
                    recommendationRetryAfterRealtimeMs = 0L
                    PlaybackCommands.prioritizeManualQueue(active)
                    resumeEndedAutoplayIfReady(active)
                } else {
                    recommendationSeed = null
                    recommendationRetrySeed = seedSnapshot.queueIdentity
                    recommendationRetryAfterRealtimeMs = SystemClock.elapsedRealtime() + AUTOPLAY_RETRY_MS
                    Log.w(TAG, "Autoplay returned no new tracks for ${seedSnapshot.queueIdentity}; retry scheduled")
                }
            } finally {
                if (!recommendationsCommitted && recommendationSeed == seedSnapshot.queueIdentity) {
                    recommendationSeed = null
                }
                recommendationJob = null
            }
        }
    }

    private suspend fun findNeteaseAutoplaySeed(
        snapshot: AutoplaySeedSnapshot,
        cookie: () -> String,
    ): Long? {
        if (snapshot.title.isBlank()) return null
        val client = NeteaseSearchClient(cookieProvider = cookie)
        val candidates = coroutineScope {
            listOf(snapshot.title, "${snapshot.title} ${snapshot.artist}".trim())
                .distinct()
                .map { query ->
                    async { runCatching { client.searchSongs(query, limit = 20) }.getOrDefault(emptyList()) }
                }
                .awaitAll()
                .flatten()
                .distinctBy(SearchSong::id)
        }
        return selectNeteaseAutoplaySeed(snapshot.title, snapshot.artist, snapshot.durationMs, candidates)
    }

    private fun resumeEndedAutoplayIfReady(active: ExoPlayer) {
        if (!shouldResumeEndedAutoplay(active.playbackState, active.hasNextMediaItem())) return
        // ⚠ 2026-12-06（用户报障：单曲循环 + 后台出现「进度条光走、没声音」，高频）：
        //   ① 单曲循环交给 Media3 自己回绕，手动 seekToNext 会把循环打断、跳去下一首；
        //   ② 用户/系统已暂停（playWhenReady=false，常见于后台音频焦点丢失）时**绝不**强行
        //      seek+play —— offload 音轨没重新武装，会变成"时钟在走、没声音"的幽灵播放。
        if (active.repeatMode == Player.REPEAT_MODE_ONE) return
        if (!active.playWhenReady) return
        active.seekToNextMediaItem()
        active.prepare()
        active.play()
    }

    private data class AutoplaySeedSnapshot(
        val queueIdentity: String,
        val neteaseId: Long?,
        val title: String,
        val artist: String,
        val durationMs: Long,
    )

    private fun supportsAutoMix(): Boolean =
        outputMode != OutputMode.Direct && !lanBarrier && !MeloXCastAudioTap.needsPcmPipeline() &&
            !com.lladlam.melox.usb.MeloXUsbAudioSession.active &&
            !com.lladlam.melox.dlna.DlnaSession.active && !com.lladlam.melox.miplay.MiPlaySession.active

    private fun maybeRunAutoMix(active: ExoPlayer) {
        if (!MeloXPlaybackModeRuntime.autoMixEnabled || !supportsAutoMix()) {
            if (incomingPlayer != null || mixAnalysisSourceId != null) cancelPreparedMix(releaseStandby = true)
            return
        }
        if (!active.isPlaying || mixStartedAt > 0L || active.isPlayingAd || active.isCurrentMediaItemLive) return
        val duration = active.duration.takeIf { it >= AutoMixContinuity.MIN_TRACK_MS } ?: return
        val sourceId = active.currentMediaItem?.mediaId ?: return
        if (autoMixRetrySourceId == sourceId && SystemClock.elapsedRealtime() < autoMixRetryAfterRealtimeMs) return
        val settings = currentAutoMixSettings()
        val remaining = duration - active.currentPosition
        val current = active.currentMediaItemIndex
        val next = autoMixTarget(current, active.mediaItemCount, active.repeatMode,
            active.nextMediaItemIndex, settings.mixLoops) ?: run {
            if (hasPreparedMix() || mixAnalysisSourceId != null) cancelPreparedMix()
            return
        }
        val loop = current == next
        val incomingItem = active.getMediaItemAt(next)
        // An analysis may finish before a standby deck exists. Shuffle, manual
        // reordering or a repeat change must invalidate that plan as well.
        val stalePlan = mixAnalysisSourceId != null && (mixAnalysisSourceId != sourceId ||
            mixAnalysisTargetId != incomingItem.mediaId || mixAnalysisTargetIndex != next ||
            mixAnalysisSettings != settings)
        if (stalePlan || (hasPreparedMix() && (preparedMixSourceId != sourceId ||
                preparedMixTargetId != incomingItem.mediaId || incomingPlayer?.currentMediaItemIndex != next ||
                mixLoop != loop))) {
            cancelPreparedMix()
        }

        // Give the playing track priority over speculative reads. Never run two
        // analyses of the same recording to plan a loop.
        val safeToRead = active.totalBufferedDuration >= 12_000L || active.bufferedPosition >= duration - 250L
        if (settings.mode == MeloXAutoMixMode.Smart && mixAnalysisSourceId == null && safeToRead &&
            remaining > 5_000L && duration <= 20L * 60_000L) {
            startAutoMixAnalysis(active, sourceId, next, duration, settings)
        }
        val analysis = analyzedMixPlan
        val lead = maxOf(settings.preloadLeadMs, analysis?.let { duration - it.outgoingStartMs + 8_000L } ?: 0L)
        if (remaining > lead || remaining < 850L) return
        if (!hasPreparedMix()) {
            if (!safeToRead && remaining > 12_000L) return
            // Never steal a manual request or change the queue order when looping.
            if (!loop && manualQueueDirty) {
                manualQueueDirty = false
                PlaybackCommands.prioritizeManualQueue(active)
                if (active.nextMediaItemIndex != next || active.getMediaItemAt(next) != incomingItem) return
            }
            prepareIncoming(active, sourceId, next, analysis?.incomingStartMs ?: 0L)
        }
        val incoming = incomingPlayer ?: return
        if (incoming.playerError != null || incoming.playbackState == Player.STATE_ENDED) {
            recoverAutoMixFailure()
            return
        }
        if (incoming.playbackState != Player.STATE_READY || incoming.isCurrentMediaItemLive ||
            incoming.currentMediaItemIndex != next || incoming.currentMediaItem?.mediaId != preparedMixTargetId) return
        val candidate = if (loop) {
            analysis ?: AutoMixContinuity.loop(settings, duration)
        } else {
            AutoMixContinuity.between(settings, duration, incoming.duration, analysis)
        }
        if (!candidate.performsTransition) return
        // Cue the decoder BEFORE starting the envelope. PlaybackState may change
        // to BUFFERING on seek, even when the beginning of the file was cached.
        if (mixCueMs != candidate.incomingStartMs) {
            mixCueMs = candidate.incomingStartMs
            incoming.seekTo(mixCueMs)
            return
        }
        val position = active.currentPosition
        val length = AutoMixContinuity.start(candidate, position, duration, active.playbackParameters.speed)
        mixDueInMs = candidate.outgoingStartMs - position
        if (length == 0L) return
        if (incoming.totalBufferedDuration < minOf(length, 2_000L) && incoming.bufferedPosition < incoming.duration - 100) return
        mixAnalysisJob?.cancel()
        mixAnalysisJob = null
        mixSettings = settings
        mixPlan = candidate.copy(durationMs = length)
        mixBaseVolume = active.volume.coerceIn(0f, 1f)
        mixBaseParameters = active.playbackParameters
        mixDurationMs = length
        mixStartedAt = SystemClock.elapsedRealtime()
        mixOutgoingStartPositionMs = position
        mixIncomingStartPositionMs = incoming.currentPosition.coerceAtLeast(0L)
        mixLastIncomingMs = mixIncomingStartPositionMs
        mixLastAdvanceMs = mixStartedAt
        mixLastProgress = 0.0
        MeloXAutoMixTransitionRuntime.masterVolume = mixBaseVolume
        applyMixRate(active, candidate.outgoingStartRate)
        applyMixRate(incoming, candidate.incomingStartRate)
        incoming.volume = 0f
        incoming.play()
        if (!loop && supportsStableDeckEqualizers()) {
            mixEqualizerEnvelope.attach(active.audioSessionId, incoming.audioSessionId)
        } else {
            mixEqualizerEnvelope.release()
        }
        // The same recording keeps its cover, lyrics, favorite and queue identity.
        if (!loop) MeloXAutoMixTransitionRuntime.begin(active.currentMediaItem, incoming.currentMediaItem)
        handler.removeCallbacks(mixEnvelope)
        handler.post(mixEnvelope)
        Log.i(TAG, "AutoMix started: loop=$loop, smart=${candidate.usedSmartAnalysis}, duration=$length")
    }

    private fun currentAutoMixSettings(): MeloXAutoMixSettings {
        val now = SystemClock.elapsedRealtime()
        if (cachedAutoMixSettingsAt == 0L || now - cachedAutoMixSettingsAt >= SETTINGS_SNAPSHOT_INTERVAL_MS) {
            cachedAutoMixSettings = MeloXAutoMixSettings.read(this)
            cachedAutoMixSettingsAt = now
        }
        return cachedAutoMixSettings
    }

    private fun supportsStableDeckEqualizers(): Boolean {
        return MeloXAutoMixEqualizerEnvelope.supportsDeckEqualizers(
            manufacturer = Build.MANUFACTURER,
            brand = Build.BRAND,
            userEqualizerEnabled = MeloXSettingsPreferences.boolean(this, "equalizer_enabled", false),
        )
    }

    private fun recoverAutoMixFailure() {
        autoMixRetrySourceId = player?.currentMediaItem?.mediaId
        autoMixRetryAfterRealtimeMs = SystemClock.elapsedRealtime() + AUTOMIX_FAILURE_COOLDOWN_MS
        runCatching { cancelPreparedMix(releaseStandby = true) }
            .onFailure { Log.e(TAG, "AutoMix cleanup also failed", it) }
    }

    private data class IslandFrame(
        val mediaId: String,
        val title: String,
        val artist: String,
        val line: String,
        val nextLine: String,
        val playing: Boolean,
        val favorite: Boolean,
        val progressBucket: Int,
    )

    private fun clearSuperIsland() {
        handler.removeCallbacks(flushIsland)
        if (islandUpdates.clear()) HyperOsFocusBridge.clearSuperIsland(this)
    }

    private val flushIsland = Runnable {
        islandUpdates.flush(SystemClock.uptimeMillis()) { frame ->
            val active = player
            if (frame == null || active == null || active.currentMediaItem?.mediaId != frame.mediaId) {
                islandUpdates.clear()
                HyperOsFocusBridge.clearSuperIsland(this)
            } else {
                HyperOsFocusBridge.publish(
                    context = this, lyric = frame.line, nextLyric = frame.nextLine,
                    songTitle = frame.title, artist = frame.artist,
                    positionMs = active.currentPosition, durationMs = active.duration,
                    isPlaying = frame.playing, openPlayer = mediaSession?.sessionActivity,
                    mediaId = frame.mediaId, favorite = frame.favorite,
                )
            }
        }
    }

    private fun queueIsland(frame: IslandFrame?) {
        islandUpdates.offer(frame, SystemClock.uptimeMillis())?.let { handler.postAtTime(flushIsland, it) }
    }

    // The playback card must survive a slow lyric lookup, an instrumental track
    // and a long gap before the first timestamp. Do not post a second, ordinary
    // lyric notification unless the user has separately enabled it.
    private fun updateSuperIsland(active: ExoPlayer) {
        if (!isXiaomiDevice) return
        val item = active.currentMediaItem
        val playing = active.playWhenReady && active.playbackState != Player.STATE_ENDED
        if (!canShowIslandLyrics() ||
            (MeloXSettingsRuntime.lyricNotificationBackgroundOnly && MeloXAppVisibility.isForeground)
        ) {
            clearSuperIsland()
            return
        }
        if (item == null || active.playbackState == Player.STATE_IDLE || active.playbackState == Player.STATE_ENDED ||
            (!playing && (MeloXSettingsRuntime.lyricNotificationDismissWhenPaused || islandUpdates.published == null))
        ) {
            queueIsland(null)
            return
        }
        if (!screenInteractive) return
        val sameSong = systemLyricsMediaId == item.mediaId
        val original = item.mediaMetadata.withoutSystemLyrics()
        val document = systemLyricsDocument.takeIf { sameSong }
        val position = active.currentPosition
        val index = document?.highlightedIndex(
            position + MeloXSettingsRuntime.lyricAdvanceMs + trackLyricOffset(this, item.mediaId),
            LyricHighlightStrategy.FirstSyllableOrLineStart,
        )
        val duration = active.duration.takeIf { it > 0L } ?: 0L
        val frame = IslandFrame(
            item.mediaId, original.title?.toString().orEmpty(), original.artist?.toString().orEmpty(),
            index?.let { document?.lines?.getOrNull(it)?.text }.orEmpty(),
            index?.let { document?.lines?.getOrNull(it + 1)?.text }.orEmpty(),
            playing,
            isCurrentFavorite(),
            if (duration > 0L) (position.coerceIn(0L, duration) / maxOf(10_000L, duration / 20)).toInt() else -1,
        )
        queueIsland(frame)
    }

    private fun maybeUpdateSystemLyrics(active: ExoPlayer) {
        val currentItem = active.currentMediaItem ?: return
        if (isXiaomiDevice && islandUpdates.inTransport(SystemClock.uptimeMillis())) return
        val metadataEnabled = MeloXSettingsRuntime.systemLyricsEnabled
        val notificationEnabled = lyricNotificationAccess.allowed(MeloXSettingsRuntime.lyricNotificationsEnabled)
        val hyperIslandEnabled = canShowIslandLyrics()
        if (!notificationEnabled && systemLyricsLastNotificationKey != null) clearLyricsNotification()
        if (hyperIslandEnabled || islandUpdates.published != null) updateSuperIsland(active)
        val effectiveNotification = notificationEnabled || hyperIslandEnabled
        val mediaId = currentItem.mediaId.takeIf(String::isNotBlank)
        if ((!metadataEnabled && !effectiveNotification && !rearLyricsEnabled) ||
            shouldClearLegacySystemLyrics(currentItem.mediaId)
        ) {
            // This monitor can run four times per second. Tear down the old lyric
            // session once, not once per tick for the lifetime of the player.
            if (systemLyricsMediaId != null) {
                restoreSystemLyricsMetadata(active)
                resetSystemLyrics(null)
            }
            return
        }
        mediaId ?: return
        if (systemLyricsMediaId != mediaId) {
            restoreSystemLyricsMetadata(active)
            resetSystemLyrics(currentItem)
        }
        if (!metadataEnabled && systemLyricsExternalSongKey != null) {
            systemLyricsExternalSongKey = null
            clearColorLyrics()
            superLyricPublisher?.stop()
        }
        ensureSystemLyrics(currentItem)
        val document = systemLyricsDocument ?: return
        val advance = MeloXSettingsRuntime.lyricAdvanceMs.toLong() + trackLyricOffset(this, mediaId)
        if (rearLyricsEnabled) publishRearLyrics(mediaId, document, advance)
        if (!metadataEnabled && !effectiveNotification) {
            restoreSystemLyricsMetadata(active)
            return
        }
        val index = document.highlightedIndex(active.currentPosition + advance, LyricHighlightStrategy.FirstSyllableOrLineStart)
        if (index == null) {
            // Seeking back to the intro leaves a valid document, but no current lyric.
            restoreSystemLyricsMetadata(active)
            clearLyricsNotification()
            systemLyricsLastIndex = Int.MIN_VALUE
            return
        }
        val titleMode = MeloXSettingsRuntime.systemLyricTitleMode.takeIf {
            metadataEnabled && !isOplusDevice && !hyperIslandEnabled
        }
        val lineChanged = index != systemLyricsLastIndex || titleMode != lyricOverlayMode
        val playbackChanged = active.isPlaying != systemLyricsLastPlaying
        val externalSongKey = "$mediaId|${System.identityHashCode(document)}|${MeloXSettingsRuntime.showLyricTranslation}|${MeloXSettingsRuntime.showLyricRomanization}"
        val externalSongChanged = metadataEnabled && externalSongKey != systemLyricsExternalSongKey
        val notificationAllowedByScene =
            (!MeloXSettingsRuntime.lyricNotificationBackgroundOnly || !MeloXAppVisibility.isForeground) &&
                (!MeloXSettingsRuntime.lyricNotificationDismissWhenPaused || active.isPlaying)
        val showLyricsNotification = notificationEnabled && notificationAllowedByScene
        val visibilityChanged = showLyricsNotification != (systemLyricsLastNotificationKey != null)
        if (!lineChanged && !playbackChanged && !externalSongChanged && !visibilityChanged) return
        systemLyricsLastIndex = index
        systemLyricsLastPlaying = active.isPlaying
        var line = document.lines.getOrNull(index)?.text?.trim().orEmpty()
        val nextLine = document.lines.getOrNull(index + 1)?.text?.trim().orEmpty()
        val original = currentItem.mediaMetadata.withoutSystemLyrics()
        // External lyric consumers: only initialize full-track payloads once per song/document
        // and route OEM-specific bridges only to matching devices.
        if (externalSongChanged) {
            systemLyricsExternalSongKey = externalSongKey
            publishColorLyrics(mediaId, original, document)
            runCatching {
                superLyricPublisher?.setSong(
                    document = document,
                    songId = mediaId,
                    songName = original.title?.toString(),
                    artistName = original.artist?.toString(),
                    albumName = original.albumTitle?.toString(),
                    translation = MeloXSettingsRuntime.showLyricTranslation,
                    roma = MeloXSettingsRuntime.showLyricRomanization,
                )
                superLyricPublisher?.syncPlayback()
            }.onFailure { Log.w(TAG, "Unable to publish SuperLyric lyrics", it) }
        } else if (metadataEnabled && playbackChanged) {
            runCatching { superLyricPublisher?.syncPlayback() }
                .onFailure { Log.w(TAG, "Unable to sync SuperLyric playback state", it) }
        }
        if (line.isBlank()) {
            line = renderNotificationTemplate(MeloXSettingsRuntime.lyricNotificationFallback, "", original)
                .ifBlank { original.title?.toString().orEmpty() }
        }
        if (line.isBlank()) {
            restoreSystemLyricsMetadata(active)
            clearLyricsNotification()
            return
        }
        // On OPlus devices the ColorOS lyricInfo channel is authoritative;
        // replacing title/artist on top of it makes the lockscreen double-render.
        // The Focus card already carries the lyric. Replacing the queue item for each
        // line also rebinds the entire Xiaomi media card and its animated controls.
        if (lineChanged && titleMode != null) {
            val metadata = original.withSystemLyric(line, titleMode == MeloXSystemLyricTitleMode.LyricFirst)
            val indexToUpdate = active.currentMediaItemIndex
            withLyricOverlayChange {
                active.replaceMediaItem(indexToUpdate, currentItem.buildUpon().setMediaMetadata(metadata).build())
            }
            lyricOverlayIndex = indexToUpdate
            lyricOverlayMode = titleMode
        } else if (titleMode == null) restoreSystemLyricsMetadata(active)
        if (showLyricsNotification) {
            val notifKey = "$mediaId|$line|$nextLine|${active.isPlaying}"
            if (notifKey != systemLyricsLastNotificationKey) {
                systemLyricsLastNotificationKey = notifKey
                postLyricsNotification(line, nextLine, original)
            }
        } else clearLyricsNotification()
    }

    // A track transition can happen while the interactive monitor is asleep, including a
    // crossfade handoff. Fetch just one document and let the rear service run its own clock.
    private val rearLyricsRefresh = Runnable {
        val item = player?.currentMediaItem ?: return@Runnable
        if (!rearLyricsEnabled || shouldClearLegacySystemLyrics(item.mediaId)) return@Runnable
        if (systemLyricsMediaId != item.mediaId) resetSystemLyrics(item)
        ensureSystemLyrics(item)
        systemLyricsDocument?.let {
            publishRearLyrics(item.mediaId, it, MeloXSettingsRuntime.lyricAdvanceMs.toLong() + trackLyricOffset(this, item.mediaId))
        }
    }

    private fun scheduleRearLyrics(delayMs: Long = 160L) {
        if (!rearLyricsEnabled) return
        handler.removeCallbacks(rearLyricsRefresh)
        handler.postDelayed(rearLyricsRefresh, delayMs)
    }

    private fun clearRearLyrics() {
        handler.removeCallbacks(rearLyricsRefresh)
        rearFormatJob?.cancel()
        rearFormatJob = null
        rearAdvanceMs = null
        rearLyricsPublisher?.setLyrics(null, null)
    }

    private fun publishRearLyrics(mediaId: String, document: LyricsDocument, advance: Long) {
        val publisher = rearLyricsPublisher ?: return
        if (rearAdvanceMs == advance || publisher.deck.currentMediaItem?.mediaId != mediaId) return
        if (islandUpdates.inTransport(SystemClock.uptimeMillis())) {
            scheduleRearLyrics(800L)
            return
        }
        rearFormatJob?.cancel()
        rearAdvanceMs = advance
        rearFormatJob = serviceScope.launch {
            val payload = withContext(Dispatchers.Default) { xiaomiRearLrc(document, advance) }
            if (rearLyricsEnabled && systemLyricsDocument === document && systemLyricsMediaId == mediaId &&
                publisher.deck.currentMediaItem?.mediaId == mediaId && rearAdvanceMs == advance
            ) {
                publisher.setLyrics(mediaId, payload)
            }
        }
    }

    private var systemSourceRevision = -1
    private var systemLookup: String? = null

    private fun ensureSystemLyrics(item: MediaItem) {
        val revision = com.lladlam.melox.ui.player.SongLyricChoices.revision
        val global = MeloXSettingsRuntime.lyricLookup.takeIf { MeloXSettingsRuntime.automaticLyricSelectionEnabled }
        if (revision != systemSourceRevision || global != systemLookup) {
            systemSourceRevision = revision
            systemLookup = global
            if (systemLyricsDocument != null || systemLyricsJob != null || systemLyricsRetryAt > 0L) {
                player?.let { restoreSystemLyricsMetadata(it) }
                resetSystemLyrics(item)
            }
        }
        if (systemLyricsDocument != null || systemLyricsJob?.isActive == true ||
            SystemClock.elapsedRealtime() < systemLyricsRetryAt) return
        val mediaId = item.mediaId
        systemLyricsJob?.cancel()
        systemLyricsMediaId = mediaId
        val generation = systemLyricsSessionGeneration
        systemLyricsJob = serviceScope.launch {
            val metadata = item.mediaMetadata.withoutSystemLyrics()
            val duration = metadata.durationMs?.takeIf { it > 0L }
                ?: player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val qq = PlaybackTrackIdentity.decode(mediaId)
                ?.takeIf { it.sourceId.builtIn == com.lladlam.melox.core.music.model.MusicSource.QQMusic }
                ?.let { id -> com.lladlam.melox.core.music.model.ProviderTrackMetadata.QQMusic(
                    songMid = id.value,
                    mediaMid = metadata.extras?.getString(PlaybackTrackIdentity.QQMediaMidExtra),
                    numericSongId = metadata.extras?.getLong(PlaybackTrackIdentity.QQNumericSongIdExtra)?.takeIf { it > 0L },
                ) }
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    MeloXProviderLyricsLoader.load(
                        context = this@MeloXPlaybackService,
                        mediaId = mediaId,
                        title = metadata.title?.toString().orEmpty(),
                        artist = metadata.artist?.toString().orEmpty(),
                        album = metadata.albumTitle?.toString().orEmpty(),
                        artworkUrl = metadata.artworkUri?.toString(),
                        durationMs = duration,
                        qqMetadata = qq,
                        // System/floating surfaces only need line text, so keep
                        // the fast document and skip background AutoSync jobs.
                        onUpgrade = null,
                    )
                }.getOrNull()
            }
            ensureActive()
            if (systemLyricsMediaId == mediaId && systemLyricsSessionGeneration == generation) {
                systemLyricsDocument = loaded
                if (loaded == null) systemLyricsRetryAt = SystemClock.elapsedRealtime() + 30_000L
                systemLyricsJob = null
                if (loaded != null) scheduleRearLyrics(0L)
            }
        }
    }

    /** ColorOS only needs a stable numeric identity; real NetEase IDs stay intact. */
    private fun clearColorLyrics() {
        val publisher = colorOsLyricsPublisher ?: return
        publisher.setLyrics(null, null)
        refreshNotificationButtons()
    }

    private fun publishColorLyrics(mediaId: String, original: MediaMetadata, document: LyricsDocument) {
        val publisher = colorOsLyricsPublisher ?: return
        runCatching {
            val payload = buildColorOsLyricPayload(
                document = document,
                songId = legacyNumericSystemId(mediaId),
                songName = original.title?.toString().orEmpty(),
                artistName = original.artist?.toString().orEmpty(),
                albumName = original.albumTitle?.toString(),
                packageName = packageName,
                sessionGeneration = systemLyricsSessionGeneration,
                includeTranslation = MeloXSettingsRuntime.showLyricTranslation,
            )
            publisher.setLyrics(mediaId, payload, document.lines.any { !it.translation.isNullOrBlank() })
            refreshNotificationButtons()
        }.onFailure { Log.w(TAG, "Unable to publish ColorOS lyrics", it) }
    }

    private fun handleSystemLyricsCommand(action: String): SessionResult {
        if (action == COLOR_OS_READ_LYRICS && rearLyricsEnabled) {
            val text = rearLyricsPublisher?.currentLyrics() ?: return SessionResult(SessionError.ERROR_INVALID_STATE)
            return SessionResult(SessionResult.RESULT_SUCCESS, Bundle().apply { putString(XIAOMI_LYRIC_KEY, text) })
        }
        val publisher = colorOsLyricsPublisher ?: return SessionResult(SessionError.ERROR_NOT_SUPPORTED)
        if (!MeloXSettingsRuntime.systemLyricsEnabled) return SessionResult(SessionError.ERROR_INVALID_STATE)
        val payload = publisher.currentLyrics() ?: return SessionResult(SessionError.ERROR_INVALID_STATE)
        if (action == COLOR_OS_READ_LYRICS) {
            return SessionResult(SessionResult.RESULT_SUCCESS, Bundle().apply {
                putString(COLOR_OS_LYRIC_INFO, payload)
            })
        }
        val item = publisher.deck.currentMediaItem ?: return SessionResult(SessionError.ERROR_INVALID_STATE)
        val document = systemLyricsDocument ?: return SessionResult(SessionError.ERROR_INVALID_STATE)
        if (item.mediaId != systemLyricsMediaId || !publisher.translationAvailable()) {
            return SessionResult(SessionError.ERROR_INVALID_STATE)
        }
        MeloXSettingsPreferences.setBoolean(this, "lyrics_translation", !MeloXSettingsRuntime.showLyricTranslation)
        publishColorLyrics(item.mediaId, item.mediaMetadata.withoutSystemLyrics(), document)
        return SessionResult(SessionResult.RESULT_SUCCESS)
    }

    private fun legacyNumericSystemId(mediaId: String): Long =
        mediaId.toLongOrNull()?.takeIf { it > 0L }
            ?: (mediaId.hashCode().toLong() and 0xffffffffL)

    private fun clearLyricsNotification() {
        if (systemLyricsLastNotificationKey == null && lyricsNotificationSource == null) return
        systemLyricsLastNotificationKey = null
        handler.removeCallbacks(notificationArtworkRefresh)
        lyricsNotificationSource = null
        if (isVivoDevice) VivoAtomicIslandBridge.clear(this)
        try {
            getSystemService(NotificationManager::class.java).cancel(LYRICS_NOTIFICATION_ID)
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to remove the supplementary lyrics card", error)
        }
    }

    private fun resetSystemLyrics(item: MediaItem?) {
        if (rearLyricsPublisher != null) {
            clearRearLyrics()
            if (item != null) scheduleRearLyrics()
        }
        clearLyricsNotification()
        lyricsNotificationArtwork.clear()
        clearColorLyrics()
        superLyricPublisher?.stop()
        systemLyricsSessionGeneration++
        systemLyricsJob?.cancel()
        systemLyricsJob = null
        systemLyricsMediaId = item?.mediaId
        systemLyricsDocument = null
        systemLyricsRetryAt = 0L
        lyricOverlayMode = null
        systemLyricsLastIndex = Int.MIN_VALUE
        systemLyricsExternalSongKey = null
    }

    private inline fun withLyricOverlayChange(change: () -> Unit) {
        val previous = updatingSystemLyricsMetadata
        updatingSystemLyricsMetadata = true
        try { change() } finally { updatingSystemLyricsMetadata = previous }
    }

    private fun restoreSystemLyricsMetadata(active: ExoPlayer) {
        val hint = lyricOverlayIndex
        if (hint == C.INDEX_UNSET) return
        val mediaId = systemLyricsMediaId ?: return
        withLyricOverlayChange { active.restoreLyricOverlay(mediaId, hint) }
        lyricOverlayIndex = C.INDEX_UNSET
        lyricOverlayMode = null
    }

    private fun createLyricsNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                LYRICS_NOTIFICATION_CHANNEL,
                "歌词",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "显示当前播放歌词"
                setSound(null, null)
                enableVibration(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                ANALYSIS_NOTIFICATION_CHANNEL,
                "歌曲分析",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "显示歌单歌曲的音频分析进度"
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    private fun postLyricsNotification(line: String, nextLine: String, metadata: MediaMetadata) {
        if (!lyricNotificationAccess.allowed(MeloXSettingsRuntime.lyricNotificationsEnabled)) {
            clearLyricsNotification()
            return
        }
        try {
            publishLyricsCard(line, nextLine, metadata)
        } catch (error: RuntimeException) {
            lyricNotificationAccess.unavailable()
            clearLyricsNotification()
            Log.w(TAG, "Cannot post lyrics, keeping the Media3 notification", error)
        }
    }

    private fun publishLyricsCard(line: String, nextLine: String, metadata: MediaMetadata) {
        lyricsNotificationSource = Triple(line, nextLine, metadata)
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_NOW_PLAYING
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            1002,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val showNext = MeloXSettingsRuntime.lyricNotificationShowNextLine
        val title = renderNotificationTemplate(MeloXSettingsRuntime.lyricNotificationTitleTemplate, line, metadata)
            .ifBlank { line }
        val subtitle = renderNotificationTemplate(MeloXSettingsRuntime.lyricNotificationSubtitleTemplate, line, metadata)
        val detail = listOf(subtitle, nextLine.takeIf { showNext && it.isNotBlank() })
            .filterNotNull().filter(String::isNotBlank).joinToString("\n")
        val builder = NotificationCompat.Builder(this, LYRICS_NOTIFICATION_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setContentIntent(pendingIntent)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(player?.isPlaying == true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        if (MeloXSettingsRuntime.lyricNotificationShowArtwork) {
            lyricsNotificationArtwork.current()?.let(builder::setLargeIcon)
            val bytes = metadata.artworkData
            if (bytes != null && !lyricsNotificationArtwork.isCurrent(bytes)) {
                lyricsNotificationArtwork.enqueue(bytes) { bitmap ->
                    notificationArtworkRevision++
                    handler.removeCallbacks(notificationArtworkRefresh)
                    handler.postDelayed(notificationArtworkRefresh, 120L)
                }
            }
        } else {
            lyricsNotificationArtwork.clear()
        }
        if (MeloXSettingsRuntime.lyricNotificationShowProgress) {
            val duration = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            if (duration > 0L) builder.setProgress(1_000, ((player?.currentPosition ?: 0L) * 1_000L / duration).toInt().coerceIn(0, 1_000), false)
        }
        val notification = builder.build()
        if (isVivoDevice) {
            VivoAtomicIslandBridge.publish(
                context = this,
                line = line,
                songTitle = metadata.title?.toString().orEmpty(),
                artist = metadata.artist?.toString().orEmpty(),
                positionMs = player?.currentPosition ?: 0L,
                durationMs = player?.duration?.takeIf { it != C.TIME_UNSET } ?: 0L,
                isPlaying = player?.isPlaying == true,
                clickIntent = pendingIntent,
            )
        }
        getSystemService(NotificationManager::class.java).notify(LYRICS_NOTIFICATION_ID, notification)
    }

    private fun renderNotificationTemplate(template: String, lyric: String, metadata: MediaMetadata): String =
        template
            .replace("{lyric}", lyric)
            .replace("{song}", metadata.title?.toString().orEmpty())
            .replace("{artist}", metadata.artist?.toString().orEmpty())
            .replace("{album}", metadata.albumTitle?.toString().orEmpty())
            .trim().trim('·').trim()

    private fun applyMixRate(deck: ExoPlayer, rate: Float) {
        val target = (mixBaseParameters.speed * rate).coerceIn(.1f, 8f)
        val current = deck.playbackParameters
        if (kotlin.math.abs(current.speed - target) >= .002f || current.pitch != mixBaseParameters.pitch) {
            deck.playbackParameters = mixBaseParameters.withSpeed(target)
        }
    }

    private fun setOutgoingGain(deck: ExoPlayer, value: Float) {
        applyingMixGain = true
        try { deck.volume = value } finally { applyingMixGain = false }
    }

    private fun updateAutoMixEnvelope(active: ExoPlayer, incoming: ExoPlayer) {
        if (!active.isPlaying || !supportsAutoMix() || !incoming.playWhenReady ||
            incoming.currentMediaItem?.mediaId != preparedMixTargetId ||
            active.currentMediaItem?.mediaId != preparedMixSourceId ||
            incoming.playerError != null || incoming.playbackState == Player.STATE_ENDED) {
            recoverAutoMixFailure()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val position = active.currentPosition
        val nextPosition = incoming.currentPosition
        val remaining = active.duration - position
        if (nextPosition > mixLastIncomingMs) {
            mixLastAdvanceMs = now
            mixLastIncomingMs = nextPosition
        }
        // A stalled standby must never replace an audible player or hold it muted.
        val atBoundary = remaining <= AutoMixContinuity.END_RESERVE_MS * mixBaseParameters.speed
        if (now - mixLastAdvanceMs > 650L || (atBoundary && (!incoming.isPlaying ||
                nextPosition <= mixIncomingStartPositionMs || now - mixLastAdvanceMs > 150L))) {
            recoverAutoMixFailure()
            return
        }
        val progress = AutoMixContinuity.progress(mixLastProgress, position - mixOutgoingStartPositionMs,
            nextPosition - mixIncomingStartPositionMs, mixDurationMs)
        mixLastProgress = progress
        if (progress >= 1.0 || atBoundary) {
            if (incoming.isPlaying) completeAutoMix(active, incoming) else recoverAutoMixFailure()
            return
        }
        if (!mixLoop) {
            MeloXAutoMixTransitionRuntime.update(progress, nextPosition, incoming.duration.coerceAtLeast(0L))
        }
        val gains = AutoMixContinuity.gains(progress, mixSettings.fadeCurve, mixLoop,
            mixPlan.fadeBias, mixPlan.loopCoherence)
        setOutgoingGain(active, mixBaseVolume * gains.outgoing)
        incoming.volume = mixBaseVolume * gains.incoming
        applyMixRate(active, MeloXAutoMixEnvelope.rate(mixPlan.outgoingStartRate, mixPlan.outgoingEndRate, progress))
        applyMixRate(incoming, MeloXAutoMixEnvelope.rate(mixPlan.incomingStartRate, mixPlan.incomingEndRate, progress))
        mixEqualizerEnvelope.apply(progress)
    }

    private fun prepareIncoming(active: ExoPlayer, sourceId: String, nextIndex: Int, cueMs: Long) {
        // Use the same resolver/cache as ordinary playback, including offline
        // local files, provider downloads and previously buffered streams.
        val incoming = incomingPlayer ?: buildPlayer(managesAudioFocus = false, observesSession = false)
        incomingPlayer = incoming
        incoming.pause()
        incoming.stop()
        incoming.clearMediaItems()
        incoming.setAudioAttributes(audioAttributes, false)
        incoming.setHandleAudioBecomingNoisy(false)
        incoming.repeatMode = active.repeatMode
        incoming.shuffleModeEnabled = active.shuffleModeEnabled
        incoming.trackSelectionParameters = active.trackSelectionParameters
        incoming.playbackParameters = active.playbackParameters
        mixLoop = nextIndex == active.currentMediaItemIndex
        mixCueMs = cueMs
        val items = List(active.mediaItemCount) { index ->
            val item = active.getMediaItemAt(index)
            val metadata = item.mediaMetadata.withoutSystemLyrics()
            if (metadata === item.mediaMetadata) item else item.buildUpon().setMediaMetadata(metadata).build()
        }
        incoming.setMediaItems(items, nextIndex, cueMs)
        incoming.volume = 0f
        preparedMixSourceId = sourceId
        preparedMixTargetId = items[nextIndex].mediaId
        incoming.prepare()
    }

    private suspend fun transitionAnalysis(item: MediaItem, allowStreaming: Boolean): MeloXAutoMixTrackAnalysis {
        val id = item.analysisSongId()
        autoMixAnalyzer.persistentFullAnalysis(id)?.let { return it }
        val source = PlaybackTrackIdentity.fromMediaItem(item)
        val cachedFile = if (source == null) null else
            PlaybackTrackIdentity.neteaseNumericId(item)?.let(downloadStore::localPlaybackUri)
                ?: providerDownloadStore.localPlaybackUri(source)
        if (cachedFile != null) return autoMixAnalyzer.analyze(id, cachedFile)
        val uri = item.localConfiguration?.uri
        val local = source?.sourceId?.builtIn == MusicSource.Local
        if (!PlaybackBufferPolicy.needsNetwork(uri?.scheme, local)) {
            if (uri?.scheme == "file" || uri?.scheme == "content") return autoMixAnalyzer.analyze(id, uri)
            return analyzeFullTrack(item, id)
        }
        check(allowStreaming) { "Streaming analysis disabled" }
        return analyzeFullTrack(item.copyWithStandardAnalysisUri(), id)
    }

    private fun startAutoMixAnalysis(
        active: ExoPlayer, sourceId: String, nextIndex: Int, duration: Long, settings: MeloXAutoMixSettings,
    ) {
        val outgoingItem = active.currentMediaItem ?: return
        val incomingItem = active.getMediaItemAt(nextIndex)
        val loop = nextIndex == active.currentMediaItemIndex
        mixAnalysisSourceId = sourceId
        mixAnalysisTargetId = incomingItem.mediaId
        mixAnalysisTargetIndex = nextIndex
        mixAnalysisSettings = settings
        analyzedMixPlan = null
        mixAnalysisJob = serviceScope.launch {
            val result = runCatching {
                withTimeout(20_000L) {
                    withContext(Dispatchers.IO) {
                        val outgoing = async { transitionAnalysis(outgoingItem, settings.analyzeStreaming) }
                        val other = if (loop || incomingItem.mediaId == sourceId) outgoing else
                            async { transitionAnalysis(incomingItem, settings.analyzeStreaming) }
                        val first = outgoing.await()
                        val second = other.await()
                        val base = if (loop) AutoMixContinuity.loop(settings, duration, first)
                            else MeloXAutoMixTransitionScorer.plan(settings, first, second)
                                ?: AutoMixContinuity.analyzedFallback(settings, duration, first, second)
                        first to base?.let { AutoMixSeamModel.tune(it, first, second, loop, settings) }
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (player !== active || mixAnalysisSourceId != sourceId || mixStartedAt != 0L ||
                mixAnalysisTargetId != incomingItem.mediaId || mixAnalysisTargetIndex != nextIndex ||
                active.currentMediaItem?.mediaId != sourceId) return@launch
            mixAnalysisJob = null
            result.onSuccess { (outgoing, plan) ->
                MeloXAudioReactiveRuntime.attach(sourceId, outgoing)
                analyzedMixPlan = plan
            }.onFailure { Log.i(TAG, "AutoMix using fallback: ${it.message}") }
        }
    }

    /**
     * Incoming has already been playing for the entire overlap. Promotion must
     * therefore never seek it again: seeking at handoff creates the audible
     * forward/backward jump reported at the outgoing song's original endpoint.
     */
    private fun completeAutoMix(old: ExoPlayer, incoming: ExoPlayer) {
        handler.removeCallbacks(mixEnvelope)
        mixEqualizerEnvelope.release()
        setOutgoingGain(old, 0f)
        incoming.volume = mixBaseVolume
        incoming.playbackParameters = mixBaseParameters
        val managesAudioFocus = shouldManageAudioFocus()
        incoming.setAudioAttributes(audioAttributes, managesAudioFocus)
        incoming.setHandleAudioBecomingNoisy(true)
        appliedAudioFocusPolicy = managesAudioFocus
        incoming.addListener(playerListener)
        updateWakeMode(incoming, incoming.currentMediaItem)
        manualQueueDirty = true
        bufferingWatch.reset()
        val session = mediaSession ?: error("MediaSession unavailable during AutoMix handoff")
        if (sessionDeck() !== incoming) attachDeck(session, incoming)
        // Publish both deck references together. After this point cleanup must
        // not throw, otherwise recovery could mistake the promoted deck for the
        // standby player and stop the song that is already audible.
        synchronized(autoMixStateLock) {
            player = incoming
            incomingPlayer = old
            mixDueInMs = Long.MAX_VALUE
            autoMixRetrySourceId = null
            autoMixRetryAfterRealtimeMs = 0L
            preparedMixSourceId = null
            preparedMixTargetId = null
            mixAnalysisJob?.cancel()
            mixAnalysisJob = null
            mixAnalysisSourceId = null
            mixAnalysisTargetId = null
            mixAnalysisTargetIndex = -1
            mixAnalysisSettings = null
            analyzedMixPlan = null
            mixStartedAt = 0L
            mixDurationMs = 0L
            mixOutgoingStartPositionMs = 0L
            mixIncomingStartPositionMs = 0L
            mixLastProgress = 0.0
        }
        runCatching { old.removeListener(playerListener) }
        runCatching { old.pause() }
        runCatching { old.stop() }
        runCatching { old.clearMediaItems() }
        runCatching { old.setAudioAttributes(audioAttributes, false) }
        runCatching { old.setHandleAudioBecomingNoisy(false) }
        runCatching { old.setPlaybackSpeed(1f) }
        runCatching { old.volume = 0f }
        runCatching {
            sleepingForOffload = false
            audioOffloadAllowed = null
            syncAudioOffloadPolicy(incoming)
            observeFavorite()
            MeloXAutoMixTransitionRuntime.masterVolume = null
            if (!mixLoop) MeloXAutoMixTransitionRuntime.handoff() else MeloXAutoMixTransitionRuntime.clear()
            runCatching {
                if (incoming.audioSessionId > 0) equalizerController.attach(incoming.audioSessionId)
                else equalizerController.release()
            }
            // The incoming item was prepared before the listener was attached.
            // Publish its metadata and restore the same observers as a normal skip.
            superLyricPublisher?.stop()
            superLyricPublisher = SuperLyricPublisher(incoming, serviceScope)
            snapshotLanQueue(incoming.currentTimeline)
            lanPlayback = buildLanPlayback(incoming)
            playerListener.onMediaItemTransition(incoming.currentMediaItem, if (mixLoop)
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT else Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            playerListener.onIsPlayingChanged(incoming.isPlaying)
            if (isXiaomiDevice) updateSuperIsland(incoming)
            refreshNotificationButtons()
        }.onFailure { Log.w(TAG, "Could not publish all crossfade metadata", it) }
        MeloXLanRuntime.onPlaybackUpdated()
    }

    private fun applyLocalArtworkMetadata(active: ExoPlayer) {
        val index = active.currentMediaItemIndex
        if (index !in 0 until active.mediaItemCount) return
        val item = active.getMediaItemAt(index)
        val songId = item.mediaId.toLongOrNull() ?: return
        val localArtwork = downloadStore.localArtworkUri(songId) ?: return
        if (item.mediaMetadata.artworkUri == localArtwork) return
        val localItem = item.buildUpon()
            .setMediaMetadata(
                item.mediaMetadata.buildUpon()
                    .setArtworkUri(localArtwork)
                    .build(),
            )
            .build()
        active.replaceMediaItem(index, localItem)
    }

    private fun skipToNextDownloaded(active: ExoPlayer): Boolean =
        skipToNextMatching(active) { item ->
            item.mediaId.toLongOrNull()?.let(downloadStore::contains) == true
        }

    /**
     * 向前（列表循环时允许回卷到队首）跳到第一首满足 [accept] 的曲目并立刻起播。
     * ⚠ **只向前，绝不回退到上一首。**
     */
    private fun skipToNextMatching(active: ExoPlayer, accept: (MediaItem) -> Boolean): Boolean {
        val current = active.currentMediaItemIndex
        if (current !in 0 until active.mediaItemCount) return false
        val forward = ((current + 1) until active.mediaItemCount).toList()
        val wrapped = if (active.repeatMode == Player.REPEAT_MODE_ALL) {
            (0 until current).toList()
        } else {
            emptyList()
        }
        val target = (forward + wrapped).firstOrNull { index -> accept(active.getMediaItemAt(index)) }
            ?: return false
        cancelPreparedMix()
        active.seekToDefaultPosition(target)
        if (active.playbackState == Player.STATE_IDLE) active.prepare()
        active.play()
        return true
    }

    /** 无音源专用：跳到**任意**下一首（单曲循环下不跳，否则会原地打转）。 */
    private fun skipForwardFromUnavailable(active: ExoPlayer): Boolean {
        // 单曲循环：Media3 眼里「下一首」就是自己 ⇒ 跳过去还是这首，只会无限打转。
        if (active.repeatMode == Player.REPEAT_MODE_ONE) return false
        // 整队都无音源 ⇒ 别再跳了，否则 error → skip → error 会一直转下去。
        // 连续跳过上限 = 队列长度（跳完一圈还没播起来，就说明确实一首都播不了）。
        if (unavailableSkipStreak >= active.mediaItemCount.coerceAtLeast(1)) {
            Log.w(TAG, "Skipped $unavailableSkipStreak unavailable items in a row; stop to avoid a loop")
            unavailableSkipStreak = 0
            return false
        }
        unavailableSkipStreak++
        return skipToNextMatching(active) { true }
    }

    private fun isUnavailableSourceError(error: PlaybackException): Boolean {
        var cursor: Throwable? = error
        var depth = 0
        while (cursor != null && depth++ < 8) {
            if (cursor is MeloXPlaybackUnavailableException) return true
            cursor = cursor.cause
        }
        return false
    }

    /**
     * 这首歌**真的出声了** —— 「播过一首歌」的唯一合法落库点。
     *
     * 播放历史（网易云 weblog）与自动缓存计数都只在这里写，不再写在
     * `onMediaItemTransition`：无音源的歌照样会触发 transition，却永远不会出声。
     * [startedSongId] 做去重，暂停/恢复、单曲循环重播都不会重复记。
     */
    private fun markSongActuallyPlayed(active: Player) {
        if (!active.isPlaying) return
        unavailableSkipStreak = 0
        val item = active.currentMediaItem ?: return
        val entry = item.mediaMetadata.extras?.getString(PlaybackCommands.QUEUE_ENTRY_ID_KEY) ?: item.mediaId
        if (entry != lastHistoryEntry) {
            lastHistoryEntry = entry
            PlaybackHistory.record(applicationContext, item)
        }
        // The legacy remote reporting API only accepts numeric NetEase IDs.
        val id = item.mediaId.toLongOrNull() ?: run {
            startedSongId = null
            return
        }
        if (id == startedSongId) return
        startedSongId = id
        // transition 漏设 / 顺序异常时兜住，保证 recordDuration 记到的是同一首。
        if (historySongId != id) historySongId = id
        playbackHistoryReporter.recordStart(id)
        downloadStore.recordPlayback(item)
        Log.d(TAG, "Playback actually started for mediaId=${item.mediaId}")
    }

    private fun hasPreparedMix(): Boolean = preparedMixSourceId != null || mixStartedAt > 0L

    private fun pauseAllAndCancelMix() {
        val outgoing = player
        val incoming = incomingPlayer
        runCatching { outgoing?.pause() }
        runCatching { incoming?.pause() }
        cancelPreparedMix()
    }

    private fun promoteIncomingSessionDuringMix(): Boolean {
        // "Next" while looping must still advance to the next queue entry.
        if (mixStartedAt <= 0L || mixLoop || !supportsAutoMix()) return false
        val active = player ?: return false
        val incoming = incomingPlayer ?: return false
        if (!incoming.isPlaying || incoming.currentMediaItem?.mediaId != preparedMixTargetId) return false
        return runCatching { completeAutoMix(active, incoming); true }.getOrElse { error ->
            Log.e(TAG, "AutoMix next: unable to finish transition", error)
            false
        }
    }

    private fun cancelPreparedMix(releaseStandby: Boolean = false) {
        synchronized(autoMixStateLock) {
            if (cancellingMix) return
            cancellingMix = true
        }
        try {
            handler.removeCallbacks(mixEnvelope)
            mixEqualizerEnvelope.release()
            mixAnalysisJob?.cancel()
            mixAnalysisJob = null
            mixAnalysisSourceId = null
            mixAnalysisTargetId = null
            mixAnalysisTargetIndex = -1
            mixAnalysisSettings = null
            analyzedMixPlan = null
            val active = player
            val incoming = incomingPlayer
            if (active != null && incoming != null && sessionDeck() === incoming) {
                runCatching { mediaSession?.let { attachDeck(it, active) } }
                    .onFailure { Log.e(TAG, "AutoMix cancellation could not restore outgoing session", it) }
            }
            synchronized(autoMixStateLock) {
                mixDueInMs = Long.MAX_VALUE
                MeloXAutoMixTransitionRuntime.masterVolume = null
                if (mixStartedAt > 0L && active != null) {
                    runCatching { active.volume = mixBaseVolume }
                    runCatching { active.playbackParameters = mixBaseParameters }
                }
                incomingPlayer?.run {
                    runCatching { removeListener(playerListener) }
                    runCatching { pause() }
                    runCatching { stop() }
                    runCatching { clearMediaItems() }
                    runCatching { volume = 0f }
                    runCatching { setPlaybackSpeed(1f) }
                    if (releaseStandby) runCatching { release() }
                }
                if (releaseStandby) incomingPlayer = null
                preparedMixSourceId = null
                preparedMixTargetId = null
                mixStartedAt = 0L
                mixDurationMs = 0L
                mixOutgoingStartPositionMs = 0L
                mixIncomingStartPositionMs = 0L
                mixLastProgress = 0.0
                MeloXAutoMixTransitionRuntime.clear()
                mixSettings = MeloXAutoMixSettings()
                mixPlan = MeloXAutoMixPlan(0L, 0L)
            }
        } finally {
            synchronized(autoMixStateLock) {
                cancellingMix = false
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        val pkg = controllerInfo.packageName
        val uid = controllerInfo.uid
        // External media controllers that are safe to hand the session to:
        //  - Self package (in-app UI)
        //  - Google Car / Bluetooth (universal media consumers)
        //  - System UI (lockscreen card, notification, quick settings)
        //  - vivo 原子随身听 (OriginOS walkman card, wear, system music panel)
        //  - Any process in the system uid range [1000, 2000)
        // Everything else is denied to avoid accidental cross-app leakage.
        val isSystemMediaController = pkg == "com.android.systemui" ||
            pkg == "com.android.bluetooth" ||
            pkg == "com.google.android.projection.gearhead"
        val isVivoSystem = pkg == "com.vivo.music" ||
            pkg == "com.vivo.wearmanager" ||
            pkg.startsWith("com.vivo.music") ||
            pkg.startsWith("com.vivo.atomic") ||
            pkg.startsWith("com.iqoo.music")
        // Trust the identity established by Android and Media3. Older vendor
        // controllers also need the system image and caller UID to match.
        val allowed = uid == android.os.Process.myUid() || controllerInfo.isTrusted ||
            uid in 1000 until 2000 || ((isSystemMediaController || isVivoSystem) &&
                runCatching {
                    @Suppress("DEPRECATION")
                    val app = packageManager.getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_SYSTEM_ONLY)
                    app.uid == uid
                }.getOrDefault(false))
        Log.d(TAG, "Controller connected: $pkg (uid=$uid, allowed=$allowed)")
        return mediaSession.takeIf { allowed }
    }

    override fun onDestroy() {
        clearFallbackNotice()
        queueRestoreFinished.value = false
        LocalLibraryRevision.activeFile = null
        if (isXiaomiDevice) runCatching { unregisterReceiver(islandControlsReceiver) }
        favoriteObservation?.cancel()
        fallbackPending = false
        OutputStatus.message.value = ""
        if (PlaybackCommands.qualitySession?.get() === mediaSession) PlaybackCommands.qualitySession = null
        MeloXSettingsPreferences.unregisterChangeListener(this, notificationPreferenceListener)
        MeloXPlaybackModePreferences.preferences(this).unregisterOnSharedPreferenceChangeListener(mixPreferenceListener)
        MeloXCastAudioTap.setStateChangeListener(null)
        if (screenStateReceiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            screenStateReceiverRegistered = false
        }
        com.lladlam.melox.usb.MeloXUsbAudioSession.release()
        // Remote sinks outlive a cancelled service scope; release them before
        // the local player disappears so their polling cannot target a dead session.
        runCatching { com.lladlam.melox.miplay.MiPlaySession.disconnect() }
        com.lladlam.melox.dlna.DlnaSession.releaseFromPlaybackService()
        MeloXLanRuntime.detach(this)
        handler.removeCallbacks(lanStateRunnable)
        cancelStallWatchdog()
        lanCastReceiver?.stop()
        lanCastReceiver = null
        com.lladlam.melox.core.autosync.AutoSyncPlaybackBridge.audioResolver = null
        com.lladlam.melox.core.autosync.AutoSyncPlaybackBridge.isCurrentTrack = { false }
        persistQueueIfEnabled(immediate = true)
        historySongId?.let { playbackHistoryReporter.recordDuration(it, elapsedMs = listenedTimeTracker.elapsedMs(SystemClock.elapsedRealtime())) }
        historySongId = null
        playbackHistoryReporter.close()
        handler.removeCallbacks(modeMonitor)
        handler.removeCallbacks(notificationArtworkRefresh)
        lyricsNotificationSource = null
        handler.removeCallbacks(sleepTimerRunnable)
        recommendationJob?.cancel()
        playlistAnalysisJob?.cancel()
        backgroundAnalysisJob?.cancel()
        smartQueueJob?.cancel()
        prefetchJob?.cancel()
        systemLyricsJob?.cancel()
        clearSuperIsland()
        if (isVivoDevice) VivoAtomicIslandBridge.clear(this)
        clearLyricsNotification()
        serviceScope.cancel()
        cancelPreparedMix(releaseStandby = true)
        equalizerController.release()
        autoMixAnalyzer.clear()
        MeloXAudioReactiveRuntime.clear()
        mediaSession?.release()
        mediaSession = null
        colorOsLyricsPublisher = null
        rearLyricsPublisher = null
        superLyricPublisher?.stop()
        superLyricPublisher = null
        player?.removeListener(playerListener)
        player?.release()
        player = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistQueueIfEnabled(immediate = true)
        if (MeloXSettingsPreferences.boolean(this, "playback_background_after_task", true)) {
            // Media3 retains an ongoing foreground session, and stops an idle one.
            if (playlistAnalysisJob?.isActive != true) super.onTaskRemoved(rootIntent)
        } else {
            PlaybackCommands.cancelPendingQueue()
            PlaybackCommands.releaseQueueController()
            if (hasPreparedMix()) pauseAllAndCancelMix()
            pauseAllPlayersAndStopSelf()
        }
        // Release the session and both players exactly once in onDestroy.
    }

    private var pendingQueueSave: Job? = null
    private var queueTouchedDuringRestore = false

    private fun MediaItem.localFileKey() = PlaybackTrackIdentity.decode(mediaId)
        ?.takeIf { it.sourceId.builtIn == MusicSource.Local }?.value

    private fun MediaItem.withLocalTags(record: LocalTrackRecord): MediaItem {
        val extras = mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()
        extras.remove(SYSTEM_ORIGINAL_TITLE_KEY)
        extras.remove(SYSTEM_ORIGINAL_ARTIST_KEY)
        extras.remove(SYSTEM_ORIGINAL_ALBUM_KEY)
        val tags = mediaMetadata.buildUpon().setTitle(record.title).setArtist(record.artist)
            .setAlbumTitle(record.album).setAlbumArtist(record.albumArtist).setGenre(record.genre)
            .setArtworkUri(record.artworkUri?.let(android.net.Uri::parse)).setExtras(extras).build()
        return buildUpon().setMediaMetadata(tags).build()
    }

    private fun persistQueueIfEnabled(immediate: Boolean = false) {
        val outstanding = pendingQueueSave?.isActive == true
        pendingQueueSave?.cancel()
        pendingQueueSave = null
        if (!MeloXSettingsPreferences.boolean(this, "playback_save_queue", true)) return
        val active = player ?: return
        if (active.mediaItemCount == 0) return
        if (immediate) {
            // An unchanged queue only needs a cursor update. Do not encode and commit the
            // entire playlist on the main thread when the activity/task disappears.
            if (outstanding) MeloXPlaybackQueueStore.save(this, active)
            else persistQueuePositionIfEnabled(active)
            return
        }
        pendingQueueSave = serviceScope.launch {
            delay(450L)
            if (player === active && active.mediaItemCount > 0 &&
                MeloXSettingsPreferences.boolean(this@MeloXPlaybackService, "playback_save_queue", true)) {
                MeloXPlaybackQueueStore.save(this@MeloXPlaybackService, active)
            }
        }
    }

    private fun persistQueuePositionIfEnabled(active: ExoPlayer) {
        if (!MeloXSettingsPreferences.boolean(this, "playback_save_queue", true)) return
        if (active.mediaItemCount == 0) return
        MeloXPlaybackQueueStore.savePosition(
            this,
            active.currentMediaItemIndex.coerceAtLeast(0),
            active.currentPosition.coerceAtLeast(0L),
            active.currentMediaItem?.mediaId ?: return,
        )
    }

    private fun restorePersistedQueue(active: ExoPlayer, saved: MeloXPersistedQueue) {
        if (!MeloXSettingsPreferences.boolean(this, "playback_save_queue", true)) return
        if (active.mediaItemCount > 0) return
        active.setMediaItems(saved.items, saved.index, saved.positionMs)
        active.prepare()
        active.pause()
        Log.i(TAG, "Restored persisted playback queue: ${saved.items.size} items, index=${saved.index}")
    }

    /**
     * Expose FAVORITE-family custom actions on the MediaSession so external
     * system controllers (vivo 原子随身听, Wear, lockscreen, Android Auto) can
     * discover a favorite action.
     *
     * We publish multiple ids in parallel because vivo's walkman spec is not
     * publicly documented; covering the AOSP convention, the legacy Google
     * Play Music convention, and a vivo-private fallback maximizes the odds
     * the panel recognizes the action on any given ROM revision.
     */
    private fun publishSystemFavoriteCustomActions() {
        runCatching {
            val session = mediaSession ?: return
            val liked = isCurrentFavorite()
            if (publishedFavorite == liked) return
            val icon = if (liked) R.drawable.ic_melox_notification_favorite else R.drawable.ic_melox_notification_favorite_outline
            val label = getString(if (liked) R.string.notification_action_unfavorite else R.string.notification_action_favorite)
            val buttons = listOf(
                CommandButton.Builder()
                    .setSessionCommand(SessionCommand(ACTION_CUSTOM_FAVORITE, Bundle()))
                    .setDisplayName(label)
                    .setIconResId(icon)
                    .build(),
                CommandButton.Builder()
                    .setSessionCommand(SessionCommand(ACTION_CUSTOM_GPM_FAVORITE, Bundle()))
                    .setDisplayName(label)
                    .setIconResId(icon)
                    .build(),
                // HyperOS 4 may only surface shuffle/repeat from the slot-based
                // custom layout. These are standard player commands, so the
                // session executes them without a custom handler.
                CommandButton.Builder()
                    .setPlayerCommand(Player.COMMAND_SET_SHUFFLE_MODE)
                    .setDisplayName("随机播放")
                    .setIconResId(android.R.drawable.ic_menu_sort_by_size)
                    .build(),
                CommandButton.Builder()
                    .setPlayerCommand(Player.COMMAND_SET_REPEAT_MODE)
                    .setDisplayName("循环模式")
                    .setIconResId(android.R.drawable.ic_menu_rotate)
                    .build(),
            )
            session.setCustomLayout(buttons)
            publishedFavorite = liked
            Log.i(TAG, "Published ${buttons.size} custom actions on MediaSession")
        }.onFailure { error ->
            Log.w(TAG, "Failed to publish system favorite custom actions", error)
        }
    }

    /**
     * Publishes the two user-selectable media buttons (left / right slot) on
     * the MediaSession. Settings → System lyrics lets the user pick between
     * play-mode cycling, favorite, floating lyrics, or no button.
     */
    private fun refreshNotificationButtons() {
        val session = mediaSession ?: return
        runCatching {
            notificationLeftAction = MeloXNotificationAction.fromPreference(
                MeloXSettingsPreferences.string(this, "notification_left_action", "").takeIf { it.isNotBlank() },
                MeloXNotificationAction.PlayMode,
            )
            notificationRightAction = MeloXNotificationAction.fromPreference(
                MeloXSettingsPreferences.string(this, "notification_right_action", "").takeIf { it.isNotBlank() },
                MeloXNotificationAction.Favorite,
            )
            val buttons = listOfNotNull(
                notificationButton(notificationLeftAction, left = true),
                notificationButton(notificationRightAction, left = false),
                if (colorOsLyricsPublisher?.translationAvailable() == true) {
                    colorOsTranslationButton(
                        getString(R.string.settings_floating_translation),
                        R.drawable.ic_melox_notification_floating_lyrics,
                    )
                } else null,
            )
            if (buttons != notificationButtons) {
                notificationButtons = buttons
                session.setMediaButtonPreferences(buttons)
                Log.i(TAG, "Updated notification buttons: left=$notificationLeftAction right=$notificationRightAction")
            }
        }.onFailure { error ->
            Log.w(TAG, "Failed to refresh notification buttons", error)
        }
    }

    private fun notificationButton(action: MeloXNotificationAction, left: Boolean): CommandButton? {
        val active = player ?: return null
        val (iconRes, labelRes) = when (action) {
            MeloXNotificationAction.None -> return null
            MeloXNotificationAction.PlayMode -> when {
                MeloXPlaybackModePreferences.shuffle(this) ->
                    R.drawable.ic_melox_notification_shuffle to R.string.notification_mode_shuffle
                active.repeatMode == Player.REPEAT_MODE_ONE ->
                    R.drawable.ic_melox_notification_repeat_one to R.string.notification_mode_repeat_one
                else ->
                    R.drawable.ic_melox_notification_repeat_all to R.string.notification_mode_repeat_all
            }
            MeloXNotificationAction.Favorite ->
                if (isCurrentFavorite()) {
                    R.drawable.ic_melox_notification_favorite to R.string.notification_action_unfavorite
                } else {
                    R.drawable.ic_melox_notification_favorite_outline to R.string.notification_action_favorite
                }
            MeloXNotificationAction.FloatingLyrics -> R.drawable.ic_melox_notification_floating_lyrics to R.string.notification_action_floating_lyrics
        }
        // ICON_UNDEFINED keeps controllers from substituting a predefined icon
        // for our custom glyph.
        return CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(iconRes)
            .setDisplayName(getString(labelRes))
            .setSessionCommand(
                SessionCommand(
                    if (left) ACTION_NOTIFICATION_LEFT else ACTION_NOTIFICATION_RIGHT,
                    Bundle.EMPTY,
                ),
            )
            .setSlots(
                if (left) CommandButton.SLOT_BACK_SECONDARY else CommandButton.SLOT_FORWARD_SECONDARY,
                CommandButton.SLOT_OVERFLOW,
            )
            .setEnabled(active.currentMediaItem != null)
            .build()
    }

    private fun handleNotificationAction(action: MeloXNotificationAction): ListenableFuture<SessionResult> = when (action) {
        MeloXNotificationAction.None -> Futures.immediateFuture(
            SessionResult(SessionError.ERROR_NOT_SUPPORTED),
        )
        MeloXNotificationAction.PlayMode -> {
            if (player?.currentMediaItem == null) {
                Futures.immediateFuture(SessionResult(SessionError.ERROR_INVALID_STATE))
            } else {
                switchPlayModeCycle()
                Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }
        MeloXNotificationAction.Favorite -> dispatchSystemFavorite()
        MeloXNotificationAction.FloatingLyrics -> {
            val success = player?.currentMediaItem != null && requestFloatingLyricsPip()
            Futures.immediateFuture(
                SessionResult(
                    if (success) SessionResult.RESULT_SUCCESS else SessionError.ERROR_INVALID_STATE,
                ),
            )
        }
    }

    /** Cycles 列表循环 → 单曲循环 → 随机播放 and never leaves the three states. */
    private fun switchPlayModeCycle() {
        val active = player ?: return
        when {
            MeloXPlaybackModePreferences.shuffle(this) -> {
                PlaybackCommands.setExplicitShuffle(this, active, false)
                active.repeatMode = Player.REPEAT_MODE_ALL
            }
            active.repeatMode == Player.REPEAT_MODE_ONE -> {
                active.repeatMode = Player.REPEAT_MODE_ALL
                PlaybackCommands.setExplicitShuffle(this, active, true)
            }
            else -> {
                active.repeatMode = Player.REPEAT_MODE_ONE
            }
        }
        refreshNotificationButtons()
    }

    /** Filled in by the floating-lyrics PiP implementation; returns false while unavailable. */
    private fun requestFloatingLyricsPip(): Boolean {
        return com.lladlam.melox.ui.player.MeloXFloatingLyricsPip.request(this)
    }

    private fun dispatchSystemFavorite(desired: Boolean? = null): ListenableFuture<SessionResult> {
        val mediaId = player?.currentMediaItem?.mediaId
            ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_INVALID_STATE))
        if (notificationFavoriteJobs[mediaId]?.isActive == true) {
            return Futures.immediateFuture(SessionResult(SessionError.INFO_CANCELLED))
        }
        val result = SettableFuture.create<SessionResult>()
        val job = serviceScope.launch {
            try {
                val code = toggleSystemFavorite(desired)
                if (code != SessionResult.RESULT_SUCCESS) {
                    MeloXPlaybackNotice.show(this@MeloXPlaybackService, getString(R.string.notification_favorite_unavailable))
                }
                result.set(SessionResult(code))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "System favorite failed", error)
                MeloXPlaybackNotice.show(this@MeloXPlaybackService, getString(R.string.notification_favorite_failed))
                result.set(SessionResult(SessionError.ERROR_UNKNOWN))
            }
        }
        notificationFavoriteJobs[mediaId] = job
        job.invokeOnCompletion {
            if (notificationFavoriteJobs[mediaId] === job) notificationFavoriteJobs.remove(mediaId)
            if (!result.isDone) result.set(SessionResult(SessionError.ERROR_INVALID_STATE))
        }
        return result
    }

    private suspend fun toggleSystemFavorite(desired: Boolean?): Int {
        val item = player?.currentMediaItem ?: return SessionError.ERROR_INVALID_STATE
        val id = PlaybackTrackIdentity.fromMediaItem(item) ?: return SessionError.ERROR_NOT_SUPPORTED
        val track = buildMusicTrackFromMediaItem(item, id)
        val target = desired ?: !(PlaybackFavorites.cached(applicationContext, track) ?: isCurrentFavorite())
        PlaybackFavorites.set(applicationContext, track, target)
        return SessionResult.RESULT_SUCCESS
    }

    private var observedMediaId: String? = null
    private var favoriteObservation: Job? = null
    private var favoriteValue: Boolean? = null
    private fun isCurrentFavorite(): Boolean =
        observedMediaId == player?.currentMediaItem?.mediaId && favoriteValue == true

    private fun observeFavorite() {
        val item = player?.currentMediaItem
        if (item?.mediaId == observedMediaId && favoriteObservation?.isActive == true) return
        favoriteObservation?.cancel()
        observedMediaId = item?.mediaId
        favoriteValue = null
        val id = PlaybackTrackIdentity.fromMediaItem(item)
        if (item == null || id == null) {
            publishSystemFavoriteCustomActions()
            refreshNotificationButtons()
            return
        }
        val track = buildMusicTrackFromMediaItem(item, id)
        favoriteObservation = serviceScope.launch {
            try {
                PlaybackFavorites.observe(applicationContext, track).collect { value ->
                    if (player?.currentMediaItem?.mediaId != item.mediaId) return@collect
                    favoriteValue = value
                    publishSystemFavoriteCustomActions()
                    refreshNotificationButtons()
                    player?.let(::updateSuperIsland)
                    publishRating(item.mediaId, value)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Log.w(TAG, "Favorite state unavailable", error)
            }
        }
    }

    private fun publishRating(mediaId: String, liked: Boolean?) {
        val active = player ?: return
        val item = active.currentMediaItem?.takeIf { it.mediaId == mediaId } ?: return
        val rating = liked?.let { androidx.media3.common.HeartRating(it) }
        val previous = item.mediaMetadata.extras
        val hasFlag = previous?.containsKey(PlaybackTrackIdentity.IsFavoriteExtra) == true
        if (item.mediaMetadata.userRating == rating && if (liked == null) !hasFlag
            else hasFlag && previous?.getBoolean(PlaybackTrackIdentity.IsFavoriteExtra) == liked) return
        fun rated(metadata: MediaMetadata) = metadata.buildUpon().setUserRating(rating)
            .setExtras(Bundle(metadata.extras ?: Bundle()).apply {
                if (liked == null) remove(PlaybackTrackIdentity.IsFavoriteExtra)
                else putBoolean(PlaybackTrackIdentity.IsFavoriteExtra, liked)
            }).build()
        // Lyric lines are built from the original metadata; keep the rating across line changes.
        active.replaceMediaItem(active.currentMediaItemIndex, item.buildUpon().setMediaMetadata(rated(item.mediaMetadata)).build())
    }

    private val islandControlsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val mediaId = intent.getStringExtra("mediaId") ?: return
            // Return from the PendingIntent broadcast before Media3 calls back into
            // the system. Validate the target at execution, including replayed taps.
            handler.post {
                val current = player ?: return@post
                if (current.currentMediaItem?.mediaId != mediaId) return@post
                when (intent.action) {
                    HyperOsFocusBridge.ACTION_ISLAND_TRANSPORT -> {
                        val command = intent.getStringExtra("command")
                        if (command == ACTION_TOGGLE_PLAYBACK) {
                            val desired = if (intent.hasExtra("play")) intent.getBooleanExtra("play", false) else null
                            if (!shouldApplyIslandPlayback(desired, current.playWhenReady, current.playbackState)) return@post
                        }
                        handleTransportAction(command)
                    }
                    HyperOsFocusBridge.ACTION_ISLAND_FAVORITE -> if (intent.hasExtra("desired")) {
                        dispatchSystemFavorite(intent.getBooleanExtra("desired", true))
                    }
                }
            }
        }
    }


    companion object {
        private var restoreFailed = false
        private val queueRestoreFinished = androidx.compose.runtime.mutableStateOf(false)
        internal val initialQueueReady: Boolean get() = queueRestoreFinished.value

        @androidx.annotation.MainThread
        internal fun canStartLaunchQueue(): Boolean {
            val player = PlaybackCommands.qualitySession?.get()?.player ?: return false
            return initialQueueReady && !restoreFailed && !PlaybackCommands.isQueuePending && player.mediaItemCount == 0 && !player.playWhenReady
        }

        const val ACTION_ANALYZE_PLAYLIST = "com.lladlam.melox.action.ANALYZE_PLAYLIST"
        const val ACTION_PREVIOUS = "com.lladlam.melox.action.PREVIOUS"
        const val ACTION_NEXT = "com.lladlam.melox.action.NEXT"
        const val ACTION_TOGGLE_PLAYBACK = "com.lladlam.melox.action.TOGGLE_PLAYBACK"
        const val EXTRA_ANALYSIS_SOURCE = "analysis_source"
        const val EXTRA_ANALYSIS_PLAYLIST_ID = "analysis_playlist_id"
        const val TAG = "MeloXPlayback"
        // Well-known custom action ids used by system music controllers.
        // android.media.action.FAVORITE is the AOSP convention; com.google
        // .android.music.FAVORITE is the legacy Google Play Music convention;
        // the vivo-private one is a defensive fallback because vivo's
        // 原子随身听 spec is not publicly documented.
        const val ACTION_CUSTOM_FAVORITE = "android.media.action.FAVORITE"
        const val ACTION_CUSTOM_LIKE = "android.media.action.LIKE"
        const val ACTION_NOTIFICATION_LEFT = "com.lladlam.melox.action.NOTIFICATION_LEFT"
        const val ACTION_NOTIFICATION_RIGHT = "com.lladlam.melox.action.NOTIFICATION_RIGHT"
        const val ACTION_CUSTOM_GPM_FAVORITE = "com.google.android.music.FAVORITE"
        const val ACTION_CUSTOM_VIVO_FAVORITE = "com.vivo.media.action.FAVORITE"
        const val AUTOPLAY_PRELOAD_MS = 60_000L
        const val AUTOPLAY_RETRY_MS = 15_000L
        const val PREFETCH_TRACK_COUNT = 3
        const val PLAYBACK_MAINTENANCE_INTERVAL_MS = 2_000L
        const val QUEUE_POSITION_PERSIST_INTERVAL_MS = 15_000L
        const val AUTOMIX_MONITOR_INTERVAL_MS = 100L
        const val AUTOMIX_ENVELOPE_INTERVAL_MS = 20L
        const val AUTOMIX_FAILURE_COOLDOWN_MS = 30_000L
        const val SMART_QUEUE_ANALYSIS_CONCURRENCY = 2

        /** 滚动预分析窗口：只保证播放位置往后这么多首以内的候选有分析结果。 */
        const val SMART_QUEUE_ANALYSIS_WINDOW = 6
        const val ANALYSIS_WINDOW_MS = 30_000L
        const val ACTIVE_MONITOR_INTERVAL_MS = 250L
        const val PAUSED_MONITOR_INTERVAL_MS = 1_000L
        const val IDLE_MONITOR_INTERVAL_MS = 2_000L
        const val SETTINGS_SNAPSHOT_INTERVAL_MS = 1_000L
        const val SLEEP_TIMER_END_KEY = "playback_sleep_timer_end_epoch_ms"
        const val SYSTEM_ORIGINAL_TITLE_KEY = "melox.system.original_title"
        const val SYSTEM_ORIGINAL_ARTIST_KEY = "melox.system.original_artist"
        const val SYSTEM_ORIGINAL_ALBUM_KEY = "melox.system.original_album"
        const val LYRICS_NOTIFICATION_CHANNEL = "melox_lyrics"
        const val LYRICS_NOTIFICATION_ID = 1702
        const val ANALYSIS_NOTIFICATION_CHANNEL = "melox_analysis"
        const val ANALYSIS_NOTIFICATION_ID = 1004
        const val STALL_WATCHDOG_INTERVAL_MS = 2_000L
        const val STALL_BUFFERING_TIMEOUT_MS = 12_000L
        const val STALL_FROZEN_PLAYING_TIMEOUT_MS = 6_000L
        const val MAX_STALL_RECOVERIES_PER_TRACK = 2
    }
}

internal fun shouldApplyIslandPlayback(desired: Boolean?, playWhenReady: Boolean, state: Int): Boolean {
    val playing = playWhenReady && state != Player.STATE_IDLE && state != Player.STATE_ENDED
    return desired != null && desired != playing
}

internal fun shouldClearLegacySystemLyrics(mediaId: String?): Boolean =
    mediaId.isNullOrBlank() || PlaybackTrackIdentity.decode(mediaId) == null

internal fun shouldResumeEndedAutoplay(playbackState: Int, hasNextMediaItem: Boolean): Boolean =
    playbackState == Player.STATE_ENDED && hasNextMediaItem

internal fun selectNeteaseAutoplaySeed(
    title: String,
    artist: String,
    durationMs: Long,
    candidates: List<SearchSong>,
): Long? {
    val titleKey = normalizeAutoplayMetadata(title)
    val artistKeys = autoplayArtistKeys(artist)
    return candidates.asSequence()
        .filter { normalizeAutoplayMetadata(it.name) == titleKey }
        .filter { candidate ->
            val candidateArtists = autoplayArtistKeys(candidate.artists)
            artistKeys.isEmpty() || candidateArtists.any(artistKeys::contains)
        }
        .filter { candidate ->
            durationMs <= 0L || candidate.durationMs > 0L &&
                kotlin.math.abs(durationMs - candidate.durationMs) <= 3_000L
        }
        .maxByOrNull { candidate ->
            val candidateArtists = autoplayArtistKeys(candidate.artists)
            (if (candidateArtists == artistKeys) 100 else 50) -
                (if (durationMs > 0L) kotlin.math.abs(durationMs - candidate.durationMs) / 1_000L else 0L).toInt()
        }
        ?.id
}

private fun normalizeAutoplayMetadata(value: String): String = value.lowercase()
    .replace(Regex("[^\\p{L}\\p{N}]"), "")

private fun autoplayArtistKeys(value: String): Set<String> = value
    .split(Regex("\\s*(?:/|、|,|，|&|;|；)\\s*"))
    .map(::normalizeAutoplayMetadata)
    .filter(String::isNotBlank)
    .toSet()
