package com.lladlam.melox.ui.account

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.R
import com.lladlam.melox.core.dailyhistory.accountKeyOf
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.MeloXLegacyUiBridge
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.music.provider.UserLibraryCapability
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import com.lladlam.melox.playback.PlaybackHistory
import com.lladlam.melox.playback.PlaybackTrackIdentity
import com.lladlam.melox.playback.ProviderPlaybackCommands
import com.lladlam.melox.ui.MeloXBottomContentClearance
import com.lladlam.melox.ui.discovery.*
import com.lladlam.melox.ui.glass.MeloXGlassCard
import com.lladlam.melox.ui.glass.MeloXPinnedListPage
import com.lladlam.melox.ui.library.MeloXUnifiedPlaylistDetailScreen
import com.lladlam.melox.ui.onUiFailure
import com.lladlam.melox.ui.player.LocalMeloXPlaybackState
import com.lladlam.melox.ui.player.MeloXSongActionsOverlay
import com.lladlam.melox.ui.provider.MusicServiceIcon
import com.lladlam.melox.ui.search.SearchSwipeSongRow
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun QQAccountHomeScreen(uin: String, embedded: Boolean = false, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val revision by QQMusicSessionStore.accountRevision.collectAsState()
    val current = remember(revision) { QQMusicSessionStore.read(app).takeIf { it.isLoggedIn }?.uin }
    if (current != uin) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    key(uin, revision) { QQAccountDetails(uin, embedded, onBack) }
}

@Composable
private fun QQAccountDetails(uin: String, embedded: Boolean, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val source = MusicSource.QQMusic
    val library = remember(app) { MeloXMusicProviders.create(app).require(source) as UserLibraryCapability }
    val welcome = LocalWelcomeAvatar.current
    val owner = remember(uin) { accountKeyOf(source.storageValue + "/" + uin) }
    val cached = welcome?.profile?.takeIf { welcome.source == source && welcome.ownerKey == owner }
    var profile by remember { mutableStateOf<HomeAccountUi?>(null) }
    var playlists by remember { mutableStateOf<List<MusicPlaylistSummary>>(emptyList()) }
    var total by remember { mutableStateOf<Long?>(null) }
    var page by remember { mutableIntStateOf(1) }
    var more by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<MusicPlaylistSummary?>(null) }
    var recent by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var menu by remember { mutableStateOf<MusicTrack?>(null) }
    val historyEnabled = MeloXSettingsRuntime.listeningHistoryEnabled
    val historyRevision by PlaybackHistory.changes.collectAsState()
    LaunchedEffect(historyEnabled, historyRevision) {
        if (!historyEnabled) {
            recent = emptyList()
            return@LaunchedEffect
        }
        runCatching {
            val scope = PlaybackHistory.currentScope(app, SourceId.fromBuiltIn(source))
            if (scope == null) emptyList() else PlaybackHistory.read(app, scope).take(5).map { it.track }
        }.onSuccess { recent = it }.onUiFailure { recent = emptyList() }
    }
    // A slow or unreachable playlist service must not delay the identity card.
    LaunchedEffect(retry) {
        runCatching { withContext(Dispatchers.IO) { library.accountSummary() } }
            .onSuccess { data ->
                if (data?.id == uin && data.displayName.isNotBlank() &&
                    (data.displayName != "QQ音乐用户 $uin" || data.avatarUrl != null)) {
                    profile = HomeAccountUi(data.displayName, data.avatarUrl, source.displayName, uin, data.membership)
                }
            }.onUiFailure { /* Keep the cached identity while offline. */ }
    }
    SyncWelcomeProfile(source, profile)
    LaunchedEffect(page, retry) {
        loading = true
        failed = false
        runCatching { withContext(Dispatchers.IO) { library.userPlaylists(page, 50) } }
            .onSuccess { result ->
                val merged = (playlists + result.items).distinctBy { it.id }
                more = result.hasMore && merged.size > playlists.size
                playlists = merged
                total = result.total ?: merged.size.toLong().takeUnless { more }
            }.onUiFailure { failed = true }
        loading = false
    }

    selected?.let { playlist ->
        BackHandler { selected = null }
        MeloXUnifiedPlaylistDetailScreen(
            playlist = remember(playlist) { MeloXLegacyUiBridge.playlist(playlist) },
            onBack = { selected = null },
        )
        return
    }
    val portrait = profile?.let { WelcomeProfile(it.name, it.avatarUrl ?: cached?.avatar) } ?: cached
    val playback = LocalMeloXPlaybackState.current
    val playing = playback?.mediaId?.let(PlaybackTrackIdentity::decode)
    MeloXPinnedListPage(
        title = stringResource(R.string.account_profile_title),
        onNavigateBack = onBack,
        showBackButton = !embedded,
        bottomPadding = MeloXBottomContentClearance,
    ) {
        item(key = "qq-hero") {
            MeloXGlassCard(Modifier.fillMaxWidth(), surfaceColor = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.size(120.dp).clip(CircleShape)) { WelcomeAvatar(portrait, large = true) }
                    Text(portrait?.name?.takeUnless { it == "QQ音乐用户 $uin" || it.isBlank() } ?: "QQ 音乐用户",
                        fontSize = 25.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    serviceMembership(source, retry, profile?.membership)?.let { MembershipBadge(it) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MusicServiceIcon(source, Modifier.size(19.dp))
                        Text(source.displayName + " · " + stringResource(R.string.provider_logged_in),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("QQ 音乐 ID  $uin", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (historyEnabled && recent.isNotEmpty()) {
            item(key = "qq-recent") { QQSectionTitle("最近播放 · 本机") }
            itemsIndexed(recent, key = { _, track -> "song-" + track.id.value }) { index, track ->
                SearchSwipeSongRow(
                    song = remember(track) { MeloXLegacyUiBridge.track(track) },
                    onPlay = { ProviderPlaybackCommands.playQueueAt(app, recent, index) },
                    onMore = { menu = track },
                    endAction = null,
                    isCurrent = playing == track.id,
                )
            }
        }
        item(key = "qq-playlists") {
            QQSectionTitle(total?.let { stringResource(R.string.account_playlists_count, it) }
                ?: stringResource(R.string.account_playlists))
        }
        items(playlists, key = { "list-" + it.id.value }) { playlist ->
            AccountPlaylistRow(remember(playlist) { MeloXLegacyUiBridge.playlist(playlist) }) { selected = playlist }
        }
        item(key = "qq-status") {
            Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(24.dp))
                    failed -> {
                        Text("暂时无法读取歌单", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.account_retry)) }
                    }
                    playlists.isEmpty() -> Text("暂无歌单", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    more -> TextButton(onClick = { loading = true; page++ }) { Text("加载更多") }
                }
            }
        }
    }
    menu?.let { track ->
        MeloXSongActionsOverlay(song = MeloXLegacyUiBridge.track(track),
            queue = remember(recent) { recent.map(MeloXLegacyUiBridge::track) },
            visible = true, onDismiss = { menu = null }, playbackState = playback)
    }
}

@Composable
private fun QQSectionTitle(title: String) {
    Text(title, fontSize = 23.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, start = 4.dp))
}
