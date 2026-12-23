import { Bookmark, Compass, Newspaper, Settings } from 'lucide-react';

export type MainTab = 'feed' | 'discover' | 'saved';

interface FloatingNavDockProps {
  activeTab: MainTab;
  savedCount: number;
  hasUpdate: boolean;
  onSelect: (tab: MainTab) => void;
  onOpenSettings: () => void;
}

function hapticTick() {
  try {
    navigator.vibrate?.(8);
  } catch {
    // Unsupported
  }
}

export function FloatingNavDock({
  activeTab,
  savedCount,
  hasUpdate,
  onSelect,
  onOpenSettings,
}: FloatingNavDockProps) {
  const items: Array<{ id: MainTab; label: string; icon: typeof Newspaper; badge?: boolean }> = [
    { id: 'feed', label: 'Feed', icon: Newspaper },
    { id: 'discover', label: 'Discover', icon: Compass },
    { id: 'saved', label: 'Saved', icon: Bookmark, badge: savedCount > 0 && activeTab !== 'saved' },
  ];

  return (
    <div className="pointer-events-none absolute inset-x-0 bottom-3.5 z-30 flex justify-center px-3">
      <nav
        aria-label="Primary navigation"
        className="pointer-events-auto flex items-center gap-1 rounded-full bg-[var(--sr-surface-highest)]/95 p-1.5 shadow-[0_10px_30px_-8px_rgba(35,25,25,0.28)] backdrop-blur-md ring-1 ring-[var(--sr-outline-variant)]/40"
      >
        {items.map(({ id, label, icon: Icon, badge }) => {
          const selected = activeTab === id;
          return (
            <button
              key={id}
              type="button"
              onClick={() => {
                hapticTick();
                onSelect(id);
              }}
              aria-current={selected ? 'page' : undefined}
              className={`spring-morph flex items-center gap-2 rounded-full py-2.5 text-[13px] font-bold whitespace-nowrap active:scale-95 ${
                selected
                  ? 'bg-[var(--sr-primary)] px-4 text-[var(--sr-on-primary)]'
                  : 'px-3 text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-high)]'
              }`}
            >
              <span className="relative">
                <Icon className="h-[19px] w-[19px]" strokeWidth={selected ? 2.2 : 1.9} />
                {badge && (
                  <span className="absolute -top-0.5 -right-0.5 h-2 w-2 rounded-full bg-[var(--sr-primary)]" />
                )}
              </span>
              {selected && <span>{label}</span>}
            </button>
          );
        })}

        <button
          type="button"
          onClick={() => {
            hapticTick();
            onOpenSettings();
          }}
          aria-label="Settings and updates"
          className="spring-morph relative flex h-10 w-10 items-center justify-center rounded-full text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-high)] active:scale-95"
        >
          <Settings className="h-[19px] w-[19px]" strokeWidth={1.9} />
          {hasUpdate && (
            <span className="absolute top-2 right-2 h-2 w-2 rounded-full bg-[var(--sr-primary)]" />
          )}
        </button>
      </nav>
    </div>
  );
}
