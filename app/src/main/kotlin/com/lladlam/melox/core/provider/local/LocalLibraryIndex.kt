package com.lladlam.melox.core.provider.local

import com.lladlam.melox.core.music.model.MusicAlbumSummary
import com.lladlam.melox.core.music.model.MusicArtistRef
import com.lladlam.melox.core.music.model.MusicArtistSummary
import com.lladlam.melox.core.music.model.MusicPage
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import java.security.MessageDigest

/**
 * 本地曲库里"专辑 / 艺人"这两个维度的聚合。
 *
 * 本地库没有服务端，也就没有真正的专辑 id、艺人 id —— 这两层是**从曲目推导**出来的：
 * 用 `(专辑名, 艺人名)` / `艺人名` 做分组键，取其 SHA-256 前 40 位 hex 合成一个稳定的
 * [MusicResourceId]。
 *
 * 稳定性要求（很重要）：
 * - 同一个分组每次算出来的 id 必须一致，否则点开专辑详情反查不到曲目、也算不进分页；
 * - 所以 id **只依赖名称**，不依赖曲目顺序、数量、扫描时间；
 * - 反查时也不解析 hex，而是重新分组再比 id（见 `LocalProvider.albumDetail`），
 *   这样永远不会出现"id 与分组不一致"的脏状态。
 */
internal const val LOCAL_UNKNOWN_ALBUM = "未知专辑"
internal const val LOCAL_UNKNOWN_ARTIST = "未知歌手"

internal fun LocalTrackRecord.localTrackTitle(): String =
    (recognizedTitle ?: title).trim().ifBlank { displayName }

internal fun LocalTrackRecord.matchesSearch(query: String): Boolean =
    title.contains(query, ignoreCase = true) || artist.contains(query, ignoreCase = true) ||
        album.contains(query, ignoreCase = true) || displayName.contains(query, ignoreCase = true) ||
        recognizedTitle?.contains(query, ignoreCase = true) == true ||
        recognizedArtist?.contains(query, ignoreCase = true) == true ||
        recognizedAlbum?.contains(query, ignoreCase = true) == true ||
        albumArtist?.contains(query, ignoreCase = true) == true

internal fun LocalTrackRecord.localArtistName(): String =
    (recognizedArtist ?: artist).trim().ifBlank { LOCAL_UNKNOWN_ARTIST }

internal fun LocalTrackRecord.localAlbumName(): String =
    (recognizedAlbum ?: album).trim().ifBlank { LOCAL_UNKNOWN_ALBUM }

internal fun LocalTrackRecord.localArtworkSource(): String? = recognizedArtworkUrl ?: artworkUri

private fun LocalTrackRecord.groupArtist() =
    albumArtist?.trim()?.takeIf(String::isNotBlank) ?: localArtistName()

/** 组内曲目的稳定顺序：标题升序，同名再按 fileKey 兜底。 */
internal val LocalTrackOrder: Comparator<LocalTrackRecord> =
    compareBy<LocalTrackRecord> { it.localTrackTitle().lowercase() }.thenBy { it.fileKey }

internal data class LocalAlbumGroup(
    val name: String,
    val artistName: String,
    val records: List<LocalTrackRecord>,
) {
    val id: MusicResourceId = MusicResourceId(MusicSource.Local, "album:" + localIndexDigest("$name\u0000$artistName"))

    val artworkUrl: String?
        get() = records.firstNotNullOfOrNull { it.localArtworkSource() }

    fun toSummary(): MusicAlbumSummary = MusicAlbumSummary(
        id = id,
        title = name,
        artworkUrl = artworkUrl,
        artists = listOf(MusicArtistRef(name = artistName)),
        trackCount = records.size.toLong(),
    )
}

internal data class LocalArtistGroup(
    val name: String,
    val records: List<LocalTrackRecord>,
) {
    val id: MusicResourceId = MusicResourceId(MusicSource.Local, "artist:" + localIndexDigest("artist\u0000$name"))

    val artworkUrl: String?
        get() = records.firstNotNullOfOrNull { it.localArtworkSource() }

    val albumCount: Int
        get() = records.map { it.localAlbumName() }.distinct().size

    fun toSummary(): MusicArtistSummary = MusicArtistSummary(
        id = id,
        name = name,
        artworkUrl = artworkUrl,
        songCount = records.size.toLong(),
        albumCount = albumCount.toLong(),
    )
}

internal fun localAlbumGroups(records: List<LocalTrackRecord>): List<LocalAlbumGroup> =
    records.groupBy { it.localAlbumName() to it.groupArtist() }
        .map { (key, group) ->
            LocalAlbumGroup(
                name = key.first,
                artistName = key.second,
                records = group.sortedWith(LocalTrackOrder),
            )
        }
        .sortedWith(compareBy({ it.name.lowercase() }, { it.artistName.lowercase() }, { it.id.value }))

internal fun localArtistGroups(records: List<LocalTrackRecord>): List<LocalArtistGroup> =
    records.groupBy { it.localArtistName() }
        .map { (name, group) -> LocalArtistGroup(name = name, records = group.sortedWith(LocalTrackOrder)) }
        .sortedWith(compareBy({ it.name.lowercase() }, { it.id.value }))

internal fun localNormalizeQuery(value: String): String = value.trim().lowercase()

internal inline fun <T, R> mappedLocalPage(
    values: List<T>, page: Int, pageSize: Int, transform: (T) -> R,
): MusicPage<R> {
    val window = localPage(values, page, pageSize)
    return MusicPage(window.items.map(transform), window.page, window.pageSize, window.total, window.hasMore)
}

internal fun <T> localPage(values: List<T>, page: Int, pageSize: Int): MusicPage<T> {
    val safePage = page.coerceAtLeast(1)
    val safeSize = pageSize.coerceAtLeast(1)
    val from = ((safePage.toLong() - 1L) * safeSize).coerceAtMost(values.size.toLong()).toInt()
    return MusicPage(
        items = values.subList(from, from + minOf(safeSize, values.size - from)).toList(),
        page = safePage,
        pageSize = safeSize,
        total = values.size.toLong(),
    )
}

internal fun localIndexDigest(value: String): String =
    localFileKey(value).take(40)

internal fun localFileKey(value: String): String =
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).toHexString()

internal const val SCAN_FOLDER_PREFIX = "folder_scan:"

/** Never probe fileKey as a filesystem path. It is a digest of the track URI. */
internal fun localFolders(rows: List<LocalTrackRecord>): List<LocalPlaylist> =
    rows.groupBy { it.folderKey }.map { (identity, group) ->
        val title = group.first().folderName?.ifBlank { null } ?: "本地音乐文件夹"
        LocalPlaylist(SCAN_FOLDER_PREFIX + (identity ?: "legacy"), title,
            java.util.Collections.unmodifiableList(group.map(LocalTrackRecord::fileKey)))
    }
