package com.lladlam.melox.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.provider.qqmusic.QQMusicFavorites

internal data class QQTrackFavorite(val liked: Boolean, val working: Boolean, val toggle: () -> Unit)

@Composable
internal fun rememberQQTrackFavorite(track: MusicTrack): QQTrackFavorite {
    val app = LocalContext.current.applicationContext
    val favorites = com.lladlam.melox.playback.PlaybackFavorites
    val sessionRevision by com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore.accountRevision.collectAsState()
    val account = remember(app, sessionRevision) { QQMusicFavorites.account(app) }
    val pending by QQMusicFavorites.pending.collectAsState()
    val busy = (account to track.id.value) in pending
    return androidx.compose.runtime.key(track.id, sessionRevision) {
        val observed = remember(track) { favorites.observe(app, track) }
        val liked by observed.collectAsState(initial = remember { favorites.cached(app, track) })
        QQTrackFavorite(liked == true, busy) {
            if (!busy && sessionRevision == com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore.accountRevision.value) {
                favorites.submit(app, track, favorites.cached(app, track) != true)
            }
        }
    }
}
