package com.lladlam.melox.ui.discovery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lladlam.melox.R
import com.lladlam.melox.core.library.NeteasePlaylistSummary
import com.lladlam.melox.ui.MeloXBottomContentClearance
import com.lladlam.melox.ui.MeloXInterruptiblePage
import com.lladlam.melox.ui.glass.MeloXSymbol
import com.lladlam.melox.ui.glass.MeloXSymbolIcon
import com.lladlam.melox.ui.meloXCardPressScale
import com.lladlam.melox.ui.meloXMorphOrigin
import com.lladlam.melox.ui.meloXSharedArtworkRequest
import androidx.compose.ui.zIndex

/**
 * Apple Music "New" feed: every discovery category is a section with a
 * horizontal rail of large editorial cards and a chevron that opens the full
 * category grid.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SonifyExploreFeed(
    categories: List<String>,
    load: suspend (String) -> List<NeteasePlaylistSummary>,
    onCollection: (DiscoveryCollection) -> Unit,
    selectedCollectionKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
) {
    val data = remember { mutableStateMapOf<String, List<NeteasePlaylistSummary>>() }
    val loading = remember { mutableStateMapOf<String, Boolean>() }
    val errors = remember { mutableStateMapOf<String, String?>() }
    var moreCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var retainedCategory by remember { mutableStateOf<String?>(moreCategory) }
    LaunchedEffect(moreCategory) {
        if (moreCategory != null) retainedCategory = moreCategory
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding(),
            contentPadding = PaddingValues(bottom = MeloXBottomContentClearance + 90.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            item("ExploreTitle") {
                Text(
                    "新发现",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    fontSize = 40.sp,
                    lineHeight = 44.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1.2).sp,
                )
            }
            categories.forEach { category ->
                item("section-$category") {
                    ExploreCategorySection(
                        category = category,
                        items = data[category],
                        loading = loading[category] == true,
                        error = errors[category],
                        onCollection = onCollection,
                        onMore = {
                            retainedCategory = category
                            moreCategory = category
                        },
                        onLoad = {
                            if (data.containsKey(category) || loading[category] == true) return@ExploreCategorySection
                            loading[category] = true
                            errors.remove(category)
                            runCatching { load(category) }
                                .onSuccess { data[category] = it }
                                .onFailure { errors[category] = it.message ?: "加载失败" }
                            loading[category] = false
                        },
                        selectedCollectionKey = selectedCollectionKey,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = null,
                    )
                }
            }
        }

        val activeCategory = moreCategory ?: retainedCategory
        MeloXInterruptiblePage(
            visible = moreCategory != null,
            onBack = { moreCategory = null },
            onExitFinished = { if (moreCategory == null) retainedCategory = null },
            modifier = Modifier.fillMaxSize().zIndex(5f),
            originKey = activeCategory?.let { "sonify_explore_cat_$it" },
            originCornerRadius = 14.dp,
        ) {
            if (activeCategory != null) {
                SonifyExploreCategoryPage(
                    category = activeCategory,
                    items = data[activeCategory].orEmpty(),
                    loading = loading[activeCategory] == true,
                    error = errors[activeCategory],
                    onBack = { moreCategory = null },
                    onCollection = onCollection,
                    load = load,
                    onLoaded = { data[activeCategory] = it },
                    selectedCollectionKey = selectedCollectionKey,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = this,
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ExploreCategorySection(
    category: String,
    items: List<NeteasePlaylistSummary>?,
    loading: Boolean,
    error: String?,
    onCollection: (DiscoveryCollection) -> Unit,
    onMore: () -> Unit,
    onLoad: suspend () -> Unit,
    selectedCollectionKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    LaunchedEffect(category) { onLoad() }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .meloXMorphOrigin(
                key = "sonify_explore_cat_$category",
                sourceCornerRadius = 14.dp,
                pressScale = 0.98f,
            )
            .clickable(onClick = onMore),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            category.removeSuffix("歌单"),
            fontSize = 23.sp,
            lineHeight = 27.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        MeloXSymbolIcon(
            symbol = MeloXSymbol.ChevronRight,
            modifier = Modifier.height(20.dp).width(20.dp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .35f),
        )
    }
    Spacer(Modifier.height(10.dp))
    when {
        !items.isNullOrEmpty() -> {
            val pager = rememberPagerState(pageCount = { items.size })
            val available = com.lladlam.melox.ui.layout.LocalMeloXPaneSize.current
                ?: com.lladlam.melox.ui.layout.currentViewportPixels()
            val screenWidth = with(androidx.compose.ui.platform.LocalDensity.current) { available.width.toDp() }
            val factor = if (category == "推荐歌单") .90f else (1f / 3f)
            val cardWidth = ((screenWidth - 40.dp) * factor).coerceAtLeast(60.dp)
            val compact = factor < .5f
            HorizontalPager(
                state = pager,
                pageSize = PageSize.Fixed(cardWidth),
                contentPadding = PaddingValues(horizontal = 20.dp),
                pageSpacing = 12.dp,
                key = { items[it].id },
            ) { page ->
                ExploreHeroCard(
                    playlist = items[page],
                    category = category,
                    cardWidth = cardWidth,
                    compact = compact,
                    onCollection = onCollection,
                    selectedCollectionKey = selectedCollectionKey,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
        }
        loading -> Box(
            Modifier.fillMaxWidth().height(180.dp),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f)) }
        error != null -> Text(error, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ExploreHeroCard(
    playlist: NeteasePlaylistSummary,
    category: String,
    cardWidth: androidx.compose.ui.unit.Dp,
    compact: Boolean,
    onCollection: (DiscoveryCollection) -> Unit,
    selectedCollectionKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val collection = remember(playlist) { DiscoveryCollection.Netease(playlist) }
    val artworkKey = remember(collection) { discoveryCollectionArtworkSharedKey(collection) }
    val containerKey = remember(collection) { discoveryCollectionContainerSharedKey(collection) }
    Box(
        Modifier
            .width(cardWidth)
            .aspectRatio(300f / 356f)
            .meloXMorphOrigin(
                key = containerKey,
                sourceCornerRadius = 16.dp,
                pressScale = 0.965f,
            )
            .clip(RoundedCornerShape(16.dp))
            .clickable { onCollection(collection) },
    ) {
        AsyncImage(
            model = meloXSharedArtworkRequest(playlist.coverUrl, artworkKey),
            contentDescription = playlist.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp)),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.35f to Color.Transparent,
                    1f to Color.Black.copy(alpha = .92f),
                ),
            ),
        )
        Column(
            Modifier.align(Alignment.BottomStart).padding(if (compact) 8.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 4.dp),
        ) {
            Text(
                category.removeSuffix("歌单").uppercase(),
                color = Color.White.copy(alpha = .68f),
                fontSize = if (compact) 7.sp else 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = .6.sp,
            )
            Text(
                playlist.name,
                color = Color.White,
                fontSize = if (compact) 12.sp else 21.sp,
                lineHeight = if (compact) 14.sp else 25.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SonifyExploreCategoryPage(
    category: String,
    items: List<NeteasePlaylistSummary>,
    loading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onCollection: (DiscoveryCollection) -> Unit,
    load: suspend (String) -> List<NeteasePlaylistSummary>,
    onLoaded: (List<NeteasePlaylistSummary>) -> Unit,
    selectedCollectionKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    LaunchedEffect(category) {
        if (items.isEmpty()) {
            runCatching { load(category) }.onSuccess(onLoaded)
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(42.dp).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                MeloXSymbolIcon(
                    MeloXSymbol.ChevronLeft,
                    Modifier.size(22.dp),
                    MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(category.removeSuffix("歌单"), fontSize = 27.sp, fontWeight = FontWeight.Bold)
        }
        if (items.isEmpty() && loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (items.isEmpty()) {
            Text(error ?: "暂无内容", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, MeloXBottomContentClearance),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(items, key = { it.id }) { playlist ->
                    val collection = remember(playlist) { DiscoveryCollection.Netease(playlist) }
                    val artworkKey = remember(collection) { discoveryCollectionArtworkSharedKey(collection) }
                    val containerKey = remember(collection) { discoveryCollectionContainerSharedKey(collection) }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .height(232.dp)
                            .meloXMorphOrigin(
                                key = containerKey,
                                sourceCornerRadius = 10.dp,
                                pressScale = 0.965f,
                            )
                            .clickable { onCollection(collection) },
                    ) {
                        AsyncImage(
                            model = meloXSharedArtworkRequest(playlist.coverUrl, artworkKey),
                            contentDescription = playlist.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        Text(
                            playlist.name,
                            modifier = Modifier.padding(top = 6.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            playlist.creatorName,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .48f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}
