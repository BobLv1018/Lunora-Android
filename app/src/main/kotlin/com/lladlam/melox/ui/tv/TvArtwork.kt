package com.lladlam.melox.ui.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.lladlam.melox.ui.artwork.MoonlitCover
import com.lladlam.melox.ui.player.RecordArtwork

/** Same frame for empty, loading and unavailable artwork. Only the two
 * large TV covers opt in; list thumbnails retain their lightweight glyph. */
@Composable
internal fun TvArtwork(url: String?, modifier: Modifier, playing: Boolean) {
    val fallback = remember { MoonlitCover() }
    RecordArtwork(url, modifier, playing, placeholder = fallback)
}

