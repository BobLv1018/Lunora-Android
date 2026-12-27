package com.lladlam.melox.ui.player

import android.content.Context
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.network.MeloXMusicComment
import com.lladlam.melox.core.network.NeteaseSocialExtrasClient
import com.lladlam.melox.core.provider.qqmusic.QQComment
import com.lladlam.melox.core.provider.qqmusic.QQMusicApiClient
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.playback.PlaybackTrackIdentity
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun playerCommentsTrack(mediaId: String?): MusicResourceId? =
    mediaId?.let(PlaybackTrackIdentity::decode)?.takeIf { track ->
        when (track.sourceId.builtIn) {
            MusicSource.Netease -> (track.value.toLongOrNull() ?: 0L) > 0L
            MusicSource.QQMusic -> track.value.isNotBlank()
            else -> false
        }
    }

internal data class DiscussionItem(
    val id: String, val user: String, val avatar: String?, val date: String,
    val body: String, val likes: Long, val replies: Int,
)

internal data class DiscussionCursor(val offset: Int = 0, val time: Long = 0, val sequence: String = "")
internal data class DiscussionPage(val rows: List<DiscussionItem>, val total: Int, val next: DiscussionCursor?)

private fun MeloXMusicComment.item() = DiscussionItem(id.toString(), user, avatarUrl, timeText, content, likedCount, replyCount)
private fun QQComment.item() = DiscussionItem(id, author, avatar,
    if (timeSeconds in 1..253402300799L) Instant.ofEpochSecond(timeSeconds).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    else "", content, likes, replies)

internal interface DiscussionSource {
    suspend fun load(hot: Boolean, root: String?, cursor: DiscussionCursor): DiscussionPage
    suspend fun send(body: String, parent: String?)
}

internal class SongDiscussion(
    private val context: Context,
    private val track: MusicResourceId,
    numericId: Long?,
) : DiscussionSource {
    private val qq by lazy { QQMusicApiClient(sessionProvider = { QQMusicSessionStore.read(context) }) }
    private val netease by lazy { NeteaseSocialExtrasClient(cookieProvider = { NeteaseSessionStore.readCookie(context) }) }
    @Volatile private var songId = numericId
    private var firstPage: com.lladlam.melox.core.network.MeloXCommentsPage? = null

    override suspend fun load(hot: Boolean, root: String?, cursor: DiscussionCursor): DiscussionPage =
        withContext(Dispatchers.IO) {
            if (track.sourceId.builtIn == MusicSource.QQMusic) {
                val result = qq.discussion(track.value, songId, hot, root, cursor.offset, cursor.sequence)
                songId = result.songId
                val next = result.nextSequence?.takeUnless { it == cursor.sequence }
                    ?.let { DiscussionCursor(offset = cursor.offset + 1, sequence = it) }
                return@withContext DiscussionPage(result.items.map { it.item() }, result.total, next)
            }
            val id = track.value.toLong()
            if (root != null) {
                val replies = netease.songCommentReplies(id, root.toLong(), cursor.time.takeIf { it > 0 } ?: -1L)
                val next = if (replies.hasMore && replies.nextTime > 0 && replies.nextTime != cursor.time)
                    DiscussionCursor(time = replies.nextTime) else null
                return@withContext DiscussionPage(replies.replies.map { it.item() }, replies.totalCount, next)
            }
            val page = if (cursor.offset == 0) firstPage ?: netease.songComments(id).also { firstPage = it }
                else netease.songComments(id, cursor.offset, cursor.time)
            val featured = hot && page.hotComments.isNotEmpty()
            val rows = if (featured) page.hotComments else page.comments
            val next = if (!featured && page.hasMore && page.nextOffset > cursor.offset)
                DiscussionCursor(page.nextOffset, page.beforeTime) else null
            DiscussionPage(rows.map { it.item() }, page.totalCount, next)
        }

    override suspend fun send(body: String, parent: String?) = withContext(Dispatchers.IO) {
        if (track.sourceId.builtIn == MusicSource.QQMusic) {
            if (!QQMusicSessionStore.read(context).isLoggedIn) throw LoginNeeded()
            qq.postSongComment(songId ?: throw IOException("缺少歌曲编号"), body, parent)
        } else {
            if (!NeteaseSessionStore.containsMusicU(NeteaseSessionStore.readCookie(context))) throw LoginNeeded()
            netease.postSongComment(track.value.toLong(), body, parent)
            firstPage = null
        }
    }
    class LoginNeeded : IOException()
}

internal data class CommentMoment(val start: Int, val end: Int, val millis: Long)

private val clockPattern = Regex("""(?<![\d:：])(?:(\d{1,2})[:：])?(\d{1,2})[:：]([0-5]\d)(?![\d:：])""")

internal fun commentMoments(text: String, duration: Long): List<CommentMoment> =
    clockPattern.findAll(text).mapNotNull {
        val (hours, minutes, seconds) = it.destructured
        if (hours.isNotEmpty() && minutes.toInt() >= 60) return@mapNotNull null
        val ms = ((hours.toLongOrNull() ?: 0L) * 3600 + minutes.toLong() * 60 + seconds.toLong()) * 1000
        if (ms >= duration) null else CommentMoment(it.range.first, it.range.last + 1, ms)
    }.toList()
