import { useRef, useState } from 'react';
import { ArrowUp, Bookmark, Moon, RefreshCw, Sun } from 'lucide-react';
import {
  ALL_SECTION,
  ALL_SOURCES,
  articleTag,
  categoryOfSection,
  formatTimeAgo,
  sourceById,
  type Article,
  type Section,
} from '../data/sources';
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
  if (count <= 1) return 'rounded-[26px]';
  if (index === 0) return 'rounded-t-[26px] rounded-b-[8px]';
  if (index === count - 1) return 'rounded-t-[8px] rounded-b-[26px]';
  return 'rounded-[8px]';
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

  const activeSource = sourceById(section.source);
  const activeCategory = categoryOfSection(section);
  const showSource = section.source === ALL_SECTION.source;
  const stale = updatedAt > 0 && !loading && !refreshing && Date.now() - updatedAt > 15 * 60_000;

  const handleScroll = () => {
    const el = scrollRef.current;
    if (!el) return;
    setScrolled(el.scrollTop > 20);
    setShowToTop(el.scrollTop > 680);
  };

  const lead = articles[0] ?? null;
  const rest = articles.length > 1 ? articles.slice(1) : [];

  return (
    <div className="relative flex h-full flex-col bg-[var(--sr-surface)] text-[var(--sr-on-surface)]">
      {/* Expressive Large Top App Bar + connected segmented source switcher */}
      <div
        className={`shrink-0 transition-colors duration-200 ${
          scrolled
            ? 'bg-[var(--sr-surface-container)] shadow-[0_1px_0_var(--sr-outline-variant)]'
            : 'bg-[var(--sr-surface)]'
        }`}
      >
        <div className="flex items-center justify-between px-4 pt-3 pb-1">
          <h1
            className={`font-editorial font-bold tracking-tight transition-all duration-200 ${
              scrolled ? 'text-[22px]' : 'text-[30px]'
            }`}
          >
            Star Reader
          </h1>
          <div className="flex items-center gap-0.5">
            <button
              type="button"
              onClick={onRefresh}
              aria-label="Refresh headlines"
              className="flex h-10 w-10 items-center justify-center rounded-full text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-highest)]"
            >
              <RefreshCw className={`h-[18px] w-[18px] ${refreshing ? 'animate-spin' : ''}`} />
            </button>
            <button
              type="button"
              onClick={onToggleTheme}
              aria-label={isDark ? 'Switch to light mode' : 'Switch to dark mode'}
              className="flex h-10 w-10 items-center justify-center rounded-full text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-highest)]"
            >
              {isDark ? <Sun className="h-[19px] w-[19px]" /> : <Moon className="h-[19px] w-[19px]" />}
            </button>
          </div>
        </div>

        {/* Connected Segmented Source Selector (All / Daily Star / TBS) */}
        <div className="px-4 py-1.5">
          <div className="grid grid-cols-3 gap-1 rounded-full bg-[var(--sr-surface-highest)] p-1">
            {SOURCE_ITEMS.map((s) => {
              const selected = section.source === s.id;
              return (
                <button
                  key={s.id}
                  type="button"
                  onClick={() => {
                    try {
                      navigator.vibrate?.(8);
                    } catch {
                      // Unsupported
                    }
                    onSelectSource(s.id);
                  }}
                  className={`spring-morph rounded-full py-2 text-[13px] font-bold whitespace-nowrap active:scale-95 ${
                    selected
                      ? 'bg-[var(--sr-primary)] text-[var(--sr-on-primary)]'
                      : 'text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-high)]'
                  }`}
                >
                  {s.label}
                </button>
              );
            })}
          </div>
        </div>

        {/* Active site categories */}
        {activeSource && (
          <div className="no-scrollbar flex items-center gap-2 overflow-x-auto px-4 py-1.5">
            {activeSource.categories.map((cat) => {
              const selected = activeCategory?.label === cat.label;
              return (
                <button
                  key={cat.label}
                  type="button"
                  onClick={() => onSelectSection(cat.root)}
                  className={`spring-morph shrink-0 rounded-full px-3.5 py-1.5 text-[12.5px] font-semibold whitespace-nowrap active:scale-95 ${
                    selected
                      ? 'bg-[var(--sr-secondary-container)] text-[var(--sr-on-secondary-container)]'
                      : 'border border-[var(--sr-outline-variant)] text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-high)]'
                  }`}
                >
                  {cat.label}
                </button>
              );
            })}
          </div>
        )}

        {/* Sub-topics */}
        {activeCategory && activeCategory.children.length > 0 && (
          <div className="no-scrollbar flex items-center gap-1.5 overflow-x-auto px-4 pb-2">
            <button
              type="button"
              onClick={() => onSelectSection(activeCategory.root)}
              className={`spring-morph shrink-0 rounded-[12px] px-3 py-1 text-xs font-semibold whitespace-nowrap ${
                section.path === activeCategory.root.path
                  ? 'bg-[var(--sr-tertiary-container)] text-[var(--sr-on-tertiary-container)]'
                  : 'border border-[var(--sr-outline-variant)] text-[var(--sr-on-surface-variant)]'
              }`}
            >
              {activeCategory.rootLabel ?? 'All'}
            </button>
            {activeCategory.children.map((sub) => {
              const selected = section.path === sub.path;
              return (
                <button
                  key={sub.path}
                  type="button"
                  onClick={() => onSelectSection(sub)}
                  className={`spring-morph shrink-0 rounded-[12px] px-3 py-1 text-xs font-semibold whitespace-nowrap ${
                    selected
                      ? 'bg-[var(--sr-tertiary-container)] text-[var(--sr-on-tertiary-container)]'
                      : 'border border-[var(--sr-outline-variant)] text-[var(--sr-on-surface-variant)]'
                  }`}
                >
                  {sub.label}
                </button>
              );
            })}
          </div>
        )}

        {/* Release update banner */}
        {updateBannerTag && (
          <button
            type="button"
            onClick={onOpenUpdates}
            className="mx-4 mb-2 flex w-[calc(100%-2rem)] items-center justify-between rounded-[18px] bg-[var(--sr-primary-container)] px-4 py-2 text-xs font-bold text-[var(--sr-on-primary-container)]"
          >
            <span>Update {updateBannerTag} available</span>
            <span className="text-[var(--sr-primary)]">View</span>
          </button>
        )}

        {/* Stale banner */}
        {stale && (
          <div className="mx-4 mb-2 flex items-center justify-between rounded-[20px] bg-[var(--sr-tertiary-container)] px-4 py-2 text-[var(--sr-on-tertiary-container)]">
            <span className="text-xs font-semibold">Updated {formatTimeAgo(Date.now() - updatedAt)}</span>
            <button
              type="button"
              onClick={onRefresh}
              className="rounded-full bg-[var(--sr-tertiary)] px-3.5 py-1 text-xs font-semibold text-[var(--sr-on-tertiary)]"
            >
              Reload
            </button>
          </div>
        )}
      </div>

      {/* Story list */}
      <div
        ref={scrollRef}
        onScroll={handleScroll}
        className="phone-scroll flex-1 overflow-y-auto px-4 pt-2 pb-28"
      >
        {warning && articles.length > 0 && (
          <div className="mb-3 rounded-[18px] bg-[var(--sr-tertiary-container)]/75 px-3.5 py-2 text-xs leading-relaxed text-[var(--sr-on-tertiary-container)]">
            {warning}
          </div>
        )}

        {loading && articles.length === 0 && (
          <div className="flex min-h-[340px] items-center justify-center">
            <LoadingShape label="Fetching live stories…" />
          </div>
        )}

        {!loading && articles.length === 0 && (
          <div className="flex min-h-[320px] flex-col items-center justify-center px-6 text-center">
            <div className="mb-5 flex h-24 w-24 items-center justify-center rounded-[32px] bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)]">
              <RefreshCw className="h-9 w-9" />
            </div>
            <p className="mb-4 text-sm leading-relaxed font-medium">{error ?? 'Nothing here yet.'}</p>
            <button
              type="button"
              onClick={onRefresh}
              className="rounded-full bg-[var(--sr-primary)] px-6 py-2.5 text-sm font-semibold text-[var(--sr-on-primary)]"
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
                onClick={() => onOpenArticle(lead)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    onOpenArticle(lead);
                  }
                }}
                className="animate-pop-in spring-morph group relative block w-full cursor-pointer overflow-hidden rounded-[34px] bg-[var(--sr-primary-container)] text-left active:scale-[0.975] active:rounded-[42px]"
              >
                {lead.imageUrl ? (
                  <div className="relative aspect-[4/4.05] w-full">
                    <NewsImage
                      url={lead.imageUrl}
                      source={lead.source}
                      alt={lead.title}
                      hq
                      className="h-full w-full"
                    />
                    <div className="absolute inset-0 bg-gradient-to-t from-black/88 via-black/30 to-transparent" />
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        onToggleBookmark(lead);
                      }}
                      aria-label={savedUrls.has(lead.url) ? 'Remove bookmark' : 'Save story'}
                      className="absolute top-3.5 right-3.5 flex h-10 w-10 items-center justify-center rounded-full bg-black/45 text-white backdrop-blur-sm hover:bg-black/60"
                    >
                      <Bookmark
                        className={`h-[18px] w-[18px] ${savedUrls.has(lead.url) ? 'fill-white' : ''}`}
                      />
                    </button>
                    <div className="absolute inset-x-0 bottom-0 p-5">
                      <div className="mb-1.5 text-xs font-bold text-white/85">
                        {articleTag(lead, showSource)}
                      </div>
                      <h2 className="font-editorial line-clamp-4 text-[24px] leading-[1.16] font-bold text-white text-balance">
                        {lead.title}
                      </h2>
                    </div>
                  </div>
                ) : (
                  <div className="p-6 text-[var(--sr-on-primary-container)]">
                    <div className="mb-2 flex items-center justify-between gap-2">
                      <span className="text-xs font-bold opacity-85">{articleTag(lead, showSource)}</span>
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          onToggleBookmark(lead);
                        }}
                        aria-label="Save story"
                      >
                        <Bookmark className={`h-4 w-4 ${savedUrls.has(lead.url) ? 'fill-current' : ''}`} />
                      </button>
                    </div>
                    <h2 className="font-editorial text-[22px] leading-snug font-bold">{lead.title}</h2>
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
                      onClick={() => onOpenArticle(article)}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          onOpenArticle(article);
                        }
                      }}
                      className="animate-pop-in spring-morph relative block w-full cursor-pointer overflow-hidden rounded-[28px] bg-[var(--sr-primary-container)] text-left active:scale-[0.975]"
                    >
                      <div className="relative aspect-[16/10] w-full">
                        <NewsImage
                          url={article.imageUrl}
                          source={article.source}
                          alt={article.title}
                          hq
                          className="h-full w-full"
                        />
                        <div className="absolute inset-0 bg-gradient-to-t from-black/85 via-black/30 to-transparent" />
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            onToggleBookmark(article);
                          }}
                          aria-label={saved ? 'Remove bookmark' : 'Save story'}
                          className="absolute top-3 right-3 flex h-9 w-9 items-center justify-center rounded-full bg-black/45 text-white backdrop-blur-sm"
                        >
                          <Bookmark className={`h-4 w-4 ${saved ? 'fill-white' : ''}`} />
                        </button>
                        <div className="absolute inset-x-0 bottom-0 p-4">
                          <div className="mb-1 text-xs font-bold text-white/85">
                            {articleTag(article, showSource)}
                          </div>
                          <h2 className="font-editorial line-clamp-3 text-[19px] leading-snug font-bold text-white">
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
                  style={{ animationDelay: `${(i % 6) * 28}ms` }}
                  className={`animate-pop-in spring-morph flex w-full items-center gap-3 bg-[var(--sr-surface-high)] py-3.5 pl-4 pr-3 hover:bg-[var(--sr-surface-highest)] active:scale-[0.985] ${groupedRadius(
                    clusterIdx,
                    clusterSize,
                  )}`}
                >
                  <button
                    type="button"
                    onClick={() => onOpenArticle(article)}
                    className="min-w-0 flex-1 space-y-1.5 text-left"
                  >
                    <div className="flex items-center gap-1.5">
                      <span className="truncate text-[11px] font-bold text-[var(--sr-primary)]">
                        {articleTag(article, showSource)}
                      </span>
                    </div>
                    <h3 className="font-editorial line-clamp-4 text-[15.5px] font-semibold leading-snug text-[var(--sr-on-surface)]">
                      {article.title}
                    </h3>
                  </button>

                  <div className="flex shrink-0 flex-col items-end gap-2">
                    {article.imageUrl ? (
                      <button
                        type="button"
                        onClick={() => onOpenArticle(article)}
                        className="relative overflow-hidden rounded-[18px]"
                      >
                        <NewsImage
                          url={article.imageUrl}
                          source={article.source}
                          alt={article.title}
                          className="h-[80px] w-[80px]"
                        />
                      </button>
                    ) : null}
                    <button
                      type="button"
                      onClick={() => onToggleBookmark(article)}
                      aria-label={saved ? 'Remove bookmark' : 'Save story'}
                      className={`flex h-7 w-7 items-center justify-center rounded-full hover:bg-black/5 dark:hover:bg-white/10 ${
                        saved ? 'text-[var(--sr-primary)]' : 'text-[var(--sr-on-surface-variant)]/70'
                      }`}
                    >
                      <Bookmark className={`h-3.5 w-3.5 ${saved ? 'fill-current' : ''}`} />
                    </button>
                  </div>
                </div>
              );
            })}

            {/* Pagination footer */}
            <div className="flex justify-center pt-5 pb-2">
              {loadingMore ? (
                <LoadingShape />
              ) : endReached ? (
                <span className="text-sm text-[var(--sr-on-surface-variant)]">You’re all caught up</span>
              ) : section.source !== 'all' ? (
                <button
                  type="button"
                  onClick={onLoadMore}
                  className="rounded-full px-5 py-2 text-sm font-bold text-[var(--sr-primary)] hover:bg-[var(--sr-surface-high)]"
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
          onClick={() => scrollRef.current?.scrollTo({ top: 0, behavior: 'smooth' })}
          aria-label="Back to top"
          className="spring-morph absolute right-4 bottom-20 z-20 flex h-13 w-13 items-center justify-center rounded-[18px] bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)] shadow-lg active:scale-95 active:rounded-[28px]"
        >
          <ArrowUp className="h-6 w-6" />
        </button>
      )}
    </div>
  );
}
