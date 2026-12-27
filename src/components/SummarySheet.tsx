import { Sparkles, X } from 'lucide-react';
import { LoadingShape } from './LoadingShape';

interface ParsedSummary {
  takeaway: string;
  bullets: string[];
  why: string | null;
}

function isBullet(line: string): boolean {
  return line.startsWith('•') || line.startsWith('- ') || line.startsWith('* ');
}

function parseSummary(raw: string): ParsedSummary {
  const lines = raw
    .replace(/\*\*/g, '')
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter(Boolean);
  const bullets = lines
    .filter(isBullet)
    .map((l) => l.replace(/^[•\-*\s]+/, '').trim())
    .filter(Boolean);
  const whyLine = lines.find((l) => /^why it matters/i.test(l));
  const why = whyLine ? whyLine.slice(whyLine.indexOf(':') + 1).trim() : null;
  const takeaway =
    lines.find((l) => !isBullet(l) && !/^why it matters/i.test(l)) ?? raw.trim();
  return { takeaway, bullets, why };
}

interface SummarySheetProps {
  open: boolean;
  loading: boolean;
  summary: string | null;
  error: string | null;
  onDismiss: () => void;
  onRegenerate: () => void;
}

export function SummarySheet({
  open,
  loading,
  summary,
  error,
  onDismiss,
  onRegenerate,
}: SummarySheetProps) {
  if (!open) return null;

  const parsed = summary ? parseSummary(summary) : null;

  return (
    <div
      className="absolute inset-0 z-50 flex items-end bg-black/45 backdrop-blur-[2px]"
      onClick={onDismiss}
      role="dialog"
      aria-modal="true"
      aria-label="Article summary"
    >
      <div
        className="animate-sheet-up phone-scroll max-h-[82%] w-full overflow-y-auto rounded-t-[32px] bg-[var(--sr-surface-low)] px-6 pt-3 pb-8 text-[var(--sr-on-surface)] shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Drag handle */}
        <div className="mx-auto mb-4 h-1 w-10 rounded-full bg-[var(--sr-outline)]/40" />

        <div className="mb-5 flex items-center justify-between gap-3">
          <div className="flex items-center gap-3.5">
            <div className="flex h-12 w-12 items-center justify-center rounded-[16px] bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)]">
              <Sparkles className="h-6 w-6" />
            </div>
            <div>
              <h2 className="text-lg font-bold leading-tight">Article summary</h2>
              <p className="text-xs text-[var(--sr-on-surface-variant)]">Concise brief from the story text</p>
            </div>
          </div>
          <button
            type="button"
            onClick={onDismiss}
            aria-label="Close summary"
            className="flex h-10 w-10 items-center justify-center rounded-full text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-highest)]"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        {loading && !parsed && (
          <div className="flex items-center gap-4 py-4">
            <LoadingShape />
            <p className="text-base font-medium">Reading the article…</p>
          </div>
        )}

        {!loading && error && (
          <div className="space-y-4">
            <p className="text-sm leading-relaxed text-[var(--sr-error)]">{error}</p>
            <button
              type="button"
              onClick={onRegenerate}
              className="rounded-full bg-[var(--sr-primary)] px-5 py-2.5 text-sm font-semibold text-[var(--sr-on-primary)]"
            >
              Try again
            </button>
          </div>
        )}

        {parsed && (loading || !error) && (
          <div className="space-y-4">
            {loading && (
              <div className="flex items-center gap-2 text-xs font-medium text-[var(--sr-primary)]">
                <span className="h-2 w-2 animate-pulse rounded-full bg-[var(--sr-primary)]" />
                <span>Summarising live…</span>
              </div>
            )}

            <p className="font-editorial animate-pop-in text-[21px] leading-snug font-bold text-balance">
              {parsed.takeaway}
            </p>

            {parsed.bullets.length > 0 && (
              <ul className="space-y-3">
                {parsed.bullets.map((b, i) => (
                  <li
                    key={i}
                    className="animate-pop-in flex gap-3.5"
                    style={{ animationDelay: `${(i + 1) * 70}ms` }}
                  >
                    <span
                      className="mt-2 h-2.5 w-2.5 shrink-0 rounded-[3px] bg-[var(--sr-primary)]"
                      aria-hidden="true"
                    />
                    <span className="font-editorial text-[16px] leading-relaxed">{b}</span>
                  </li>
                ))}
              </ul>
            )}

            {parsed.why && (
              <div
                className="animate-pop-in rounded-[24px] bg-[var(--sr-tertiary-container)] p-4 text-[var(--sr-on-tertiary-container)]"
                style={{ animationDelay: `${(parsed.bullets.length + 1) * 70}ms` }}
              >
                <div className="mb-1 text-xs font-bold">Why it matters</div>
                <p className="text-[15px] leading-relaxed">{parsed.why}</p>
              </div>
            )}

            {!loading && (
              <>
                <p className="text-xs leading-relaxed text-[var(--sr-on-surface-variant)]">
                  Generated from the article text. Check the original story for anything important.
                </p>

                <button
                  type="button"
                  onClick={onRegenerate}
                  className="rounded-full bg-[var(--sr-secondary-container)] px-5 py-2.5 text-sm font-semibold text-[var(--sr-on-secondary-container)] hover:bg-[var(--sr-surface-highest)]"
                >
                  Summarise again
                </button>
              </>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
