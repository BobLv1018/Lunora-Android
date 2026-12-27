package com.lladlam.melox.ui.tv

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import com.lladlam.melox.ui.animation.MeloXPageEasing
import com.lladlam.melox.ui.onboarding.LanyinMotionGlobal
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

internal class TvFlight(
    val active: Boolean,
    val artwork: Modifier = Modifier,
    val title: Modifier = Modifier,
    val artist: Modifier = Modifier,
)

/** The two panels measure their own endpoints. No screen fractions or cached pixel coordinates. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun TvStage(
    fullscreen: Boolean, identity: String?, content: @Composable (Boolean, TvFlight) -> Unit,
) {
    if (MeloXSettingsRuntime.reduceMotion || LanyinMotionGlobal.tier == LanyinMotionTier.Low) {
        content(fullscreen, TvFlight(true))
        return
    }
    val target by rememberUpdatedState(fullscreen)
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = fullscreen, label = "电视播放界面",
            transitionSpec = { fadeIn(tween(210)) togetherWith fadeOut(tween(180)) },
        ) { showing ->
            val active = showing == target
            val bounds = BoundsTransform { _, _ -> tween(310, easing = MeloXPageEasing) }
            val visibility = this
            @Composable
            fun text(label: String) = Modifier.sharedBounds(
                rememberSharedContentState("$identity:$label"), visibility, boundsTransform = bounds,
                enter = fadeIn(tween(260)), exit = fadeOut(tween(190)),
            )
            val flight = if (identity.isNullOrBlank()) TvFlight(active) else TvFlight(
                active,
                Modifier.sharedElement(rememberSharedContentState("$identity:art"), this, boundsTransform = bounds),
                text("title"), text("artist"),
            )
            Box(Modifier.fillMaxSize().focusProperties { onEnter = { if (!active) cancelFocusChange() } }) {
                content(showing, flight)
            }
        }
    }
}
