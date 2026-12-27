import dotenv from 'dotenv';
import express, { Request, Response } from 'express';
import path from 'path';
import { fileURLToPath } from 'url';
import * as cheerio from 'cheerio';
import { GoogleGenAI } from '@google/genai';
import {
  ALL_SOURCES,
  DAILY_STAR_SOURCE,
  NEW_AGE_SOURCE,
  TBS_SOURCE,
  type Article,
  type ArticleBlock,
  type ArticleDetail,
  type NewsSourceMeta,
} from './src/data/sources.ts';

dotenv.config();

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = 3000;
const UA =
  'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36';

const ID_SUFFIX = /-\d{6,9}$/;
const CAPTION_RE = /\b(photo|photos|illustration|collage|representational|courtesy|screengrab|file image)\b/i;
const CSS_URL_RE = /url\(['"]?([^'")]+)['"]?\)/;
const HEADING_TAG_RE = /^h[1-6]$/i;
const KEEP_LOWER = new Set(['and', 'of', 'the', 'in', 'on', 'for', 'to']);
const JUNK_PREFIX = [
  'advertisement',
  'read more',
  'also read',
  'related:',
  'related news',
  'related stories',
  "editor's pick",
  "editors' pick",
  'follow us on',
  'click here to',
  'while most comments will be posted',
  'published comments are readers',
];
const JUNK_HEADINGS = new Set([
  "editor's pick",
  "editors' pick",
  'editor pick',
  'related news',
  'related stories',
  'related articles',
  'related posts',
  'most read',
  'most viewed',
  'most popular',
  'popular',
  'popular news',
  'trending',
  'trending now',
  'more news',
  'more stories',
  'more on this',
  'more on this topic',
  'also read',
  'read more',
  'recommended',
  'you may also like',
  'latest news',
  'top news',
  'advertisement',
  'sponsored',
  'main navigation',
  'footer',
  'comments',
  'follow us',
  'subscribe',
  'newsletter',
  'share this',
  'print this',
]);
const JUNK_HEADING_PREFIXES = [
  'more from ',
  'read more',
  'also read',
  'related:',
  "editor's pick",
  "editors' pick",
];
const NOISE_SELECTORS = [
  'script',
  'style',
  'noscript',
  'nav',
  'footer',
  'form',
  'iframe',
  'figure',
  'aside',
  '[role="complementary"]',
  '[role="navigation"]',
  '[class*="sidebar"]',
  '[class*="block-rsi-popular"]',
  '[class*="most-viewed"]',
  '[class*="most-read"]',
  '[class*="editors-pick"]',
  '[class*="editor-pick"]',
  '[class*="related-news"]',
  '[class*="related-stories"]',
  '[class*="related-post"]',
  '[class*="na-inline-related"]',
  '[class*="hide-for-print"]',
  '[class*="double-line-title"]',
  '[class*="newsletter"]',
  '[class*="share-bar"]',
  '[class*="social-share"]',
  '[class*="sharethis-"]',
  '[class*="pane-related-news"]',
  '[class*="pane-most-popular"]',
  '[class*="related-topic"]',
  '[class*="dfp-tag-wrapper"]',
  '[class*="adf__wrapper"]',
  'img.adf_overlay_img',
  '[class*="advertisement"]',
  '[class*="ad-slot"]',
  '[class*="visually-hidden"]',
  '[class*="sr-only"]',
  '[id*="sidebar"]',
  '[id*="editors-pick"]',
  '[id*="most-read"]',
  '[id*="related-news"]',
  '[id^="div-gpt-ad-"]',
  '[id^="dfp-ad-"]',
  '#infinite-news-stream',
  '#right-sidebar-column',
].join(',');
const PLACEHOLDER_IMG_RE = /(?:lazy-empty|placeholder|spacer|blank\.(?:png|gif)|default(?:-md)?\.(?:jpe?g|png|webp))/i;
const NEW_AGE_ARTICLE_RE = /^\/post\/[^/]+\/\d+\/[^/?#]+\/?$/;
const NEW_AGE_HIGH_RES_RE = /_(?:medium|og)(\.(?:jpe?g|png|webp))(?=\?|$)/i;
const NEW_AGE_DEFAULT_IMG_RE = /\/files\/img\/default(?:-md)?\.(?:jpe?g|png|webp)/i;
const NEW_AGE_TITLE_PREFIX = 'New Age | ';
const NEW_AGE_GENERIC_DESC_PREFIX = 'new age, a dhaka-based leading english';
const NEW_AGE_JUNK_BODY_PREFIX = [
  'for all latest news, follow newage',
  'advertisement',
  'read more',
  'also read',
];
const GENERIC_AUTHORS = new Set(['newagebd', 'new age', 'new age bd']);
const INVISIBLE_RE = /[\u200B\u200C\u200D\u2060\uFEFF\u00AD]/g;
const SPACES_RE = /[\s\u00A0]+/g;
const TBS_BLOCKED = new Set([
  'bangla',
  'videos',
  'video',
  'podcast',
  'gallery',
  'infograph',
  'cartoons',
  'govt-ad',
  'job',
  'jobs',
  'tags',
  'author',
  'search',
  'user',
  'subscribe',
  'tbs-subscribe',
  'epaper',
  'events-calendar',
]);
const TBS_TITLE_SUFFIX = ' | The Business Standard';
const TBS_STYLE_PATH_RE = /(https:\/\/www\.tbsnews\.net\/sites\/default\/files)\/styles\/[^/]+\/public\//;
const REL_SHORT_RE = /^(\d+)\s?([mhdw])\b/i;

const SUMMARIZE_SYSTEM =
  'You summarise news articles for a busy reader. ' +
  'Use only facts stated in the article; never add outside knowledge. ' +
  'Write plain text with no markdown, no asterisks and no headings. ' +
  'Format exactly: first line is a single-sentence takeaway. Then a blank line. ' +
  'Then 3 to 5 lines that each start with the bullet character • and a space, ' +
  'giving the key facts (include names, numbers and dates). Then a blank line. ' +
  'Then one final line starting with "Why it matters: " and one sentence. ' +
  'Keep the whole answer under 130 words.';

// Simple in-memory TTL cache to avoid hammering news sites during preview browsing
const listingCache = new Map<string, { at: number; articles: Article[]; warning?: string }>();
const articleCache = new Map<string, { at: number; detail: ArticleDetail }>();
const LISTING_TTL_MS = 3 * 60_000;
const ARTICLE_TTL_MS = 10 * 60_000;

let geminiClient: GoogleGenAI | null = null;
function getGemini(): GoogleGenAI {
  if (!geminiClient) {
    geminiClient = new GoogleGenAI({
      apiKey: process.env.GEMINI_API_KEY,
      httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
    });
  }
  return geminiClient;
}

// Audio transcription and TTS require v1beta (SDK 3.0+ defaults to v1).
const audioAi = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  apiVersion: 'v1beta',
  httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
});

const GEMINI_TTS_VOICES = new Set([
  'Charon',
  'Kore',
  'Zephyr',
  'Orus',
  'Iapetus',
  'Erinome',
  'Schedar',
  'Sadaltager',
  'Rasalgethi',
  'Gacrux',
  'Sulafat',
  'Aoede',
  'Puck',
]);

function cleanText(s: string): string {
  return s.replace(INVISIBLE_RE, '').replace(SPACES_RE, ' ').trim();
}

function humanize(segment: string): string {
  return segment
    .split('-')
    .filter(Boolean)
    .map((w) => {
      if (KEEP_LOWER.has(w)) return w;
      if (w.length <= 3 && /^[a-z]+$/i.test(w)) return w.toUpperCase();
      return w.charAt(0).toUpperCase() + w.slice(1);
    })
    .join(' ');
}

function resolveUrl(raw: string, base: string): string {
  if (!raw) return '';
  if (raw.startsWith('http://') || raw.startsWith('https://')) return raw;
  if (raw.startsWith('//')) return `https:${raw}`;
  if (raw.startsWith('/')) return base + raw;
  try {
    return new URL(raw, base).toString();
  } catch {
    return '';
  }
}

function normalizeDailyStarUrl(raw: string): string | null {
  if (!raw) return null;
  const clean = raw.split('#')[0].split('?')[0].replace(/\/+$/, '');
  let parsed: URL;
  try {
    parsed = new URL(clean);
  } catch {
    return null;
  }
  if (parsed.hostname !== 'www.thedailystar.net' && parsed.hostname !== 'thedailystar.net') return null;
  const p = parsed.pathname;
  if (!ID_SUFFIX.test(p)) return null;
  if (p.startsWith('/author/') || p.startsWith('/star-multimedia') || p.includes('todays-gallery')) {
    return null;
  }
  return `${DAILY_STAR_SOURCE.baseUrl}${p}`;
}

function normalizeTbsUrl(raw: string): string | null {
  if (!raw) return null;
  const clean = raw.split('#')[0].split('?')[0].replace(/\/+$/, '');
  let parsed: URL;
  try {
    parsed = new URL(clean);
  } catch {
    return null;
  }
  if (parsed.hostname !== 'www.tbsnews.net' && parsed.hostname !== 'tbsnews.net') return null;
  const segs = parsed.pathname.replace(/^\/+|\/+$/g, '').split('/').filter(Boolean);
  if (segs.length < 2 || TBS_BLOCKED.has(segs[0])) return null;
  const last = segs[segs.length - 1];
  const hyphens = (last.match(/-/g) || []).length;
  if (!ID_SUFFIX.test(parsed.pathname) && hyphens < 5) return null;
  return `${TBS_SOURCE.baseUrl}${parsed.pathname}`;
}

function normalizeNewAgeUrl(raw: string): string | null {
  if (!raw) return null;
  const clean = raw.split('#')[0].split('?')[0].replace(/\/+$/, '');
  let parsed: URL;
  try {
    parsed = new URL(clean);
  } catch {
    return null;
  }
  if (parsed.hostname !== 'www.newagebd.net' && parsed.hostname !== 'newagebd.net') return null;
  if (!NEW_AGE_ARTICLE_RE.test(parsed.pathname)) return null;
  return `${NEW_AGE_SOURCE.baseUrl}${parsed.pathname}`;
}

function cleanNewAgeImage(raw: string | null | undefined, base = NEW_AGE_SOURCE.baseUrl): string | null {
  const u = resolveUrl((raw ?? '').trim(), base);
  if (!u.startsWith('http')) return null;
  if (u.toLowerCase().includes('lazy-empty') || NEW_AGE_DEFAULT_IMG_RE.test(u)) return null;
  return u;
}

function highResNewAge(url: string): string {
  if (NEW_AGE_DEFAULT_IMG_RE.test(url)) return url;
  return url.replace(NEW_AGE_HIGH_RES_RE, '$1');
}

function highResTbs(url: string): string {
  return url.replace(TBS_STYLE_PATH_RE, '$1/');
}

function cleanTbsImage(raw: string | null | undefined, base = TBS_SOURCE.baseUrl): string | null {
  const u = resolveUrl((raw ?? '').trim(), base);
  if (!u.startsWith('http')) return null;
  const lower = u.toLowerCase();
  if (lower.includes('tbsad.pages.dev') || lower.includes('sharethis.com') || lower.includes('facebook.com')) {
    return null;
  }
  return u;
}

function parseShortRelativeTime(text: string, now = Date.now()): number {
  const m = REL_SHORT_RE.exec(text.trim());
  if (!m) return 0;
  const n = Number.parseInt(m[1], 10);
  if (!Number.isFinite(n)) return 0;
  const unit = m[2].toLowerCase();
  const mult = unit === 'm' ? 60_000 : unit === 'h' ? 3_600_000 : unit === 'd' ? 86_400_000 : 7 * 86_400_000;
  return now - n * mult;
}

function normalizeArticleUrl(raw: string): { url: string; source: NewsSourceMeta } | null {
  const ds = normalizeDailyStarUrl(raw);
  if (ds) return { url: ds, source: DAILY_STAR_SOURCE };
  const tbs = normalizeTbsUrl(raw);
  if (tbs) return { url: tbs, source: TBS_SOURCE };
  const na = normalizeNewAgeUrl(raw);
  if (na) return { url: na, source: NEW_AGE_SOURCE };
  return null;
}

function categoryOfUrl(sourceId: 'ds' | 'tbs' | 'na', url: string): string {
  try {
    const segs = new URL(url).pathname.replace(/^\/+|\/+$/g, '').split('/').filter(Boolean);
    if (sourceId === 'na') {
      if (segs.length >= 3 && segs[0] === 'post') {
        return humanize(segs[1]);
      }
      return 'News';
    }
    const dirSegs = segs.slice(0, -1);
    if (sourceId === 'ds') {
      const filtered = dirSegs.filter((s) => s !== 'news');
      const pick = filtered.length >= 2 ? filtered[1] : filtered[0] ?? 'news';
      return humanize(pick);
    }
    return humanize(dirSegs[dirSegs.length - 1] ?? 'news');
  } catch {
    return 'News';
  }
}

function dedupeArticles(incoming: Article[]): Article[] {
  const seen = new Set<string>();
  const out: Article[] = [];
  for (const a of incoming) {
    const slug = a.url.replace(/\/+$/, '').split('/').pop()?.replace(ID_SUFFIX, '') ?? '';
    const normTitle = a.title.toLowerCase().replace(/[^a-z0-9]/g, '');
    const k1 = `${a.source}:s:${slug}`;
    const k2 = `${a.source}:t:${normTitle}`;
    if (seen.has(k1) || seen.has(k2)) continue;
    seen.add(k1);
    seen.add(k2);
    out.push(a);
  }
  return out;
}

function imageOf($: cheerio.CheerioAPI, el: cheerio.Cheerio<any>, base: string): string | null {
  let src = '';
  const img = el.find('img').first();
  if (img.length) {
    // Prefer real lazy-loaded URLs over placeholder src values (e.g. lazy-empty.png).
    for (const attr of ['data-src', 'data-original', 'data-lazy-src', 'src']) {
      const v = img.attr(attr)?.trim() ?? '';
      if (v && !v.startsWith('data:')) {
        const resolved = resolveUrl(v, base);
        if (resolved && !PLACEHOLDER_IMG_RE.test(resolved)) {
          src = resolved;
          break;
        }
      }
    }
    if (!src) {
      for (const attr of ['srcset', 'data-srcset']) {
        const first = (img.attr(attr) ?? '').split(',')[0]?.trim().split(/\s+/)[0] ?? '';
        if (first) {
          src = resolveUrl(first, base);
          break;
        }
      }
    }
  }
  if (!src) {
    const first = (el.find('source[srcset]').first().attr('srcset') ?? '')
      .split(',')[0]
      ?.trim()
      .split(/\s+/)[0] ?? '';
    if (first) src = resolveUrl(first, base);
  }
  if (!src) {
    const style = el.find('[style*="url"]').first().attr('style') ?? '';
    const m = CSS_URL_RE.exec(style);
    if (m?.[1]) src = resolveUrl(m[1], base);
  }
  return src.startsWith('http') ? src : null;
}

async function fetchHtml(url: string): Promise<string> {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 15_000);
  try {
    const res = await fetch(url, {
      headers: {
        'User-Agent': UA,
        'Accept-Language': 'en-US,en;q=0.9',
        Accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
      },
      redirect: 'follow',
      signal: controller.signal,
    });
    if (!res.ok) {
      throw new Error(`HTTP ${res.status}`);
    }
    return await res.text();
  } finally {
    clearTimeout(timeout);
  }
}

async function loadSourceSection(source: NewsSourceMeta, sectionPath: string, page: number): Promise<Article[]> {
  if (!sectionPath.startsWith('/') || sectionPath.startsWith('//')) {
    throw new Error('Invalid section path');
  }
  const safePath = sectionPath.split('?')[0].split('#')[0];
  let url: string;
  if (source.id === 'na') {
    // /latest renders all 87 stories statically with no pagination; only /articlelist/* paginates (?page=2, 3...).
    const isPaginated = safePath.startsWith('/articlelist/');
    if (!isPaginated && page > 0) return [];
    url = `${source.baseUrl}${safePath}${isPaginated && page > 0 ? `?page=${page + 1}` : ''}`;
  } else if (source.id === 'tbs') {
    // /latest renders all cards statically on one page; ?page=N returns the exact same cards.
    if (safePath === '/latest' && page > 0) return [];
    url = `${source.baseUrl}${safePath}${page > 0 ? `?page=${page}` : ''}`;
  } else {
    url = `${source.baseUrl}${safePath}${page > 0 ? `?page=${page}` : ''}`;
  }

  const html = await fetchHtml(url);
  const $ = cheerio.load(html);

  if (source.id === 'na') {
    const cards = $('.block-area .card-hover');
    if (cards.length > 0) {
      const out: Article[] = [];
      cards.each((_, cardNode) => {
        const card = $(cardNode);
        const a = card.find('h4 > a[href]').first();
        if (!a.length) return;
        const norm = normalizeNewAgeUrl(resolveUrl(a.attr('href') ?? '', source.baseUrl));
        if (!norm) return;
        const title = cleanText(a.text()) || cleanText(a.attr('title') ?? '');
        if (!title) return;
        const img = card.find('img').first();
        const rawImg = img.attr('data-src')?.trim() || img.attr('src')?.trim() || '';
        const imageUrl = cleanNewAgeImage(rawImg, source.baseUrl);
        const badge = cleanText(card.find('span.badge').first().text());
        const timeText = cleanText(card.find('time').first().text());
        const parsedTime = timeText ? Date.parse(timeText) : Number.NaN;
        out.push({
          url: norm,
          title,
          imageUrl,
          category: badge || categoryOfUrl('na', norm),
          source: 'na',
          publishedAt: Number.isFinite(parsedTime) ? parsedTime : 0,
        });
      });
      return dedupeArticles(out).slice(0, 90);
    }
  }

  if (source.id === 'tbs') {
    const cards = $('.view-todays-news .view-content .card.relative');
    if (cards.length > 0) {
      const now = Date.now();
      const out: Article[] = [];
      cards.each((_, cardNode) => {
        const card = $(cardNode);
        const a = card.find('h3.card-title > a[href]').first();
        if (!a.length) return;
        const norm = normalizeTbsUrl(resolveUrl(a.attr('href') ?? '', source.baseUrl));
        if (!norm) return;
        const title = cleanText(a.text());
        if (!title) return;
        const img = card.find('img').first();
        const rawImg =
          img.attr('data-src')?.trim() ||
          img.attr('src')?.trim() ||
          (card.find('source[data-srcset]').first().attr('data-srcset') ?? '')
            .split(',')[0]
            ?.trim()
            .split(/\s+/)[0] ||
          (card.find('source[srcset]').first().attr('srcset') ?? '')
            .split(',')[0]
            ?.trim()
            .split(/\s+/)[0] ||
          '';
        const imageUrl = cleanTbsImage(rawImg, source.baseUrl);
        const dateText = cleanText(card.find('.card-section > .date').first().text());
        const publishedAt = dateText ? parseShortRelativeTime(dateText, now) : 0;
        out.push({
          url: norm,
          title,
          imageUrl,
          category: categoryOfUrl('tbs', norm),
          source: 'tbs',
          publishedAt,
        });
      });
      return dedupeArticles(out).slice(0, 90);
    }
  }

  const normalize =
    source.id === 'ds'
      ? normalizeDailyStarUrl
      : source.id === 'na'
        ? normalizeNewAgeUrl
        : normalizeTbsUrl;

  const drafts = new Map<string, { heading: string; plain: string; image: string | null }>();
  $('a[href]').each((_, node) => {
    const a = $(node);
    const href = resolveUrl(a.attr('href') ?? '', source.baseUrl);
    const norm = normalize(href);
    if (!norm) return;

    let d = drafts.get(norm);
    if (!d) {
      d = { heading: '', plain: '', image: null };
      drafts.set(norm, d);
    }
    if (!d.image) {
      d.image = imageOf($, a, source.baseUrl);
    }

    let headingEl = a.find('h1,h2,h3,h4,h5,h6').first();
    if (!headingEl.length) {
      const parentHeading = a.parents().filter((_, p) => HEADING_TAG_RE.test((p as any).tagName ?? '')).first();
      if (parentHeading.length) headingEl = parentHeading;
    }

    if (headingEl.length) {
      const t = cleanText(headingEl.text());
      if (!d.heading && t.length >= 15) d.heading = t;
    } else if (!d.plain) {
      const t = cleanText(a.text());
      if (t.length >= 15 && !CAPTION_RE.test(t) && !t.startsWith('/') && !t.includes('://')) {
        d.plain = t;
      }
    }
  });

  const articles: Article[] = [];
  for (const [articleUrl, d] of drafts.entries()) {
    const title = d.heading || d.plain;
    if (!title) continue;
    articles.push({
      url: articleUrl,
      title,
      imageUrl: source.id === 'na' ? cleanNewAgeImage(d.image, source.baseUrl) : d.image,
      category: categoryOfUrl(source.id, articleUrl),
      source: source.id,
      publishedAt: 0,
    });
  }

  return dedupeArticles(articles).slice(0, source.id === 'na' ? 90 : 60);
}

function isLinkOnly($: cheerio.CheerioAPI, el: cheerio.Cheerio<any>): boolean {
  const t = el.text().trim();
  return t.length > 0 && el.find('a').text().trim() === t;
}

function hasNestedList(el: cheerio.Cheerio<any>): boolean {
  return el.children('ul,ol').length > 0;
}

function prettyDate(raw: string | null): string | null {
  if (!raw) return null;
  const parsed = new Date(raw);
  if (Number.isNaN(parsed.getTime())) return raw;
  return parsed.toLocaleString('en-US', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  });
}

function normalizeApostrophes(s: string): string {
  return s.replace(/[\u2018\u2019]/g, "'");
}

function isJunkPrefixText(text: string): boolean {
  const norm = normalizeApostrophes(text).toLowerCase();
  return JUNK_PREFIX.some((p) => norm.startsWith(p));
}

function isJunkHeadingText(text: string): boolean {
  const norm = normalizeApostrophes(text).toLowerCase().replace(/[:\s]+$/, '');
  if (JUNK_HEADINGS.has(norm)) return true;
  return JUNK_HEADING_PREFIXES.some((p) => norm.startsWith(p));
}

function extractAuthorName(value: unknown): string | null {
  if (typeof value === 'string') {
    const cleaned = cleanText(value);
    return cleaned && !GENERIC_AUTHORS.has(cleaned.toLowerCase()) ? cleaned : null;
  }
  if (Array.isArray(value)) {
    for (const item of value) {
      const found = extractAuthorName(item);
      if (found) return found;
    }
    return null;
  }
  if (value && typeof value === 'object' && 'name' in value) {
    const name = (value as { name?: unknown }).name;
    if (typeof name === 'string') {
      const cleaned = cleanText(name);
      return cleaned && !GENERIC_AUTHORS.has(cleaned.toLowerCase()) ? cleaned : null;
    }
  }
  return null;
}

function extractJsonLdMeta($: cheerio.CheerioAPI): { date: string | null; author: string | null } {
  let foundDate: string | null = null;
  let foundAuthor: string | null = null;

  const inspect = (node: unknown, preferArticle: boolean) => {
    if (!node) return;
    if (Array.isArray(node)) {
      for (const item of node) inspect(item, preferArticle);
      return;
    }
    if (typeof node === 'object') {
      const obj = node as Record<string, unknown>;
      const typeStr = String(obj['@type'] ?? '');
      const isArticle = /article|blogposting/i.test(typeStr);
      if (isArticle || !preferArticle) {
        if (typeof obj.datePublished === 'string' && obj.datePublished.trim() && (!foundDate || isArticle)) {
          foundDate = cleanText(obj.datePublished);
        }
        const authorName = extractAuthorName(obj.author);
        if (authorName && (!foundAuthor || isArticle)) {
          foundAuthor = authorName;
        }
      }
      if (obj['@graph']) inspect(obj['@graph'], true);
    }
  };

  $('script[type="application/ld+json"]').each((_, el) => {
    const raw = $(el).contents().text().trim();
    if (!raw) return;
    try {
      const parsed = JSON.parse(raw);
      inspect(parsed, true);
      if (!foundDate) inspect(parsed, false);
    } catch {
      if (!foundDate) {
        const m = /"datePublished"\s*:\s*"([^"]+)"/.exec(raw);
        if (m?.[1]) foundDate = cleanText(m[1]);
      }
    }
  });

  return { date: foundDate, author: foundAuthor };
}

async function loadArticleDetail(rawUrl: string): Promise<ArticleDetail> {
  const matched = normalizeArticleUrl(rawUrl);
  if (!matched) {
    throw new Error('Only The Daily Star, The Business Standard, and New Age article URLs are supported.');
  }
  const { url, source } = matched;
  const cached = articleCache.get(url);
  if (cached && Date.now() - cached.at < ARTICLE_TTL_MS) {
    return cached.detail;
  }

  const html = await fetchHtml(url);
  const $ = cheerio.load(html);
  const suffix =
    source.id === 'ds'
      ? ' | The Daily Star'
      : source.id === 'na'
        ? ' | New Age'
        : ' | The Business Standard';

  const jsonLd = extractJsonLdMeta($);

  const meta = (...selectors: string[]): string | null => {
    for (const s of selectors) {
      const val = $(s).first().attr('content');
      if (val) {
        const cleaned = cleanText(val);
        if (cleaned) return cleaned;
      }
    }
    return null;
  };

  if (source.id === 'na') {
    const rawTitle =
      cleanText($('h1.entry-title').first().text()) ||
      meta('meta[property="og:title"]') ||
      cleanText($('h1').first().text());
    const strippedTitle = rawTitle.startsWith(NEW_AGE_TITLE_PREFIX)
      ? rawTitle.slice(NEW_AGE_TITLE_PREFIX.length)
      : rawTitle;
    const title = cleanText(strippedTitle);

    // Prefer full-size hero figure img over the 700x315 _og.jpg meta image.
    const heroSrc = cleanNewAgeImage($('figure.post-image img').first().attr('src'));
    const ogImg = cleanNewAgeImage(meta('meta[property="og:image"]'));
    const imageUrl = heroSrc ?? (ogImg ? highResNewAge(ogImg) : null);

    // Ignore generic site boilerplate in og:description.
    const deck = cleanText($('.post-title > p.text-black-50').first().text()) || null;
    const rawMetaDesc = meta('meta[property="og:description"]', 'meta[name="description"]');
    const metaDesc =
      rawMetaDesc && !rawMetaDesc.toLowerCase().startsWith(NEW_AGE_GENERIC_DESC_PREFIX)
        ? rawMetaDesc
        : null;
    const standfirst = deck ?? metaDesc;

    const attrBox = $('.post-atribute').first();
    const author =
      cleanText(attrBox.find('span.d-block.d-sm-inline, .text-muted span').first().text()) ||
      jsonLd.author ||
      null;
    const rawTime = attrBox.find('time[datetime]').first().attr('datetime')?.trim() || jsonLd.date || null;
    const published = prettyDate(rawTime);
    const category =
      cleanText($('.post-title a.btn-na').first().text()) || categoryOfUrl('na', url);

    const bodyRoot = $('div.post-content').first();
    if (bodyRoot.length) {
      bodyRoot
        .find(
          'script,style,noscript,iframe,figure,aside,.my-2,.mobile-ad-top-right,' +
            '[id^="div-gpt-ad-"],.na-inline-related-box,ins.adsbygoogle,.entry-footer,.hide-for-print',
        )
        .remove();
      const seen = new Set<string>();
      const blocks: ArticleBlock[] = [];
      bodyRoot.find('p, h2, h3, li, blockquote').each((_, node) => {
        const el = $(node);
        const tag = node.tagName.toLowerCase();
        const text = cleanText(el.text());
        if (text.length < 2 || seen.has(text)) return;
        const lower = text.toLowerCase();
        if (NEW_AGE_JUNK_BODY_PREFIX.some((p) => lower.startsWith(p))) return;
        if (tag === 'h2' || tag === 'h3') {
          if (text.length >= 3 && text.length <= 140) {
            seen.add(text);
            blocks.push({ text, heading: true });
          }
        } else if (tag === 'li') {
          seen.add(text);
          blocks.push({ text, bullet: true });
        } else {
          seen.add(text);
          blocks.push({ text });
        }
      });
      if (blocks.length > 0) {
        const detail: ArticleDetail = {
          url,
          title: title || 'Untitled',
          imageUrl,
          category,
          source: 'na',
          standfirst,
          published,
          author,
          blocks,
        };
        articleCache.set(url, { at: Date.now(), detail });
        return detail;
      }
    }
  }

  if (source.id === 'tbs') {
    // Avoid global h1: some TBS feature/opinion bodies contain an <h1> inside .section-content.
    const rawTitle =
      cleanText($('article.node > header > h1').first().text()) ||
      cleanText($('[itemprop="headline"]').first().text()) ||
      meta('meta[property="og:title"]') ||
      cleanText($('h1').first().text());
    const title = cleanText(
      rawTitle.endsWith(TBS_TITLE_SUFFIX) ? rawTitle.slice(0, -TBS_TITLE_SUFFIX.length) : rawTitle,
    );

    // Real hero <img> has class "adf-overlay", so exclude only img.adf_overlay_img.
    const heroImg = $('article.node .featured-image img').not('.adf_overlay_img').first();
    const rawHero =
      heroImg.attr('data-src')?.trim() ||
      heroImg.attr('src')?.trim() ||
      meta('meta[property="og:image"]') ||
      '';
    const cleanedHero = cleanTbsImage(rawHero, source.baseUrl);
    const imageUrl = cleanedHero ? highResTbs(cleanedHero) : null;

    const standfirst =
      cleanText($('article.node > h2.intro').first().text()) ||
      meta('meta[property="og:description"]', 'meta[name="description"]');

    const author =
      cleanText($('.pane-news-details-left .author-name a').first().text()) ||
      cleanText($('article.node > .author-section .author-name a').first().text()) ||
      jsonLd.author ||
      null;

    const rawTime =
      meta('meta[property="article:published_time"]', 'meta[itemprop="datePublished"]') ||
      jsonLd.date ||
      null;
    const published = prettyDate(rawTime);

    const category =
      cleanText($('h2.news-details-cat > a').first().text()) || categoryOfUrl('tbs', url);

    const bodyRoot = $('article.node > div.section-content').first();
    if (bodyRoot.length) {
      bodyRoot
        .find(
          'div.hide-for-print,.dfp-tag-wrapper,[id^="dfp-ad-"],' +
            'script,style,noscript,iframe,img.adf_overlay_img,.adf__wrapper,script#adf-marker-tbs',
        )
        .remove();
      bodyRoot.find('h4').each((_, el) => {
        if ($(el).find('a[href*="news.google.com"]').length) $(el).remove();
      });

      const seen = new Set<string>();
      const blocks: ArticleBlock[] = [];
      bodyRoot.find('h1, h2, h3, p, li, blockquote').each((_, node) => {
        const el = $(node);
        const tag = node.tagName.toLowerCase();
        const text = cleanText(el.text());
        if (text.length < 2 || seen.has(text)) return;
        if (tag === 'h1' || tag === 'h2' || tag === 'h3') {
          if (text.length >= 3 && text.length <= 140) {
            seen.add(text);
            blocks.push({ text, heading: true });
          }
        } else if (tag === 'li') {
          seen.add(text);
          blocks.push({ text, bullet: true });
        } else if (tag === 'p') {
          const strongText = cleanText(el.find('strong').first().text());
          const isSubhead =
            strongText.length > 0 &&
            strongText === text &&
            text.length >= 3 &&
            text.length <= 80 &&
            !text.endsWith('.') &&
            !/^disclaimer/i.test(text);
          seen.add(text);
          blocks.push(isSubhead ? { text, heading: true } : { text });
        } else {
          seen.add(text);
          blocks.push({ text });
        }
      });

      if (blocks.length > 0) {
        const detail: ArticleDetail = {
          url,
          title: title || 'Untitled',
          imageUrl,
          category,
          source: 'tbs',
          standfirst,
          published,
          author,
          blocks,
        };
        articleCache.set(url, { at: Date.now(), detail });
        return detail;
      }
    }
  }

  const rawTitle = meta('meta[property="og:title"]') ?? cleanText($('h1').first().text());
  const strippedNaPrefix =
    source.id === 'na' && rawTitle.startsWith(NEW_AGE_TITLE_PREFIX)
      ? rawTitle.slice(NEW_AGE_TITLE_PREFIX.length)
      : rawTitle;
  const title = cleanText(
    strippedNaPrefix.endsWith(suffix) ? strippedNaPrefix.slice(0, -suffix.length) : strippedNaPrefix,
  );
  const rawImg = meta('meta[property="og:image"]');
  const imageUrl = source.id === 'na' ? (cleanNewAgeImage(rawImg) ? highResNewAge(rawImg!) : null) : rawImg;
  const rawStandfirst = meta('meta[property="og:description"]', 'meta[name="description"]');
  const standfirst =
    source.id === 'na' && rawStandfirst?.toLowerCase().startsWith(NEW_AGE_GENERIC_DESC_PREFIX)
      ? null
      : rawStandfirst;
  const published = prettyDate(
    meta(
      'meta[property="article:published_time"]',
      'meta[name="publish-date"]',
      'meta[itemprop="datePublished"]',
      'meta[property="og:article:published_time"]',
    ) ??
      jsonLd.date ??
      $(
        'article time[datetime], main time[datetime], [class*="node-content"] time[datetime], [class*="article-meta"] time[datetime], [class*="byline"] time[datetime]',
      )
        .first()
        .attr('datetime') ??
      null,
  );
  const author =
    (meta('meta[name="author"]', 'meta[property="article:author"]') ??
      jsonLd.author ??
      cleanText(
        $('article a[href*="/author/"], [class*="node-content"] a[href*="/author/"], a[href*="/author/"]')
          .first()
          .text(),
      )) ||
    null;

  // Match Html.kt body extraction heuristic (strip sidebar/Editor's Pick/Related News first)
  $(NOISE_SELECTORS).remove();
  const isBody = (node: any): boolean => {
    const el = $(node);
    const t = cleanText(el.text());
    if (t.length < 30) return false;
    if (isJunkPrefixText(t)) return false;
    if (isLinkOnly($, el)) return false;
    if (node.tagName === 'li' && hasNestedList(el)) return false;
    return true;
  };

  const items = $('p, li').filter((_, node) => isBody(node));
  if (!items.length) {
    throw new Error("Couldn't read the article text.");
  }

  let total = 0;
  let longestEl: any = null;
  let longestLen = -1;
  items.each((_, node) => {
    const len = cleanText($(node).text()).length;
    total += len;
    if (len > longestLen) {
      longestLen = len;
      longestEl = node;
    }
  });

  let container = $(longestEl).parent();
  while (container.length) {
    let sum = 0;
    container.find('p, li').each((_, node) => {
      if (isBody(node)) sum += cleanText($(node).text()).length;
    });
    const parent = container.parent();
    if (sum >= total * 0.8 || !parent.length || (parent[0] as any).tagName === 'html') break;
    container = parent;
  }

  const nodes = container.find('p, li, h2, h3').toArray();
  const first = nodes.findIndex((n) => (n.tagName === 'p' || n.tagName === 'li') && isBody(n));
  let last = -1;
  for (let i = nodes.length - 1; i >= 0; i--) {
    const n = nodes[i];
    if ((n.tagName === 'p' || n.tagName === 'li') && isBody(n)) {
      last = i;
      break;
    }
  }
  if (first < 0 || last < first) {
    throw new Error("Couldn't read the article text.");
  }

  const seenText = new Set<string>();
  const blocks: ArticleBlock[] = [];
  for (const n of nodes.slice(first, last + 1)) {
    const el = $(n);
    const t = cleanText(el.text());
    if (!t || seenText.has(t)) continue;
    const tag = n.tagName.toLowerCase();
    if (tag === 'p' || tag === 'li') {
      if (t.length < 2) continue;
      if (isJunkPrefixText(t)) continue;
      if (isLinkOnly($, el) || (tag === 'li' && hasNestedList(el))) continue;
      seenText.add(t);
      blocks.push({ text: t, bullet: tag === 'li' });
    } else if (t.length >= 3 && t.length <= 120 && !isJunkHeadingText(t)) {
      seenText.add(t);
      blocks.push({ text: t, heading: true });
    }
  }

  if (!blocks.length) {
    throw new Error("Couldn't read the article text.");
  }

  const detail: ArticleDetail = {
    url,
    title: title || 'Untitled',
    imageUrl,
    category: categoryOfUrl(source.id, url),
    source: source.id,
    standfirst,
    published,
    author,
    blocks,
  };
  articleCache.set(url, { at: Date.now(), detail });
  return detail;
}

const app = express();
app.use(express.json({ limit: '1mb' }));

// GET /api/feed?source=all|ds|tbs&path=/&page=0&force=0
app.get('/api/feed', async (req: Request, res: Response) => {
  try {
    const sourceParam = String(req.query.source ?? 'all');
    const pathParam = String(req.query.path ?? '/');
    const page = Math.max(0, Math.min(20, Number.parseInt(String(req.query.page ?? '0'), 10) || 0));
    const force = req.query.force === '1';

    const cacheKey = `${sourceParam}:${pathParam}:${page}`;
    const cached = listingCache.get(cacheKey);
    if (!force && cached && Date.now() - cached.at < LISTING_TTL_MS) {
      res.json({ articles: cached.articles, updatedAt: cached.at, warning: cached.warning ?? null });
      return;
    }

    if (sourceParam === 'all') {
      const results = await Promise.allSettled(
        ALL_SOURCES.map((s) => loadSourceSection(s, s.home.path, page)),
      );
      const lists: Article[][] = [];
      const failedNames: string[] = [];
      results.forEach((r, idx) => {
        if (r.status === 'fulfilled' && r.value.length > 0) {
          lists.push(r.value);
        } else {
          failedNames.push(ALL_SOURCES[idx].shortName);
        }
      });
      if (!lists.length) {
        res.status(502).json({ error: 'Could not reach news sources right now. Please try again.' });
        return;
      }
      const merged: Article[] = [];
      let i = 0;
      while (lists.some((l) => i < l.length)) {
        for (const l of lists) {
          if (i < l.length) merged.push(l[i]);
        }
        i++;
      }
      const warning = failedNames.length
        ? `${failedNames.join(' & ')} blocked cloud requests (HTTP 403) — showing available live headlines.`
        : undefined;
      const now = Date.now();
      listingCache.set(cacheKey, { at: now, articles: merged, warning });
      res.json({ articles: merged, updatedAt: now, warning: warning ?? null });
      return;
    }

    const source = ALL_SOURCES.find((s) => s.id === sourceParam);
    if (!source) {
      res.status(400).json({ error: 'Unknown news source.' });
      return;
    }

    const articles = await loadSourceSection(source, pathParam, page);
    const now = Date.now();
    listingCache.set(cacheKey, { at: now, articles });
    res.json({ articles, updatedAt: now, warning: null });
  } catch (err) {
    const msg = err instanceof Error ? err.message : 'Failed to load news feed.';
    if (msg.includes('HTTP 403')) {
      res.status(502).json({
        error:
          'This source blocked server requests from the preview environment (HTTP 403). It still loads directly inside the Android app on your phone.',
      });
      return;
    }
    res.status(502).json({ error: msg });
  }
});

// GET /api/article?url=...
app.get('/api/article', async (req: Request, res: Response) => {
  try {
    const url = String(req.query.url ?? '').trim();
    if (!url) {
      res.status(400).json({ error: 'Missing article URL.' });
      return;
    }
    const detail = await loadArticleDetail(url);
    res.json({ detail });
  } catch (err) {
    const msg = err instanceof Error ? err.message : "Couldn't load the article.";
    res.status(502).json({ error: msg });
  }
});

// GET /api/image-proxy?url=... — same-origin proxy for canvas dominant color extraction
app.get('/api/image-proxy', async (req: Request, res: Response) => {
  try {
    const raw = String(req.query.url ?? '').trim();
    if (!raw) {
      res.status(400).end();
      return;
    }
    let parsed: URL;
    try {
      parsed = new URL(raw);
    } catch {
      res.status(400).end();
      return;
    }
    const host = parsed.hostname.toLowerCase();
    const allowed =
      parsed.protocol === 'https:' &&
      (host === 'thedailystar.net' ||
        host.endsWith('.thedailystar.net') ||
        host === 'tbsnews.net' ||
        host.endsWith('.tbsnews.net') ||
        host === 'newagebd.net' ||
        host.endsWith('.newagebd.net') ||
        host === 'newagebd.com' ||
        host.endsWith('.newagebd.com'));
    if (!allowed) {
      res.status(403).end();
      return;
    }
    const upstream = await fetch(parsed.toString(), {
      headers: { 'User-Agent': UA, Accept: 'image/avif,image/webp,image/*,*/*' },
    });
    if (!upstream.ok) {
      res.status(502).end();
      return;
    }
    const contentType = upstream.headers.get('content-type') ?? 'image/jpeg';
    if (!contentType.startsWith('image/')) {
      res.status(415).end();
      return;
    }
    const buf = Buffer.from(await upstream.arrayBuffer());
    res.setHeader('Content-Type', contentType);
    res.setHeader('Cache-Control', 'public, max-age=3600');
    res.send(buf);
  } catch {
    res.status(502).end();
  }
});

const isDailyQuotaError = (err: any): boolean => {
  const hay = `${err?.message ?? ''} ${JSON.stringify(err?.error ?? err?.body ?? '')}`.toLowerCase();
  return (
    hay.includes('perday') ||
    hay.includes('per_day') ||
    hay.includes('per day') ||
    hay.includes('requestsperday') ||
    hay.includes('daily') ||
    hay.includes('rpd')
  );
};

// POST /api/summarize
app.post('/api/summarize', async (req: Request, res: Response) => {
  try {
    if (!process.env.GEMINI_API_KEY) {
      res.status(500).json({ error: 'GEMINI_API_KEY is not configured in Settings > Secrets.' });
      return;
    }
    const title = String(req.body?.title ?? '').trim();
    const blocks = Array.isArray(req.body?.blocks) ? (req.body.blocks as ArticleBlock[]) : [];
    if (!title || blocks.length === 0) {
      res.status(400).json({ error: 'Article title and text are required.' });
      return;
    }

    let body = '';
    for (const b of blocks) {
      const line = `${b.bullet ? '• ' : ''}${String(b.text ?? '').trim()}`;
      if (!line) continue;
      if (body && body.length + 1 + line.length > 4_200) break;
      body = body ? `${body}\n${line}` : line.slice(0, 4_200);
    }
    if (!body) {
      res.status(400).json({ error: 'This article does not have enough text to summarise.' });
      return;
    }

    const ai = getGemini();
    const wantsStream = String(req.headers.accept ?? '').includes('text/event-stream');

    if (wantsStream) {
      res.setHeader('Content-Type', 'text/event-stream; charset=utf-8');
      res.setHeader('Cache-Control', 'no-cache, no-transform');
      res.setHeader('Connection', 'keep-alive');
      res.flushHeaders?.();
      try {
        const stream = await ai.interactions.create({
          model: 'gemini-helium',
          system_instruction: SUMMARIZE_SYSTEM,
          input: `Title: ${title}\n\n${body}`,
          generation_config: { thinking_level: 'minimal' },
          stream: true,
          store: false,
        });
        let full = '';
        for await (const event of stream as any) {
          if (event?.event_type === 'step.delta' && event?.delta?.type === 'text' && event.delta.text) {
            full += event.delta.text;
            res.write(`event: delta\ndata: ${JSON.stringify({ text: event.delta.text })}\n\n`);
          }
        }
        if (!full.trim()) {
          res.write(`event: error\ndata: ${JSON.stringify({ error: 'Gemini returned an empty summary. Try again.' })}\n\n`);
        } else {
          res.write(`event: done\ndata: ${JSON.stringify({ summary: full.trim() })}\n\n`);
        }
      } catch (err: any) {
        const status = typeof err?.status === 'number' ? err.status : 500;
        const daily = status === 429 && isDailyQuotaError(err);
        const message = daily
          ? 'Daily Gemini summary limit reached. Try again tomorrow.'
          : status === 429
            ? 'Gemini rate limit reached. Wait a minute and try again.'
            : err instanceof Error
              ? err.message
              : 'Could not generate summary.';
        res.write(`event: error\ndata: ${JSON.stringify({ error: message })}\n\n`);
      } finally {
        res.end();
      }
      return;
    }

    const retryable = new Set([429, 500, 502, 503, 504]);
    let interaction: any = null;
    let lastErr: any = null;

    for (let attempt = 1; attempt <= 2; attempt++) {
      try {
        interaction = await ai.interactions.create({
          model: 'gemini-helium',
          system_instruction: SUMMARIZE_SYSTEM,
          input: `Title: ${title}\n\n${body}`,
          generation_config: {
            thinking_level: 'minimal',
          },
          store: false,
        });
        break;
      } catch (err: any) {
        lastErr = err;
        const status = typeof err?.status === 'number' ? err.status : 0;
        const daily = status === 429 && isDailyQuotaError(err);
        if (daily || !retryable.has(status) || attempt === 2) throw err;
        const retryAfterHeader = err?.headers?.get?.('retry-after') ?? err?.headers?.['retry-after'];
        const retrySec = Number(retryAfterHeader);
        const waitMs =
          Number.isFinite(retrySec) && retrySec > 0
            ? Math.min(6_000, Math.max(400, retrySec * 1_000))
            : Math.min(6_000, 700 * Math.pow(2, attempt - 1) + Math.floor(Math.random() * 350));
        await new Promise((r) => setTimeout(r, waitMs));
      }
    }

    if (!interaction) throw lastErr ?? new Error('Could not generate summary.');

    let text = typeof interaction.output_text === 'string' ? interaction.output_text.trim() : '';
    if (!text && Array.isArray(interaction.steps)) {
      text = interaction.steps
        .filter((s: any) => s?.type === 'model_output')
        .flatMap((s: any) => (Array.isArray(s.content) ? s.content : s.text ? [{ type: 'text', text: s.text }] : []))
        .filter((c: any) => c?.type === 'text' && typeof c.text === 'string')
        .map((c: any) => c.text)
        .join('')
        .trim();
    }
    if (!text && Array.isArray(interaction.outputs)) {
      text = interaction.outputs
        .filter((o: any) => o?.type === 'text' && typeof o.text === 'string')
        .map((o: any) => o.text)
        .join('')
        .trim();
    }
    if (!text) {
      res.status(502).json({ error: 'Gemini returned an empty summary. Try again.' });
      return;
    }
    res.json({ summary: text });
  } catch (err: any) {
    const status = typeof err?.status === 'number' ? err.status : 500;
    const daily = status === 429 && isDailyQuotaError(err);
    const message = daily
      ? 'Daily Gemini summary limit reached. Try again tomorrow.'
      : status === 429
        ? 'Gemini rate limit reached. Wait a minute and try again.'
        : status >= 500
          ? `Gemini is busy right now (error ${status}). Try again shortly.`
          : err instanceof Error
            ? err.message
            : 'Could not generate summary.';
    res.status(status >= 400 && status < 600 ? status : 500).json({ error: message });
  }
});

const TTS_MODEL_CHAIN = ['gemini-3.8-flash-tts', 'gemini-3.8-flash-lite-tts'] as const;

// POST /api/tts — streams headerless raw PCM (24kHz mono 16-bit LE)
// Tries gemini-3.8-flash-tts first, then gemini-3.8-flash-lite-tts on 429.
app.post('/api/tts', async (req: Request, res: Response) => {
  try {
    if (!process.env.GEMINI_API_KEY) {
      res.status(503).json({ error: 'GEMINI_API_KEY is not configured.' });
      return;
    }
    const text = String(req.body?.text ?? '')
      .replace(INVISIBLE_RE, '')
      .split(/\n{2,}/)
      .map((part) => part.replace(SPACES_RE, ' ').trim())
      .filter(Boolean)
      .join('\n\n')
      .slice(0, 5500);
    if (!text) {
      res.status(400).json({ error: 'Missing narration text.' });
      return;
    }
    const requestedVoice = String(req.body?.voice ?? 'Charon');
    const voice = GEMINI_TTS_VOICES.has(requestedVoice) ? requestedVoice : 'Charon';

    let closed = false;
    req.on('close', () => {
      closed = true;
    });

    let lastQuotaErr: any = null;
    for (let idx = 0; idx < TTS_MODEL_CHAIN.length; idx++) {
      const model = TTS_MODEL_CHAIN[idx];
      try {
        const stream = await audioAi.interactions.create({
          model,
          input: [
            {
              type: 'text',
              text,
              annotations: [
                {
                  type: 'speech_metadata',
                  style: 'Read in a calm, neutral news broadcast tone',
                },
              ],
            },
          ],
          response_format: { type: 'audio' },
          generation_config: {
            speech_config: [{ language: 'en-US', voice }],
          },
          stream: true,
          store: false,
        });

        res.setHeader('Content-Type', 'application/octet-stream');
        res.setHeader('X-Audio-Sample-Rate', '24000');
        res.setHeader('X-TTS-Model', model);
        if (idx > 0) res.setHeader('X-TTS-Fallback', '1');
        res.setHeader('Cache-Control', 'no-store');
        res.flushHeaders?.();

        for await (const event of stream as AsyncIterable<any>) {
          if (closed) break;
          if (event?.event_type === 'step.delta' && event?.delta?.type === 'audio' && event?.delta?.data) {
            const chunk = Buffer.from(event.delta.data, 'base64');
            if (chunk.length > 0) {
              res.write(chunk);
            }
          }
        }
        res.end();
        return;
      } catch (err: any) {
        if (res.headersSent) {
          res.end();
          return;
        }
        const status = typeof err?.status === 'number' ? err.status : 0;
        if (status === 429) {
          lastQuotaErr = err;
          continue; // Try Flash Lite TTS next
        }
        throw err;
      }
    }

    const daily = isDailyQuotaError(lastQuotaErr);
    res.status(429).json({
      exhausted: true,
      daily,
      error: daily
        ? 'All Gemini speech models have reached today’s limit. Try again tomorrow or switch to On-device in Settings.'
        : 'All Gemini speech models are rate-limited right now. Wait a moment or switch to On-device in Settings.',
    });
  } catch (err: any) {
    if (res.headersSent) {
      res.end();
      return;
    }
    const status = typeof err?.status === 'number' ? err.status : 502;
    const message =
      err instanceof Error ? err.message : 'Could not stream Gemini TTS audio.';
    res.status(status >= 400 && status < 600 ? status : 502).json({ error: message });
  }
});

// GET /api/releases/latest — checks GitHub Releases without hitting api.github.com limits
let releaseCache: { at: number; payload: { repo: string; release: any } } | null = null;
const RELEASE_CACHE_TTL_MS = 10 * 60 * 1_000;

app.get('/api/releases/latest', async (_req: Request, res: Response) => {
  const repo = 'mustarikul/star-reader-v2';
  if (releaseCache && Date.now() - releaseCache.at < RELEASE_CACHE_TTL_MS) {
    res.json(releaseCache.payload);
    return;
  }
  const ua = { 'User-Agent': 'StarReader-Preview/2.0' };
  try {
    // 1. Primary: static version.json manifest via GitHub's release CDN (no API limit)
    const cdnRes = await fetch(`https://github.com/${repo}/releases/latest/download/version.json`, {
      headers: { ...ua, Accept: 'application/json' },
      redirect: 'follow',
    });
    if (cdnRes.ok) {
      const json = (await cdnRes.json()) as any;
      const tag = String(json.tagName ?? json.tag_name ?? '').trim();
      if (tag) {
        const payload = {
          repo,
          release: {
            tagName: tag,
            name: String(json.name ?? `Star Reader ${tag}`),
            notes: String(json.notes ?? '').trim(),
            publishedAt: String(json.publishedAt ?? ''),
            htmlUrl: String(json.htmlUrl ?? `https://github.com/${repo}/releases/tag/${tag}`),
            apkName: json.apkName ? String(json.apkName) : null,
            apkSizeBytes: Number(json.apkSizeBytes ?? 0),
            apkUrl: json.apkUrl ? String(json.apkUrl) : null,
          },
        };
        releaseCache = { at: Date.now(), payload };
        res.json(payload);
        return;
      }
    }

    // 2. Fallback: public web redirect + expanded_assets HTML (no API limit)
    const redirRes = await fetch(`https://github.com/${repo}/releases/latest`, {
      headers: ua,
      redirect: 'manual',
    });
    const loc = redirRes.headers.get('location') ?? '';
    const idx = loc.indexOf('/releases/tag/');
    if (idx < 0) {
      const payload = { repo, release: null };
      releaseCache = { at: Date.now(), payload };
      res.json(payload);
      return;
    }
    const tag = loc.slice(idx + '/releases/tag/'.length).split(/[?#]/)[0].trim();
    const assetsRes = await fetch(`https://github.com/${repo}/releases/expanded_assets/${encodeURIComponent(tag)}`, {
      headers: ua,
    });
    let apkUrl: string | null = null;
    let apkName: string | null = null;
    if (assetsRes.ok) {
      const html = await assetsRes.text();
      const match = html.match(/href="(\/[^"]+\/releases\/download\/[^"]+\.apk)"/);
      if (match) {
        apkUrl = `https://github.com${match[1]}`;
        apkName = match[1].split('/').pop() ?? null;
      }
    }
    const payload = {
      repo,
      release: {
        tagName: tag,
        name: `Star Reader ${tag}`,
        notes: '',
        publishedAt: '',
        htmlUrl: `https://github.com/${repo}/releases/tag/${tag}`,
        apkName,
        apkSizeBytes: 0,
        apkUrl,
      },
    };
    releaseCache = { at: Date.now(), payload };
    res.json(payload);
  } catch (err) {
    res.status(502).json({
      error: err instanceof Error ? err.message : 'Could not check GitHub Releases.',
    });
  }
});

async function start() {
  if (process.env.NODE_ENV === 'production') {
    const distDir = path.resolve(__dirname, 'dist');
    app.use(express.static(distDir));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  } else {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`Star Reader preview listening on http://localhost:${PORT}`);
  });
}

start().catch((err) => {
  console.error('Failed to start server:', err);
  process.exit(1);
});
