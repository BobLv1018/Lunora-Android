package com.lladlam.melox.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lladlam.melox.R
import com.lladlam.melox.ui.MeloXBottomContentClearance
import com.lladlam.melox.ui.glass.MeloXGlassIconButton
import com.lladlam.melox.ui.glass.MeloXGlassTextField
import com.lladlam.melox.ui.glass.MeloXIosGroupedList
import com.lladlam.melox.ui.glass.MeloXIosListRow
import com.lladlam.melox.ui.glass.MeloXPinnedListPage
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.meloXMorphOrigin
import com.lladlam.melox.ui.theme.meloXAccent

private data class GuideTopic(val labels: Int, val icon: MeloXSymbol, val settings: SettingsRoute? = null)

// Only link to pages that are available regardless of the active account or music service.
private val topics = listOf(
    GuideTopic(R.array.guide_services, MeloXSymbol.MusicNote),
    GuideTopic(R.array.guide_discover, MeloXSymbol.Explore, SettingsRoute.TabHome),
    GuideTopic(R.array.guide_search, MeloXSymbol.Microphone, SettingsRoute.Recognition),
    GuideTopic(R.array.guide_library, MeloXSymbol.Library, SettingsRoute.Content),
    GuideTopic(R.array.guide_history, MeloXSymbol.Clock, SettingsRoute.DailyHistory),
    GuideTopic(R.array.guide_player, MeloXSymbol.Play, SettingsRoute.TabPlayer),
    GuideTopic(R.array.guide_queue, MeloXSymbol.AutoMix),
    GuideTopic(R.array.guide_sound, MeloXSymbol.Volume, SettingsRoute.Playback),
    GuideTopic(R.array.guide_lyrics, MeloXSymbol.Lyrics, SettingsRoute.Lyrics),
    GuideTopic(R.array.guide_notifications, MeloXSymbol.Quote, SettingsRoute.SystemPlayback),
    GuideTopic(R.array.guide_devices, MeloXSymbol.Devices),
    GuideTopic(R.array.guide_social, MeloXSymbol.Comment),
    GuideTopic(R.array.guide_downloads, MeloXSymbol.Download, SettingsRoute.Storage),
    GuideTopic(R.array.guide_style, MeloXSymbol.Sparkles, SettingsRoute.PlayerAppearance),
    GuideTopic(R.array.guide_tabs, MeloXSymbol.Apps, SettingsRoute.TabLayout),
    GuideTopic(R.array.guide_general, MeloXSymbol.Settings, SettingsRoute.General),
    GuideTopic(R.array.guide_plugins, MeloXSymbol.Switch, SettingsRoute.Plugins),
    GuideTopic(R.array.guide_labs, MeloXSymbol.RadioWaves, SettingsRoute.Experimental),
    GuideTopic(R.array.guide_privacy, MeloXSymbol.Info, SettingsRoute.Legal),
)

internal fun guideOrigin(route: SettingsRoute) = "about_guide_${route.name}"

@Composable
internal fun LunoraAboutPage(
    onBack: () -> Unit,
    onOpenSettings: (SettingsRoute) -> Unit,
    header: @Composable () -> Unit,
    credits: @Composable () -> Unit,
) {
    val resources = LocalResources.current
    val sections = remember(resources, LocalConfiguration.current) {
        topics.map { it to GuideSection.fromLabels(resources.getStringArray(it.labels)) }
    }
    var expanded by rememberSaveable { mutableStateOf(emptyList<Int>()) }
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val searching = query != null
    val filtering = !query.isNullOrBlank()
    val results = remember(sections, query) {
        if (!filtering) sections else sections.mapNotNull { (topic, section) ->
            section.matching(query.orEmpty())?.let { topic to it }
        }
    }
    val focus = LocalFocusManager.current
    fun closeSearch() {
        focus.clearFocus()
        query = null
    }
    BackHandler(enabled = searching) { closeSearch() }
    // Keep the browsing position and expanded topics intact while searching.
    val browsingState = rememberLazyListState()
    val searchState = if (searching) rememberLazyListState() else null
    MeloXPinnedListPage(
        title = SettingsRoute.About.title,
        onNavigateBack = { if (searching) closeSearch() else onBack() },
        listState = searchState ?: browsingState,
        edgeFeedback = false,
        bottomPadding = MeloXBottomContentClearance,
        modifier = Modifier.imePadding(),
        actions = {
            MeloXGlassIconButton(
                symbol = if (searching) MeloXSymbol.Xmark else MeloXSymbol.Search,
                contentDescription = stringResource(if (searching) R.string.lunora_guide_close else R.string.lunora_guide_search),
                onClick = { if (searching) closeSearch() else query = "" },
            )
        },
    ) {
        if (searching) {
            item(key = "guide-search") {
                val requester = remember { FocusRequester() }
                var focusedOnce by rememberSaveable { mutableStateOf(false) }
                MeloXGlassTextField(
                    value = query.orEmpty(),
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(requester),
                    leadingContent = {
                        MeloXSymbolIcon(MeloXSymbol.Search, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    placeholder = { Text(stringResource(R.string.lunora_guide_hint), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    textStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                )
                LaunchedEffect(Unit) {
                    if (!focusedOnce) {
                        requester.requestFocus()
                        focusedOnce = true
                    }
                }
            }
        } else {
            item(key = "guide-brand") { Column { header() } }
        }
        item(key = "guide-title") {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.lunora_guide_title),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    fontWeight = FontWeight.SemiBold, fontSize = 21.sp,
                )
                if (filtering) {
                    TextButton(onClick = { query = "" }) { Text(stringResource(R.string.lunora_guide_clear), color = meloXAccent()) }
                } else {
                    val all = expanded.size == sections.size
                    TextButton(onClick = { expanded = if (all) emptyList() else topics.map { it.labels } }) {
                        Text(stringResource(if (all) R.string.lunora_guide_collapse_all else R.string.lunora_guide_expand_all), color = meloXAccent())
                    }
                }
            }
        }
        if (results.isEmpty()) item(key = "guide-empty") {
            Text(stringResource(R.string.lunora_guide_empty), Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 22.sp)
        }
        results.forEach { (topic, section) ->
            item(key = topic.labels) {
                GuideCard(
                    icon = topic.icon, section = section, target = topic.settings,
                    open = filtering || topic.labels in expanded,
                    onToggle = if (filtering) null else ({
                        expanded = if (topic.labels in expanded) expanded - topic.labels else expanded + topic.labels
                    }),
                    onOpenSettings = { focus.clearFocus(); onOpenSettings(it) },
                )
            }
        }
        if (!searching) item(key = "guide-credits") { Column { credits() } }
    }
}

@Composable
private fun GuideCard(
    icon: MeloXSymbol,
    section: GuideSection,
    target: SettingsRoute?,
    open: Boolean,
    onToggle: (() -> Unit)?,
    onOpenSettings: (SettingsRoute) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val accent = meloXAccent()
    val duration = if (MeloXSettingsRuntime.reduceMotion) 0 else 190
    val action = stringResource(if (open) R.string.lunora_guide_collapse else R.string.lunora_guide_expand)
    MeloXIosGroupedList(surfaceColor = colors.surface) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (onToggle == null) Modifier else Modifier.clickable(
                    role = Role.Button, onClickLabel = action, onClick = onToggle))
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(38.dp).background(accent.copy(alpha = .11f), CircleShape), contentAlignment = Alignment.Center) {
                MeloXSymbolIcon(icon, Modifier.size(22.dp), accent, iconSize = 21.sp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(section.title, Modifier.semantics { heading() }, color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (onToggle != null) Text(section.summary, fontSize = 13.sp, lineHeight = 19.sp, color = colors.onSurfaceVariant)
            }
            if (onToggle != null) {
                val angle = animateFloatAsState(if (open) 90f else 0f, tween(duration), label = "guideArrow")
                MeloXSymbolIcon(MeloXSymbol.ChevronRight, Modifier.size(18.dp).graphicsLayer { rotationZ = angle.value },
                    colors.onSurfaceVariant, iconSize = 17.sp)
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(duration), expandFrom = Alignment.Top) + fadeIn(tween(duration)),
            exit = shrinkVertically(tween(duration), shrinkTowards = Alignment.Top) + fadeOut(tween(duration)),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 3.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(15.dp)) {
                    section.entries.forEach { entry ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                            Text(entry.description, fontSize = 15.sp, lineHeight = 23.sp, color = colors.onSurfaceVariant)
                        }
                    }
                }
                if (target != null) {
                    MeloXIosListRow(
                        title = stringResource(R.string.lunora_guide_open, target.title),
                        modifier = Modifier.meloXMorphOrigin(guideOrigin(target), sourceCornerRadius = 14.dp, pressScale = .985f),
                        chevronTint = accent,
                        subtitleMaxLines = 3,
                        onClick = { onOpenSettings(target) },
                    )
                }
            }
        }
    }
}
