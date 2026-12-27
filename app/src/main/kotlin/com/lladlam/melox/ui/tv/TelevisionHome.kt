package com.lladlam.melox.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.music.provider.LibraryKind
import com.lladlam.melox.core.music.provider.searchCatalogKinds
import com.lladlam.melox.core.music.provider.LibraryFolder
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.core.provider.local.LocalLibraryRevision
import com.lladlam.melox.playback.ProviderPlaybackCommands
import com.lladlam.melox.playback.PlaybackHistory
import com.lladlam.melox.ui.discovery.currentGreeting
import com.lladlam.melox.ui.discovery.festivalSearchTrim
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.provider.MeloXProviderServicesActivity
import com.lladlam.melox.ui.search.rememberCatalogs
import com.lladlam.melox.ui.search.selectedCatalog
import com.lladlam.melox.ui.settings.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

@Composable
internal fun TelevisionHome(
    state: MeloXPlaybackUiState, source: SourceId, script: String?,
    openRequest: Int, preferencesRequest: Int = 0, inputReady: Boolean = true, select: (MusicSource) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val focus = remember { TvFocus() }
    val input = LocalInputModeManager.current
    LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
    var player by rememberSaveable { mutableStateOf(false) }
    var playerSettings by rememberSaveable(source.value, script) { mutableStateOf(false) }
    var handled by rememberSaveable { mutableIntStateOf(0) }
    var handledPreferences by rememberSaveable { mutableIntStateOf(0) }
    var section by rememberSaveable(source.value, script) {
        mutableStateOf(if (preferencesRequest > handledPreferences) TvSection.Settings else TvSection.Home)
    }
    var kind by rememberSaveable(source.value, script) { mutableStateOf(LibraryKind.Songs) }
    var restore by rememberSaveable { mutableStateOf(TvRegion.Rail) }
    var restoreId by remember { mutableIntStateOf(0) }
    var refresh by remember(source, script) { mutableIntStateOf(0) }
    val localRevision by LocalLibraryRevision.revision.collectAsState()
    val catalogs = if (script == null) null else rememberCatalogs(script, refresh)
    val catalog = if (script == null) null else selectedCatalog(script, catalogs)
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val epochs by com.lladlam.melox.core.music.provider.ProviderAccountChanges.epochs.collectAsState()
    val accountSource = catalog?.source ?: source.builtIn
    val effectiveSource = catalog?.source?.let(SourceId::fromBuiltIn) ?: source
    val revision = if (accountSource == MusicSource.Local) localRevision else 0L
    val account = remember(accountSource, resumed, epochs[accountSource]) {
        accountSource?.let { MeloXMusicProviders.catalogScope(context, it) }
    }
    var query by rememberSaveable(effectiveSource.value, script, account) { mutableStateOf("") }
    var inputValue by rememberSaveable(effectiveSource.value, script, account, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(query, TextRange(query.length)))
    }
    var recent by remember(effectiveSource, script, account) { mutableStateOf(emptyList<String>()) }
    val kinds = remember(effectiveSource, catalog, account, section == TvSection.Search) {
        if (section == TvSection.Search) searchCatalogKinds(
            MeloXMusicProviders.create(context.applicationContext)[effectiveSource], catalog?.direct == true,
        ) else listOf(LibraryKind.Songs)
    }
    var searchKind by rememberSaveable(effectiveSource.value, script) { mutableStateOf(LibraryKind.Songs) }
    val resultKind = searchKind.takeIf { it in kinds } ?: LibraryKind.Songs
    val history = section == TvSection.History
    var historySource by rememberSaveable(effectiveSource.value) { mutableStateOf(effectiveSource.value) }
    var histories by remember(history, effectiveSource, resumed, epochs, account) {
        mutableStateOf<List<com.lladlam.melox.playback.HistoryScope>?>(null)
    }
    LaunchedEffect(history, effectiveSource, resumed, epochs, account) {
        if (!history) return@LaunchedEffect
        val app = context.applicationContext
        suspend fun available(local: Boolean) = try {
            PlaybackHistory.sources(app, local, effectiveSource)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            val id = if (local) SourceId.fromBuiltIn(MusicSource.Local) else effectiveSource
            try { listOfNotNull(PlaybackHistory.currentScope(app, id)) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
        }
        histories = (available(false) + available(true)).distinctBy { it.source }
            .sortedByDescending { it.source == effectiveSource }
    }
    val scopes = histories.orEmpty()
    val selectedScope = scopes.firstOrNull { it.source.value == historySource } ?: scopes.firstOrNull()
    val cloudAvailable = selectedScope?.source?.let(PlaybackHistory::supportsCloud) == true
    // Scope resolution is asynchronous on resume. A transient null must not reset the selected tab.
    var cloudSource by rememberSaveable(effectiveSource.value) { mutableStateOf<String?>(null) }
    val cloud = cloudAvailable && cloudSource == selectedScope?.source?.value
    val historyRevision = if (history && !cloud) PlaybackHistory.changes.collectAsState().value else 0L
    var folder by remember(section, effectiveSource, script, kind, resultKind, account) { mutableStateOf<LibraryFolder?>(null) }
    var returnCursor by remember(section, effectiveSource, script, kind, resultKind, account) { mutableStateOf<String?>(null) }
    val request = TvRequest(source, script, catalog, section, if (section == TvSection.Search) query else "",
        folder, if (section == TvSection.Library) kind else resultKind, history && cloud && cloudAvailable, selectedScope)
    val pages = remember(account, source, script, revision, effectiveSource) { TvPageStore() }
    val browse = remember(pages, request) { pages.open(request) }
    val shelf = browse.shelf
    val homeCollections = section == TvSection.Home && folder == null && shelf.folders.isNotEmpty()
    val posters = homeCollections && (browse.showCollections || shelf.tracks.isEmpty())
    val letters = rememberTvLetters(shelf, section == TvSection.Library && folder == null)
    val positions = remember(letters, browse.letter) { letters?.positions(browse.letter) }
    var error by remember(browse) { mutableStateOf(false) }
    var loading by remember(browse) { mutableStateOf(false) }
    val needsShelf = section == TvSection.Home || section == TvSection.Search || section == TvSection.Library || history
    val scope = rememberCoroutineScope()
    LaunchedEffect(browse, catalogs == null, browse.refresh, browse.page, resumed, historyRevision, player) {
        if (player) return@LaunchedEffect
        if (!needsShelf || (!history && browse.fresh()) || section == TvSection.Search && query.isBlank()) return@LaunchedEffect
        loading = true
        error = false
        val page = browse.page
        val force = browse.force
        try {
            if (!history && script != null && catalogs == null) return@LaunchedEffect
            // Ignore transient destinations while the remote repeats a key.
            if (page == 1 && !force) kotlinx.coroutines.delay(if (history) 180L else 90L)
            val result = withTimeoutOrNull(22_000L) {
                loadTvShelf(context.applicationContext, request, page, force && page == 1)
            }
            ensureActive()
            if (result == null || accountSource?.let { MeloXMusicProviders.catalogScope(context, it) } != account) {
                error = true
            } else {
                val combined = if (page == 1) result else withContext(Dispatchers.Default) { shelf.append(result) }
                browse.shelf = combined
                browse.loadedPage = page
                browse.updatedAt = android.os.SystemClock.elapsedRealtime()
                browse.force = false
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
        finally { loading = false }
    }
    LaunchedEffect(state.hasMedia, openRequest) {
        if (openRequest > handled && state.hasMedia) {
            playerSettings = false
            handled = openRequest
            restore = focus.region
            player = true
        }
        if (!state.hasMedia && player) player = false
    }
    DisposableEffect(player, state) {
        state.playerVisible = player
        onDispose { state.playerVisible = false }
    }
    fun show(sectionToShow: TvSection) {
        focus.selectRail(sectionToShow)
        section = sectionToShow
        folder = null
        restore = TvRegion.Browse
        restoreId++
    }
    fun openPlayer() {
        if (!state.hasMedia) return
        restore = focus.region
        player = true
    }
    LaunchedEffect(preferencesRequest) {
        if (preferencesRequest > handledPreferences) {
            playerSettings = false
            handledPreferences = preferencesRequest
            player = false
            show(TvSection.Settings)
        }
    }
    fun refreshPage() { browse.reload(); refresh++ }
    fun playTrack(index: Int) {
        val tracks = shelf.tracks
        if (index !in tracks.indices) return
        if (script != null && (!history || selectedScope?.source == effectiveSource)) ProviderPlaybackCommands.playExclusive(context, tracks, index, script)
        else ProviderPlaybackCommands.playQueueAt(context, tracks, index)
    }
    BackHandler(player || folder != null || focus.region != TvRegion.Rail || section != TvSection.Home) {
        when {
            player -> player = false
            folder != null -> {
                returnCursor = "folder:${folder?.id}"
                folder = null
                restore = TvRegion.Browse
                restoreId++
            }
            focus.region != TvRegion.Rail -> focus.focus(TvRegion.Rail)
            else -> {
                section = TvSection.Home
                focus.selectRail(section)
                restore = TvRegion.Rail
                restoreId++
            }
        }
    }
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)
        .windowInsetsPadding(WindowInsets.safeDrawing)) {
        val density = LocalDensity.current
        val scale = minOf(maxWidth.value / 870f, maxHeight.value / 490f).coerceIn(.62f, 1.26f)
        val tvDensity = remember(density, scale) { Density(density.density * scale, density.fontScale.coerceIn(.95f, 1.22f)) }
        // The remote controls are spatial. Keep the rail on the physical left,
        // including on boxes with an RTL launcher. Lyric paragraphs keep their own direction.
        CompositionLocalProvider(LocalDensity provides tvDensity, LocalLayoutDirection provides LayoutDirection.Ltr) {
            val palette = rememberTvPalette(state.artworkUrl)
            if (playerSettings && !player && section == TvSection.Settings) {
                TvPlayerSettings(state, palette) {
                    playerSettings = false
                    restore = TvRegion.Browse
                    returnCursor = TvSettingsPlayerKey
                    restoreId++
                }
                return@CompositionLocalProvider
            }
            TvStage(player, state.mediaId) { showing, flight ->
            if (showing) {
                TvPlayer(state, focus, flight, palette, close = { player = false }, queue = { player = false; show(TvSection.Queue) })
            } else {
                // A detached row must not inherit "hasFocus" from the previous screen.
                // Only restore once its focus targets are actually attached and placed.
                    val browsePage = "browse:$section:${request.kind}:${folder?.id}:${request.cloudHistory}:${selectedScope?.source?.value}"
                // Capture the previous cursor before the new lazy content gets
                // focus. Android can otherwise pick the row horizontally nearest
                // to the selected rail icon when switching between lists.
                val entryCursor = remember(browsePage, source, script, restoreId) {
                    when (section) {
                        TvSection.Services -> focus.current(browsePage) ?: "account-manager"
                        TvSection.Settings -> focus.current(browsePage) ?: "theme-mode"
                        else -> null
                    }
                }
                var placed by remember { mutableStateOf(false) }
                var focused by remember { mutableStateOf(false) }
                var lastRequest by remember(source, script) { mutableIntStateOf(-1) }
                LaunchedEffect(placed, inputReady, restoreId, source, script, resumed, windowFocused, focused, loading, flight.active) {
                    if (!inputReady || !placed || !flight.active) return@LaunchedEffect
                    val requested = restoreId != lastRequest
                    if (!requested && focused) return@LaunchedEffect
                    val destination = if (requested) restore else focus.region
                    // A folder header can be placed before the parent lazy row. Keep
                    // the exact card's ID until that row has a real focus target.
                    val returning = returnCursor
                    val anchor = returning ?: entryCursor
                    if (requested && destination == TvRegion.Browse && anchor != null) {
                        // The settings list is removed while editing. On shorter screens
                        // its cursor may not be attached. Place it before resolving
                        // the cursor, then request focus from the currently attached row.
                        if (section == TvSection.Settings && anchor == TvSettingsPlayerKey) {
                            if (browse.scroll.layoutInfo.visibleItemsInfo.none { it.key == TvSettingsPlayerKey }) {
                                browse.scroll.scrollToItem(TvSettingsPlayerIndex)
                            }
                            repeat(8) {
                                withFrameNanos { }
                                if (lastRequest == restoreId || returning != returnCursor) return@LaunchedEffect
                                if (focus.child(TvRegion.Browse, anchor)?.tryFocus() == true) {
                                    returnCursor = null
                                    lastRequest = restoreId
                                    return@LaunchedEffect
                                }
                            }
                        }
                        // The previous LazyColumn can still own a recycled focus node on this frame.
                        // Resolve the live cell after placement, yielding to any new remote command.
                        repeat(20) {
                            withFrameNanos { }
                            if (lastRequest == restoreId || returning != returnCursor) return@LaunchedEffect
                            val row = focus.child(TvRegion.Browse, anchor)
                            if (row?.tryFocus() == true) {
                                withFrameNanos { }
                                if (lastRequest == restoreId || returning != returnCursor) return@LaunchedEffect
                                if (focus.current(browsePage) == anchor && focus.child(TvRegion.Browse, anchor) === row) {
                                    returnCursor = null
                                    lastRequest = restoreId
                                    return@LaunchedEffect
                                }
                            }
                        }
                        returnCursor = null
                    }
                    // LazyColumn first measures after the surrounding row. Wait for a
                    // real focus grant rather than dropping a destination on a failed request.
                    repeat(5) {
                        withFrameNanos { }
                        if (requested && lastRequest == restoreId || !requested && focused) return@LaunchedEffect
                        if (focus.focus(destination)) {
                            lastRequest = restoreId
                            return@LaunchedEffect
                        }
                    }
                    if (!focused) focus.focus(TvRegion.Rail)
                    lastRequest = restoreId
                }
                TvBrowseScaffold(
                    focus, section, if (script == null) source.displayName else "自定义音源", ::show, palette,
                    Modifier.onPlaced { placed = true }.onFocusChanged { focused = it.hasFocus }
                        .onPreviewKeyEvent {
                            if (it.type == KeyEventType.KeyDown && it.key != Key.Back) {
                                // A new D-pad press takes precedence over delayed focus restoration.
                                if (focused) lastRequest = restoreId
                                returnCursor = null
                            }
                            false
                        },
                    // Removing a lazy item can send focus through the rail for a single frame.
                    railFocused = (if (restoreId != lastRequest) restore else focus.region) == TvRegion.Rail,
                ) {
                    RememberTvFocus(focus, TvRegion.Browse, browsePage) {
                    val editor = remember { FocusRequester() }
                    var typing by remember(section) { mutableStateOf(false) }
                    Column(Modifier.weight(if (section == TvSection.Library || section == TvSection.Search) 2.3f else 1.38f).fillMaxHeight().tvGroup(focus, TvRegion.Browse, !typing),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(folder?.title ?: section.label, Modifier.weight(1f), fontSize = 23.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (section == TvSection.Home) {
                                TvAction("播放历史", Modifier.padding(end = 8.dp), cursor = "open-history") {
                                    show(TvSection.History)
                                }
                            }
                            if (needsShelf) {
                                val direction = if (section == TvSection.Search)
                                    Modifier.focusProperties { down = editor } else Modifier
                            val resetSearch = section == TvSection.Search && (query.isNotEmpty() || inputValue.text.isNotEmpty())
                                    TvAction(if (resetSearch) "清空" else if (loading) "加载中" else "刷新", direction, cursor = "refresh") {
                                    if (resetSearch) {
                                        query = ""
                                    inputValue = TextFieldValue()
                                    folder = null
                                        editor.tryFocus()
                                    } else if (!loading) refreshPage()
                                }
                            }
                        }
                        if (section == TvSection.Search) {
                            val keyboard = LocalSoftwareKeyboardController.current
                            val submitKey = remember { FocusRequester() }
                        val event = currentGreeting().festival
                        fun submit(term: String = inputValue.text) {
                                keyboard?.hide()
                                val keyword = term.trim().take(140)
                            inputValue = TextFieldValue(keyword, TextRange(keyword.length))
                            folder = null
                                if (keyword.isBlank()) {
                                    query = ""
                                    editor.tryFocus()
                                    return
                                }
                                submitKey.tryFocus()
                                recent = (listOf(keyword) + recent.filterNot { it == keyword }).take(6)
                                if (keyword == query) refreshPage() else query = keyword
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(inputValue, { next ->
                                    if (next.text.length <= 140) {
                                        inputValue = next
                                    }
                                }, Modifier.weight(1f)
                                    .festivalSearchTrim(event, editing = typing, hasQuery = inputValue.text.isNotEmpty())
                                    .focusRequester(editor).tvCursor("search-editor")
                                    .onFocusChanged { typing = it.isFocused }
                                    .onPreviewKeyEvent { event ->
                                        // Leave left/right to the IME until the cursor reaches an edge.
                                        if (event.type != KeyEventType.KeyDown || inputValue.composition != null ||
                                            !inputValue.selection.collapsed) return@onPreviewKeyEvent false
                                        val caret = inputValue.selection.start
                                        val moved = when (event.key) {
                                            Key.DirectionDown -> query.isBlank() &&
                                            focus.child(TvRegion.Browse, if (recent.isEmpty()) "topic:华语流行" else "clear-history")?.tryFocus() == true
                                        Key.DirectionLeft -> caret == 0 && focus.focus(TvRegion.Rail)
                                            Key.DirectionRight -> caret == inputValue.text.length && submitKey.tryFocus()
                                            else -> false
                                        }
                                        if (moved) keyboard?.hide()
                                        moved
                                    },
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                                placeholder = { Text(if (resultKind == LibraryKind.Songs) "歌曲或歌手" else "搜索" + resultKind.caption(),
                                    Modifier.padding(end = if (event != null) 88.dp else 0.dp),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { submit() }))
                                TvAction("查找", Modifier.focusRequester(submitKey).onPreviewKeyEvent { event ->
                                    event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft && editor.tryFocus()
                            }) { submit() }
                            if (kinds.size > 1) {
                                TvAction(resultKind.caption() + " ›", cursor = "search-type") {
                                    folder = null
                                    searchKind = kinds[(kinds.indexOf(resultKind) + 1) % kinds.size]
                                }
                            }
                            }
                            if (query.isBlank()) {
                                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    tvSearchBoard(recent, editor, { submit(it) }) {
                                        editor.tryFocus()
                                        recent = emptyList()
                                    }
                                }
                            }
                        }
                        if (history && selectedScope != null) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (scopes.size > 1) {
                                    TvAction(selectedScope.title + " ›", Modifier.weight(1.6f), cursor = "history-source") {
                                        historySource = scopes[(scopes.indexOf(selectedScope) + 1) % scopes.size].source.value
                                    }
                                } else Text(selectedScope.title, Modifier.weight(1f).align(Alignment.CenterVertically),
                                    fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TvAction("本机", Modifier.weight(1f), selected = !cloud) { cloudSource = null }
                                if (cloudAvailable) TvAction("云端", Modifier.weight(1f), selected = cloud) { cloudSource = selectedScope?.source?.value }
                            }
                        }
                        if (homeCollections && shelf.tracks.isNotEmpty()) {
                            TvHomeTabs(source.builtIn == MusicSource.Local && script == null, browse)
                        }
                        if (section == TvSection.Library && folder == null) {
                            TvLibraryTabs(kind, { kind = it }, browse, letters) { choice ->
                                browse.letter = choice
                                scope.launch { browse.scroll.scrollToItem(0) }
                            }
                            if (shelf.derivedFromSongs) {
                                Text("来自曲库歌曲", color = colors.onSurfaceVariant, fontSize = 13.sp)
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(3.dp)) {
                            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        if (section != TvSection.Search || query.isNotBlank())
                        LazyColumn(Modifier.weight(1f), state = if (posters) browse.collections else browse.scroll,
                            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            when (section) {
                                TvSection.Queue -> {
                                    if (state.queue.isEmpty()) item { TvAction("队列为空，去推荐页", Modifier.fillMaxWidth()) { show(TvSection.Home) } }
                                    itemsIndexed(state.queue, key = { i, item -> "$i:${item.entryId}" }) { _, entry ->
                                        TvSong(entry.title, entry.artist, entry.artworkUrl, entry.index == state.currentIndex,
                                            cursor = entry.entryId) {
                                            state.playQueueIndex(entry.index, entry.mediaId)
                                        }
                                    }
                                }
                                TvSection.Settings -> tvAppearance { playerSettings = true }
                                TvSection.Services -> {
                                    item(key = "account-manager") { TvAction("管理账户与音源", Modifier.fillMaxWidth(), cursor = "account-manager") { MeloXProviderServicesActivity.launch(context) } }
                                    item(key = "netease-qr") {
                                        TvAction("网易云音乐扫码登录", Modifier.fillMaxWidth(), cursor = "netease-qr") {
                                            com.lladlam.melox.ui.account.MeloXNeteaseLoginActivity.launch(context)
                                        }
                                    }
                                    item { TvScanLocal() }
                                    itemsIndexed(MusicProviderSelectionStore.visibleSources()) { _, provider ->
                                        val badge = com.lladlam.melox.ui.account.serviceMembership(provider, resumed)
                                        TvAction(listOfNotNull(provider.displayName, badge).joinToString(" · "), Modifier.fillMaxWidth(),
                                            script == null && source.builtIn == provider, cursor = provider.storageValue) {
                                            select(provider)
                                            show(TvSection.Home)
                                        }
                                    }
                                }
                                else -> {
                                    if (error) item { TvAction("暂时无法加载，按确认重试", Modifier.fillMaxWidth()) { browse.refresh++ } }
                                    val inspect: (LibraryFolder) -> Unit = {
                                        folder = it
                                        restore = TvRegion.Browse
                                        restoreId++
                                    }
                                    if (posters) tvPosters(shelf.folders, inspect)
                                    else if (section == TvSection.Library && folder == null && shelf.tracks.isEmpty() &&
                                        shelf.folders.isNotEmpty() && kind != LibraryKind.Artists) {
                                        tvPosters(positions?.map { shelf.folders[it] } ?: shelf.folders, inspect, 3)
                                    }
                                    else if (section == TvSection.Home && folder == null && shelf.tracks.isNotEmpty()) {
                                        val featured = tvSpotlights(shelf, state.mediaId, ::playTrack)
                                        tvEntries(shelf, 2, null, state.mediaId, ::playTrack, inspect, offset = featured)
                                    } else tvEntries(shelf, if (section == TvSection.Library) 2 else 1, positions,
                                        state.mediaId, ::playTrack, inspect)
                                    if (!posters && !loading && !error && shelf.more) item {
                                        TvAction("加载更多", Modifier.fillMaxWidth()) { if (!loading) browse.page = browse.loadedPage + 1 }
                                    }
                                    if (!loading && !error && shelf.folders.isEmpty() && shelf.tracks.isEmpty()) item {
                                        when {
                                        history && histories == null -> Text("正在读取历史…")
                                        history && !cloud && cloudAvailable ->
                                            TvAction("查看云端播放历史", Modifier.fillMaxWidth(), cursor = "empty",
                                                details = "本机还没有该服务的记录") { cloudSource = selectedScope?.source?.value }
                                        history -> TvAction("管理音乐服务", Modifier.fillMaxWidth(), cursor = "empty",
                                            details = when {
                                                cloud -> "当前账号的云端暂无记录"
                                                !MeloXSettingsPreferences.boolean(context, "feature_history", true) -> "本机记录已关闭，可在设置中开启"
                                                else -> "暂无本机记录，登录音乐服务后也可查看云端"
                                            }) { show(TvSection.Services) }
                                        section == TvSection.Search && folder == null -> Text(
                                            if (query.isBlank()) "输入关键词，按查找开始" else "没有匹配的" + resultKind.caption(),
                                                fontSize = 16.sp, color = colors.onSurfaceVariant)
                                            folder != null -> Text("这里暂时没有歌曲", fontSize = 16.sp, color = colors.onSurfaceVariant)
                                            else -> TvAction("打开音乐服务", Modifier.fillMaxWidth(), cursor = "empty",
                                                details = if (script == null && source.builtIn == MusicSource.Local)
                                                    "曲库为空，可在音乐服务中扫描本地音乐"
                                                else "暂无内容，可切换服务或管理账号") { show(TvSection.Services) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                    RememberTvFocus(focus, TvRegion.Transport, "transport") {
                    Column(Modifier.weight(1f).fillMaxHeight().tvGroup(focus, TvRegion.Transport),
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.weight(1f, fill = false).aspectRatio(1f).then(flight.artwork).clip(RoundedCornerShape(16.dp))) {
                            TvArtwork(state.artworkUrl, Modifier.fillMaxSize(), playing = state.isPlaying)
                        }
                        TvTrackText(state, flight)
                        if (state.hasMedia) {
                            TvAction("全屏歌词", Modifier.fillMaxWidth().focusRequester(focus.openLyrics)) { openPlayer() }
                            TvAction(if (state.isPlaying) "暂停" else "播放", Modifier.fillMaxWidth(), cursor = "play") { state.togglePlayPause() }
                        } else TvAction("去搜索", Modifier.fillMaxWidth()) { show(TvSection.Search) }
                    }
                    }
                }
            }
            }
        }
    }
}


