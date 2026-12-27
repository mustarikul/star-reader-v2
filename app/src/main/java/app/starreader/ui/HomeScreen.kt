@file:OptIn(ExperimentalMaterial3Api::class)

package app.starreader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.starreader.data.Article
import app.starreader.data.Section
import app.starreader.data.Sources
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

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

@OptIn(ExperimentalSharedTransitionApi::class)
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
    onScrollActive: (Boolean) -> Unit = {},
    sharedScope: SharedTransitionScope? = null,
    visibilityScope: AnimatedVisibilityScope? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    val view = LocalView.current
    val pullState = rememberPullToRefreshState()
    val refreshing by rememberUpdatedState(state.refreshing)
    val listState = rememberLazyListState()

    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 18 }
    }
    LaunchedEffect(listState.isScrollInProgress) {
        onScrollActive(listState.isScrollInProgress)
    }

    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    val showStale = state.updatedAt > 0L && !state.refreshing && !state.loading &&
        now - state.updatedAt > STALE_MS

    val refreshDone = remember { mutableStateOf(false) }
    val wasRefreshing = remember { mutableStateOf(state.refreshing) }

    LaunchedEffect(state.refreshing, state.error) {
        if (wasRefreshing.value && !state.refreshing && state.error == null) {
            ExpressiveHaptics.refreshDone(view)
            refreshDone.value = true
            delay(1600)
            refreshDone.value = false
        }
        wasRefreshing.value = state.refreshing
    }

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

    val headerBg by animateColorAsState(
        targetValue = if (scrolled) MaterialTheme.colorScheme.surfaceContainer
        else MaterialTheme.colorScheme.surface,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "homeHeaderBg",
    )
    val titleSize by animateDpAsState(
        targetValue = if (scrolled) 22.dp else 32.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "homeTitleSize",
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar, modifier = Modifier.padding(bottom = 86.dp)) },
    ) { padding ->
        Column(Modifier.padding(bottom = padding.calculateBottomPadding()).fillMaxSize()) {
            // Compact custom collapsing top header matching preview (Refresh + Moon/Sun + frosted divider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headerBg)
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Star Reader",
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = titleSize.value.sp,
                            lineHeight = (titleSize.value + 4f).sp,
                            fontWeight = if (scrolled) FontWeight.Bold else FontWeight.ExtraBold,
                            letterSpacing = if (scrolled) (-0.42).sp else (-0.90).sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        val spinAngle = if (state.refreshing) {
                            val spinInfinite = rememberInfiniteTransition(label = "refreshSpin")
                            val angle by spinInfinite.animateFloat(
                                initialValue = 0f,
                                targetValue = 360f,
                                animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing), RepeatMode.Restart),
                                label = "spinDeg",
                            )
                            angle
                        } else {
                            0f
                        }
                        val refreshShape = if (state.refreshing) RoundedCornerShape(16.dp) else CircleShape
                        IconButton(
                            onClick = {
                                ExpressiveHaptics.confirm(view)
                                refreshDone.value = false
                                onRefresh()
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(refreshShape)
                                .background(
                                    if (state.refreshing) MaterialTheme.colorScheme.primaryContainer
                                    else Color.Transparent,
                                ),
                        ) {
                            RefreshIcon(
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer { rotationZ = spinAngle },
                                tint = if (state.refreshing) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = {
                                ExpressiveHaptics.toggle(view, !isDark)
                                onToggleTheme()
                            },
                            modifier = Modifier.size(44.dp).clip(CircleShape),
                        ) {
                            ThemeToggleIcon(
                                isDark = isDark,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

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

                if (scrolled) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = {
                    ExpressiveHaptics.confirm(view)
                    onRefresh()
                },
                state = pullState,
                indicator = { PullIndicator(pullState, state.refreshing, refreshDone.value) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                when {
                    state.articles.isEmpty() && state.loading -> Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ContainedLoadingIndicator(modifier = Modifier.size(56.dp))
                            Text(
                                "Fetching live stories…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    state.articles.isEmpty() -> EmptyState(
                        message = state.error ?: "Nothing here yet.",
                        onRetry = onRefresh,
                    )

                    else -> key(state.section) {
                        StoryList(
                            state = state,
                            listState = listState,
                            savedUrls = savedUrls,
                            onOpen = {
                                ExpressiveHaptics.cardTap(view)
                                onOpen(it)
                            },
                            onToggleBookmark = {
                                if (it.url in savedUrls) ExpressiveHaptics.bookmarkRemove(view)
                                else ExpressiveHaptics.bookmarkAdd(view)
                                onToggleBookmark(it)
                            },
                            onLoadMore = onLoadMore,
                            sharedScope = sharedScope,
                            visibilityScope = visibilityScope,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.PullIndicator(pullState: PullToRefreshState, refreshing: Boolean, done: Boolean) {
    val threshold = PullToRefreshDefaults.PositionalThreshold
    val visible = refreshing || done || pullState.distanceFraction > 0.05f
    if (!visible) return
    val label = when {
        done -> "Fresh stories ready"
        refreshing -> "Updating feed…"
        pullState.distanceFraction >= 1f -> "Release to refresh"
        else -> "Pull to refresh"
    }
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .padding(top = 8.dp)
            .graphicsLayer {
                val f = if (refreshing || done) 1f else pullState.distanceFraction.coerceIn(0f, 1f)
                translationY = (f * threshold.toPx() * 0.55f) - (1f - f) * 28.dp.toPx()
                alpha = f
                val s = 0.78f + 0.22f * f
                scaleX = s
                scaleY = s
            },
    ) {
        ExpressiveRefreshPill(
            label = label,
            refreshing = refreshing,
            done = done,
            progress = { pullState.distanceFraction.coerceIn(0f, 1f) },
        )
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
    val isCustomDesk = source != null && state.section.path != source.home.path

    Column {
        // Connected Segmented Source Selector (All / Daily Star / TBS / New Age)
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
                val corner by animateDpAsState(
                    targetValue = if (selected) 24.dp else 14.dp,
                    animationSpec = ExpressiveMotion.dpSpatialFast,
                    label = "srcCorner",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
                        .background(bg)
                        .clickable { onSelectSource(id) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = fg,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Quiet desk indicator only when viewing a sub-desk navigated from Discover
        if (isCustomDesk && source != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "${source.shortName} · ${state.section.label}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onSelect(source.home) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text("Clear", style = MaterialTheme.typography.labelMedium)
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
                        Text("View", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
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
private fun StaleBanner(updatedAgo: String, onReload: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Updated $updatedAgo", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Button(
                onClick = onReload,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
                modifier = Modifier.height(30.dp),
            ) { Text("Reload", style = MaterialTheme.typography.labelMedium) }
        }
    }
}

// popInOnce shared helper lives in Components.kt

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun StoryList(
    state: HomeUiState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    savedUrls: Set<String>,
    onOpen: (Article) -> Unit,
    onToggleBookmark: (Article) -> Unit,
    onLoadMore: () -> Unit,
    sharedScope: SharedTransitionScope? = null,
    visibilityScope: AnimatedVisibilityScope? = null,
) {
    val articles = state.articles
    val showSource = state.section.source == Sources.ALL.source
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

    val lead = articles.firstOrNull()
    val rest = if (articles.size > 1) articles.drop(1) else emptyList()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (lead != null) {
                item(key = lead.url, contentType = "spotlight") {
                    FeatureSpotlightCard(
                        article = lead,
                        showSource = showSource,
                        saved = lead.url in savedUrls,
                        onClick = { onOpen(lead) },
                        onToggleBookmark = { onToggleBookmark(lead) },
                        sharedScope = sharedScope,
                        visibilityScope = visibilityScope,
                        modifier = Modifier.padding(bottom = 12.dp).animateItem().popInOnce(lead.url, 0, seen),
                    )
                }
            }

            itemsIndexed(
                rest,
                key = { _, a -> a.url },
                contentType = { i, a -> if (a.imageUrl != null && (i + 1) % 6 == 0) "spotlight" else "row" },
            ) { i, a ->
                val isFeatureBreak = a.imageUrl != null && (i + 1) % 6 == 0
                val groupSize = rest.size
                val mod = Modifier.animateItem().popInOnce(a.url, i + 1, seen)
                if (isFeatureBreak) {
                    FeatureSpotlightCard(
                        article = a,
                        showSource = showSource,
                        saved = a.url in savedUrls,
                        lead = false,
                        onClick = { onOpen(a) },
                        onToggleBookmark = { onToggleBookmark(a) },
                        sharedScope = sharedScope,
                        visibilityScope = visibilityScope,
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
                        sharedScope = sharedScope,
                        visibilityScope = visibilityScope,
                        modifier = mod,
                    )
                }
            }

            item(key = "footer", contentType = "footer") {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        state.loadingMore -> ContainedLoadingIndicator(Modifier.size(44.dp))
                        state.endReached -> Text(
                            "You\u2019re all caught up",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .clickable(onClick = onLoadMore)
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text(
                                "Show more stories",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
        }

        val fabInteraction = remember { MutableInteractionSource() }
        val fabPressed by fabInteraction.collectIsPressedAsState()
        val fabCorner by animateDpAsState(
            targetValue = if (fabPressed) 30.dp else 20.dp,
            animationSpec = ExpressiveMotion.dpSpatialFast,
            label = "fabCorner",
        )
        AnimatedVisibility(
            visible = showToTop,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 82.dp),
            enter = scaleIn(ExpressiveMotion.bouncy()) +
                slideInVertically(ExpressiveMotion.spatialDefault()) { it / 2 } + fadeIn(),
            exit = scaleOut() + fadeOut(),
        ) {
            FloatingActionButton(
                onClick = { scope.launch { listState.animateScrollToItem(0) } },
                modifier = Modifier.size(56.dp),
                shape = RoundedCornerShape(fabCorner.coerceAtLeast(0.dp)),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                interactionSource = fabInteraction,
            ) {
                ArrowUpIcon(modifier = Modifier.size(22.dp))
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun FeatureSpotlightCard(
    article: Article,
    showSource: Boolean,
    saved: Boolean,
    lead: Boolean = true,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    sharedScope: SharedTransitionScope? = null,
    visibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, ExpressiveMotion.floatSpatial, label = "fScale")
    val corner by animateDpAsState(
        targetValue = if (pressed) (if (lead) 44.dp else 38.dp) else (if (lead) 34.dp else 30.dp),
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "fCorner",
    )
    val bmMorph by animateFloatAsState(
        targetValue = if (saved) 1f else 0f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "fBmMorph",
    )
    val bmShape = remember(bmMorph) { MorphPolygonShape(ExpressiveShapes.badgeMorph, bmMorph) }

    val heroMod = if (sharedScope != null && visibilityScope != null) {
        with(sharedScope) {
            Modifier.sharedElement(
                sharedContentState = rememberSharedContentState(key = "hero_${article.url}"),
                animatedVisibilityScope = visibilityScope,
                boundsTransform = { _, _ -> ExpressiveMotion.spatialDefault() },
            )
        }
    } else {
        Modifier
    }
    val titleMod = if (sharedScope != null && visibilityScope != null) {
        with(sharedScope) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "title_${article.url}"),
                animatedVisibilityScope = visibilityScope,
                boundsTransform = { _, _ -> ExpressiveMotion.spatialDefault() },
            )
        }
    } else {
        Modifier
    }

    Card(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        if (article.imageUrl != null) {
            Box {
                NewsImage(
                    url = article.imageUrl,
                    source = article.source,
                    hq = true,
                    modifier = Modifier.fillMaxWidth().aspectRatio(if (lead) 4f / 4.05f else 16f / 10f).then(heroMod),
                )
                Box(
                    Modifier.matchParentSize().background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.50f to Color.Black.copy(alpha = 0.28f),
                            1f to Color.Black.copy(alpha = 0.88f),
                        ),
                    ),
                )
                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(if (lead) 14.dp else 12.dp)
                        .size(44.dp)
                        .clip(bmShape)
                        .background(if (saved) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.56f))
                        .border(
                            BorderStroke(
                                if (saved) 1.5.dp else 1.dp,
                                Color.White.copy(alpha = if (saved) 0.65f else 0.26f),
                            ),
                            bmShape,
                        ),
                ) {
                    AnimatedBookmarkIcon(filled = saved, tint = Color.White, modifier = Modifier.size(19.dp))
                }
                Column(
                    Modifier.align(Alignment.BottomStart).padding(if (lead) 20.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (lead) 6.dp else 4.dp),
                ) {
                    Text(
                        article.tag(showSource),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White.copy(alpha = 0.88f),
                    )
                    Text(
                        article.title,
                        style = if (lead) MaterialTheme.typography.headlineMedium
                        else MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 24.sp),
                        color = Color.White,
                        maxLines = if (lead) 4 else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleMod,
                    )
                }
            }
        } else {
            Column(
                Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        article.tag(showSource),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    )
                    IconButton(onClick = onToggleBookmark, modifier = Modifier.size(44.dp)) {
                        AnimatedBookmarkIcon(filled = saved, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Text(
                    article.title,
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 23.sp, lineHeight = 27.sp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun GroupedStoryRow(
    article: Article,
    showSource: Boolean,
    saved: Boolean,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    sharedScope: SharedTransitionScope? = null,
    visibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, ExpressiveMotion.floatSpatial, label = "rScale")
    val bmMorph by animateFloatAsState(
        targetValue = if (saved) 1f else 0f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "rBmMorph",
    )
    val bmShape = remember(bmMorph) { MorphPolygonShape(ExpressiveShapes.badgeMorph, bmMorph) }

    val heroMod = if (sharedScope != null && visibilityScope != null) {
        with(sharedScope) {
            Modifier.sharedElement(
                sharedContentState = rememberSharedContentState(key = "hero_${article.url}"),
                animatedVisibilityScope = visibilityScope,
                boundsTransform = { _, _ -> ExpressiveMotion.spatialDefault() },
            )
        }
    } else {
        Modifier
    }
    val titleMod = if (sharedScope != null && visibilityScope != null) {
        with(sharedScope) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "title_${article.url}"),
                animatedVisibilityScope = visibilityScope,
                boundsTransform = { _, _ -> ExpressiveMotion.spatialDefault() },
            )
        }
    } else {
        Modifier
    }

    Card(
        onClick = onClick,
        interactionSource = interaction,
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                Modifier.weight(1f).fillMaxHeight().padding(vertical = 2.dp),
                verticalArrangement = Arrangement.Top,
            ) {
                Text(
                    article.tag(showSource),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    article.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).then(titleMod),
                )
            }
            Column(
                modifier = Modifier.fillMaxHeight(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                if (article.imageUrl != null) {
                    NewsImage(
                        url = article.imageUrl,
                        source = article.source,
                        hq = false,
                        modifier = Modifier.size(82.dp).clip(RoundedCornerShape(20.dp)).then(heroMod),
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(40.dp)
                        .clip(bmShape)
                        .background(
                            if (saved) MaterialTheme.colorScheme.primaryContainer
                            else Color.Transparent,
                        )
                        .clickable(onClick = onToggleBookmark),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedBookmarkIcon(
                        filled = saved,
                        modifier = Modifier.size(19.dp),
                        tint = if (saved) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyState(message: String, onRetry: () -> Unit) {
    val cloverShape = remember { PolygonContainerShape(ExpressiveShapes.clover) }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(96.dp).clip(cloverShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            RefreshIcon(
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(34.dp),
            )
        }
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 20.dp, bottom = 16.dp),
        )
        Button(onClick = onRetry, shape = CircleShape) { Text("Try again") }
    }
}
