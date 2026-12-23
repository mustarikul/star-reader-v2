import { useEffect, useRef, useState } from 'react';
import { Bookmark } from 'lucide-react';
import { haptics } from '../utils/haptics';

interface BookmarkButtonProps {
  saved: boolean;
  onToggle: () => void;
  variant?: 'card' | 'overlay' | 'reader';
  className?: string;
}

/**
 * Generously sized (44px+) bookmark control with distinct add vs. remove
 * haptic pulses and expressive spring animations.
 */
export function BookmarkButton({
  saved,
  onToggle,
  variant = 'card',
  className = '',
}: BookmarkButtonProps) {
  const prevSaved = useRef(saved);
  const [anim, setAnim] = useState<'idle' | 'add' | 'remove'>('idle');
  const [ringKey, setRingKey] = useState(0);

  useEffect(() => {
    if (prevSaved.current === saved) return;
    prevSaved.current = saved;
    if (saved) {
      setAnim('add');
      setRingKey((k) => k + 1);
    } else {
      setAnim('remove');
    }
    const timer = window.setTimeout(() => setAnim('idle'), 480);
    return () => window.clearTimeout(timer);
  }, [saved]);

  const handleClick = (e: React.MouseEvent) => {
    e.stopPropagation();
    // Play distinct haptic matching the user's intent immediately on tap
    if (saved) haptics.bookmarkRemove();
    else haptics.bookmarkAdd();
    onToggle();
  };

  const baseStyles =
    variant === 'overlay'
      ? `bg-black/45 text-white backdrop-blur-md hover:bg-black/62 ${
          saved ? 'rounded-[15px] ring-2 ring-white/40' : 'rounded-full'
        }`
      : variant === 'reader'
        ? `${
            saved
              ? 'rounded-[15px] bg-[var(--sr-primary)] text-[var(--sr-on-primary)]'
              : 'rounded-full bg-[var(--sr-surface-container)]/90 text-[var(--sr-on-surface)] hover:bg-[var(--sr-surface-highest)]'
          }`
        : `${
            saved
              ? 'rounded-[14px] bg-[var(--sr-primary-container)] text-[var(--sr-primary)]'
              : 'rounded-full text-[var(--sr-on-surface-variant)]/80 hover:bg-[var(--sr-surface-highest)]'
          }`;

  return (
    <button
      type="button"
      onClick={handleClick}
      aria-label={saved ? 'Remove bookmark' : 'Save story'}
      aria-pressed={saved}
      className={`spring-morph relative flex h-11 w-11 shrink-0 items-center justify-center active:scale-90 ${baseStyles} ${className}`}
    >
      {ringKey > 0 && anim === 'add' && (
        <span
          key={ringKey}
          aria-hidden="true"
          className={`animate-bookmark-ring pointer-events-none absolute inset-0 rounded-full border-2 ${
            variant === 'overlay' ? 'border-white' : 'border-[var(--sr-primary)]'
          }`}
        />
      )}
      <Bookmark
        className={`h-[19px] w-[19px] ${saved ? 'fill-current' : ''} ${
          anim === 'add'
            ? 'animate-bookmark-add'
            : anim === 'remove'
              ? 'animate-bookmark-remove'
              : ''
        }`}
        strokeWidth={saved ? 2.2 : 1.95}
      />
    </button>
  );
}
