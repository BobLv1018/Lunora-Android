package com.lladlam.melox.ui.player

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.autosync.AutoSyncCoordinator
import com.lladlam.melox.core.download.MeloXDownloadStore
import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.core.lyrics.localLyricDurationMatches
import com.lladlam.melox.core.lyrics.LyricSource
import com.lladlam.melox.core.lyrics.LyricTranslationPolicy
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.lyrics.MeloXLyricPreference
import com.lladlam.melox.core.lyrics.withoutPlaceholderLyrics
import com.lladlam.melox.core.lyrics.withTrackVersion
import com.lladlam.melox.core.lyrics.MeloXLyricScript
import com.lladlam.melox.core.lyrics.MeloXLyricScriptConverter
import com.lladlam.melox.core.lyrics.LyricTimelineProcessor
import com.lladlam.melox.core.lyrics.AmlldbLyricQuery
import com.lladlam.melox.core.lyrics.AmlldbLyricsClient
import com.lladlam.melox.core.lyrics.BoundLyricSource
import com.lladlam.melox.core.lyrics.LyricBinding
import com.lladlam.melox.core.lyrics.LyricBindingStore
import com.lladlam.melox.core.lyrics.LyricRecognitionStore
import com.lladlam.melox.core.lyrics.RecognizedLyricTrack
import com.lladlam.melox.core.model.SearchSong
import com.lladlam.melox.core.music.model.MusicAlbumRef
import com.lladlam.melox.core.music.model.MusicArtistRef
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.AudioQualityTier
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.PlaybackResolution
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.provider.LyricsCapability
import com.lladlam.melox.core.music.provider.MusicCapability
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.music.provider.PlaybackCapability
import com.lladlam.melox.core.music.provider.SearchCapability
import com.lladlam.melox.core.provider.bilibili.BilibiliLyricAlignment
import com.lladlam.melox.core.provider.bilibili.BilibiliLyricSourceResult
import com.lladlam.melox.core.provider.bilibili.BilibiliTitleCandidate
import com.lladlam.melox.core.provider.bilibili.BilibiliPlaybackAssociation
import com.lladlam.melox.core.provider.bilibili.BilibiliPlaybackAssociationStore
import com.lladlam.melox.core.provider.bilibili.BilibiliProvider
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.core.provider.local.EmbeddedLyrics
import com.lladlam.melox.core.lyrics.forLocalPlayback
import com.lladlam.melox.core.provider.local.resolveRecordingLyrics
import com.lladlam.melox.core.provider.local.LocalMediaScanner
import com.lladlam.melox.core.lyrics.withLocalWordTiming
import com.lladlam.melox.core.provider.local.LegacyLocalPlugin
import com.lladlam.melox.core.recognition.SongRecognitionClient
import com.lladlam.melox.playback.LxUserPlaybackResolver
import com.lladlam.melox.core.network.NeteaseSearchClient
import com.lladlam.melox.playback.PlaybackTrackIdentity
import com.lladlam.melox.playback.LegacyPluginLyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.random.Random
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences

/**
 * Single Now Playing lyric data entry point for every visual lyric style.
 *
 * Provider/network work is never performed by the rendering frame loop. The
 * loader owns in-flight work as well as the small LRU cache, so metadata updates
 * cannot cancel and restart the same lyric download/decryption while the renderer
 * is already animating. Apple Music / EVA / TextPV / Skyline all receive the same
 * stable [LyricsDocument] instance for one media identity.
 */
private const val AutomaticSelectionCacheVersion = 9

internal object MeloXProviderLyricsLoader {
    private const val MaxCachedDocuments = 24
    private const val TotalLoadTimeoutMs = 18_000L

    /**
     * 首屏逐字歌词快速等待窗：若当前音源已返回逐行歌词，最多等待 800 ms 看 AMLL/QQ 逐字是否秒回；
     * 超时立即先渲染首屏歌词，迟到的逐字歌词走后台 scheduleLateWordTimingUpgrade 无感热升级。
     */
    private const val AmllWordTimingWindowMs = 800L

    /** 当前音源本身已带逐字歌词时，仅等待 350 ms 看 AMLL 是否秒回，避免拖慢首屏显示。 */
    private const val AmllWordTimingFastWindowMs = 350L

    /** B 站多路并发检索单源首屏超时，防止单路慢源拖垮全部。 */
    private const val BilibiliSourceTimeoutMs = 4_000L

    /**
     * How long a slow, already-running source may still deliver word timing
     * after the first line-timed lyric was shown. QQ QRC routinely needs more
     * than the first-paint window, so the result is applied as a live upgrade.
     */
    private const val LateWordTimingWindowMs = 12_000L

    /**
     * Background budget for upgrading a line-timed document to an authored
     * word-timed AMLL one after the fast window already fell back. Longer than
     * [AmllWordTimingWindowMs] because the user already has lyrics on screen;
     * this only chases the upgrade.
     */
    private const val AmllUpgradeTimeoutMs = 15_000L

    /**
     * A late upgrade may only replace what is on screen while the track is
     * still near its start; swapping the lyric style mid-song would be
     * jarring. Panels enforce this against the live playback position when the
     * [load] upgrade callback fires, since the loader does not track position.
     */
    internal const val AmllUpgradeWindowMs = 30_000L

    /**
     * Guards the late upgrade against mismatched songs: the AMLL document must
     * not describe a very different track than the one it would replace.
     */
    private const val AmllUpgradeMinLineRatio = 0.5
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val inFlight = mutableMapOf<String, Deferred<LyricsDocument>>()
    private val localClocks = com.lladlam.melox.core.provider.local.LocalClockCache(workerScope)
    private var preloadJob: Job? = null

    fun trimBackgroundMemory() {
        preloadJob?.cancel()
        preloadJob = null
        localClocks.trim()
        synchronized(lock) { cache.clear() }
    }
    private val recognitionInFlight = mutableSetOf<String>()

    private val cache = object : LinkedHashMap<String, LyricsDocument>(MaxCachedDocuments, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsDocument>?): Boolean =
            size > MaxCachedDocuments
    }

    private fun cached(key: String): LyricsDocument? = synchronized(lock) {
        val value = cache[key]
        if (value?.autoSyncModelKey != null && !MeloXSettingsRuntime.autoSyncWordLyricsEnabled) {
            cache.remove(key)
            return null
        }
        value
    }

    private fun remember(key: String, document: LyricsDocument): LyricsDocument = synchronized(lock) {
        cache[key] = document
        document
    }

    /**
     * @param onUpgrade optional callback invoked later with a higher-quality
     *   document for the same track (today: a line-timed current-provider lyric
     *   upgraded to an authored word-timed AMLL one). Callers that can refresh
     *   their state should pass it; the fast return value is unaffected.
     */
    suspend fun load(
        context: Context,
        state: MeloXPlaybackUiState,
        onUpgrade: ((LyricsDocument) -> Unit)? = null,
    ): LyricsDocument = load(
        context = context,
        mediaId = state.mediaId,
        title = state.title,
        artist = state.artist,
        album = state.album,
        artworkUrl = state.artworkUrl,
        durationMs = state.durationMs,
        qqMetadata = state.qqMetadata,
        onUpgrade = onUpgrade,
    )

    /**
     * Value-based variant used by system lyrics and the floating overlay. It
     * shares the exact provider matching, fallbacks and cache with the in-app
     * lyrics panel so every source gets identical lyrics.
     */
    suspend fun load(
        context: Context,
        mediaId: String?,
        title: String,
        artist: String,
        album: String,
        artworkUrl: String?,
        durationMs: Long,
        qqMetadata: com.lladlam.melox.core.music.model.ProviderTrackMetadata.QQMusic? = null,
        onUpgrade: ((LyricsDocument) -> Unit)? = null,
    ): LyricsDocument {
        val appContext = context.applicationContext
        val resolvedMediaId = mediaId?.takeIf(String::isNotBlank)
            ?: return LyricsDocument(emptyList())
        val resourceId = PlaybackTrackIdentity.decode(resolvedMediaId)
            ?: return LyricsDocument(emptyList())
        val policy = SongLyricChoices.lookup(resourceId)
        val auto = policy != null
        val lookup = selectedLyricSource(auto, policy.orEmpty())
        return withContext(Dispatchers.IO) {
            val binding = if (auto && lookup == null && MeloXSettingsRuntime.lyricStrongBindingEnabled) {
                LyricBindingStore.read(appContext, resourceId)
            } else null
            val snapshot = LyricTrackSnapshot(
                resourceId = resourceId, title = title, artist = artist, album = album, artworkUrl = artworkUrl,
                durationMs = durationMs, automaticSelection = auto, lookup = lookup,
                bilibiliAlignment = resourceId.sourceId.builtIn == MusicSource.Bilibili &&
                    MeloXSettingsPreferences.boolean(appContext, "bilibili_lyric_audio_alignment", false),
                binding = binding,
                legacyScope = legacyLyricsCacheSuffix(appContext, resourceId, binding),
                qqMetadata = qqMetadata,
            ).resolveLocalClock(appContext)
            loadSnapshot(appContext, snapshot.cacheKey(), snapshot, onUpgrade)
        }
    }

    /** The foreground player, notification and queue preloader must all see the same recording. */
    private suspend fun LyricTrackSnapshot.resolveLocalClock(context: Context): LyricTrackSnapshot {
        if (resourceId.sourceId.builtIn != MusicSource.Local) return this
        return withContext(Dispatchers.IO) {
            val repository = LocalMusicRepository(context)
            val track = repository.track(resourceId.value) ?: return@withContext this@resolveLocalClock
            val duration = track.durationMs.takeIf { it > 0 } ?: durationMs
            val revision = com.lladlam.melox.core.provider.local.LocalLibraryRevision.revision.value
            val recording = localClocks.read(track, revision) {
                resolveRecordingLyrics(
                    track = track,
                    indexed = { repository.tracksNamed(track.title) },
                    lookup = { LocalMediaScanner(context, repository).otherEncodingsOf(track) },
                    embedded = { EmbeddedLyrics.read(context, it) },
                )
            }
            val local = recording?.document?.forLocalPlayback()
            if (recording != null) {
                Log.i("MeloXLyricsSpan", "local clock sibling=${recording.fileKey != track.fileKey} " +
                    "audio=${duration}ms first=${local?.lines?.firstOrNull()?.timeMs}ms lines=${local?.lines?.size}")
            }
            val validBinding = binding?.takeIf {
                local == null && it.source == BoundLyricSource.Provider && it.provider != MusicSource.Local &&
                    localLyricDurationMatches(duration, it.durationMs)
            }
            copy(
                title = track.recognizedTitle ?: track.title.ifBlank { title },
                artist = track.recognizedArtist ?: track.artist.ifBlank { artist },
                album = track.recognizedAlbum ?: track.album,
                artworkUrl = track.recognizedArtworkUrl ?: track.artworkUri ?: artworkUrl,
                durationMs = duration,
                binding = validBinding,
                legacyScope = legacyLyricsCacheSuffix(context, resourceId, validBinding),
                localClock = if (track.lyricsEdited) track.cachedLyrics ?: LyricsDocument(emptyList()) else local
                    ?: track.cachedLyrics?.takeIf { it.instrumental && it.lines.isEmpty() },
                userEdited = track.lyricsEdited,
                localStamp = ":v3:${track.editRevision}:${track.lastModifiedMs}:${track.sizeBytes}:${track.cachedLyrics.hashCode()}:" +
                    "${recording?.fileKey}:${recording?.modifiedMs}:${recording?.size}:${local.hashCode()}",
            )
        }
    }

    fun preloadQueue(context: Context, upcoming: List<MeloXQueueEntry>) {
        preloadJob?.cancel()
        if (upcoming.isEmpty()) return
        val appContext = context.applicationContext
        preloadJob = workerScope.launch {
            // Avoid issuing a search per skipped item when using next/previous repeatedly.
            kotlinx.coroutines.delay(220L)
            // Bindings and plugin metadata can require disk reads. Keep these off the UI thread.
            val bilibiliAlignment = MeloXSettingsPreferences.boolean(appContext, "bilibili_lyric_audio_alignment", false)
            val snapshots = upcoming
                .mapNotNull { entry ->
                    val resourceId = PlaybackTrackIdentity.decode(entry.mediaId) ?: return@mapNotNull null
                    if (resourceId.sourceId.builtIn == null) return@mapNotNull null
                    val policy = SongLyricChoices.lookup(resourceId)
                    val automaticSelection = policy != null
                    val lookup = selectedLyricSource(automaticSelection, policy.orEmpty())
                    val strongBinding = lookup == null && MeloXSettingsRuntime.lyricStrongBindingEnabled
                    // Bilibili matching can issue several catalog requests. Do not
                    // preload it without the active decoder duration.
                    if (resourceId.sourceId.builtIn == MusicSource.Bilibili && entry.durationMs <= 0L) return@mapNotNull null
                    val binding = if (automaticSelection && strongBinding) {
                        LyricBindingStore.read(appContext, resourceId)
                    } else null
                    LyricTrackSnapshot(
                        resourceId = resourceId,
                        title = entry.title,
                        artist = entry.artist,
                        album = "",
                        artworkUrl = entry.artworkUrl,
                        durationMs = entry.durationMs,
                        automaticSelection = automaticSelection, lookup = lookup,
                        bilibiliAlignment = resourceId.sourceId.builtIn == MusicSource.Bilibili && bilibiliAlignment,
                        binding = binding,
                        legacyScope = legacyLyricsCacheSuffix(appContext, resourceId, binding),
                    )
                }
                .distinctBy { "${it.resourceId.sourceId.value}:${it.resourceId.value}" }
            for (entry in snapshots) {
                val snapshot = entry.resolveLocalClock(appContext)
                val cacheKey = snapshot.cacheKey()
                if (cached(cacheKey) == null) {
                    try {
                        loadSnapshot(appContext, cacheKey, snapshot)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        // A foreground request can retry this song independently.
                    }
                }
            }
        }
    }

    private suspend fun loadSnapshot(
        appContext: Context,
        cacheKey: String,
        snapshot: LyricTrackSnapshot,
        onUpgrade: ((LyricsDocument) -> Unit)? = null,
    ): LyricsDocument {
        // Authored edits (including cleared lyrics) take precedence over offline
        // recognition, online retries and a previously trained AutoSync timeline.
        if (snapshot.userEdited) return scripted(LyricTimelineProcessor.process(
            (snapshot.localClock ?: LyricsDocument(emptyList())).copy(
                source = LyricSource.Local, quality = com.lladlam.melox.core.lyrics.LyricQuality.Authored,
            ),
        ))
        cached(cacheKey)?.let { hit ->
            if (onUpgrade != null) {
                scheduleCachedUpgrade(appContext, cacheKey, snapshot, hit, onUpgrade)
            }
            return scripted(hit)
        }
        var joined = false
        val deferred = synchronized(lock) {
            cache[cacheKey]?.let {
                joined = true
                return@synchronized kotlinx.coroutines.CompletableDeferred(it)
            }
            inFlight[cacheKey]?.also { joined = true } ?: workerScope.async {
                val result = withTimeoutOrNull(TotalLoadTimeoutMs + 4_000L) {
                    LyricTimelineProcessor.process(loadDocument(appContext, snapshot, onUpgrade).withoutPlaceholderLyrics()
                        .withTrackVersion(snapshot.title))
                } ?: throw java.io.IOException("歌词加载超时")
                result.also { document ->
                    if (document.lines.isNotEmpty() && snapshot.legacyScope ==
                        legacyLyricsCacheSuffix(appContext, snapshot.resourceId, snapshot.binding)) {
                        remember(cacheKey, document)
                    }
                }
            }.also { created ->
                inFlight[cacheKey] = created
                created.invokeOnCompletion {
                    synchronized(lock) {
                        if (inFlight[cacheKey] === created) inFlight.remove(cacheKey)
                    }
                }
            }
        }
        val document = withTimeoutOrNull(TotalLoadTimeoutMs) { deferred.await() } ?: run {
            // Each caller has its own deadline. A timeout in a speculative prefetch must
            // not cancel the foreground panel or the system lyric session waiting for it.
            Log.w("MeloXLyricsAuto", "Lyrics load timed out for $cacheKey")
            throw java.io.IOException("歌词加载超时")
        }
        if (joined && onUpgrade != null && document.lines.isNotEmpty() && !hasWordTiming(document)) {
            scheduleCachedUpgrade(appContext, cacheKey, snapshot, document, onUpgrade)
            return scripted(document)
        }
        if (document.instrumental && document.lines.isEmpty()) return scripted(document)
        if (snapshot.lookup == null && document.lines.isEmpty() && onUpgrade != null &&
            MeloXSettingsPreferences.boolean(appContext, "lyrics_recognition_fallback", false)
        ) {
            scheduleRecognitionFallback(appContext, cacheKey, snapshot, onUpgrade)
        }
        if (onUpgrade != null) {
            val trackKey = "${snapshot.resourceId.sourceId.value}:${snapshot.resourceId.value}"
            // A timeline generated on an earlier visit is reused with no model
            // work at all; generation only starts when nothing is stored.
            val stored = runCatching {
                AutoSyncCoordinator.applyStored(appContext, document, trackKey)
            }.getOrNull()
            val amllJob = scheduleWordTimingUpgrade(appContext, cacheKey, snapshot, stored ?: document, onUpgrade)
            if (stored != null) {
                remember(cacheKey, stored)
            } else {
                scheduleAutoSyncUpgrade(appContext, cacheKey, trackKey, document, amllJob, onUpgrade)
            }
            return scripted(stored ?: document)
        }
        return scripted(document)
    }

    /**
     * Generates a real word-level timeline locally when the provider only gave
     * line timing, then hands it to [onUpgrade] exactly like the AMLL path.
     *
     * Authored AMLL timing always wins: this waits for [amllJob] first and
     * re-checks the cache, so a successful AMLL upgrade always suppresses
     * generation. Every failure (no model, no cached audio, infeasible
     * alignment) simply leaves the line-timed document on screen.
     */
    /**
     * Last-resort lyrics lookup: when every provider/search returned nothing,
     * sample two random 3-second windows while the track is playing, run the
     * NetEase fingerprint recognizer, then use the recognized NetEase id to
     * fetch lyrics. This is intentionally asynchronous: the empty lyric page
     * is shown immediately, and [onUpgrade] supplies the result when ready.
     */
    private suspend fun scheduleRecognitionFallback(
        appContext: Context,
        cacheKey: String,
        snapshot: LyricTrackSnapshot,
        onUpgrade: (LyricsDocument) -> Unit,
    ) {
        val trackKey = "${snapshot.resourceId.sourceId.value}:${snapshot.resourceId.value}"
        synchronized(lock) {
            if (!recognitionInFlight.add(trackKey)) return
        }
        workerScope.launch {
            var tempFile: File? = null
            try {
                val stored = LyricRecognitionStore.read(appContext, snapshot.resourceId)
                val storedDurationMismatch = stored != null &&
                    stored.durationMs > 0L &&
                    snapshot.durationMs > 0L &&
                    abs(stored.durationMs - snapshot.durationMs) >
                        maxOf(30_000L, snapshot.durationMs / 5L)
                if (stored != null && autoSyncIsCurrent(trackKey)) {
                    Log.i(
                        "MeloXLyricsRecognition",
                        "persisted id=${stored.neteaseId} name=${stored.title} artist=${stored.artists} " +
                            "duration=${stored.durationMs} audio=${snapshot.durationMs} mismatch=$storedDurationMismatch",
                    )
                    val storedDocument = if (storedDurationMismatch) null else resolveRecognizedLyrics(
                        appContext,
                        stored.toSearchSong(),
                        snapshot,
                    )
                    if (storedDocument != null) {
                        val processed = LyricTimelineProcessor.process(storedDocument)
                            .withoutPlaceholderLyrics()
                            .copy(recognitionFallback = true)
                        if (processed.lines.size > 2) {
                            remember(cacheKey, processed)
                            Log.i(
                                "MeloXLyricsRecognition",
                                "applied persisted lyrics lines=${processed.lines.size}",
                            )
                            withContext(Dispatchers.Main.immediate) { onUpgrade(scripted(processed)) }
                            return@launch
                        }
                    }
                }
                val prepared = prepareRecognitionAudio(appContext, snapshot)
                    ?: return@launch
                val uri = prepared.uri
                tempFile = prepared.file
                val audioDurationMs = prepared.durationMs.coerceAtLeast(snapshot.durationMs)
                Log.i("MeloXLyricsRecognition", "decoded audio duration=${audioDurationMs}ms")
                val client = SongRecognitionClient(appContext)
                val recognized = mutableListOf<SearchSong>()
                try {
                    // Two independent random 3-second windows from the actual
                    // audio file. Nothing is recorded through the microphone.
                    repeat(2) { attempt ->
                        if (autoSyncIsCurrent(trackKey).not()) return@launch
                        val maxStart = (audioDurationMs - 3_000L).coerceAtLeast(0L)
                        val start = if (maxStart > 0L) Random.nextLong(0L, maxStart + 1L) else 0L
                        Log.i(
                            "MeloXLyricsRecognition",
                            "segment ${attempt + 1} start=${start}ms duration=3000ms",
                        )
                        val threeSecond = runCatching {
                            client.recognizeLocalAt(uri, audioDurationMs, start, seconds = 3)
                        }
                            .onFailure { Log.w("MeloXLyricsRecognition", "segment ${attempt + 1} 3s failed: ${it.message}") }
                            .getOrDefault(emptyList())
                        Log.i(
                            "MeloXLyricsRecognition",
                            "segment ${attempt + 1} 3s results=${threeSecond.size} " +
                                threeSecond.joinToString { "${it.song.name}/${it.song.id}" },
                        )
                        if (threeSecond.isNotEmpty()) {
                            threeSecond.mapTo(recognized) { it.song }
                        } else {
                            // Covers/remixes often need more than a 3-second
                            // fingerprint. Retry the same window with 9 seconds.
                            val nineStart = start.coerceAtMost((snapshot.durationMs - 9_000L).coerceAtLeast(0L))
                            val nineSecond = runCatching {
                                client.recognizeLocalAt(uri, snapshot.durationMs, nineStart, seconds = 9)
                            }
                                .onFailure { Log.w("MeloXLyricsRecognition", "segment ${attempt + 1} 9s failed: ${it.message}") }
                                .getOrDefault(emptyList())
                            Log.i(
                                "MeloXLyricsRecognition",
                                "segment ${attempt + 1} 9s fallback results=${nineSecond.size} " +
                                    nineSecond.joinToString { "${it.song.name}/${it.song.id}" },
                            )
                            nineSecond.mapTo(recognized) { it.song }
                        }
                    }
                } finally {
                    client.close()
                }
                val song = recognized
                    .filter { snapshot.resourceId.sourceId.builtIn != MusicSource.Local ||
                        localLyricDurationMatches(snapshot.durationMs, it.durationMs) }
                    .groupingBy { it.id }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?.let { id -> recognized.firstOrNull { it.id == id } }
                    ?: return@launch
                Log.i(
                    "MeloXLyricsRecognition",
                    "recognized id=${song.id} name=${song.name} artist=${song.artists}",
                )
                LyricRecognitionStore.write(
                    appContext,
                    snapshot.resourceId,
                    RecognizedLyricTrack(
                        neteaseId = song.id,
                        title = song.name,
                        artists = song.artists,
                        album = song.album,
                        artworkUrl = song.artworkUrl,
                        durationMs = song.durationMs,
                    ),
                )
                val document = resolveRecognizedLyrics(appContext, song, snapshot)
                    ?: return@launch
                val processed = LyricTimelineProcessor.process(document)
                    .withoutPlaceholderLyrics()
                    .copy(recognitionFallback = true)
                if (processed.lines.isEmpty()) return@launch
                if (autoSyncIsCurrent(trackKey).not()) return@launch
                remember(cacheKey, processed)
                Log.i(
                    "MeloXLyricsRecognition",
                    "applied recognized lyrics lines=${processed.lines.size}",
                )
                withContext(Dispatchers.Main.immediate) { onUpgrade(scripted(processed)) }
            } finally {
                tempFile?.delete()
                synchronized(lock) { recognitionInFlight.remove(trackKey) }
            }
        }
    }

    private suspend fun autoSyncIsCurrent(trackKey: String): Boolean =
        com.lladlam.melox.core.autosync.AutoSyncPlaybackBridge.isCurrentTrack?.invoke(trackKey) != false

    /**
     * Local tracks are already files. Streaming tracks are resolved through the
     * active provider and downloaded once to a temporary cache file so both
     * random segments come from the exact same audio.
     */
    private data class PreparedRecognitionAudio(
        val uri: Uri,
        val file: File?,
        val durationMs: Long,
    )

    private suspend fun prepareRecognitionAudio(
        appContext: Context,
        snapshot: LyricTrackSnapshot,
    ): PreparedRecognitionAudio? {
        if (snapshot.resourceId.sourceId.builtIn == MusicSource.Local) {
            val record = LocalMusicRepository(appContext).track(snapshot.resourceId.value) ?: return null
            val uri = Uri.parse(record.contentUri)
            return PreparedRecognitionAudio(
                uri = uri,
                file = null,
                durationMs = mediaDurationMs(appContext, uri).takeIf { it > 0L } ?: record.durationMs,
            )
        }
        val provider = runCatching {
            MeloXMusicProviders.create(appContext).require(
                snapshot.resourceId.sourceId.builtIn ?: return null,
            )
        }.getOrNull() as? PlaybackCapability ?: return null
        val track = MusicTrack(
            id = snapshot.resourceId,
            title = snapshot.title,
            artists = listOf(MusicArtistRef(name = snapshot.artist.ifBlank { "未知歌手" })),
            album = snapshot.album.takeIf(String::isNotBlank)?.let { MusicAlbumRef(name = it, artworkUrl = snapshot.artworkUrl) },
            artworkUrl = snapshot.artworkUrl,
            durationMs = snapshot.durationMs.takeIf { it > 0L },
        )
        val resolution = runCatching {
            provider.resolvePlayback(track, AudioQualityTier.Standard)
        }.getOrNull() ?: return null
        val url = when (resolution) {
            is PlaybackResolution.Playable -> resolution.url to resolution.requestHeaders
            is PlaybackResolution.Preview -> resolution.url to emptyMap()
            else -> return null
        }
        val file = File.createTempFile("melox-lyric-recognition-", ".audio", appContext.cacheDir)
        val request = Request.Builder().url(url.first).apply {
            url.second.forEach { (name, value) -> header(name, value) }
        }.get().build()
        val downloaded = runCatching {
            com.lladlam.melox.core.network.MeloXHttpClient.shared.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("audio HTTP ${response.code}")
                val body = response.body ?: error("audio response body empty")
                body.byteStream().use { input ->
                    file.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
                }
            }
            file
        }.onFailure {
            file.delete()
            Log.w("MeloXLyricsRecognition", "audio download failed: ${it.message}")
        }.getOrNull() ?: return null
        val uri = Uri.fromFile(downloaded)
        Log.i("MeloXLyricsRecognition", "audio file=${downloaded.length()} bytes")
        return PreparedRecognitionAudio(
            uri = uri,
            file = downloaded,
            durationMs = mediaDurationMs(appContext, uri).takeIf { it > 0L } ?: snapshot.durationMs,
        )
    }

    private fun mediaDurationMs(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
                ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun resolveRecognizedLyrics(
        appContext: Context,
        song: SearchSong,
        snapshot: LyricTrackSnapshot,
    ): LyricsDocument? {
        val local = snapshot.resourceId.sourceId.builtIn == MusicSource.Local
        if (local && !localLyricDurationMatches(snapshot.durationMs, song.durationMs)) return null
        val registry = MeloXMusicProviders.create(appContext)
        val amllDocument = runCatching {
            AmlldbLyricsClient().lyrics(song.id, snapshot.preference)
        }.onFailure {
            Log.w("MeloXLyricsRecognition", "AMLL lookup failed: ${it.message}")
        }.getOrNull()?.takeIf { it.lines.isNotEmpty() }
        val qqDocument = runCatching {
            val qq = registry.require(MusicSource.QQMusic)
            val search = qq as? SearchCapability
            val lyrics = qq as? LyricsCapability
            if (search == null || lyrics == null) return@runCatching null
            val query = listOf(song.name, song.artists)
                .filter(String::isNotBlank)
                .joinToString(" ")
            val requestedTitle = BilibiliLyricAlignment.normalize(song.name)
            val requestedArtist = BilibiliLyricAlignment.normalize(song.artists)
            val matches = search.searchSongs(query, 1, 12).items
                .filter { !local || localLyricDurationMatches(snapshot.durationMs, it.durationMs) }
            val track = if (local) {
                // A recognizer's title alone is not sufficient evidence for a local
                // recording: a live take or a cover may have the same running time.
                matches.filter {
                    isSafeCrossProviderLyricMatch(song.name, song.artists, snapshot.durationMs, it)
                }.closestLyricRecording(song.artists, snapshot.durationMs)
            } else matches.firstOrNull { candidate ->
                val title = BilibiliLyricAlignment.normalize(candidate.title)
                val artist = BilibiliLyricAlignment.normalize(candidate.artistText)
                requestedTitle.isNotBlank() &&
                    (title.contains(requestedTitle) || requestedTitle.contains(title)) &&
                    (requestedArtist.isBlank() ||
                        artist.contains(requestedArtist) ||
                        requestedArtist.contains(artist))
            } ?: matches.firstOrNull { candidate ->
                BilibiliLyricAlignment.normalize(candidate.title).contains(requestedTitle)
            }
            Log.i(
                "MeloXLyricsRecognition",
                "QQ query=$query matches=${matches.size} selected=${track?.title}",
            )
            track?.let { lyrics.lyrics(it).takeIf { doc -> doc.lines.isNotEmpty() } }
        }.onFailure {
            Log.w("MeloXLyricsRecognition", "QQ lookup failed: ${it.message}")
        }.getOrNull()
        val neteaseDocument = runCatching {
            val provider = registry.require(MusicSource.Netease)
            (provider as? LyricsCapability)?.lyrics(song.asNeteaseTrack())
        }.onFailure {
            Log.w("MeloXLyricsRecognition", "NetEase lookup failed: ${it.message}")
        }.getOrNull()?.takeIf { it.lines.isNotEmpty() }
        val selectedDocument = selectAutomaticLyrics(
            listOfNotNull(
                amllDocument?.let { AutoLyricCandidate(0, it) },
                qqDocument?.let { AutoLyricCandidate(1, it) },
                neteaseDocument?.let { AutoLyricCandidate(2, it) },
            ),
        ) ?: return null
        Log.i(
            "MeloXLyricsRecognition",
            "sources amll=${amllDocument?.lines?.size ?: 0} " +
                "qq=${qqDocument?.lines?.size ?: 0} " +
                "netease=${neteaseDocument?.lines?.size ?: 0} " +
                "selected=${selectedDocument.source.name}",
        )
        return selectedDocument
    }

    private fun SearchSong.asNeteaseTrack(): MusicTrack = MusicTrack(
        id = MusicResourceId(MusicSource.Netease, id.toString()),
        title = name,
        artists = listOf(MusicArtistRef(name = artists)),
        album = album.takeIf(String::isNotBlank)?.let { MusicAlbumRef(name = it, artworkUrl = artworkUrl) },
        artworkUrl = artworkUrl,
        durationMs = durationMs.takeIf { it > 0L },
    )

    private fun scheduleAutoSyncUpgrade(
        appContext: Context,
        cacheKey: String,
        trackKey: String,
        document: LyricsDocument,
        amllJob: Job?,
        onUpgrade: (LyricsDocument) -> Unit,
    ) {
        if (!MeloXSettingsRuntime.autoSyncWordLyricsEnabled) return
        if (!AutoSyncCoordinator.canAlign(document) || hasWordTiming(document)) return
        workerScope.launch {
            amllJob?.join()
            if (!MeloXSettingsRuntime.autoSyncWordLyricsEnabled) return@launch
            // AMLL may have won the race while we waited.
            if (hasWordTiming(cached(cacheKey) ?: document)) return@launch
            val upgraded = runCatching {
                AutoSyncCoordinator.generate(appContext, document, trackKey)
            }.onFailure {
                if (it is CancellationException) throw it
                Log.w("MeloXLyricsAuto", "autoSync failed for $trackKey", it)
            }.getOrNull() ?: return@launch
            if (!MeloXSettingsRuntime.autoSyncWordLyricsEnabled) return@launch
            // An authored upgrade or a song change may have arrived during inference.
            if (hasWordTiming(cached(cacheKey) ?: document)) return@launch
            if (com.lladlam.melox.core.autosync.AutoSyncPlaybackBridge.isCurrentTrack?.invoke(trackKey) == false) return@launch
            remember(cacheKey, upgraded)
            Log.d(
                "MeloXLyricsAuto",
                "autoSync applied lines=${upgraded.lines.size} " +
                    "wordLines=${upgraded.lines.count { it.syllables.isNotEmpty() }}",
            )
            withContext(Dispatchers.Main.immediate) { onUpgrade(scripted(upgraded)) }
        }
    }

    /**
     * AutoSync pass for a document that is already in memory.
     *
     * A stored timeline is handed to [onUpgrade] immediately; otherwise
     * generation is started (after the AMLL chase, which always wins). A
     * document that already carries word timing is left untouched.
     */
    /** Preloading only caches the fast document; the first real screen still chases AMLL. */
    private fun scheduleCachedUpgrade(
        appContext: Context,
        cacheKey: String,
        snapshot: LyricTrackSnapshot,
        document: LyricsDocument,
        onUpgrade: (LyricsDocument) -> Unit,
    ) {
        val trackKey = "${snapshot.resourceId.sourceId.value}:${snapshot.resourceId.value}"
        val stored = runCatching { AutoSyncCoordinator.applyStored(appContext, document, trackKey) }.getOrNull()
        if (stored != null) {
            remember(cacheKey, stored)
            workerScope.launch {
                withContext(Dispatchers.Main.immediate) { onUpgrade(scripted(stored)) }
            }
            return
        }
        val amllJob = scheduleWordTimingUpgrade(appContext, cacheKey, snapshot, document, onUpgrade)
        scheduleAutoSyncUpgrade(appContext, cacheKey, trackKey, document, amllJob, onUpgrade)
        // A cached document may be line-timed simply because the first fetch
        // arrived before QQ QRC did. Re-resolve once in the background so the
        // word-by-word timeline can still replace it.
        val nativeTiming = snapshot.resourceId.sourceId.builtIn in listOf(MusicSource.Netease, MusicSource.QQMusic)
        if (snapshot.lookup == null && !hasWordTiming(document) && (snapshot.automaticSelection || nativeTiming)) {
            workerScope.launch {
                val candidate = runCatching {
                    if (snapshot.automaticSelection) loadAutomatic(appContext, snapshot, onUpgrade)
                    else loadCurrentProvider(appContext, snapshot)
                }
                    .onFailure { Log.d("MeloXLyricsAuto", "cached word-timing chase failed: ${it.message}") }
                    .getOrNull() ?: return@launch
                if (!hasWordTiming(candidate) || !isUpgradeCompatible(document, candidate)) return@launch
                if (snapshot.legacyScope != legacyLyricsCacheSuffix(appContext, snapshot.resourceId, snapshot.binding)) return@launch
                val upgraded = LyricTimelineProcessor.process(
                    LyricTranslationPolicy.mergeAvailableTranslations(candidate, document, snapshot.preference)
                )
                remember(cacheKey, upgraded)
                withContext(Dispatchers.Main.immediate) { onUpgrade(scripted(upgraded)) }
            }
        }
    }

    private fun scheduleAutoSyncIfNeeded(
        appContext: Context,
        cacheKey: String,
        trackKey: String,
        document: LyricsDocument,
        onUpgrade: (LyricsDocument) -> Unit,
    ) {
        if (document.lines.isEmpty() || hasWordTiming(document)) return
        val stored = runCatching {
            AutoSyncCoordinator.applyStored(appContext, document, trackKey)
        }.getOrNull()
        if (stored != null) {
            remember(cacheKey, stored)
            workerScope.launch {
                withContext(Dispatchers.Main.immediate) { onUpgrade(scripted(stored)) }
            }
            return
        }
        scheduleAutoSyncUpgrade(appContext, cacheKey, trackKey, document, null, onUpgrade)
    }

    /**
     * Chases an authored word-timed AMLL document in the background when the
     * fast path settled for a line-timed one. On success the better document is
     * cached for the track and handed to [onUpgrade] on the main thread so UI
     * state can be updated directly. Every guard lives inside the coroutine so
     * a cancelled or mismatched upgrade simply does nothing.
     */
    private fun scheduleWordTimingUpgrade(
        appContext: Context,
        cacheKey: String,
        snapshot: LyricTrackSnapshot,
        current: LyricsDocument,
        onUpgrade: (LyricsDocument) -> Unit,
    ): Job? {
        // Nothing to chase when the on-screen document already comes from AMLL
        // (it is the target), when the track has no lyrics at all, or when
        // automatic selection is off (an explicit choice is final). A
        // non-AMLL word-timed document is still worth upgrading: authored AMLL
        // timing is generally more precise than provider word timing.
        if (snapshot.lookup != null || snapshot.localClock != null || current.lines.isEmpty() ||
            current.source == LyricSource.AmlL ||
            !snapshot.automaticSelection
        ) {
            return null
        }
        return workerScope.launch {
            val upgraded = runCatching {
                withTimeoutOrNull(AmllUpgradeTimeoutMs) {
                    loadMatchedSource(appContext, snapshot, LyricAutoSource.AmlL)
                }
            }.getOrNull()?.takeIf { resolved ->
                resolved.document.lines.isNotEmpty() && hasWordTiming(resolved.document)
            } ?: return@launch

            if (!isUpgradeCompatible(current, upgraded.document)) {
                Log.d(
                    "MeloXLyricsAuto",
                    "amllUpgrade discarded lines=${upgraded.document.lines.size} " +
                        "currentLines=${current.lines.size}",
                )
                return@launch
            }

            val withTranslations = LyricTranslationPolicy.mergeAvailableTranslations(
                upgraded.document, current, snapshot.preference,
            )
            val processed = LyricTimelineProcessor.process(withTranslations)
            remember(cacheKey, processed)
            Log.d(
                "MeloXLyricsAuto",
                "amllUpgrade applied lines=${processed.lines.size} " +
                    "wordLines=${processed.lines.count { it.syllables.isNotEmpty() }}",
            )
            withContext(Dispatchers.Main.immediate) { onUpgrade(scripted(processed)) }
        }
    }

    private fun isUpgradeCompatible(current: LyricsDocument, upgraded: LyricsDocument) =
        compatibleWordUpgrade(current, upgraded)
    private fun scripted(document: LyricsDocument): LyricsDocument =
        applyLyricTranslationPreference(
            document.sanitizeLocalLyrics().withoutPlaceholderLyrics(),
            requestedLyricPreference(),
        )

    /**
     * 纯音乐 / 本地旁挂歌词乱码兜底（2026-12-05，任务：纯音乐歌词乱码修复）。
     *
     * 根因（core/LyricFileParser 在扫描期按「严格 UTF-8，失败回退 GB18030」解码，
     * 两类误判都发生在那里、且已随 cachedLyrics 落盘，本层在共享加载管线出口兜底）：
     *  ① GBK 字节对**恰好构成合法 UTF-8 双字节序列**时，严格 UTF-8 探测不抛异常
     *     ⇒ 整段被按 UTF-8 误解码成 U+0080–U+07FF 区的乱码，回退不触发；
     *  ② UTF-16LE（无 BOM）/ 二进制内容过不了 UTF-8 ⇒ 落进 GB18030 兜底 ⇒ 随机
     *     汉字 + NUL 等控制字符的乱码（"乱码"观感主要来源）。
     * 乱码文本匹配不上 [withoutPlaceholderLyrics]（"纯音乐请欣赏"等占位）⇒ 乱码行
     * 被当成真歌词渲染。
     *
     * 修法：只处理 [LyricSource.Local] 文档（在线源均为 UTF-8 API）。
     *  · 含控制字符（<0x20、DEL、U+FFFD）的行按二进制垃圾**整行丢弃**；
     *  · 「无 CJK 且高密度 U+0080–U+07FF」的行，把每个可疑字符按 UTF-8 还原成
     *    原始字节流再用 GB18030 重解码；恢复结果以汉字为主才接受（不破坏真实
     *    西里尔/希腊歌词）。
     * 处理后紧接着 [withoutPlaceholderLyrics]（见 [scripted]）：被还原的占位行剥掉，
     * 界面回到干净的「暂无歌词」空态（占位文案本身已是干净的中文，无文件名拼接）。
     */
    private fun LyricsDocument.sanitizeLocalLyrics(): LyricsDocument {
        if (source != LyricSource.Local || lines.isEmpty()) return this
        var changed = false
        val fixed = lines.mapNotNull { line ->
            val text = recoverMojibakeText(line.text)
            val translation = line.translation?.let { recoverMojibakeText(it) }
            when {
                containsGarbageControls(text) ||
                    (translation != null && containsGarbageControls(translation)) -> {
                    changed = true
                    null
                }
                text != line.text || translation != line.translation -> {
                    changed = true
                    line.copy(text = text, translation = translation)
                }
                else -> line
            }
        }
        return if (changed) copy(lines = fixed) else this
    }

    /** 二进制/误解码垃圾信号：控制字符与替换符从来不出现在真实歌词里。 */
    private fun containsGarbageControls(text: String): Boolean =
        text.any { (it.code < 0x20 && it != '\n' && it != '\t' && it != '\r') || it.code == 0x7F || it == '\uFFFD' }

    private fun recoverMojibakeText(text: String): String {
        if (text.length < 4) return text
        var suspiciousChars = 0
        // 所有「可疑字符」是否整行落在同一个真实文字分区（0 = 没有/不全是可疑字符，
        // -1 = 跨分区）。乱码字节在 U+0080–U+07FF 全域均匀散布，几乎不可能整行恰好
        // 落在同一分区；而俄语/希腊语/阿拉伯语/希伯来语/泰文等真实歌词本来就整行
        // 位于同一分区。若不做这层保护，上一版的「还原后以汉字为主就接受」会把这些
        // 真实歌词按字节还原成 GB18030 汉字 ⇒ 正常歌词整行被替换成乱码（回归）。
        var scriptBlock = 0
        for (ch in text) {
            when {
                ch in '\u4E00'..'\u9FFF' ||
                    ch in '\u3040'..'\u30FF' ||
                    ch in '\uAC00'..'\uD7AF' -> return text
                ch.code in 0x80..0x7FF -> {
                    suspiciousChars++
                    realScriptBlock(ch.code)?.let { block ->
                        scriptBlock = if (scriptBlock == 0 || scriptBlock == block) block else -1
                    }
                }
            }
        }
        if (suspiciousChars * 2 < text.length) return text
        if (scriptBlock > 0) return text
        val bytes = ByteArrayOutputStream()
        for (ch in text) {
            when {
                ch.code in 0x80..0x7FF -> bytes.write(ch.toString().toByteArray(Charsets.UTF_8))
                ch.code < 0x80 -> bytes.write(ch.code)
                else -> return text
            }
        }
        val recovered = runCatching {
            String(bytes.toByteArray(), charset("GB18030"))
        }.getOrNull() ?: return text
        val cjkCount = recovered.count { it in '\u4E00'..'\u9FFF' }
        return if (cjkCount * 2 >= recovered.length) recovered else text
    }

    /**
     * U+0080–U+07FF 区间内「真实存在的文字」分区（唯一分区 id，仅供 [recoverMojibakeText]
     * 判断整行是否落在同一分区）。区间内的其余码位（C1 控制符、组合附加符、标点等）
     * 不是文字分区，返回 null。
     */
    private fun realScriptBlock(code: Int): Int? = when (code) {
        in 0xA0..0xFF -> 1 // Latin-1 Supplement（重音拉丁、¿¡«» 等）
        in 0x100..0x24F -> 2 // Latin Extended-A/B
        in 0x370..0x3FF -> 3 // Greek
        in 0x400..0x52F -> 4 // Cyrillic（俄语）
        in 0x530..0x58F -> 5 // Armenian
        in 0x590..0x5FF -> 6 // Hebrew
        in 0x600..0x6FF -> 7 // Arabic
        in 0x700..0x74F -> 8 // Syriac
        in 0x780..0x7BF -> 9 // Thaana
        in 0x7C0..0x7FF -> 10 // NKo
        in 0x900..0x97F -> 11 // Devanagari
        in 0x980..0x9FF -> 12 // Bengali
        in 0xA00..0xA7F -> 13 // Gurmukhi
        in 0xA80..0xAFF -> 14 // Gujarati
        in 0xB00..0xB7F -> 15 // Oriya
        in 0xB80..0xBFF -> 16 // Tamil
        in 0xC00..0xC7F -> 17 // Telugu
        in 0xC80..0xCFF -> 18 // Kannada
        in 0xD00..0xD7F -> 19 // Malayalam
        in 0xE00..0xE7F -> 20 // Thai
        in 0xE80..0xEFF -> 21 // Lao
        in 0x1000..0x109F -> 22 // Myanmar
        in 0x10A0..0x10FF -> 23 // Georgian
        in 0x1100..0x11FF -> 24 // Hangul Jamo
        in 0x1E00..0x1EFF -> 25 // Latin Extended Additional（越南语）
        in 0x1F00..0x1FFF -> 26 // Greek Extended
        else -> null
    }

    private suspend fun loadDocument(
        appContext: Context,
        snapshot: LyricTrackSnapshot,
        onUpgrade: ((LyricsDocument) -> Unit)? = null,
    ): LyricsDocument {
        snapshot.lookup?.let { source ->
            if (source == LyricAutoSource.Current) snapshot.localClock?.let { return it }
            return resolveAutomaticSource(appContext, snapshot, source).document
        }
        if (!snapshot.automaticSelection) snapshot.localClock?.let { return it }
        if (snapshot.resourceId.sourceId.builtIn == MusicSource.Bilibili) {
            val policy = bilibiliLyricLoadPolicy(
                automaticSelection = snapshot.automaticSelection,
                alignmentEnabled = snapshot.bilibiliAlignment,
                durationMs = snapshot.durationMs,
            )
            if (policy.loadMatchedLyrics) return loadBilibiliMatched(appContext, snapshot)
            if (snapshot.automaticSelection) return LyricsDocument(emptyList())
        }
        snapshot.localClock?.takeIf { it.timedShare() >= .60 }?.let { return it }
        if (snapshot.automaticSelection) {
            snapshot.binding?.let { binding ->
                val bound = loadBinding(appContext, binding, snapshot.preference).withoutPlaceholderLyrics()
                // Bindings created by the former source-first algorithm may
                // point at line-timed NetEase lyrics. Do not let such a stale
                // binding suppress a newly available QRC/YRC word timeline.
                if (bound.timedShare() >= .60 && bound.fitsRecording(snapshot.durationMs) &&
                    (binding.durationMs <= 0 || snapshot.durationMs <= 0 ||
                        kotlin.math.abs(binding.durationMs - snapshot.durationMs) <= 2000L)) return bound
            }
            return loadAutomatic(appContext, snapshot, onUpgrade)
        }
        val current = loadCurrentProvider(appContext, snapshot)
        return if (current.lines.isEmpty() && snapshot.localClock?.instrumental == true) snapshot.localClock else current
    }

    private suspend fun loadBilibiliMatched(
        appContext: Context,
        snapshot: LyricTrackSnapshot,
    ): LyricsDocument = coroutineScope {
        if (snapshot.durationMs <= 0L) return@coroutineScope LyricsDocument(emptyList())
        val titleCandidates = BilibiliLyricAlignment.extractTitleCandidates(snapshot.title, snapshot.artist)
        Log.i(
            "MeloXBilibiliLyrics",
            "start id=${snapshot.resourceId.value} duration=${snapshot.durationMs} " +
                "candidates=${titleCandidates.joinToString(" | ") { candidate ->
                    candidate.title + candidate.artist?.let { " / $it" }.orEmpty()
                }}",
        )
        if (titleCandidates.isEmpty()) return@coroutineScope LyricsDocument(emptyList())
        val focusedCandidates = titleCandidates.take(3)
        val registry = MeloXMusicProviders.create(appContext)
        val neteaseProvider = registry.require(MusicSource.Netease)
        val qqProvider = registry.require(MusicSource.QQMusic)
        val neteaseSearch = neteaseProvider as? SearchCapability ?: return@coroutineScope LyricsDocument(emptyList())
        val neteaseLyrics = neteaseProvider as? LyricsCapability ?: return@coroutineScope LyricsDocument(emptyList())
        val qqSearch = qqProvider as? SearchCapability ?: return@coroutineScope LyricsDocument(emptyList())
        val qqLyrics = qqProvider as? LyricsCapability ?: return@coroutineScope LyricsDocument(emptyList())

        // Initial playback may use AMLL or QQ only. NetEase catalog lookup is
        // needed to address AMLL, but NetEase's own lyric endpoint is reserved
        // for the later three-provider duration verification.
        val qqResult = async {
            val track = findBilibiliLyricCatalogTrack(qqSearch, focusedCandidates) ?: return@async null
            runCatching { qqLyrics.lyrics(track) }
                .onFailure { Log.w("MeloXBilibiliLyrics", "QQ primary lyric request failed: ${it.message}") }
                .getOrNull()?.takeIf { it.lines.isNotEmpty() }
                ?.let { BilibiliLyricSourceResult("qq", it, track) }
        }
        val neteaseTrackResult = async {
            findBilibiliLyricCatalogTrack(neteaseSearch, focusedCandidates)
        }
        // QQ/AMLL can both miss a cover/remix (QRC errors, no AMLL record) even
        // when a safe NetEase catalog identity was already found. Keep NetEase
        // line-timed lyrics as a real primary fallback instead of returning
        // "primary=none" and showing an empty lyric page.
        val neteasePrimaryResult = async {
            val track = neteaseTrackResult.await() ?: return@async null
            runCatching { neteaseLyrics.lyrics(track) }
                .onFailure { Log.w("MeloXBilibiliLyrics", "NetEase primary lyric failed: ${it.message}") }
                .getOrNull()?.takeIf { it.lines.isNotEmpty() }
                ?.let { BilibiliLyricSourceResult("netease", it, track) }
        }
        val amllResult = async {
            val track = neteaseTrackResult.await() ?: return@async null
            val id = track.id.value.toLongOrNull() ?: return@async null
            runCatching { AmlldbLyricsClient().lyrics(id, snapshot.preference) }
                .onFailure { Log.w("MeloXBilibiliLyrics", "AMLL primary lyric failed: ${it.message}") }
                .getOrNull()?.takeIf { it.lines.isNotEmpty() }
                ?.let { BilibiliLyricSourceResult("amll", it, track) }
        }
        val qq = withTimeoutOrNull(BilibiliSourceTimeoutMs) { qqResult.await() }
        val amll = withTimeoutOrNull(BilibiliSourceTimeoutMs) { amllResult.await() }
        val neteasePrimary = withTimeoutOrNull(BilibiliSourceTimeoutMs) { neteasePrimaryResult.await() }
        val primaryResults = listOfNotNull(amll, qq, neteasePrimary)
        val primaryDocument = selectAutomaticLyrics(
            primaryResults.mapIndexed { priority, result -> AutoLyricCandidate(priority, result.document) },
        )
        val primary = primaryResults.firstOrNull { it.document === primaryDocument || it.document == primaryDocument }
        Log.i(
            "MeloXBilibiliLyrics",
            "primary=${primary?.source ?: "none"} lines=${primary?.document?.lines?.size ?: 0}",
        )
        if (primary == null || primary.document.lines.size <= 1) {
            return@coroutineScope primary?.document ?: LyricsDocument(emptyList())
        }
        val primaryDuration = BilibiliLyricAlignment.effectiveDuration(primary.document)
        val primaryMismatch = primaryDuration != null &&
            BilibiliLyricAlignment.audioClearlyMismatches(snapshot.durationMs, primaryDuration.durationMs)
        Log.i(
            "MeloXBilibiliLyrics",
            "primaryDuration=${primaryDuration?.durationMs} confidence=${primaryDuration?.confidence} " +
                "audio=${snapshot.durationMs} mismatch=$primaryMismatch",
        )
        if (primaryDuration != null &&
            !primaryMismatch
        ) return@coroutineScope primary.document

        // Once AMLL/QQ proves the audio duration is wrong, use the standardized
        // catalog identity for one NetEase match. Only now is NetEase lyric data
        // enabled, and all three timelines are compared before any association.
        val identityTrack = qq?.catalogTrack ?: primary.catalogTrack
        val canonicalCandidate = BilibiliTitleCandidate(
            title = identityTrack.title,
            artist = identityTrack.artistText.takeUnless { it == "未知歌手" },
        )
        val initiallyMatchedNetease = neteaseTrackResult.await()
        val neteaseTrack = initiallyMatchedNetease
            ?.takeIf { BilibiliLyricAlignment.isSafeCatalogMatch(it, canonicalCandidate) }
            ?: findBilibiliLyricCatalogTrack(neteaseSearch, listOf(canonicalCandidate))
        val neteaseResult = async {
            val track = neteaseTrack ?: return@async null
            runCatching { neteaseLyrics.lyrics(track) }
                .onFailure { Log.w("MeloXBilibiliLyrics", "NetEase verification lyric failed: ${it.message}") }
                .getOrNull()?.takeIf { it.lines.isNotEmpty() }
                ?.let { BilibiliLyricSourceResult("netease", it, track) }
        }
        val verificationAmllResult = async {
            val track = neteaseTrack ?: return@async null
            val id = track.id.value.toLongOrNull() ?: return@async null
            runCatching { AmlldbLyricsClient().lyrics(id, snapshot.preference) }
                .onFailure { Log.w("MeloXBilibiliLyrics", "AMLL verification lyric failed: ${it.message}") }
                .getOrNull()?.takeIf { it.lines.isNotEmpty() }
                ?.let { BilibiliLyricSourceResult("amll", it, track) }
        }
        val netease = neteaseResult.await()
        val verificationAmll = amll ?: verificationAmllResult.await()
        val results = listOfNotNull(
            verificationAmll,
            qq,
            netease,
        ).distinctBy(BilibiliLyricSourceResult::source)
        val selectedLyrics = selectAutomaticLyrics(
            results.ifEmpty { listOf(primary) }
                .mapIndexed { priority, result -> AutoLyricCandidate(priority, result.document) },
        ) ?: LyricsDocument(emptyList())
        val consensusDuration = BilibiliLyricAlignment.consensus(results)
        Log.i(
            "MeloXBilibiliLyrics",
            "verification=${results.joinToString { result ->
                val duration = BilibiliLyricAlignment.effectiveDuration(result.document)
                "${result.source}:${duration?.durationMs ?: "none"}:${duration?.confidence ?: "none"}"
            }} consensus=$consensusDuration " +
                "audio=${snapshot.durationMs} selectedLines=${selectedLyrics.lines.size}",
        )
        if (consensusDuration != null &&
            bilibiliLyricLoadPolicy(
                snapshot.automaticSelection,
                snapshot.bilibiliAlignment,
                snapshot.durationMs,
            ).saveReplacementAssociation &&
            BilibiliLyricAlignment.audioClearlyMismatches(snapshot.durationMs, consensusDuration)
        ) {
            val original = BilibiliProvider.parseIdentity(snapshot.resourceId.value)
            val canonical = canonicalCandidate
            val bilibili = registry.require(MusicSource.Bilibili) as? BilibiliProvider
            if (original != null && bilibili != null) {
                val query = listOf(canonical.title, canonical.artist).filterNotNull().filter(String::isNotBlank).joinToString(" ")
                val candidates = runCatching { bilibili.searchReplacementCandidates(query, 20) }.getOrDefault(emptyList())
                BilibiliLyricAlignment.selectReplacement(
                    candidates = candidates,
                    originalIdentity = snapshot.resourceId.value,
                    title = canonical.title,
                    artist = canonical.artist,
                    consensusDurationMs = consensusDuration,
                )?.track?.let { replacement ->
                    BilibiliProvider.parseIdentity(replacement.id.value)?.let { physical ->
                        val changed = BilibiliPlaybackAssociationStore.writeIfChanged(
                            appContext,
                            BilibiliPlaybackAssociation(
                                originalBvid = original.first,
                                originalCid = original.second,
                                replacementBvid = physical.first,
                                replacementCid = physical.second,
                                title = canonical.title,
                                consensusDurationMs = consensusDuration,
                                replacementCatalogDurationMs = replacement.durationMs,
                            ),
                        )
                        if (changed) {
                            Log.i(
                                "MeloXBilibiliLyrics",
                                "Saved replacement association for ${snapshot.resourceId.value}; it will apply on the next source open",
                            )
                        }
                    }
                }
            }
        }
        selectedLyrics
    }

    private suspend fun findBilibiliLyricCatalogTrack(
        search: SearchCapability,
        candidates: List<com.lladlam.melox.core.provider.bilibili.BilibiliTitleCandidate>,
    ): MusicTrack? {
        for (candidate in candidates) {
            val query = listOf(candidate.title, candidate.artist).filterNotNull().filter(String::isNotBlank).joinToString(" ")
            val rawMatches = runCatching { search.searchSongs(query, 1, 12).items }
                .onFailure {
                    Log.w("MeloXBilibiliLyrics", "catalog search failed query=$query error=${it.message}")
                }
                .getOrDefault(emptyList())
            val matches = rawMatches
                .filter { BilibiliLyricAlignment.isSafeCatalogMatch(it, candidate) }
            Log.i(
                "MeloXBilibiliLyrics",
                "catalog query=$query raw=${rawMatches.size} safe=${matches.size} " +
                    "top=${rawMatches.take(3).joinToString(" | ") { it.title }}",
            )
            val best = matches.maxByOrNull { track ->
                val exact = BilibiliLyricAlignment.normalize(track.title) == BilibiliLyricAlignment.normalize(candidate.title)
                (if (exact) 100 else 50) + if (track.artists.isNotEmpty()) 10 else 0
            }
            if (best != null) return best
        }
        return null
    }

    private suspend fun loadAutomatic(
        appContext: Context,
        snapshot: LyricTrackSnapshot,
        onUpgrade: ((LyricsDocument) -> Unit)? = null,
    ): LyricsDocument {
        val orderedSources = snapshot.resourceId.sourceId.builtIn?.let(::automaticLyricSourcesFor) ?: listOf(LyricAutoSource.Current)
        // Every source is started together. The current provider still supplies
        // the fast line-timed fallback, but it must not suppress a better
        // word-timed lyric from another provider. Compare the recording's
        // actual lines and timestamps before allowing any replacement.
        //
        // The jobs run on the loader's own scope rather than the caller's: the
        // lyric clients use blocking OkHttp calls that ignore coroutine
        // cancellation, so a structured scope would still wait for the losing
        // sources to finish and defeat the early return.
        val jobs = orderedSources.associateWith { source ->
            workerScope.async { resolveAutomaticSource(appContext, snapshot, source) }
        }
        jobs[LyricAutoSource.Current]?.let { current ->
            val currentResolved = current.await()
            if (currentResolved.document.lines.isNotEmpty()) {
                // If the current source has only line timing, briefly let all
                // cross-source candidates finish so QQ QRC / NetEase YRC can
                // beat it. If it already has word timing, only AMLL can outrank
                // it. Line-timed AMLL never displaces the current document.
                val betterTimed = if (snapshot.localClock != null && onUpgrade != null) {
                    // Present the file's timestamps immediately. The background upgrade can only add aligned words.
                    null
                } else if (currentResolved.document.timedShare() >= .60) {
                    firstWordTimedCandidate(
                        jobs,
                        orderedSources.filter { it == LyricAutoSource.AmlL },
                        windowMs = AmllWordTimingFastWindowMs, upgrading = currentResolved.document,
                    )
                } else {
                    firstWordTimedCandidate(
                        jobs,
                        orderedSources.filter { it != LyricAutoSource.Current },
                        windowMs = AmllWordTimingWindowMs, upgrading = currentResolved.document,
                    )
                }
                val selectedSource = betterTimed?.first ?: LyricAutoSource.Current
                val selected = betterTimed?.second ?: AutoLyricCandidate(
                    priority = 0,
                    document = currentResolved.document,
                    binding = currentResolved.binding,
                )
                // A line-timed current lyric paints immediately, but a slower
                // source may still deliver the real word-by-word (QRC) timeline.
                // Keep those jobs alive and upgrade in place instead of waiting
                // 2s and then discarding them.
                val canUpgradeLater = onUpgrade != null && selected.document.timedShare() < .60
                if (canUpgradeLater) {
                    scheduleLateWordTimingUpgrade(appContext, snapshot, jobs, selectedSource, selected.document, onUpgrade)
                } else {
                    jobs.forEach { (source, job) ->
                        if (source != selectedSource) job.cancel()
                    }
                }
                Log.i(
                    "MeloXLyricsAuto",
                    "selectedAutomatic source=${selected.document.source} " +
                        "lines=${selected.document.lines.size} " +
                        "wordLines=${selected.document.lines.count { it.syllables.isNotEmpty() }} " +
                        "replacedCurrent=${selected.document != currentResolved.document}",
                )
                return rememberBinding(
                    appContext,
                    snapshot,
                    selected.binding,
                    combineAvailableTranslations(
                        selected = selected.document,
                        jobs = jobs,
                        skipped = selectedSource,
                        preference = snapshot.preference,
                    ),
                )
            }
        }
        val currentMarker = jobs[LyricAutoSource.Current]?.await()?.document?.takeIf { it.instrumental }
        val selected = awaitAutomaticLyricCandidates(
            orderedSources
                .filter { it != LyricAutoSource.Current }
                .mapIndexed { index, source ->
                    workerScope.async {
                        val resolved = jobs.getValue(source).await()
                        AutoLyricCandidate(index + 1, resolved.document, resolved.binding)
                    }
                },
        )
        Log.i(
            "MeloXLyricsAuto",
            "selectedPriority=${selected?.priority} lines=${selected?.document?.lines?.size ?: 0} " +
                "wordLines=${selected?.document?.lines?.count { it.syllables.isNotEmpty() } ?: 0}",
        )
        return selected?.let {
            rememberBinding(
                appContext,
                snapshot,
                it.binding,
                combineAvailableTranslations(
                    selected = it.document,
                    jobs = jobs,
                    skipped = null,
                    preference = snapshot.preference,
                ),
            )
        } ?: currentMarker ?: LyricsDocument(emptyList())
    }

    /**
     * Delivers a word-by-word timeline that arrives after the first (line-timed)
     * lyric was already shown. This is what makes QQ QRC usable: its request does
     * a cross-provider search plus several profile attempts and routinely exceeds
     * the 2 s first-paint window.
     */
    private fun scheduleLateWordTimingUpgrade(
        appContext: Context,
        snapshot: LyricTrackSnapshot,
        jobs: Map<LyricAutoSource, Deferred<ResolvedLyrics>>,
        selectedSource: LyricAutoSource,
        selected: LyricsDocument,
        onUpgrade: (LyricsDocument) -> Unit,
    ) {
        val sources = jobs.keys.filter { it != selectedSource }
        if (sources.isEmpty()) return
        workerScope.launch {
            // A slow or offline provider must not hold an already matched timeline.
            val best = firstWordTimedCandidate(
                jobs, sources, windowMs = LateWordTimingWindowMs, upgrading = selected,
            )?.second ?: return@launch
            if (!hasWordTiming(best.document) || best.document == selected) return@launch
            val withTranslations = LyricTranslationPolicy.mergeAvailableTranslations(
                best.document, selected, snapshot.preference,
            )
            if (snapshot.legacyScope != legacyLyricsCacheSuffix(appContext, snapshot.resourceId, snapshot.binding)) return@launch
            val processed = LyricTimelineProcessor.process(withTranslations)
            remember(snapshot.cacheKey(), processed)
            Log.i(
                "MeloXLyricsAuto",
                "lateWordTimingUpgrade source=${best.document.source} " +
                    "wordLines=${best.document.lines.count { it.syllables.isNotEmpty() }}",
            )
            withContext(Dispatchers.Main.immediate) { onUpgrade(scripted(processed)) }
        }
    }

    /** Fills eligible gaps from completed candidates while keeping the selected timing. */
    private suspend fun combineAvailableTranslations(
        selected: LyricsDocument,
        jobs: Map<LyricAutoSource, Deferred<ResolvedLyrics>>,
        skipped: LyricAutoSource?,
        preference: MeloXLyricPreference,
    ): LyricsDocument {
        val filtered = LyricTranslationPolicy.filterTranslations(selected, preference)
        fun needsTranslation(line: LyricLine) = LyricTranslationPolicy.needsTranslation(line.text, preference)
        if (filtered.lines.none { it.translation.isNullOrBlank() && needsTranslation(it) }) return filtered

        // Word-timed candidates first, then source priority.
        val ordered = jobs.entries
            .filter { (_, job) -> job.isCompleted }
            .mapNotNull { entry ->
                val document = runCatching { entry.value.await().document }.getOrNull()
                    ?: return@mapNotNull null
                if (document.lines.isEmpty()) return@mapNotNull null
                Triple(entry.key, document, hasWordTiming(document))
            }
            .filterNot { it.first == skipped }
            .sortedWith(compareByDescending<Triple<LyricAutoSource, LyricsDocument, Boolean>> { it.third })

        var merged = filtered
        for ((_, document, _) in ordered) {
            merged = LyricTranslationPolicy.mergeAvailableTranslations(merged, document, preference)
        }
        if (merged != filtered) {
            Log.i("MeloXLyricsAuto", "combined translation lines=${merged.lines.count { !it.translation.isNullOrBlank() }}")
            return merged
        }
        if (ordered.isNotEmpty()) {
            Log.i(
                "MeloXLyricsAuto",
                "translation merge skipped selectedLines=${selected.lines.size} alternatives=${ordered.size}",
            )
        }
        return filtered
    }

    /**
     * Waits up to the fast word-timing window for the requested already-running
     * provider jobs. The jobs complete in any order; selection is made only
     * after the window or all candidates settle, so AMLL can outrank a faster
     * QQ response. Completed results survive a window timeout.
     */
    private suspend fun firstWordTimedCandidate(
        jobs: Map<LyricAutoSource, Deferred<ResolvedLyrics>>,
        sources: List<LyricAutoSource>,
        windowMs: Long = AmllWordTimingWindowMs,
        upgrading: LyricsDocument? = null,
    ): Pair<LyricAutoSource, AutoLyricCandidate>? {
        val candidates = mutableListOf<Pair<LyricAutoSource, AutoLyricCandidate>>()
        val availableSources = sources.filter { jobs[it] != null }
        if (availableSources.isEmpty()) return null
        val topPrioritySource = availableSources.first()
        val completed = Channel<Pair<LyricAutoSource, ResolvedLyrics>>(Channel.UNLIMITED)
        availableSources.forEach { source ->
            workerScope.launch {
                runCatching { jobs.getValue(source).await() }
                    .getOrNull()
                    ?.let { completed.trySend(source to it) }
            }
        }
        try {
            withTimeoutOrNull(windowMs) {
                for (i in 0 until availableSources.size) {
                    val (source, resolved) = completed.receive()
                    if (hasWordTiming(resolved.document) &&
                        (upgrading == null || isUpgradeCompatible(upgrading, resolved.document))) {
                        candidates += source to AutoLyricCandidate(
                            priority = sources.indexOf(source),
                            document = resolved.document,
                            binding = resolved.binding,
                        )
                        // 最高优先级来源（AMLL）已命中逐字歌词，立刻结束等待不再拖慢首屏。
                        if (resolved.document.timedShare() >= .95 && source == topPrioritySource) break
                    }
                }
            }
        } finally {
            completed.close()
        }
        val selected = selectAutomaticLyricCandidate(candidates.map { it.second })
            ?: return null
        return candidates.first { it.second == selected }
    }

    private suspend fun resolveAutomaticSource(
        appContext: Context,
        snapshot: LyricTrackSnapshot,
        source: LyricAutoSource,
    ): ResolvedLyrics {
        val startedAt = SystemClock.elapsedRealtime()
        val timeoutMs = when (source) {
            LyricAutoSource.AmlL -> 6_000L
            LyricAutoSource.QQMusic -> 12_000L
            LyricAutoSource.Netease,
            LyricAutoSource.Kugou,
            LyricAutoSource.Current -> 8_000L
        }
        val resolved = runCatching {
            withTimeoutOrNull(timeoutMs) { loadMatchedSource(appContext, snapshot, source) }
        }.getOrNull()?.let {
            val clean = it.document.withoutPlaceholderLyrics()
            if (source != LyricAutoSource.Current && !clean.fitsRecording(snapshot.durationMs))
                return@let ResolvedLyrics.Empty
            val clock = snapshot.localClock
            if (snapshot.lookup == null && clock != null && clock.lines.isNotEmpty() && source != LyricAutoSource.Current) {
                val aligned = clock.withLocalWordTiming(clean)
                if (aligned === clock) ResolvedLyrics.Empty else ResolvedLyrics(aligned, null)
            } else it.copy(document = clean)
        }
            ?: ResolvedLyrics(LyricsDocument(emptyList()), null)
        Log.i(
            "MeloXLyricsAuto",
            "track=${snapshot.resourceId.sourceId.value}:${snapshot.resourceId.value} " +
                "source=$source elapsed=${SystemClock.elapsedRealtime() - startedAt}ms " +
                "lines=${resolved.document.lines.size} " +
                "wordLines=${resolved.document.lines.count { it.syllables.isNotEmpty() }} " +
                "timeout=${resolved.document.lines.isEmpty() && SystemClock.elapsedRealtime() - startedAt >= timeoutMs}",
        )
        return resolved
    }

    private fun rememberBinding(
        appContext: Context,
        snapshot: LyricTrackSnapshot,
        binding: LyricBinding?,
        document: LyricsDocument,
    ): LyricsDocument {
        if (MeloXSettingsRuntime.lyricStrongBindingEnabled && snapshot.localClock == null) {
            binding?.let { LyricBindingStore.write(appContext, snapshot.resourceId, it) }
        }
        return document
    }

    private suspend fun loadMatchedSource(
        appContext: Context,
        snapshot: LyricTrackSnapshot,
        source: LyricAutoSource,
    ): ResolvedLyrics {
        if (source == LyricAutoSource.AmlL) {
            val query = amlldbQuery(appContext, snapshot)
                ?: findMatchedNeteaseTrack(appContext, snapshot)?.id?.value?.toLongOrNull()
                    ?.let(AmlldbLyricQuery::Netease)
                ?: return ResolvedLyrics.Empty
            val document = runCatching { AmlldbLyricsClient().lyrics(query, snapshot.preference) }
                .getOrDefault(LyricsDocument(emptyList()))
            return ResolvedLyrics(
                document,
                document.takeIf { it.lines.isNotEmpty() }?.let {
                    LyricBinding(BoundLyricSource.AmlL, resourceValue = query.bindingValue(), title = snapshot.title, artist = snapshot.artist, durationMs = snapshot.durationMs)
                },
            )
        }
        if (source == LyricAutoSource.Current) {
            snapshot.localClock?.let { return ResolvedLyrics(it, null) }
            val document = loadCurrentProvider(appContext, snapshot)
            return ResolvedLyrics(document, document.takeIf { it.lines.isNotEmpty() }?.let {
                LyricBinding(BoundLyricSource.Provider, snapshot.resourceId.sourceId.builtIn, snapshot.resourceId.value, snapshot.title, snapshot.artist, snapshot.durationMs,
                    providerSourceId = snapshot.resourceId.sourceId)
            })
        }
        val musicSource = when (source) {
            LyricAutoSource.QQMusic -> MusicSource.QQMusic
            LyricAutoSource.Netease -> MusicSource.Netease
            LyricAutoSource.Kugou -> MusicSource.Kugou
            LyricAutoSource.Current -> return ResolvedLyrics.Empty // Handled above, including dynamic sources.
        }
        if (musicSource == snapshot.resourceId.sourceId.builtIn) {
            val document = loadCurrentProvider(appContext, snapshot)
            return ResolvedLyrics(document, document.takeIf { it.lines.isNotEmpty() }?.let {
                LyricBinding(BoundLyricSource.Provider, musicSource, snapshot.resourceId.value, snapshot.title, snapshot.artist, snapshot.durationMs)
            })
        }
        val registry = MeloXMusicProviders.create(appContext)
        val provider = registry.require(musicSource)
        val search = provider as? SearchCapability ?: return ResolvedLyrics.Empty
        val lyrics = provider as? LyricsCapability ?: return ResolvedLyrics.Empty
        val queries = buildList {
            val clean = snapshot.title.replace(Regex("[（(].*?[）)]"), "").trim()
            if (clean.isNotBlank()) add(clean)
            add(snapshot.title)
            snapshot.artist.substringBefore(" /").takeIf(String::isNotBlank)?.let { artist ->
                add("$clean $artist".trim())
            }
        }.distinct()
        for (query in queries) {
            val results = runCatching { search.searchSongs(query, 1, 10).items }.getOrDefault(emptyList())
            val match = crossProviderLyricMatches(snapshot, results)
                .closestLyricRecording(snapshot.artist, snapshot.durationMs)
                ?: continue
            val document = (if (snapshot.lookup == null) loadLegacyPluginLyrics(appContext, match) else null)
                ?: runCatching { lyrics.lyrics(match) }.getOrNull()
            if (document != null && document.lines.isNotEmpty()) {
                return ResolvedLyrics(
                    document,
                    LyricBinding(BoundLyricSource.Provider, musicSource, match.id.value, match.title, match.artistText, match.durationMs ?: snapshot.durationMs),
                )
            }
        }
        return ResolvedLyrics.Empty
    }

    private suspend fun loadBinding(appContext: Context, binding: LyricBinding, preference: MeloXLyricPreference): LyricsDocument {
        if (binding.source == BoundLyricSource.AmlL) {
            val query = amlldbQuery(binding.resourceValue) ?: return LyricsDocument(emptyList())
            return runCatching { AmlldbLyricsClient().lyrics(query, preference) }
                .getOrDefault(LyricsDocument(emptyList()))
        }
        val providerSource = binding.providerSourceId ?: return LyricsDocument(emptyList())
        val provider = MeloXMusicProviders.create(appContext)[providerSource] ?: return LyricsDocument(emptyList())
        val lyrics = provider as? LyricsCapability ?: return LyricsDocument(emptyList())
        val track = MusicTrack(
            id = MusicResourceId(providerSource, binding.resourceValue),
            title = binding.title,
            artists = binding.artist.split(Regex("\\s*(?:、|/|&|,|;|；)\\s*")).filter(String::isNotBlank).map { MusicArtistRef(name = it) },
            durationMs = binding.durationMs.takeIf { it > 0L },
        )
        loadLegacyPluginLyrics(appContext, track)?.let { return it }
        return runCatching { lyrics.lyrics(track) }.getOrDefault(LyricsDocument(emptyList()))
    }

    private fun amlldbQuery(resourceValue: String): AmlldbLyricQuery? {
        resourceValue.toLongOrNull()?.let { return AmlldbLyricQuery.Netease(it) }
        val separator = resourceValue.indexOf(':')
        if (separator <= 0) return null
        val value = resourceValue.substring(separator + 1).takeIf(String::isNotBlank) ?: return null
        return when (resourceValue.substring(0, separator)) {
            "qq" -> AmlldbLyricQuery.QQ(value)
            "spotify" -> AmlldbLyricQuery.Spotify(value)
            "apple" -> AmlldbLyricQuery.AppleMusic(value)
            else -> null
        }
    }

    private fun amlldbQuery(appContext: Context, snapshot: LyricTrackSnapshot): AmlldbLyricQuery? {
        val id = snapshot.resourceId
        return when (id.sourceId.builtIn) {
            MusicSource.Netease -> id.value.toLongOrNull()?.let(AmlldbLyricQuery::Netease)
            MusicSource.QQMusic -> id.value.takeIf(String::isNotBlank)?.let(AmlldbLyricQuery::QQ)
            MusicSource.Spotify -> id.value.takeIf(String::isNotBlank)?.let(AmlldbLyricQuery::Spotify)
            MusicSource.AppleMusic -> id.value.takeIf(String::isNotBlank)?.let(AmlldbLyricQuery::AppleMusic)
            // Old local recognitions could be based on a title-only match or even a file-key hash.
            MusicSource.Local -> null
            else -> null
        }
    }

    private suspend fun findMatchedNeteaseTrack(appContext: Context, snapshot: LyricTrackSnapshot): MusicTrack? {
        val provider = MeloXMusicProviders.create(appContext).require(MusicSource.Netease)
        val search = provider as? SearchCapability ?: return null
        val queries = listOf(snapshot.title, "${snapshot.title} ${snapshot.artist.substringBefore(" /")}").distinct()
        for (query in queries) {
            val results = runCatching { search.searchSongs(query, 1, 10).items }.getOrDefault(emptyList())
            val match = crossProviderLyricMatches(snapshot, results)
                .closestLyricRecording(snapshot.artist, snapshot.durationMs)
            if (match != null) return match
        }
        return null
    }

    // A duration mismatch is a recording mismatch, even when the display titles agree.
    private fun crossProviderLyricMatches(
        snapshot: LyricTrackSnapshot,
        candidates: List<MusicTrack>,
    ): List<MusicTrack> {
        val strict = candidates.filter {
            isSafeCrossProviderLyricMatch(snapshot.title, snapshot.artist, snapshot.durationMs, it) &&
                (snapshot.resourceId.sourceId.builtIn != MusicSource.Local ||
                    localLyricDurationMatches(snapshot.durationMs, it.durationMs))
        }
        return strict
    }

    private suspend fun loadCurrentProvider(
        appContext: Context,
        snapshot: LyricTrackSnapshot,
    ): LyricsDocument {
        val resourceId = snapshot.resourceId
        val neteaseSongId = if (resourceId.sourceId.builtIn == MusicSource.Netease) {
            resourceId.value.toLongOrNull() ?: return LyricsDocument(emptyList())
        } else null
        val downloaded = neteaseSongId?.let { MeloXDownloadStore.get(appContext).localLyrics(it) }
        if (downloaded != null && hasWordTiming(downloaded)) return downloaded

        val artistRefs = snapshot.artist
            .split(Regex("\\s*(?:、|/|&|,|;|；)\\s*"))
            .map(String::trim)
            .filter(String::isNotBlank)
            .ifEmpty { listOf("未知歌手") }
            .map { MusicArtistRef(name = it) }
        val album = snapshot.album.takeIf(String::isNotBlank)?.let {
            MusicAlbumRef(
                name = it,
                artworkUrl = snapshot.artworkUrl,
            )
        }
        val track = MusicTrack(
            id = resourceId,
            title = snapshot.title.ifBlank { "未知歌曲" },
            artists = artistRefs,
            album = album,
            artworkUrl = snapshot.artworkUrl,
            durationMs = snapshot.durationMs.takeIf { it > 0L },
            providerMetadata = snapshot.qqMetadata?.takeIf {
                resourceId.sourceId.builtIn == MusicSource.QQMusic && it.songMid == resourceId.value
            } ?: com.lladlam.melox.core.music.model.ProviderTrackMetadata.Empty,
        )
        if (neteaseSongId != null) {
            val fallback = (if (snapshot.lookup == null) loadLegacyPluginLyrics(appContext, track) else null) ?: downloaded
            if (fallback != null && hasWordTiming(fallback)) return fallback
            val online = try {
                NeteaseSearchClient(cookieProvider = { NeteaseSessionStore.readCookie(appContext) }).lyrics(neteaseSongId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                return fallback ?: throw failure
            }
            return if (fallback == null || fallback.lines.isEmpty() || hasWordTiming(online)) online else fallback
        }
        val provider = MeloXMusicProviders.create(appContext)[resourceId.sourceId]
        val lyricCapability = provider as? LyricsCapability ?: return LyricsDocument(emptyList())
        // LX V5 sources may provide lyrics even when the native provider does
        // not. Try the user-source action before native provider fallbacks.
        if (snapshot.lookup != null && snapshot.lookup != LyricAutoSource.Current) return lyricCapability.lyrics(track)
        runCatching { LxUserPlaybackResolver(appContext).resolveLyrics(track) }
            .getOrNull()
            ?.takeIf { it.lines.isNotEmpty() }
            ?.let { return it }
        return loadLegacyPluginLyrics(appContext, track) ?: lyricCapability.lyrics(track)
    }

    private suspend fun loadLegacyPluginLyrics(context: Context, track: MusicTrack): LyricsDocument? {
        val plugin = LegacyPluginLyrics.provider(context, track.id) ?: return null
        return try {
            val mapped = track.copy(id = MusicResourceId(plugin.sourceId, track.id.value))
            val stillCurrent = { LegacyPluginLyrics.provider(context, track.id) === plugin }
            plugin.lyrics(mapped, stillCurrent).withoutPlaceholderLyrics()
                .takeIf { it.lines.isNotEmpty() && stillCurrent() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun legacyLyricsCacheSuffix(context: Context, resource: MusicResourceId, binding: LyricBinding?): String {
        val current = if (resource.sourceId.builtIn == MusicSource.Local && LegacyLocalPlugin.lyrics.accepts(resource.value)) {
            LegacyLocalPlugin.provider(context, LegacyLocalPlugin.lyrics, MusicCapability.Lyrics)?.archiveDigest.orEmpty()
        } else LegacyPluginLyrics.provider(context, resource)?.archiveDigest.orEmpty()
        val bound = binding?.providerSourceId?.let { source ->
            LegacyPluginLyrics.provider(context, MusicResourceId(source, binding.resourceValue))?.archiveDigest
        }.orEmpty()
        return if (current.isEmpty() && bound.isEmpty()) "" else ":legacy-lyrics:$current:$bound"
    }

    private data class LyricTrackSnapshot(
        val resourceId: MusicResourceId,
        val title: String,
        val artist: String,
        val album: String,
        val artworkUrl: String?,
        val durationMs: Long,
        val automaticSelection: Boolean,
        val lookup: LyricAutoSource?,
        val bilibiliAlignment: Boolean,
        val binding: LyricBinding?,
        val preference: MeloXLyricPreference = requestedLyricPreference(),
        val legacyScope: String = "",
        val localClock: LyricsDocument? = null,
        val userEdited: Boolean = false,
        val localStamp: String = "",
        val qqMetadata: com.lladlam.melox.core.music.model.ProviderTrackMetadata.QQMusic? = null,
    ) {
        fun cacheKey(): String = lyricCacheKey(
            resourceId = resourceId,
            title = title,
            artist = artist,
            durationMs = durationMs,
            automaticSelection = automaticSelection,
            bilibiliAlignment = bilibiliAlignment,
            binding = binding,
            preference = preference,
        ) + legacyScope + localStamp + ":lookup=" + (lookup?.name ?: "auto")
    }

    private data class ResolvedLyrics(val document: LyricsDocument, val binding: LyricBinding?) {
        companion object { val Empty = ResolvedLyrics(LyricsDocument(emptyList()), null) }
    }
}

internal data class AutoLyricCandidate(val priority: Int, val document: LyricsDocument, val binding: LyricBinding? = null)

internal fun requestedLyricPreference(): MeloXLyricPreference =
    MeloXLyricPreference.fromSetting(MeloXSettingsRuntime.lyricLanguage)

internal fun applyLyricTranslationPreference(document: LyricsDocument, preference: MeloXLyricPreference): LyricsDocument =
    MeloXLyricScriptConverter.convert(LyricTranslationPolicy.filterTranslations(document, preference), preference.script)

internal enum class LyricAutoSource { AmlL, QQMusic, Netease, Kugou, Current }

internal fun automaticLyricSourcesFor(source: MusicSource): List<LyricAutoSource> = buildList {
    // Keep the native timeline as the reference for aligned word upgrades.
    add(LyricAutoSource.Current)
    add(LyricAutoSource.AmlL)
    if (source == MusicSource.QQMusic) {
        add(LyricAutoSource.Netease)
    } else {
        add(LyricAutoSource.QQMusic)
        if (source != MusicSource.Netease) add(LyricAutoSource.Netease)
    }
    if (source != MusicSource.Kugou && source != MusicSource.KugouLite) add(LyricAutoSource.Kugou)
}.distinct()

internal fun selectAutomaticLyrics(candidates: List<AutoLyricCandidate>): LyricsDocument? =
    selectAutomaticLyricCandidate(candidates)?.document

/**
 * Collects every already-started candidate before deciding.
 *
 * Waiting is deliberately separated from selection so the ordering rules stay a pure
 * function: a fast line-timed LRC must not win against a QQ QRC that simply needs
 * longer, and each source enforces its own timeout inside [resolveAutomaticSource].
 */
internal suspend fun awaitAutomaticLyricCandidates(
    candidates: List<Deferred<AutoLyricCandidate>>,
): AutoLyricCandidate? = selectAutomaticLyricCandidate(candidates.map { it.await() })

internal fun selectAutomaticLyricCandidate(candidates: List<AutoLyricCandidate>): AutoLyricCandidate? {
    // Placeholder documents ("此歌曲为没有填词的纯音乐") must never win over real
    // lyrics, and must not be reported as an instrumental claim either.
    val available = candidates.map { it.copy(document = it.document.withoutPlaceholderLyrics()) }
    return rankLyricCandidates(available)
}

// A late word-timed result may already be visible before the original load completes.
internal fun acceptLoadedLyrics(current: LyricsDocument?, loaded: LyricsDocument): Boolean {
    if (hasWordTiming(loaded) || current == null || !hasWordTiming(current)) return true
    if (loaded.source != LyricSource.Local) return false
    if (loaded.quality == com.lladlam.melox.core.lyrics.LyricQuality.Authored) return true
    if (loaded.lines.isEmpty()) return false
    return current.lines.size != loaded.lines.size || loaded.lines.indices.any { i ->
        current.lines[i].timeMs != loaded.lines[i].timeMs || current.lines[i].text != loaded.lines[i].text
    }
}

internal fun hasWordTiming(document: LyricsDocument): Boolean =
    document.lines.any { line -> line.syllables.isNotEmpty() }

internal fun lyricQualityScore(document: LyricsDocument): Int =
    document.lines.count { it.syllables.isNotEmpty() } * 100 +
        document.lines.count { !it.translation.isNullOrBlank() } * 10 +
        document.lines.count { !it.romanization.isNullOrBlank() } * 5 +
        document.lines.size

internal enum class LyricTrackVersion { Original, Live, Dj, Remix, Instrumental }

internal data class LyricTitleIdentity(
    val baseTitle: String,
    val version: LyricTrackVersion,
    val versionLabel: String,
)

internal fun lyricTitleIdentity(title: String): LyricTitleIdentity {
    val normalized = title.lowercase()
    val version = when {
        Regex("(?:^|[^a-z])dj(?:[^a-z]|$)|电音|舞曲").containsMatchIn(normalized) -> LyricTrackVersion.Dj
        Regex("remix|重混|混音版").containsMatchIn(normalized) -> LyricTrackVersion.Remix
        Regex("live|现场|演唱会|音乐节").containsMatchIn(normalized) -> LyricTrackVersion.Live
        Regex("instrumental|伴奏|纯音乐|off vocal|karaoke").containsMatchIn(normalized) -> LyricTrackVersion.Instrumental
        else -> LyricTrackVersion.Original
    }
    val versionPattern = Regex(
        "(?i)(?:[（(【\\[]?\\s*(?:dj(?:\\s+version)?|[^）)】\\]]*remix|live|现场版?|演唱会版?|音乐节版?|instrumental|伴奏版?|纯音乐|off\\s*vocal|karaoke)\\s*[）)】\\]]?)",
    )
    val base = normalizeLyricMatchText(title.replace(versionPattern, ""))
    val label = normalizeLyricMatchText(title).removePrefix(base)
    return LyricTitleIdentity(base, version, label)
}

internal fun isSafeCrossProviderLyricMatch(
    targetTitle: String,
    targetArtist: String,
    targetDurationMs: Long,
    candidate: MusicTrack,
    checkDuration: Boolean = true,
): Boolean {
    val target = lyricTitleIdentity(withoutFeaturedArtistSuffix(targetTitle, targetArtist))
    val other = lyricTitleIdentity(withoutFeaturedArtistSuffix(candidate.title, candidate.artistText))
    if (target.baseTitle.isBlank() || target.baseTitle != other.baseTitle) return false
    if (target.version != other.version) return false
    if (target.version != LyricTrackVersion.Original && target.versionLabel != other.versionLabel) return false
    if (checkDuration && targetDurationMs > 0L) {
        val candidateDuration = candidate.durationMs?.takeIf { it > 0L } ?: return false
        // Tolerances come from the signed rules so cross-provider matching can be
        // tightened or loosened without an APK.
        val hotRules = com.lladlam.melox.core.remoteconfig.MeloXHotRules.current
        val toleranceMs = if (target.version == LyricTrackVersion.Original) {
            hotRules.lyricMatchOriginalToleranceMs
        } else {
            hotRules.lyricMatchVersionToleranceMs
        }
        if (kotlin.math.abs(targetDurationMs - candidateDuration) > toleranceMs) return false
    }
    val expected = lyricArtistNames(targetArtist)
    if (expected.isEmpty()) return true
    val credited = lyricArtistNames(candidate.artistText)
    if (credited.isEmpty()) return false
    if (normalizeLyricMatchText(targetArtist) == normalizeLyricMatchText(candidate.artistText)) return true
    // A service may only return the principal artist or include extra performers.
    // Compare complete names. Partial substrings and blank credits can select covers.
    return credited.containsAll(expected) || expected.containsAll(credited)
}

private fun withoutFeaturedArtistSuffix(title: String, artist: String): String {
    val suffix = Regex("(?i)\\s+(?:feat\\.?|ft\\.?)\\s*(.+?)\\s*$").find(title) ?: return title
    val featured = normalizeLyricMatchText(suffix.groupValues[1])
    // Strip only an actual artist credit, never an arbitrary version label.
    if (featured.isBlank() || !normalizeLyricMatchText(artist).contains(featured)) return title
    return title.substring(0, suffix.range.first).trim()
}

private val nonNameCharacters = Regex("[^\\p{L}\\p{N}]")
internal fun normalizeLyricMatchText(value: String): String = value.lowercase().replace(nonNameCharacters, "")

private fun lyricArtistNames(value: String): Set<String> =
    com.lladlam.melox.core.lyrics.vocalArtists(value).mapNotNullTo(linkedSetOf()) {
        normalizeLyricMatchText(it).takeIf(String::isNotEmpty)
    }

/** Provider order is popularity, not recording identity. Match the credited artists
 * before breaking ties by the unrounded difference from the audio clock. */
internal fun List<MusicTrack>.closestLyricRecording(artist: String, durationMs: Long): MusicTrack? {
    val names = lyricArtistNames(artist)
    return minWithOrNull(compareBy<MusicTrack> {
        if (names.isEmpty() || names == lyricArtistNames(it.artistText)) 0 else 1
    }.thenBy { track ->
        if (durationMs <= 0L) 0L else track.durationMs?.takeIf { it > 0L }
            ?.let { kotlin.math.abs(durationMs - it) } ?: Long.MAX_VALUE
    })
}

internal fun lyricCacheKey(
    resourceId: MusicResourceId,
    title: String,
    artist: String,
    durationMs: Long,
    automaticSelection: Boolean,
    bilibiliAlignment: Boolean = false,
    binding: LyricBinding? = null,
    preference: MeloXLyricPreference = requestedLyricPreference(),
): String = buildString {
    append(if (automaticSelection) "auto-v$AutomaticSelectionCacheVersion" else "provider")
    append(':').append(resourceId.sourceId.value).append(':').append(resourceId.value)
    if (automaticSelection) {
        append(":title:").append(normalizeLyricMatchText(title))
        append(":artist:").append(normalizeLyricMatchText(artist))
        append(":duration:").append(
            durationMs.takeIf { it > 0L }?.let { ((it + 500L) / 1_000L) * 1_000L } ?: "unknown",
        )
    }
    if (resourceId.sourceId.builtIn == MusicSource.Bilibili) append(":alignment:").append(bilibiliAlignment)
    binding?.let { append(":bound:").append(it.stableKey()) }
    append(":translation-v2:").append(preference.cacheKey())
}

internal data class BilibiliLyricLoadPolicy(
    val loadMatchedLyrics: Boolean,
    val saveReplacementAssociation: Boolean,
)

internal fun bilibiliLyricLoadPolicy(
    automaticSelection: Boolean,
    alignmentEnabled: Boolean,
    durationMs: Long,
): BilibiliLyricLoadPolicy = BilibiliLyricLoadPolicy(
    loadMatchedLyrics = automaticSelection && durationMs > 0L,
    saveReplacementAssociation = automaticSelection && alignmentEnabled && durationMs > 0L,
)
