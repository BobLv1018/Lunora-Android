package com.lladlam.melox.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import coil3.request.ImageRequest
import coil3.size.Precision
import com.lladlam.melox.ui.artwork.MoonlitCover
import com.lladlam.melox.ui.glass.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

/** Reserve real control heights. A short landscape phone is neither a tablet nor a scaled portrait. */
internal data class LandscapeDeck(
    val fullEdge: Dp,
    val detailEdge: Dp,
    val volumeBesideSelector: Boolean,
    val leftControls: Dp,
    val header: Dp,
)

internal fun landscapeDeck(left: Dp, right: Dp, height: Dp, volume: Boolean, fontScale: Float): LandscapeDeck {
    val beside = volume && right >= 382.dp && height < 404.dp
    val controls = 52.dp + 70.dp + if (volume && !beside) MeloXVolumeRowHeight else 0.dp
    val edge = minOf(left - 8.dp, height - 20.dp).coerceAtLeast(1.dp)
    return LandscapeDeck(edge, minOf(edge, height - controls - 14.dp).coerceAtLeast(1.dp),
        beside, controls, (50.dp * fontScale.coerceIn(1f, 1.4f)).coerceAtLeast(52.dp))
}

@Composable
internal fun PhoneLandscapePlayer(
    state: MeloXPlaybackUiState,
    page: MeloXNowPlayingPage,
    onPageChanged: (MeloXNowPlayingPage) -> Unit,
    onDismiss: () -> Unit,
    onShowActions: () -> Unit,
    onShowQuality: () -> Unit,
    expansion: () -> Float,
    sharedCover: Modifier,
    fromCard: Boolean,
    grabber: Modifier,
    shellTransitioning: State<Boolean>,
) {
    val lyrics = page == MeloXNowPlayingPage.Lyrics
    val detail = page != MeloXNowPlayingPage.Artwork
    var previousPanel by remember { mutableStateOf(MeloXNowPlayingPage.Lyrics) }
    if (detail) SideEffect { previousPanel = page }
    val enabled = LocalMeloXPlayerControlsEnabled.current
    val scrub = remember(state.mediaId) { MeloXScrubPreviewState() }
    val activity = remember(state.mediaId) { LyricsIdleActivity() }
    var hidden by remember(state.mediaId, page) { mutableStateOf(false) }
    val idle = LocalTabletLyricsIdle.current
    DisposableEffect(idle, hidden) {
        idle?.landscapeHidden = hidden
        onDispose { idle?.landscapeHidden = false }
    }
    fun wake() {
        activity.ping()
        hidden = false
    }
    fun select(target: MeloXNowPlayingPage) {
        wake()
        onPageChanged(if (target == page) MeloXNowPlayingPage.Artwork else target)
    }
    LyricsIdleTimeout(enabled && lyrics, activity, !hidden, scrub) { hidden = lyrics && !it }
    val chrome by animateFloatAsState(if (hidden) 0f else 1f, meloXPlayerPageSpec(), label = "横屏歌词沉浸")
    val panel by animateFloatAsState(if (detail) 1f else 0f, meloXPlayerPageSpec(), label = "横屏唱片位置")
    val visible = enabled && !hidden
    val favorite = rememberTrackFavorite(state)
    val art = state.artworkUrl?.takeIf(String::isNotBlank)
    var preview by remember(state.mediaId) { mutableStateOf(false) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val editing = page == MeloXNowPlayingPage.Comments && WindowInsets.ime.getBottom(density) > 0
    val wash = rememberCoverWash(art)
    // Keep the animated artwork supplied by SharedHost. Tint its bright regions, without
    // covering the entire frame with an opaque second wallpaper.
    val backdrop = remember(wash) {
        val ink = androidx.compose.ui.graphics.lerp(wash, Color(0xff111524), .62f)
        Brush.linearGradient(listOf(ink.copy(.73f), ink.copy(.77f), Color(0xff10101b).copy(.81f)))
    }
    val pad = 20.dp
    BoxWithConstraints(
        Modifier.fillMaxSize().background(backdrop)
            .meloXUserActivityPing(lyrics, activity, if (hidden) ::wake else null)
            .meloXPlayerStatusBarsPadding().meloXPlayerNavigationBarsPadding().meloXPlayerDisplayCutoutPadding()
            .padding(horizontal = pad, vertical = 8.dp),
    ) {
        val columns = playerColumns(maxWidth, pad)
        val left = columns.primary
        val right = (maxWidth - left - columns.gutter).coerceAtLeast(1.dp)
        val volume = MeloXSettingsRuntime.showVolumeSlider
        val scroll = rememberScrollState()
        val minHeight = if (volume && right < 382.dp) 254.dp else 228.dp
        val height = maxOf(maxHeight, minHeight)
        val deck = landscapeDeck(left, right, height, volume, density.fontScale)
        val controlsWidth = minOf(left, 338.dp)
        val mix = panel * chrome
        val edge = lerp(deck.fullEdge, deck.detailEdge, mix)
        val top = (height - edge - (deck.leftControls + 6.dp) * mix) / 2
        // Request the largest resting size once. Do not issue Coil requests for animation frames.
        val decode = with(density) { ((deck.fullEdge.roundToPx() + 127) / 128 * 128).coerceIn(128, 1920) }
        val request = remember(context, art, decode) {
            art?.let { ImageRequest.Builder(context).data(it).size(decode, decode).precision(Precision.INEXACT)
                .placeholderMemoryCacheKey(it).build() }
        }
        val style = recordStyle()
        val reveal by remember(expansion, fromCard) {
            derivedStateOf { recordSurfaceFraction(expansion(), 0f, fromCard) }
        }
        val round = minOf(20.dp, edge * .072f)
        val radius = if (style == RecordStyle.Cover) round else lerp(round, edge / 2, reveal)
        val mask = RoundedCornerShape(radius)
        val chromeFade = Modifier.graphicsLayer { alpha = chrome * dockReveal(expansion(), .35f, .8f) }
        val scrolling = if (maxHeight < minHeight && !editing) Modifier.verticalScroll(scroll) else Modifier
        Box(Modifier.fillMaxWidth().then(scrolling).height(height)) {
            RecordArtwork(art,
                Modifier.offset((left - edge) / 2, top).size(edge).testTag("wide-cover")
                    .shadow(14.dp, mask, clip = false).then(sharedCover).songArtworkDestination(radius)
                    .clip(mask).border(1.dp, Color.White.copy(.15f), mask)
                    .combinedClickable(enabled = visible,
                        onClickLabel = if (detail) "返回唱片" else "查看歌词",
                        onClick = { select(if (detail) MeloXNowPlayingPage.Artwork else MeloXNowPlayingPage.Lyrics) },
                        onLongClickLabel = if (art != null) "查看大图" else null,
                        onLongClick = if (art != null) ({ preview = true }) else null),
                playing = state.isPlaying, model = request, style = style, reveal = reveal,
                placeholder = remember(state.title) { MoonlitCover(state.title) })
            // A single transport group moves between columns. Never crossfade two live
            // progress sliders or duplicate the mini player's shared targets.
            val second = left + columns.gutter
            val deckWidth = minOf(right, 420.dp)
            val rightStart = second + (right - deckWidth) / 2
            val rightTop = deck.header + ((height - deck.header - 48.dp - deck.leftControls) / 2).coerceAtLeast(0.dp)
            CompositionLocalProvider(LocalMeloXPlayerControlsEnabled provides visible) {
                if (chrome > 0f) {
                    Column(Modifier.offset(lerp(rightStart, (left - controlsWidth) / 2, panel),
                        lerp(rightTop, height - deck.leftControls - 4.dp, panel))
                        .width(lerp(deckWidth, controlsWidth, panel)).testTag("wide-transport").then(chromeFade)) {
                        SceneProgressControl(state, onShowQuality, Modifier.dockPart(DockPart.Progress), scrub)
                        SceneTransportControls(state, compact = true, phoneLandscape = true)
                        if (volume && !deck.volumeBesideSelector)
                            SceneVolumeControl(state, compact = true, useVectorGlyphs = true)
                    }
                }
                Box(Modifier.align(Alignment.CenterEnd).width(right).fillMaxHeight()) {
                    val header = deck.header * chrome
                    val footer = 48.dp * chrome
                    if (panel > 0f) {
                        val inset = if (editing) Modifier.consumeWindowInsets(PaddingValues(bottom = playerBottomInset())).imePadding() else Modifier
                        Box(Modifier.fillMaxSize().then(inset)
                            .padding(top = if (editing) 0.dp else header, bottom = if (editing) 0.dp else footer)
                            .clip(RoundedCornerShape(12.dp)).testTag("wide-content")
                            .graphicsLayer { alpha = ((panel - .55f) / .45f).coerceIn(0f, 1f) }) {
                            val target = if (detail) page else previousPanel
                            Crossfade(target, animationSpec = meloXPlayerPageSpec(), label = "横屏内容") { shown ->
                                val active = visible && shown == page
                                when (shown) {
                                    MeloXNowPlayingPage.Lyrics -> MeloXIOSLyricsPanel(state,
                                        Modifier.fillMaxSize(), isInterfaceHidden = hidden,
                                        onInterfaceInteraction = ::wake,
                                        onInterfaceVisibilityChange = { if (lyrics) { activity.ping(); hidden = !it } },
                                        allowAutomaticSkyline = false, active = enabled && lyrics,
                                        fontScaleMultiplier = if (right < 350.dp || height < 310.dp) .77f else .86f,
                                        edgeFadeTop = 18.dp, edgeFadeBottom = 22.dp, edgeBlurMax = 2.dp,
                                        focusPositionOverride = .44f, controlsRevealHeight = 48.dp,
                                        scrubPositionMs = scrub.previewPositionMs, shellTransitioning = shellTransitioning)
                                    MeloXNowPlayingPage.Comments -> PlayerCommentsPanel(state, Modifier.fillMaxSize(), ink = Color.White)
                                    MeloXNowPlayingPage.Queue -> CompositionLocalProvider(LocalQueueInk provides Color.White) {
                                        MeloXQueuePanel(state = state, modifier = Modifier.fillMaxSize(), showSongHeader = false,
                                            interactive = active, compact = true)
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                    if (chrome > 0f && !editing) {
                        Row(Modifier.align(Alignment.TopCenter).width(deckWidth).height(deck.header)
                            .then(chromeFade).then(grabber), verticalAlignment = Alignment.CenterVertically) {
                            LandscapeAction(MeloXSymbol.ChevronLeft, "收起播放器", visible, rotation = -90f, onClick = onDismiss)
                            Spacer(Modifier.width(6.dp))
                            MeloXPlaybackTitleMenu(state, { select(MeloXNowPlayingPage.Queue) }, Modifier.weight(1f),
                                titleSize = 18.sp, titleLineHeight = 22.sp, artistSize = 14.sp, artistLineHeight = 18.sp)
                            val liked = favorite.liked == true
                            LandscapeAction(MeloXSymbol.Star, if (liked) "取消收藏" else "收藏", visible,
                                Modifier.dockPart(DockPart.Favorite), filled = liked, onClick = favorite.toggle)
                            LandscapeAction(MeloXSymbol.Ellipsis, "更多操作", visible,
                                Modifier.playerMoreAnchor().dockPart(DockPart.More), onClick = onShowActions)
                        }
                        Row(Modifier.align(Alignment.BottomCenter).width(deckWidth).height(48.dp).then(chromeFade),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (deck.volumeBesideSelector) {
                                Box(Modifier.weight(.40f)) {
                                    SceneVolumeControl(state, compact = true, useVectorGlyphs = true)
                                }
                                Spacer(Modifier.width(16.dp))
                            }
                            Box(Modifier.weight(.60f).testTag("wide-selector")) {
                                ScenePageSelector(state, page, ::select, compact = true)
                            }
                        }
                    }
                }
            }
        }
    }
    if (preview && art != null) AlbumPreview(art, state.album.ifBlank { state.title }) { preview = false }
}

@Composable
private fun LandscapeAction(
    symbol: MeloXSymbol, label: String, enabled: Boolean, modifier: Modifier = Modifier,
    filled: Boolean = false, rotation: Float = 0f, onClick: () -> Unit,
) {
    Box(modifier.size(44.dp).clip(CircleShape).semantics { contentDescription = label }
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).playerControlGlass(Color.White.copy(.12f), enabled = enabled),
            contentAlignment = Alignment.Center) {
            MeloXSymbolIcon(symbol, Modifier.size(18.dp).rotate(rotation), Color.White,
                if (filled) MeloXSymbolVariant.Fill else MeloXSymbolVariant.Regular, 17.sp)
        }
    }
}

@Composable
private fun rememberCoverWash(url: String?): Color {
    val context = LocalContext.current.applicationContext
    val palette by produceState(ArtworkDynamicPaletteProvider.peek(url), url) {
        value = ArtworkDynamicPaletteProvider.paletteFor(context, url)
    }
    val target = remember(palette) {
        val colors = palette ?: ArtworkDynamicPalette.Fallback
        val vivid = colors.cells.maxByOrNull {
            maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue)
        } ?: colors.average
        val tint = androidx.compose.ui.graphics.lerp(colors.average, vivid, .68f)
        // Retain hue and cap luminance under the white metadata, even for white covers.
        val luminance = tint.red * .2126f + tint.green * .7152f + tint.blue * .0722f
        androidx.compose.ui.graphics.lerp(tint, Color(0xff101021), (.18f + (luminance - .36f).coerceAtLeast(0f) * .74f))
    }
    return animateColorAsState(target, meloXPlayerPageSpec(), label = "封面底色").value
}

private fun landscapeDecodeEdge(pixels: Float, limit: Int = 1920): Int {
    if (!pixels.isFinite() || pixels <= 0f) return 128
    return (kotlin.math.ceil(pixels.coerceAtMost(limit.toFloat()) / 128f).toInt() * 128).coerceIn(128, limit)
}

@Composable
private fun AlbumPreview(url: String, title: String, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            var zoom by remember { mutableFloatStateOf(1f) }
            var pan by remember { mutableStateOf(Offset.Zero) }
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val edge = minOf(constraints.maxWidth, constraints.maxHeight).toFloat()
                val context = LocalContext.current
                // Preview uses one bounded high-resolution request, not a new
                // decode on every pinch gesture.
                val decodeEdge = landscapeDecodeEdge(edge * 2f, 2048)
                val previewRequest = remember(context, url, decodeEdge) {
                    ImageRequest.Builder(context).data(url).size(decodeEdge, decodeEdge)
                        .precision(coil3.size.Precision.INEXACT).placeholderMemoryCacheKey(url).build()
                }
                val state = rememberTransformableState { delta, movement, _ ->
                    zoom = (zoom * delta).coerceIn(1f, 4f)
                    val dx = ((edge * zoom - constraints.maxWidth) / 2f).coerceAtLeast(0f)
                    val dy = ((edge * zoom - constraints.maxHeight) / 2f).coerceAtLeast(0f)
                    pan = Offset((pan.x + movement.x).coerceIn(-dx, dx), (pan.y + movement.y).coerceIn(-dy, dy))
                }
                AsyncImage(
                    previewRequest, title,
                    Modifier.fillMaxSize().transformable(state).pointerInput(Unit) {
                        detectTapGestures(onTap = { close() }, onDoubleTap = {
                            zoom = if (zoom == 1f) 2f else 1f
                            pan = Offset.Zero
                        })
                    }.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y },
                    contentScale = ContentScale.Fit,
                )
            }
            Box(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp).size(48.dp)
                .clip(CircleShape).background(Color.Black.copy(alpha = .5f)).clickable(role = Role.Button, onClick = close),
                contentAlignment = Alignment.Center) {
                MeloXSymbolIcon(MeloXSymbol.Xmark, Modifier.size(24.dp), Color.White, contentDescription = "关闭大图")
            }
        }
    }
}
