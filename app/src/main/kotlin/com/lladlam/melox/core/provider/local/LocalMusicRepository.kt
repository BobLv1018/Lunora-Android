package com.lladlam.melox.core.provider.local

import android.content.Context
import android.content.SharedPreferences
import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.core.lyrics.LyricQuality
import com.lladlam.melox.core.lyrics.LyricSource
import com.lladlam.melox.core.lyrics.LyricSyllable
import com.lladlam.melox.core.lyrics.LyricTimingKind
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.lyrics.LyricAccompaniment
import com.lladlam.melox.core.lyrics.LyricAgent
import com.lladlam.melox.core.lyrics.LyricAgentAlignment
import org.json.JSONArray
import org.json.JSONObject

/** The host, playback service and plugin broker use the same local index. */
class LocalMusicRepository internal constructor(
    private val preferences: SharedPreferences,
    private val table: LocalTrackTable? = null,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("melox_local_music", Context.MODE_PRIVATE),
        LocalTrackDatabase(context.applicationContext),
    )

    internal fun <T> transaction(action: () -> T): T = synchronized(lock, action)

    // The mini player, full player and service query the same song independently.
    // Share a reclaimable index for the exact preference snapshot, including
    // changes performed by another repository or a restored backup.
    private class TrackIndex(val raw: String, val rows: List<LocalTrackRecord>) {
        val byKey by lazy { java.util.Collections.unmodifiableMap(rows.associateBy(LocalTrackRecord::fileKey)) }
        val albums by lazy { localAlbumGroups(rows) }
        val artists by lazy { localArtistGroups(rows) }
        val folders by lazy { java.util.Collections.unmodifiableList(localFolders(rows)) }
        val browsed = LinkedHashMap<String, Pair<LocalPlaylist, List<LocalTrackRecord>>>(4, .75f, true)
        val byTitle by lazy { rows.groupBy { recordingTitle(it.title) } }
    }

    private fun trackIndex(): TrackIndex {
        val raw = preferences.getString("tracks", null) ?: "[]"
        val cached = lastIndex.get()
        if (cached != null && cached.raw === raw) return cached
        val rows = ArrayList<LocalTrackRecord>()
        if (raw.startsWith(TABLE_PREFIX)) {
            checkNotNull(table).read(raw) { payload ->
                val row = checkNotNull(decodeTrack(JSONObject(payload.toString(Charsets.UTF_8)))) {
                    "读取本地歌曲信息失败"
                }
                rows.add(row)
            }
        } else {
            // A legacy library can be many megabytes. Only keep one JSON object live
            // at a time. Merely opening an existing library does not rewrite it.
            try {
                val reader = org.json.JSONTokener(raw)
                if (reader.nextClean() != '[') throw org.json.JSONException("Invalid library")
                if (reader.nextClean() != ']') {
                    reader.back()
                    while (true) {
                        reader.nextValue()?.let(::decodeTrack)?.takeIf { it.contentUri.isNotBlank() }?.let(rows::add)
                        when (reader.nextClean()) {
                            ']' -> break
                            ',' -> Unit
                            else -> throw org.json.JSONException("Missing track delimiter")
                        }
                    }
                }
            } catch (_: org.json.JSONException) {
                rows.clear()
            }
        }
        return TrackIndex(raw, java.util.Collections.unmodifiableList(rows)).also {
            lastIndex = java.lang.ref.SoftReference(it)
        }
    }

    fun tracks(): List<LocalTrackRecord> = transaction { trackIndex().rows }

    // Read an immutable snapshot under the repository lock. Expensive grouping
    // is lazy, once per snapshot and outside the writer's critical section.
    internal fun tracksByKey(): Map<String, LocalTrackRecord> = transaction { trackIndex().byKey }
    internal fun albums() = transaction { trackIndex() }.albums
    internal fun artists() = transaction { trackIndex() }.artists

    internal fun tracksNamed(title: String): List<LocalTrackRecord> {
        val index = transaction { trackIndex() }
        return index.byTitle[recordingTitle(title)].orEmpty()
    }

    fun replaceTracks(value: List<LocalTrackRecord>) = transaction {
        val previous = trackIndex().byKey
        val merged = value.distinctBy(LocalTrackRecord::fileKey).map { scanned ->
            val old = previous[scanned.fileKey] ?: return@map scanned
            // A content URI may be reused for a replacement file. A missing size
            // or timestamp is common on an initial document-provider scan.
            if (old.contentUri != scanned.contentUri ||
                knownChange(old.sizeBytes, scanned.sizeBytes) ||
                knownChange(old.lastModifiedMs, scanned.lastModifiedMs) ||
                knownChange(old.durationMs, scanned.durationMs)
            ) return@map scanned.copy(isFavorite = old.isFavorite)
            if (old.editRevision > 0L) return@map old.copy(
                lastModifiedMs = scanned.lastModifiedMs, sizeBytes = scanned.sizeBytes,
                sourceRootUri = scanned.sourceRootUri, displayName = scanned.displayName,
                folderKey = scanned.folderKey ?: old.folderKey, folderName = scanned.folderName ?: old.folderName,
                artworkUri = old.artworkUri ?: scanned.artworkUri,
                cachedLyrics = if (old.lyricsEdited) old.cachedLyrics else scanned.cachedLyrics ?: old.cachedLyrics,
            )
            scanned.copy(
                folderKey = scanned.folderKey ?: old.folderKey, folderName = scanned.folderName ?: old.folderName,
                albumArtist = scanned.albumArtist ?: old.albumArtist, year = scanned.year ?: old.year,
                genre = scanned.genre ?: old.genre, artworkUri = scanned.artworkUri ?: old.artworkUri,
                isFavorite = old.isFavorite,
                recognizedNeteaseId = old.recognizedNeteaseId,
                recognizedTitle = old.recognizedTitle,
                recognizedArtist = old.recognizedArtist,
                recognizedAlbum = old.recognizedAlbum,
                recognizedArtworkUrl = old.recognizedArtworkUrl,
                cachedLyrics = scanned.cachedLyrics ?: old.cachedLyrics,
            )
        }
        writeTracks(merged)
        merged
    }

    private fun knownChange(before: Long, after: Long) = before > 0L && after > 0L && before != after

    // A recognition, embedded artwork or lyrics request can finish after a
    // rescan or a second recognition. Changes to the favorite flag are harmless.
    private fun LocalTrackRecord.stillMatches(expected: LocalTrackRecord) =
        sameEditVersion(expected)

    private fun writeTracks(rows: List<LocalTrackRecord>, durable: Boolean = false) {
        val previous = trackIndex()
        if (previous.rows == rows) return
        val indexed = previous.raw.startsWith(TABLE_PREFIX)
        // Keep small libraries in the original format. Promote only on a real save,
        // and never turn a shrunken library back into one giant preference value.
        val legacy = if (indexed || (table != null && rows.size >= 512)) null else {
            val out = StringBuilder("[")
            for (row in rows) {
                if (out.length > 1) out.append(',')
                out.append(encodeTrack(row).toString())
                if (table != null && out.length > 256 * 1024) break
            }
            if (table != null && out.length > 256 * 1024) null else out.append(']').toString()
        }
        val raw = legacy ?: if (indexed) previous.raw else TABLE_PREFIX + java.util.UUID.randomUUID()
        val next = TrackIndex(raw, java.util.Collections.unmodifiableList(rows))
        if (legacy == null) {
            checkNotNull(table).update(raw, previous.rows.size.takeIf { indexed }, rows.size) { put ->
                rows.forEachIndexed { index, track ->
                    if (!indexed || previous.rows.getOrNull(index) != track) {
                        put(index, encodeTrack(track).toString().toByteArray(Charsets.UTF_8))
                    }
                }
            }
        }
        if (!indexed) {
            val prefs = preferences.edit().putString("tracks", raw)
            if (!durable && legacy != null) prefs.apply()
            else if (!prefs.commit()) {
                // commit can fail after updating SharedPreferences' in-memory map.
                preferences.edit().putString("tracks", previous.raw).apply()
                throw java.io.IOException("本地曲库保存失败，请检查可用空间")
            }
        }
        lastIndex = java.lang.ref.SoftReference(next)
        trackRevision.value++
    }

    fun track(fileKey: String): LocalTrackRecord? = transaction { trackIndex().byKey[fileKey] }

    // Keep a single immutable index alive while restoring a large queue. Re-reading a
    // SoftReference for every song risks reloading the full database under pressure.
    internal fun trackLookup(): Map<String, LocalTrackRecord> = transaction { trackIndex().byKey }

    fun setFavorite(fileKey: String, favorite: Boolean) = transaction {
        val index = trackIndex()
        val current = checkNotNull(index.byKey[fileKey]) { "Local track is no longer in the library" }
        if (current.isFavorite != favorite) {
            writeTracks(index.rows.map { if (it.fileKey == fileKey) it.copy(isFavorite = favorite) else it })
        }
    }

    internal fun applyEdit(
        expected: LocalTrackRecord, payload: LocalMetadataPayload, artwork: String?,
        lyrics: LyricsDocument?, lyricsChanged: Boolean, match: Long?, bytes: Long, modified: Long,
    ): LocalTrackRecord? = transaction {
        val index = trackIndex()
        val current = index.byKey[expected.fileKey]?.takeIf { it.sameEditVersion(expected) } ?: return@transaction null
        val changed = current.copy(
            title = payload.title, artist = payload.artist, album = payload.album,
            albumArtist = payload.albumArtist ?: current.albumArtist,
            genre = payload.genre ?: current.genre, year = payload.date ?: current.year,
            artworkUri = artwork ?: current.artworkUri, recognizedArtworkUrl = artwork ?: current.recognizedArtworkUrl,
            sizeBytes = bytes, lastModifiedMs = modified,
            recognizedTitle = payload.title, recognizedArtist = payload.artist, recognizedAlbum = payload.album,
            recognizedNeteaseId = match?.takeIf { it > 0 },
            cachedLyrics = if (lyricsChanged) lyrics else current.cachedLyrics,
            lyricsEdited = current.lyricsEdited || lyricsChanged, editRevision = current.editRevision + 1,
            artworkEdited = current.artworkEdited || payload.artworkBytes != null && artwork != null,
        )
        writeTracks(index.rows.map { if (it.fileKey == expected.fileKey) changed else it }, durable = true)
        changed
    }

    internal fun updateRecognition(expected: LocalTrackRecord, song: com.lladlam.melox.core.model.SearchSong): LocalTrackRecord? = transaction {
        val rows = tracks()
        val current = rows.firstOrNull { it.fileKey == expected.fileKey } ?: return@transaction null
        if (!current.stillMatches(expected)) return@transaction null
        val rematched = current.recognizedNeteaseId != null && current.recognizedNeteaseId != song.id
        val artwork = current.artworkUri?.takeUnless {
            rematched && it == current.recognizedArtworkUrl && it.startsWith("http", ignoreCase = true)
        }
        val updated = current.copy(
            title = song.name,
            artist = song.artists,
            album = song.album,
            artworkUri = if (current.artworkEdited) artwork else song.artworkUrl ?: artwork,
            recognizedNeteaseId = song.id.takeIf { it > 0L },
            recognizedTitle = song.name,
            recognizedArtist = song.artists,
            recognizedAlbum = song.album,
            recognizedArtworkUrl = if (current.artworkEdited) artwork else
                song.artworkUrl ?: current.recognizedArtworkUrl?.takeUnless { rematched },
            cachedLyrics = current.cachedLyrics?.takeUnless { rematched && it.source != LyricSource.Local },
        )
        writeTracks(rows.map { if (it.fileKey == updated.fileKey) updated else it })
        updated
    }

    internal fun updateArtwork(extracted: List<Pair<LocalTrackRecord, String>>) = transaction {
        if (extracted.isEmpty()) return@transaction false
        val byKey = extracted.associateBy { it.first.fileKey }
        var changed = false
        val updated = tracks().map { track ->
            val (expected, artwork) = byKey[track.fileKey] ?: return@map track
            if (!track.stillMatches(expected) || !track.artworkUri.isNullOrBlank() || artwork.isBlank()) return@map track
            changed = true
            track.copy(artworkUri = artwork)
        }
        if (changed) writeTracks(updated)
        changed
    }

    internal fun updateLyrics(expected: LocalTrackRecord, lyrics: LyricsDocument): Boolean = transaction {
        val rows = tracks()
        val current = rows.firstOrNull { it.fileKey == expected.fileKey } ?: return@transaction false
        if (current.lyricsEdited || !current.stillMatches(expected)) return@transaction false
        writeTracks(rows.map { if (it.fileKey == current.fileKey) current.copy(cachedLyrics = lyrics) else it })
        true
    }

    fun playlists(): List<LocalPlaylist> = transaction {
        val raw = preferences.getString("playlists", null) ?: return@transaction emptyList()
        val previous = lastPlaylists.get()
        if (previous != null && previous.first === raw) return@transaction previous.second
        val rows = decodeArray(raw).mapNotNull { value ->
            val item = value as? JSONObject ?: return@mapNotNull null
            val id = item.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val keys = item.optJSONArray("trackKeys")?.let { array ->
                buildList { for (index in 0 until array.length()) add(array.optString(index)) }
            }.orEmpty()
            LocalPlaylist(id, item.optString("name").ifBlank { "本地歌单" }, keys)
        }
        java.util.Collections.unmodifiableList(rows).also {
            lastPlaylists = java.lang.ref.SoftReference(raw to it)
        }
    }

    fun folderPlaylists(): List<LocalPlaylist> = transaction { trackIndex() }.folders

    // A folder can have many thousands of tracks. Keep at most the four most
    // recently browsed key lists per track snapshot, resolved before pagination
    // so missing files do not leave empty pages. A playlist edit replaces its keys.
    internal fun playlistRecords(id: String): List<LocalTrackRecord> = transaction {
        val index = trackIndex()
        val source = if (id.startsWith(SCAN_FOLDER_PREFIX)) index.folders else playlists()
        val playlist = source.firstOrNull { it.id == id } ?: return@transaction emptyList()
        val cache = index.browsed
        val hit = cache[id]
        if (hit != null && hit.first === playlist) return@transaction hit.second
        val records = java.util.Collections.unmodifiableList(playlist.trackKeys.mapNotNull(index.byKey::get))
        cache[id] = playlist to records
        if (cache.size > 4) cache.remove(cache.keys.first())
        records
    }

    fun savePlaylist(playlist: LocalPlaylist) = transaction {
        val existing = playlists()
        val pos = existing.indexOfFirst { it.id == playlist.id }
        if (pos != -1 && existing[pos] == playlist) return@transaction
        val updated = if (pos == -1) existing + playlist else existing.toMutableList().apply { this[pos] = playlist }
        writePlaylists(updated)
    }

    fun removePlaylist(id: String) = transaction {
        val existing = playlists()
        val updated = existing.filterNot { it.id == id }
        if (updated.size != existing.size) writePlaylists(updated)
    }

    private fun writePlaylists(updated: List<LocalPlaylist>) {
        val array = JSONArray()
        updated.forEach { value ->
            array.put(
                JSONObject()
                    .put("id", value.id)
                    .put("name", value.name)
                    .put("trackKeys", JSONArray(value.trackKeys)),
            )
        }
        preferences.edit().putString("playlists", array.toString()).apply()
        LocalLibraryRevision.bump()
    }

    fun scanRoots(): List<LocalScanRoot> = readArray("roots").mapNotNull { value ->
        val item = value as? JSONObject ?: return@mapNotNull null
        val uri = item.optString("uri").takeIf(String::isNotBlank) ?: return@mapNotNull null
        LocalScanRoot(uri, item.optInt("flags", 0))
    }

    fun addScanRoot(root: LocalScanRoot) = transaction {
        val roots = scanRoots().filterNot { it.uri == root.uri } + root
        val array = JSONArray()
        roots.forEach { array.put(JSONObject().put("uri", it.uri).put("flags", it.persistedFlags)) }
        preferences.edit().putString("roots", array.toString()).apply()
    }

    fun removeScanRoot(uri: String) = transaction {
        val array = JSONArray()
        scanRoots().filterNot { it.uri == uri }.forEach {
            array.put(JSONObject().put("uri", it.uri).put("flags", it.persistedFlags))
        }
        preferences.edit().putString("roots", array.toString()).apply()
    }

    private fun readArray(key: String): List<Any> {
        val raw = preferences.getString(key, null) ?: return emptyList()
        return decodeArray(raw)
    }

    private fun decodeArray(raw: String): List<Any> {
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList { for (index in 0 until array.length()) add(array.opt(index)) }
    }

    private fun encodeTrack(track: LocalTrackRecord) = JSONObject()
        .put("fileKey", track.fileKey)
        .put("contentUri", track.contentUri)
        .put("displayName", track.displayName)
        .put("title", track.title)
        .put("artist", track.artist)
        .put("album", track.album)
        .put("durationMs", track.durationMs)
        .put("mimeType", track.mimeType)
        .put("sizeBytes", track.sizeBytes)
        .put("lastModifiedMs", track.lastModifiedMs)
        .put("sourceRootUri", track.sourceRootUri)
        .put("artworkUri", track.artworkUri)
        .put("folderKey", track.folderKey)
        .put("folderName", track.folderName)
        .put("isFavorite", track.isFavorite)
        .put("recognizedNeteaseId", track.recognizedNeteaseId)
        .put("recognizedTitle", track.recognizedTitle)
        .put("recognizedArtist", track.recognizedArtist)
        .put("recognizedAlbum", track.recognizedAlbum)
        .put("recognizedArtworkUrl", track.recognizedArtworkUrl)
        .put("albumArtist", track.albumArtist)
        .put("genre", track.genre)
        .put("year", track.year)
        .apply {
            if (track.editRevision > 0) put("editRevision", track.editRevision)
            if (track.lyricsEdited) put("lyricsEdited", true)
            if (track.artworkEdited) put("artworkEdited", true)
        }
        .put("cachedLyrics", track.cachedLyrics?.let(LocalLyricsCodec::encodeLyrics))

    private fun decodeTrack(value: Any): LocalTrackRecord? {
        val item = value as? JSONObject ?: return null
        val key = item.optString("fileKey").takeIf(String::isNotBlank) ?: return null
        return LocalTrackRecord(
            fileKey = key,
            contentUri = item.optString("contentUri"),
            displayName = item.optString("displayName"),
            title = item.optString("title"),
            artist = item.optString("artist"),
            album = item.optString("album"),
            durationMs = item.optLong("durationMs"),
            mimeType = item.optString("mimeType").takeIf(String::isNotBlank),
            sizeBytes = item.optLong("sizeBytes"),
            lastModifiedMs = item.optLong("lastModifiedMs"),
            sourceRootUri = item.optString("sourceRootUri").takeIf(String::isNotBlank),
            artworkUri = item.optString("artworkUri").takeIf(String::isNotBlank),
            isFavorite = item.optBoolean("isFavorite"),
            recognizedNeteaseId = item.optLong("recognizedNeteaseId").takeIf { it > 0L },
            recognizedTitle = item.optString("recognizedTitle").takeIf(String::isNotBlank),
            recognizedArtist = item.optString("recognizedArtist").takeIf(String::isNotBlank),
            recognizedAlbum = item.optString("recognizedAlbum").takeIf(String::isNotBlank),
            recognizedArtworkUrl = item.optString("recognizedArtworkUrl").takeIf(String::isNotBlank),
            albumArtist = if (item.has("albumArtist")) item.optString("albumArtist") else null,
            genre = if (item.has("genre")) item.optString("genre") else null,
            year = if (item.has("year")) item.optString("year") else null,
            editRevision = item.optLong("editRevision"),
            lyricsEdited = item.optBoolean("lyricsEdited"),
            artworkEdited = item.optBoolean("artworkEdited"),
            folderKey = item.optString("folderKey").takeIf(String::isNotBlank),
            folderName = item.optString("folderName").takeIf(String::isNotBlank),
            cachedLyrics = item.optJSONObject("cachedLyrics")?.let(LocalLyricsCodec::decodeLyrics),
        )
    }

    internal companion object {
        private const val TABLE_PREFIX = "lunora-db-1:"
        private val lock = Any()
        private var lastPlaylists = java.lang.ref.SoftReference<Pair<String, List<LocalPlaylist>>>(null)
        private var lastIndex = java.lang.ref.SoftReference<TrackIndex>(null)
        private val trackRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)
        val changes: kotlinx.coroutines.flow.StateFlow<Long> get() = trackRevision
    }
}

internal object LocalLyricsCodec {
    internal fun encodeLyrics(document: LyricsDocument) = JSONObject()
        .put("source", document.source.name)
        .put("quality", document.quality.name)
        .put("pseudoTimingAllowed", document.pseudoTimingAllowed)
        .put("autoSyncModelKey", document.autoSyncModelKey)
        .put("recognitionFallback", document.recognitionFallback)
        .put("isUnsynchronized", document.isUnsynchronized)
        .put("lines", JSONArray().apply { document.lines.forEach { line ->
            put(JSONObject()
                .put("timeMs", line.timeMs).put("durationMs", line.durationMs).put("text", line.text)
                .put("translation", line.translation).put("romanization", line.romanization)
                .put("adaptTranslation", line.adaptTranslation)
                .put("agent", line.agent?.let(::encodeAgent))
                .put("accompaniment", JSONArray().apply { line.accompaniment.forEach { backing ->
                    put(JSONObject().put("timeMs", backing.timeMs).put("durationMs", backing.durationMs)
                        .put("text", backing.text).put("translation", backing.translation)
                        .put("romanization", backing.romanization).put("agent", backing.agent?.let(::encodeAgent))
                        .put("timingKind", backing.timingKind.name)
                        .put("translationSyllables", JSONArray().apply {
                            backing.translationSyllables.forEach { put(encodeSyllable(it)) }
                        })
                        .put("syllables", JSONArray().apply { backing.syllables.forEach { put(encodeSyllable(it)) } }))
                } })
                .put("timingKind", line.timingKind.name)
                .put("syllables", JSONArray().apply { line.syllables.forEach { put(encodeSyllable(it)) } })
                .put("translationSyllables", JSONArray().apply { line.translationSyllables.forEach { put(encodeSyllable(it)) } })
                .put("romanizationSyllables", JSONArray().apply { line.romanizationSyllables.forEach { put(encodeSyllable(it)) } }))
        } })

    private fun encodeSyllable(value: LyricSyllable) = JSONObject()
        .put("text", value.text).put("startTimeMs", value.startTimeMs).put("endTimeMs", value.endTimeMs)

    internal fun decodeLyrics(value: JSONObject): LyricsDocument = LyricsDocument(
        lines = buildList {
            val lines = value.optJSONArray("lines") ?: return@buildList
            for (index in 0 until lines.length()) {
                val line = lines.optJSONObject(index) ?: continue
                add(LyricLine(
                    timeMs = line.optLong("timeMs"),
                    durationMs = line.optLong("durationMs").takeIf { !line.isNull("durationMs") },
                    text = line.optString("text"),
                    translation = line.optString("translation").takeIf(String::isNotBlank),
                    romanization = line.optString("romanization").takeIf(String::isNotBlank),
                    adaptTranslation = line.optBoolean("adaptTranslation", false),
                    agent = line.optJSONObject("agent")?.let(::decodeAgent),
                    accompaniment = buildList {
                        val backing = line.optJSONArray("accompaniment") ?: return@buildList
                        for (backingIndex in 0 until backing.length()) {
                            val item = backing.optJSONObject(backingIndex) ?: continue
                            add(LyricAccompaniment(
                                timeMs = item.optLong("timeMs"),
                                durationMs = item.optLong("durationMs").takeIf { !item.isNull("durationMs") },
                                text = item.optString("text"),
                                translation = item.optString("translation").takeIf(String::isNotBlank),
                                romanization = item.optString("romanization").takeIf(String::isNotBlank),
                                agent = item.optJSONObject("agent")?.let(::decodeAgent),
                                syllables = decodeSyllables(item.optJSONArray("syllables")),
                                translationSyllables = decodeSyllables(item.optJSONArray("translationSyllables")),
                                timingKind = runCatching { LyricTimingKind.valueOf(item.optString("timingKind")) }
                                    .getOrDefault(LyricTimingKind.Precise),
                            ))
                        }
                    },
                    timingKind = runCatching { LyricTimingKind.valueOf(line.optString("timingKind")) }.getOrDefault(LyricTimingKind.Precise),
                    syllables = decodeSyllables(line.optJSONArray("syllables")),
                    translationSyllables = decodeSyllables(line.optJSONArray("translationSyllables")),
                    romanizationSyllables = decodeSyllables(line.optJSONArray("romanizationSyllables")),
                ))
            }
        },
        source = runCatching { LyricSource.valueOf(value.optString("source")) }.getOrDefault(LyricSource.Local),
        quality = runCatching { LyricQuality.valueOf(value.optString("quality")) }.getOrDefault(LyricQuality.Fallback),
        pseudoTimingAllowed = value.optBoolean("pseudoTimingAllowed", true),
        autoSyncModelKey = value.optString("autoSyncModelKey").takeIf(String::isNotBlank),
        recognitionFallback = value.optBoolean("recognitionFallback", false),
        isUnsynchronized = value.optBoolean("isUnsynchronized", false),
    )

    private fun decodeSyllables(array: JSONArray?): List<LyricSyllable> = buildList {
        if (array == null) return@buildList
        for (index in 0 until array.length()) {
            val value = array.optJSONObject(index) ?: continue
            add(LyricSyllable(value.optString("text"), value.optLong("startTimeMs"), value.optLong("endTimeMs")))
        }
    }

    private fun encodeAgent(agent: LyricAgent) = JSONObject()
        .put("id", agent.id).put("name", agent.name).put("alignment", agent.alignment.name)

    private fun decodeAgent(value: JSONObject) = LyricAgent(
        value.optString("id"), value.optString("name"),
        runCatching { LyricAgentAlignment.valueOf(value.optString("alignment")) }.getOrDefault(LyricAgentAlignment.Normal),
    )
}
