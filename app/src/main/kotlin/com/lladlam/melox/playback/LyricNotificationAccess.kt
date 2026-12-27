package com.lladlam.melox.playback

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Only the supplementary lyric cards are gated here. A media session has its
 * own notification rules and must remain controllable when these are denied.
 * Channel lookups cross Binder. Keep them out of the 250 ms monitor loop.
 */
internal class LyricNotificationAccess(private val probe: () -> Boolean) {
    private var lastCheck: Long? = null
    private var permitted = false

    fun allowed(requested: Boolean, now: Long = SystemClock.elapsedRealtime()): Boolean {
        if (!requested) {
            invalidate()
            return false
        }
        if (lastCheck?.let { now - it in 0L until RECHECK_MS } == true) return permitted
        permitted = probe()
        lastCheck = now
        return permitted
    }

    fun invalidate() {
        lastCheck = null
        permitted = false
    }

    // A permission can change between the probe and notify(). Back off until
    // the next check rather than retrying for every word or artwork update.
    fun unavailable(now: Long = SystemClock.elapsedRealtime()) {
        lastCheck = now
        permitted = false
    }

    companion object {
        private const val RECHECK_MS = 15_000L

        fun canPost(context: Context, channelId: String): Boolean {
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                ) return false
                val manager = context.getSystemService(NotificationManager::class.java) ?: return false
                manager.areNotificationsEnabled() &&
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                        manager.getNotificationChannel(channelId)?.importance != NotificationManager.IMPORTANCE_NONE)
            } catch (error: RuntimeException) {
                Log.w("LunoraLyrics", "Cannot query notification settings", error)
                false
            }
        }
    }
}
