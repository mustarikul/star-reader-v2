@file:OptIn(ExperimentalMaterial3Api::class)

package app.starreader.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.starreader.data.Article
import app.starreader.data.Category
import app.starreader.data.Section
import app.starreader.data.Sources
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val STALE_MS = 15 * 60_000L

private fun Article.tag(showSource: Boolean): String {
    val short = Sources.byId(source)?.shortName
    return if (showSource && short != null && category.isNotBlank()) "$short · $category"
    else category.ifBlank { short.orEmpty() }
}

private fun ago(ms: Long): String {
    val m = (ms / 60_000L).coerceAtLeast(1L)
    return when {
        m < 60 -> "$m min ago"
        m < 1_440 -> "${m / 60} h ago"
        else -> "${m / 1_440} d ago"
    }
}

@Composable
fun HomeScreen(
    state: HomeUiState,
    savedUrls: Set<String>,
    isDark: Boolean,
    updateBannerTag: String?,
    onOpenUpdates: () -> Unit,
    onToggleTheme: () -> Unit,
    onSelectSource: (String) -> Unit,
    onSelect: (Section) -> Unit,
    onToggleBookmark: (Article) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (Article) -> Unit,
    onLoadMore: () -> Unit,
    onErrorShown: () -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }
    val filterBar = remember { HideOnScrollState() }
    val view = LocalView.current
    val pullState = rememberPullToRefreshState()
    val refreshing by rememberUpdatedState(state.refreshing)

    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    val showStale = state.updatedAt > 0L && !state.refreshing && !state.loading &&
        now - state.updatedAt > STALE_MS

    LaunchedEffect(state.section) { filterBar.reset() }

    LaunchedEffect(pullState) {
        snapshotFlow { pullState.distanceFraction >= 1f }.distinctUntilChanged().collect { reached ->
            if (reached && !refreshing) ExpressiveHaptics.threshold(view)
        }
    }

    LaunchedEffect(state.error, state.articles.isNotEmpty()) {
        val msg = state.error
        if (msg != null && state.articles.isNotEmpty()) {
            snackbar.showSnackbar(msg)
            onErrorShown()
        }
    }

    val headerColor = lerp(
        MaterialTheme.colorScheme.surface,
        MaterialTheme.colorScheme.surfaceContainer,
        scroll.state.collapsedFraction.coerceIn(0f, 1f),
    )

    val restoreHeader: suspend () -> Unit = {
        coroutineScope {
            val spec = ExpressiveMotion.floatSpatial
            launch { androidx.compose.animation.core.animate(filterBar.hiddenPx, 0f, animationSpec = spec) { v, _ -> filterBar.hiddenPx = v } }
            launch { androidx.compose.animation.core.animate(scroll.state.heightOffset, 0f, animationSpec = spec) { v, _ -> scroll.state.heightOffset = v } }
            launch { androidx.compose.animation.core.animate(scroll.state.contentOffset, 0f, animationSpec = spec) { v, _ -> scroll.state.contentOffset = v } }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(
                        "Star Reader",
                        style = MaterialTheme.typography.displaySmall,
                    )
                },
                actions = {
                    IconButton(
                        onClick = {
                            ExpressiveHaptics.toggle(view, !isDark)
                            onToggleTheme()
                        },
                    ) {
                        ThemeToggleIcon(isDark)
                    }
                },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar, modifier = Modifier.padding(bottom = 86.dp)) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().nestedScroll(filterBar.connection)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(headerColor)
                    .clipToBounds()
                    .layout { measurable, constraints ->
                        val p = measurable.measure(constraints)
                        filterBar.heightPx = p.height.toFloat()
                        val hidden = filterBar.hiddenPx.roundToInt().coerceIn(0, p.height)
                        layout(p.width, p.height - hidden) { p.placeRelative(0, -hidden) }
                    },
            ) {
                Filters(
                    state = state,
                    showStale = showStale,
                    updatedAgo = if (state.updatedAt > 0L) ago(now - state.updatedAt) else "",
                    updateBannerTag = updateBannerTag,
                    onOpenUpdates = onOpenUpdates,
                    onSelectSource = {
                        ExpressiveHaptics.segmentTick(view)
                        onSelectSource(it)
                    },
                    onSelect = {
                        ExpressiveHaptics.segmentTick(view)
                        onSelect(it)
                    },
                    onReload = {
                        ExpressiveHaptics.confirm(view)
                        onRefresh()
                    },
                )
            }

            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = {
                    ExpressiveHaptics.confirm(view)
                    onRefresh()
                },
                state = pullState,
                indicator = { PullIndicator(pullState, state.refreshing) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                when {
                    state.articles.isEmpty() && state.loading -> Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) { ContainedLoadingIndicator() }

                    state.articles.isEmpty() -> EmptyState(
                        message = state.error ?: "Nothing here yet.",
                        onRetry = onRefresh,
                    )

                    else -> key(state.section) {
                        StoryList(
                            state = state,
                            savedUrls = savedUrls,
                            onOpen = {
                                ExpressiveHaptics.cardTap(view)
                                onOpen(it)
                            },
                            onToggleBookmark = {
                                ExpressiveHaptics.toggle(view, it.url !in savedUrls)
                                onToggleBookmark(it)
                            },
                            onLoadMore = onLoadMore,
                            restoreHeader = restoreHeader,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.PullIndicator(pullState: PullToRefreshState, refreshing: Boolean) {
    val threshold = PullToRefreshDefaults.PositionalThreshold
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .graphicsLayer {
                val f = if (refreshing) 1f else pullState.distanceFraction.coerceIn(0f, 1f)
                translationY = f * threshold.toPx() - size.height
                alpha = f
                val s = 0.6f + 0.4f * f
                scaleX = s
                scaleY = s
            },
    ) {
        if (refreshing) ContainedLoadingIndicator()
        else ContainedLoadingIndicator(progress = { pullState.distanceFraction })
    }
}

@Composable
private fun Filters(
    state: HomeUiState,
    showStale: Boolean,
    updatedAgo: String,
    updateBannerTag: String?,
    onOpenUpdates: () -> Unit,
    onSelectSource: (String) -> Unit,
    onSelect: (Section) -> Unit,
    onReload: () -> Unit,
) {
    val sourceId = state.section.source
    val source = Sources.byId(sourceId)
    val category = state.category

    Column {
        // Connected M3 Expressive Segmented Source Selector: All / Daily Star / TBS
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val items = listOf(Sources.ALL.source to "All") + Sources.all.map { it.id to it.shortName }
            items.forEach { (id, label) ->
                val selected = sourceId == id
                val bg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    animationSpec = ExpressiveMotion.effectsDefault(),
                    label = "srcBg",
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = ExpressiveMotion.effectsDefault(),
                    label = "srcFg",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(bg)
                        .clickable { onSelectSource(id) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
                }
            }
        }

        if (source != null) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(source.categories, key = { it.label }) { c ->
                    val selected = c.label == category?.label
                    FilterChip(
                        selected = selected,
                        onClick = { onSelect(c.root) },
                        label = { Text(c.label) },
                        shape = CircleShape,
                        modifier = Modifier.bounceOnSelect(selected),
                    )
                }
            }

            AnimatedContent(
                targetState = category,
                transitionSpec = {
                    (fadeIn(ExpressiveMotion.effectsFast()) + scaleIn(initialScale = 0.92f, animationSpec = ExpressiveMotion.spatialFast())) togetherWith
                        fadeOut(ExpressiveMotion.effectsFast())
                },
                label = "subTopics",
            ) { cat ->
                if (cat != null && cat.children.isNotEmpty()) {
                    SubTopicRow(cat, state.section, onSelect)
                }
            }
        }

        AnimatedVisibility(
            visible = updateBannerTag != null,
            enter = expandVertically(ExpressiveMotion.spatialDefault()) + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            if (updateBannerTag != null) {
                Surface(
                    onClick = onOpenUpdates,
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Update $updateBannerTag available", style = MaterialTheme.typography.labelLarge)
                        Text("Install", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showStale,
            enter = expandVertically(ExpressiveMotion.spatialDefault()) + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            StaleBanner(updatedAgo, onReload)
        }
    }
}

@Composable
private fun SubTopicRow(category: Category, current: Section, onSelect: (Section) -> Unit) {
    val subColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
    )
    LazyRow(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "root") {
            val selected = current == category.root
            FilterChip(
                selected = selected,
                onClick = { onSelect(category.root) },
                label = { Text(category.rootLabel) },
                shape = RoundedCornerShape(12.dp),
                colors = subColors,
                modifier = Modifier.bounceOnSelect(selected),
            )
        }
        items(category.children, key = { it.path }) { s ->
            val selected = current == s
            FilterChip(
                selected = selected,
                onClick = { onSelect(s) },
                label = { Text(s.label) },
                shape = RoundedCornerShape(12.dp),
                colors = subColors,
                modifier = Modifier.bounceOnSelect(selected),
            )
        }
    }
}

@Composable
private fun StaleBanner(updatedAgo: String, onReload: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Updated $updatedAgo", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Button(
                onClick = onReload,
                contentPadding = PaddingValues(horizontal = 18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
                modifier = Modifier.height(34.dp),
            ) { Text("Reload") }
        }
    }
}

@Composable
private fun Modifier.popIn(key: String, index: Int, seen: MutableSet<String>): Modifier {
    val first = remember(key) { seen.add(key) }
    val progress = remember(key) { Animatable(if (first) 0f else 1f) }
    LaunchedEffect(key) {
        if (first) {
            delay((index % 7) * 40L)
            progress.animateTo(1f, ExpressiveMotion.spatialDefault())
        }
    }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        val s = 0.90f + 0.10f * p
        scaleX = s
        scaleY = s
        translationY = (1f - p) * 42.dp.toPx()
    }
}

@Composable
private fun StoryList(
    state: HomeUiState,
    savedUrls: Set<String>,
    onOpen: (Article) -> Unit,
    onToggleBookmark: (Article) -> Unit,
    onLoadMore: () -> Unit,
    restoreHeader: suspend () -> Unit,
) {
    val articles = state.articles
    val showSource = state.section.source == Sources.ALL.source
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val seen = remember { HashSet<String>() }

    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd, articles.size) { if (nearEnd) onLoadMore() }

    val showToTop by remember { derivedStateOf { listState.firstVisibleItemIndex >= 5 } }

    // Group non-feature stories into connected expressive clusters
    val lead = articles.firstOrNull()
    val rest = if (articles.size > 1) articles.drop(1) else emptyList()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (lead != null) {
                item(key = lead.url) {
                    FeatureSpotlightCard(
                        article = lead,
                        showSource = showSource,
                        saved = lead.url in savedUrls,
                        onClick = { onOpen(lead) },
                        onToggleBookmark = { onToggleBookmark(lead) },
                        modifier = Modifier.padding(bottom = 12.dp).animateItem().popIn(lead.url, 0, seen),
                    )
                }
            }

            itemsIndexed(rest, key = { _, a -> a.url }) { i, a ->
                val isFeatureBreak = a.imageUrl != null && (i + 1) % 6 == 0
                val groupSize = rest.size
                val mod = Modifier.animateItem().popIn(a.url, i + 1, seen)
                if (isFeatureBreak) {
                    FeatureSpotlightCard(
                        article = a,
                        showSource = showSource,
                        saved = a.url in savedUrls,
                        lead = false,
                        onClick = { onOpen(a) },
                        onToggleBookmark = { onToggleBookmark(a) },
                        modifier = mod.padding(vertical = 10.dp),
                    )
                } else {
                    GroupedStoryRow(
                        article = a,
                        showSource = showSource,
                        saved = a.url in savedUrls,
                        shape = groupedCardShape(i % 5, minOf(5, groupSize - (i / 5) * 5)),
                        onClick = { onOpen(a) },
                        onToggleBookmark = { onToggleBookmark(a) },
                        modifier = mod,
                    )
                }
            }

            item(key = "footer") {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        state.loadingMore -> ContainedLoadingIndicator()
                        state.endReached -> Text(
                            "You\u2019re all caught up",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> TextButton(onClick = onLoadMore) { Text("Show more stories") }
                    }
                }
            }
        }

        val fabInteraction = remember { MutableInteractionSource() }
        val fabPressed by fabInteraction.collectIsPressedAsState()
        val fabCorner by animateDpAsState(
            targetValue = if (fabPressed) 28.dp else 18.dp,
            animationSpec = ExpressiveMotion.dpSpatialFast,
            label = "fabCorner",
        )
        AnimatedVisibility(
            visible = showToTop,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 96.dp),
            enter = scaleIn(ExpressiveMotion.bouncy()) +
                slideInVertically(ExpressiveMotion.spatialDefault()) { it / 2 } + fadeIn(),
            exit = scaleOut() + fadeOut(),
        ) {
            FloatingActionButton(
                onClick = {
                    scope.launch {
                        launch { restoreHeader() }
                        listState.animateScrollToItem(0)
                    }
                },
                modifier = Modifier.size(58.dp),
                shape = RoundedCornerShape(fabCorner),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                interactionSource = fabInteraction,
            ) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Back to top", modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun FeatureSpotlightCard(
    article: Article,
    showSource: Boolean,
    saved: Boolean,
    lead: Boolean = true,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, ExpressiveMotion.floatSpatial, label = "fScale")
    val corner by animateDpAsState(
        targetValue = if (pressed) 42.dp else (if (lead) 34.dp else 28.dp),
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "fCorner",
    )

    Card(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(corner),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        if (article.imageUrl != null) {
            Box {
                NewsImage(
                    url = article.imageUrl,
                    source = article.source,
                    hq = true,
                    modifier = Modifier.fillMaxWidth().aspectRatio(if (lead) 4f / 4.1f else 16f / 10f),
                )
                Box(
                    Modifier.matchParentSize().background(
                        Brush.verticalGradient(0.32f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.86f)),
                    ),
                )
                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f)),
                ) {
                    BookmarkIcon(filled = saved, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Column(
                    Modifier.align(Alignment.BottomStart).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        article.tag(showSource),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.88f),
                    )
                    Text(
                        article.title,
                        style = if (lead) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Row(
                Modifier.padding(22.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        article.tag(showSource),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        article.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                IconButton(onClick = onToggleBookmark) {
                    BookmarkIcon(filled = saved, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
}

@Composable
private fun GroupedStoryRow(
    article: Article,
    showSource: Boolean,
    saved: Boolean,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.985f else 1f, ExpressiveMotion.floatSpatial, label = "rScale")

    Card(
        onClick = onClick,
        interactionSource = interaction,
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        article.tag(showSource),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onToggleBookmark),
                        contentAlignment = Alignment.Center,
                    ) {
                        BookmarkIcon(
                            filled = saved,
                            modifier = Modifier.size(15.dp),
                            tint = if (saved) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                }
                Text(
                    article.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (article.imageUrl != null) {
                NewsImage(
                    url = article.imageUrl,
                    source = article.source,
                    hq = false,
                    modifier = Modifier.size(86.dp).clip(RoundedCornerShape(18.dp)),
                )
            }
        }
    }
}

@Composable
private fun EmptyState(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(104.dp).clip(RoundedCornerShape(36.dp)).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(40.dp),
            )
        }
        Text(
            message,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 24.dp, bottom = 16.dp),
        )
        Button(onClick = onRetry, shape = CircleShape) { Text("Try again") }
    }
}
