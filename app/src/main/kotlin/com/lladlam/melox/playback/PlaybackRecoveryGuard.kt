package com.lladlam.melox.playback

import androidx.media3.common.Player

/** A network stall may recover on its own. A fatal Media3 error instead moves to IDLE.
 * Do not replay a stale seek after the user changes the queue or issues another command.
 */
internal class PlaybackRecoveryGuard {
    private var revision = 0L

    fun invalidate() { revision++ }

    fun start(): Long = ++revision

    fun accepts(
        request: Long, playingRequested: Boolean, sameEntry: Boolean,
        failure: Throwable?, currentFailure: Throwable?, idle: Boolean,
        sameState: Boolean, samePosition: Boolean,
    ): Boolean {
        if (request != revision || !playingRequested || !sameEntry) return false
        return if (failure != null) {
            // Error identity, rather than just its code, distinguishes two failed attempts.
            failure === currentFailure && (idle || (sameState && samePosition))
        } else {
            currentFailure == null && sameState && samePosition && !idle
        }
    }
}

/**
 * Media3 keeps the last error and stays idle when a user skips a failed item.
 * Let any explicit prepare/pause in the same command finish first. This covers
 * session controls and the mini/full player without forcing playWhenReady.
 */
internal fun Player.prepareAfterFailedSkip(
    previousIndex: Int,
    targetIndex: Int,
    reason: Int,
    isCurrent: () -> Boolean,
    post: (() -> Unit) -> Unit,
) {
    if (reason != Player.DISCONTINUITY_REASON_SEEK || previousIndex == targetIndex ||
        targetIndex < 0 || playbackState != Player.STATE_IDLE || !playWhenReady
    ) return
    val failure = playerError ?: return
    val destination = currentMediaItem ?: return
    post {
        if (isCurrent() && playWhenReady && playbackState == Player.STATE_IDLE &&
            playerError === failure && currentMediaItemIndex == targetIndex && currentMediaItem == destination
        ) prepare()
    }
}
