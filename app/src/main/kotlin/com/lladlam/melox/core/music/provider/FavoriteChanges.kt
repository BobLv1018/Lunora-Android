package com.lladlam.melox.core.music.provider

import com.lladlam.melox.core.music.model.MusicSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** A retained library can miss an event while off screen. Keep a generation per service. */
internal object FavoriteChanges {
    private val versions = MusicSource.entries.associateWith { MutableStateFlow(0L) }
    fun revision(source: MusicSource): StateFlow<Long> = versions.getValue(source)
    fun committed(source: MusicSource) = versions.getValue(source).update { it + 1L }
}
