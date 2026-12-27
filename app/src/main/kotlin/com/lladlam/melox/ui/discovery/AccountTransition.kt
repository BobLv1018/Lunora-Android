package com.lladlam.melox.ui.discovery

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.LocalAnimatedVisibilityScope
import com.lladlam.melox.ui.MeloXMorphOriginRegistry
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import com.lladlam.melox.ui.LocalMeloXSharedTransitionScope
import com.lladlam.melox.ui.animation.MeloXPageBoundsTransform
import com.lladlam.melox.ui.animation.MeloXSystemScale
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

// The avatar shrinks on entry and grows on return. Keep the page in phase with
// MeloXPageBoundsTransform and keep both tabs composed until the flight ends.
private fun duration(opening: Boolean) =
    MeloXSystemScale.fixedDurationMillis(if (opening) 390 else 460).coerceAtLeast(140)

internal fun accountTabTransform(opening: Boolean): ContentTransform {
    val fade = tween<Float>(duration(opening), easing = FastOutSlowInEasing)
    return if (opening) EnterTransition.None togetherWith fadeOut(fade)
    else (fadeIn(fade) togetherWith ExitTransition.None).apply { targetContentZIndex = -1f }
}

internal data class ServiceTabOrigin(val route: String, val bounds: Rect)

// Capture before the drawer slides away. The destination lives in a different
// AnimatedContent scope, so looking up a live row there would shift the start.
internal fun serviceTabOrigin(route: String): ServiceTabOrigin? {
    if (MeloXSettingsRuntime.reduceMotion) return null
    val key = MeloXMorphOriginRegistry.recentTappedKey() ?: return null
    if (!key.startsWith("service_") || !key.endsWith("_$route")) return null
    val bounds = MeloXMorphOriginRegistry.snapshot(key)?.visibleRectInRoot ?: return null
    return ServiceTabOrigin(route, bounds)
}

@Composable
internal fun ServiceTabReveal(origin: ServiceTabOrigin?, content: @Composable () -> Unit) {
    val scope = LocalAnimatedVisibilityScope.current
    if (scope == null || origin == null || MeloXSettingsRuntime.reduceMotion) {
        content()
        return
    }
    val amount = scope.transition.animateFloat(
        transitionSpec = { tween(duration(true), easing = com.lladlam.melox.ui.animation.selectedEasing ?: FastOutSlowInEasing) },
        label = "service-tab-reveal",
    ) { if (it == EnterExitState.PreEnter) 0f else 1f }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val path = remember { Path() }
    Box(Modifier.fillMaxSize().onGloballyPositioned { offset = it.positionInRoot() }
        .drawWithContent {
            val t = amount.value.coerceIn(0f, 1f)
            if (t >= 1f) drawContent() else {
                val full = Rect(Offset.Zero, size)
                val box = lerp(origin.bounds.translate(-offset), full, t)
                path.reset()
                path.addRoundRect(RoundRect(box, CornerRadius(minOf(box.height / 2f, 26.dp.toPx()) * (1f - t))))
                val shift = box.center - full.center
                clipPath(path) {
                    translate(shift.x, shift.y) {
                        scale(.72f + .28f * t, pivot = full.center) { this@drawWithContent.drawContent() }
                    }
                }
            }
        }.background(MaterialTheme.colorScheme.background)) { content() }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.accountAvatarFlight(): Modifier {
    val shared = LocalMeloXSharedTransitionScope.current ?: return this
    val visibility = LocalAnimatedVisibilityScope.current ?: return this
    if (MeloXSettingsRuntime.reduceMotion) return this
    return with(shared) {
        this@accountAvatarFlight.sharedElement(
            sharedContentState = rememberSharedContentState(key = "home_to_settings_portrait"),
            animatedVisibilityScope = visibility,
            boundsTransform = MeloXPageBoundsTransform,
            zIndexInOverlay = 1f,
        )
    }
}

@Composable
internal fun SettingsAvatar(profile: WelcomeProfile?) {
    val flight = LocalWelcomeAvatar.current?.settingsOrigin != null
    Box(Modifier.size(30.dp).then(if (flight) Modifier.accountAvatarFlight() else Modifier).clip(CircleShape)) {
        WelcomeAvatar(profile, large = false)
    }
}

// Reveal the real settings list, without scaling its text or remeasuring the list
// every frame. The portrait is rendered separately by the shared transition host.
@Composable
internal fun AccountSettingsPage(content: @Composable () -> Unit) {
    val host = LocalWelcomeAvatar.current
    val origin = host?.settingsOrigin
    val visibility = LocalAnimatedVisibilityScope.current
    if (origin == null || visibility == null || MeloXSettingsRuntime.reduceMotion) {
        content()
        return
    }
    DisposableEffect(origin) {
        onDispose { if (host.settingsOrigin == origin) host.settingsOrigin = null }
    }
    val progress = visibility.transition.animateFloat(
        transitionSpec = { tween(duration(targetState == EnterExitState.Visible), easing = FastOutSlowInEasing) },
        label = "account-settings-reveal",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    var windowOffset by remember { mutableStateOf(Offset.Zero) }
    val path = remember { Path() }
    Box(Modifier.fillMaxSize().onGloballyPositioned { windowOffset = it.positionInWindow() }
        .drawWithContent {
            val t = progress.value.coerceIn(0f, 1f)
            if (t >= 1f) drawContent() else if (t > 0f) {
                val region = lerp(origin.translate(-windowOffset), Rect(Offset.Zero, size), t)
                path.reset()
                path.addRoundRect(RoundRect(region, CornerRadius(origin.width * .5f * (1f - t))))
                clipPath(path) { this@drawWithContent.drawContent() }
            }
        }.background(MaterialTheme.colorScheme.background)) { content() }
}
