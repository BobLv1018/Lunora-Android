package com.lladlam.melox.playback

import android.content.Context
import android.content.Intent
import com.lladlam.melox.BuildConfig
import java.util.UUID

/**
 * Media3 must remain discoverable by system controllers. The UI also sends a
 * few private intents (PiP actions and a playlist-analysis request). Those may
 * only come from the current app process, which owns the active playback UI.
 * Discard obsolete shortcuts after a process restart. Media buttons and the
 * public session use their own Android/Media3 path, never this marker.
 */
internal object PlaybackUiCommand {
    private const val SESSION = "${BuildConfig.APPLICATION_ID}.extra.UI_SESSION"
    private const val DESIRED = "${BuildConfig.APPLICATION_ID}.extra.REQUESTED_PLAYBACK"
    private val session by lazy { UUID.randomUUID().toString() }

    fun create(context: Context, action: String, play: Boolean? = null): Intent =
        Intent(context, MeloXPlaybackService::class.java).setAction(action)
            .putExtra(SESSION, session)
            .apply { if (play != null) putExtra(DESIRED, play) }

    fun fromUi(intent: Intent): Boolean = try {
        intent.getStringExtra(SESSION) == session
    } catch (_: RuntimeException) {
        false
    }

    fun desiredPlayback(intent: Intent): Boolean? =
        if (intent.hasExtra(DESIRED)) intent.getBooleanExtra(DESIRED, false) else null
}
