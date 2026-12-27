package com.lladlam.melox.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val LocalOpenPlayerComments = compositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun PlayerCommentsPanel(state: MeloXPlaybackUiState, modifier: Modifier, ink: Color = Color.White) {
    val track = remember(state.mediaId) { playerCommentsTrack(state.mediaId) } ?: return
    val app = LocalContext.current.applicationContext
    key(track) {
        val source = remember {
            SongDiscussion(app, track, state.qqMetadata?.takeIf { it.songMid == track.value }?.numericSongId)
        }
        DiscussionContent(source, track.sourceId.displayName, state.durationMs, modifier, ink) { position ->
            if (playerCommentsTrack(state.mediaId) == track) state.seekTo(position)
        }
    }
}

@Composable
internal fun DiscussionContent(
    source: DiscussionSource, service: String, duration: Long, modifier: Modifier, ink: Color, seek: (Long) -> Unit,
) {
    var hot by remember { mutableStateOf(true) }
    var thread by remember { mutableStateOf<DiscussionItem?>(null) }
    var target by remember { mutableStateOf<DiscussionItem?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var sending by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    val parent = thread
    val listState = key(hot) { rememberLazyListState() }
    val activeList = if (parent == null) listState else key(parent.id) { rememberLazyListState() }
    val muted = ink.copy(alpha = .68f)
    fun closeThread() {
        focus.clearFocus()
        target = null
        thread = null
    }
    BackHandler(enabled = parent != null || target != null) {
        if (target != null) {
            focus.clearFocus()
            target = null
        } else closeThread()
    }
    Column(modifier) {
        key(hot, parent?.id, revision) {
            var result by remember { mutableStateOf<DiscussionPage?>(null) }
            var cursor by remember { mutableStateOf(DiscussionCursor()) }
            var failed by remember { mutableStateOf(false) }
            var attempt by remember { mutableIntStateOf(0) }
            LaunchedEffect(cursor, attempt) {
                failed = false
                try {
                    val next = source.load(hot, parent?.id, cursor)
                    val old = result?.rows.orEmpty()
                    val merged = (old + next.rows).distinctBy { it.id }
                    result = next.copy(rows = merged, next = next.next.takeIf { merged.size > old.size })
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (parent == null) "评论" else "回复", color = ink, fontSize = 17.sp,
                        lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                    val total = result?.total ?: parent?.replies
                    Text(if (total == null) service else "共 $total 条", fontSize = 14.sp,
                        lineHeight = 18.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (parent == null) {
                    Row(Modifier.background(ink.copy(alpha = .08f), RoundedCornerShape(14.dp)).padding(2.dp)) {
                        listOf("最热", "默认").forEachIndexed { index, label ->
                            val selected = hot == (index == 0)
                            Text(label, color = if (selected) ink else muted, fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp, lineHeight = 17.sp,
                                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                                    .background(ink.copy(alpha = if (selected) .18f else 0f))
                                    .clickable(enabled = !selected && !sending) {
                                        hot = index == 0
                                        target = null
                                        focus.clearFocus()
                                    }.padding(horizontal = 13.dp, vertical = 8.dp))
                        }
                    }
                } else {
                    Text("返回评论", color = ink, fontSize = 14.sp,
                        modifier = Modifier.clickable(enabled = !sending) { closeThread() }.padding(10.dp))
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = activeList,
                contentPadding = PaddingValues(top = 10.dp, bottom = 6.dp)) {
                if (parent != null) item("root") {
                    Text(parent.user + " · " + parent.body, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        fontSize = 14.sp, lineHeight = 20.sp, color = muted,
                        modifier = Modifier.fillMaxWidth().background(ink.copy(alpha = .08f), RoundedCornerShape(12.dp)).padding(10.dp))
                }
                items(result?.rows.orEmpty(), key = { "comment-" + it.id }) { item ->
                    DiscussionRow(item, ink, duration, seek, showReplies = parent == null,
                        onReplies = {
                            if (!sending) {
                                focus.clearFocus()
                                target = null
                                thread = item
                            }
                        },
                        onReply = {
                            if (!sending) {
                                target = item
                                notice = ""
                                field.requestFocus()
                            }
                        })
                }
                item("footer") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        val next = result?.next
                        when {
                            failed -> Text("加载失败，点此重试", color = ink,
                                modifier = Modifier.clickable { attempt++ }.padding(10.dp))
                            result == null || next != null -> {
                                CircularProgressIndicator(Modifier.size(19.dp), color = muted, strokeWidth = 2.dp)
                                if (next != null) LaunchedEffect(next) { cursor = next }
                            }
                            result?.rows.isNullOrEmpty() -> Text(if (parent == null) "还没有评论" else "暂无回复",
                                fontSize = 14.sp, color = muted)
                        }
                    }
                }
            }
        }
        if (notice.isNotBlank() || target != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(notice.ifBlank { "回复 " + target?.user.orEmpty() }, color = muted, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(if (target == null) "关闭" else "取消回复", color = ink, fontSize = 12.sp,
                    modifier = Modifier.clickable(enabled = !sending) { target = null; notice = "" }.padding(5.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val recipient = target ?: parent
            BasicTextField(
                value = draft, onValueChange = { if (it.length <= 300) { draft = it; notice = "" } },
                enabled = !sending, maxLines = 3, cursorBrush = SolidColor(ink),
                textStyle = TextStyle(color = ink, fontSize = 15.sp, lineHeight = 19.sp),
                modifier = Modifier.weight(1f).focusRequester(field)
                    .semantics { contentDescription = "在$service 发表评论" }
                    .background(ink.copy(alpha = .12f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 15.dp, vertical = 10.dp),
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) Text(recipient?.let { "回复 " + it.user } ?: "说点什么…",
                            color = muted, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        inner()
                    }
                },
            )
            val enabled = !sending && draft.isNotBlank()
            Text(if (sending) "发送中" else "发送", color = if (enabled) ink else ink.copy(alpha = .48f),
                fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).background(ink.copy(alpha = if (enabled) .23f else .10f))
                    .clickable(enabled = enabled) {
                        if (sending) return@clickable
                        val body = draft.trim()
                        sending = true
                        focus.clearFocus()
                        scope.launch {
                            try {
                                source.send(body, recipient?.id)
                                draft = ""
                                target = null
                                notice = "已发送至$service"
                                if (parent == null && recipient == null) hot = false
                                revision++
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: SongDiscussion.LoginNeeded) {
                                notice = "请先登录$service"
                            } catch (_: Exception) {
                                notice = "发送未确认，请检查后再试"
                            } finally {
                                sending = false
                            }
                        }
                    }.padding(horizontal = 17.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun DiscussionRow(
    item: DiscussionItem, ink: Color, duration: Long, seek: (Long) -> Unit, showReplies: Boolean,
    onReplies: () -> Unit, onReply: () -> Unit,
) {
    val muted = ink.copy(alpha = .68f)
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(ink.copy(alpha = .22f))) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(ink.copy(alpha = .75f), size.width * .17f, Offset(size.width * .5f, size.height * .38f))
                drawCircle(ink.copy(alpha = .75f), size.width * .36f, Offset(size.width * .5f, size.height))
            }
            if (item.avatar != null) AsyncImage(item.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(item.user, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                Text(item.date, fontSize = 11.sp, color = ink.copy(alpha = .51f), maxLines = 1,
                    modifier = Modifier.padding(start = 7.dp))
            }
            var expanded by remember(item.body) { mutableStateOf(false) }
            var overflow by remember(item.body) { mutableStateOf(false) }
            val onSeek by rememberUpdatedState(seek)
            val body = remember(item.body, ink, duration) {
                buildAnnotatedString {
                    append(item.body)
                    for (moment in commentMoments(item.body, duration)) {
                        addLink(LinkAnnotation.Clickable("seek", TextLinkStyles(
                            style = SpanStyle(color = ink, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline),
                        )) { onSeek(moment.millis) }, moment.start, moment.end)
                    }
                }
            }
            Text(body, fontSize = 16.sp, lineHeight = 22.sp, color = ink, modifier = Modifier.padding(top = 3.dp),
                maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
            if (overflow) Text(if (expanded) "收起" else "展开", color = muted, fontSize = 13.sp,
                modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 4.dp))
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(item.likes.toString() + " 赞", fontSize = 12.sp, color = muted)
                if (showReplies && item.replies > 0) Text("查看 " + item.replies + " 条回复",
                    fontSize = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, false).clickable(onClick = onReplies).padding(vertical = 6.dp))
                Text("↩ 回复", fontSize = 12.sp, color = muted,
                    modifier = Modifier.clickable(onClick = onReply).padding(vertical = 6.dp))
            }
        }
    }
}
