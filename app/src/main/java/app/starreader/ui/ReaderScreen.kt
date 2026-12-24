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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
            else listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 160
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
                Toast.makeText(context, "Speech playback isn\u2019t available on this phone", Toast.LENGTH_SHORT).show()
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

    LaunchedEffect(narration.state.notice) {
        narration.state.notice?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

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
                    ContainedLoadingIndicator(modifier = Modifier.size(56.dp))
                    if (state.article.title.isNotBlank()) {
                        Text(
                            state.article.title,
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 22.dp),
                        )
                    }
                    Text(
                        "Preparing your expressive reading view\u2026",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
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

            // Floating Adaptive Top Chrome bar matching preview
            val barBg by animateColorAsState(
                targetValue = if (collapsed) MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f) else Color.Transparent,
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
                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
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
                        val bmShape = if (isBookmarked) RoundedCornerShape(15.dp) else CircleShape
                        val bmBg = if (isBookmarked) {
                            if (collapsed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary
                        } else btnBg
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
                if (ready != null && (collapsed || readProgress > 0.02f)) {
                    WavyProgressBar(
                        progress = readProgress,
                        animateWave = readProgress > 0f && readProgress < 1f,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    )
                }
                if (collapsed) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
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
                cornerRadius = CornerRadius(18.dp.toPx()),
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
        fontFamily = FrauncesFamily,
        fontSize = (17.2f * fontScale).sp,
        lineHeight = (29.6f * fontScale).sp,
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
        }

        // Expressive curved sheet overlapping the hero
        item(key = "header") {
            val topPad = if (hasHero) 24.dp else 96.dp
            val shiftY = if (hasHero) (-28).dp else 0.dp
            Surface(
                shape = if (hasHero) RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp) else RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = if (hasHero) 8.dp else 0.dp,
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
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        detail.title,
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 28.sp,
                            lineHeight = 31.5.sp,
                            letterSpacing = (-0.8).sp,
                        ),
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
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.5.sp),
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
                        Surface(
                            onClick = onOpenSummary,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SparkleIcon(Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                Text("Key points", style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp))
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
                                lineHeight = 27.sp,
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
            val padMod = Modifier.padding(horizontal = 20.dp, vertical = 9.dp).readAlong(active)
            when {
                b.heading -> Text(
                    b.text,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp).readAlong(active),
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
                    Text(b.text, style = bodyStyle, modifier = Modifier.weight(1f))
                }
                i == firstBodyIdx && !active && b.text.isNotEmpty() -> {
                    val primary = MaterialTheme.colorScheme.primary
                    val dropText = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = primary,
                                fontFamily = FrauncesFamily,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = (46f * fontScale).sp,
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
                        Column(Modifier.weight(1f)) {
                            Text("Finished reading", style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp))
                            Text(
                                "Story published by $siteName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val bmShape = if (isBookmarked) RoundedCornerShape(15.dp) else CircleShape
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
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onOpenSummary,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            SparkleIcon(Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("Summarize story", style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp))
                        }
                        Surface(
                            onClick = onOpenSite,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("Read on $siteName", style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp))
                                ExternalLinkIcon(Modifier.size(13.dp))
                            }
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
        color = if (listening) MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f)
        else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        shadowElevation = 14.dp,
        tonalElevation = 4.dp,
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .onSizeChanged { bar.heightPx = it.height + gapPx }
            .graphicsLayer { translationY = if (listening) 0f else bar.hiddenPx },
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
            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        ) {
            SparkleIcon(Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(
            Modifier.padding(horizontal = 4.dp).width(1.dp).height(20.dp)
                .background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.18f)),
        )
        TextButton(
            onClick = { onChange(fontScale - 0.1f) },
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier.height(40.dp),
        ) { Text("A\u2212", style = MaterialTheme.typography.titleSmall) }
        TextButton(
            onClick = { onChange(fontScale + 0.1f) },
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier.height(40.dp),
        ) { Text("A+", style = MaterialTheme.typography.titleSmall) }
        Spacer(
            Modifier.padding(horizontal = 4.dp).width(1.dp).height(20.dp)
                .background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.18f)),
        )
        Button(
            onClick = onListen,
            shape = CircleShape,
            contentPadding = PaddingValues(start = 14.dp, end = 16.dp),
            modifier = Modifier.height(40.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            PlayIcon(modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(6.dp))
            Text("Listen", style = MaterialTheme.typography.labelLarge)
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                EqualizerBars(playing = playing && !s.buffering, color = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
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
            IconButton(
                onClick = { ExpressiveHaptics.cardTap(view); narration.onStop() },
                modifier = Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
            ) {
                CloseIcon(modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        WavyProgressBar(progress = audioProgress, animateWave = playing)

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                onClick = { ExpressiveHaptics.segmentTick(view); narration.onCycleRate() },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Text(
                    rateLabel(s.rate),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(
                    onClick = { ExpressiveHaptics.segmentTick(view); narration.onPrevious() },
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
                ) {
                    SkipIcon(forward = false, modifier = Modifier.size(16.dp))
                }
                PlayPauseButton(
                    playing = playing,
                    onClick = {
                        ExpressiveHaptics.toggle(view, !playing)
                        narration.onToggle()
                    },
                )
                IconButton(
                    onClick = { ExpressiveHaptics.segmentTick(view); narration.onNext() },
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
                ) {
                    SkipIcon(forward = true, modifier = Modifier.size(16.dp))
                }
            }
            Surface(
                onClick = { ExpressiveHaptics.segmentTick(view); narration.onCycleVoice() },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Text(
                    s.voiceLabel.ifBlank { "Voice" },
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun PlayPauseButton(playing: Boolean, onClick: () -> Unit) {
    val corner by animateDpAsState(
        targetValue = if (playing) 18.dp else 26.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "playCorner",
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(corner),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 4.dp,
        modifier = Modifier.size(52.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Crossfade(targetState = playing, label = "playIcon") { isPlaying ->
                if (isPlaying) PauseIcon(Modifier.size(22.dp))
                else PlayIcon(Modifier.size(22.dp).padding(start = 2.dp))
            }
        }
    }
}

private fun rateLabel(rate: Float): String =
    "%.2f".format(Locale.US, rate).trimEnd('0').trimEnd('.') + "×"
