import dotenv from 'dotenv';
import express, { Request, Response } from 'express';
import path from 'path';
import { fileURLToPath } from 'url';
import * as cheerio from 'cheerio';
import { GoogleGenAI } from '@google/genai';
import {
  ALL_SOURCES,
  DAILY_STAR_SOURCE,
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
  'while most comments will be posted',
  'published comments are readers',
];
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

function normalizeArticleUrl(raw: string): { url: string; source: NewsSourceMeta } | null {
  const ds = normalizeDailyStarUrl(raw);
  if (ds) return { url: ds, source: DAILY_STAR_SOURCE };
  const tbs = normalizeTbsUrl(raw);
  if (tbs) return { url: tbs, source: TBS_SOURCE };
  return null;
}

function categoryOfUrl(sourceId: 'ds' | 'tbs', url: string): string {
  try {
    const segs = new URL(url).pathname.replace(/^\/+|\/+$/g, '').split('/').slice(0, -1);
    if (sourceId === 'ds') {
      const filtered = segs.filter((s) => s !== 'news');
      const pick = filtered.length >= 2 ? filtered[1] : filtered[0] ?? 'news';
      return humanize(pick);
    }
    return humanize(segs[segs.length - 1] ?? 'news');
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
    for (const attr of ['src', 'data-src', 'data-original', 'data-lazy-src']) {
      const v = img.attr(attr)?.trim() ?? '';
      if (v && !v.startsWith('data:')) {
        src = resolveUrl(v, base);
        break;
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
  const url = `${source.baseUrl}${safePath}${page > 0 ? `?page=${page}` : ''}`;
  const html = await fetchHtml(url);
  const $ = cheerio.load(html);
  const normalize = source.id === 'ds' ? normalizeDailyStarUrl : normalizeTbsUrl;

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
      imageUrl: d.image,
      category: categoryOfUrl(source.id, articleUrl),
      source: source.id,
      publishedAt: 0,
    });
  }

  return dedupeArticles(articles).slice(0, 60);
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

async function loadArticleDetail(rawUrl: string): Promise<ArticleDetail> {
  const matched = normalizeArticleUrl(rawUrl);
  if (!matched) {
    throw new Error('Only The Daily Star and The Business Standard article URLs are supported.');
  }
  const { url, source } = matched;
  const cached = articleCache.get(url);
  if (cached && Date.now() - cached.at < ARTICLE_TTL_MS) {
    return cached.detail;
  }

  const html = await fetchHtml(url);
  const $ = cheerio.load(html);
  const suffix = source.id === 'ds' ? ' | The Daily Star' : ' | The Business Standard';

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

  const rawTitle = meta('meta[property="og:title"]') ?? cleanText($('h1').first().text());
  const title = cleanText(rawTitle.endsWith(suffix) ? rawTitle.slice(0, -suffix.length) : rawTitle);
  const imageUrl = meta('meta[property="og:image"]');
  const standfirst = meta('meta[property="og:description"]', 'meta[name="description"]');
  const published = prettyDate(
    meta('meta[property="article:published_time"]') ?? $('time[datetime]').first().attr('datetime') ?? null,
  );
  const author =
    (meta('meta[name="author"]') ??
      cleanText($('a[href*="/author/"]').first().text())) ||
    null;

  // Match Html.kt body extraction heuristic
  $('script,style,noscript,nav,footer,form,iframe,figure').remove();
  const isBody = (node: any): boolean => {
    const el = $(node);
    const t = cleanText(el.text());
    if (t.length < 30) return false;
    const lower = t.toLowerCase();
    if (JUNK_PREFIX.some((p) => lower.startsWith(p))) return false;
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
      const lower = t.toLowerCase();
      if (JUNK_PREFIX.some((p) => lower.startsWith(p))) continue;
      if (isLinkOnly($, el) || (tag === 'li' && hasNestedList(el))) continue;
      seenText.add(t);
      blocks.push({ text: t, bullet: tag === 'li' });
    } else if (t.length >= 3 && t.length <= 120) {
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
        host.endsWith('.tbsnews.net'));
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
      if (body && body.length + 1 + line.length > 7_500) break;
      body = body ? `${body}\n${line}` : line.slice(0, 7_500);
    }
    if (!body) {
      res.status(400).json({ error: 'This article does not have enough text to summarise.' });
      return;
    }

    const ai = getGemini();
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
            ? Math.min(6_000, Math.max(500, retrySec * 1_000))
            : Math.min(6_000, 900 * Math.pow(2, attempt - 1) + Math.floor(Math.random() * 400));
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

// GET /api/releases/latest — checks GitHub Releases for the Star Reader repo
app.get('/api/releases/latest', async (_req: Request, res: Response) => {
  try {
    const repo = 'mustarikul/star-reader-v2';
    const r = await fetch(`https://api.github.com/repos/${repo}/releases/latest`, {
      headers: {
        Accept: 'application/vnd.github+json',
        'User-Agent': 'StarReader-Preview/2.0',
      },
    });
    if (r.status === 404) {
      res.json({ repo, release: null });
      return;
    }
    if (!r.ok) {
      res.status(502).json({ error: `GitHub returned HTTP ${r.status}` });
      return;
    }
    const json = (await r.json()) as any;
    const assets = Array.isArray(json.assets) ? json.assets : [];
    const apk = assets.find((a: any) => String(a?.name ?? '').toLowerCase().endsWith('.apk')) ?? null;
    res.json({
      repo,
      release: {
        tagName: String(json.tag_name ?? ''),
        name: String(json.name ?? json.tag_name ?? ''),
        notes: String(json.body ?? '').trim(),
        publishedAt: String(json.published_at ?? ''),
        htmlUrl: String(json.html_url ?? ''),
        apkName: apk ? String(apk.name) : null,
        apkSizeBytes: apk ? Number(apk.size ?? 0) : 0,
        apkUrl: apk ? String(apk.browser_download_url ?? '') : null,
      },
    });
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
