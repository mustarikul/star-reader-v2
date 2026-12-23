@file:OptIn(ExperimentalMaterial3Api::class)

package app.starreader.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.starreader.data.Article
import app.starreader.data.ArticleDetail
import app.starreader.data.Sources
import java.util.Locale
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
)

data class SummaryControls(
    val state: SummaryState,
    val onOpen: (ArticleDetail) -> Unit,
    val onDismiss: () -> Unit,
    val onRetry: (ArticleDetail) -> Unit,
    val onChangeKey: () -> Unit,
    val onSaveKey: (key: String, model: String) -> Unit,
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
) {
    val context = LocalContext.current
    val view = LocalView.current

    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val url = state.url ?: return
    val siteName = Sources.sourceOfUrl(url)?.name ?: "Star Reader"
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
    val bar = remember(url) { HideOnScrollState() }
    val listState = rememberLazyListState()

    val hasHero = !heroUrl.isNullOrBlank() && state !is ReaderState.Error
    val collapsed by remember(hasHero) {
        derivedStateOf {
            if (!hasHero) true
            else listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 280
        }
    }
    val readProgress by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total <= 1) 0f
            else {
                val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                (last.toFloat() / (total - 1).toFloat()).coerceIn(0f, 1f)
            }
        }
    }
    val readMinutes = remember(ready?.detail) {
        val d = ready?.detail ?: return@remember 1
        val words = d.blocks.sumOf { it.text.split(Regex("\\s+")).count { w -> w.isNotBlank() } }
        max(1, (words / 210f).roundToInt())
    }

    val listen: () -> Unit = {
        val n = narration.state
        when {
            n.unavailable ->
                Toast.makeText(context, "Text-to-speech isn\u2019t available on this phone", Toast.LENGTH_SHORT).show()
            !n.ready ->
                Toast.makeText(context, "The voice is still warming up. Try again in a moment", Toast.LENGTH_SHORT).show()
            else -> {
                ExpressiveHaptics.confirm(view)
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

    // Wrap the entire Reader experience in DynamicArticleTheme keyed to the opened thumbnail!
    DynamicArticleTheme(imageUrl = heroUrl, darkTheme = isDark, amoled = amoled) { _, seedColor ->
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .nestedScroll(bar.connection),
        ) {
            when (state) {
                is ReaderState.Ready -> {
                    val listening = narration.state.status != NarrationStatus.Idle
                    ExpressiveArticleBody(
                        detail = state.detail,
                        fontScale = fontScale,
                        siteName = siteName,
                        readMinutes = readMinutes,
                        seedColor = seedColor,
                        isBookmarked = isBookmarked,
                        listState = listState,
                        narratedIndex = if (listening) narration.state.index else null,
                        onOpenSummary = {
                            ExpressiveHaptics.confirm(view)
                            summary.onOpen(state.detail)
                        },
                        onToggleBookmark = toggleBookmark,
                        onOpenSite = { openInBrowser(context, url) },
                    )
                    ReaderFloatingCapsule(
                        fontScale = fontScale,
                        onFontScale = {
                            ExpressiveHaptics.segmentTick(view)
                            onFontScale(it)
                        },
                        onOpenSummary = {
                            ExpressiveHaptics.confirm(view)
                            summary.onOpen(state.detail)
                        },
                        totalParagraphs = state.detail.blocks.size + 1,
                        narration = narration,
                        onListen = listen,
                        bar = bar,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }

                is ReaderState.Loading -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    ContainedLoadingIndicator(modifier = Modifier.size(60.dp))
                    if (state.article.title.isNotBlank()) {
                        Text(
                            state.article.title,
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 24.dp),
                        )
                    }
                    Text(
                        "Adapting reader colors & layout…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }

                is ReaderState.Error -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(state.message, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onRetry, shape = CircleShape) { Text("Retry") }
                        OutlinedButton(onClick = { openInBrowser(context, url) }, shape = CircleShape) {
                            Text("Open in browser")
                        }
                    }
                }

                else -> Unit
            }

            // Floating Adaptive Top Chrome bar (translucent over hero -> tonal bar on scroll)
            val barBg by animateColorAsState(
                targetValue = if (collapsed) MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f) else Color.Transparent,
                animationSpec = ExpressiveMotion.effectsDefault(),
                label = "readerBarBg",
            )
            val btnBg by animateColorAsState(
                targetValue = if (collapsed) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Black.copy(alpha = 0.44f),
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
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = { ExpressiveHaptics.cardTap(view); onBack() },
                        modifier = Modifier.size(46.dp).clip(CircleShape).background(btnBg),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = btnFg)
                    }

                    Box(Modifier.weight(1f)) {
                        if (collapsed) {
                            Column {
                                Text(
                                    ready?.detail?.title ?: siteName,
                                    style = MaterialTheme.typography.titleSmall,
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
                        val bmShape = if (isBookmarked) RoundedCornerShape(16.dp) else CircleShape
                        val bmBg = if (collapsed && isBookmarked) MaterialTheme.colorScheme.primary else btnBg
                        val bmFg = if (collapsed && isBookmarked) MaterialTheme.colorScheme.onPrimary else btnFg
                        IconButton(
                            onClick = toggleBookmark,
                            modifier = Modifier.size(46.dp).clip(bmShape).background(bmBg),
                        ) {
                            AnimatedBookmarkIcon(filled = isBookmarked, tint = bmFg, modifier = Modifier.size(20.dp))
                        }
                    }

                    IconButton(
                        onClick = {
                            ExpressiveHaptics.cardTap(view)
                            shareLink(context, shareTitle, url)
                        },
                        modifier = Modifier.size(46.dp).clip(CircleShape).background(btnBg),
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Share", tint = btnFg, modifier = Modifier.size(20.dp))
                    }
                }
                if (ready != null && (collapsed || readProgress > 0.02f)) {
                    WavyProgressBar(
                        progress = readProgress,
                        animateWave = readProgress > 0f && readProgress < 1f,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }

            val sState = summary.state
            if (sState is SummaryState.NeedKey) {
                GeminiKeyDialog(sState.model, summary.onSaveKey, summary.onDismiss)
            }
            SummarySheet(
                state = sState,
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
                cornerRadius = CornerRadius(20.dp.toPx()),
            )
        }
    }
}

@Composable
private fun ExpressiveArticleBody(
    detail: ArticleDetail,
    fontScale: Float,
    siteName: String,
    readMinutes: Int,
    seedColor: Color?,
    isBookmarked: Boolean,
    listState: LazyListState,
    narratedIndex: Int?,
    onOpenSummary: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenSite: () -> Unit,
) {
    val tag = listOfNotNull(
        Sources.byId(detail.source)?.shortName,
        detail.category.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = FontFamily.Serif,
        fontSize = (18f * fontScale).sp,
        lineHeight = (31f * fontScale).sp,
        color = MaterialTheme.colorScheme.onSurface,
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
    val headerIdx = if (hasHero) 1 else 0
    val blockOffset = headerIdx + 1

    var lastTarget by remember { mutableIntStateOf(-1) }
    LaunchedEffect(narratedIndex) {
        val idx = narratedIndex
        if (idx == null) {
            lastTarget = -1
            return@LaunchedEffect
        }
        val target = if (idx < 0) headerIdx else blockOffset + idx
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
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 160.dp),
    ) {
        if (hasHero) {
            item(key = "hero") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(310.dp)
                        .graphicsLayer {
                            if (listState.firstVisibleItemIndex == 0) {
                                translationY = listState.firstVisibleItemScrollOffset * 0.4f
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
                                0f to Color.Black.copy(alpha = 0.48f),
                                0.35f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.56f),
                            ),
                        ),
                    )
                    if (tag.isNotBlank()) {
                        Row(
                            Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 46.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(tag, style = MaterialTheme.typography.labelLarge, color = Color.White)
                            if (seedColor != null) {
                                Box(
                                    Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(seedColor),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Expressive curved header overlapping the hero artwork
        item(key = "header") {
            val topPad = if (hasHero) 24.dp else 104.dp
            val shiftY = if (hasHero) (-28).dp else 0.dp
            Surface(
                shape = if (hasHero) RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp) else RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationY = if (hasHero) shiftY.toPx() else 0f },
            ) {
                Column(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = topPad, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        if (!hasHero && tag.isNotBlank()) "$tag · $metaLine" else metaLine,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        detail.title,
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 29.sp, lineHeight = 33.sp),
                        modifier = Modifier.readAlong(narratedIndex == -1),
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                detail.author?.let { "By $it" } ?: siteName,
                                style = MaterialTheme.typography.titleSmall,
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
                        FilledTonalButton(
                            onClick = onOpenSummary,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            SparkleIcon(Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            Spacer(Modifier.width(6.dp))
                            Text("Key points", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    if (showStandfirst) {
                        Text(
                            detail.standfirst.orEmpty(),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontStyle = FontStyle.Italic,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        itemsIndexed(detail.blocks) { i, b ->
            val active = narratedIndex == i
            val padMod = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).readAlong(active)
            when {
                b.heading -> Text(
                    b.text,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp).readAlong(active),
                )
                b.bullet -> Row(
                    padMod,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("•", style = bodyStyle, color = MaterialTheme.colorScheme.primary)
                    Text(b.text, style = bodyStyle, modifier = Modifier.weight(1f))
                }
                i == firstBodyIdx && !active && b.text.isNotEmpty() -> {
                    val primary = MaterialTheme.colorScheme.primary
                    val dropText = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = primary,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Black,
                                fontSize = (42f * fontScale).sp,
                            ),
                        ) {
                            append(b.text.first())
                        }
                        append(b.text.substring(1))
                    }
                    Text(dropText, style = bodyStyle, modifier = padMod)
                }
                else -> Text(b.text, style = bodyStyle, modifier = padMod)
            }
        }

        // End-of-story expressive tonal card
        item(key = "endCard") {
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Finished reading", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Published by $siteName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = onToggleBookmark,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(if (isBookmarked) RoundedCornerShape(16.dp) else CircleShape)
                                .background(
                                    if (isBookmarked) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surface,
                                ),
                        ) {
                            AnimatedBookmarkIcon(
                                filled = isBookmarked,
                                tint = if (isBookmarked) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onOpenSummary, shape = CircleShape) {
                            SparkleIcon(Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("Summarize")
                        }
                        FilledTonalButton(onClick = onOpenSite, shape = CircleShape) {
                            Text("Read original")
                        }
                    }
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
    totalParagraphs: Int,
    narration: NarrationControls,
    onListen: () -> Unit,
    bar: HideOnScrollState,
    modifier: Modifier = Modifier,
) {
    val listening = narration.state.status != NarrationStatus.Idle
    val gapPx = with(LocalDensity.current) { 30.dp.toPx() }
    val corner by animateDpAsState(
        targetValue = if (listening) 32.dp else 40.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "capsuleCorner",
    )
    LaunchedEffect(listening) { if (listening) bar.reset() }

    Surface(
        shape = RoundedCornerShape(corner),
        color = if (listening) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.secondaryContainer,
        shadowElevation = 12.dp,
        tonalElevation = 6.dp,
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .onSizeChanged { bar.heightPx = it.height + gapPx }
            .graphicsLayer { translationY = if (listening) 0f else bar.hiddenPx },
    ) {
        AnimatedContent(
            targetState = listening,
            transitionSpec = {
                (fadeIn(ExpressiveMotion.effectsFast()) + scaleIn(initialScale = 0.88f, animationSpec = ExpressiveMotion.spatialFast())) togetherWith
                    fadeOut(ExpressiveMotion.effectsFast())
            },
            label = "capsuleMode",
        ) { isListening ->
            if (isListening) NarrationStudio(narration, totalParagraphs)
            else ReadCapsuleControls(fontScale, onFontScale, onOpenSummary, onListen)
        }
    }
}

@Composable
private fun ReadCapsuleControls(
    fontScale: Float,
    onChange: (Float) -> Unit,
    onOpenSummary: () -> Unit,
    onListen: () -> Unit,
) {
    Row(
        Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconButton(
            onClick = onOpenSummary,
            modifier = Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        ) {
            SparkleIcon(Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(
            Modifier.padding(horizontal = 4.dp).width(1.dp).height(22.dp)
                .background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.2f)),
        )
        TextButton(onClick = { onChange(fontScale - 0.1f) }) { Text("A\u2212") }
        AnimatedContent(
            targetState = (fontScale * 100).roundToInt(),
            transitionSpec = {
                if (targetState > initialState) {
                    (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut())
                } else {
                    (slideInVertically { -it } + fadeIn()) togetherWith (slideOutVertically { it } + fadeOut())
                }
            },
            label = "fontPct",
        ) { pct ->
            Text("$pct%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        TextButton(onClick = { onChange(fontScale + 0.1f) }) { Text("A+") }
        Spacer(
            Modifier.padding(horizontal = 4.dp).width(1.dp).height(22.dp)
                .background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.2f)),
        )
        Button(
            onClick = onListen,
            shape = CircleShape,
            contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            Text("Listen")
        }
    }
}

@Composable
private fun NarrationStudio(narration: NarrationControls, totalParagraphs: Int) {
    val s = narration.state
    val view = LocalView.current
    val playing = s.status == NarrationStatus.Playing
    val currentPos = (s.index + 2).coerceIn(1, max(1, totalParagraphs))
    val audioProgress = if (totalParagraphs > 1) (currentPos - 1).toFloat() / (totalParagraphs - 1).toFloat() else 0f

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EqualizerBars(playing = playing, color = MaterialTheme.colorScheme.primary)
                Column {
                    Text(
                        if (playing) "Listening live" else "Paused",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "Paragraph $currentPos of $totalParagraphs",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(
                onClick = { ExpressiveHaptics.cardTap(view); narration.onStop() },
                modifier = Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
            ) {
                Icon(Icons.Default.Close, contentDescription = "Stop listening", modifier = Modifier.size(18.dp))
            }
        }

        WavyProgressBar(progress = audioProgress, animateWave = playing)

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            AssistChip(
                onClick = { ExpressiveHaptics.segmentTick(view); narration.onCycleRate() },
                label = { Text(rateLabel(s.rate), style = MaterialTheme.typography.labelLarge) },
                shape = CircleShape,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = { ExpressiveHaptics.segmentTick(view); narration.onPrevious() }) {
                    SkipIcon(forward = false)
                }
                PlayPauseButton(
                    playing = playing,
                    onClick = {
                        ExpressiveHaptics.toggle(view, !playing)
                        narration.onToggle()
                    },
                )
                IconButton(onClick = { ExpressiveHaptics.segmentTick(view); narration.onNext() }) {
                    SkipIcon(forward = true)
                }
            }
            AssistChip(
                onClick = { ExpressiveHaptics.segmentTick(view); narration.onCycleVoice() },
                label = {
                    Text(
                        s.voiceLabel.ifBlank { "Voice" },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                shape = CircleShape,
            )
        }
    }
}

@Composable
private fun PlayPauseButton(playing: Boolean, onClick: () -> Unit) {
    val corner by animateDpAsState(
        targetValue = if (playing) 18.dp else 28.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "playCorner",
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(corner),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.size(56.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Crossfade(targetState = playing, label = "playIcon") { isPlaying ->
                if (isPlaying) PauseIcon(Modifier.size(26.dp))
                else Icon(Icons.Default.PlayArrow, contentDescription = "Play", modifier = Modifier.size(30.dp))
            }
        }
    }
}

private fun rateLabel(rate: Float): String =
    "%.2f".format(Locale.US, rate).trimEnd('0').trimEnd('.') + "×"
