export function WavyProgressBar({
  progress,
  smooth = false,
}: {
  progress: number;
  smooth?: boolean;
}) {
  const pct = Math.max(0, Math.min(100, progress * 100));
  const animate = pct > 0 && pct < 100;

  return (
    <div className="relative h-2 w-full overflow-hidden px-4" aria-hidden="true">
      <div className="relative flex h-full w-full items-center">
        {/* Track */}
        <div className="h-[3px] w-full rounded-full bg-[var(--sr-surface-highest)]" />
        {/* Clipped sinusoidal active wave */}
        <div
          className={`absolute left-0 top-0 h-full overflow-hidden ${
            smooth ? 'transition-[width] duration-150 ease-out' : ''
          }`}
          style={{ width: `${pct}%` }}
        >
          <svg
            className={`h-full w-[420px] max-w-none text-[var(--sr-primary)] ${
              animate ? 'animate-wave-shift' : ''
            }`}
            viewBox="0 0 420 8"
            fill="none"
            preserveAspectRatio="none"
          >
            <path
              d="M0 4 Q 6 0.8, 12 4 T 24 4 T 36 4 T 48 4 T 60 4 T 72 4 T 84 4 T 96 4 T 108 4 T 120 4 T 132 4 T 144 4 T 156 4 T 168 4 T 180 4 T 192 4 T 204 4 T 216 4 T 228 4 T 240 4 T 252 4 T 264 4 T 276 4 T 288 4 T 300 4 T 312 4 T 324 4 T 336 4 T 348 4 T 360 4 T 372 4 T 384 4 T 396 4 T 408 4 T 420 4"
              stroke="currentColor"
              strokeWidth="2.6"
              strokeLinecap="round"
            />
          </svg>
        </div>
      </div>
    </div>
  );
}
