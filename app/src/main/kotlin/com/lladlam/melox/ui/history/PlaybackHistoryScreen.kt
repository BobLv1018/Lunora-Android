package com.lladlam.melox.ui.history

import com.lladlam.melox.ui.library.*

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lladlam.melox.R
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.model.SourceId
import com.lladlam.melox.core.music.provider.MeloXLegacyUiBridge
import com.lladlam.melox.playback.*
import com.lladlam.melox.ui.MeloXBottomContentClearance
import com.lladlam.melox.ui.glass.*
import com.lladlam.melox.ui.layout.rememberMeloXStableStatusBarHeight
import com.lladlam.melox.ui.onUiFailure
import com.lladlam.melox.ui.player.LocalMeloXPlaybackState
import com.lladlam.melox.ui.player.LocalMeloXPlayerOrigin
import com.lladlam.melox.ui.player.MeloXSongActionsOverlay
import com.lladlam.melox.ui.search.SearchSwipeSongRow
import com.lladlam.melox.ui.theme.meloXAccent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
internal fun PlaybackHistoryScreen(local: Boolean, preferred: SourceId) {
    val context = LocalContext.current.applicationContext
    var refresh by remember { mutableIntStateOf(0) }
    var sources by remember(local, preferred, refresh) { mutableStateOf<List<HistoryScope>?>(null) }
    var failed by remember(local, preferred, refresh) { mutableStateOf(false) }
    var choice by rememberSaveable(local, preferred.value) { mutableStateOf<String?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    LaunchedEffect(local, preferred, refresh) {
        runCatching { PlaybackHistory.sources(context, local, preferred) }
            .onSuccess { sources = it }
            .onUiFailure { failed = true }
    }

    val accounts = sources.orEmpty()
    val active = accounts.firstOrNull { it.source.value == choice } ?: accounts.firstOrNull()
    val title = if (local) stringResource(R.string.history_local) else active?.title
    val showCloud = !local && active != null && PlaybackHistory.supportsCloud(active.source)
    // Re-reading the signed-in accounts on resume briefly leaves active null.
    // A cloud selection belongs to its account, not to that loading frame.
    var cloudBucket by rememberSaveable(local, preferred.value) { mutableStateOf<String?>(null) }
    val cloud = showCloud && active?.bucket == cloudBucket
    var query by remember(active?.bucket, cloud) { mutableStateOf<String?>(null) }
    BackHandler(enabled = query != null) { query = null }
    var cloudRefresh by remember(active?.bucket) { mutableIntStateOf(0) }
    var clear by remember(active, cloud) { mutableStateOf(false) }
    var hasRows by remember(active, cloud) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun remove(account: HistoryScope, id: String?) {
        scope.launch {
            runCatching { PlaybackHistory.remove(context, account, id) }.onUiFailure {
                Toast.makeText(context, R.string.history_remove_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = rememberMeloXStableStatusBarHeight() + 8.dp)) {
        MeloXIosTopBar(
            title = stringResource(R.string.history_title),
            subtitle = title.takeIf { accounts.size == 1 },
            actions = {
                if (query != null) {
                    TextButton(onClick = { query = null }) {
                        Text(stringResource(R.string.action_cancel), color = meloXAccent())
                    }
                } else if (hasRows && active != null) {
                    IconButton(onClick = { query = "" }) {
                        MeloXSymbolIcon(MeloXSymbol.Search, Modifier.size(22.dp), meloXAccent(),
                            contentDescription = stringResource(R.string.history_search))
                    }
                }
                if (query == null && cloud) TextButton(onClick = { cloudRefresh++ }) {
                    Text(stringResource(R.string.history_refresh), color = meloXAccent())
                } else if (query == null && hasRows && active != null) TextButton(onClick = { clear = true }) {
                    Text(stringResource(R.string.provider_clear), color = meloXAccent())
                }
            },
        )
        if (accounts.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                overscrollEffect = null,
            ) {
                items(accounts, key = { it.bucket }) { account ->
                    val checked = account == active
                    MeloXGlassButton(
                        onClick = {
                            if (!checked) {
                                cloudBucket = null
                                choice = account.source.value
                            }
                        },
                        modifier = Modifier.semantics { selected = checked },
                        style = if (checked) MeloXGlassButtonStyle.BorderedProminent else MeloXGlassButtonStyle.Bordered,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            account.source.builtIn?.let { com.lladlam.melox.ui.provider.MusicServiceIcon(it, Modifier.size(17.dp), onAccent = checked) }
                            Text(account.title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        } else Spacer(Modifier.height(14.dp))
        if (showCloud) {
            MeloXGlassSegmentedControl(
                items = listOf(stringResource(R.string.history_device), stringResource(R.string.history_cloud)),
                selectedIndex = if (cloud) 1 else 0,
                onSelected = { cloudBucket = if (it == 1) active?.bucket else null },
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            )
        } else if (!local && active != null) {
            Text(stringResource(R.string.history_unsupported), Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f), fontSize = 13.sp)
        }
        query?.let { value ->
            val requester = remember { FocusRequester() }
            val focus = LocalFocusManager.current
            MeloXGlassTextField(
                value = value, onValueChange = { query = it.take(120) },
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
                    .focusRequester(requester),
                leadingContent = {
                    MeloXSymbolIcon(MeloXSymbol.Search, Modifier.size(18.dp),
                        MaterialTheme.colorScheme.onSurface.copy(alpha = .65f), iconSize = 16.sp)
                },
                placeholder = {
                    Text(stringResource(R.string.history_search), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp, maxLines = 1)
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            )
            LaunchedEffect(requester) { requester.requestFocus() }
        }
        when {
            failed -> HistoryMessage(R.string.history_load_failed) { refresh++ }
            sources == null -> HistoryMessage(null)
            active == null -> HistoryMessage(R.string.history_sign_in)
            else -> key(active.bucket, cloud) {
                HistoryTracks(active, cloud, cloudRefresh, query.orEmpty(), onCount = { hasRows = it > 0 },
                    onRemove = { if (!cloud) remove(active, it) })
            }
        }
    }
    if (clear && !cloud && active != null) {
        AlertDialog(
            onDismissRequest = { clear = false },
            title = { Text(stringResource(R.string.history_title)) },
            text = { Text(stringResource(R.string.history_clear_prompt, title.orEmpty())) },
            dismissButton = {
                TextButton(onClick = { clear = false }) { Text(stringResource(R.string.action_cancel)) }
            },
            confirmButton = {
                TextButton(onClick = { clear = false; remove(active, null) }) {
                    Text(stringResource(R.string.provider_clear), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}

@Composable
private fun HistoryTracks(
    account: HistoryScope, cloud: Boolean, cloudRefresh: Int, query: String,
    onCount: (Int) -> Unit, onRemove: (String) -> Unit,
) {
    val context = LocalContext.current
    val revision = if (cloud) cloudRefresh.toLong() else PlaybackHistory.changes.collectAsState().value
    val origin = LocalMeloXPlayerOrigin.current
    var entries by remember { mutableStateOf<List<HistoryEntry>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(account, revision, retry) {
        // Keep the tapped row in place until the shared player transition has returned.
        snapshotFlow { origin?.isSongOriginActive != true }.first { it }
        failed = false
        if (cloud) entries = null
        runCatching {
            if (cloud) PlaybackHistory.cloud(context.applicationContext, account)
            else PlaybackHistory.read(context.applicationContext, account)
        }
            .onSuccess { entries = it; onCount(it.size) }
            .onUiFailure { failed = true }
    }
    if (failed) { HistoryMessage(R.string.history_load_failed) { retry++ }; return }
    val all = entries
    if (all == null) { HistoryMessage(null); return }
    if (all.isEmpty()) {
        HistoryMessage(if (cloud) R.string.history_cloud_empty else R.string.history_empty)
        return
    }
    val list = remember(all, query) { searchHistory(all, query) }
    if (list.isEmpty()) { HistoryMessage(R.string.search_no_results); return }

    val tracks = remember(list) { list.map(HistoryEntry::track) }
    val playback = LocalMeloXPlaybackState.current
    val playing = playback?.mediaId?.let(PlaybackTrackIdentity::decode)
    var menu by remember { mutableStateOf<MusicTrack?>(null) }
    val date = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val time = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val layout = rememberShelfLayout("history-$cloud", scroll)
    val rows = remember(tracks) { tracks.map(MeloXLegacyUiBridge::track) }
    LaunchedEffect(query) { if (query.isNotBlank()) scroll.scrollToItem(0) }
    ShelfRegion(layout, "tracks", listOf("tracks"), Modifier.fillMaxSize()) { flow ->
    LazyColumn(
        state = scroll,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = MeloXBottomContentClearance),
        overscrollEffect = null,
    ) {
        if (flow) item {
            androidx.compose.foundation.layout.Column {
                CoverFlow(remember(rows) { rows.map { it.shelfEntry() } }, "history-$cloud") { i, _ ->
                    ProviderPlaybackCommands.playQueueAt(context, tracks, i)
                }
            }
        }
        if ("tracks" !in layout.cards) itemsIndexed(list, key = { _, entry -> entry.track.id.value }) { index, entry ->
            val stamp = entry.playedAt.takeIf { it > 0L }?.let(::Date)
            fun heading(row: HistoryEntry) = row.section ?: row.playedAt.takeIf { it > 0L }?.let { date.format(Date(it)) }
            val day = heading(entry)
            if (!day.isNullOrBlank() && (index == 0 || heading(list[index - 1]) != day)) {
                Text(day, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .62f),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            val track = entry.track
            SearchSwipeSongRow(
                song = remember(track) { MeloXLegacyUiBridge.track(track) },
                onPlay = { ProviderPlaybackCommands.playQueueAt(context, tracks, index) },
                onMore = { menu = track },
                sourceLabel = stamp?.let { time.format(it) },
                isCurrent = playing == track.id,
                endAction = if (cloud) null else MeloXSwipeAction(stringResource(R.string.provider_delete), MeloXSymbol.Trash,
                    MaterialTheme.colorScheme.error) { onRemove(track.id.value) },
            )
        }
    }
    }
    menu?.let { track ->
        MeloXSongActionsOverlay(
            song = MeloXLegacyUiBridge.track(track),
            queue = remember(tracks) { tracks.map(MeloXLegacyUiBridge::track) },
            visible = true, onDismiss = { menu = null }, playbackState = playback,
        )
    }
}

// Match the already-loaded account only. Filtering and playback use the same
// ordered list, so selecting result N never plays row N from the full history.
internal fun searchHistory(entries: List<HistoryEntry>, query: String): List<HistoryEntry> {
    if (query.isBlank()) return entries
    val words = query.trim().split(Regex("[\\s　]+")).distinct()
    return entries.filter { (track) ->
        words.all { word ->
            track.title.contains(word, ignoreCase = true) ||
                track.album?.name?.contains(word, ignoreCase = true) == true ||
                track.artists.any { it.name.contains(word, ignoreCase = true) }
        }
    }
}

@Composable
private fun HistoryMessage(message: Int?, retry: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(bottom = MeloXBottomContentClearance),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        if (message == null) CircularProgressIndicator(Modifier.size(24.dp), color = meloXAccent())
        else Text(stringResource(message), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f))
        if (retry != null) TextButton(onClick = retry) { Text(stringResource(R.string.account_retry)) }
    }
}
