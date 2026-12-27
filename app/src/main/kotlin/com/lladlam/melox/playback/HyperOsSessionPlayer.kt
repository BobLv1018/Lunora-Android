package com.lladlam.melox.playback

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player

/**
 * Match the mini-player's manual next gesture at the end of the queue.
 * The platform builds ACTION_SKIP_TO_NEXT from the session player's commands.
 * Never alter ExoPlayer's repeat mode or the automatic end-of-track behavior.
 */
internal fun canWrapManualNext(count: Int, index: Int, hasNext: Boolean, canSeek: Boolean): Boolean =
    count > 1 && index == count - 1 && !hasNext && canSeek

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class HyperOsSessionPlayer(private val delegate: Player) : ForwardingPlayer(delegate) {
    // Keep Media3's add/removeListener pair. Kotlin "Player.Listener by listener" silently
    // inherits Java default no-ops, dropping state changes and even the batched onEvents.

    private fun canWrap(): Boolean = canWrapManualNext(
        delegate.mediaItemCount, delegate.currentMediaItemIndex,
        delegate.hasNextMediaItem(), delegate.isCommandAvailable(Player.COMMAND_SEEK_TO_MEDIA_ITEM),
    )

    override fun getAvailableCommands(): Player.Commands {
        val commands = delegate.availableCommands
        return if (canWrap()) commands.buildUpon()
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .build() else commands
    }

    override fun isCommandAvailable(command: Int): Boolean =
        delegate.isCommandAvailable(command) ||
            ((command == Player.COMMAND_SEEK_TO_NEXT || command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) && canWrap())

    override fun hasNextMediaItem(): Boolean = delegate.hasNextMediaItem() || canWrap()
    override fun getNextMediaItemIndex(): Int = if (canWrap()) 0 else delegate.nextMediaItemIndex

    override fun seekToNext() {
        if (canWrap()) delegate.seekToDefaultPosition(0) else delegate.seekToNext()
    }

    override fun seekToNextMediaItem() {
        if (canWrap()) delegate.seekToDefaultPosition(0) else delegate.seekToNextMediaItem()
    }
}
