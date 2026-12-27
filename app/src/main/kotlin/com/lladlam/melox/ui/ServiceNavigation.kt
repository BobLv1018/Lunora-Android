package com.lladlam.melox.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.MusicProviderSelectionStore
import com.lladlam.melox.core.provider.lxuser.LxUserSourceStore
import com.lladlam.melox.ui.settings.BottomTabStyle
import com.lladlam.melox.ui.settings.MeloXSettingsPreferences
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime

// A script backed by the Netease catalog is still a script, not the user's Netease account.
internal val LocalHeartTab = compositionLocalOf { false }
internal val LocalServiceTabs = compositionLocalOf { AppTab.entries.toList() }
internal val LocalNavigationHasSearch = compositionLocalOf { false }

// "Search" is a special destination, not a member of availableRootTabs.
// The rail and capsule already expose their own independent search control.
internal fun navigationHasSearch(docked: Boolean, rail: Boolean, available: List<AppTab>,
    order: List<String>, count: Int, mine: Boolean = true, more: Boolean = false): Boolean {
    if (!docked || rail) return true
    val pages = com.lladlam.melox.ui.settings.availableDockTabs(
        order, available.mapTo(mutableSetOf()) { it.name }, count, mine,
    )
    return AppTab.Search.name in com.lladlam.melox.ui.settings.dockButtonSlots(pages, mine, more)
}
internal val LocalServiceSelector = compositionLocalOf<((MusicSource) -> Unit)?> { null }

@Composable
internal fun AppTab.tabLabel(): String =
    if (this == AppTab.Swipe && LocalHeartTab.current) "心动模式" else stringResource(titleRes)

internal fun suggestedNavigation(previous: MusicSource?, next: MusicSource, current: BottomTabStyle): BottomTabStyle? {
    if (next == previous) return null
    val target = when (next) {
        MusicSource.QQMusic -> BottomTabStyle.Docked
        MusicSource.Netease -> BottomTabStyle.Cloud
        else -> return null
    }
    return target.takeUnless { it == current }
}

// Called only for an explicit service selection (including the successful login callback).
// The embedded account hub can forward the same event. Only the first writer offers the layout.
@Composable
internal fun rememberSelectService(): (MusicSource) -> Unit {
    val app = LocalContext.current.applicationContext
    var offer by rememberSaveable { mutableStateOf<BottomTabStyle?>(null) }
    val revision by MusicProviderSelectionStore.changes.collectAsState()
    val scripts by LxUserSourceStore.changes.collectAsState()
    fun current() = if (LxUserSourceStore.exclusiveId(app) == null)
        MusicProviderSelectionStore.selectedSourceId(app).builtIn else null
    offer?.let { target ->
        val expected = if (target == BottomTabStyle.Cloud) MusicSource.Netease else MusicSource.QQMusic
        LaunchedEffect(revision, scripts) { if (current() != expected) offer = null }
        MeloXAppDialog(
            title = "切换到 ${target.label} 导航栏？",
            message = "已切换音乐服务。可以沿用现在的导航栏，也可以使用${target.label}布局。每种布局都会保留你设置的标签顺序。",
            dismissLabel = "保留当前", confirmLabel = "切换导航",
            onDismiss = { offer = null },
            onConfirm = {
                if (current() == expected) MeloXSettingsPreferences.setString(app, BottomTabStyle.KEY, target.name)
                offer = null
            },
        )
    }
    return { source ->
        val previous = current()
        if (previous != source) {
            MusicProviderSelectionStore.setSelectedSource(app, source)
            com.lladlam.melox.ui.discovery.ServicePreparation.selectCurrent(app)
            offer = suggestedNavigation(previous, source, MeloXSettingsRuntime.bottomTabStyle)
        }
    }
}
