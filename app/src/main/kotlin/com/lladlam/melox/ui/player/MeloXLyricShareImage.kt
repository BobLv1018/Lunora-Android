package com.lladlam.melox.ui.player

import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Rect
import android.graphics.Path
import android.net.Uri
import android.graphics.Shader
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.ui.settings.MeloXCustomBackgroundStore
import com.lladlam.melox.ui.settings.MeloXPlayerBackgroundMode
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.toArgb

internal suspend fun shareLyricImage(
    context: Context,
    state: MeloXPlaybackUiState,
    lines: List<LyricLine>,
) {
    // Freeze the metadata at selection time. A track change during decoding
    // must not mix one song's cover with another song's title or share text.
    val title = state.title
    val artist = state.artist
    val source = state.artworkUrl
    val mode = MeloXSettingsRuntime.playerBackgroundMode
    val background = MeloXSettingsRuntime.customBackgroundPath
    val app = context.applicationContext
    val uris = withContext(Dispatchers.IO) {
        val layout = LyricShareLayout(lines)
        val (cover, palette) = ArtworkDynamicPaletteProvider.forShare(app, source)
        val custom = if (mode == MeloXPlayerBackgroundMode.CustomImage)
            MeloXCustomBackgroundStore.decodeSampled(background, layout.width) else null
        val output = arrayListOf<Uri>()
        val cacheFiles = mutableListOf<File>()
        val stamp = System.currentTimeMillis()
        try {
            layout.pages.forEachIndexed { index, page ->
                currentCoroutineContext().ensureActive()
                val filename = "Lunora-Lyrics-$stamp-${index + 1}.png"
                // Keep only one output surface alive, even for an entire song.
                val bitmap = Bitmap.createBitmap(layout.width, page.height, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bitmap)
                    drawShareBackdrop(canvas, mode, palette, cover, custom)
                    layout.draw(canvas, page, title, artist, index)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Lunora")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val uri = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                            ?: error("无法创建系统图片")
                        output.add(uri)
                        val stream = app.contentResolver.openOutputStream(uri) ?: error("无法写入系统图片")
                        stream.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "歌词图片编码失败" } }
                    } else {
                        val folder = File(app.cacheDir, "lyric_share").apply { mkdirs() }
                        val file = File.createTempFile("Lunora-Lyrics-$stamp-", ".png", folder)
                        cacheFiles.add(file)
                        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "歌词图片编码失败" } }
                        output.add(FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file))
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            currentCoroutineContext().ensureActive()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                output.forEach { uri ->
                    check(app.contentResolver.update(uri, ready, null, null) > 0) { "无法保存歌词图片" }
                }
            }
            output
        } catch (failure: Throwable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                output.forEach { runCatching { app.contentResolver.delete(it, null, null) } }
            } else {
                cacheFiles.forEach { runCatching { it.delete() } }
            }
            throw failure
        } finally {
            // Only the legacy wallpaper belongs to this export. Coil owns the cover.
            custom?.recycle()
        }
    }
    withContext(Dispatchers.Main.immediate) {
        context.startActivity(lyricImageChooser(uris, title, artist))
    }
}

/** Grant temporary access only through the chooser to the selected receiver. */
internal fun lyricImageChooser(uris: List<Uri>, title: String, artist: String): Intent {
    require(uris.isNotEmpty())
    val clips = ClipData("Lunora", arrayOf("image/png"), ClipData.Item(uris.first()))
    for (index in 1 until uris.size) clips.addItem(ClipData.Item(uris[index]))
    val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = "image/png"
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        putExtra(Intent.EXTRA_TEXT, "$title - $artist")
        clipData = clips
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, "分享歌词图片").apply {
        clipData = clips
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

private fun drawShareBackdrop(
    canvas: Canvas,
    mode: MeloXPlayerBackgroundMode,
    palette: ArtworkDynamicPalette,
    cover: Bitmap?,
    custom: Bitmap?,
) {
    val width = canvas.width
    val height = canvas.height
    when (mode) {
        MeloXPlayerBackgroundMode.FlowingLight -> {
            canvas.drawColor(palette.average.toArgb())
            val colors = palette.cells.ifEmpty { listOf(palette.average) }
            colors.forEachIndexed { index, color ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color.toArgb()
                    alpha = 135
                }
                val x = width * ((index % 3) + .5f) / 3f
                val y = height * ((index / 3) + .5f) / 3f
                canvas.drawCircle(x, y, width * .55f, paint)
            }
        }
        MeloXPlayerBackgroundMode.AppleLyrics -> {
            canvas.drawColor(palette.average.toArgb())
            cover?.let { source ->
                drawCenterCrop(canvas, source, RectF(0f, 0f, width.toFloat(), height.toFloat()), 118)
            }
        }
        MeloXPlayerBackgroundMode.BlurredArtwork -> {
            canvas.drawColor(Color.rgb(28, 28, 30))
            cover?.let { source -> drawCenterCrop(canvas, source, RectF(0f, 0f, width.toFloat(), height.toFloat()), 145) }
        }
        MeloXPlayerBackgroundMode.CustomImage -> {
            canvas.drawColor(Color.rgb(28, 28, 30))
            (custom ?: cover)?.let { source ->
                drawCenterCrop(canvas, source, RectF(0f, 0f, width.toFloat(), height.toFloat()), 145)
            }
        }
    }
    val overlay = Paint().apply {
        shader = android.graphics.LinearGradient(
            0f, 0f, 0f, height.toFloat(), Color.argb(146, 0, 0, 0), Color.argb(190, 0, 0, 0), Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlay)

    val coverRect = RectF(72f, 70f, 292f, 290f)
    val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(55, 255, 255, 255) }
    canvas.drawRoundRect(coverRect, 34f, 34f, coverPaint)
    cover?.let { source ->
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(coverRect, 34f, 34f, Path.Direction.CW) })
        drawCenterCrop(canvas, source, coverRect, 255)
        canvas.restore()
    }
}

private fun drawCenterCrop(canvas: Canvas, bitmap: Bitmap, target: RectF, alpha: Int) {
    val scale = maxOf(target.width() / bitmap.width, target.height() / bitmap.height)
    val sourceWidth = target.width() / scale
    val sourceHeight = target.height() / scale
    val left = (bitmap.width - sourceWidth) / 2f
    val top = (bitmap.height - sourceHeight) / 2f
    canvas.drawBitmap(
        bitmap,
        Rect(left.toInt(), top.toInt(), (left + sourceWidth).toInt(), (top + sourceHeight).toInt()),
        target,
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha },
    )
}
