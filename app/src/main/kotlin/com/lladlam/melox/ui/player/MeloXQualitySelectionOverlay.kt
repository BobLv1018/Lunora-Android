package com.lladlam.melox.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.R
import com.lladlam.melox.core.audio.MusicQuality
import com.lladlam.melox.core.audio.MeloXNetworkQualityPolicy
import com.lladlam.melox.playback.PlaybackCommands
import com.lladlam.melox.playback.toCommonTier
import com.lladlam.melox.core.audio.MusicQualityRuntime
import com.lladlam.melox.core.audio.NeteaseQualityClient
import com.lladlam.melox.core.audio.SongAudioResource
import com.lladlam.melox.core.audio.SongAudioAvailability
import com.lladlam.melox.core.download.MeloXDownloadStore
import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.SourceId
import com.lladlam.melox.playback.PlaybackTrackIdentity
import com.lladlam.melox.playback.CrossProviderPlaybackRuntime
import com.lladlam.melox.playback.ProviderPlaybackQualityRuntime
import com.lladlam.melox.core.music.provider.PlaybackAccountStore
import com.lladlam.melox.ui.glass.MeloXGlassButton
import com.lladlam.melox.ui.glass.MeloXGlassButtonStyle
import com.lladlam.melox.ui.glass.MeloXGlassDialog
import kotlinx.coroutines.delay

/** Separate the requested tier from the file actually granted by the provider. */
@Composable
internal fun MeloXQualitySelectionOverlay(
    state: MeloXPlaybackUiState,
    visible: Boolean,
    onDismiss: () -> Unit,
    onOpenPlaybackSettings: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val downloads = remember(context) { MeloXDownloadStore.get(context) }
    val client = remember(context) {
        NeteaseQualityClient(
            cookieProvider = { PlaybackAccountStore.neteaseCookie(context) },
        )
    }
    val identity = remember(state.mediaId) { state.mediaId?.let(PlaybackTrackIdentity::decode) }
    val sourceId = identity?.sourceId ?: SourceId.fromBuiltIn(MusicSource.Netease)
    val source = sourceId.builtIn
    val foreground = MaterialTheme.colorScheme.onSurface
    val songId = identity
        ?.takeIf { it.sourceId.builtIn == MusicSource.Netease }
        ?.value
        ?.toLongOrNull()
    val downloadedQuality = songId?.let(downloads::downloadedQuality)
    var availability by remember(state.mediaId, visible) {
        mutableStateOf(SongAudioAvailability.Unknown)
    }
    var providerActual by remember(state.mediaId, visible) {
        mutableStateOf(ProviderPlaybackQualityRuntime.actualFor(identity))
    }
    var fallbackSource by remember(state.mediaId, visible) {
        mutableStateOf(CrossProviderPlaybackRuntime.sourceFor(songId))
    }

    // The provider/LX fallback records its negotiated tier asynchronously after
    // Media3 asks for the source. Poll for every source, not only non-NetEase:
    // a NetEase track may itself fall back to LX/CHKSZ.
    LaunchedEffect(visible, identity) {
        if (!visible) return@LaunchedEffect
        while (visible) {
            providerActual = ProviderPlaybackQualityRuntime.actualFor(identity)
            delay(180L)
        }
    }
    LaunchedEffect(visible, source, songId, downloadedQuality) {
        if (!visible) return@LaunchedEffect
        if (source != MusicSource.Netease) {
            availability = SongAudioAvailability.Unknown
            return@LaunchedEffect
        }
        fallbackSource = CrossProviderPlaybackRuntime.sourceFor(songId)
        if (songId == null) return@LaunchedEffect
        if (downloadedQuality != null) {
            availability = SongAudioAvailability.Unknown
            return@LaunchedEffect
        }
        availability = runCatching { client.audioAvailability(songId) }
            .getOrDefault(SongAudioAvailability.Unknown)
    }
    LaunchedEffect(visible, songId) {
        if (!visible || songId == null) return@LaunchedEffect
        while (visible) {
            fallbackSource = CrossProviderPlaybackRuntime.sourceFor(songId)
            delay(180L)
        }
    }

    BackHandler(enabled = visible, onBack = onDismiss)

    val selected = downloadedQuality ?: MusicQualityRuntime.selected
    val actualQuality = when {
        downloadedQuality != null -> downloadedQuality
        source == MusicSource.Netease -> MusicQualityRuntime.actualFor(songId)
            ?: providerActual?.toMusicQuality()
            ?: selected
        providerActual != null -> providerActual!!.toMusicQuality() ?: selected
        else -> selected
    }
    val sourceLabel = when {
        downloadedQuality != null -> stringResource(R.string.player_quality_downloaded)
        fallbackSource != null -> stringResource(R.string.player_quality_actual_source, fallbackSource!!.displayName)
        source != MusicSource.Netease -> stringResource(R.string.player_quality_source, sourceId.displayName)
        else -> stringResource(R.string.player_quality_current_playback)
    }
    val details = qualityDetails(
        context = context,
        resource = availability.resourceFor(actualQuality),
        quality = actualQuality,
        source = sourceId,
        downloaded = downloadedQuality != null,
    )

    MeloXGlassDialog(
        visible = visible,
        onDismiss = onDismiss,
    ) {
        Text(stringResource(R.string.player_quality_title), style = MaterialTheme.typography.titleLarge)
        Text(
            text = if (source == MusicSource.QQMusic && providerActual == null) {
                "首选音质 · ${selected.title}"
            } else stringResource(R.string.player_quality_current, actualQuality.title),
            modifier = Modifier.padding(top = 9.dp),
            color = foreground.copy(alpha = 0.68f),
            fontSize = 14.sp,
        )
        Text(
            text = when {
                source != MusicSource.QQMusic -> details
                selected == MusicQuality.UltraClearMaster && providerActual != null && providerActual != AudioQualityTier.Master ->
                    "QQ音乐未返回臻品母带，正在播放${actualQuality.title}。请检查歌曲版本和播放账号权益。"
                providerActual != null && providerActual != selected.toCommonTier() ->
                    "首选${selected.title}，当前按可用音质播放"
                else -> "可用音质取决于播放账号权益和歌曲版本"
            },
            modifier = Modifier.padding(top = 4.dp),
            color = foreground.copy(alpha = 0.68f),
            fontSize = 14.sp,
        )
        Text(
            text = sourceLabel,
            modifier = Modifier.padding(top = 4.dp),
            color = foreground.copy(alpha = 0.54f),
            fontSize = 12.sp,
        )
        if (source == MusicSource.QQMusic) {
            val choices = listOf(
                MusicQuality.Standard to "标准", MusicQuality.High to "高品质", MusicQuality.Lossless to "无损",
                MusicQuality.HiResolution to "Hi-Res", MusicQuality.ImmersiveSurround to "沉浸", MusicQuality.UltraClearMaster to "臻品母带",
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (MeloXNetworkQualityPolicy.isEnabled(context)) {
                    Text("仅更改当前网络的首选音质", fontSize = 12.sp, color = foreground.copy(alpha = 0.65f))
                }
                choices.chunked(3).forEach { group ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        group.forEach { (quality, label) ->
                            val chosen = selected.toCommonTier() == quality.toCommonTier()
                            MeloXGlassButton(
                                onClick = {
                                    PlaybackCommands.changeCurrentQuality(context, quality)
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                style = if (chosen) MeloXGlassButtonStyle.BorderedProminent else MeloXGlassButtonStyle.Bordered,
                            ) { Text(label, fontSize = 13.sp, maxLines = 1) }
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MeloXGlassButton(
                onClick = {
                    onDismiss()
                    onOpenPlaybackSettings()
                },
                modifier = Modifier.weight(1f),
                // Plain renders a fully transparent pill, which read as a broken /
                // washed-out button next to the filled confirm. Keep the secondary
                // button on the normal glass surface instead.
                style = MeloXGlassButtonStyle.Bordered,
            ) { Text(stringResource(R.string.player_quality_settings)) }
            MeloXGlassButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                style = MeloXGlassButtonStyle.BorderedProminent,
            ) { Text(stringResource(R.string.player_quality_confirm)) }
        }
    }
}

private fun SongAudioAvailability.resourceFor(quality: MusicQuality): SongAudioResource? = when (quality) {
    MusicQuality.Standard -> standard
    MusicQuality.High -> high ?: medium
    MusicQuality.Lossless -> lossless
    MusicQuality.HiResolution -> hiResolution
    MusicQuality.HighDefinitionSurround -> highDefinitionSurround
    MusicQuality.ImmersiveSurround -> immersiveSurround
    MusicQuality.UltraClearMaster -> ultraClearMaster
}

private fun qualityDetails(
    context: android.content.Context,
    resource: SongAudioResource?,
    quality: MusicQuality,
    source: SourceId,
    downloaded: Boolean,
): String {
    if (downloaded) return context.getString(R.string.player_quality_local_file)
    val details = buildList {
        resource?.bitrate?.let { add("${it / 1000} kbps") }
        resource?.sampleRate?.let { add("${it / 1_000.0} kHz") }
        when (quality) {
            MusicQuality.HighDefinitionSurround,
            MusicQuality.ImmersiveSurround,
            -> add(context.getString(R.string.player_quality_channels_51))
            else -> if (source.builtIn == MusicSource.Netease) add(context.getString(R.string.player_quality_channels_2))
        }
    }
    return details.joinToString(" · ").ifBlank {
        context.getString(R.string.player_quality_no_params, source.displayName)
    }
}

private fun AudioQualityTier.toMusicQuality(): MusicQuality? = when (this) {
    AudioQualityTier.Standard -> MusicQuality.Standard
    AudioQualityTier.High -> MusicQuality.High
    AudioQualityTier.Lossless -> MusicQuality.Lossless
    AudioQualityTier.HiResolution -> MusicQuality.HiResolution
    AudioQualityTier.Immersive -> MusicQuality.ImmersiveSurround
    AudioQualityTier.Master -> MusicQuality.UltraClearMaster
}
