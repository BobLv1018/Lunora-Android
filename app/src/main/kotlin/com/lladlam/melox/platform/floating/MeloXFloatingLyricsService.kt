package com.lladlam.melox.platform.floating

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Build
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import com.lladlam.melox.core.lyrics.LyricHighlightStrategy
import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.core.lyrics.withPseudoTiming
import com.lladlam.melox.core.provider.bilibili.BilibiliLyricOffsetStore
import com.lladlam.melox.ui.player.songTimingKey
import com.lladlam.melox.ui.player.isBilibiliMediaId
import com.lladlam.melox.ui.player.playbackLyricAdvanceMs
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.lladlam.melox.MainActivity
import com.lladlam.melox.R
import com.lladlam.melox.core.lyrics.LyricTimelineProcessor
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.playback.MeloXPlaybackService
import com.lladlam.melox.playback.PlaybackTrackIdentity
import com.lladlam.melox.playback.ProviderPlaybackRuntime
import com.lladlam.melox.ui.player.MeloXProviderLyricsLoader
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.lladlam.melox.ui.settings.MeloXSecondaryLyricMode
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** System overlay renderer used while another app is in the foreground. */
class MeloXFloatingLyricsService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { handler.post(it) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var windowManager: WindowManager? = null
    private var overlay: View? = null
    private var primaryText: TextView? = null
    private var secondaryText: TextView? = null
    private var lyrics: LyricsDocument? = null
    private var lyricsMediaId: String? = null
    private var lyricsJob: Job? = null
    private var trackOffset by mutableStateOf<androidx.compose.runtime.State<Int>?>(null)
    private var bilibili = false
    private var timed = false
    private var reconnectMs = 500L
    private var disposed = false

    private fun reschedule() {
        handler.removeCallbacks(ticker)
        if (!disposed && !pipVisible.value && lyrics != null) handler.post(ticker)
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            loadLyrics(mediaItem)
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            reschedule()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) = reschedule()

        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) = reschedule()
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (disposed || pipVisible.value) return
            updateText()?.let { handler.postDelayed(this, it) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            stopSelf()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        try {
            createNotificationChannel()
            startForeground(NOTIFICATION_ID, buildNotification())
            MeloXSettingsPreferences.initialize(this)
            createOverlay()
            overlayActive = true
            connectPlayer()
            scope.launch {
                pipVisible.collect { visible ->
                    overlay?.visibility = if (visible) View.GONE else View.VISIBLE
                    reschedule()
                }
            }
            scope.launch {
                var initial = true
                snapshotFlow {
                    Triple(com.lladlam.melox.ui.player.SongLyricChoices.revision,
                        MeloXSettingsRuntime.automaticLyricSelectionEnabled, MeloXSettingsRuntime.lyricLookup)
                }.collect {
                    if (!initial) {
                        clearLyrics()
                        loadLyrics(controller?.currentMediaItem)
                    }
                    initial = false
                }
            }
            scope.launch {
                snapshotFlow {
                    with(MeloXSettingsRuntime) {
                        listOf(trackOffset?.value, lyricAdvanceMs, lyricAdvanceAppliesToWordByWord,
                            lyricWordByWordEnabled, floatingSecondaryMode, showLyricTranslation, showLyricRomanization)
                    }
                }.collect { reschedule() }
            }
        } catch (error: RuntimeException) {
            android.util.Log.w("FloatingLyrics", "Unable to attach the desktop lyric window", error)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            MeloXSettingsPreferences.setBoolean(this, "floating_lyrics_enabled", false)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun scheduleReconnect() {
        if (disposed) return
        handler.postDelayed({ connectPlayer() }, reconnectMs)
        reconnectMs = (reconnectMs * 2).coerceAtMost(15_000L)
    }

    private fun connectPlayer() {
        if (disposed || controllerFuture != null || controller != null) return
        val future = try {
            MediaController.Builder(
                this, SessionToken(this, ComponentName(this, MeloXPlaybackService::class.java)),
            ).setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (controller !== this@MeloXFloatingLyricsService.controller) return
                    this@MeloXFloatingLyricsService.controller = null
                    clearLyrics()
                    scheduleReconnect()
                }
            }).buildAsync()
        } catch (_: RuntimeException) {
            scheduleReconnect()
            return
        }
        controllerFuture = future
        future.addListener({
            if (controllerFuture !== future || disposed) return@addListener
            controllerFuture = null
            val player = runCatching { future.get() }.getOrNull()
            if (player?.isConnected != true) {
                MediaController.releaseFuture(future)
                scheduleReconnect()
                return@addListener
            }
            reconnectMs = 500L
            controller = player
            player.addListener(listener)
            loadLyrics(player.currentMediaItem)
        }, mainExecutor)
    }

    private fun loadLyrics(item: androidx.media3.common.MediaItem?) {
        val mediaId = item?.mediaId?.takeIf(String::isNotBlank)
        if (shouldClearLegacyNeteaseLyrics(mediaId)) {
            clearLyrics()
            return
        }
        if (mediaId == null || (lyricsMediaId == mediaId && (lyrics != null || lyricsJob?.isActive == true))) return
        lyricsMediaId = mediaId
        lyrics = null
        handler.removeCallbacks(ticker)
        trackOffset = PlaybackTrackIdentity.decode(mediaId)?.songTimingKey()?.let { BilibiliLyricOffsetStore.state(this, it) }
        bilibili = isBilibiliMediaId(mediaId)
        primaryText?.text = getString(R.string.floating_lyrics_loading)
        secondaryText?.text = ""
        lyricsJob?.cancel()
        val metadata = item.mediaMetadata
        val durationMs = metadata.durationMs?.takeIf { it > 0L }
            ?: controller?.duration?.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0L }
            ?: 0L
        lyricsJob = scope.launch {
            // Shares the in-app provider matching/cache, so every music source
            // gets the same lyrics instead of only NetEase IDs.
            val document = try {
                ProviderPlaybackRuntime.initialize(this@MeloXFloatingLyricsService)
                MeloXProviderLyricsLoader.load(
                    context = this@MeloXFloatingLyricsService,
                    mediaId = mediaId,
                    title = metadata.title?.toString().orEmpty(),
                    artist = metadata.artist?.toString().orEmpty(),
                    album = metadata.albumTitle?.toString().orEmpty(),
                    artworkUrl = metadata.artworkUri?.toString(),
                    durationMs = durationMs,
                    qqMetadata = PlaybackTrackIdentity.qqMetadata(item),
                ).let { if (MeloXSettingsRuntime.lyricPseudoTimingEnabled) it.withPseudoTiming() else it }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (disposed || lyricsMediaId != mediaId) return@launch
            lyrics = document?.takeIf { it.lines.isNotEmpty() }
            timed = document?.lines?.any { line ->
                line.syllables.isNotEmpty() || line.accompaniment.any { it.syllables.isNotEmpty() }
            } == true
            if (lyrics == null) primaryText?.text = metadata.title?.toString().orEmpty()
            reschedule()
        }
    }

    private fun clearLyrics() {
        lyricsJob?.cancel()
        lyricsJob = null
        lyricsMediaId = null
        lyrics = null
        handler.removeCallbacks(ticker)
        trackOffset = null
        primaryText?.text = ""
        secondaryText?.text = ""
    }

    private fun updateText(): Long? {
        val player = controller ?: return null
        val document = lyrics ?: return null
        val advance = playbackLyricAdvanceMs(
            MeloXSettingsRuntime.lyricAdvanceMs, trackOffset?.value ?: 0,
            timed && MeloXSettingsRuntime.lyricWordByWordEnabled,
            MeloXSettingsRuntime.lyricAdvanceAppliesToWordByWord, bilibili,
        )
        val position = player.currentPosition + advance
        val cue = floatingCue(document, position, player.isPlaying, player.playbackParameters.speed)
        val line = document.lines.getOrNull(cue.index)
        val primary = line?.text ?: player.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty()
        val secondary = floatingSecondaryText(line, document.lines.getOrNull(cue.index + 1)?.text)
        if (primaryText?.text != primary) primaryText?.text = primary
        if (secondaryText?.text != secondary) {
            secondaryText?.text = secondary
            secondaryText?.visibility = if (secondary.isBlank()) View.GONE else View.VISIBLE
        }
        return cue.waitMs
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private fun createOverlay() {
        val manager = getSystemService(WindowManager::class.java)
        windowManager = manager
        val density = resources.displayMetrics.density
        val highContrast = MeloXSettingsPreferences.boolean(this, "floating_lyrics_high_contrast", true)
        val fontSize = MeloXSettingsPreferences.int(this, "floating_lyrics_font_size", 18).coerceIn(14, 28)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding((18 * density).toInt(), (10 * density).toInt(), (18 * density).toInt(), (10 * density).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (highContrast) Color.argb(205, 12, 12, 16) else Color.argb(125, 18, 18, 22))
                cornerRadius = 22 * density
                setStroke((1 * density).toInt(), Color.argb(75, 255, 255, 255))
            }
        }
        primaryText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = fontSize.toFloat()
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            text = getString(R.string.floating_lyrics_title)
        }
        secondaryText = TextView(this).apply {
            setTextColor(Color.argb(150, 255, 255, 255))
            textSize = (fontSize * .68f).coerceAtLeast(10f)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        container.addView(primaryText, LinearLayout.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT))
        container.addView(secondaryText, LinearLayout.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply { topMargin = (3 * density).toInt() })
        val params = WindowManager.LayoutParams(
            (330 * density).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (18 * density).toInt()
            y = (110 * density).toInt()
        }
        constrainToScreen(container, params)
        makeDraggable(container, params)
        manager.addView(container, params)
        overlay = container
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val view = overlay ?: return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        constrainToScreen(view, params)
    }

    private fun constrainToScreen(view: View, params: WindowManager.LayoutParams) {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val margin = (8 * metrics.density).toInt().coerceAtMost(width / 4)
        params.width = minOf((330 * metrics.density).toInt(), width - 2 * margin).coerceAtLeast(1)
        params.x = params.x.coerceIn(margin, (width - params.width - margin).coerceAtLeast(margin))
        params.y = params.y.coerceIn(0, (height - maxOf(view.height, (56 * metrics.density).toInt())).coerceAtLeast(0))
        if (view.isAttachedToWindow) {
            try {
                windowManager?.updateViewLayout(view, params)
            } catch (_: RuntimeException) {
                stopSelf()
            }
        }
    }

    private fun makeDraggable(view: View, params: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    params.x = startX + if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) -dx else dx
                    params.y = startY + (event.rawY - touchY).toInt()
                    constrainToScreen(view, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.performClick()
                    true
                }
                else -> false
            }
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private fun createNotificationChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.floating_lyrics_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    private fun buildNotification(): android.app.Notification {
        val open = PendingIntent.getActivity(
            this,
            1801,
            Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_NOW_PLAYING
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1802,
            Intent(this, MeloXFloatingLyricsService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.floating_lyrics_title))
            .setContentText(getString(R.string.floating_lyrics_showing))
            .setContentIntent(open)
            .addAction(0, getString(R.string.floating_lyrics_stop), stop)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    override fun onDestroy() {
        disposed = true
        overlayActive = false
        handler.removeCallbacksAndMessages(null)
        lyricsJob?.cancel()
        val pending = controllerFuture
        controllerFuture = null
        pending?.let(MediaController::releaseFuture)
        val bound = controller
        controller = null
        bound?.removeListener(listener)
        bound?.release()
        overlay?.let { runCatching { windowManager?.removeView(it) } }
        overlay = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        internal var overlayActive by mutableStateOf(false)
            private set
        internal val pipVisible = kotlinx.coroutines.flow.MutableStateFlow(false)
        const val CHANNEL_ID = "melox_floating_lyrics"
        const val NOTIFICATION_ID = 1800
        const val ACTION_STOP = "com.lladlam.melox.action.STOP_FLOATING_LYRICS"
    }
}

internal data class FloatingCue(val index: Int, val waitMs: Long?)

internal fun floatingCue(document: LyricsDocument, position: Long, playing: Boolean, speed: Float): FloatingCue {
    if (document.isUnsynchronized) return FloatingCue(if (document.lines.isEmpty()) -1 else 0, null)
    val index = document.highlightedIndex(position, LyricHighlightStrategy.FirstSyllableOrLineStart) ?: -1
    if (!playing) return FloatingCue(index, null)
    val next = LyricTimelineProcessor.nextVocalBoundary(document, position)
    val wait = next?.let { ((it - position) / speed.coerceAtLeast(.1f)).toLong().coerceIn(16L, 500L) }
    return FloatingCue(index, wait)
}

internal fun floatingSecondaryText(line: LyricLine?, next: String?): String {
    line ?: return ""
    val translation = line.translation.orEmpty()
    val romanization = line.romanization.orEmpty()
    return when (MeloXSettingsRuntime.floatingSecondaryMode) {
        MeloXSecondaryLyricMode.Translation -> translation
        MeloXSecondaryLyricMode.Romanization -> romanization
        MeloXSecondaryLyricMode.NextLine -> next.orEmpty()
        MeloXSecondaryLyricMode.Hidden -> ""
        MeloXSecondaryLyricMode.Auto -> when {
            MeloXSettingsRuntime.showLyricTranslation && translation.isNotBlank() -> translation
            MeloXSettingsRuntime.showLyricRomanization && romanization.isNotBlank() -> romanization
            else -> next.orEmpty()
        }
    }
}

internal fun shouldClearLegacyNeteaseLyrics(mediaId: String?): Boolean =
    mediaId.isNullOrBlank() || PlaybackTrackIdentity.decode(mediaId) == null
