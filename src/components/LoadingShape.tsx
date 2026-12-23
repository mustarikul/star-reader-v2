import { useEffect, useState } from 'react';

const SAMPLES = 48;

// Polar shape functions matching Material 3 Expressive LoadingIndicator morph vocabulary
const SHAPE_FNS: Array<(theta: number) => number> = [
  // 1. SoftBurst (10-point soft star)
  (t) => 0.84 + 0.16 * Math.cos(10 * t),
  // 2. Cookie (8-lobe scalloped)
  (t) => 0.86 + 0.14 * Math.sin(8 * t),
  // 3. Clover (4-leaf soft)
  (t) => 0.72 + 0.28 * Math.pow(Math.abs(Math.cos(2 * t)), 0.7),
  // 4. Pill / Superellipse
  (t) => 1 / Math.pow(Math.pow(Math.abs(Math.cos(t)) / 1.0, 4) + Math.pow(Math.abs(Math.sin(t)) / 0.66, 4), 0.25),
  // 5. Rounded Pentagon
  (t) => {
    const sector = (2 * Math.PI) / 5;
    const a = ((t % sector) + sector) % sector - sector / 2;
    return 0.78 / Math.cos(a * 0.82);
  },
  // 6. Spark / 4-point diamond burst
  (t) => 0.68 + 0.32 * Math.pow(Math.cos(4 * t) * 0.5 + 0.5, 1.4),
  // 7. Scalloped Flower (6-petal)
  (t) => 0.8 + 0.2 * Math.cos(6 * t),
];

function lerp(a: number, b: number, t: number): number {
  return a + (b - a) * t;
}

function easeInOutCubic(x: number): number {
  return x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2;
}

function buildMorphPath(phase: number, cx = 24, cy = 24, radius = 17): string {
  const n = SHAPE_FNS.length;
  const wrapped = ((phase % n) + n) % n;
  const i0 = Math.floor(wrapped);
  const i1 = (i0 + 1) % n;
  const local = easeInOutCubic(Math.min(1, Math.max(0, (wrapped - i0) / 0.72)));
  const f0 = SHAPE_FNS[i0];
  const f1 = SHAPE_FNS[i1];

  const pts: Array<[number, number]> = [];
  for (let i = 0; i < SAMPLES; i++) {
    const theta = (i / SAMPLES) * Math.PI * 2;
    const r = lerp(f0(theta), f1(theta), local) * radius;
    pts.push([cx + Math.cos(theta) * r, cy + Math.sin(theta) * r]);
  }

  // Smooth closed quadratic spline through midpoints
  let d = '';
  for (let i = 0; i < SAMPLES; i++) {
    const curr = pts[i];
    const next = pts[(i + 1) % SAMPLES];
    const mx = (curr[0] + next[0]) / 2;
    const my = (curr[1] + next[1]) / 2;
    if (i === 0) {
      const prev = pts[SAMPLES - 1];
      d += `M ${(prev[0] + curr[0]) / 2} ${(prev[1] + curr[1]) / 2} `;
    }
    d += `Q ${curr[0].toFixed(2)} ${curr[1].toFixed(2)} ${mx.toFixed(2)} ${my.toFixed(2)} `;
  }
  return d + 'Z';
}

interface LoadingShapeProps {
  label?: string;
  size?: 'sm' | 'md' | 'lg';
  contained?: boolean;
  /** Optional determinate progress 0..1 (e.g. while pulling down to refresh) */
  progress?: number;
}

export function LoadingShape({
  label,
  size = 'md',
  contained = true,
  progress,
}: LoadingShapeProps) {
  const [phase, setPhase] = useState(0);

  useEffect(() => {
    if (typeof progress === 'number') return;
    let raf = 0;
    const start = performance.now();
    const tick = (now: number) => {
      const elapsed = (now - start) / 1000;
      setPhase(elapsed * 1.45);
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, [progress]);

  const activePhase = typeof progress === 'number' ? progress * (SHAPE_FNS.length - 1) : phase;
  const rotation = typeof progress === 'number' ? progress * 240 : phase * 42;
  const px = size === 'sm' ? 28 : size === 'lg' ? 56 : 44;
  const pathD = buildMorphPath(activePhase);

  const glyph = (
    <div
      className={`flex shrink-0 items-center justify-center rounded-full ${
        contained ? 'bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)]' : 'text-[var(--sr-primary)]'
      }`}
      style={{ width: px, height: px }}
    >
      <svg
        viewBox="0 0 48 48"
        className="h-[78%] w-[78%]"
        style={{ transform: `rotate(${rotation}deg)` }}
        aria-hidden="true"
      >
        <path d={pathD} fill="currentColor" />
      </svg>
    </div>
  );

  if (!label) {
    return (
      <div className="inline-flex items-center justify-center" role="status" aria-live="polite">
        {glyph}
        <span className="sr-only">Loading</span>
      </div>
    );
  }

  return (
    <div className="flex flex-col items-center justify-center gap-3 py-6" role="status" aria-live="polite">
      {glyph}
      <span className="text-sm font-semibold text-[var(--sr-on-surface-variant)]">{label}</span>
    </div>
  );
}
