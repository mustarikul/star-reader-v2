package app.starreader.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.starreader.BuildConfig
import app.starreader.data.AppUpdater
import app.starreader.data.Article
import app.starreader.data.ArticleDetail
import app.starreader.data.BookmarksStore
import app.starreader.data.Category
import app.starreader.data.Dedupe
import app.starreader.data.Gemini
import app.starreader.data.NewsRepository
import app.starreader.data.ReleaseInfo
import app.starreader.data.Section
import app.starreader.data.Sources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.HttpStatusException
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class MainTab { Feed, Discover, Saved }

data class HomeUiState(
    val section: Section = Sources.ALL,
    val articles: List<Article> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    val updatedAt: Long = 0L,
    val error: String? = null,
) {
    val category: Category? get() = Sources.categoryOf(section)
}

sealed interface ReaderState {
    data object Closed : ReaderState
    data class Loading(val article: Article) : ReaderState
    data class Ready(val detail: ArticleDetail) : ReaderState
    data class Error(val article: Article, val message: String) : ReaderState
}

sealed interface SummaryState {
    data object Hidden : SummaryState
    data object NeedKey : SummaryState
    data object Loading : SummaryState
    data class Streaming(val partial: String) : SummaryState
    data class Ready(val text: String) : SummaryState
    data class Error(val message: String) : SummaryState
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val progress: Float) : UpdateState
    data class ReadyToInstall(val release: ReleaseInfo, val file: File) : UpdateState
    data class Error(val message: String) : UpdateState
}

val ReaderState.url: String?
    get() = when (this) {
        ReaderState.Closed -> null
        is ReaderState.Loading -> article.url
        is ReaderState.Ready -> detail.url
        is ReaderState.Error -> article.url
    }

class NewsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = NewsRepository(app)
    private val bookmarksStore = BookmarksStore(app)
    private val prefs = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    private val _tab = MutableStateFlow(MainTab.Feed)
    val tab: StateFlow<MainTab> = _tab.asStateFlow()

    private val _home = MutableStateFlow(HomeUiState())
    val home: StateFlow<HomeUiState> = _home.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<Article>>(bookmarksStore.load())
    val bookmarks: StateFlow<List<Article>> = _bookmarks.asStateFlow()

    private val _reader = MutableStateFlow<ReaderState>(ReaderState.Closed)
    val reader: StateFlow<ReaderState> = _reader.asStateFlow()

    private val _fontScale = MutableStateFlow(prefs.getFloat("font_scale", 1f))
    val fontScale: StateFlow<Float> = _fontScale.asStateFlow()

    private val _darkOverride = MutableStateFlow<Boolean?>(
        when (prefs.getString("theme", "system")) {
            "dark" -> true
            "light" -> false
            else -> null
        },
    )
    val darkOverride: StateFlow<Boolean?> = _darkOverride.asStateFlow()

    private val _amoled = MutableStateFlow(prefs.getBoolean("amoled", false))
    val amoled: StateFlow<Boolean> = _amoled.asStateFlow()

    /** Default to Editorial Crimson palette matching the design; wallpaper colors are opt-in. */
    private val _useWallpaperColor = MutableStateFlow(prefs.getBoolean("use_wallpaper_color", false))
    val useWallpaperColor: StateFlow<Boolean> = _useWallpaperColor.asStateFlow()

    private val _settingsOpen = MutableStateFlow(false)
    val settingsOpen: StateFlow<Boolean> = _settingsOpen.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    private val narrator = Narrator(app, prefs)
    val narration: StateFlow<NarrationState> = narrator.state

    private val _ttsEngine = MutableStateFlow(narrator.state.value.engine)
    val ttsEngine: StateFlow<String> = _ttsEngine.asStateFlow()

    private val _audioCacheBytes = MutableStateFlow(0L)
    val audioCacheBytes: StateFlow<Long> = _audioCacheBytes.asStateFlow()

    private val _summary = MutableStateFlow<SummaryState>(SummaryState.Hidden)
    val summary: StateFlow<SummaryState> = _summary.asStateFlow()
    private val _summarySheetOpen = MutableStateFlow(false)
    val summarySheetOpen: StateFlow<Boolean> = _summarySheetOpen.asStateFlow()
    private var summaryJob: Job? = null
    private var summaryFor: ArticleDetail? = null

    private var homeJob: Job? = null
    private var moreJob: Job? = null
    private var readerJob: Job? = null
    private var prefetchJob: Job? = null
    private var updateJob: Job? = null
    private var page = 0

    init {
        val last = prefs.getString("source", "all") ?: "all"
        val initial = when (last) {
            Sources.ALL.source -> Sources.ALL
            else -> Sources.byId(last)?.home ?: Sources.ALL
        }
        select(initial)
        maybeAutoCheckUpdate()
    }

    // ---------- Navigation & appearance ----------

    fun setTab(next: MainTab) {
        _tab.value = next
    }

    fun setSettingsOpen(open: Boolean) {
        _settingsOpen.value = open
        if (open) refreshAudioCacheSize()
    }

    fun setDark(dark: Boolean?) {
        _darkOverride.value = dark
        val value = when (dark) {
            true -> "dark"
            false -> "light"
            null -> "system"
        }
        prefs.edit().putString("theme", value).apply()
    }

    fun setAmoled(enabled: Boolean) {
        _amoled.value = enabled
        prefs.edit().putBoolean("amoled", enabled).apply()
    }

    fun setUseWallpaperColor(enabled: Boolean) {
        _useWallpaperColor.value = enabled
        prefs.edit().putBoolean("use_wallpaper_color", enabled).apply()
    }

    // ---------- Bookmarks ----------

    fun toggleBookmark(article: Article) {
        _bookmarks.value = bookmarksStore.toggle(article)
    }

    fun removeBookmark(url: String) {
        _bookmarks.value = bookmarksStore.remove(url)
    }

    fun clearBookmarks() {
        _bookmarks.value = bookmarksStore.clear()
    }

    // ---------- In-app GitHub Releases updater ----------

    private fun maybeAutoCheckUpdate() {
        val last = prefs.getLong("update_check_at", 0L)
        if (System.currentTimeMillis() - last < 6 * 3_600_000L) return
        checkForUpdates(silent = true)
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_updateState.value is UpdateState.Downloading) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            if (!silent) _updateState.value = UpdateState.Checking
            try {
                val release = AppUpdater.checkLatest()
                prefs.edit().putLong("update_check_at", System.currentTimeMillis()).apply()
                _updateState.value = when {
                    release != null -> UpdateState.Available(release)
                    silent -> UpdateState.Idle
                    else -> UpdateState.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!silent) {
                    _updateState.value = UpdateState.Error(e.message ?: "Couldn't check GitHub Releases.")
                }
            }
        }
    }

    fun downloadAndInstallUpdate(release: ReleaseInfo) {
        if (_updateState.value is UpdateState.Downloading) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _updateState.value = UpdateState.Downloading(release, 0f)
            try {
                val file = AppUpdater.downloadApk(getApplication(), release) { pct ->
                    _updateState.value = UpdateState.Downloading(release, pct)
                }
                _updateState.value = UpdateState.ReadyToInstall(release, file)
                AppUpdater.installApk(getApplication(), file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _updateState.value = UpdateState.Error(e.message ?: "Download failed.")
            }
        }
    }

    fun installDownloadedApk(file: File) {
        AppUpdater.installApk(getApplication(), file)
    }

    fun currentVersionLabel(): String = "v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
    fun githubRepo(): String = BuildConfig.GITHUB_REPO

    // ---------- Home ----------

    fun selectSource(id: String) {
        val target = if (id == Sources.ALL.source) Sources.ALL else Sources.byId(id)?.home ?: return
        prefs.edit().putString("source", id).apply()
        if (_home.value.section != target) select(target)
    }

    fun selectFromDiscover(section: Section) {
        prefs.edit().putString("source", section.source).apply()
        _tab.value = MainTab.Feed
        select(section)
    }

    fun select(section: Section) {
        homeJob?.cancel()
        moreJob?.cancel()
        _home.value = HomeUiState(section = section, loading = true)
        homeJob = viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) { repo.cached(section) }
            if (cached != null && cached.articles.isNotEmpty()) {
                page = (cached.pages - 1).coerceAtLeast(0)
                _home.update {
                    it.copy(
                        articles = cached.articles,
                        loading = false,
                        endReached = section.source == Sources.ALL.source,
                        updatedAt = cached.timestamp,
                    )
                }
            } else {
                page = 0
                load(section)
            }
        }
    }

    fun refresh() {
        homeJob?.cancel()
        moreJob?.cancel()
        homeJob = viewModelScope.launch { load(_home.value.section) }
    }

    fun loadMore() {
        val s = _home.value
        if (s.section.source == Sources.ALL.source) return
        if (s.loading || s.refreshing || s.loadingMore || s.endReached || s.articles.isEmpty()) return
        val section = s.section
        val next = page + 1
        moreJob = viewModelScope.launch {
            _home.update { it.copy(loadingMore = true) }
            try {
                val list = repo.more(section, next)
                if (_home.value.section != section) return@launch
                val fresh = Dedupe.filterNew(_home.value.articles, list)
                page = next
                _home.update {
                    it.copy(articles = it.articles + fresh, loadingMore = false, endReached = fresh.isEmpty())
                }
                val now = _home.value
                withContext(Dispatchers.IO) {
                    repo.saveProgress(
                        section,
                        now.articles,
                        next + 1,
                        if (now.updatedAt > 0L) now.updatedAt else System.currentTimeMillis(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _home.update { it.copy(loadingMore = false, error = friendly(e)) }
            }
        }
    }

    fun errorShown() = _home.update { it.copy(error = null) }

    private suspend fun load(section: Section) {
        _home.update { it.copy(refreshing = it.articles.isNotEmpty(), error = null) }
        try {
            val list = repo.refresh(section)
            if (list.isEmpty() && _home.value.articles.isEmpty()) {
                _home.update { it.copy(loading = false, refreshing = false, error = "No stories found in this section.") }
            } else {
                page = 0
                _home.update {
                    it.copy(
                        articles = list.ifEmpty { it.articles },
                        loading = false,
                        refreshing = false,
                        endReached = section.source == Sources.ALL.source,
                        updatedAt = if (list.isEmpty()) it.updatedAt else System.currentTimeMillis(),
                    )
                }
                prefetch(list)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _home.update { it.copy(loading = false, refreshing = false, error = friendly(e)) }
        }
    }

    private fun prefetch(list: List<Article>) {
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(Dispatchers.IO) { repo.prefetch(list) }
    }

    // ---------- Reader ----------

    fun openArticle(article: Article) = open(article)

    fun openUrl(url: String) {
        val clean = Sources.normalize(url) ?: return
        val source = Sources.sourceOfUrl(clean)?.id.orEmpty()
        val known = _home.value.articles.firstOrNull { it.url == clean }
            ?: _bookmarks.value.firstOrNull { it.url == clean }
        open(known ?: Article(clean, "", null, "", source))
    }

    fun retryArticle() {
        val a = when (val s = _reader.value) {
            is ReaderState.Error -> s.article
            is ReaderState.Loading -> s.article
            else -> return
        }
        open(a)
    }

    fun closeArticle() {
        readerJob?.cancel()
        summaryJob?.cancel()
        summaryFor = null
        _summarySheetOpen.value = false
        _summary.value = SummaryState.Hidden
        narrator.stop()
        _reader.value = ReaderState.Closed
    }

    // ---------- Listening ----------

    fun listen() = narrator.play()
    fun toggleNarration() = narrator.toggle()
    fun nextNarration() = narrator.next()
    fun previousNarration() = narrator.previous()
    fun stopNarration() = narrator.stop()
    fun cycleNarrationRate() = narrator.cycleRate()
    fun cycleNarrationVoice() = narrator.cycleVoice()
    fun refreshNarrationMedia() = narrator.refreshMediaControl()
    fun dismissNarrationNotice() = narrator.dismissNotice()

    fun setTtsEngine(engine: String) {
        narrator.setEngine(engine)
        _ttsEngine.value = narrator.state.value.engine
    }

    fun refreshAudioCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            _audioCacheBytes.value = narrator.audioCacheBytes()
        }
    }

    fun clearAudioCache() {
        viewModelScope.launch(Dispatchers.IO) {
            _audioCacheBytes.value = narrator.clearAudioCache()
        }
    }

    override fun onCleared() {
        narrator.shutdown()
        super.onCleared()
    }

    // ---------- AI summary (Gemini) ----------

    private fun geminiModel(): String = Gemini.DEFAULT_MODEL

    fun summarize(detail: ArticleDetail, force: Boolean = false) {
        val isSameArticle = summaryFor?.url == detail.url
        val current = _summary.value
        if (!force && isSameArticle) {
            when (current) {
                is SummaryState.Ready,
                is SummaryState.Streaming,
                is SummaryState.Error,
                -> {
                    _summarySheetOpen.value = true
                    return
                }
                SummaryState.Loading -> {
                    _summarySheetOpen.value = true
                    return
                }
                else -> Unit
            }
        }

        summaryFor = detail
        summaryJob?.cancel()
        summaryJob = viewModelScope.launch {
            if (!force) {
                val saved = withContext(Dispatchers.IO) { repo.cachedSummary(detail.url) }
                if (saved != null) {
                    _summary.value = SummaryState.Ready(saved)
                    _summarySheetOpen.value = true
                    return@launch
                }
            }
            val key = prefs.getString("gemini_key", "").orEmpty().trim()
            if (key.isBlank()) {
                _summarySheetOpen.value = false
                _summary.value = SummaryState.NeedKey
                return@launch
            }
            _summary.value = SummaryState.Loading
            _summarySheetOpen.value = true
            try {
                val text = Gemini.summarize(
                    apiKey = key,
                    model = geminiModel(),
                    title = detail.title,
                    blocks = detail.blocks,
                    onPartial = { partial ->
                        _summary.value = SummaryState.Streaming(partial)
                    },
                )
                withContext(Dispatchers.IO) { repo.saveSummary(detail.url, text) }
                _summary.value = SummaryState.Ready(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _summary.value = SummaryState.Error(
                    if (e is UnknownHostException || e is ConnectException || e is SocketTimeoutException) {
                        "No connection. Check your internet and try again."
                    } else {
                        e.message ?: "Couldn\u2019t get a summary right now."
                    },
                )
            }
        }
    }

    fun openSummarySheet() {
        when (_summary.value) {
            is SummaryState.Ready,
            is SummaryState.Streaming,
            SummaryState.Loading,
            is SummaryState.Error,
            -> _summarySheetOpen.value = true
            else -> Unit
        }
    }

    fun saveGeminiKey(key: String) {
        val cleaned = key.trim()
        if (cleaned.isEmpty()) return
        // Flush synchronously with commit() so the key is guaranteed written to disk before any app update/close.
        prefs.edit()
            .putString("gemini_key", cleaned)
            .remove("gemini_model")
            .commit()
        narrator.onApiKeyChanged()
        val detail = summaryFor
        if (detail != null && _reader.value !is ReaderState.Closed) {
            summarize(detail, force = true)
        } else {
            _summarySheetOpen.value = false
            _summary.value = SummaryState.Hidden
        }
    }

    fun changeGeminiKey() {
        _summarySheetOpen.value = false
        _summary.value = SummaryState.NeedKey
    }

    fun hasGeminiKey(): Boolean = prefs.getString("gemini_key", "").orEmpty().trim().isNotBlank()

    fun dismissSummary() {
        _summarySheetOpen.value = false
        if (_summary.value is SummaryState.NeedKey) {
            _summary.value = SummaryState.Hidden
        }
    }

    private fun open(article: Article) {
        readerJob?.cancel()
        _reader.value = ReaderState.Loading(article)
        readerJob = viewModelScope.launch {
            try {
                val d = repo.article(article.url)
                val detail = d.copy(
                    imageUrl = d.imageUrl ?: article.imageUrl,
                    title = d.title.ifBlank { article.title },
                )
                narrator.load(detail)
                _reader.value = ReaderState.Ready(detail)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _reader.value = ReaderState.Error(article, friendly(e))
            }
        }
    }

    fun setFontScale(value: Float) {
        val v = value.coerceIn(0.8f, 1.6f)
        _fontScale.value = v
        prefs.edit().putFloat("font_scale", v).apply()
    }

    private fun friendly(e: Exception): String = when (e) {
        is SocketTimeoutException -> "The site took too long to respond. Try again."
        is UnknownHostException, is ConnectException ->
            "No connection. Check your internet and try again."
        is HttpStatusException -> "The site returned an error (${e.statusCode})."
        is IOException -> e.message ?: "Couldn't load this right now."
        else -> "Something went wrong. Try again."
    }
}
