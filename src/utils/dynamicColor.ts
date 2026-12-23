import type { CSSProperties } from 'react';

interface HSL {
  h: number; // 0..360
  s: number; // 0..100
  l: number; // 0..100
}

function rgbToHsl(r: number, g: number, b: number): HSL {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const d = max - min;
  let h = 0;
  const l = (max + min) / 2;
  const s = d === 0 ? 0 : d / (1 - Math.abs(2 * l - 1));
  if (d !== 0) {
    if (max === rn) h = ((gn - bn) / d) % 6;
    else if (max === gn) h = (bn - rn) / d + 2;
    else h = (rn - gn) / d + 4;
    h *= 60;
    if (h < 0) h += 360;
  }
  return { h, s: s * 100, l: l * 100 };
}

function hslToHex(h: number, s: number, l: number): string {
  const hh = ((h % 360) + 360) % 360;
  const ss = Math.max(0, Math.min(100, s)) / 100;
  const ll = Math.max(0, Math.min(100, l)) / 100;
  const c = (1 - Math.abs(2 * ll - 1)) * ss;
  const x = c * (1 - Math.abs(((hh / 60) % 2) - 1));
  const m = ll - c / 2;
  let r = 0;
  let g = 0;
  let b = 0;
  if (hh < 60) { r = c; g = x; }
  else if (hh < 120) { r = x; g = c; }
  else if (hh < 180) { g = c; b = x; }
  else if (hh < 240) { g = x; b = c; }
  else if (hh < 300) { r = x; b = c; }
  else { r = c; b = x; }
  const toHex = (v: number) =>
    Math.round((v + m) * 255)
      .toString(16)
      .padStart(2, '0');
  return `#${toHex(r)}${toHex(g)}${toHex(b)}`;
}

const seedCache = new Map<string, string>();

/** Extracts a vibrant dominant hex color from an article thumbnail via our same-origin proxy. */
export async function extractSeedColor(imageUrl: string | null): Promise<string | null> {
  if (!imageUrl) return null;
  const hit = seedCache.get(imageUrl);
  if (hit) return hit;

  try {
    const img = new Image();
    img.decoding = 'async';
    img.crossOrigin = 'anonymous';
    const proxied = `/api/image-proxy?url=${encodeURIComponent(imageUrl)}`;

    await new Promise<void>((resolve, reject) => {
      img.onload = () => resolve();
      img.onerror = () => reject(new Error('Image load failed'));
      img.src = proxied;
    });

    const canvas = document.createElement('canvas');
    const size = 28;
    canvas.width = size;
    canvas.height = size;
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (!ctx) return null;
    ctx.drawImage(img, 0, 0, size, size);
    const { data } = ctx.getImageData(0, 0, size, size);

    // Score pixels into 24 hue buckets to favor vibrant, representative editorial colors.
    const bins = Array.from({ length: 24 }, () => ({ w: 0, r: 0, g: 0, b: 0 }));
    let totalR = 0;
    let totalG = 0;
    let totalB = 0;
    let count = 0;

    for (let i = 0; i < data.length; i += 4) {
      const a = data[i + 3];
      if (a < 180) continue;
      const r = data[i];
      const g = data[i + 1];
      const b = data[i + 2];
      totalR += r;
      totalG += g;
      totalB += b;
      count++;

      const { h, s, l } = rgbToHsl(r, g, b);
      // Skip near-white, near-black, and muddy neutral pixels
      if (l < 14 || l > 88 || s < 14) continue;
      const binIdx = Math.floor(h / 15) % 24;
      const chromaBoost = Math.pow(s / 100, 1.35);
      const midToneBoost = 1 - Math.abs(l - 50) / 52;
      const weight = chromaBoost * Math.max(0.15, midToneBoost);
      bins[binIdx].w += weight;
      bins[binIdx].r += r * weight;
      bins[binIdx].g += g * weight;
      bins[binIdx].b += b * weight;
    }

    let best = bins[0];
    for (const bin of bins) {
      if (bin.w > best.w) best = bin;
    }

    let hex: string;
    if (best.w > 0.35) {
      const r = Math.round(best.r / best.w);
      const g = Math.round(best.g / best.w);
      const b = Math.round(best.b / best.w);
      const hsl = rgbToHsl(r, g, b);
      hex = hslToHex(hsl.h, Math.min(78, Math.max(42, hsl.s)), 44);
    } else if (count > 0) {
      const hsl = rgbToHsl(totalR / count, totalG / count, totalB / count);
      hex = hslToHex(hsl.h, Math.min(48, Math.max(24, hsl.s + 14)), 42);
    } else {
      return null;
    }

    seedCache.set(imageUrl, hex);
    return hex;
  } catch {
    return null;
  }
}

/** Builds scoped Material 3 Expressive tonal CSS variables from a seed hex color. */
export function buildTonalPalette(
  seedHex: string | null,
  isDark: boolean,
  amoled: boolean,
): CSSProperties | undefined {
  if (!seedHex) return undefined;
  const r = parseInt(seedHex.slice(1, 3), 16);
  const g = parseInt(seedHex.slice(3, 5), 16);
  const b = parseInt(seedHex.slice(5, 7), 16);
  if (Number.isNaN(r) || Number.isNaN(g) || Number.isNaN(b)) return undefined;

  const { h, s } = rgbToHsl(r, g, b);
  const primarySat = Math.min(78, Math.max(38, s));
  const secH = (h + 14) % 360;
  const terH = (h + 52) % 360;
  const neutSat = Math.min(24, Math.max(10, primarySat * 0.28));

  if (isDark) {
    return {
      '--sr-primary': hslToHex(h, Math.min(82, primarySat + 8), 80),
      '--sr-on-primary': hslToHex(h, primarySat, 18),
      '--sr-primary-container': hslToHex(h, primarySat * 0.85, 29),
      '--sr-on-primary-container': hslToHex(h, primarySat, 91),
      '--sr-secondary': hslToHex(secH, Math.min(42, primarySat * 0.55), 80),
      '--sr-on-secondary': hslToHex(secH, 28, 20),
      '--sr-secondary-container': hslToHex(secH, 28, 26),
      '--sr-on-secondary-container': hslToHex(secH, 45, 90),
      '--sr-tertiary': hslToHex(terH, 60, 78),
      '--sr-on-tertiary': hslToHex(terH, 50, 18),
      '--sr-tertiary-container': hslToHex(terH, 42, 26),
      '--sr-on-tertiary-container': hslToHex(terH, 68, 90),
      '--sr-background': amoled ? '#000000' : hslToHex(h, neutSat, 7),
      '--sr-surface': amoled ? '#000000' : hslToHex(h, neutSat, 7),
      '--sr-on-surface': hslToHex(h, 18, 92),
      '--sr-surface-variant': hslToHex(h, neutSat, 24),
      '--sr-on-surface-variant': hslToHex(h, 16, 78),
      '--sr-outline': hslToHex(h, 12, 58),
      '--sr-outline-variant': hslToHex(h, 16, 26),
      '--sr-surface-lowest': amoled ? '#000000' : hslToHex(h, neutSat, 5),
      '--sr-surface-low': amoled ? hslToHex(h, neutSat, 5) : hslToHex(h, neutSat, 10),
      '--sr-surface-container': amoled ? hslToHex(h, neutSat, 8) : hslToHex(h, neutSat, 13),
      '--sr-surface-high': amoled ? hslToHex(h, neutSat, 11) : hslToHex(h, neutSat, 16),
      '--sr-surface-highest': amoled ? hslToHex(h, neutSat, 15) : hslToHex(h, neutSat, 20),
    } as CSSProperties;
  }

  return {
    '--sr-primary': hslToHex(h, primarySat, 36),
    '--sr-on-primary': '#ffffff',
    '--sr-primary-container': hslToHex(h, Math.min(86, primarySat + 10), 90),
    '--sr-on-primary-container': hslToHex(h, primarySat, 14),
    '--sr-secondary': hslToHex(secH, Math.min(34, primarySat * 0.45), 38),
    '--sr-on-secondary': '#ffffff',
    '--sr-secondary-container': hslToHex(secH, Math.min(50, primarySat * 0.6), 91),
    '--sr-on-secondary-container': hslToHex(secH, 32, 16),
    '--sr-tertiary': hslToHex(terH, 56, 36),
    '--sr-on-tertiary': '#ffffff',
    '--sr-tertiary-container': hslToHex(terH, 74, 89),
    '--sr-on-tertiary-container': hslToHex(terH, 60, 14),
    '--sr-background': hslToHex(h, Math.max(16, neutSat), 98),
    '--sr-surface': hslToHex(h, Math.max(16, neutSat), 98),
    '--sr-on-surface': hslToHex(h, 20, 12),
    '--sr-surface-variant': hslToHex(h, neutSat + 6, 91),
    '--sr-on-surface-variant': hslToHex(h, 16, 32),
    '--sr-outline': hslToHex(h, 12, 50),
    '--sr-outline-variant': hslToHex(h, 20, 84),
    '--sr-surface-lowest': '#ffffff',
    '--sr-surface-low': hslToHex(h, Math.max(18, neutSat), 96),
    '--sr-surface-container': hslToHex(h, Math.max(18, neutSat), 94),
    '--sr-surface-high': hslToHex(h, Math.max(20, neutSat), 91),
    '--sr-surface-highest': hslToHex(h, Math.max(20, neutSat), 88),
  } as CSSProperties;
}
