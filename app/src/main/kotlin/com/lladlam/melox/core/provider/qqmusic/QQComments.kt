package com.lladlam.melox.core.provider.qqmusic

import java.io.IOException
import org.json.JSONObject

internal const val QQ_COMMENTS_LIMIT = 20

internal data class QQComment(
    val id: String,
    val author: String,
    val content: String,
    val likes: Long,
    val timeSeconds: Long,
    val avatar: String? = null,
    val replies: Int = 0,
)

internal data class QQDiscussionPage(
    val songId: Long,
    val items: List<QQComment>,
    val total: Int,
    val nextSequence: String?,
)

internal fun parseQQDiscussion(data: JSONObject, songId: Long, replies: Boolean): QQDiscussionPage {
    if (data.optInt("SubCode", 0) != 0) throw IOException("QQ 音乐评论暂时不可用")
    val section = data.optJSONObject("CommentList") ?: throw IOException("评论数据不完整")
    val rows = section.optJSONArray("Comments")
    val count = rows?.length() ?: 0
    if (rows == null && section.optInt("Total", -1) != 0) throw IOException("缺少评论列表")
    val items = buildList {
        for (i in 0 until count) {
            val row = rows?.optJSONObject(i) ?: continue
            val id = row.optString("CmId")
            val text = row.optString("Content").replace("\\n", "\n").trim()
            if (id.isBlank() || id == "null" || text.isBlank()) continue
            val avatar = row.optString("Avatar").replaceFirst("http://", "https://")
                .takeIf { it.startsWith("https://") }
            add(QQComment(id, row.optString("Nick").ifBlank { "QQ 音乐用户" }, text,
                row.optLong("PraiseNum").coerceAtLeast(0), row.optLong("PubTime"), avatar,
                row.optInt("ReplyCnt").coerceAtLeast(0)))
        }
    }.distinctBy { it.id }
    val total = section.optInt("Total", items.size)
    // SeqNo is a service cursor. It must not pass through a floating point number.
    val next = if (section.optInt("HasMore") == 1 && count > 0) {
        rows?.optJSONObject(count - 1)?.optString("SeqNo")?.takeIf { it.isNotBlank() }
    } else null
    return QQDiscussionPage(songId, items, (if (replies) total else data.optInt("TotalCmNum", total))
        .coerceAtLeast(items.size), next)
}

internal data class QQCommentPage(
    val songId: Long,
    val hot: List<QQComment>,
    val latest: List<QQComment>,
    val total: Int,
    val hasMore: Boolean,
)

internal fun parseQQComments(root: JSONObject, songId: Long, page: Int): QQCommentPage {
    if (root.optInt("code", -1) != 0 || root.optLong("topid", songId) != songId) {
        throw IOException("QQ 音乐评论暂时不可用")
    }
    val latest = root.optJSONObject("comment") ?: throw IOException("评论数据不完整")
    fun parse(section: JSONObject?): List<QQComment> {
        val rows = section?.optJSONArray("commentlist") ?: return emptyList()
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val id = row.optString("commentid").takeIf { it.isNotBlank() } ?: continue
                // Replies have their own opaque ID. Never pair the parent body with the reply author.
                val nested = row.optJSONArray("middlecommentcontent")
                val reply = nested?.let { list ->
                    (0 until list.length()).firstNotNullOfOrNull { i ->
                        list.optJSONObject(i)?.takeIf { it.optString("subcommentid") == id }
                    }
                }
                val body = reply?.optString("subcommentcontent") ?: row.optString("rootcommentcontent")
                if (body.isBlank()) continue
                val name = reply?.optString("replynick") ?: row.optString("rootcommentnick").ifBlank { row.optString("nick") }
                add(QQComment(id, name.ifBlank { "QQ 音乐用户" }, body, row.optLong("praisenum"), row.optLong("time")))
            }
        }.distinctBy { it.id }
    }
    val hot = if (page == 0) parse(root.optJSONObject("hot_comment")) else emptyList()
    val comments = parse(latest)
    val total = latest.optInt("commenttotal", comments.size)
    return QQCommentPage(songId, hot, comments, total, comments.isNotEmpty() && (page + 1) * QQ_COMMENTS_LIMIT < total)
}
