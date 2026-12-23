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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.starreader.data.Article
import app.starreader.data.ArticleDetail
import app.starreader.data.Sources
import java.util.Locale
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
    val shareTitle = bookmarkArticle?.title.orEmpty()
    val bar = remember(url) { HideOnScrollState() }
    val listState = rememberLazyListState()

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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(siteName, style = MaterialTheme.typography.titleMedium, maxLines = 1) },
                    navigationIcon = {
                        IconButton(onClick = { ExpressiveHaptics.cardTap(view); onBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        bookmarkArticle?.let { art ->
                            IconButton(
                                onClick = {
                                    ExpressiveHaptics.toggle(view, !isBookmarked)
                                    onToggleBookmark(art)
                                },
                            ) {
                                BookmarkIcon(
                                    filled = isBookmarked,
                                    tint = if (isBookmarked) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                ExpressiveHaptics.cardTap(view)
                                ready?.let { summary.onOpen(it.detail) }
                            },
                            enabled = ready != null,
                        ) {
                            SparkleIcon(tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = {
                            ExpressiveHaptics.cardTap(view)
                            shareLink(context, shareTitle, url)
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share")
                        }
                    },
                )
                if (ready != null) {
                    WavyProgressBar(
                        progress = readProgress,
                        animateWave = readProgress > 0f && readProgress < 1f,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        },
    ) { padding ->
        when (state) {
            is ReaderState.Ready -> {
                val listening = narration.state.status != NarrationStatus.Idle
                Box(Modifier.fillMaxSize().nestedScroll(bar.connection)) {
                    ArticleBody(
                        detail = state.detail,
                        fontScale = fontScale,
                        padding = padding,
                        siteName = siteName,
                        listState = listState,
                        narratedIndex = if (listening) narration.state.index else null,
                        onOpenSite = { openInBrowser(context, url) },
                    )
                    ReaderToolbar(
                        fontScale = fontScale,
                        onFontScale = {
                            ExpressiveHaptics.segmentTick(view)
                            onFontScale(it)
                        },
                        narration = narration,
                        onListen = listen,
                        bar = bar,
                        bottomInset = padding.calculateBottomPadding(),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }

            is ReaderState.Loading -> Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                ContainedLoadingIndicator()
                if (state.article.title.isNotBlank()) {
                    Text(
                        state.article.title,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            }

            is ReaderState.Error -> Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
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

@Composable
private fun Modifier.readAlong(active: Boolean): Modifier {
    val color by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "readAlong",
    )
    return this.drawBehind {
        if (color.alpha > 0f) {
            drawRoundRect(
                color = color,
                topLeft = Offset(-10.dp.toPx(), -6.dp.toPx()),
                size = Size(size.width + 20.dp.toPx(), size.height + 12.dp.toPx()),
                cornerRadius = CornerRadius(18.dp.toPx()),
            )
        }
    }
}

@Composable
private fun ArticleBody(
    detail: ArticleDetail,
    fontScale: Float,
    padding: PaddingValues,
    siteName: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    narratedIndex: Int?,
    onOpenSite: () -> Unit,
) {
    val tag = listOfNotNull(
        Sources.byId(detail.source)?.shortName,
        detail.category.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    val body = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = FontFamily.Serif,
        fontSize = (18f * fontScale).sp,
        lineHeight = (30f * fontScale).sp,
    )
    val firstPara = detail.blocks.firstOrNull { !it.heading }?.text.orEmpty()
    val showStandfirst = !detail.standfirst.isNullOrBlank() &&
        !firstPara.startsWith(detail.standfirst.take(40))
    val meta = listOfNotNull(detail.author?.let { "By $it" }, detail.published).joinToString(" · ")

    val titleIndex = (if (detail.imageUrl != null) 1 else 0) + (if (tag.isNotBlank()) 1 else 0)
    val blockOffset = titleIndex + 1 + (if (meta.isNotBlank()) 1 else 0) + (if (showStandfirst) 1 else 0)

    var lastTarget by remember { mutableIntStateOf(-1) }
    LaunchedEffect(narratedIndex) {
        val idx = narratedIndex
        if (idx == null) {
            lastTarget = -1
            return@LaunchedEffect
        }
        val target = if (idx < 0) titleIndex else blockOffset + idx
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
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 140.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        detail.imageUrl?.let { img ->
            item {
                NewsImage(
                    url = img,
                    source = detail.source,
                    hq = false,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(28.dp)),
                )
            }
        }
        if (tag.isNotBlank()) {
            item {
                Text(
                    tag,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        item {
            Text(
                detail.title,
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.readAlong(narratedIndex == -1),
            )
        }
        if (meta.isNotBlank()) {
            item {
                Text(meta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (showStandfirst) {
            item {
                Text(
                    detail.standfirst.orEmpty(),
                    style = MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        itemsIndexed(detail.blocks) { i, b ->
            val active = narratedIndex == i
            when {
                b.heading -> Text(
                    b.text,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 8.dp).readAlong(active),
                )
                b.bullet -> Row(
                    Modifier.padding(start = 4.dp).readAlong(active),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("•", style = body, color = MaterialTheme.colorScheme.primary)
                    Text(b.text, style = body, modifier = Modifier.weight(1f))
                }
                else -> Text(b.text, style = body, modifier = Modifier.readAlong(active))
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                FilledTonalButton(onClick = onOpenSite, shape = CircleShape) { Text("Read on $siteName") }
                Text(
                    "Content belongs to $siteName. Unofficial personal reader.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReaderToolbar(
    fontScale: Float,
    onFontScale: (Float) -> Unit,
    narration: NarrationControls,
    onListen: () -> Unit,
    bar: HideOnScrollState,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
) {
    val listening = narration.state.status != NarrationStatus.Idle
    val gap = bottomInset + 14.dp
    val gapPx = with(LocalDensity.current) { gap.toPx() }
    val corner by animateDpAsState(
        targetValue = if (listening) 32.dp else 40.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "toolbarCorner",
    )
    LaunchedEffect(listening) { if (listening) bar.reset() }

    Surface(
        shape = RoundedCornerShape(corner),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shadowElevation = 8.dp,
        modifier = modifier
            .padding(bottom = gap)
            .onSizeChanged { bar.heightPx = it.height + gapPx }
            .graphicsLayer { translationY = if (listening) 0f else bar.hiddenPx },
    ) {
        AnimatedContent(
            targetState = listening,
            transitionSpec = {
                (fadeIn(ExpressiveMotion.effectsFast()) + scaleIn(initialScale = 0.88f, animationSpec = ExpressiveMotion.spatialFast())) togetherWith
                    fadeOut(ExpressiveMotion.effectsFast())
            },
            label = "toolbarMode",
        ) { isListening ->
            if (isListening) PlayerControls(narration)
            else ReadControls(fontScale, onFontScale, onListen)
        }
    }
}

@Composable
private fun ReadControls(fontScale: Float, onChange: (Float) -> Unit, onListen: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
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
            label = "percent",
        ) { pct ->
            Text("$pct%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        TextButton(onClick = { onChange(fontScale + 0.1f) }) { Text("A+") }
        Spacer(
            Modifier.padding(horizontal = 4.dp).width(1.dp).height(24.dp)
                .background(MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.25f)),
        )
        Button(
            onClick = onListen,
            shape = CircleShape,
            contentPadding = PaddingValues(start = 12.dp, end = 18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(6.dp))
            Text("Listen")
        }
    }
}

@Composable
private fun PlayerControls(narration: NarrationControls) {
    val s = narration.state
    val view = LocalView.current
    Column(
        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(onClick = { ExpressiveHaptics.segmentTick(view); narration.onPrevious() }) { SkipIcon(forward = false) }
            PlayPauseButton(
                playing = s.status == NarrationStatus.Playing,
                onClick = {
                    ExpressiveHaptics.toggle(view, s.status != NarrationStatus.Playing)
                    narration.onToggle()
                },
            )
            IconButton(onClick = { ExpressiveHaptics.segmentTick(view); narration.onNext() }) { SkipIcon(forward = true) }
            IconButton(onClick = { ExpressiveHaptics.cardTap(view); narration.onStop() }) {
                Icon(Icons.Default.Close, contentDescription = "Stop listening")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(
                onClick = { ExpressiveHaptics.segmentTick(view); narration.onCycleRate() },
                label = { Text("Speed ${rateLabel(s.rate)}") },
                shape = CircleShape,
            )
            if (s.voiceLabel.isNotBlank()) {
                AssistChip(
                    onClick = { ExpressiveHaptics.segmentTick(view); narration.onCycleVoice() },
                    label = { Text(s.voiceLabel) },
                    shape = CircleShape,
                )
            }
        }
    }
}

@Composable
private fun PlayPauseButton(playing: Boolean, onClick: () -> Unit) {
    val corner by animateDpAsState(
        targetValue = if (playing) 16.dp else 28.dp,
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
                if (isPlaying) PauseIcon(Modifier.size(28.dp))
                else Icon(Icons.Default.PlayArrow, contentDescription = "Play", modifier = Modifier.size(30.dp))
            }
        }
    }
}

private fun rateLabel(rate: Float): String =
    "%.2f".format(Locale.US, rate).trimEnd('0').trimEnd('.') + "×"
