import { Bookmark, X } from 'lucide-react';
import { articleTag, type Article } from '../data/sources';
import { NewsImage } from './NewsImage';

interface SavedViewProps {
  bookmarks: Article[];
  onOpen: (article: Article) => void;
  onRemove: (url: string) => void;
  onClearAll: () => void;
}

function groupedRadius(index: number, count: number): string {
  if (count <= 1) return 'rounded-[26px]';
  if (index === 0) return 'rounded-t-[26px] rounded-b-[8px]';
  if (index === count - 1) return 'rounded-t-[8px] rounded-b-[26px]';
  return 'rounded-[8px]';
}

export function SavedView({ bookmarks, onOpen, onRemove, onClearAll }: SavedViewProps) {
  return (
    <div className="phone-scroll flex h-full flex-col overflow-y-auto bg-[var(--sr-surface)] px-4 pt-6 pb-28 text-[var(--sr-on-surface)]">
      <div className="mb-5 flex items-end justify-between gap-3">
        <div className="space-y-1">
          <h1 className="font-editorial text-[34px] font-bold tracking-tight leading-none">Saved</h1>
          <p className="text-sm text-[var(--sr-on-surface-variant)]">
            {bookmarks.length === 0
              ? 'Bookmark any story to keep it here.'
              : `${bookmarks.length} offline ${bookmarks.length === 1 ? 'story' : 'stories'}`}
          </p>
        </div>
        {bookmarks.length > 0 && (
          <button
            type="button"
            onClick={onClearAll}
            className="text-xs font-bold text-[var(--sr-primary)] hover:underline whitespace-nowrap"
          >
            Clear all
          </button>
        )}
      </div>

      {bookmarks.length === 0 ? (
        <div className="flex flex-1 flex-col items-center justify-center px-6 text-center">
          <div className="mb-5 flex h-24 w-24 items-center justify-center rounded-[32px] bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)]">
            <Bookmark className="h-9 w-9" />
          </div>
          <h2 className="font-editorial text-xl font-bold">Nothing saved yet</h2>
          <p className="mt-1.5 text-sm leading-relaxed text-[var(--sr-on-surface-variant)]">
            Tap the bookmark icon on any story card or inside the reader.
          </p>
        </div>
      ) : (
        <div className="space-y-[3px]">
          {bookmarks.map((article, i) => (
            <div
              key={article.url}
              className={`spring-morph flex items-center gap-3 bg-[var(--sr-surface-high)] py-3.5 pl-4 pr-2 ${groupedRadius(
                i,
                bookmarks.length,
              )}`}
            >
              <button
                type="button"
                onClick={() => onOpen(article)}
                className="flex min-w-0 flex-1 items-center gap-3 text-left"
              >
                {article.imageUrl && (
                  <NewsImage
                    url={article.imageUrl}
                    source={article.source}
                    alt={article.title}
                    className="h-16 w-16 shrink-0 rounded-[16px]"
                  />
                )}
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="truncate text-[11px] font-bold text-[var(--sr-primary)]">
                    {articleTag(article, true)}
                  </div>
                  <h3 className="font-editorial line-clamp-3 text-[15px] font-semibold leading-snug">
                    {article.title}
                  </h3>
                </div>
              </button>
              <button
                type="button"
                onClick={() => onRemove(article.url)}
                aria-label="Remove bookmark"
                className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-highest)]"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
