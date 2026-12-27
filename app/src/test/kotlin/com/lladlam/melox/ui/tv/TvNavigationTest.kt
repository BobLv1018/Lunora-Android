package com.lladlam.melox.ui.tv

import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.provider.LibraryKind
import com.lladlam.melox.core.music.provider.MusicCapability
import com.lladlam.melox.core.music.provider.MusicProvider
import com.lladlam.melox.core.music.provider.searchCatalogKinds
import org.junit.Assert.*
import org.junit.Test

class TvNavigationTest {
    private fun provider(id: MusicSource) = object : MusicProvider {
        override val source = id
        override val displayName = id.name
        override val capabilities = setOf(MusicCapability.Search)
    }

    @Test fun directSearchStaysWithinTheSelectedScript() {
        val songs = listOf(LibraryKind.Songs)
        assertEquals(songs, searchCatalogKinds(null))
        assertEquals(songs, searchCatalogKinds(provider(MusicSource.Local)))
        assertEquals(songs, searchCatalogKinds(provider(MusicSource.Netease), direct = true))
    }

    @Test fun neteaseUsesTheSameRichSearchAsThePhone() {
        assertEquals(LibraryKind.entries.toList(), searchCatalogKinds(provider(MusicSource.Netease)))
    }

    @Test fun cloudHistoryIsSeparateFromDeviceHistoryAndOtherSearchTypes() {
        val history = TvRequest(provider(MusicSource.Netease).sourceId, null, null,
            TvSection.History, "", null, LibraryKind.Songs)
        assertNotEquals(history, history.copy(cloudHistory = true))
        val scope = com.lladlam.melox.playback.HistoryScope(history.source, "account-a", "云音乐")
        assertNotEquals(history.copy(historyScope = scope), history.copy(historyScope = scope.copy(bucket = "account-b")))
        val search = history.copy(section = TvSection.Search, query = "abc")
        assertNotEquals(search, search.copy(kind = LibraryKind.Artists))
    }

    @Test fun dpadReversesBetweenRegionsAndDoesNotWrap() {
        assertNull(tvNeighbor(TvRegion.Rail, false))
        assertNull(tvNeighbor(TvRegion.Transport, true))
        for (region in TvRegion.entries) for (right in listOf(true, false)) {
            val target = tvNeighbor(region, right) ?: continue
            assertEquals(region, tvNeighbor(target, !right))
        }
    }

    @Test fun noInfinitePagingWhenSourceRepeatsTheFirstPage() {
        val a = MusicTrack(MusicResourceId(MusicSource.Netease, "1"), "a", emptyList())
        val b = a.copy(id = MusicResourceId(MusicSource.QQMusic, "1"), title = "b")
        val shelf = TvShelf(listOf(a), more = true)
        assertFalse(shelf.append(shelf).more)
        val extended = shelf.append(TvShelf(listOf(a, b, b), more = true))
        assertTrue(extended.more)
        assertEquals(listOf(a, b), extended.tracks)
        assertFalse(extended.append(TvShelf()).more)
    }
}
