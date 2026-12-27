package com.lladlam.melox.ui.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

internal enum class TvRegion { Rail, Browse, Transport }

internal fun tvNeighbor(from: TvRegion, right: Boolean): TvRegion? = when (from) {
    TvRegion.Rail -> if (right) TvRegion.Browse else null
    TvRegion.Browse -> if (right) TvRegion.Transport else TvRegion.Rail
    TvRegion.Transport -> if (right) null else TvRegion.Browse
}

/** Request groups instead of specific lazy children, which can get recycled. */
@Stable
internal class TvFocus {
    val rail = FocusRequester()
    val activeTab = FocusRequester()
    val browse = FocusRequester()
    val transport = FocusRequester()
    val openLyrics = FocusRequester()
    val nowPlaying = FocusRequester()
    var region by mutableStateOf(TvRegion.Rail)
    // One cursor per destination. Only attached children may be requested. Recycled
    // lazy rows, a just-closed sheet or a previous queue must never receive focus.
    private val cursors = LinkedHashMap<String, String>()
    private val scopes = mutableStateMapOf<TvRegion, TvFocusScope>()
    var hoveringTab: String? by mutableStateOf(null)
        private set
    fun mount(scope: TvFocusScope) { scopes[scope.region] = scope }
    fun unmount(scope: TvFocusScope) {
        if (scopes[scope.region] === scope) scopes.remove(scope.region)
    }
    fun mark(scope: TvFocusScope, key: String) {
        // A removed lazy item may transiently hand focus to the first rail item.
        // Commit the rail cursor on actual navigation, never on this transient event.
        if (scope.region == TvRegion.Rail) {
            hoveringTab = key
            return
        }
        cursors.remove(scope.page)
        cursors[scope.page] = key
        if (cursors.size > 18) cursors.remove(cursors.keys.first())
    }
    fun current(page: String) = cursors[page]
    fun selectRail(tab: TvSection) { cursors["rail"] = tab.name }
    fun leaveRail() { hoveringTab?.let { cursors["rail"] = it } }
    fun forget(page: String) { cursors.remove(page) }

    fun target(section: TvRegion) = when (section) {
        TvRegion.Rail -> rail
        TvRegion.Browse -> browse
        TvRegion.Transport -> transport
    }
    fun child(section: TvRegion, cursor: String) = scopes[section]?.children?.get(cursor)
    fun focus(section: TvRegion): Boolean {
        val scope = scopes[section]
        if (scope?.restore() == true) return true
        if (section == TvRegion.Rail && activeTab.tryFocus()) return true
        if (section == TvRegion.Transport && openLyrics.tryFocus()) return true
        if (target(section).tryFocus()) return true
        return scope?.children?.values?.any { it.tryFocus() } == true
    }
}

internal class TvFocusScope(val focus: TvFocus, val region: TvRegion, val page: String) {
    val children = mutableStateMapOf<String, FocusRequester>()
    fun restore(): Boolean = children[focus.current(page)]?.tryFocus() == true
}

private val LocalTvFocusScope = staticCompositionLocalOf<TvFocusScope?> { null }

@Composable
internal fun RememberTvFocus(focus: TvFocus, region: TvRegion, page: String, content: @Composable () -> Unit) {
    val scope = remember(focus, region, page) { TvFocusScope(focus, region, page) }
    DisposableEffect(scope) {
        focus.mount(scope)
        onDispose { focus.unmount(scope) }
    }
    CompositionLocalProvider(LocalTvFocusScope provides scope, content = content)
}

@Composable
internal fun Modifier.tvCursor(id: String): Modifier {
    val scope = LocalTvFocusScope.current ?: return this
    val child = remember(scope, id) { FocusRequester() }
    DisposableEffect(scope, id, child) {
        scope.children[id] = child
        onDispose {
            if (scope.children[id] === child) scope.children.remove(id)
        }
    }
    return focusRequester(child).onFocusChanged { if (it.isFocused) scope.focus.mark(scope, id) }
}

// Repeated keys can arrive between the old screen detaching and the new frame.
internal fun FocusRequester.tryFocus(): Boolean = try { requestFocus() } catch (_: IllegalStateException) { false }

internal fun Modifier.tvGroup(focus: TvFocus, region: TvRegion, exitKeys: Boolean = true) =
    focusRequester(focus.target(region)).onFocusChanged { if (it.hasFocus) focus.region = region }
        .onKeyEvent { event ->
            val right = event.key == Key.DirectionRight
            if (!exitKeys || event.type != KeyEventType.KeyDown ||
                (!right && event.key != Key.DirectionLeft)) return@onKeyEvent false
            val neighbor = tvNeighbor(region, right) ?: return@onKeyEvent false
            if (region == TvRegion.Rail) focus.leaveRail()
            focus.focus(neighbor)
            true
        }.focusProperties {
            // Vertical navigation belongs to this column even while the drawer
            // is scaling the adjacent content. Left and right cross regions.
            onExit = {
                if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down)
                    cancelFocusChange()
            }
        }.focusGroup()

@Composable
internal fun TvAction(
    label: String, modifier: Modifier = Modifier, selected: Boolean = false,
    details: String? = null, artwork: (@Composable () -> Unit)? = null, cursor: String = label,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val reduced = MeloXSettingsRuntime.reduceMotion
    val zoom = animateFloatAsState(if (focused && !reduced) 1.035f else 1f, spring(.84f, 460f), label = "tv-focus")
    val background = animateColorAsState(when {
        focused -> colors.onSurface
        selected -> colors.primary.copy(alpha = .24f)
        else -> colors.onSurface.copy(alpha = .075f)
    }, tween(if (reduced) 0 else 125), label = "tv-highlight")
    // Synchronize polarity with the actual painted frame while moving between rows.
    // Paint every frame, recompose the song and its cover only when ink changes.
    val surface = colors.surface
    val ink by remember(background, surface) {
        derivedStateOf(structuralEqualityPolicy()) {
            if (background.value.compositeOver(surface).luminance() > .18f) Color.Black else Color.White
        }
    }
    val shape = RoundedCornerShape(13.dp)
    Row(modifier.tvCursor(cursor).graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }
        .onFocusChanged { focused = it.isFocused }
        .clip(shape)
        .drawBehind { drawRect(background.value) }
        .border(if (focused) 1.8.dp else .8.dp,
            if (focused) colors.primary else if (selected) colors.primary.copy(alpha = .6f) else Color.Transparent, shape)
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        artwork?.invoke()
        Column(Modifier.weight(1f, fill = false)) {
            Text(label, fontSize = 16.sp, color = ink, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!details.isNullOrBlank()) Text(details, fontSize = 13.sp, color = ink.copy(alpha = .75f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
