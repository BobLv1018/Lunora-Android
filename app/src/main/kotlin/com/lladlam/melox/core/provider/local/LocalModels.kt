package com.lladlam.melox.core.provider.local

import com.lladlam.melox.core.lyrics.LyricsDocument

data class LocalTrackRecord(
    val fileKey: String,
    val contentUri: String,
    val displayName: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mimeType: String?,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sourceRootUri: String? = null,
    val artworkUri: String? = null,
    val isFavorite: Boolean = false,
    val recognizedNeteaseId: Long? = null,
    val recognizedTitle: String? = null,
    val recognizedArtist: String? = null,
    val recognizedAlbum: String? = null,
    val recognizedArtworkUrl: String? = null,
    val cachedLyrics: LyricsDocument? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: String? = null,
    val editRevision: Long = 0L,
    val lyricsEdited: Boolean = false,
    /** Optional for old libraries. Use an opaque parent identity, not an absolute path. */
    val folderKey: String? = null,
    val folderName: String? = null,
    /** Scanned front covers and editor-generated JPEGs share the artwork store. */
    val artworkEdited: Boolean = false,
) {
    internal fun matchesStorage(bytes: Long, modifiedSeconds: Long): Boolean =
        (sizeBytes <= 0L || bytes == sizeBytes) &&
            (lastModifiedMs < 1_000L || modifiedSeconds <= 0L || lastModifiedMs / 1_000L == modifiedSeconds)

    internal fun sameEditVersion(other: LocalTrackRecord) = matchesFileSnapshot(other) &&
        recognizedNeteaseId == other.recognizedNeteaseId && editRevision == other.editRevision

    internal fun matchesFileSnapshot(other: LocalTrackRecord): Boolean =
        fileKey == other.fileKey && contentUri == other.contentUri && durationMs == other.durationMs &&
            sizeBytes == other.sizeBytes && lastModifiedMs == other.lastModifiedMs
}

data class LocalScanRoot(
    val uri: String,
    val persistedFlags: Int,
)

data class LocalPlaylist(
    val id: String,
    val name: String,
    val trackKeys: List<String> = emptyList(),
) {
    internal fun withTrack(fileKey: String): LocalPlaylist =
        if (fileKey in trackKeys) this else copy(trackKeys = trackKeys + fileKey)
}
