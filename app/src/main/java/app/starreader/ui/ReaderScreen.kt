package app.starreader.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.starreader.data.Article
import app.starreader.data.ArticleDetail
import app.starreader.data.Sources
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

data class NarrationControls(
    val state: NarrationState,
    val onListen: () -> Unit,
    val onToggle: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onStop: () -> Unit,
    val onCycleRate: () -> Unit,
    val onCycleVoice: () -> Unit,
    val onRefreshMedia: () -> Unit = {},
    val onDismissNotice: () -> Unit = {},
    val onSwitchToLocal: () -> Unit = {},
)

data class SummaryControls(
    val state: SummaryState,
    val sheetOpen: Boolean,
    val hasGeminiKey: Boolean,
    val onOpen: (ArticleDetail) -> Unit,
    val onOpenSheet: () -> Unit,
    val onDismiss: () -> Unit,
    val onRetry: (ArticleDetail) -> Unit,
    val onChangeKey: () -> Unit,
    val onSaveKey: (key: String) -> Unit,
)

private val ReaderPlatformStyle = PlatformTextStyle(includeFontPadding = false)
private val ReaderLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

@Composable
fun ReaderScreen(
    state: ReaderState,
    fontScale: Float,
    isBookmarked: Boolean,
    isDark: Boolean,
    amoled: Boolean,
    narration: NarrationControls,
    summary: SummaryControls,
    onBack: () -> Unit,
    onToggleBookmark: (Article) -> Unit,
    onFontScale: (Float) -> Unit,
    onRetry: () -> Unit,
    interactive: Boolean = true,
) {
    val context = LocalContext.current
    val view = LocalView.current

    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val url = state.url ?: return
    val sourceMeta = remember(url) { Sources.sourceOfUrl(url) }
    val siteName = sourceMeta?.name ?: "Star Reader"
    val siteShortName = sourceMeta?.shortName ?: siteName
    val ready = state as? ReaderState.Ready
    val bookmarkArticle: Article? = when (state) {
        is ReaderState.Ready -> Article(
            url = state.detail.url,
            title = state.detail.title,
            imageUrl = state.detail.imageUrl,
            category = state.detail.category,
            source = state.detail.source,
        )
        is ReaderState.Loading -> state.article
        is ReaderState.Error -> state.article
        else -> null
    }
    val heroUrl = ready?.detail?.imageUrl ?: bookmarkArticle?.imageUrl
    val shareTitle = bookmarkArticle?.title.orEmpty()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val density = LocalDensity.current
    val collapseThresholdPx = remember(density) { with(density) { 160.dp.toPx() }.roundToInt() }
    val hideThresholdPx = remember(density) { with(density) { 110.dp.toPx() }.roundToInt() }
    val showThresholdPx = remember(density) { with(density) { 60.dp.toPx() }.roundToInt() }

    // Springy capsule hide/show + smooth overscroll bounce while reading
    var capsuleHidden by remember(url) { mutableStateOf(false) }
    val overscrollY = remember { Animatable(0f) }
    val maxBouncePx = with(density) { 54.dp.toPx() }
    val readConnection = remember(url, narration.state.status, hideThresholdPx, showThresholdPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (overscrollY.value != 0f && source == NestedScrollSource.UserInput) {
                    val consumes = (overscrollY.value > 0f && dy < 0f) || (overscrollY.value < 0f && dy > 0f)
                    if (consumes) {
                        val next = overscrollY.value + dy * 0.45f
                        scope.launch {
                            overscrollY.snapTo(
                                if ((overscrollY.value > 0f && next < 0f) || (overscrollY.value < 0f && next > 0f)) 0f
                                else next,
                            )
                        }
                        return available
                    }
                }
                if (narration.state.status == NarrationStatus.Idle) {
                    if (dy < -14f && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > hideThresholdPx)) {
                        capsuleHidden = true
                    } else if (dy > 6f || (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < showThresholdPx)) {
                        capsuleHidden = false
                    }
                } else {
                    capsuleHidden = false
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    val damped = available.y * 0.30f
                    val next = (overscrollY.value + damped).coerceIn(-maxBouncePx, maxBouncePx)
                    scope.launch { overscrollY.snapTo(next) }
                    return available
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (overscrollY.value != 0f) {
                    overscrollY.animateTo(0f, ExpressiveMotion.spatialDefault())
                }
                return Velocity.Zero
            }
        }
    }

    val hasHero = !heroUrl.isNullOrBlank() && state !is ReaderState.Error
    val collapsed by remember(hasHero, collapseThresholdPx) {
        derivedStateOf {
            if (!hasHero) true
            else listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > collapseThresholdPx
        }
    }
    // Precompute deterministic per-item height weights once so scrolling never jumps as items recycle.
    val detailForWeights = ready?.detail
    val progressTable = remember(detailForWeights, fontScale, hasHero, density) {
        val d = detailForWeights ?: return@remember null
        val n = d.blocks.size + 2 // heroAndHeader + blocks + endCard
        val weights = FloatArray(n)
        val cum = FloatArray(n + 1)
        val charsPerLine = (39f / fontScale).coerceAtLeast(18f)
        val standfirstLines = if (!d.standfirst.isNullOrBlank()) ceil(d.standfirst.length / 36f).coerceAtLeast(1f) else 0f
        val titleLines = ceil(d.title.length / 26f).coerceAtLeast(1f)
        val heroDp = (if (hasHero) 244f + 24f else 96f) + 12f + 120f + titleLines * 32f + standfirstLines * 27.4f
        weights[0] = with(density) { heroDp.dp.toPx() }
        d.blocks.forEachIndexed { idx, b ->
            val blockDp = when {
                b.heading -> 30f + ceil(b.text.length / 26f).coerceAtLeast(1f) * 28f
                else -> 18f + ceil(b.text.length / charsPerLine).coerceAtLeast(1f) * 29.6f * fontScale
            }
            weights[idx + 1] = with(density) { blockDp.dp.toPx() }
        }
        weights[n - 1] = with(density) { 184.dp.toPx() }
        for (i in 0 until n) cum[i + 1] = cum[i] + weights[i]
        weights to cum
    }
    val readProgress by remember(progressTable) {
        derivedStateOf {
            val table = progressTable ?: return@derivedStateOf 0f
            val (weights, cum) = table
            val firstIdx = listState.firstVisibleItemIndex.coerceIn(0, weights.lastIndex)
            val firstOffset = listState.firstVisibleItemScrollOffset
            if (firstIdx == 0 && firstOffset == 0) return@derivedStateOf 0f

            val info = listState.layoutInfo
            val total = weights.size
            val visible = info.visibleItemsInfo
            val firstSize = visible.firstOrNull { it.index == firstIdx }?.size?.toFloat() ?: weights[firstIdx]
            val fracInFirst = (firstOffset.toFloat() / firstSize.coerceAtLeast(1f)).coerceIn(0f, 1f)
            val scrolled = cum[firstIdx] + fracInFirst * weights[firstIdx]

            val lastVis = visible.lastOrNull()
            val remaining = if (lastVis == null) {
                (cum[total] - scrolled - info.viewportSize.height.toFloat()).coerceAtLeast(0f)
            } else if (lastVis.index >= total - 1) {
                (lastVis.offset + lastVis.size + info.afterContentPadding - info.viewportEndOffset).toFloat().coerceAtLeast(0f)
            } else {
                val tailAfterLast = (cum[total] - cum[(lastVis.index + 1).coerceAtMost(total)]).coerceAtLeast(0f)
                val lastHidden = (lastVis.offset + lastVis.size - info.viewportEndOffset).toFloat().coerceAtLeast(0f)
                tailAfterLast + lastHidden + info.afterContentPadding.toFloat()
            }
            val denom = (scrolled + remaining).coerceAtLeast(1f)
            (scrolled / denom).coerceIn(0f, 1f)
        }
    }
    val readMinutes = remember(ready?.detail) {
        val d = ready?.detail ?: return@remember 1
        val words = d.blocks.sumOf { countWords(it.text) }
        max(1, (words / 210f).roundToInt())
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) narration.onRefreshMedia()
    }

    val listen: () -> Unit = {
        val n = narration.state
        when {
            n.unavailable ->
                Toast.makeText(context, "Speech playback isn\u2019t available on this phone", Toast.LENGTH_SHORT).show()
            !n.ready ->
                Toast.makeText(context, "The voice is still warming up. Try again in a moment", Toast.LENGTH_SHORT).show()
            else -> {
                ExpressiveHaptics.confirm(view)
                capsuleHidden = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                narration.onListen()
            }
        }
    }

    val toggleBookmark: () -> Unit = {
        bookmarkArticle?.let { art ->
            if (isBookmarked) ExpressiveHaptics.bookmarkRemove(view)
            else ExpressiveHaptics.bookmarkAdd(view)
            onToggleBookmark(art)
        }
    }

    LaunchedEffect(narration.state.notice, narration.state.exhausted) {
        val msg = narration.state.notice ?: return@LaunchedEffect
        if (!narration.state.exhausted && !msg.contains("Add a Gemini API key", ignoreCase = true)) {
            delay(4200L)
            narration.onDismissNotice()
        }
    }

    val sState = summary.state
    val summarySheetOpen = summary.sheetOpen && (
        sState is SummaryState.Loading ||
            sState is SummaryState.Streaming ||
            sState is SummaryState.Ready ||
            sState is SummaryState.Error
        )
    val summaryBlur by animateDpAsState(
        targetValue = if (summarySheetOpen) 10.dp else 0.dp,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "summaryBlur",
    )
    var summarySeen by remember(url) { mutableStateOf(false) }
    LaunchedEffect(sState) {
        if (sState is SummaryState.Loading || sState is SummaryState.Streaming) summarySeen = false
        if (sState is SummaryState.Ready && summary.sheetOpen) summarySeen = true
    }
    var prevSummaryState by remember(url) { mutableStateOf<SummaryState>(SummaryState.Hidden) }
    LaunchedEffect(sState) {
        if ((prevSummaryState is SummaryState.Loading || prevSummaryState is SummaryState.Streaming) && sState is SummaryState.Ready) {
            ExpressiveHaptics.refreshDone(view)
        }
        prevSummaryState = sState
    }

    DynamicArticleTheme(imageUrl = heroUrl, darkTheme = isDark, amoled = amoled) { _, seedColor ->
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            // Content + chrome + floating capsule blur smoothly behind the AI Summary sheet
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (summaryBlur > 0.1.dp) Modifier.blur(summaryBlur) else Modifier)
                    .then(if (interactive) Modifier.nestedScroll(readConnection) else Modifier),
            ) {
                when (state) {
                    is ReaderState.Ready -> {
                        val listening = narration.state.status != NarrationStatus.Idle
                        val triggerSummary: () -> Unit = {
                            ExpressiveHaptics.confirm(view)
                            when (sState) {
                                SummaryState.Loading, is SummaryState.Streaming -> summary.onOpenSheet()
                                is SummaryState.Ready -> {
                                    summarySeen = true
                                    summary.onOpenSheet()
                                }
                                is SummaryState.Error -> summary.onOpenSheet()
                                else -> summary.onOpen(state.detail)
                            }
                        }
                        ExpressiveArticleBody(
                            detail = state.detail,
                            fontScale = fontScale,
                            siteName = siteName,
                            siteShortName = siteShortName,
                            readMinutes = readMinutes,
                            seedColor = seedColor,
                            isBookmarked = isBookmarked,
                            listState = listState,
                            narratedIndex = if (listening) narration.state.index else null,
                            overscrollOffsetY = overscrollY.value,
                            interactive = interactive,
                            onOpenSummary = triggerSummary,
                            onToggleBookmark = toggleBookmark,
                            onOpenSite = { openInBrowser(context, url) },
                        )
                        ReaderFloatingCapsule(
                            fontScale = fontScale,
                            onFontScale = {
                                ExpressiveHaptics.segmentTick(view)
                                onFontScale(it)
                            },
                            onOpenSummary = triggerSummary,
                            summaryState = sState,
                            summarySeen = summarySeen,
                            totalParagraphs = state.detail.blocks.size + 1,
                            narration = narration,
                            onListen = listen,
                            hidden = capsuleHidden && !listening,
                            scrollActive = listState.isScrollInProgress,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }

                    is ReaderState.Loading -> {
                        val loadingImg = state.article.imageUrl
                        val loadingHasHero = !loadingImg.isNullOrBlank()
                        val loadingTag = listOfNotNull(
                            siteName.takeIf { it.isNotBlank() },
                            state.article.category.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                            if (loadingHasHero) {
                                Box(Modifier.fillMaxWidth().height(272.dp)) {
                                    NewsImage(
                                        url = loadingImg!!,
                                        source = state.article.source,
                                        hq = false,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        Modifier.matchParentSize().background(
                                            Brush.verticalGradient(
                                                0f to Color.Black.copy(alpha = 0.45f),
                                                0.35f to Color.Transparent,
                                                1f to Color.Black.copy(alpha = 0.52f),
                                            ),
                                        ),
                                    )
                                }
                            }
                            Column(Modifier.fillMaxSize()) {
                                if (loadingHasHero) Spacer(Modifier.height(244.dp))
                                Surface(
                                    shape = if (loadingHasHero) RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp) else RoundedCornerShape(0.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    shadowElevation = if (loadingHasHero) 8.dp else 0.dp,
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = 20.dp,
                                                end = 20.dp,
                                                top = if (loadingHasHero) 24.dp else 96.dp,
                                                bottom = 32.dp,
                                            ),
                                        verticalArrangement = Arrangement.spacedBy(16.dp),
                                    ) {
                                        if (loadingTag.isNotBlank()) {
                                            Text(
                                                loadingTag,
                                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        if (state.article.title.isNotBlank()) {
                                            Text(
                                                state.article.title,
                                                style = MaterialTheme.typography.headlineLarge.copy(
                                                    fontFamily = FrauncesFamily,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 28.sp,
                                                    lineHeight = 31.4.sp,
                                                    letterSpacing = (-0.78).sp,
                                                    platformStyle = ReaderPlatformStyle,
                                                    lineHeightStyle = ReaderLineHeightStyle,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                        Row(
                                            Modifier.padding(top = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        ) {
                                            ContainedLoadingIndicator(modifier = Modifier.size(44.dp))
                                            Text(
                                                "Loading article\u2026",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is ReaderState.Error -> Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            state.message,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = onRetry,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                                modifier = Modifier.heightIn(min = 42.dp),
                            ) {
                                Text("Retry", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp), maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = { openInBrowser(context, url) },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                                modifier = Modifier.heightIn(min = 42.dp),
                            ) {
                                Text("Open in browser", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp), maxLines = 1, softWrap = false)
                                Spacer(Modifier.width(7.dp))
                                ExternalLinkIcon(Modifier.requiredSize(15.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }

                    else -> Unit
                }

                // Floating Adaptive Top Chrome bar matching preview
                val barBg by animateColorAsState(
                    targetValue = if (collapsed) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
                    animationSpec = ExpressiveMotion.effectsDefault(),
                    label = "readerBarBg",
                )
                val btnBg by animateColorAsState(
                    targetValue = if (collapsed) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Black.copy(alpha = 0.42f),
                    animationSpec = ExpressiveMotion.effectsDefault(),
                    label = "readerBtnBg",
                )
                val btnFg by animateColorAsState(
                    targetValue = if (collapsed) MaterialTheme.colorScheme.onSurface else Color.White,
                    animationSpec = ExpressiveMotion.effectsDefault(),
                    label = "readerBtnFg",
                )
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(barBg)
                        .statusBarsPadding(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = { ExpressiveHaptics.cardTap(view); onBack() },
                            modifier = Modifier.size(44.dp).clip(CircleShape).background(btnBg),
                        ) {
                            ArrowBackIcon(tint = btnFg, modifier = Modifier.size(20.dp))
                        }

                        Box(Modifier.weight(1f)) {
                            if (collapsed) {
                                Column {
                                    Text(
                                        ready?.detail?.title ?: siteName,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = FrauncesFamily,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = (-0.3).sp,
                                            fontSize = 13.5.sp,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        if (ready != null) "$siteName · $readMinutes min read" else siteName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        if (bookmarkArticle != null) {
                            val topBmMorph by animateFloatAsState(
                                targetValue = if (isBookmarked) 1f else 0f,
                                animationSpec = ExpressiveMotion.bouncy(),
                                label = "topBmMorph",
                            )
                            val bmShape = remember(topBmMorph) { MorphPolygonShape(ExpressiveShapes.badgeMorph, topBmMorph) }
                            val bmBg = if (isBookmarked) MaterialTheme.colorScheme.primary else btnBg
                            val bmFg = if (isBookmarked) MaterialTheme.colorScheme.onPrimary else btnFg
                            IconButton(
                                onClick = toggleBookmark,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(bmShape)
                                    .background(bmBg)
                                    .then(
                                        if (!collapsed && isBookmarked) Modifier.border(BorderStroke(1.5.dp, Color.White.copy(alpha = 0.6f)), bmShape)
                                        else Modifier,
                                    ),
                            ) {
                                AnimatedBookmarkIcon(filled = isBookmarked, tint = bmFg, modifier = Modifier.size(19.dp))
                            }
                        }

                        IconButton(
                            onClick = {
                                ExpressiveHaptics.cardTap(view)
                                shareLink(context, shareTitle, url)
                            },
                            modifier = Modifier.size(44.dp).clip(CircleShape).background(btnBg),
                        ) {
                            ShareIcon(tint = btnFg, modifier = Modifier.size(18.dp))
                        }
                    }
                    AnimatedVisibility(
                        visible = ready != null && collapsed,
                        enter = fadeIn(ExpressiveMotion.effectsDefault()),
                        exit = fadeOut(ExpressiveMotion.effectsDefault()),
                    ) {
                        Column {
                            WavyProgressBar(
                                progress = readProgress,
                                animateWave = readProgress > 0f && readProgress < 1f,
                                smooth = false,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                            )
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                            )
                        }
                    }
                }

                // Material 3 Expressive pill notification shown only when the summary is ready (or errored)
                if (ready != null) {
                    SummaryReadyPill(
                        state = sState,
                        seen = summarySeen,
                        onClick = {
                            when (sState) {
                                is SummaryState.Ready -> {
                                    ExpressiveHaptics.confirm(view)
                                    summarySeen = true
                                    summary.onOpenSheet()
                                }
                                is SummaryState.Error -> {
                                    ExpressiveHaptics.cardTap(view)
                                    summary.onOpenSheet()
                                }
                                else -> Unit
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 74.dp),
                    )
                }

                // M3 Expressive floating status pill for Flash -> Flash Lite switches & exhausted limits
                NarrationStatusPill(
                    notice = narration.state.notice,
                    exhausted = narration.state.exhausted,
                    onSwitchToLocal = {
                        ExpressiveHaptics.confirm(view)
                        narration.onSwitchToLocal()
                    },
                    onDismiss = {
                        ExpressiveHaptics.cardTap(view)
                        narration.onDismissNotice()
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 96.dp),
                )
            }

            if (sState is SummaryState.NeedKey) {
                GeminiKeyDialog(
                    hasExistingKey = summary.hasGeminiKey,
                    confirmLabel = "Save and summarise",
                    onSave = summary.onSaveKey,
                    onDismiss = summary.onDismiss,
                )
            }
            SummarySheet(
                state = sState,
                open = summarySheetOpen,
                onDismiss = summary.onDismiss,
                onRegenerate = { ready?.let { summary.onRetry(it.detail) } },
                onChangeKey = summary.onChangeKey,
            )
        }
    }
}

@Composable
private fun Modifier.readAlong(active: Boolean): Modifier {
    val color by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "readAlong",
    )
    return this.drawBehind {
        if (color.alpha > 0f) {
            drawRoundRect(
                color = color,
                topLeft = Offset(-12.dp.toPx(), -8.dp.toPx()),
                size = Size(size.width + 24.dp.toPx(), size.height + 16.dp.toPx()),
                cornerRadius = CornerRadius(18.dp.toPx()),
            )
        }
    }
}

@Composable
private fun Modifier.readerPopIn(delayMs: Long = 0L): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMs > 0L) delay(delayMs)
        progress.animateTo(1f, ExpressiveMotion.spatialDefault())
    }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        val s = 0.96f + 0.04f * p
        scaleX = s
        scaleY = s
        translationY = (1f - p) * 18.dp.toPx()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpressiveArticleBody(
    detail: ArticleDetail,
    fontScale: Float,
    siteName: String,
    siteShortName: String,
    readMinutes: Int,
    seedColor: Color?,
    isBookmarked: Boolean,
    listState: LazyListState,
    narratedIndex: Int?,
    overscrollOffsetY: Float,
    interactive: Boolean,
    onOpenSummary: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenSite: () -> Unit,
) {
    val tag = listOfNotNull(
        Sources.byId(detail.source)?.shortName,
        detail.category.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = FrauncesFamily,
        fontWeight = FontWeight.Normal,
        fontSize = (17.2f * fontScale).sp,
        lineHeight = (29.6f * fontScale).sp,
        letterSpacing = (-0.06).sp,
        color = MaterialTheme.colorScheme.onSurface,
        platformStyle = ReaderPlatformStyle,
        lineHeightStyle = ReaderLineHeightStyle,
    )
    val firstBodyIdx = remember(detail.blocks) {
        detail.blocks.indexOfFirst { !it.heading && !it.bullet && it.text.length > 60 }
    }
    val firstPara = detail.blocks.firstOrNull { !it.heading }?.text.orEmpty()
    val showStandfirst = !detail.standfirst.isNullOrBlank() &&
        !firstPara.startsWith(detail.standfirst.take(40))
    val metaLine = listOfNotNull(
        "$readMinutes min read",
        detail.published,
    ).joinToString(" · ")

    val hasHero = !detail.imageUrl.isNullOrBlank()
    val blockOffset = 1 // item 0 combines hero + overlapping header cleanly (no layout gap)

    var lastTarget by remember { mutableIntStateOf(-1) }
    LaunchedEffect(narratedIndex) {
        val idx = narratedIndex
        if (idx == null) {
            lastTarget = -1
            return@LaunchedEffect
        }
        val target = if (idx < 0) 0 else blockOffset + idx
        val info = listState.layoutInfo
        val visible = info.visibleItemsInfo.firstOrNull { it.index == target }
        val comfortably = visible != null && visible.offset >= 0 &&
            visible.offset + visible.size <= info.viewportEndOffset - 220
        val following = lastTarget < 0 || info.visibleItemsInfo.any { it.index == lastTarget }
        if (following && !comfortably) {
            listState.animateScrollToItem(target, scrollOffset = -(info.viewportSize.height / 4))
        }
        lastTarget = target
    }

    LazyColumn(
        state = listState,
        userScrollEnabled = interactive,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = overscrollOffsetY },
        contentPadding = PaddingValues(bottom = 160.dp),
    ) {
        // Real layout overlap (244.dp = 272.dp - 28.dp) removes the phantom blank gap beneath header!
        item(key = "heroAndHeader") {
            Box(Modifier.fillMaxWidth()) {
                if (hasHero) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(272.dp)
                            .graphicsLayer {
                                if (listState.firstVisibleItemIndex == 0) {
                                    translationY = (listState.firstVisibleItemScrollOffset * 0.36f).coerceAtMost(72.dp.toPx())
                                }
                            },
                    ) {
                        NewsImage(
                            url = detail.imageUrl!!,
                            source = detail.source,
                            hq = true,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            Modifier.matchParentSize().background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.45f),
                                    0.35f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.52f),
                                ),
                            ),
                        )
                        if (tag.isNotBlank()) {
                            Row(
                                Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 42.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Text(
                                    tag,
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                    color = Color.White.copy(alpha = 0.95f),
                                )
                                if (seedColor != null) {
                                    Box(
                                        Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(seedColor)
                                            .border(BorderStroke(2.dp, Color.White.copy(alpha = 0.85f)), CircleShape),
                                    )
                                }
                            }
                        }
                    }
                }

                Column(Modifier.fillMaxWidth()) {
                    if (hasHero) Spacer(Modifier.height(244.dp))
                    Surface(
                        shape = if (hasHero) RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp) else RoundedCornerShape(0.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = if (hasHero) 8.dp else 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.padding(
                                start = 20.dp,
                                end = 20.dp,
                                top = if (hasHero) 24.dp else 96.dp,
                                bottom = 12.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(
                                if (!hasHero && tag.isNotBlank()) "$tag · $metaLine" else metaLine,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                detail.title,
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontFamily = FrauncesFamily,
                                    fontWeight = if (narratedIndex == -1) FontWeight.Bold else FontWeight.ExtraBold,
                                    fontSize = 28.sp,
                                    lineHeight = 31.4.sp,
                                    letterSpacing = if (narratedIndex == -1) (-0.52).sp else (-0.78).sp,
                                    platformStyle = ReaderPlatformStyle,
                                    lineHeightStyle = ReaderLineHeightStyle,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.readAlong(narratedIndex == -1),
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        detail.author?.let { "By $it" } ?: siteName,
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        siteName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .clickable(onClick = onOpenSummary)
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        SparkleIcon(Modifier.requiredSize(14.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Text(
                                            "Key points",
                                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                            if (showStandfirst) {
                                Text(
                                    detail.standfirst.orEmpty(),
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontFamily = FrauncesFamily,
                                        fontSize = 18.sp,
                                        lineHeight = 27.4.sp,
                                        fontStyle = FontStyle.Italic,
                                        fontWeight = FontWeight.Medium,
                                        letterSpacing = (-0.15).sp,
                                        platformStyle = ReaderPlatformStyle,
                                        lineHeightStyle = ReaderLineHeightStyle,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        itemsIndexed(
            detail.blocks,
            key = { i, _ -> "b_$i" },
            contentType = { _, b -> if (b.heading) "h" else if (b.bullet) "l" else "p" },
        ) { i, b ->
            val active = narratedIndex == i
            val padMod = Modifier.padding(horizontal = 20.dp, vertical = 9.dp).readAlong(active)
            when {
                b.heading -> Text(
                    b.text,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp).readAlong(active),
                )
                b.bullet -> Row(
                    padMod,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier
                            .padding(top = (9.5f * fontScale).dp)
                            .size(8.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Text(
                        b.text,
                        style = bodyStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
                i == firstBodyIdx && !active && b.text.isNotEmpty() -> {
                    val primary = MaterialTheme.colorScheme.primary
                    val firstLen = Character.charCount(b.text.codePointAt(0)).coerceAtMost(b.text.length)
                    val dropText = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = primary,
                                fontFamily = FrauncesFamily,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = (46f * fontScale).sp,
                            ),
                        ) {
                            append(b.text.substring(0, firstLen))
                        }
                        append(b.text.substring(firstLen))
                    }
                    Text(
                        dropText,
                        style = bodyStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = padMod,
                    )
                }
                else -> Text(
                    b.text,
                    style = if (active) {
                        bodyStyle.copy(fontWeight = FontWeight.Medium, letterSpacing = (-0.16).sp)
                    } else {
                        bodyStyle
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = padMod,
                )
            }
        }

        // End-of-story card matching preview
        item(key = "endCard") {
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "Finished reading",
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "Story published by $siteName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val endBmMorph by animateFloatAsState(
                            targetValue = if (isBookmarked) 1f else 0f,
                            animationSpec = ExpressiveMotion.bouncy(),
                            label = "endBmMorph",
                        )
                        val bmShape = remember(endBmMorph) { MorphPolygonShape(ExpressiveShapes.badgeMorph, endBmMorph) }
                        IconButton(
                            onClick = onToggleBookmark,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(bmShape)
                                .background(
                                    if (isBookmarked) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surface,
                                ),
                        ) {
                            AnimatedBookmarkIcon(
                                filled = isBookmarked,
                                tint = if (isBookmarked) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onOpenSummary,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 42.dp),
                        ) {
                            SparkleIcon(Modifier.requiredSize(15.dp), tint = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "Summarize story",
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Surface(
                            onClick = onOpenSite,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.heightIn(min = 42.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Text(
                                    "Read on $siteShortName",
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                ExternalLinkIcon(
                                    modifier = Modifier.requiredSize(15.dp),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NarrationStatusPill(
    notice: String?,
    exhausted: Boolean,
    onSwitchToLocal: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = !notice.isNullOrBlank()
    val bgColor = if (exhausted) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val fgColor = if (exhausted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(ExpressiveMotion.bouncy()) { it / 2 } +
            scaleIn(initialScale = 0.88f, animationSpec = ExpressiveMotion.bouncy()) +
            fadeIn(ExpressiveMotion.effectsDefault()),
        exit = slideOutVertically(ExpressiveMotion.intOffsetSpatial) { it / 2 } +
            scaleOut(targetScale = 0.90f, animationSpec = ExpressiveMotion.spatialFast()) +
            fadeOut(ExpressiveMotion.effectsFast()),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = bgColor,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, fgColor.copy(alpha = 0.14f)),
            modifier = Modifier.widthIn(max = 380.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(fgColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        SparkleIcon(modifier = Modifier.requiredSize(14.dp), tint = fgColor)
                    }
                    Text(
                        text = notice.orEmpty(),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Medium,
                            lineHeight = 17.sp,
                        ),
                        color = fgColor,
                        modifier = Modifier.weight(1f),
                    )
                    if (!exhausted) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            CloseIcon(modifier = Modifier.requiredSize(15.dp), tint = fgColor.copy(alpha = 0.8f))
                        }
                    }
                }
                if (exhausted || notice?.contains("Add a Gemini API key", ignoreCase = true) == true) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(start = 38.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (exhausted) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary,
                                )
                                .clickable(onClick = onSwitchToLocal)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                "Use On-device",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                color = if (exhausted) MaterialTheme.colorScheme.onError
                                else MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(fgColor.copy(alpha = 0.12f))
                                .clickable(onClick = onDismiss)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                "Dismiss",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                color = fgColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryReadyPill(
    state: SummaryState,
    seen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isReady = state is SummaryState.Ready
    val isError = state is SummaryState.Error
    val visible = (isReady && !seen) || isError

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "pillPress",
    )
    val corner by animateDpAsState(
        targetValue = if (pressed) 16.dp else 28.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "pillCorner",
    )
    val bgColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primary
    val fgColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimary

    val halo = if (isReady && !seen) {
        val infinite = rememberInfiniteTransition(label = "readyPillHalo")
        val value by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
            label = "readyHalo",
        )
        value
    } else {
        0f
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(ExpressiveMotion.bouncy()) { -it - 36 } +
            scaleIn(initialScale = 0.78f, animationSpec = ExpressiveMotion.bouncy()) +
            fadeIn(ExpressiveMotion.effectsDefault()),
        exit = slideOutVertically(ExpressiveMotion.intOffsetSpatial) { -it - 24 } +
            scaleOut(targetScale = 0.84f, animationSpec = ExpressiveMotion.spatialFast()) +
            fadeOut(ExpressiveMotion.effectsFast()),
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isReady && !seen) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val sx = 1f + halo * 0.14f
                            val sy = 1f + halo * 0.48f
                            scaleX = sx
                            scaleY = sy
                            alpha = (1f - halo) * 0.34f
                        }
                        .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
            Surface(
                shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
                color = bgColor,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, fgColor.copy(alpha = 0.12f)),
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .clickable(interactionSource = interaction, indication = null, onClick = onClick),
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(fgColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        SparkleIcon(modifier = Modifier.requiredSize(15.dp), tint = fgColor)
                    }
                    Text(
                        if (isError) "Summary failed" else "Summary ready",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                        color = fgColor,
                        maxLines = 1,
                    )
                    Text(
                        if (isError) "Retry" else "View",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = fgColor.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderFloatingCapsule(
    fontScale: Float,
    onFontScale: (Float) -> Unit,
    onOpenSummary: () -> Unit,
    summaryState: SummaryState,
    summarySeen: Boolean,
    totalParagraphs: Int,
    narration: NarrationControls,
    onListen: () -> Unit,
    hidden: Boolean,
    scrollActive: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val listening = narration.state.status != NarrationStatus.Idle
    val density = LocalDensity.current
    val navBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
    var capsuleHeightPx by remember { mutableFloatStateOf(with(density) { 64.dp.toPx() }) }
    val hideDistancePx = capsuleHeightPx + navBottomPx + with(density) { 56.dp.toPx() }
    val slideY by animateFloatAsState(
        targetValue = if (hidden && !listening) hideDistancePx else 0f,
        animationSpec = ExpressiveMotion.spatialDefault(),
        label = "capsuleHide",
    )
    val corner by animateDpAsState(
        targetValue = when {
            listening -> 32.dp
            scrollActive -> 24.dp
            else -> 40.dp
        },
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "capsuleCorner",
    )
    val capsuleScale by animateFloatAsState(
        targetValue = if (scrollActive && !listening) 0.965f else 1f,
        animationSpec = ExpressiveMotion.floatSpatial,
        label = "capsuleScale",
    )

    Surface(
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = if (listening) MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = if (scrollActive && !listening) 8.dp else 14.dp,
        tonalElevation = 0.dp,
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 14.dp)
            .widthIn(max = 368.dp)
            .onSizeChanged { capsuleHeightPx = it.height.toFloat() }
            .graphicsLayer {
                translationY = slideY
                scaleX = capsuleScale
                scaleY = capsuleScale
            },
    ) {
        AnimatedContent(
            targetState = listening,
            transitionSpec = {
                (fadeIn(ExpressiveMotion.effectsFast()) + scaleIn(initialScale = 0.90f, animationSpec = ExpressiveMotion.spatialFast())) togetherWith
                    fadeOut(ExpressiveMotion.effectsFast())
            },
            label = "capsuleMode",
        ) { isListening ->
            if (isListening) NarrationStudio(narration, totalParagraphs)
            else ReadCapsuleControls(fontScale, onFontScale, onOpenSummary, summaryState, summarySeen, onListen)
        }
    }
}

@Composable
private fun ReadCapsuleControls(
    fontScale: Float,
    onChange: (Float) -> Unit,
    onOpenSummary: () -> Unit,
    summaryState: SummaryState,
    summarySeen: Boolean,
    onListen: () -> Unit,
) {
    val decInteraction = remember { MutableInteractionSource() }
    val decPressed by decInteraction.collectIsPressedAsState()
    val decScale by animateFloatAsState(if (decPressed) 0.9f else 1f, ExpressiveMotion.floatSpatial, label = "decS")

    val incInteraction = remember { MutableInteractionSource() }
    val incPressed by incInteraction.collectIsPressedAsState()
    val incScale by animateFloatAsState(if (incPressed) 0.9f else 1f, ExpressiveMotion.floatSpatial, label = "incS")

    val spkInteraction = remember { MutableInteractionSource() }
    val spkPressed by spkInteraction.collectIsPressedAsState()
    val spkScale by animateFloatAsState(if (spkPressed) 0.88f else 1f, ExpressiveMotion.floatSpatial, label = "spkS")

    val lisInteraction = remember { MutableInteractionSource() }
    val lisPressed by lisInteraction.collectIsPressedAsState()
    val lisScale by animateFloatAsState(if (lisPressed) 0.94f else 1f, ExpressiveMotion.floatSpatial, label = "lisS")

    val summaryLoading = summaryState is SummaryState.Loading || summaryState is SummaryState.Streaming
    val summaryReady = summaryState is SummaryState.Ready && !summarySeen

    Row(
        Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .graphicsLayer { scaleX = spkScale; scaleY = spkScale }
                .clip(CircleShape)
                .background(
                    if (summaryReady) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.primaryContainer,
                )
                .clickable(interactionSource = spkInteraction, indication = null, onClick = onOpenSummary),
            contentAlignment = Alignment.Center,
        ) {
            if (summaryLoading) {
                CircularProgressIndicator(
                    strokeWidth = 2.2.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                    modifier = Modifier.size(32.dp),
                )
            }
            SparkleIcon(
                Modifier.requiredSize(if (summaryLoading) 15.dp else 18.dp),
                tint = if (summaryReady) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(
            Modifier.padding(horizontal = 4.dp).width(1.dp).height(20.dp)
                .background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.18f)),
        )
        Box(
            modifier = Modifier
                .height(40.dp)
                .widthIn(min = 40.dp)
                .graphicsLayer { scaleX = decScale; scaleY = decScale }
                .clip(CircleShape)
                .clickable(interactionSource = decInteraction, indication = null) { onChange(fontScale - 0.1f) }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "A\u2212",
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Box(
            modifier = Modifier
                .height(40.dp)
                .widthIn(min = 40.dp)
                .graphicsLayer { scaleX = incScale; scaleY = incScale }
                .clip(CircleShape)
                .clickable(interactionSource = incInteraction, indication = null) { onChange(fontScale + 0.1f) }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "A+",
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Spacer(
            Modifier.padding(horizontal = 4.dp).width(1.dp).height(20.dp)
                .background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.18f)),
        )
        Row(
            modifier = Modifier
                .height(40.dp)
                .graphicsLayer { scaleX = lisScale; scaleY = lisScale }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .clickable(interactionSource = lisInteraction, indication = null, onClick = onListen)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PlayIcon(modifier = Modifier.requiredSize(15.dp), tint = MaterialTheme.colorScheme.onPrimary)
            Text(
                "Listen",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun NarrationStudio(narration: NarrationControls, totalParagraphs: Int) {
    val s = narration.state
    val view = LocalView.current
    val playing = s.status == NarrationStatus.Playing
    val currentPos = (s.index + 2).coerceIn(1, max(1, totalParagraphs))

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            ) {
                EqualizerBars(playing = playing && !s.buffering, color = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        when {
                            s.buffering -> "Preparing broadcast\u2026"
                            playing -> s.engineLabel
                            else -> "Paused"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildString {
                            append("Paragraph $currentPos of $totalParagraphs")
                            if (s.usingGemini && s.voiceTrait.isNotBlank()) append(" · ${s.voiceTrait}")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            ExpressiveTransportButton(
                size = 38.dp,
                restCorner = 19.dp,
                pressedCorner = 12.dp,
                onClick = {
                    ExpressiveHaptics.cardTap(view)
                    narration.onStop()
                },
            ) { tint ->
                CloseIcon(modifier = Modifier.size(16.dp), tint = tint)
            }
        }

        // Material 3 Expressive transport buttons with spring morphing & haptics (no redundant seekbar)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ExpressivePillButton(
                label = rateLabel(s.rate),
                onClick = {
                    ExpressiveHaptics.segmentTick(view)
                    narration.onCycleRate()
                },
                modifier = Modifier.widthIn(min = 56.dp),
            )

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpressiveTransportButton(
                    size = 44.dp,
                    restCorner = 22.dp,
                    pressedCorner = 13.dp,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    pressedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = {
                        ExpressiveHaptics.segmentTick(view)
                        narration.onPrevious()
                    },
                ) { tint ->
                    SkipIcon(forward = false, modifier = Modifier.size(17.dp), tint = tint)
                }
                PlayPauseButton(
                    playing = playing,
                    onClick = {
                        ExpressiveHaptics.toggle(view, !playing)
                        narration.onToggle()
                    },
                )
                ExpressiveTransportButton(
                    size = 44.dp,
                    restCorner = 22.dp,
                    pressedCorner = 13.dp,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    pressedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = {
                        ExpressiveHaptics.segmentTick(view)
                        narration.onNext()
                    },
                ) { tint ->
                    SkipIcon(forward = true, modifier = Modifier.size(17.dp), tint = tint)
                }
            }

            ExpressivePillButton(
                label = s.voiceLabel.ifBlank { "Voice" },
                onClick = {
                    ExpressiveHaptics.segmentTick(view)
                    narration.onCycleVoice()
                },
                modifier = Modifier.widthIn(min = 60.dp, max = 100.dp),
            )
        }
    }
}

@Composable
private fun ExpressiveTransportButton(
    size: androidx.compose.ui.unit.Dp,
    restCorner: androidx.compose.ui.unit.Dp,
    pressedCorner: androidx.compose.ui.unit.Dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    pressedContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "trScale",
    )
    val corner by animateDpAsState(
        targetValue = if (pressed) pressedCorner else restCorner,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "trCorner",
    )
    val bg by animateColorAsState(
        targetValue = if (pressed) pressedContainerColor else containerColor,
        animationSpec = ExpressiveMotion.effectsFast(),
        label = "trBg",
    )
    val fg by animateColorAsState(
        targetValue = if (pressed) MaterialTheme.colorScheme.onPrimaryContainer else contentColor,
        animationSpec = ExpressiveMotion.effectsFast(),
        label = "trFg",
    )
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        icon(fg)
    }
}

@Composable
private fun ExpressivePillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "pillScale",
    )
    val corner by animateDpAsState(
        targetValue = if (pressed) 12.dp else 20.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "pillCorner",
    )
    val bg by animateColorAsState(
        targetValue = if (pressed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        animationSpec = ExpressiveMotion.effectsFast(),
        label = "pillBg",
    )
    val fg by animateColorAsState(
        targetValue = if (pressed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        animationSpec = ExpressiveMotion.effectsFast(),
        label = "pillFg",
    )
    Box(
        modifier = modifier
            .height(38.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = label,
            transitionSpec = {
                (fadeIn(ExpressiveMotion.effectsFast()) + scaleIn(initialScale = 0.85f, animationSpec = ExpressiveMotion.spatialFast())) togetherWith
                    (fadeOut(ExpressiveMotion.effectsFast()) + scaleOut(targetScale = 0.85f, animationSpec = ExpressiveMotion.effectsFast()))
            },
            label = "pillText",
        ) { text ->
            Text(
                text,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlayPauseButton(playing: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "playScale",
    )
    val playMorph by animateFloatAsState(
        targetValue = if (playing) 1f else 0f,
        animationSpec = ExpressiveMotion.bouncy(),
        label = "playMorph",
    )
    val width by animateDpAsState(
        targetValue = if (playing) 66.dp else 56.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "playWidth",
    )
    val playShape = remember(playMorph) { MorphPolygonShape(ExpressiveShapes.playMorph, playMorph) }
    val bg by animateColorAsState(
        targetValue = if (pressed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary,
        animationSpec = ExpressiveMotion.effectsFast(),
        label = "playBg",
    )
    val fg by animateColorAsState(
        targetValue = if (pressed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary,
        animationSpec = ExpressiveMotion.effectsFast(),
        label = "playFg",
    )
    Box(
        modifier = Modifier
            .height(54.dp)
            .width(width.coerceAtLeast(48.dp))
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(playShape)
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = playing,
            transitionSpec = {
                (fadeIn(ExpressiveMotion.effectsFast()) + scaleIn(initialScale = 0.6f, animationSpec = ExpressiveMotion.bouncy())) togetherWith
                    (fadeOut(ExpressiveMotion.effectsFast()) + scaleOut(targetScale = 0.6f, animationSpec = ExpressiveMotion.effectsFast()))
            },
            label = "playIcon",
        ) { isPlaying ->
            if (isPlaying) PauseIcon(Modifier.size(23.dp), tint = fg)
            else PlayIcon(Modifier.size(23.dp).padding(start = 2.dp), tint = fg)
        }
    }
}

private fun rateLabel(rate: Float): String =
    "%.2f".format(Locale.US, rate).trimEnd('0').trimEnd('.') + "×"

private fun countWords(text: String): Int {
    var count = 0
    var inWord = false
    for (i in text.indices) {
        if (text[i].isWhitespace()) {
            inWord = false
        } else if (!inWord) {
            count++
            inWord = true
        }
    }
    return count
}
