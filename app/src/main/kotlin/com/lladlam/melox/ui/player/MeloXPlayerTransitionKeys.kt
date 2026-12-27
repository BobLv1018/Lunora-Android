package com.lladlam.melox.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.ui.MeloXMorphOriginRegistry
import androidx.compose.animation.core.Transition
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lladlam.melox.playback.PlaybackTrackIdentity

internal data class MeloXPlayerArtworkKey(val mediaId: String?)

internal data class MeloXPlayerContainerKey(val mediaId: String?)

internal data class MeloXPlayerOriginArtworkKey(val originId: String)

internal data object MeloXPlayerShellKey

// Raw numeric ids are the legacy NetEase format. Keep other services in separate namespaces.
private fun artworkIdentity(mediaId: String): String {
    val id = PlaybackTrackIdentity.decode(mediaId) ?: return mediaId
    return if (id.sourceId.builtIn == MusicSource.Netease) id.value else mediaId
}

internal fun sharedPlayerArtworkKey(mediaId: String?) = MeloXPlayerArtworkKey(mediaId?.let(::artworkIdentity))

internal fun sharedPlayerOriginArtworkKey(originId: String): MeloXPlayerOriginArtworkKey =
    MeloXPlayerOriginArtworkKey(originId)

internal fun sharedPlayerContainerKey(mediaId: String?): Any {
    if (mediaId.isNullOrBlank()) return sharedPlayerShellKey()
    return MeloXPlayerContainerKey(artworkIdentity(mediaId))
}

internal fun sharedPlayerShellKey(): MeloXPlayerShellKey = MeloXPlayerShellKey

/** The queue changes asynchronously. Bind a flight to the selected resource, not the old player item. */
@Stable
internal class MeloXPlayerOriginState(
    val element: GraphicsLayer,
    val thumbnail: GraphicsLayer,
) {
    var activeOriginId by mutableStateOf<String?>(null)
        private set
    var elementBackground = Color.Unspecified
    var elementOwner: String? = null
    var thumbnailOwner: String? = null
    private var selected: MusicResourceId? = null

    val isSongOriginActive: Boolean get() = activeOriginId != null

    fun beginFromSong(originId: String, track: MusicResourceId) {
        selected = track
        elementOwner = null
        thumbnailOwner = null
        activeOriginId = originId
    }

    fun matches(mediaId: String?): Boolean =
        selected != null && mediaId != null && PlaybackTrackIdentity.decode(mediaId) == selected

    fun canCollapseToOrigin(mediaId: String?): Boolean =
        matches(mediaId) && MeloXMorphOriginRegistry.isAttached(activeOriginId) &&
            MeloXMorphOriginRegistry.snapshot(activeOriginId) != null

    // Only persist identity. Layout coordinates and GPU layers belong to the current window.
    fun savedSelection(): List<String> = listOfNotNull(activeOriginId, selected?.let { PlaybackTrackIdentity.encode(it) })

    fun restoreSelection(saved: List<String>) {
        if (saved.size == 2) PlaybackTrackIdentity.decode(saved[1])?.let { beginFromSong(saved[0], it) }
    }

    fun clear() {
        activeOriginId = null
        selected = null
        elementOwner = null
        thumbnailOwner = null
    }
}

internal val LocalMeloXPlayerOrigin = compositionLocalOf<MeloXPlayerOriginState?> { null }
internal val LocalMeloXPlayerTransition = compositionLocalOf<Transition<Boolean>?> { null }
internal val LocalMeloXOpenPlayerFromSong =
    compositionLocalOf<((String, MusicResourceId) -> Unit)?> { null }

@Composable
internal fun songPlayerClick(originId: String, track: MusicResourceId, play: () -> Unit): () -> Unit {
    val open = LocalMeloXOpenPlayerFromSong.current
    val playback = LocalMeloXPlaybackState.current
    return {
        if (playback?.keepIfPlaying(track) != true) play()
        open?.invoke(originId, track)
    }
}

@Composable
internal fun songPlayerClick(originId: String, song: SearchSong, play: () -> Unit): () -> Unit =
    songPlayerClick(originId, song.providerTrack?.id ?: MusicResourceId(MusicSource.Netease, song.id.toString()), play)
