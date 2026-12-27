package com.lladlam.melox.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Shared, size-limited decoder for user-selected pictures. Run on a worker thread. */
internal class PreparedImage(val jpeg: ByteArray, val width: Int, val height: Int)

internal fun InputStream.limitedBytes(limit: Int): ByteArray {
    require(limit > 0)
    val buffer = ByteArray(32 * 1024)
    val result = ByteArrayOutputStream()
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(count > 0 && count <= limit - result.size()) { "文件过大或无法读取" }
        result.write(buffer, 0, count)
    }
    return result.toByteArray()
}

internal fun InputStream.preparePicture(limit: Int = 1280): PreparedImage {
    val data = limitedBytes(18 * 1024 * 1024)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, options)
    require(options.outWidth in 1..32768 && options.outHeight in 1..32768) { "图片格式或尺寸不支持" }
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > limit * 3 / 2) {
        options.inSampleSize *= 2
    }
    val orientation = runCatching {
        ExifInterface(data.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
    }.getOrDefault(1)
    var bitmap = requireNotNull(BitmapFactory.decodeByteArray(data, 0, data.size, options)) { "图片读取失败" }
    try {
        val ratio = (limit.toFloat() / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val matrix = Matrix().apply {
            postScale(ratio, ratio)
            if (orientation in listOf(2, 4, 5, 7)) postScale(-1f, 1f)
            when (orientation) {
                3, 4 -> postRotate(180f)
                5, 8 -> postRotate(-90f)
                6, 7 -> postRotate(90f)
            }
        }
        if (!matrix.isIdentity) {
            val scaled = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        val buffer = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, buffer)) { "无法编码图片" }
        return PreparedImage(buffer.toByteArray(), bitmap.width, bitmap.height)
    } finally { bitmap.recycle() }
}
