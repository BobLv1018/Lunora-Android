package com.lladlam.melox.playback

import android.content.Context
import android.util.Log
import androidx.media3.common.MediaItem
import com.lladlam.melox.core.account.NeteaseSessionStore
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.core.provider.local.toMusicTrack
import com.lladlam.melox.core.music.model.SourceId
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.core.music.provider.MeloXMusicProviders
import com.lladlam.melox.core.provider.netease.NeteaseProvider
import com.lladlam.melox.core.provider.qqmusic.QQMusicProvider
import com.lladlam.melox.core.provider.kugou.KugouLiteProvider
import com.lladlam.melox.core.provider.bilibili.BilibiliProvider
import com.lladlam.melox.core.provider.spotify.SpotifyProvider
import com.lladlam.melox.core.provider.jellyfin.JellyfinProvider
import com.lladlam.melox.core.provider.youtubemusic.YouTubeMusicProvider
import com.lladlam.melox.core.music.provider.ProviderAccountManager
import com.lladlam.melox.core.plugin.MeloXPlugins
import com.lladlam.melox.core.plugin.PluginAccountVault
import com.lladlam.melox.core.plugin.PluginManager
import com.lladlam.melox.core.provider.jellyfin.JellyfinSessionStore
import com.lladlam.melox.core.provider.qishui.QishuiSessionStore
import com.lladlam.melox.core.provider.qishui.QishuiProvider
import com.lladlam.melox.core.provider.spotify.SpotifySessionStore
import com.lladlam.melox.core.provider.youtubemusic.YouTubeSessionStore
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object PlaybackHistory {
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val writer = CoroutineScope(SupervisorJob() + io)
    private var database: HistoryDatabase? = null
    private val revision = MutableStateFlow(0L)
    val changes = revision.asStateFlow()

    fun localMetadataChanged() { writer.launch { revision.value++ } }

    private fun db(context: Context) = database ?: HistoryDatabase(context.applicationContext).also { database = it }

    private fun account(context: Context, id: SourceId): HistoryScope? {
        val source = id.builtIn
        var label = id.displayName
        var legacy: String? = null
        val owner = when (source) {
            MusicSource.Local -> "device"
            MusicSource.Netease -> {
                val (user, session) = NeteaseSessionStore.historyOwner(context) ?: return null
                if (session != user) legacy = historyBucket(id, session)
                user
            }
            MusicSource.Jellyfin -> {
                val session = JellyfinSessionStore.read(context).takeIf { it.isLoggedIn } ?: return null
                session.serverId.ifBlank { session.serverUrl } + "/" + session.userId
            }
            MusicSource.YouTubeMusic -> {
                val session = YouTubeSessionStore.read(context).takeIf { it.isLoggedIn } ?: return null
                session.pageId.ifBlank { session.dataSyncId }.ifBlank { YouTubeSessionStore.authFingerprint(context) }
            }
            MusicSource.Spotify -> {
                val session = SpotifySessionStore.read(context).takeIf { it.isLoggedIn } ?: return null
                session.accountId.ifBlank { session.refreshToken }.ifBlank { session.accessToken }
            }
            MusicSource.Qishui -> {
                val session = QishuiSessionStore.read(context).takeIf { it.isLoggedIn } ?: return null
                session.userId.ifBlank { session.sessionId }.ifBlank { session.cookie }
            }
            null -> {
                val plugin = MeloXPlugins.get(context).plugins.value.values.firstOrNull {
                    it.status == PluginManager.Status.Enabled && it.manifest.isMusicSource && it.manifest.sourceId == id
                } ?: return null
                label = plugin.manifest.name
                PluginAccountVault(context, id).lease()?.account?.id ?: return null
            }
            else -> ProviderAccountManager(context).state(source).takeIf { it.loggedIn }?.accountId ?: return null
        }
        return HistoryScope(id, historyBucket(id, owner), label, legacy)
    }

    internal suspend fun currentScope(context: Context, source: SourceId): HistoryScope? =
        withContext(io) { account(context, source) }

    suspend fun sources(context: Context, local: Boolean, preferred: SourceId): List<HistoryScope> = withContext(io) {
        if (local) return@withContext listOfNotNull(account(context, SourceId.fromBuiltIn(MusicSource.Local)))
        val builtIn = MusicProviderSelectionStore.visibleSources()
            .filterNot { it == MusicSource.Local }.map(SourceId::fromBuiltIn)
        val plugins = MeloXPlugins.get(context).plugins.value.values
            .filter { it.manifest.isMusicSource && it.status == PluginManager.Status.Enabled }
            .map { it.manifest.sourceId }
        (builtIn + plugins).distinct().sortedByDescending { it == preferred }
            .mapNotNull { runCatching { account(context, it) }.getOrNull() }
    }

    fun record(context: Context, item: MediaItem) {
        val time = System.currentTimeMillis()
        val app = context.applicationContext
        writer.launch {
            try {
                if (!MeloXSettingsPreferences.boolean(app, "feature_history", true)) return@launch
                val identity = PlaybackTrackIdentity.fromMediaItem(item) ?: return@launch
                val scope = account(app, identity.sourceId) ?: return@launch
                db(app).record(scope, buildMusicTrackFromMediaItem(item, identity), time)
                revision.value++
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Log.w("PlaybackHistory", "Unable to record playback: " + e.javaClass.simpleName)
            }
        }
    }

    private val cloudSources = setOf(MusicSource.Netease, MusicSource.QQMusic, MusicSource.KugouLite,
        MusicSource.Bilibili, MusicSource.Spotify, MusicSource.YouTubeMusic, MusicSource.Jellyfin, MusicSource.Qishui)

    fun supportsCloud(source: SourceId) = source.builtIn in cloudSources

    // Network requests never queue behind (or block) the single SQLite writer.
    suspend fun cloud(context: Context, scope: HistoryScope): List<HistoryEntry> = withContext(Dispatchers.IO) {
        check(supportsCloud(scope.source) && account(context, scope.source)?.bucket == scope.bucket)
        val recent = when (val provider = MeloXMusicProviders.create(context)[scope.source]) {
            is NeteaseProvider -> provider.recentPlays()
            is QQMusicProvider -> provider.recentPlays()
            is KugouLiteProvider -> provider.recentPlays()
            is BilibiliProvider -> provider.recentPlays()
            is SpotifyProvider -> provider.recentPlays()
            is YouTubeMusicProvider -> provider.recentPlays()
            is JellyfinProvider -> provider.recentPlays()
            is QishuiProvider -> provider.recentPlays()
            else -> error("No cloud history provider")
        }
        ensureActive()
        check(account(context, scope.source)?.bucket == scope.bucket)
        recent.asSequence().filter { it.track.id.sourceId == scope.source }
            .distinctBy { it.track.id }.take(500).map { HistoryEntry(it.track, it.playedAt, it.section) }.toList()
    }

    suspend fun read(context: Context, scope: HistoryScope): List<HistoryEntry> = withContext(io) {
        val current = account(context, scope.source)?.takeIf { it.bucket == scope.bucket }
            ?: return@withContext emptyList()
        val entries = db(context).read(current)
        if (current.source.builtIn == MusicSource.Local) {
            val repo = LocalMusicRepository(context)
            return@withContext entries.map { entry ->
                repo.track(entry.track.id.value)?.takeIf { it.editRevision > 0L }
                    ?.let { entry.copy(track = it.toMusicTrack()) } ?: entry
            }
        }
        if (current.source.builtIn != MusicSource.Jellyfin) return@withContext entries
        val session = JellyfinSessionStore.read(context)
        if (!session.isLoggedIn || account(context, current.source)?.bucket != current.bucket)
            return@withContext emptyList()
        entries.map { entry ->
            val id = android.net.Uri.encode(entry.track.id.value)
            val cover = "${session.baseUrl}/Items/$id/Images/Primary?api_key=${android.net.Uri.encode(session.accessToken)}"
            entry.copy(track = entry.track.copy(artworkUrl = cover))
        }
    }

    suspend fun remove(context: Context, scope: HistoryScope, resource: String?) = withContext(io) {
        check(account(context, scope.source)?.bucket == scope.bucket)
        db(context).remove(scope, resource)
        revision.value++
    }
}
