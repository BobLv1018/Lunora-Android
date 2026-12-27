package com.lladlam.melox.core.music.provider

import com.lladlam.melox.core.music.model.MusicSource
import kotlinx.coroutines.flow.*

/** Session boundaries invalidate screens and late responses without keeping credentials in UI keys. */
internal object ProviderAccountChanges {
    private val versions = MutableStateFlow<Map<MusicSource, Long>>(emptyMap())
    val epochs = versions.asStateFlow()

    fun current(source: MusicSource?): Long = epochs.value[source] ?: 0L

    fun changed(source: MusicSource) {
        versions.update { old -> old + (source to (old[source] ?: 0L) + 1L) }
    }

    fun observe(source: MusicSource?): Flow<Long> = epochs
        .map { it[source] ?: 0L }
        .distinctUntilChanged()
}
