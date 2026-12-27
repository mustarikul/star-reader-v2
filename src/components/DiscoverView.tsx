import { useState } from 'react';
import { ALL_SOURCES, type Section } from '../data/sources';

interface DiscoverViewProps {
  onSelectSection: (section: Section) => void;
}

export function DiscoverView({ onSelectSection }: DiscoverViewProps) {
  const [sourceId, setSourceId] = useState<'ds' | 'tbs' | 'na'>('ds');
  const source = ALL_SOURCES.find((s) => s.id === sourceId) ?? ALL_SOURCES[0];

  const handleOpen = (section: Section) => {
    try {
      navigator.vibrate?.(8);
    } catch {
      // Unsupported
    }
    onSelectSection(section);
  };

  return (
    <div className="animate-tab-enter phone-scroll h-full overflow-y-auto bg-[var(--sr-surface)] px-4 pt-6 pb-28 text-[var(--sr-on-surface)]">
      <div className="mb-4 space-y-1">
        <h1 className="font-display-expressive text-[36px] font-extrabold leading-none">Discover</h1>
        <p className="text-sm text-[var(--sr-on-surface-variant)]">
          Jump straight into any desk or sub-topic.
        </p>
      </div>

      {/* Source toggle (full-bleed scroll container avoids clipping pressed/selected edge pills) */}
      <div className="no-scrollbar -mx-4 mb-4 flex gap-2 overflow-x-auto px-4 py-1.5">
        {ALL_SOURCES.map((s) => {
          const selected = s.id === sourceId;
          return (
            <button
              key={s.id}
              type="button"
              onClick={() => setSourceId(s.id)}
              className={`spring-morph rounded-full px-4 py-2 text-xs font-bold whitespace-nowrap active:scale-95 ${
                selected
                  ? 'bg-[var(--sr-primary)] text-[var(--sr-on-primary)]'
                  : 'border border-[var(--sr-outline-variant)] text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-high)]'
              }`}
            >
              {s.name}
            </button>
          );
        })}
      </div>

      <div className="space-y-3.5">
        {source.categories.map((cat, idx) => {
          const tone =
            idx % 3 === 0
              ? 'bg-[var(--sr-surface-high)]'
              : idx % 3 === 1
                ? 'bg-[var(--sr-secondary-container)]/70'
                : 'bg-[var(--sr-tertiary-container)]/55';
          return (
            <div
              key={`${source.id}_${cat.label}`}
              className={`spring-morph rounded-[26px] p-5 active:scale-[0.985] ${tone}`}
            >
              <button
                type="button"
                onClick={() => handleOpen(cat.root)}
                className="flex w-full items-center justify-between gap-3 text-left"
              >
                <span className="font-editorial text-[21px] font-bold text-[var(--sr-on-surface)]">
                  {cat.label}
                </span>
                <span className="text-xs font-bold text-[var(--sr-primary)] whitespace-nowrap">
                  {cat.children.length === 0 ? 'Open' : `${cat.children.length + 1} desks`}
                </span>
              </button>

              {cat.children.length > 0 && (
                <div className="mt-3 flex flex-wrap gap-2">
                  {cat.children.map((sub) => (
                    <button
                      key={sub.path}
                      type="button"
                      onClick={() => handleOpen(sub)}
                      className="spring-morph rounded-[14px] bg-[var(--sr-surface)]/85 px-3 py-1.5 text-xs font-semibold text-[var(--sr-on-surface)] hover:bg-[var(--sr-surface)] active:scale-95"
                    >
                      {sub.label}
                    </button>
                  ))}
                </div>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
}
