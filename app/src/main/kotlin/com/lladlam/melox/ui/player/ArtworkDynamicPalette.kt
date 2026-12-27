package com.lladlam.melox.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import coil3.SingletonImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import coil3.request.SuccessResult
import coil3.size.Precision
import java.util.LinkedHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ArtworkDynamicPalette(
    val cells: List<Color>,
    val average: Color,
    /**
     * Reuse the CPU sample used for colors. Reading back the full hardware
     * bitmap here would stall both rendering and the player transition.
     */
    val luma: Float,
) {
    /** Equal-area sampling of both covers, retaining the existing 3x3 mesh. */
    fun combinedWith(other: ArtworkDynamicPalette): ArtworkDynamicPalette {
        // A missing/failed cover should not tint the real cover with fallback colors.
        if (this === Fallback) return other
        if (other === Fallback || this == other) return this
        return ArtworkDynamicPalette(
            cells = List(9) { index ->
                lerp(cells.getOrElse(index) { average }, other.cells.getOrElse(index) { other.average }, .5f)
            },
            average = lerp(average, other.average, .5f),
            // ★ 合并后补齐：luma 是本地 2026-10-26 新增字段（Rec.709 亮度），
            //   combinedWith 也要插值，否则构造不完整。
            luma = (luma + other.luma) / 2f,
        )
    }

    companion object {
        val Fallback = ArtworkDynamicPalette(
            cells = listOf(
                Color(0xFF101E3D), Color(0xFF2E1A57), Color(0xFF0F3B4D),
                Color(0xFF38143D), Color(0xFF24476B), Color(0xFF4D1F4D),
                Color(0xFF0D2E42), Color(0xFF291A4D), Color(0xFF121C33),
            ),
            average = Color(0xFF171D32),
            // 与 `average` 同源：0.2126·R + 0.7152·G + 0.0722·B（Rec.709，与 averageLuma 同式）。
            luma = 0.2126f * 0x17 / 255f + 0.7152f * 0x1D / 255f + 0.0722f * 0x32 / 255f,
        )
    }
}

/**
 * Android counterpart of MeloX iOS ArtworkAccentColorProvider.
 *
 * The iOS implementation down-samples artwork to roughly 160 px, samples a
 * 3x3 grid and uses those nine average colors to drive the flowing-light
 * player background. Keep the same data model here instead of reducing an
 * artwork to one dominant swatch.
 */
internal object ArtworkDynamicPaletteProvider {
    private const val GRID = 3
    private const val TARGET_SIZE = 96
    private const val MAX_CACHE_ENTRIES = 48
    private val cache = object : LinkedHashMap<String, ArtworkDynamicPalette>(MAX_CACHE_ENTRIES, .75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, ArtworkDynamicPalette>?,
        ): Boolean = size > MAX_CACHE_ENTRIES
    }
    private val paletteLocks = Array(16) { Mutex() }
    fun peek(url: String?) = url?.let(::cached)

    suspend fun paletteFor(context: Context, url: String?): ArtworkDynamicPalette {
        val source = url?.takeIf(String::isNotBlank) ?: return ArtworkDynamicPalette.Fallback
        cached(source)?.let { return it }

        return withContext(Dispatchers.IO) {
            // The tap, prewarm task and visible player often request the same cover.
            paletteLocks[source.hashCode() and 15].withLock {
                cached(source)?.let { return@withLock it }
                try {
                    val palette = makePalette(paletteSource(context, source))
                    synchronized(cache) { cache[source] = palette }
                    palette
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    ArtworkDynamicPalette.Fallback
                }
            }
        }
    }

    private fun cached(source: String): ArtworkDynamicPalette? = synchronized(cache) { cache[source] }

    /**
     * Returns a software bitmap for [source] using Coil's existing memory/disk
     * cache. Coil owns its bitmaps, so callers must never recycle the result;
     * only hardware bitmaps are copied into a readable ARGB buffer.
     */
    private suspend fun paletteSource(context: Context, source: String, edge: Int = TARGET_SIZE): Bitmap {
        val app = context.applicationContext
        val request = ImageRequest.Builder(app)
            .data(source)
            .size(edge, edge)
            .scale(coil3.size.Scale.FIT)
            .precision(Precision.EXACT)
            .allowHardware(false)
            .build()
        val image = when (val result = SingletonImageLoader.get(app).execute(request)) {
            is SuccessResult -> result.image
            is ErrorResult -> error(result.throwable.message ?: "Artwork load failed")
            else -> error("Artwork load failed")
        }
        val cached = (image as? coil3.BitmapImage)?.bitmap
        if (cached != null) {
            return if (android.os.Build.VERSION.SDK_INT >= 26 && cached.config == Bitmap.Config.HARDWARE) {
                cached.copy(Bitmap.Config.ARGB_8888, false)
                    ?: error("Unable to read hardware artwork")
            } else {
                cached
            }
        }
        val target = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        image.draw(Canvas(target))
        return target
    }

    fun clearMemoryCache() = synchronized(cache) { cache.clear() }

    /** Returned artwork may be owned by Coil. Never recycle a cached bitmap.
     * Derive the palette from this same result on a cold cache. */
    suspend fun forShare(context: Context, source: String?): Pair<Bitmap?, ArtworkDynamicPalette> =
        withContext(Dispatchers.IO) {
            if (source.isNullOrBlank()) return@withContext null to ArtworkDynamicPalette.Fallback
            try {
                val image = paletteSource(context, source, 480)
                val palette = cached(source) ?: makePalette(image).also { synchronized(cache) { cache[source] = it } }
                image to palette
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null to (cached(source) ?: ArtworkDynamicPalette.Fallback)
            }
        }

    private fun makePalette(bitmap: Bitmap): ArtworkDynamicPalette {
        val width = bitmap.width
        val height = bitmap.height
        val cellWidth = width / GRID
        val cellHeight = height / GRID
        val rawCells = buildList(GRID * GRID) {
            for (row in 0 until GRID) {
                for (column in 0 until GRID) {
                    val left = column * cellWidth
                    val top = row * cellHeight
                    val right = if (column == GRID - 1) width else (column + 1) * cellWidth
                    val bottom = if (row == GRID - 1) height else (row + 1) * cellHeight
                    add(averageColor(bitmap, left, top, right, bottom))
                }
            }
        }
        val cells = rawCells.map { it.boostSaturation(1.2f) }
        // ★ 2026-10-26：整图平均色**只算一次**，average 与 luma 同源（luma 取未 boost 的那份
        //   —— boostSaturation 走 HSL 只抬饱和度、L 不变，所以两者亮度本就相同；这里仍显式
        //   用 raw 值，避免将来有人改 boost 的实现时把亮度一起带偏）。
        val rawAverage = averageColor(bitmap, 0, 0, width, height)
        return ArtworkDynamicPalette(
            cells = cells,
            average = rawAverage.boostSaturation(1.1f),
            luma = (0.2126f * rawAverage.red + 0.7152f * rawAverage.green + 0.0722f * rawAverage.blue)
                .coerceIn(0f, 1f),
        )
    }

    private fun Color.boostSaturation(multiplier: Float): Color {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(this.toArgb(), hsl)
        if (hsl[1] < 0.08f) return this
        hsl[1] = (hsl[1] * multiplier).coerceIn(0f, 1f)
        return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
    }

    private fun averageColor(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ): Color {
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0L

        // Sample every second pixel. A 160x160 input is already tiny and this
        // keeps palette extraction cheap enough to perform on every song swap.
        var y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                val pixel = bitmap.getPixel(x, y)
                red += (pixel shr 16) and 0xFF
                green += (pixel shr 8) and 0xFF
                blue += pixel and 0xFF
                count += 1
                x += 2
            }
            y += 2
        }

        if (count == 0L) return Color(0xFF5B4B45)
        return Color(
            red = (red.toFloat() / count / 255f).coerceIn(0f, 1f),
            green = (green.toFloat() / count / 255f).coerceIn(0f, 1f),
            blue = (blue.toFloat() / count / 255f).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }

}
