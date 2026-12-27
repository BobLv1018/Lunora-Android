package com.lladlam.melox.ui.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.lladlam.melox.ui.isUsableMorphRect
import androidx.compose.ui.unit.dp
import com.lladlam.melox.ui.LocalMeloXMorphSourceViewportTop
import com.lladlam.melox.ui.MeloXMorphOriginRegistry

internal fun songArtworkKey(id: String) = "song-artwork:$id"

@Composable
internal fun Modifier.songContainerOrigin(
    id: String,
    radius: Dp = 12.dp,
    background: Color = MaterialTheme.colorScheme.background,
): Modifier = songOriginPart(id, radius, artwork = false, background = background)

@Composable
internal fun Modifier.songArtworkOrigin(id: String, radius: Dp = 6.dp): Modifier =
    songOriginPart(id, radius, artwork = true)

// The row owns the flight. Its nested cover redirects into a separate layer, so the
// row keeps the title, artist, controls and background but never a second cover.
@Composable
private fun Modifier.songOriginPart(
    id: String,
    radius: Dp,
    artwork: Boolean,
    background: Color = Color.Unspecified,
): Modifier {
    val player = LocalMeloXPlayerOrigin.current ?: return this
    val key = remember(id, artwork) { if (artwork) songArtworkKey(id) else id }
    val corner = with(LocalDensity.current) { radius.toPx() }
    val viewportTop = LocalMeloXMorphSourceViewportTop.current
    val selected = remember(player, id) { derivedStateOf { player.activeOriginId == id } }
    val placed = remember(key) { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(key) {
        onDispose { MeloXMorphOriginRegistry.markDetached(key, placed[0]) }
    }
    return onPlaced { coordinates ->
        placed[0] = coordinates
        MeloXMorphOriginRegistry.recordCoordinates(key, coordinates, corner, viewportTop)
    }.drawWithContent {
        if (!selected.value) {
            drawContent()
            return@drawWithContent
        }

        // Prime both layers while the queue is switching. The underlying display
        // list can be recorded after the overlay, especially in a horizontal pager.
        val inFlight = MeloXMorphOriginRegistry.isInFlight(id)
        val layer = if (artwork) player.thumbnail else player.element
        layer.record { this@drawWithContent.drawContent() }
        if (artwork) {
            player.thumbnailOwner = id
        } else {
            player.elementBackground = background
            player.elementOwner = id
        }
        if (!inFlight) {
            layer.alpha = 1f
            drawLayer(layer)
        }
    }
}

internal val LocalSongArtworkFlight = compositionLocalOf<SongArtworkFlight?> { null }

internal class SongArtworkFlight(
    private val destination: GraphicsLayer,
    private val owner: MeloXPlayerOriginState,
    private val id: String,
) {
    var container: LayoutCoordinates? = null
    var artwork: LayoutCoordinates? = null
    var radius = 0f
    private val mask = Path()
    private var measuredSize = IntSize.Zero
    private var measuredBounds: Rect? = null

    // Coordinates are relative to the unscaled player, never the animated window clip.
    fun targetBounds(): Rect? {
        val root = container?.takeIf { it.isAttached }
        val cover = artwork?.takeIf { it.isAttached }
        if (root == null) return null
        if (measuredSize != root.size) {
            measuredSize = root.size
            measuredBounds = null
        }
        // A remeasure may temporarily detach the artwork for a frame. Never reuse a
        // destination from a differently sized window or unrelated composition.
        if (cover == null) return measuredBounds
        val rect = try {
            root.localBoundingBoxOf(cover, clipBounds = false)
        } catch (_: IllegalStateException) {
            return measuredBounds
        } catch (_: IllegalArgumentException) {
            return measuredBounds
        }
        if (isUsableMorphRect(rect)) measuredBounds = rect
        return measuredBounds
    }

    fun draw(scope: DrawScope, source: Rect, sourceRadius: Float, progress: Float) = with(scope) {
        val target = targetBounds()
        val p = progress.coerceIn(0f, 1f)
        val bounds = artworkArc(source, target ?: source, p)
        val corner = sourceRadius + (radius - sourceRadius) * p
        mask.reset()
        mask.addRoundRect(RoundRect(bounds, CornerRadius(corner)))
        clipPath(mask) {
            val hasSource = owner.thumbnailOwner == id
            val hasDestination = target != null && !destination.isReleased &&
                destination.size.width > 0 && destination.size.height > 0
            if (hasDestination) drawCover(destination, bounds, 1f)
            if (hasSource) {
                val blend = when {
                    target == null -> ((p - .64f) / .36f).coerceIn(0f, 1f)
                    !hasDestination -> 0f
                    else -> ((p - .54f) / .38f).coerceIn(0f, 1f)
                }
                drawCover(owner.thumbnail, bounds, 1f - blend * blend * (3f - 2f * blend))
            }
        }
    }

    private fun DrawScope.drawCover(layer: GraphicsLayer, bounds: Rect, opacity: Float) {
        if (opacity <= 0f || layer.isReleased || layer.size.width <= 0 || layer.size.height <= 0) return
        val factor = maxOf(bounds.width / layer.size.width, bounds.height / layer.size.height)
        layer.alpha = opacity
        translate(bounds.center.x - layer.size.width * .5f, bounds.center.y - layer.size.height * .5f) {
            scale(factor, pivot = androidx.compose.ui.geometry.Offset(layer.size.width * .5f, layer.size.height * .5f)) {
                drawLayer(layer)
            }
        }
    }

    fun capture(scope: androidx.compose.ui.graphics.drawscope.ContentDrawScope) = with(scope) {
        if (destination.isReleased || size.width < 1f || size.height < 1f) scope.drawContent()
        else destination.record { scope.drawContent() }
    }
}

@Composable
internal fun Modifier.songArtworkDestination(corner: Dp): Modifier {
    val flight = LocalSongArtworkFlight.current ?: return this
    val radiusPx = with(LocalDensity.current) { corner.toPx() }
    return onGloballyPositioned {
        flight.artwork = it
        flight.radius = radiusPx
    }.drawWithContent { flight.capture(this) }
}
