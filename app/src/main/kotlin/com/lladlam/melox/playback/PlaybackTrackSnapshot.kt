package com.lladlam.melox.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import com.lladlam.melox.core.music.model.*

/** Recover playable metadata, including from a queue restored without provider extras. */
internal fun buildMusicTrackFromMediaItem(item: MediaItem, identity: MusicResourceId): MusicTrack {
    PlaybackTrackIdentity.restoredTrack(item)?.let { return it }
    val metadata = item.mediaMetadata
    val extras = metadata.extras
    fun field(key: String, fallback: CharSequence?) =
        extras?.getString(key)?.takeIf(String::isNotBlank) ?: fallback?.toString().orEmpty()
    val uri = item.localConfiguration?.uri ?: Uri.EMPTY
    val source = identity.sourceId.builtIn
    val provider = when (source) {
        null -> ProviderTrackMetadata.Empty
        MusicSource.YouTubeMusic -> ProviderTrackMetadata.YouTube(videoId = identity.value)
        MusicSource.QQMusic -> ProviderTrackMetadata.QQMusic(
            songMid = identity.value,
            mediaMid = extras?.getString(PlaybackTrackIdentity.QQMediaMidExtra) ?: uri.getQueryParameter("qqMediaMid"),
            numericSongId = extras?.getLong(PlaybackTrackIdentity.QQNumericSongIdExtra)?.takeIf { it > 0L }
                ?: uri.getQueryParameter("qqNumericId")?.toLongOrNull(),
        )
        else -> runCatching { ProviderPlaybackResolver.providerMetadata(uri, identity) }
            .getOrDefault(ProviderTrackMetadata.Empty)
    }
    return MusicTrack(
        id = identity,
        title = field(PlaybackTrackIdentity.TitleExtra, metadata.title).ifBlank { "未知歌曲" },
        artists = listOf(MusicArtistRef(name = field(PlaybackTrackIdentity.ArtistExtra, metadata.artist).ifBlank { "未知歌手" })),
        album = field(PlaybackTrackIdentity.AlbumExtra, metadata.albumTitle).takeIf(String::isNotBlank)?.let { MusicAlbumRef(name = it) },
        artworkUrl = field(PlaybackTrackIdentity.ArtworkExtra, metadata.artworkUri?.toString()).takeIf(String::isNotBlank),
        durationMs = extras?.getLong(PlaybackTrackIdentity.DurationMsExtra, 0L)?.takeIf { it > 0L },
        availability = TrackAvailability.Playable,
        providerMetadata = provider,
    )
}
