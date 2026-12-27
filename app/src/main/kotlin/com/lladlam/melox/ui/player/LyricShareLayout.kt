package com.lladlam.melox.ui.player

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextDirectionHeuristics
import android.text.TextUtils
import com.lladlam.melox.core.lyrics.LyricLine

private const val Gutter = 78
private const val Header = 340
private const val Footer = 100
private const val Limit = 4096
private const val PageLimit = 24

/** Positions come from Android's shaped paragraph. Breaks fall between visual
 * lines, never inside a grapheme, a surrogate pair or an Arabic joining run. */
internal class LyricShareLayout(lines: List<LyricLine>, val width: Int = 1080) {
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 40f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    internal data class Page(val first: Int, val end: Int, val height: Int)
    private val paragraph: StaticLayout
    val pages: List<Page>

    init {
        require(lines.isNotEmpty()) { "请至少选择一行歌词" }
        require(lines.size <= 2000 && lines.sumOf { it.text.length.toLong() } <= 64_000L) {
            "所选歌词过长，请分段生成或分享文本"
        }
        val body = lines.joinToString("\n") { it.text }
        paragraph = StaticLayout.Builder.obtain(body, 0, body.length, text, width - 2 * Gutter)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setIncludePad(true)
            .setLineSpacing(22f, 1f)
            .build()
        pages = buildList {
            var first = 0
            while (first < paragraph.lineCount) {
                require(size < PageLimit) { "歌词图片超过 $PageLimit 页，请分段生成或分享文本" }
                val y = paragraph.getLineTop(first)
                var end = first + 1
                while (end < paragraph.lineCount &&
                    paragraph.getLineBottom(end) - y <= Limit - Header - Footer) end++
                val height = paragraph.getLineBottom(end - 1) - y
                add(Page(first, end, Header + height + Footer))
                first = end
            }
        }
    }

    internal fun textOn(page: Page): String =
        paragraph.text.subSequence(paragraph.getLineStart(page.first), paragraph.getLineEnd(page.end - 1)).toString()

    fun draw(canvas: Canvas, page: Page, title: String, artist: String, index: Int) {
        val header = TextPaint(text).apply { textSize = 48f }
        val minor = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(207, 255, 255, 255)
            textSize = 31f
        }
        fun label(value: String, y: Float, paint: TextPaint) {
            val single = value.replace('\n', ' ').replace('\r', ' ')
            canvas.drawText(TextUtils.ellipsize(single, paint, (width - Gutter - 340).toFloat(),
                TextUtils.TruncateAt.END).toString(), 340f, y, paint)
        }
        label(title.ifBlank { "正在播放" }, 155f, header)
        label(artist, 215f, minor)
        val part = if (pages.size > 1) "     ${index + 1} / ${pages.size}" else ""
        label("Lunora Lyrics$part", 270f, minor)
        val save = canvas.save()
        canvas.clipRect(Gutter, Header, width - Gutter, page.height - Footer)
        canvas.translate(Gutter.toFloat(), (Header - paragraph.getLineTop(page.first)).toFloat())
        paragraph.draw(canvas)
        canvas.restoreToCount(save)
    }
}
