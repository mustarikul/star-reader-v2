import { useEffect, useRef, useState } from 'react';
import { ArrowUp, Check, Moon, RefreshCw, Sun } from 'lucide-react';
import {
  ALL_SECTION,
  ALL_SOURCES,
  articleTag,
  formatTimeAgo,
  sourceById,
  type Article,
  type Section,
} from '../data/sources';
import { haptics } from '../utils/haptics';
import { BookmarkButton } from './BookmarkButton';
import { LoadingShape } from './LoadingShape';
import { NewsImage } from './NewsImage';

interface HomeFeedViewProps {
  section: Section;
  articles: Article[];
  savedUrls: Set<string>;
  loading: boolean;
  refreshing: boolean;
  loadingMore: boolean;
  endReached: boolean;
  error: string | null;
  warning: string | null;
  updatedAt: number;
  isDark: boolean;
  updateBannerTag: string | null;
  onOpenUpdates: () => void;
  onToggleTheme: () => void;
  onSelectSource: (sourceId: string) => void;
  onSelectSection: (section: Section) => void;
  onToggleBookmark: (article: Article) => void;
  onRefresh: () => void;
  onLoadMore: () => void;
  onOpenArticle: (article: Article) => void;
}

const SOURCE_ITEMS = [
  { id: 'all', label: 'All' },
  ...ALL_SOURCES.map((s) => ({ id: s.id, label: s.shortName })),
];

function groupedRadius(index: number, count: number): string {
  if (count <= 1) return 'rounded-[28px]';
  if (index === 0) return 'rounded-t-[28px] rounded-b-[10px]';
  if (index === count - 1) return 'rounded-t-[10px] rounded-b-[28px]';
  return 'rounded-[10px]';
}

export function HomeFeedView({
  section,
  articles,
  savedUrls,
  loading,
  refreshing,
  loadingMore,
  endReached,
  error,
  warning,
  updatedAt,
  isDark,
  updateBannerTag,
  onOpenUpdates,
  onToggleTheme,
  onSelectSource,
  onSelectSection,
  onToggleBookmark,
  onRefresh,
  onLoadMore,
  onOpenArticle,
}: HomeFeedViewProps) {
  const scrollRef = useRef<HTMLDivElement>(null);
  const [scrolled, setScrolled] = useState(false);
  const [showToTop, setShowToTop] = useState(false);
  const [refreshJustDone, setRefreshJustDone] = useState(false);
  const wasRefreshing = useRef(refreshing);

  // Pull-to-refresh touch tracking for mobile/trackpad testing
  const touchStartY = useRef<number | null>(null);
  const [pullDist, setPullDist] = useState(0);
  const crossedThreshold = useRef(false);

  const activeSource = sourceById(section.source);
  const showSource = section.source === ALL_SECTION.source;
  const stale = updatedAt > 0 && !loading && !refreshing && Date.now() - updatedAt > 15 * 60_000;

  useEffect(() => {
    if (wasRefreshing.current && !refreshing && !error) {
      haptics.refreshDone();
      setRefreshJustDone(true);
      const t = window.setTimeout(() => setRefreshJustDone(false), 1650);
      return () => window.clearTimeout(t);
    }
    wasRefreshing.current = refreshing;
  }, [refreshing, error]);

  const handleTriggerRefresh = () => {
    haptics.confirm();
    setRefreshJustDone(false);
    onRefresh();
  };

  const handleScroll = () => {
    const el = scrollRef.current;
    if (!el) return;
    setScrolled(el.scrollTop > 18);
    setShowToTop(el.scrollTop > 640);
  };

  const onTouchStart = (e: React.TouchEvent) => {
    if (scrollRef.current && scrollRef.current.scrollTop <= 0 && !refreshing) {
      touchStartY.current = e.touches[0].clientY;
      crossedThreshold.current = false;
    } else {
      touchStartY.current = null;
    }
  };

  const onTouchMove = (e: React.TouchEvent) => {
    if (touchStartY.current === null || refreshing) return;
    const dy = e.touches[0].clientY - touchStartY.current;
    if (dy > 0) {
      const damped = Math.min(92, dy * 0.55);
      setPullDist(damped);
      if (damped >= 64 && !crossedThreshold.current) {
        crossedThreshold.current = true;
        haptics.segmentTick();
      }
    } else {
      setPullDist(0);
    }
  };

  const onTouchEnd = () => {
    if (pullDist >= 64 && !refreshing) {
      handleTriggerRefresh();
    }
    touchStartY.current = null;
    setPullDist(0);
  };

  const lead = articles[0] ?? null;
  const rest = articles.length > 1 ? articles.slice(1) : [];
  const showRefreshPill = refreshing || refreshJustDone || pullDist > 12;
  const pullProgress = Math.min(1, pullDist / 64);

  return (
    <div className="theme-morph relative flex h-full flex-col bg-[var(--sr-surface)] text-[var(--sr-on-surface)]">
      {/* Expressive Large Top App Bar + connected segmented source switcher */}
      <div
        className={`theme-morph relative z-20 shrink-0 ${
          scrolled
            ? 'bg-[var(--sr-surface-container)]/95 shadow-[0_1px_0_var(--sr-outline-variant)] backdrop-blur-md'
            : 'bg-[var(--sr-surface)]'
        }`}
      >
        <div className="flex items-center justify-between px-4 pt-3 pb-1">
          <h1
            className={`font-display-expressive font-extrabold transition-all duration-300 ${
              scrolled ? 'text-[22px]' : 'text-[32px]'
            }`}
          >
            Star Reader
          </h1>
          <div className="flex items-center gap-1">
            <button
              type="button"
              onClick={handleTriggerRefresh}
              aria-label="Refresh headlines"
              className={`spring-morph flex h-11 w-11 items-center justify-center active:scale-90 ${
                refreshing
                  ? 'rounded-[16px] bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)]'
                  : 'rounded-full text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-highest)]'
              }`}
            >
              <RefreshCw
                className={`h-[19px] w-[19px] transition-transform ${refreshing ? 'animate-spin' : ''}`}
              />
            </button>
            <button
              type="button"
              onClick={() => {
                haptics.toggle(!isDark);
                onToggleTheme();
              }}
              aria-label={isDark ? 'Switch to light mode' : 'Switch to dark mode'}
              className="spring-morph flex h-11 w-11 items-center justify-center rounded-full text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-highest)] active:scale-90 active:rotate-12"
            >
              {isDark ? <Sun className="h-[19px] w-[19px]" /> : <Moon className="h-[19px] w-[19px]" />}
            </button>
          </div>
        </div>

        {/* Connected Segmented Source Selector (All / Daily Star / TBS / New Age) */}
        <div className="px-4 py-1.5">
          <div className="flex items-center gap-1 rounded-full bg-[var(--sr-surface-highest)] p-1">
            {SOURCE_ITEMS.map((s) => {
              const selected = section.source === s.id;
              return (
                <button
                  key={s.id}
                  type="button"
                  onClick={() => {
                    haptics.segmentTick();
                    onSelectSource(s.id);
                  }}
                  className={`spring-morph min-w-0 flex-1 truncate px-1.5 py-2 text-[12px] font-bold whitespace-nowrap active:scale-95 ${
                    selected
                      ? 'rounded-full bg-[var(--sr-primary)] text-[var(--sr-on-primary)] shadow-sm'
                      : 'rounded-[14px] text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-high)]'
                  }`}
                >
                  {s.label}
                </button>
              );
            })}
          </div>
        </div>

        {/* Quiet desk indicator only when navigated from Discover to a sub-desk */}
        {activeSource && section.path !== activeSource.home.path && (
          <div className="flex items-center justify-between px-5 pt-1 pb-2 text-xs">
            <span className="truncate font-semibold text-[var(--sr-on-surface-variant)]">
              {activeSource.shortName} · <strong className="text-[var(--sr-on-surface)]">{section.label}</strong>
            </span>
            <button
              type="button"
              onClick={() => {
                haptics.segmentTick();
                onSelectSection(activeSource.categories[0].root);
              }}
              className="shrink-0 font-bold text-[var(--sr-primary)] hover:underline"
            >
              Clear
            </button>
          </div>
        )}

        {/* Release update banner */}
        {updateBannerTag && (
          <button
            type="button"
            onClick={() => {
              haptics.cardTap();
              onOpenUpdates();
            }}
            className="spring-morph mx-4 mb-2 flex w-[calc(100%-2rem)] items-center justify-between rounded-[20px] bg-[var(--sr-primary-container)] px-4 py-2.5 text-xs font-bold text-[var(--sr-on-primary-container)] active:scale-[0.98]"
          >
            <span>Update {updateBannerTag} available</span>
            <span className="text-[var(--sr-primary)]">View</span>
          </button>
        )}

        {/* Stale banner */}
        {stale && (
          <div className="mx-4 mb-2 flex items-center justify-between rounded-[22px] bg-[var(--sr-tertiary-container)] px-4 py-2 text-[var(--sr-on-tertiary-container)]">
            <span className="text-xs font-bold">Updated {formatTimeAgo(Date.now() - updatedAt)}</span>
            <button
              type="button"
              onClick={handleTriggerRefresh}
              className="spring-morph rounded-full bg-[var(--sr-tertiary)] px-3.5 py-1 text-xs font-bold text-[var(--sr-on-tertiary)] active:scale-95"
            >
              Reload
            </button>
          </div>
        )}
      </div>

      {/* M3 Expressive Floating Refresh Pill (morphing organic polygon + completion state) */}
      {showRefreshPill && (
        <div
          className="animate-pill-drop pointer-events-none absolute left-1/2 z-30"
          style={{ top: scrolled ? 116 : 126, transform: `translate(-50%, ${Math.max(0, pullDist * 0.25)}px)` }}
          role="status"
          aria-live="polite"
        >
          <div
            className={`spring-morph flex items-center gap-2.5 rounded-full py-1.5 pl-1.5 pr-4 shadow-[0_12px_28px_-8px_rgba(35,25,25,0.28)] ring-1 ${
              refreshJustDone
                ? 'bg-[var(--sr-primary)] text-[var(--sr-on-primary)] ring-transparent'
                : 'bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)] ring-[var(--sr-primary)]/20'
            }`}
          >
            {refreshJustDone ? (
              <div className="flex h-7 w-7 items-center justify-center rounded-full bg-white/20">
                <Check className="h-4 w-4" strokeWidth={2.8} />
              </div>
            ) : (
              <LoadingShape
                size="sm"
                contained={false}
                progress={refreshing ? undefined : pullProgress}
              />
            )}
            <span className="text-xs font-bold tracking-tight whitespace-nowrap">
              {refreshJustDone
                ? 'Fresh stories ready'
                : refreshing
                  ? 'Updating feed…'
                  : pullProgress >= 1
                    ? 'Release to refresh'
                    : 'Pull to refresh'}
            </span>
          </div>
        </div>
      )}

      {/* Story list */}
      <div
        ref={scrollRef}
        onScroll={handleScroll}
        onTouchStart={onTouchStart}
        onTouchMove={onTouchMove}
        onTouchEnd={onTouchEnd}
        className="phone-scroll flex-1 overflow-y-auto px-4 pt-2 pb-28"
      >
        {warning && articles.length > 0 && (
          <div className="mb-3 rounded-[20px] bg-[var(--sr-tertiary-container)]/75 px-3.5 py-2 text-xs leading-relaxed text-[var(--sr-on-tertiary-container)]">
            {warning}
          </div>
        )}

        {loading && articles.length === 0 && (
          <div className="flex min-h-[340px] items-center justify-center">
            <LoadingShape size="lg" label="Fetching live stories…" />
          </div>
        )}

        {!loading && articles.length === 0 && (
          <div className="flex min-h-[320px] flex-col items-center justify-center px-6 text-center">
            <div className="mb-5 flex h-24 w-24 items-center justify-center rounded-[34px] bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)]">
              <RefreshCw className="h-9 w-9" />
            </div>
            <p className="mb-4 text-sm leading-relaxed font-medium">{error ?? 'Nothing here yet.'}</p>
            <button
              type="button"
              onClick={handleTriggerRefresh}
              className="spring-morph rounded-full bg-[var(--sr-primary)] px-6 py-2.5 text-sm font-bold text-[var(--sr-on-primary)] active:scale-95"
            >
              Try again
            </button>
          </div>
        )}

        {lead && (
          <div className="space-y-[3px]">
            {/* Lead Story Spotlight */}
            <div className="pb-3">
              <div
                role="button"
                tabIndex={0}
                onClick={() => {
                  haptics.cardTap();
                  onOpenArticle(lead);
                }}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    haptics.cardTap();
                    onOpenArticle(lead);
                  }
                }}
                className="animate-pop-in spring-morph group relative block w-full cursor-pointer overflow-hidden rounded-[34px] bg-[var(--sr-primary-container)] text-left active:scale-[0.97] active:rounded-[44px]"
              >
                {lead.imageUrl ? (
                  <div className="relative aspect-[4/4.05] w-full">
                    <NewsImage
                      url={lead.imageUrl}
                      source={lead.source}
                      alt={lead.title}
                      hq
                      className="h-full w-full transition-transform duration-700 group-hover:scale-[1.03]"
                    />
                    <div className="absolute inset-0 bg-gradient-to-t from-black/88 via-black/28 to-transparent" />
                    <div className="absolute top-3.5 right-3.5">
                      <BookmarkButton
                        saved={savedUrls.has(lead.url)}
                        variant="overlay"
                        onToggle={() => onToggleBookmark(lead)}
                      />
                    </div>
                    <div className="absolute inset-x-0 bottom-0 p-5">
                      <div className="mb-1.5 text-xs font-bold text-white/88">
                        {articleTag(lead, showSource)}
                      </div>
                      <h2 className="font-display-expressive line-clamp-4 text-[25px] leading-[1.14] font-bold text-white text-balance">
                        {lead.title}
                      </h2>
                    </div>
                  </div>
                ) : (
                  <div className="p-6 text-[var(--sr-on-primary-container)]">
                    <div className="mb-2 flex items-center justify-between gap-2">
                      <span className="text-xs font-bold opacity-85">{articleTag(lead, showSource)}</span>
                      <BookmarkButton
                        saved={savedUrls.has(lead.url)}
                        variant="card"
                        onToggle={() => onToggleBookmark(lead)}
                      />
                    </div>
                    <h2 className="font-display-expressive text-[23px] leading-snug font-bold">{lead.title}</h2>
                  </div>
                )}
              </div>
            </div>

            {/* Grouped connected story stacks with periodic feature breaks */}
            {rest.map((article, i) => {
              const saved = savedUrls.has(article.url);
              const isFeatureBreak = Boolean(article.imageUrl) && (i + 1) % 6 === 0;

              if (isFeatureBreak) {
                return (
                  <div key={article.url} className="py-2.5">
                    <div
                      role="button"
                      tabIndex={0}
                      onClick={() => {
                        haptics.cardTap();
                        onOpenArticle(article);
                      }}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          haptics.cardTap();
                          onOpenArticle(article);
                        }
                      }}
                      className="animate-pop-in spring-morph group relative block w-full cursor-pointer overflow-hidden rounded-[30px] bg-[var(--sr-primary-container)] text-left active:scale-[0.97] active:rounded-[38px]"
                    >
                      <div className="relative aspect-[16/10] w-full">
                        <NewsImage
                          url={article.imageUrl}
                          source={article.source}
                          alt={article.title}
                          hq
                          className="h-full w-full transition-transform duration-700 group-hover:scale-[1.03]"
                        />
                        <div className="absolute inset-0 bg-gradient-to-t from-black/86 via-black/28 to-transparent" />
                        <div className="absolute top-3 right-3">
                          <BookmarkButton
                            saved={saved}
                            variant="overlay"
                            onToggle={() => onToggleBookmark(article)}
                          />
                        </div>
                        <div className="absolute inset-x-0 bottom-0 p-4">
                          <div className="mb-1 text-xs font-bold text-white/85">
                            {articleTag(article, showSource)}
                          </div>
                          <h2 className="font-display-expressive line-clamp-3 text-[20px] leading-snug font-bold text-white">
                            {article.title}
                          </h2>
                        </div>
                      </div>
                    </div>
                  </div>
                );
              }

              const clusterIdx = i % 5;
              const clusterSize = Math.min(5, rest.length - Math.floor(i / 5) * 5);

              return (
                <div
                  key={article.url}
                  style={{ animationDelay: `${(i % 6) * 34}ms` }}
                  className={`animate-pop-in spring-morph flex w-full items-stretch gap-2.5 bg-[var(--sr-surface-high)] py-3 pl-4 pr-2.5 hover:bg-[var(--sr-surface-highest)] active:scale-[0.98] ${groupedRadius(
                    clusterIdx,
                    clusterSize,
                  )}`}
                >
                  <button
                    type="button"
                    onClick={() => {
                      haptics.cardTap();
                      onOpenArticle(article);
                    }}
                    className="flex min-w-0 flex-1 flex-col justify-between gap-2 py-0.5 text-left"
                  >
                    <div className="space-y-1">
                      <span className="block truncate text-[11px] font-bold text-[var(--sr-primary)]">
                        {articleTag(article, showSource)}
                      </span>
                      <h3 className="font-editorial line-clamp-4 text-[15.5px] font-semibold leading-[1.3] text-[var(--sr-on-surface)]">
                        {article.title}
                      </h3>
                    </div>
                  </button>

                  <div className="flex shrink-0 flex-col items-end justify-between gap-1.5">
                    {article.imageUrl ? (
                      <button
                        type="button"
                        onClick={() => {
                          haptics.cardTap();
                          onOpenArticle(article);
                        }}
                        className="spring-morph relative overflow-hidden rounded-[20px] active:scale-95"
                      >
                        <NewsImage
                          url={article.imageUrl}
                          source={article.source}
                          alt={article.title}
                          className="h-[82px] w-[82px]"
                        />
                      </button>
                    ) : null}
                    <BookmarkButton
                      saved={saved}
                      variant="card"
                      onToggle={() => onToggleBookmark(article)}
                    />
                  </div>
                </div>
              );
            })}

            {/* Pagination footer */}
            <div className="flex justify-center pt-5 pb-2">
              {loadingMore ? (
                <LoadingShape size="md" />
              ) : endReached ? (
                <span className="text-sm font-medium text-[var(--sr-on-surface-variant)]">
                  You’re all caught up
                </span>
              ) : section.source !== 'all' ? (
                <button
                  type="button"
                  onClick={onLoadMore}
                  className="spring-morph rounded-full bg-[var(--sr-secondary-container)] px-5 py-2 text-sm font-bold text-[var(--sr-on-secondary-container)] active:scale-95"
                >
                  Show more stories
                </button>
              ) : null}
            </div>
          </div>
        )}
      </div>

      {/* Back to top morphing FAB positioned above the floating dock */}
      {showToTop && (
        <button
          type="button"
          onClick={() => {
            haptics.segmentTick();
            scrollRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
          }}
          aria-label="Back to top"
          className="animate-pop-in spring-morph absolute right-4 bottom-20 z-20 flex h-14 w-14 items-center justify-center rounded-[20px] bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)] shadow-lg active:scale-90 active:rounded-[30px]"
        >
          <ArrowUp className="h-6 w-6" />
        </button>
      )}
    </div>
  );
}
