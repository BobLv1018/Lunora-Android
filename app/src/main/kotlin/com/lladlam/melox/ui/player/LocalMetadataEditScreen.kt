package com.lladlam.melox.ui.player

import com.lladlam.melox.ui.onUiFailure

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lladlam.melox.R
import com.lladlam.melox.core.lyrics.AmlldbLyricsClient
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.network.NeteaseSearchClient
import com.lladlam.melox.core.provider.local.LocalAudioTagWriter
import com.lladlam.melox.core.provider.local.LocalLibraryRevision
import com.lladlam.melox.core.provider.local.LocalMetadataPayload
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.core.provider.local.LocalRecognitionCoordinator
import com.lladlam.melox.ui.theme.meloXAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lladlam.melox.core.provider.local.LocalArtworkStore
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import com.lladlam.melox.core.preparePicture
import com.lladlam.melox.core.limitedBytes
import com.lladlam.melox.core.lyrics.LyricFileParser
import com.lladlam.melox.core.lyrics.editableLyrics
import com.lladlam.melox.core.lyrics.shiftedBy
import com.lladlam.melox.core.provider.local.TagWritePermission

data class CoverCandidate(
    val title: String,
    val artist: String,
    val artworkUrl: String,
)

@Composable
fun LocalMetadataEditScreen(
    fileKey: String,
    onBack: () -> Unit,
    onSaved: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { LocalMusicRepository(context) }
    var lookup by remember(fileKey) { mutableStateOf<com.lladlam.melox.core.provider.local.LocalTrackRecord?>(null) }
    LaunchedEffect(fileKey) {
        lookup = try {
            withContext(Dispatchers.IO) { repository.track(fileKey) }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            Toast.makeText(context, "读取本地歌曲信息失败，请稍后重试", Toast.LENGTH_SHORT).show()
            null
        }
        if (lookup == null) onBack()
    }
    val record = lookup ?: run {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val draft = rememberEditorDraft(context, record)
    var title by draft.title
    var artist by draft.artist
    var album by draft.album
    var albumArtist by draft.albumArtist
    var genre by draft.genre
    var date by draft.date
    val lyricsDraft = draft.lyrics
    val artworkUri = record.artworkUri
    var artistTouched by draft.artistTouched
    var genreTouched by draft.genreTouched
    var dateTouched by draft.dateTouched
    var picture by draft.picture
    var match by draft.match
    var writeFile by draft.writeFile
    var isSaving by remember { mutableStateOf(false) }
    var isRecognizing by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var extrasReady by remember { mutableStateOf(false) }
    var recover by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var permission by remember { mutableStateOf<TagWritePermission?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var approved by remember { mutableStateOf(false) }
    var requestingWritePermission by remember { mutableStateOf(false) }
    val supported = LocalAudioTagWriter.supports(record)
    val busy = isSaving || isRecognizing || importing || permission != null || requestingWritePermission
    var discardPrompt by remember { mutableStateOf(false) }
    fun leave() {
        if (isSaving || permission != null || requestingWritePermission) return
        if (draft.changed(record)) discardPrompt = true else onBack()
    }
    BackHandler { leave() }
    if (discardPrompt) AlertDialog(
        onDismissRequest = { discardPrompt = false },
        title = { Text("放弃未保存的修改？") },
        text = { Text("返回后，本次修改的歌曲信息、封面和歌词将不会保留。") },
        confirmButton = { TextButton(onClick = onBack) { Text("放弃修改") } },
        dismissButton = { TextButton(onClick = { discardPrompt = false }) { Text("继续编辑") } },
    )

    LaunchedEffect(fileKey) {
        val (backup, extra) = withContext(Dispatchers.IO) {
            LocalAudioTagWriter.needsRecovery(context, record) to
                runCatching { LocalAudioTagWriter.readExtras(context, record) }.getOrNull()
        }
        recover = backup
        if (extra != null) {
            if (!artistTouched && record.albumArtist == null && albumArtist.isBlank()) albumArtist = extra[0]
            if (!genreTouched && record.genre == null && genre.isBlank()) genre = extra[1]
            if (!dateTouched && record.year == null && date.isBlank()) date = extra[2]
        }
        extrasReady = true
    }

    fun failed(t: Throwable) {
        error = t.message?.take(180) ?: "操作失败，请重试"
        Toast.makeText(context, error, Toast.LENGTH_LONG).show()
    }

    fun importPart(action: suspend () -> Unit) {
        if (busy) return
        importing = true
        error = null
        scope.launch {
            try { runCatching { action() }.onUiFailure { failed(it) } }
            finally { importing = false }
        }
    }

    suspend fun remotePicture(url: String) = withContext(Dispatchers.IO) {
        val request = okhttp3.Request.Builder().url(url).build()
        com.lladlam.melox.core.network.MeloXHttpClient.shared.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "封面下载失败" }
            response.body.byteStream().use { it.preparePicture() }
        }
    }

    fun save() {
        if (isSaving || isRecognizing || importing || !extrasReady) return
        isSaving = true
        error = null
        val selected = picture
        val writing = writeFile
        val recovery = recover
        val titleValue = title.trim()
        val artistValue = artist.trim()
        val albumValue = album.trim()
        val changed = lyricsDraft.changed
        val newArtist = albumArtist.trim()
        val newGenre = genre.trim()
        val newDate = date.trim()
        val trackId = match
        val cover = artworkUri
        scope.launch {
            try {
                runCatching {
                    withContext(Dispatchers.IO) {
                        require(recovery || titleValue.isNotBlank()) { "请输入歌曲名称" }
                        val doc = if (changed && !recovery) lyricsDraft.document() else null
                        require(recovery || !changed || lyricsDraft.text.isBlank() || doc != null) { "歌词格式无法识别" }
                        val newUri = if (selected != null && !recovery)
                            LocalArtworkStore.persist(context, selected.jpeg) else cover
                        val payload = LocalMetadataPayload(
                            title = titleValue, artist = artistValue, album = albumValue,
                            albumArtist = newArtist.takeIf { artistTouched || record.albumArtist != null },
                            genre = newGenre.takeIf { genreTouched || record.genre != null },
                            date = newDate.takeIf { dateTouched || record.year != null },
                            lyrics = if (changed) doc?.editableLyrics().orEmpty() else null,
                            artworkBytes = selected?.jpeg, width = selected?.width ?: 0, height = selected?.height ?: 0,
                        )
                        LocalAudioTagWriter.save(context, record, payload, newUri, doc, changed, trackId, writing, recovery)
                    }
                }.onSuccess {
                    val notice = when {
                        recovery -> "已恢复原文件，请重新扫描曲库"
                        writing -> "音频文件已校验，曲库已更新"
                        else -> "已保存到本机曲库"
                    }
                    Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
                    onSaved()
                    onBack()
                }.onUiFailure {
                    if (it is TagWritePermission && !approved) permission = it
                    else {
                        approved = false
                        failed(it)
                        recover = withContext(Dispatchers.IO) { LocalAudioTagWriter.needsRecovery(context, record) }
                    }
                }
            } finally { isSaving = false }
        }
    }

    fun writePermissionResult(ok: Boolean, sameRequest: Boolean) {
        if (!ok) {
            error = if (recover) "未获得恢复权限，原始备份已保留"
                else "未授权修改文件，可关闭写入开关后仅保存到曲库"
        } else if (sameRequest && extrasReady && (recover || lyricsDraft.ready)) {
            approved = true
            save()
        } else {
            message = "已获得授权，请核对内容后再次保存"
        }
    }
    val requestWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val sameRequest = requestingWritePermission
        requestingWritePermission = false
        writePermissionResult(granted, sameRequest)
    }
    fun saveWithPermission() {
        if (busy) return
        val permissionName = android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        if ((writeFile || recover) && android.os.Build.VERSION.SDK_INT <= 28 &&
            Uri.parse(record.contentUri).authority == android.provider.MediaStore.AUTHORITY &&
            context.checkSelfPermission(permissionName) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestingWritePermission = true
            runCatching { requestWrite.launch(permissionName) }
                .onUiFailure { requestingWritePermission = false; failed(it) }
        } else save()
    }
    val grantWrite = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val originalRequest = permission != null
        permission = null
        writePermissionResult(result.resultCode == android.app.Activity.RESULT_OK, originalRequest)
    }
    LaunchedEffect(permission) {
        val pending = permission ?: return@LaunchedEffect
        runCatching {
            grantWrite.launch(androidx.activity.result.IntentSenderRequest.Builder(pending.request).build())
        }.onUiFailure { permission = null; failed(it) }
    }

    // 在线搜索封面 Modal Sheet
    var showCoverSearchDialog by remember { mutableStateOf(false) }
    var coverSearchQuery by remember { mutableStateOf("$title $artist".trim()) }
    var coverCandidates by remember { mutableStateOf<List<CoverCandidate>>(emptyList()) }
    var isSearchingCovers by remember { mutableStateOf(false) }

    // 在线搜索歌词 Modal Sheet
    var showLyricsSearchDialog by remember { mutableStateOf(false) }
    var lyricsSearchQuery by remember { mutableStateOf("$title $artist".trim()) }
    var lyricsCandidates by remember { mutableStateOf<List<SearchSong>>(emptyList()) }
    var isSearchingLyrics by remember { mutableStateOf(false) }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) importPart {
            picture = withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openInputStream(uri)).use { it.preparePicture() }
            }
        }
    }

    val importLyrics = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importPart {
            val doc = withContext(Dispatchers.IO) {
                val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { it.limitedBytes(512 * 1024) }
                LyricFileParser.parse(bytes).also { require(it.lines.size in 1..5000) { "无法读取歌词，或歌词行数过多" } }
            }
            lyricsDraft.replace(doc)
            message = "已导入 ${doc.lines.size} 行" + if (doc.isUnsynchronized) " · 纯文本" else " · 已同步时间轴"
        }
    }
    val exportLyrics = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) importPart {
            val text = lyricsDraft.text
            withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(text) }
            }
            Toast.makeText(context, "已导出歌词", Toast.LENGTH_SHORT).show()
        }
    }
    fun shift(delta: Long) {
        importPart {
            val doc = withContext(Dispatchers.Default) {
                requireNotNull(lyricsDraft.document()) { "请先导入带时间标签的歌词" }.shiftedBy(delta)
            }
            lyricsDraft.replace(doc)
            message = "整首已" + (if (delta < 0L) "提前 " else "延后 ") + kotlin.math.abs(delta) + " 毫秒"
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // 全屏顶栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { leave() }, enabled = !isSaving && permission == null) {
                        Text("←", fontSize = 24.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "编辑歌曲信息",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = record.displayName,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 200.dp),
                        )
                    }
                }

                Button(
                    onClick = { saveWithPermission() },
                    enabled = !busy && extrasReady && (recover || lyricsDraft.ready && title.isNotBlank()),
                    colors = ButtonDefaults.buttonColors(containerColor = meloXAccent()),
                ) {
                    Text(if (isSaving) "保存中…" else if (recover) "恢复" else "保存")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // 主表单滚动区域
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                .navigationBarsPadding().imePadding().padding(horizontal = 20.dp),
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
            item {
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (recover) "检测到中断的文件写入" else "同时写入音频文件",
                                modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            if (!recover) androidx.compose.material3.Switch(
                                checked = writeFile, enabled = supported && !busy,
                                onCheckedChange = { writeFile = it; error = null },
                            )
                        }
                        Text(when {
                            recover -> "点恢复将使用上次写入前保存的原始备份覆盖本文件，请确认文件未被其他应用替换。"
                            !supported -> "此格式仅支持保存在本机曲库，原始文件保持不变。"
                            writeFile -> "将同时写入此前在曲库中修改过的封面与歌词。保存时备份原文件并校验音频。逐字和声保留在曲库，文件歌词使用 LRC。"
                            else -> "更改默认只保存在本机曲库。开启后还将修改原文件，可能需要系统授权。"
                        }, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                        if (importing) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
            }
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "专辑封面",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                AsyncImage(
                                model = picture?.jpeg ?: artworkUri,
                                    contentDescription = "封面",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(100.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .clickable(enabled = !busy) { galleryLauncher.launch("image/*") },
                                )

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { galleryLauncher.launch("image/*") }, enabled = !busy,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface),
                                    ) {
                                        Text("相册自选封面", fontSize = 13.sp)
                                    }

                                    Button(
                                        enabled = !busy,
                                        onClick = {
                                            coverSearchQuery = "$title $artist".trim()
                                            showCoverSearchDialog = true
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface),
                                    ) {
                                        Text("在线搜索封面", fontSize = 13.sp)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            isRecognizing = true
                                            scope.launch {
                                                runCatching {
                                                    LocalRecognitionCoordinator(context).recognize(fileKey)
                                                }.onSuccess { outcome ->
                                                    val song = outcome.matched
                                                    if (song == null) {
                                                        failed(IllegalStateException("没有匹配到相同版本"))
                                                    } else {
                                                        title = song.name
                                                        artist = song.artists
                                                        album = song.album
                                                        match = song.id
                                                        if (!lyricsDraft.changed) outcome.local.cachedLyrics?.let { lyricsDraft.replace(it) }
                                                        if (picture == null && song.artworkUrl != null) runCatching {
                                                            picture = remotePicture(song.artworkUrl)
                                                        }.onUiFailure { failed(it) }
                                                        Toast.makeText(context, "已补全，保存后生效", Toast.LENGTH_SHORT).show()
                                                    }
                                                }.onUiFailure { failed(it) }
                                                isRecognizing = false
                                            }
                                        },
                                        enabled = !busy && lyricsDraft.ready,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(if (isRecognizing) "识别中..." else "一键云端识别补全", fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. 基础标签字段
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "基础标签字段",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )

                            OutlinedTextField(
                                value = title, enabled = !busy,
                                onValueChange = { title = it },
                                label = { Text("歌曲标题 (TITLE)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            )

                            OutlinedTextField(
                                value = artist, enabled = !busy,
                                onValueChange = { artist = it },
                                label = { Text("歌手 (ARTIST)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            )

                            OutlinedTextField(
                                value = album, enabled = !busy,
                                onValueChange = { album = it },
                                label = { Text("专辑 (ALBUM)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            )

                            OutlinedTextField(
                                value = albumArtist, enabled = !busy,
                            onValueChange = { albumArtist = it; artistTouched = true },
                                label = { Text("专辑艺术家 (ALBUMARTIST)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                OutlinedTextField(
                                    value = genre, enabled = !busy,
                                onValueChange = { genre = it; genreTouched = true },
                                    label = { Text("流派 (GENRE)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = date, enabled = !busy,
                                onValueChange = { date = it; dateTouched = true },
                                    label = { Text("年份 (DATE)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                // 3. 歌词编辑与在线搜歌词卡片
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "歌词元数据",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )

                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        lyricsSearchQuery = "$title $artist".trim()
                                        showLyricsSearchDialog = true
                                    },
                                ) {
                                    Text("在线搜索歌词", fontSize = 13.sp)
                                }
                            }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { importLyrics.launch(arrayOf("*/*")) }, enabled = !busy && lyricsDraft.ready) {
                                Text("导入歌词")
                            }
                            TextButton(onClick = { exportLyrics.launch(title.take(60).replace('/', '_') + ".lrc") },
                                enabled = !busy && lyricsDraft.text.isNotBlank()) { Text("导出 LRC") }
                        }
                        OutlinedTextField(
                            value = lyricsDraft.text,
                            enabled = !busy && lyricsDraft.ready,
                            onValueChange = { if (it.length <= 512 * 1024) { lyricsDraft.text = it; message = null } },
                                label = { Text("歌词文本 (LRC/逐字同步)") },
                                minLines = 5,
                            maxLines = 10,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("整体校时 · 毫秒", modifier = Modifier.padding(top = 12.dp), fontSize = 13.sp)
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(listOf(-1000L, -100L, 100L, 1000L)) { delta ->
                                OutlinedButton(onClick = { shift(delta) }, enabled = !busy && lyricsDraft.ready,
                                    contentPadding = PaddingValues(horizontal = 12.dp)) {
                                    Text(if (delta > 0) "+$delta" else delta.toString())
                                }
                            }
                        }
                        message?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
    }

    // 在线搜索封面弹窗
    if (showCoverSearchDialog) {
        AlertDialog(
            onDismissRequest = { showCoverSearchDialog = false },
            title = { Text("在线搜索专辑封面") },
            text = {
                Column {
                    OutlinedTextField(
                        value = coverSearchQuery,
                        onValueChange = { coverSearchQuery = it },
                        label = { Text("搜索关键字") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    )

                    Button(
                        onClick = {
                            isSearchingCovers = true
                            scope.launch {
                                runCatching {
                                    val client = NeteaseSearchClient(cookieProvider = { "" })
                                    val songs = client.searchSongs(coverSearchQuery, limit = 12)
                                    songs.mapNotNull { song ->
                                        song.artworkUrl?.let { CoverCandidate(song.name, song.artists, it) }
                                    }
                                }.onSuccess { candidates ->
                                    coverCandidates = candidates
                                }.onUiFailure { failed(it) }
                                isSearchingCovers = false
                            }
                        },
                        enabled = !isSearchingCovers,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (isSearchingCovers) "搜索中..." else "搜索封面")
                    }

                    if (coverCandidates.isNotEmpty()) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            modifier = Modifier.height(260.dp).padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(coverCandidates) { candidate ->
                                AsyncImage(
                                    model = candidate.artworkUrl,
                                    contentDescription = candidate.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                                showCoverSearchDialog = false
                                                importPart { picture = remotePicture(candidate.artworkUrl) }
                                        },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCoverSearchDialog = false }) {
                    Text("关闭")
                }
            },
        )
    }

    // 在线搜索歌词弹窗
    if (showLyricsSearchDialog) {
        AlertDialog(
            onDismissRequest = { showLyricsSearchDialog = false },
            title = { Text("在线搜索匹配歌词") },
            text = {
                Column {
                    OutlinedTextField(
                        value = lyricsSearchQuery,
                        onValueChange = { lyricsSearchQuery = it },
                        label = { Text("搜索关键字") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    )

                    Button(
                        onClick = {
                            isSearchingLyrics = true
                            scope.launch {
                                runCatching {
                                    val client = NeteaseSearchClient(cookieProvider = { "" })
                                    client.searchSongs(lyricsSearchQuery, limit = 15)
                                }.onSuccess { songs ->
                                    lyricsCandidates = songs
                                }.onUiFailure { failed(it) }
                                isSearchingLyrics = false
                            }
                        },
                        enabled = !isSearchingLyrics,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (isSearchingLyrics) "搜索中..." else "搜索歌词")
                    }

                    if (lyricsCandidates.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier.height(240.dp).padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(lyricsCandidates) { song ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            importPart {
                                                val doc = AmlldbLyricsClient().lyrics(song.id)
                                                require(doc != null && doc.lines.isNotEmpty()) { "未找到这首歌的有效歌词" }
                                                lyricsDraft.replace(doc)
                                                showLyricsSearchDialog = false
                                                message = "已填入歌词，保存后生效"
                                            }
                                        },
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(song.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text(song.artists, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLyricsSearchDialog = false }) {
                    Text("关闭")
                }
            },
        )
    }
}
