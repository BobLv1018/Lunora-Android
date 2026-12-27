package com.lladlam.melox.platform.xiaomi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.graphics.drawable.Icon
import android.provider.Settings
import android.util.Log
import com.lladlam.melox.BuildConfig
import com.lladlam.melox.R
import com.lladlam.melox.playback.MeloXPlaybackService
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.xzakota.hyper.notification.focus.model.ActionInfo
import com.xzakota.hyper.notification.focus.FocusNotification
import com.xzakota.hyper.notification.island.model.BigIslandArea
import com.xzakota.hyper.notification.island.model.TextInfo

/**
 * Xiaomi HyperOS Focus / Super Island lyric integration.
 *
 * The Focus V3 payload shape is adapted from Kifranei/Halcyon (Apache-2.0),
 * then reduced to MeloX's provider-neutral playback metadata and lyric stream.
 * A dedicated HIGH-importance, silent notification channel is intentionally used:
 * Android cannot promote the existing LOW lyric channel after it has been created,
 * while HyperOS requires a Focus-capable channel for Super Island rendering.
 */
object HyperOsFocusBridge {
    private const val FOCUS_PROTOCOL_SETTING = "notification_focus_protocol"
    internal const val SUPER_ISLAND_CHANNEL = "melox_super_island_lyrics_v1"

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var pendingCheck: Runnable? = null

    @Volatile
    private var unavailableForSession = false

    enum class Protocol(val version: Int) {
        Unsupported(0), HyperOs1(1), HyperOs2(2), HyperOs3(3),
    }

    internal fun isXiaomi(manufacturer: String = Build.MANUFACTURER.orEmpty()): Boolean =
        manufacturer.equals("Xiaomi", true) || manufacturer.equals("Redmi", true) ||
            manufacturer.equals("POCO", true) || manufacturer.equals("BlackShark", true)

    fun protocol(context: Context): Protocol {
        val version = runCatching {
            Settings.System.getInt(context.contentResolver, FOCUS_PROTOCOL_SETTING, 0)
        }.getOrDefault(0)
        return Protocol.entries.firstOrNull { it.version == version } ?: Protocol.Unsupported
    }

    @androidx.annotation.ChecksSdkIntAtLeast(api = Build.VERSION_CODES.O_MR1)
    fun supportsSuperIsland(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 &&
            isXiaomi() && !unavailableForSession && protocol(context) == Protocol.HyperOs3

    @androidx.annotation.ChecksSdkIntAtLeast(api = Build.VERSION_CODES.O_MR1)
    private fun isEnabled(context: Context): Boolean =
        MeloXSettingsPreferences.boolean(context, "hyperos_super_island_enabled", false) &&
            supportsSuperIsland(context) &&
            com.lladlam.melox.playback.LyricNotificationAccess.canPost(context, SUPER_ISLAND_CHANNEL)

    // Vendor SDK linkage and ROM service failures must not escape into startup/playback.
    private inline fun optionalIntegration(block: () -> Unit) {
        try {
            block()
        } catch (error: RuntimeException) {
            Log.w("MeloXSuperIsland", "Super Island operation failed", error)
        } catch (error: LinkageError) {
            unavailableForSession = true
            Log.w("MeloXSuperIsland", "Super Island SDK is unavailable on this device", error)
        }
    }

    /** Publish a dedicated Focus card independently of the ordinary lyric notification. */
    fun publish(
        context: Context,
        lyric: String,
        nextLyric: String,
        songTitle: String,
        artist: String,
        positionMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        openPlayer: PendingIntent?,
        mediaId: String,
        favorite: Boolean,
    ) {
        cancelPendingCheck()
        if (!isEnabled(context)) return
        optionalIntegration {
            publishPayload(context, lyric, nextLyric, songTitle, artist, positionMs, durationMs, isPlaying, openPlayer, mediaId, favorite)
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O_MR1)
    private fun publishPayload(
        context: Context,
        lyric: String,
        nextLyric: String,
        songTitle: String,
        artist: String,
        positionMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        openPlayer: PendingIntent?,
        mediaId: String,
        favorite: Boolean,
    ) {
        val text = lyric.trim().ifBlank {
            // 纯音乐/歌词还没加载出来时，用歌曲信息顶替，保证超级岛能上岛，
            // 而不是直接清掉（用户报「播放歌曲时无法上小米超级岛」）。
            songLabel(songTitle, artist).ifBlank { "♪" }
        }

        val progress = if (durationMs > 0L) {
            ((positionMs.coerceIn(0L, durationMs) * 100L) / durationMs)
                .toInt()
                .coerceIn(0, 100)
        } else {
            0
        }
        val appContext = context.applicationContext
        ensureSuperIslandChannel(appContext)

        val controls = islandControls(isPlaying, favorite).map { control ->
            val icon = Icon.createWithResource(appContext, control.icon)
            val intent = if (control.command == ACTION_ISLAND_FAVORITE) {
                // A delayed click on the old card must never affect the new song.
                val request = Intent(ACTION_ISLAND_FAVORITE).setPackage(appContext.packageName)
                    .putExtra("mediaId", mediaId).putExtra("desired", !favorite)
                PendingIntent.getBroadcast(appContext, 31 * mediaId.hashCode() + control.requestCode, request,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            } else islandTransportPendingIntent(appContext, control, mediaId)
            control to Notification.Action.Builder(icon, control.title, intent).build()
        }
        val focusExtras = FocusNotification.buildV3 {
            // HyperOS reads the expanded card from param_v2.actions and resolves
            // each key in miui.focus.actions, separately from Notification.actions.
            actions = controls.mapTo(arrayListOf()) { (control, button) ->
                val key = createAction(control.key, button)
                ActionInfo().apply {
                    type = 0
                    action = key
                    // Let the expanded card close before replacing its transport state.
                    clickWithCollapse = control.command == MeloXPlaybackService.ACTION_TOGGLE_PLAYBACK
                }
            }
            business = "lyric_display"
            isShowNotification = true
            enableFloat = false
            updatable = true
            islandFirstFloat = false
            aodTitle = text.take(20).ifBlank { "♪" }
            ticker = text

            chatInfo {
                title = text
                content = songLabel(songTitle, artist)
                appIconPkg = appContext.packageName
            }

            progressInfo {
                this.progress = progress
                colorProgress = "#FF757575"
                colorProgressEnd = "#FF757575"
            }

            island {
                islandProperty = 1
                bigIslandArea {
                    applyMeloXLyric(
                        lyric = text,
                        nextLyric = nextLyric,
                    )
                }
                smallIslandArea {
                    combinePicInfo {
                        progressInfo {
                            this.progress = progress
                            colorReach = "#FF757575"
                            colorUnReach = "#333333"
                        }
                    }
                }
            }
        }

        val notification = Notification.Builder(appContext, SUPER_ISLAND_CHANNEL)
            .setSmallIcon(R.drawable.rear_ic_play)
            .setContentIntent(openPlayer)
            .setContentTitle(text)
            .setContentText(songLabel(songTitle, artist))
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            // Dismissal is controlled by the player's pause preference, including its grace period.
            .setOngoing(true)
            .addExtras(focusExtras)
            // Focus resolves the actions from its own bundle. MediaSession already
            // provides the ordinary transport controls on the system media card.
            .build()

        // Dispatch is asynchronous. A rejected first start must not leave a track without
        // lyrics waiting indefinitely for another line. Retry only the latest playing card.
        if (isPlaying) {
            val check = Runnable {
                pendingCheck = null
                optionalIntegration {
                    if (isEnabled(appContext) && !XiaomiSuperIslandLyricService.accepted(notification)) {
                        XiaomiSuperIslandLyricService.publish(appContext, notification)
                    }
                }
            }
            pendingCheck = check
            mainHandler.postDelayed(check, 2_500L)
        }
        XiaomiSuperIslandLyricService.publish(appContext, notification)
    }

    internal fun cancelPendingCheck() {
        pendingCheck?.let { mainHandler.removeCallbacks(it) }
        pendingCheck = null
    }

    fun clearSuperIsland(context: Context) {
        cancelPendingCheck()
        optionalIntegration { XiaomiSuperIslandLyricService.stop(context.applicationContext) }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private fun ensureSuperIslandChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(SUPER_ISLAND_CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                SUPER_ISLAND_CHANNEL,
                "HyperOS 岛歌词",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "在 HyperOS 超级岛显示当前歌词"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    private fun BigIslandArea.applyMeloXLyric(
        lyric: String,
        nextLyric: String,
    ) {
        val left = lyric.take(42).ifBlank { "♪" }
        val right = nextLyric.trim().take(42).ifBlank { left }
        imageTextInfoLeft {
            type = 1
            textInfo {
                title = left
                showHighlightColor = false
                narrowFont = false
            }
        }
        textInfo = TextInfo().apply {
            title = right
            showHighlightColor = false
            narrowFont = false
        }
    }

    private fun songLabel(songTitle: String, artist: String): String =
        listOf(songTitle.trim(), artist.trim())
            .filter(String::isNotBlank)
            .joinToString(" · ")
            .ifBlank { "Lunora" }

    internal const val ACTION_ISLAND_FAVORITE = "${BuildConfig.APPLICATION_ID}.action.ISLAND_FAVORITE"
    internal const val ACTION_ISLAND_TRANSPORT = "${BuildConfig.APPLICATION_ID}.action.ISLAND_TRANSPORT"

    internal enum class Control(val key: String, val title: String, val icon: Int, val command: String, val requestCode: Int) {
        Previous("miui.focus.action_previous", "上一曲", R.drawable.rear_ic_prev, MeloXPlaybackService.ACTION_PREVIOUS, 11),
        Play("miui.focus.action_play_pause", "播放", R.drawable.rear_ic_play, MeloXPlaybackService.ACTION_TOGGLE_PLAYBACK, 12),
        Pause("miui.focus.action_play_pause", "暂停", R.drawable.rear_ic_pause, MeloXPlaybackService.ACTION_TOGGLE_PLAYBACK, 12),
        Next("miui.focus.action_next", "下一曲", R.drawable.rear_ic_next, MeloXPlaybackService.ACTION_NEXT, 13),
        Like("miui.focus.action_favorite", "收藏", R.drawable.ic_melox_notification_favorite_outline, ACTION_ISLAND_FAVORITE, 14),
        Unlike("miui.focus.action_unfavorite", "取消收藏", R.drawable.ic_melox_notification_favorite, ACTION_ISLAND_FAVORITE, 15),
    }

    internal fun islandControls(isPlaying: Boolean): List<Control> =
        listOf(Control.Previous, if (isPlaying) Control.Pause else Control.Play, Control.Next)

    internal fun islandControls(isPlaying: Boolean, favorite: Boolean): List<Control> =
        islandControls(isPlaying) + if (favorite) Control.Unlike else Control.Like

    /** 直达播放服务的媒体动作意图：上一首 / 播放暂停 / 下一首（与通知栏按钮同一条处理链）。 */
    private fun islandTransportPendingIntent(context: Context, control: Control, mediaId: String): PendingIntent {
        val intent = Intent(ACTION_ISLAND_TRANSPORT).setPackage(context.packageName)
            .putExtra("mediaId", mediaId)
            .putExtra("command", control.command)
            .putExtra("play", control == Control.Play)
        // Keep one UI slot, but never rewrite a previously sent pause into a play.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) intent.identifier = "${control.name}:$mediaId"
        return PendingIntent.getBroadcast(
            context,
            31 * mediaId.hashCode() + control.ordinal,
            intent,
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
