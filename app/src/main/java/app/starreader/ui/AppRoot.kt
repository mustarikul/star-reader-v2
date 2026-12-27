package app.starreader.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppRoot(vm: NewsViewModel, isDark: Boolean) {
    val tab by vm.tab.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val reader by vm.reader.collectAsStateWithLifecycle()
    val fontScale by vm.fontScale.collectAsStateWithLifecycle()
    val darkOverride by vm.darkOverride.collectAsStateWithLifecycle()
    val amoled by vm.amoled.collectAsStateWithLifecycle()
    val useWallpaperColor by vm.useWallpaperColor.collectAsStateWithLifecycle()
    val settingsOpen by vm.settingsOpen.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val narration by vm.narration.collectAsStateWithLifecycle()
    val ttsEngine by vm.ttsEngine.collectAsStateWithLifecycle()
    val audioCacheBytes by vm.audioCacheBytes.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()
    val summarySheetOpen by vm.summarySheetOpen.collectAsStateWithLifecycle()

    val savedUrls = remember(bookmarks) { bookmarks.mapTo(HashSet(bookmarks.size)) { it.url } }
    val updateBannerTag = (updateState as? UpdateState.Available)?.release?.tagName

    var lastReader by remember { mutableStateOf<ReaderState?>(null) }
    SideEffect { if (reader !is ReaderState.Closed) lastReader = reader }

    var dockScrollActive by remember { mutableStateOf(false) }

    val settingsBlur by animateDpAsState(
        targetValue = if (settingsOpen) 10.dp else 0.dp,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "settingsBlur",
    )
    val readerOpen = reader !is ReaderState.Closed

    // Predictive back gesture state: smoothly scales, rounds, and drifts the reader away from the swipe edge.
    val backProgress = remember { Animatable(0f) }
    var backEdgeDir by remember { mutableFloatStateOf(1f) }
    val predictiveCorner by animateDpAsState(
        targetValue = if (readerOpen) (backProgress.value * 40f).dp else 36.dp,
        animationSpec = ExpressiveMotion.dpSpatialFast,
        label = "readerCorner",
    )

    PredictiveBackHandler(enabled = !settingsOpen && readerOpen) { events ->
        try {
            events.collect { event ->
                backEdgeDir = if (event.swipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
                backProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            vm.closeArticle()
            backProgress.snapTo(0f)
        } catch (_: CancellationException) {
            backProgress.animateTo(0f, ExpressiveMotion.spatialFast())
        }
    }
    BackHandler(enabled = !settingsOpen && !readerOpen && tab != MainTab.Feed) { vm.setTab(MainTab.Feed) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        // Entire app canvas blurs smoothly behind the Settings sheet
        Box(
            Modifier
                .fillMaxSize()
                .then(if (settingsBlur > 0.1.dp) Modifier.blur(settingsBlur) else Modifier),
        ) {
            SharedTransitionLayout(Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        (fadeIn(ExpressiveMotion.effectsDefault()) +
                            scaleIn(initialScale = 0.975f, animationSpec = ExpressiveMotion.spatialDefault()) +
                            slideInVertically(ExpressiveMotion.intOffsetSpatial) { it / 28 }) togetherWith
                            fadeOut(ExpressiveMotion.effectsFast())
                    },
                    label = "mainTab",
                ) { currentTab ->
                    when (currentTab) {
                        MainTab.Feed -> HomeScreen(
                            state = home,
                            savedUrls = savedUrls,
                            isDark = isDark,
                            updateBannerTag = updateBannerTag,
                            onOpenUpdates = { vm.setSettingsOpen(true) },
                            onToggleTheme = { vm.setDark(!isDark) },
                            onSelectSource = vm::selectSource,
                            onSelect = vm::select,
                            onToggleBookmark = vm::toggleBookmark,
                            onRefresh = vm::refresh,
                            onOpen = vm::openArticle,
                            onLoadMore = vm::loadMore,
                            onErrorShown = vm::errorShown,
                            onScrollActive = { dockScrollActive = it },
                            sharedScope = this@SharedTransitionLayout,
                            visibilityScope = this,
                        )
                        MainTab.Discover -> DiscoverScreen(onSelectSection = vm::selectFromDiscover)
                        MainTab.Saved -> SavedScreen(
                            bookmarks = bookmarks,
                            onOpen = vm::openArticle,
                            onRemove = vm::removeBookmark,
                            onClearAll = vm::clearBookmarks,
                            onScrollActive = { dockScrollActive = it },
                            sharedScope = this@SharedTransitionLayout,
                            visibilityScope = this,
                        )
                    }
                }

                // Expressive floating navigation dock with scroll-linked shape & scale morph
                AnimatedVisibility(
                    visible = !readerOpen,
                    enter = fadeIn(ExpressiveMotion.effectsDefault()),
                    exit = fadeOut(tween(110)),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    FloatingNavDock(
                        activeTab = tab,
                        savedCount = bookmarks.size,
                        hasUpdate = updateBannerTag != null || updateState is UpdateState.ReadyToInstall,
                        scrollActive = dockScrollActive,
                        onSelect = {
                            dockScrollActive = false
                            vm.setTab(it)
                        },
                        onOpenSettings = { vm.setSettingsOpen(true) },
                    )
                }

                // Expressive immersive reader with predictive back + fast non-blocking exit
                AnimatedVisibility(
                    visible = readerOpen,
                    enter = scaleIn(initialScale = 0.94f, animationSpec = ExpressiveMotion.spatialDefault()) +
                        slideInVertically(ExpressiveMotion.intOffsetSpatial) { it / 16 } +
                        fadeIn(ExpressiveMotion.effectsDefault()),
                    exit = fadeOut(tween(130)),
                ) {
                    val shown = if (readerOpen) reader else lastReader
                    if (shown != null) {
                        val p = backProgress.value
                        Box(Modifier.fillMaxSize()) {
                            // Subtle predictive-back scrim matching the app palette
                            if (p > 0.01f) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = (1f - p) * 0.36f)),
                                )
                            }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val s = 1f - p * 0.14f
                                        scaleX = s
                                        scaleY = s
                                        translationX = backEdgeDir * p * 36.dp.toPx()
                                        translationY = p * 12.dp.toPx()
                                    }
                                    .clip(RoundedCornerShape(predictiveCorner.coerceAtLeast(0.dp))),
                            ) {
                                ReaderScreen(
                                    state = shown,
                                    fontScale = fontScale,
                                    isBookmarked = shown.url in savedUrls,
                                    isDark = isDark,
                                    amoled = amoled,
                                    interactive = readerOpen,
                                    sharedScope = this@SharedTransitionLayout,
                                    visibilityScope = this@AnimatedVisibility,
                                    narration = NarrationControls(
                                        state = narration,
                                        onListen = vm::listen,
                                        onToggle = vm::toggleNarration,
                                        onNext = vm::nextNarration,
                                        onPrevious = vm::previousNarration,
                                        onStop = vm::stopNarration,
                                        onCycleRate = vm::cycleNarrationRate,
                                        onCycleVoice = vm::cycleNarrationVoice,
                                        onRefreshMedia = vm::refreshNarrationMedia,
                                        onDismissNotice = vm::dismissNarrationNotice,
                                        onSwitchToLocal = { vm.setTtsEngine(Narrator.ENGINE_LOCAL) },
                                    ),
                                    summary = SummaryControls(
                                        state = summary,
                                        sheetOpen = summarySheetOpen,
                                        hasGeminiKey = vm.hasGeminiKey(),
                                        onOpen = { vm.summarize(it) },
                                        onOpenSheet = vm::openSummarySheet,
                                        onDismiss = vm::dismissSummary,
                                        onRetry = { vm.summarize(it, force = true) },
                                        onChangeKey = vm::changeGeminiKey,
                                        onSaveKey = vm::saveGeminiKey,
                                    ),
                                    onBack = {
                                        dockScrollActive = false
                                        vm.closeArticle()
                                    },
                                    onToggleBookmark = vm::toggleBookmark,
                                    onFontScale = vm::setFontScale,
                                    onRetry = vm::retryArticle,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Settings rendered above the blurred background layer
        SettingsSheet(
            open = settingsOpen,
            darkOverride = darkOverride,
            amoled = amoled,
            useWallpaperColor = useWallpaperColor,
            fontScale = fontScale,
            currentVersion = vm.currentVersionLabel(),
            githubRepo = vm.githubRepo(),
            hasGeminiKey = vm.hasGeminiKey(),
            ttsEngine = ttsEngine,
            audioCacheBytes = audioCacheBytes,
            updateState = updateState,
            onDismiss = { vm.setSettingsOpen(false) },
            onSetDark = vm::setDark,
            onSetAmoled = vm::setAmoled,
            onSetUseWallpaperColor = vm::setUseWallpaperColor,
            onFontScale = vm::setFontScale,
            onSetTtsEngine = vm::setTtsEngine,
            onClearAudioCache = vm::clearAudioCache,
            onOpenGeminiKey = vm::changeGeminiKey,
            onCheckUpdate = { vm.checkForUpdates(silent = false) },
            onDownloadUpdate = vm::downloadAndInstallUpdate,
            onInstallApk = vm::installDownloadedApk,
        )

        if (!readerOpen && summary is SummaryState.NeedKey) {
            GeminiKeyDialog(
                hasExistingKey = vm.hasGeminiKey(),
                confirmLabel = "Save key",
                onSave = vm::saveGeminiKey,
                onDismiss = vm::dismissSummary,
            )
        }
    }
}
