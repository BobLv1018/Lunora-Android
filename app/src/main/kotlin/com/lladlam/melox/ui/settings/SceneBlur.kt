package com.lladlam.melox.ui.settings

import android.graphics.Bitmap
import coil3.size.Size
import coil3.transform.Transformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Static JPEG backgrounds on API 24–30. Coil caches a bounded thumbnail per setting.
 * The original image never goes through a render-time readback or a frame callback. */
internal class SceneBlur(private val radius: Int) : Transformation() {
    override val cacheKey = "lunora.scene.blur.1.$radius"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap = withContext(Dispatchers.Default) {
        val scaled = minOf(1f, 512f / maxOf(input.width, input.height))
        val w = (input.width * scaled).roundToInt().coerceAtLeast(1)
        val h = (input.height * scaled).roundToInt().coerceAtLeast(1)
        val thumb = Bitmap.createScaledBitmap(input, w, h, true)
        val pixels = IntArray(w * h)
        try { thumb.getPixels(pixels, 0, w, 0, 0, w, h) }
        finally { if (thumb !== input) thumb.recycle() }
        val scratch = IntArray(pixels.size)
        val window = (radius * maxOf(w,h) / 680f).roundToInt().coerceIn(1, 32)
        repeat(2) {
            ensureActive()
            smoothSceneRows(pixels, scratch, w, h, window)
            ensureActive()
            smoothSceneRows(scratch, pixels, h, w, window)
        }
        Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}

// Average and transpose. The next pass reuses the same contiguous read on the other axis.
// Inputs are normalized private JPEGs. Clamp edge samples instead of adding a dark border.
internal fun smoothSceneRows(src: IntArray, dest: IntArray, width: Int, height: Int, radius: Int) {
    require(width > 0 && height > 0 && width.toLong() * height == src.size.toLong())
    require(dest.size == src.size && dest !== src && radius in 0..32)
    val count = radius*2 + 1
    for (y in 0 until height) {
        val base = y * width
        var red = radius
        var green = radius
        var blue = radius
        for (k in -radius..radius) {
            val color = src[base + k.coerceIn(0,width-1)]
            red += (color ushr 16) and 255
            green += (color ushr 8) and 255
            blue += color and 255
        }
        for (x in 0 until width) {
            dest[x*height+y] = (255 shl 24) or ((red/count) shl 16) or ((green/count) shl 8) or (blue/count)
            val remove = src[base + (x-radius).coerceAtLeast(0)]
            val add = src[base + (x+radius+1).coerceAtMost(width-1)]
            red += ((add ushr 16) and 255) - ((remove ushr 16) and 255)
            green += ((add ushr 8) and 255) - ((remove ushr 8) and 255)
            blue += (add and 255) - (remove and 255)
        }
    }
}
