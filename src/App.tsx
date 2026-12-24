import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Moon, RefreshCw, Smartphone, Sun } from 'lucide-react';
import {
  ALL_SECTION,
  sectionKey,
  sourceById,
  type Article,
  type ArticleDetail,
  type Section,
} from './data/sources';
import { DiscoverView } from './components/DiscoverView';
import { FloatingNavDock, type MainTab } from './components/FloatingNavDock';
import { HomeFeedView } from './components/HomeFeedView';
import { ReaderView } from './components/ReaderView';
import { SavedView } from './components/SavedView';
import {
  SettingsSheet,
  type ReleasePayload,
  type ThemeMode,
  type TtsEngineMode,
} from './components/SettingsSheet';
import { WidgetPreviews } from './components/WidgetPreviews';
import { clearTtsCache, getTtsCacheBytes } from './utils/ttsCache';

interface CachedFeed {
  articles: Article[];
  updatedAt: number;
  page: number;
  endReached: boolean;
  warning: string | null;
}

const THEME_KEY = 'starreader_theme_mode';
const AMOLED_KEY = 'starreader_amoled';
const FONT_SCALE_KEY = 'starreader_font_scale';
const BOOKMARKS_KEY = 'starreader_bookmarks';
const TTS_ENGINE_KEY = 'starreader_tts_engine';
const CACHE_PREFIX = 'starreader_feed_v2_';

function readCachedFeed(key: string): CachedFeed | null {
  try {
    const raw = localStorage.getItem(CACHE_PREFIX + key);
    return raw ? (JSON.parse(raw) as CachedFeed) : null;
  } catch {
    return null;
  }
}

function writeCachedFeed(key: string, data: CachedFeed) {
  try {
    localStorage.setItem(CACHE_PREFIX + key, JSON.stringify(data));
  } catch {
    // Ignore quota errors
  }
}

function readBookmarks(): Article[] {
  try {
    const raw = localStorage.getItem(BOOKMARKS_KEY);
    return raw ? (JSON.parse(raw) as Article[]) : [];
  } catch {
    return [];
  }
}

function dedupeAppend(existing: Article[], incoming: Article[]): Article[] {
  const seen = new Set(existing.map((a) => a.url));
  const out = [...existing];
  for (const a of incoming) {
    if (!seen.has(a.url)) {
      seen.add(a.url);
      out.push(a);
    }
  }
  return out;
}

export default function App() {
  const [themeMode, setThemeMode] = useState<ThemeMode>(() => {
    try {
      const saved = localStorage.getItem(THEME_KEY);
      if (saved === 'dark' || saved === 'light' || saved === 'system') return saved;
    } catch {
      // Ignore
    }
    return 'system';
  });

  const [systemDark, setSystemDark] = useState<boolean>(() => {
    try {
      return window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false;
    } catch {
      return false;
    }
  });

  const [amoled, setAmoled] = useState<boolean>(() => {
    try {
      return localStorage.getItem(AMOLED_KEY) === '1';
    } catch {
      return false;
    }
  });

  const [fontScale, setFontScale] = useState<number>(() => {
    try {
      const saved = Number(localStorage.getItem(FONT_SCALE_KEY));
      return saved >= 0.8 && saved <= 1.6 ? saved : 1;
    } catch {
      return 1;
    }
  });

  const [bookmarks, setBookmarks] = useState<Article[]>(readBookmarks);
  const [ttsEngine, setTtsEngine] = useState<TtsEngineMode>(() => {
    try {
      return localStorage.getItem(TTS_ENGINE_KEY) === 'local' ? 'local' : 'gemini';
    } catch {
      return 'gemini';
    }
  });
  const [audioCacheBytes, setAudioCacheBytes] = useState<number>(0);
  const [desktopView, setDesktopView] = useState<'preview' | 'widgets'>('preview');
  const [tab, setTab] = useState<MainTab>('feed');
  const [settingsOpen, setSettingsOpen] = useState(false);

  const updateTtsEngine = useCallback((next: TtsEngineMode) => {
    setTtsEngine(next);
    try {
      localStorage.setItem(TTS_ENGINE_KEY, next);
    } catch {
      // Ignore
    }
  }, []);

  const refreshAudioCacheSize = useCallback(() => {
    getTtsCacheBytes().then(setAudioCacheBytes).catch(() => {});
  }, []);

  const handleClearAudioCache = useCallback(() => {
    clearTtsCache().then(() => setAudioCacheBytes(0)).catch(() => {});
  }, []);

  const [section, setSection] = useState<Section>(ALL_SECTION);
  const [articles, setArticles] = useState<Article[]>([]);
  const [updatedAt, setUpdatedAt] = useState<number>(0);
  const [page, setPage] = useState<number>(0);
  const [endReached, setEndReached] = useState<boolean>(false);
  const [loading, setLoading] = useState<boolean>(true);
  const [refreshing, setRefreshing] = useState<boolean>(false);
  const [loadingMore, setLoadingMore] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);
  const [warning, setWarning] = useState<string | null>(null);

  const [widgetArticles, setWidgetArticles] = useState<Article[]>([]);
  const [widgetUpdatedAt, setWidgetUpdatedAt] = useState<number>(0);

  const [selectedArticle, setSelectedArticle] = useState<Article | null>(null);
  const [articleDetail, setArticleDetail] = useState<ArticleDetail | null>(null);
  const [articleLoading, setArticleLoading] = useState<boolean>(false);
  const [articleError, setArticleError] = useState<string | null>(null);

  // Live GitHub Releases updater state
  const [updateLoading, setUpdateLoading] = useState(false);
  const [updateRelease, setUpdateRelease] = useState<ReleasePayload | null>(null);
  const [updateChecked, setUpdateChecked] = useState(false);
  const [updateError, setUpdateError] = useState<string | null>(null);

  const requestSeqRef = useRef(0);
  const isDark = themeMode === 'dark' || (themeMode === 'system' && systemDark);
  const savedUrls = useMemo(() => new Set(bookmarks.map((b) => b.url)), [bookmarks]);

  useEffect(() => {
    const mq = window.matchMedia?.('(prefers-color-scheme: dark)');
    if (!mq) return;
    const onChange = (e: MediaQueryListEvent) => setSystemDark(e.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  useEffect(() => {
    const root = document.documentElement;
    root.classList.toggle('dark', isDark);
    root.classList.toggle('amoled', isDark && amoled);
    try {
      localStorage.setItem(THEME_KEY, themeMode);
      localStorage.setItem(AMOLED_KEY, amoled ? '1' : '0');
    } catch {
      // Ignore
    }
  }, [isDark, amoled, themeMode]);

  useEffect(() => {
    try {
      localStorage.setItem(FONT_SCALE_KEY, String(fontScale));
    } catch {
      // Ignore
    }
  }, [fontScale]);

  useEffect(() => {
    try {
      localStorage.setItem(BOOKMARKS_KEY, JSON.stringify(bookmarks));
    } catch {
      // Ignore
    }
  }, [bookmarks]);

  const checkUpdates = useCallback(async () => {
    setUpdateLoading(true);
    setUpdateError(null);
    try {
      const res = await fetch('/api/releases/latest');
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || 'Could not check GitHub Releases.');
      setUpdateRelease(data.release ?? null);
      setUpdateChecked(true);
    } catch (err) {
      setUpdateError(err instanceof Error ? err.message : 'Could not check GitHub Releases.');
    } finally {
      setUpdateLoading(false);
    }
  }, []);

  const loadFeed = useCallback(
    async (target: Section, opts?: { force?: boolean; append?: boolean; targetPage?: number }) => {
      const force = opts?.force ?? false;
      const append = opts?.append ?? false;
      const nextPage = opts?.targetPage ?? 0;
      const key = sectionKey(target);
      const seq = ++requestSeqRef.current;

      if (!append) {
        const cached = readCachedFeed(key);
        if (cached && cached.articles.length > 0) {
          setArticles(cached.articles);
          setUpdatedAt(cached.updatedAt);
          setPage(cached.page);
          setEndReached(cached.endReached);
          setWarning(cached.warning);
          if (target.source === 'all') {
            setWidgetArticles(cached.articles);
            setWidgetUpdatedAt(cached.updatedAt);
          }
          if (!force && Date.now() - cached.updatedAt < 5 * 60_000) {
            setLoading(false);
            setRefreshing(false);
            setError(null);
            return;
          }
          setLoading(false);
          setRefreshing(true);
        } else {
          setArticles([]);
          setUpdatedAt(0);
          setPage(0);
          setEndReached(false);
          setWarning(null);
          setLoading(true);
          setRefreshing(false);
        }
        setError(null);
      } else {
        setLoadingMore(true);
      }

      try {
        const params = new URLSearchParams({
          source: target.source,
          path: target.path,
          page: String(nextPage),
          ...(force ? { force: '1' } : {}),
        });
        const res = await fetch(`/api/feed?${params.toString()}`);
        const data = await res.json();
        if (seq !== requestSeqRef.current) return;

        if (!res.ok) throw new Error(data.error || 'Could not load headlines.');

        const incoming = Array.isArray(data.articles) ? (data.articles as Article[]) : [];
        const ts = typeof data.updatedAt === 'number' ? data.updatedAt : Date.now();
        const warn = typeof data.warning === 'string' && data.warning ? data.warning : null;

        if (append) {
          setArticles((prev) => {
            const merged = dedupeAppend(prev, incoming);
            const reached = incoming.length === 0 || merged.length === prev.length;
            setEndReached(reached);
            setPage(nextPage);
            writeCachedFeed(key, {
              articles: merged,
              updatedAt: ts,
              page: nextPage,
              endReached: reached,
              warning: warn,
            });
            return merged;
          });
        } else {
          const reached = target.source === 'all' || incoming.length === 0;
          setArticles(incoming);
          setUpdatedAt(ts);
          setPage(0);
          setEndReached(reached);
          setWarning(warn);
          writeCachedFeed(key, {
            articles: incoming,
            updatedAt: ts,
            page: 0,
            endReached: reached,
            warning: warn,
          });
          if (target.source === 'all') {
            setWidgetArticles(incoming);
            setWidgetUpdatedAt(ts);
          }
        }
        setError(null);
      } catch (err) {
        if (seq !== requestSeqRef.current) return;
        setError(err instanceof Error ? err.message : 'Could not load headlines.');
      } finally {
        if (seq === requestSeqRef.current) {
          setLoading(false);
          setRefreshing(false);
          setLoadingMore(false);
        }
      }
    },
    [],
  );

  useEffect(() => {
    loadFeed(section);
  }, [section, loadFeed]);

  const toggleBookmark = useCallback((article: Article) => {
    setBookmarks((prev) => {
      const exists = prev.some((b) => b.url === article.url);
      if (exists) return prev.filter((b) => b.url !== article.url);
      return [article, ...prev];
    });
  }, []);

  const handleSelectSource = (sourceId: string) => {
    setSelectedArticle(null);
    if (sourceId === 'all') setSection(ALL_SECTION);
    else {
      const src = sourceById(sourceId);
      if (src) setSection(src.home);
    }
  };

  const handleSelectFromDiscover = (next: Section) => {
    setSelectedArticle(null);
    setTab('feed');
    setSection(next);
  };

  const loadArticle = useCallback(async (article: Article) => {
    setSelectedArticle(article);
    setArticleDetail(null);
    setArticleError(null);
    setArticleLoading(true);
    setDesktopView('preview');
    try {
      const res = await fetch(`/api/article?url=${encodeURIComponent(article.url)}`);
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || "Couldn't read the article.");
      setArticleDetail(data.detail as ArticleDetail);
    } catch (err) {
      setArticleError(err instanceof Error ? err.message : "Couldn't read the article.");
    } finally {
      setArticleLoading(false);
    }
  }, []);

  const phoneBody = (
    <div className="relative h-full w-full overflow-hidden">
      {selectedArticle ? (
        <ReaderView
          article={selectedArticle}
          detail={articleDetail}
          isBookmarked={savedUrls.has(selectedArticle.url)}
          isDark={isDark}
          amoled={amoled}
          loading={articleLoading}
          error={articleError}
          fontScale={fontScale}
          ttsEngine={ttsEngine}
          onTtsEngineChange={updateTtsEngine}
          onFontScale={setFontScale}
          onToggleBookmark={toggleBookmark}
          onBack={() => setSelectedArticle(null)}
          onRetry={() => loadArticle(selectedArticle)}
        />
      ) : (
        <>
          {tab === 'feed' && (
            <HomeFeedView
              section={section}
              articles={articles}
              savedUrls={savedUrls}
              loading={loading}
              refreshing={refreshing}
              loadingMore={loadingMore}
              endReached={endReached}
              error={error}
              warning={warning}
              updatedAt={updatedAt}
              isDark={isDark}
              updateBannerTag={updateRelease?.tagName ?? null}
              onOpenUpdates={() => setSettingsOpen(true)}
              onToggleTheme={() => setThemeMode(isDark ? 'light' : 'dark')}
              onSelectSource={handleSelectSource}
              onSelectSection={(next) => {
                setSelectedArticle(null);
                setSection(next);
              }}
              onToggleBookmark={toggleBookmark}
              onRefresh={() => loadFeed(section, { force: true })}
              onLoadMore={() => {
                if (loadingMore || endReached || loading || section.source === 'all') return;
                loadFeed(section, { append: true, targetPage: page + 1 });
              }}
              onOpenArticle={loadArticle}
            />
          )}

          {tab === 'discover' && <DiscoverView onSelectSection={handleSelectFromDiscover} />}

          {tab === 'saved' && (
            <SavedView
              bookmarks={bookmarks}
              onOpen={loadArticle}
              onRemove={(url) => setBookmarks((prev) => prev.filter((b) => b.url !== url))}
              onClearAll={() => setBookmarks([])}
            />
          )}

          <FloatingNavDock
            activeTab={tab}
            savedCount={bookmarks.length}
            hasUpdate={Boolean(updateRelease)}
            onSelect={setTab}
            onOpenSettings={() => {
              setSettingsOpen(true);
              refreshAudioCacheSize();
              if (!updateChecked) checkUpdates();
            }}
          />
        </>
      )}

      <SettingsSheet
        open={settingsOpen}
        themeMode={themeMode}
        amoled={amoled}
        fontScale={fontScale}
        ttsEngine={ttsEngine}
        audioCacheBytes={audioCacheBytes}
        updateLoading={updateLoading}
        updateRelease={updateRelease}
        updateChecked={updateChecked}
        updateError={updateError}
        onDismiss={() => setSettingsOpen(false)}
        onThemeMode={setThemeMode}
        onAmoled={setAmoled}
        onFontScale={setFontScale}
        onTtsEngine={updateTtsEngine}
        onClearAudioCache={handleClearAudioCache}
        onCheckUpdate={checkUpdates}
      />
    </div>
  );

  const displayedWidgetArticles = widgetArticles.length > 0 ? widgetArticles : articles;
  const displayedWidgetUpdatedAt = widgetArticles.length > 0 ? widgetUpdatedAt : updatedAt;

  return (
    <div className="min-h-screen bg-[var(--sr-canvas)] text-[var(--sr-on-surface)]">
      {/* Mobile full-screen experience */}
      <div className="h-[100dvh] w-full lg:hidden">{phoneBody}</div>

      {/* Desktop 2-column showcase */}
      <div className="hidden min-h-screen flex-col lg:flex">
        <header className="sticky top-0 z-30 flex items-center justify-between gap-8 border-b border-[var(--sr-outline-variant)]/70 bg-[var(--sr-surface)]/90 px-8 py-4 backdrop-blur-md">
          <button
            type="button"
            onClick={() => {
              setDesktopView('preview');
              setSelectedArticle(null);
              setTab('feed');
            }}
            className="font-editorial text-xl font-bold tracking-tight whitespace-nowrap shrink-0"
          >
            Star Reader
          </button>

          <nav className="flex items-center gap-8 text-sm font-medium">
            <button
              type="button"
              onClick={() => setDesktopView('preview')}
              className={`whitespace-nowrap shrink-0 pb-0.5 transition-colors ${
                desktopView === 'preview'
                  ? 'border-b-2 border-[var(--sr-primary)] font-semibold text-[var(--sr-on-surface)]'
                  : 'text-[var(--sr-on-surface-variant)] hover:text-[var(--sr-on-surface)]'
              }`}
            >
              App preview
            </button>
            <button
              type="button"
              onClick={() => setDesktopView('widgets')}
              className={`whitespace-nowrap shrink-0 pb-0.5 transition-colors ${
                desktopView === 'widgets'
                  ? 'border-b-2 border-[var(--sr-primary)] font-semibold text-[var(--sr-on-surface)]'
                  : 'text-[var(--sr-on-surface-variant)] hover:text-[var(--sr-on-surface)]'
              }`}
            >
              Widgets
            </button>
          </nav>

          <button
            type="button"
            onClick={() => setThemeMode(isDark ? 'light' : 'dark')}
            className="inline-flex items-center gap-2 rounded-full bg-[var(--sr-primary)] px-4 py-2 text-xs font-semibold text-[var(--sr-on-primary)] whitespace-nowrap shrink-0 hover:opacity-95"
          >
            {isDark ? <Sun className="h-3.5 w-3.5" /> : <Moon className="h-3.5 w-3.5" />}
            {isDark ? 'Light theme' : 'Dark theme'}
          </button>
        </header>

        <main className="mx-auto flex w-full max-w-[1200px] flex-1 items-start gap-12 px-8 py-10">
          {desktopView === 'preview' ? (
            <>
              <div className="shrink-0">
                <div
                  className="relative h-[915px] w-[412px] overflow-hidden rounded-[46px] bg-[var(--sr-surface)] shadow-[0_28px_78px_-22px_rgba(35,25,25,0.32)] ring-[11px] ring-[#1a1616] dark:shadow-[0_28px_78px_-22px_rgba(0,0,0,0.88)] dark:ring-[#2b2626]"
                  aria-label="Pixel 8a preview (412 by 915 dp)"
                >
                  <div className="relative flex h-9 items-center justify-between bg-[var(--sr-surface)] px-6 pt-1 text-[12px] font-semibold text-[var(--sr-on-surface)]/85">
                    <span className="tabular-nums">3:19</span>
                    <div
                      className="absolute left-1/2 top-2.5 h-[14px] w-[14px] -translate-x-1/2 rounded-full bg-[#0e0c0c] ring-1 ring-white/10"
                      aria-hidden="true"
                    />
                    <span className="tabular-nums tracking-tight">LTE · 92%</span>
                  </div>
                  <div className="h-[calc(100%-56px)]">{phoneBody}</div>
                  <div className="flex h-5 items-center justify-center bg-[var(--sr-surface)]">
                    <div className="h-[4px] w-[108px] rounded-full bg-[var(--sr-on-surface)]/30" />
                  </div>
                </div>
              </div>

              <div className="min-w-0 flex-1 space-y-8 pt-2">
                <div className="space-y-2.5">
                  <div className="flex items-center gap-2 text-xs font-semibold text-[var(--sr-primary)]">
                    <Smartphone className="h-3.5 w-3.5" />
                    <span>Material 3 Expressive · Pixel 8a (412 × 915 dp)</span>
                  </div>
                  <h2 className="font-editorial text-4xl font-bold tracking-tight text-balance">
                    Reimagined from the ground up
                  </h2>
                  <p className="max-w-xl text-[15px] leading-relaxed text-[var(--sr-on-surface-variant)]">
                    Overhauled with connected segmented controls, grouped story stacks, a floating
                    navigation dock, Discover desk browser, offline Saved bookmarks, animated wavy
                    reading progress, pure-black OLED mode, tactile haptics, and in-app GitHub Release
                    updates.
                  </p>
                </div>

                <div className="flex flex-wrap items-center gap-x-6 gap-y-2 border-y border-[var(--sr-outline-variant)]/70 py-3.5 text-sm text-[var(--sr-on-surface-variant)]">
                  <span>
                    <strong className="font-semibold text-[var(--sr-on-surface)] tabular-nums">
                      {articles.length}
                    </strong>{' '}
                    live stories
                  </span>
                  <span aria-hidden="true">·</span>
                  <span>
                    <strong className="font-semibold text-[var(--sr-on-surface)] tabular-nums">
                      {bookmarks.length}
                    </strong>{' '}
                    saved
                  </span>
                  <span aria-hidden="true">·</span>
                  <button
                    type="button"
                    onClick={() => {
                      setSettingsOpen(true);
                      checkUpdates();
                    }}
                    className="font-semibold text-[var(--sr-primary)] hover:underline"
                  >
                    Check releases
                  </button>
                  <span aria-hidden="true">·</span>
                  <button
                    type="button"
                    onClick={() => loadFeed(section, { force: true })}
                    className="inline-flex items-center gap-1.5 font-semibold text-[var(--sr-primary)] hover:underline"
                  >
                    <RefreshCw className={`h-3.5 w-3.5 ${refreshing ? 'animate-spin' : ''}`} />
                    Refresh
                  </button>
                </div>

                <WidgetPreviews
                  articles={displayedWidgetArticles}
                  updatedAt={displayedWidgetUpdatedAt}
                  loading={loading || refreshing}
                  onRefresh={() => loadFeed(section, { force: true })}
                  onOpenArticle={loadArticle}
                />
              </div>
            </>
          ) : (
            <div className="mx-auto w-full max-w-4xl space-y-8">
              <div className="flex flex-wrap items-end justify-between gap-4">
                <div className="space-y-1.5">
                  <h2 className="font-editorial text-4xl font-bold tracking-tight">Home-screen widgets</h2>
                  <p className="text-[15px] text-[var(--sr-on-surface-variant)]">
                    Both Glance widgets refresh from the merged front page. Select any headline to open it
                    directly in the reader preview.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => loadFeed(section, { force: true })}
                  className="inline-flex items-center gap-2 rounded-full bg-[var(--sr-secondary-container)] px-4 py-2 text-sm font-semibold text-[var(--sr-on-secondary-container)] hover:bg-[var(--sr-surface-highest)]"
                >
                  <RefreshCw className={`h-4 w-4 ${refreshing ? 'animate-spin' : ''}`} />
                  Refresh widgets
                </button>
              </div>

              <div className="grid gap-8 rounded-[36px] bg-gradient-to-br from-[var(--sr-surface-container)] to-[var(--sr-surface-highest)] p-10 md:grid-cols-2">
                <WidgetPreviews
                  articles={displayedWidgetArticles}
                  updatedAt={displayedWidgetUpdatedAt}
                  loading={loading || refreshing}
                  onRefresh={() => loadFeed(section, { force: true })}
                  onOpenArticle={loadArticle}
                />
                <div className="flex flex-col justify-center space-y-4">
                  <h3 className="font-editorial text-2xl font-bold">Signed &amp; self-updating</h3>
                  <p className="text-sm leading-relaxed text-[var(--sr-on-surface-variant)]">
                    Pushing to <span className="font-medium text-[var(--sr-on-surface)]">main</span> runs{' '}
                    <span className="font-medium text-[var(--sr-on-surface)]">release.yml</span>, signs with
                    your persistent keystore secrets, publishes a GitHub Release, and lets the Android app
                    download and install the update seamlessly.
                  </p>
                  <button
                    type="button"
                    onClick={() => setDesktopView('preview')}
                    className="self-start rounded-full bg-[var(--sr-primary)] px-5 py-2.5 text-sm font-semibold text-[var(--sr-on-primary)]"
                  >
                    Back to app preview
                  </button>
                </div>
              </div>
            </div>
          )}
        </main>
      </div>
    </div>
  );
}
