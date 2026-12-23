import { RefreshCw } from 'lucide-react';
import { articleTag, type Article } from '../data/sources';

interface WidgetPreviewsProps {
  articles: Article[];
  updatedAt: number;
  loading: boolean;
  onRefresh: () => void;
  onOpenArticle: (article: Article) => void;
}

function formatClock(ts: number): string {
  if (!ts) return '';
  return new Date(ts).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' });
}

/** Faithful web previews of HeadlinesWidget.kt and TopStoryWidget.kt */
export function WidgetPreviews({
  articles,
  updatedAt,
  loading,
  onRefresh,
  onOpenArticle,
}: WidgetPreviewsProps) {
  const top = articles[0] ?? null;
  const list = articles.slice(0, 12);

  return (
    <div className="space-y-6">
      {/* TopStoryWidget (4x2 / 2x2 featured headline) */}
      <div>
        <div className="mb-2.5 flex items-center justify-between">
          <h3 className="text-sm font-semibold text-[var(--sr-on-surface)]">Top story widget</h3>
          <span className="text-xs text-[var(--sr-on-surface-variant)]">4×2 Glance widget</span>
        </div>
        <div
          className="spring-morph group relative cursor-pointer rounded-[28px] bg-[var(--sr-primary-container)] p-4 text-[var(--sr-on-primary-container)] shadow-sm active:scale-[0.985]"
          onClick={() => top && onOpenArticle(top)}
          role="button"
          tabIndex={0}
          onKeyDown={(e) => {
            if ((e.key === 'Enter' || e.key === ' ') && top) {
              e.preventDefault();
              onOpenArticle(top);
            }
          }}
        >
          <div className="flex items-center justify-between gap-2">
            <span className="truncate text-[11px] font-bold tracking-wide uppercase">
              {top ? articleTag(top, true) : 'Star Reader'}
            </span>
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                onRefresh();
              }}
              aria-label="Refresh top story widget"
              className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full text-[var(--sr-on-primary-container)] hover:bg-black/10 focus-visible:outline-2 focus-visible:outline-[var(--sr-primary)]"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
            </button>
          </div>
          <p className="font-editorial mt-2 line-clamp-4 text-[19px] leading-snug font-bold text-balance">
            {top ? top.title : 'Loading today’s top story…'}
          </p>
          <div className="mt-4 flex items-center justify-between text-[11px] opacity-80">
            <span>{updatedAt ? `Updated ${formatClock(updatedAt)}` : 'Waiting for feed'}</span>
            <span className="font-medium opacity-0 transition-opacity group-hover:opacity-100">
              Open in reader
            </span>
          </div>
        </div>
      </div>

      {/* HeadlinesWidget (scrollable list) */}
      <div>
        <div className="mb-2.5 flex items-center justify-between">
          <h3 className="text-sm font-semibold text-[var(--sr-on-surface)]">Top stories widget</h3>
          <span className="text-xs text-[var(--sr-on-surface-variant)]">Resizable scrollable list</span>
        </div>
        <div className="rounded-[28px] bg-[var(--sr-surface-low)] p-3.5 shadow-sm ring-1 ring-[var(--sr-outline-variant)]/60">
          <div className="mb-2.5 flex items-center justify-between px-1">
            <span className="text-[15px] font-bold text-[var(--sr-primary)]">Top stories</span>
            <button
              type="button"
              onClick={onRefresh}
              aria-label="Refresh headlines widget"
              className="flex h-7 w-7 items-center justify-center rounded-full text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-highest)] focus-visible:outline-2 focus-visible:outline-[var(--sr-primary)]"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} />
            </button>
          </div>

          {list.length === 0 ? (
            <div className="px-2 py-8 text-center text-sm text-[var(--sr-on-surface-variant)]">
              {loading ? 'Loading headlines…' : 'No headlines yet. Tap refresh.'}
            </div>
          ) : (
            <div className="phone-scroll max-h-[340px] space-y-2 overflow-y-auto pr-1">
              {list.map((article) => (
                <button
                  key={article.url}
                  type="button"
                  onClick={() => onOpenArticle(article)}
                  className="spring-morph block w-full rounded-[18px] bg-[var(--sr-surface-high)] px-3.5 py-2.5 text-left hover:bg-[var(--sr-surface-highest)] active:scale-[0.985] focus-visible:outline-2 focus-visible:outline-[var(--sr-primary)]"
                >
                  <div className="truncate text-[10px] font-bold tracking-wide text-[var(--sr-primary)] uppercase">
                    {articleTag(article, true)}
                  </div>
                  <div className="mt-0.5 line-clamp-2 text-[13.5px] leading-snug font-medium text-[var(--sr-on-surface)]">
                    {article.title}
                  </div>
                </button>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
