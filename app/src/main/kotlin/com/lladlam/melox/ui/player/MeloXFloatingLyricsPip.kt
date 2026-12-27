package com.lladlam.melox.ui.player

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lladlam.melox.MainActivity
import com.lladlam.melox.R
import com.lladlam.melox.platform.floating.MeloXFloatingLyricsService
import com.lladlam.melox.platform.floating.floatingSecondaryText
import com.lladlam.melox.ui.settings.MeloXSecondaryLyricMode
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.playback.MeloXPlaybackService

/**
 * Bridge from the playback service's media-button action to the floating
 * lyrics picture-in-picture implementation in the activity layer.
 */
internal object MeloXFloatingLyricsPip {
    @Volatile
    private var handler: ((MeloXPlaybackService) -> Boolean)? = null

    fun install(requestHandler: ((MeloXPlaybackService) -> Boolean)?) {
        handler = requestHandler
    }

    /** An old Activity must not clear a replacement Activity's handler. */
    fun uninstall(requestHandler: (MeloXPlaybackService) -> Boolean) {
        synchronized(this) {
            if (handler === requestHandler) handler = null
        }
    }

    fun request(service: MeloXPlaybackService): Boolean = handler?.invoke(service) ?: false

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    fun params(context: Context, isPlaying: Boolean, autoEnter: Boolean = false): PictureInPictureParams {
        fun action(requestCode: Int, serviceAction: String, iconRes: Int, title: String): RemoteAction {
            val desired = if (serviceAction == MeloXPlaybackService.ACTION_TOGGLE_PLAYBACK) !isPlaying else null
            val intent = com.lladlam.melox.playback.PlaybackUiCommand.create(context, serviceAction, desired)
            val pendingIntent = PendingIntent.getService(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE,
            )
            return RemoteAction(Icon.createWithResource(context, iconRes), title, title, pendingIntent)
        }
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(autoEnter)
                    setSeamlessResizeEnabled(true)
                }
                if (context is Activity && !context.isInPictureInPictureMode) {
                    val source = android.graphics.Rect()
                    if (context.window.decorView.getGlobalVisibleRect(source) && !source.isEmpty) {
                        setSourceRectHint(source)
                    }
                }
            }
            .setActions(
                listOf(
                    action(701, MeloXPlaybackService.ACTION_PREVIOUS, android.R.drawable.ic_media_previous, context.getString(R.string.player_output_previous)),
                    action(
                        if (isPlaying) 702 else 704,
                        MeloXPlaybackService.ACTION_TOGGLE_PLAYBACK,
                        if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                        context.getString(if (isPlaying) R.string.action_pause else R.string.action_play),
                    ),
                    action(703, MeloXPlaybackService.ACTION_NEXT, android.R.drawable.ic_media_next, context.getString(R.string.player_output_next)),
                ),
            )
            .build()
    }
}

internal fun shouldAutoEnterLyrics(
    eligible: Boolean, enabled: Boolean, overlay: Boolean, connected: Boolean, playing: Boolean, hasMedia: Boolean,
): Boolean = eligible && enabled && !overlay && connected && playing && hasMedia

@Composable
internal fun SyncFloatingLyricsPip(activity: MainActivity, state: MeloXPlaybackUiState, eligible: Boolean) {
    val autoEnter = shouldAutoEnterLyrics(
        eligible, MeloXSettingsRuntime.floatingLyricsEnabled, MeloXFloatingLyricsService.overlayActive,
        state.serviceConnected, state.isPlaying, state.hasMedia,
    )
    LaunchedEffect(activity, autoEnter) { activity.syncFloatingPip(autoEnter) }
}

@Composable
internal fun MeloXFloatingLyricsPipScreen(
    modifier: Modifier = Modifier,
) {
    val activity = LocalActivity.current
    val state = rememberMeloXPlaybackUiState(observeVolume = false)
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) {
        MeloXFloatingLyricsService.pipVisible.value = true
        onStopOrDispose { MeloXFloatingLyricsService.pipVisible.value = false }
    }
    LaunchedEffect(activity, state.serviceConnected, state.isPlaying) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null && state.serviceConnected &&
            activity.isInPictureInPictureMode && !activity.isFinishing
        ) {
            runCatching { activity.setPictureInPictureParams(MeloXFloatingLyricsPip.params(activity, state.isPlaying)) }
        }
    }
    val lyrics = rememberAlternativeLyrics(state, active = true)
    val index = if (lyrics.isUnsynchronized) 0 else lyrics.index
    val current = lyrics.lines.getOrNull(index)
    val nextLine = if (index >= 0) lyrics.lines.getOrNull(index + 1) else null

    Box(modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(
            model = state.artworkUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    listOf(Color.Black.copy(alpha = .84f), Color.Black.copy(alpha = .44f)),
                ),
            ),
        )
        val secondary = floatingSecondaryText(current, nextLine?.text)
        FloatingLyricsLines(
            primary = current?.text ?: state.title.ifBlank { stringResource(R.string.player_now_playing) },
            secondary = secondary,
            next = nextLine?.text?.takeIf { it != secondary && MeloXSettingsRuntime.floatingSecondaryMode == MeloXSecondaryLyricMode.Auto },
        )
    }
}

/** Reserve two lines for the sung lyric first. Add annotations only when the resized window has room. */
@Composable
internal fun FloatingLyricsLines(primary: String, secondary: String?, next: String?) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp)) {
        val height = maxHeight.value / LocalDensity.current.fontScale
        val font = when {
            height < 38f -> 12
            height < 56f || maxWidth < 170.dp -> 14
            else -> 17
        }
        val lineHeight = font + 4
        val rows = if (height >= 2 * lineHeight) 2 else 1
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                primary, color = Color.White, fontSize = font.sp, lineHeight = lineHeight.sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                maxLines = rows, overflow = TextOverflow.Ellipsis,
            )
            if (!secondary.isNullOrBlank() && height >= rows * lineHeight + 16) {
                Text(
                    secondary, color = Color.White.copy(alpha = .78f), fontSize = 11.sp, lineHeight = 15.sp,
                    textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!next.isNullOrBlank() && height >= rows * lineHeight + 32) {
                    Text(
                        next, color = Color.White.copy(alpha = .56f), fontSize = 10.sp, lineHeight = 14.sp,
                        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
