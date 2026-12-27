package com.lladlam.melox.ui.discovery

import com.lladlam.melox.ui.settings.BackgroundScene
import com.lladlam.melox.ui.settings.SceneWallpaper
import com.lladlam.melox.ui.settings.sceneSlot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.IntRect
import com.lladlam.melox.ui.glass.MeloXGlassSelectionItem
import com.lladlam.melox.ui.glass.MeloXGlassSelectionPopup
import com.lladlam.melox.ui.glass.meloXGlassSurface
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.core.tween
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.playback.PlaybackCommands
import com.lladlam.melox.ui.MeloXSongOriginContainer
import com.lladlam.melox.ui.player.songPlayerClick
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.sonify.toSearchSong
import kotlin.math.abs
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.lladlam.melox.ui.sonify.rememberAlbumBackdropColors
import com.lladlam.melox.ui.sonify.artworkContentColor
import androidx.compose.animation.animateColorAsState

internal val LocalListeningTint = compositionLocalOf<MutableState<Color>?> { null }

@Composable
internal fun ListeningSurface(content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme.background
    val tablet = com.lladlam.melox.ui.layout.LocalLunoraViewport.current?.tabletRail == true
    val tint = remember(base) { mutableStateOf(base) }
    val wash = animateColorAsState(tint.value, tween(if (MeloXSettingsRuntime.reduceMotion) 0 else 350), label = "listening wash")
    CompositionLocalProvider(LocalListeningTint provides tint) {
        Box(Modifier.fillMaxSize().drawBehind {
            val color = if (tablet) base else wash.value
            drawRect(Brush.verticalGradient(0f to lerp(base, color, .16f),
                .32f to lerp(base, color, .46f), .68f to lerp(base, color, .35f), 1f to base))
        }) {
            SceneWallpaper(sceneSlot(BackgroundScene.Home))
            content()
        }
    }
}

@Composable
internal fun ListeningPlaceholder() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("猜你想听", Modifier.fillMaxWidth().padding(start = 27.dp, bottom = 22.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Box(Modifier.fillMaxWidth(.836f).aspectRatio(2f/3f)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(26.dp)))
    }
}

@Composable
internal fun ListeningCards(values: List<DiscoveryTrack>) {
    val tracks = remember(values) { values.distinctBy { it.key } }
    if (tracks.isEmpty()) return
    val viewport = com.lladlam.melox.ui.layout.LocalLunoraViewport.current
    val tablet = viewport?.tabletRail == true
    val pager = rememberPagerState(initialPage = if (tracks.size >= 3) 1 else 0) { tracks.size }
    val wash = LocalListeningTint.current
    val focus = tracks[pager.currentPage.coerceIn(tracks.indices)]
    val focusColor = rememberAlbumBackdropColors("listen-" + focus.key, focus.artworkUrl)?.accent
    val base = MaterialTheme.colorScheme.background
    LaunchedEffect(wash, focusColor, base) { if (focusColor != null) wash?.value = focusColor }
    DisposableEffect(wash, base) { onDispose { wash?.value = base } }
    val context = LocalContext.current
    val reduced = MeloXSettingsRuntime.reduceMotion
    Column {
        Text("猜你想听", Modifier.padding(start = 27.dp, bottom = if (tablet) 12.dp else 22.dp),
            fontSize = if (tablet) 22.sp else 18.sp,
            fontWeight = if (tablet) FontWeight.Bold else FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = if (tablet) 20.dp else 0.dp)) {
            val width = if (tablet) ((viewport!!.height * .31f).coerceIn(228f, 310f)).dp else minOf(maxWidth * .836f, 358.dp)
            HorizontalPager(pager, contentPadding = PaddingValues(horizontal = (maxWidth-width)/2),
                modifier = if (!tablet) Modifier else Modifier.drawWithContent {
                    drawContent()
                    val edge = (42.dp.toPx() / size.width.coerceAtLeast(1f)).coerceAtMost(.25f)
                    drawRect(Brush.horizontalGradient(0f to base, edge to base.copy(alpha = 0f),
                        1f-edge to base.copy(alpha = 0f), 1f to base))
                },
                pageSpacing = if (tablet) 14.dp else 4.dp, key = { tracks[it].key }) { i ->
                val track = tracks[i]
                val song = remember(track) { track.toSearchSong() }
                val id = androidx.compose.runtime.saveable.rememberSaveable(track.key) { "listen-" + java.util.UUID.randomUUID() }
                val play = songPlayerClick(id, song) { playDiscoveryQueue(context, tracks, track) }
                val color = if (focus.key == track.key) focusColor
                    else rememberAlbumBackdropColors("listen-" + track.key, song.artworkUrl)?.accent
                val tint by animateColorAsState(color ?: MaterialTheme.colorScheme.surfaceVariant, label = "cover tint")
                val surface = if (tablet) lerp(base, tint, .12f) else tint
                val ink = artworkContentColor(surface)
                Box(Modifier.fillMaxWidth().graphicsLayer {
                    val distance = abs(pager.currentPage - i + pager.currentPageOffsetFraction).coerceAtMost(1f)
                    val offset = (pager.currentPage - i + pager.currentPageOffsetFraction).coerceIn(-1f,1f)
                    transformOrigin = TransformOrigin(.5f + .5f * offset, .5f)
                    scaleY = if (reduced) 1f else 1f - .12f * distance
                    rotationY = if (reduced) 0f else -offset * 24f
                    cameraDistance = 10 * density
                }) {
                    val shape = RoundedCornerShape(if (tablet) 23.dp else 26.dp)
                    Column(Modifier.fillMaxWidth().clip(shape).background(surface)
                        .then(if (tablet) Modifier.border(1.dp, ink.copy(.09f), shape) else Modifier)
                        .clickable(onClick = play).padding(if (tablet) 7.dp else 14.dp)) {
                        MeloXSongOriginContainer(id, 18.dp, Color.Transparent, Modifier.fillMaxWidth().aspectRatio(1f)) { cover ->
                            HomeArtwork(song.artworkUrl, null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().then(cover)
                                    .clip(RoundedCornerShape(18.dp)).background(ink.copy(.08f)))
                        }
                        val byline = if (tablet && song.album.isNotBlank() && song.album != song.name)
                            song.artists + " · " + song.album else song.artists
                        Text(byline, Modifier.padding(top = if (tablet) 7.dp else 10.dp, start = if (tablet) 5.dp else 0.dp),
                            color = ink.copy(if (tablet) .70f else .8f), fontSize = if (tablet) 15.sp else 13.sp, lineHeight = if (tablet) 20.sp else 18.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.name, Modifier.padding(start = if (tablet) 5.dp else 0.dp), color = ink, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 28.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!tablet) Text(song.album.ifBlank { "为你推荐" }, Modifier.padding(top = 26.dp, bottom = 8.dp),
                            color = ink.copy(.74f), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val seconds = song.durationMs / 1000
                            val time = if (seconds > 0) " · %d:%02d".format(seconds / 60, seconds % 60) else ""
                            val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                            val pressed by interaction.collectIsPressedAsState()
                            Button(onClick = play, interactionSource = interaction,
                                modifier = Modifier.weight(1f).heightIn(min = if (tablet) 56.dp else 48.dp),
                                contentPadding = if (tablet) PaddingValues(horizontal = 14.dp) else ButtonDefaults.ContentPadding,
                                colors = ButtonDefaults.buttonColors(containerColor = if (tablet && pressed) Color(0xffd6dfec) else Color.White, contentColor = Color.Black)) {
                                Canvas(Modifier.size(14.dp)) {
                                    val path = Path().apply {
                                        moveTo(size.width*.2f, size.height*.1f)
                                        lineTo(size.width*.9f, size.height*.5f)
                                        lineTo(size.width*.2f, size.height*.9f)
                                        close()
                                    }
                                    drawPath(path, Color.Black, style = Stroke(1.3.dp.toPx(), join = StrokeJoin.Round))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(if (tablet) "播放" else "播放$time", fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                if (tablet && time.isNotEmpty()) {
                                    Spacer(Modifier.weight(1f))
                                    Text(time.substringAfter(" · "), fontSize = 14.sp, color = Color.Black.copy(.68f))
                                }
                            }
                            Spacer(Modifier.width(9.dp))
                            TrackOptions(song, ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TrackOptions(song: SearchSong, ink: Color, outlined: Boolean = true) {
    val context = LocalContext.current
    var anchor by remember { mutableStateOf(IntRect.Zero) }
    var opened by remember(song) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { opened = true }, modifier = Modifier.size(if (outlined) 46.dp else 38.dp)
            .onGloballyPositioned { anchor = IntRect(it.positionInWindow().round(), it.size) }
            .meloXGlassSurface(CircleShape, surfaceColor = ink.copy(alpha = .08f))
            .then(if (outlined) Modifier.border(1.dp, ink.copy(.18f), CircleShape) else Modifier)
            .semantics { contentDescription = "${song.name}，更多操作" }) {
            Canvas(Modifier.size(16.dp)) {
                for (i in -1..1) drawCircle(ink, 1.15.dp.toPx(), center + Offset(0f, i * 5.dp.toPx()))
            }
        }
        MeloXGlassSelectionPopup(opened, anchor, listOf(
            MeloXGlassSelectionItem("下一首播放") { opened = false; PlaybackCommands.playNext(context, song) },
            MeloXGlassSelectionItem("加入播放队列") { opened = false; PlaybackCommands.addToQueue(context, song) },
        ), onDismiss = { opened = false })
    }
}
