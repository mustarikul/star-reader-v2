import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  Bookmark,
  ExternalLink,
  Pause,
  Play,
  Share2,
  SkipBack,
  SkipForward,
  Sparkles,
  X,
} from 'lucide-react';
import { articleTag, sourceById, type Article, type ArticleDetail } from '../data/sources';
import { LoadingShape } from './LoadingShape';
import { NewsImage } from './NewsImage';
import { SummarySheet } from './SummarySheet';
import { WavyProgressBar } from './WavyProgressBar';

const RATES = [0.75, 1, 1.25, 1.5, 1.75, 2];

interface ReaderViewProps {
  article: Article;
  detail: ArticleDetail | null;
  isBookmarked: boolean;
  loading: boolean;
  error: string | null;
  fontScale: number;
  onFontScale: (next: number) => void;
  onToggleBookmark: (article: Article) => void;
  onBack: () => void;
  onRetry: () => void;
}

export function ReaderView({
  article,
  detail,
  isBookmarked,
  loading,
  error,
  fontScale,
  onFontScale,
  onToggleBookmark,
  onBack,
  onRetry,
}: ReaderViewProps) {
  const siteName = sourceById(article.source)?.name ?? 'Star Reader';
  const [toast, setToast] = useState<string | null>(null);
  const [readProgress, setReadProgress] = useState(0);

  const [summaryOpen, setSummaryOpen] = useState(false);
  const [summaryLoading, setSummaryLoading] = useState(false);
  const [summaryText, setSummaryText] = useState<string | null>(null);
  const [summaryError, setSummaryError] = useState<string | null>(null);

  const [narrationStatus, setNarrationStatus] = useState<'idle' | 'playing' | 'paused'>('idle');
  const [narratedIndex, setNarratedIndex] = useState<number>(-1);
  const [rateIdx, setRateIdx] = useState<number>(1);
  const [voices, setVoices] = useState<SpeechSynthesisVoice[]>([]);
  const [voiceIdx, setVoiceIdx] = useState<number>(0);

  const speechSupported = typeof window !== 'undefined' && 'speechSynthesis' in window;
  const scrollContainerRef = useRef<HTMLDivElement>(null);
  const blockRefs = useRef<Map<number, HTMLElement>>(new Map());
  const sessionRef = useRef(0);
  const lastScrollTop = useRef(0);
  const [toolbarHidden, setToolbarHidden] = useState(false);

  const showToast = useCallback((msg: string) => {
    setToast(msg);
    window.setTimeout(() => setToast((cur) => (cur === msg ? null : cur)), 2200);
  }, []);

  useEffect(() => {
    if (!speechSupported) return;
    const loadVoices = () => {
      const all = window.speechSynthesis.getVoices();
      const eng = all.filter((v) => v.lang.toLowerCase().startsWith('en'));
      setVoices(eng.length ? eng : all);
    };
    loadVoices();
    window.speechSynthesis.addEventListener('voiceschanged', loadVoices);
    return () => window.speechSynthesis.removeEventListener('voiceschanged', loadVoices);
  }, [speechSupported]);

  const stopNarration = useCallback(() => {
    sessionRef.current += 1;
    if (speechSupported) window.speechSynthesis.cancel();
    setNarrationStatus('idle');
    setNarratedIndex(-1);
  }, [speechSupported]);

  useEffect(() => {
    setReadProgress(0);
    return () => {
      sessionRef.current += 1;
      if (speechSupported) window.speechSynthesis.cancel();
    };
  }, [article.url, speechSupported]);

  const segments = useMemo(() => {
    if (!detail) return [];
    return [
      { idx: -1, text: detail.title },
      ...detail.blocks.map((b, i) => ({ idx: i, text: b.text })),
    ];
  }, [detail]);

  const speakFrom = useCallback(
    (pos: number, customRateIdx = rateIdx, customVoiceIdx = voiceIdx) => {
      if (!speechSupported) {
        showToast('Speech playback is not supported in this browser');
        return;
      }
      if (!segments.length) return;
      if (pos < 0) pos = 0;
      if (pos >= segments.length) {
        stopNarration();
        return;
      }
      const mySession = ++sessionRef.current;
      window.speechSynthesis.cancel();
      const seg = segments[pos];
      setNarratedIndex(seg.idx);
      setNarrationStatus('playing');
      setToolbarHidden(false);
      blockRefs.current.get(seg.idx)?.scrollIntoView({ behavior: 'smooth', block: 'center' });

      const utter = new SpeechSynthesisUtterance(seg.text);
      utter.rate = RATES[customRateIdx] ?? 1;
      if (voices[customVoiceIdx]) utter.voice = voices[customVoiceIdx];
      utter.onend = () => {
        if (sessionRef.current !== mySession) return;
        if (pos + 1 < segments.length) speakFrom(pos + 1, customRateIdx, customVoiceIdx);
        else stopNarration();
      };
      utter.onerror = () => {
        if (sessionRef.current !== mySession) return;
        setNarrationStatus('idle');
      };
      window.speechSynthesis.speak(utter);
    },
    [rateIdx, segments, showToast, speechSupported, stopNarration, voiceIdx, voices],
  );

  const handleTogglePlay = () => {
    try {
      navigator.vibrate?.(10);
    } catch {
      // Unsupported
    }
    if (narrationStatus === 'playing') {
      sessionRef.current += 1;
      if (speechSupported) window.speechSynthesis.cancel();
      setNarrationStatus('paused');
    } else {
      const pos = Math.max(0, segments.findIndex((s) => s.idx === narratedIndex));
      speakFrom(pos);
    }
  };

  const handleStep = (delta: number) => {
    const cur = Math.max(0, segments.findIndex((s) => s.idx === narratedIndex));
    speakFrom(Math.max(0, Math.min(segments.length - 1, cur + delta)));
  };

  const handleCycleRate = () => {
    const next = (rateIdx + 1) % RATES.length;
    setRateIdx(next);
    if (narrationStatus === 'playing') {
      speakFrom(Math.max(0, segments.findIndex((s) => s.idx === narratedIndex)), next, voiceIdx);
    }
  };

  const handleCycleVoice = () => {
    if (!voices.length) return;
    const next = (voiceIdx + 1) % voices.length;
    setVoiceIdx(next);
    if (narrationStatus === 'playing') {
      speakFrom(Math.max(0, segments.findIndex((s) => s.idx === narratedIndex)), rateIdx, next);
    }
  };

  const fetchSummary = useCallback(async () => {
    if (!detail) return;
    setSummaryOpen(true);
    setSummaryLoading(true);
    setSummaryError(null);
    setSummaryText(null);
    try {
      const res = await fetch('/api/summarize', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ title: detail.title, blocks: detail.blocks }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || 'Could not generate summary.');
      setSummaryText(data.summary);
    } catch (err) {
      setSummaryError(err instanceof Error ? err.message : 'Could not generate summary.');
    } finally {
      setSummaryLoading(false);
    }
  }, [detail]);

  const handleShare = async () => {
    const url = detail?.url ?? article.url;
    const title = detail?.title ?? article.title;
    try {
      if (navigator.share) await navigator.share({ title, url });
      else if (navigator.clipboard) {
        await navigator.clipboard.writeText(url);
        showToast('Article link copied');
      }
    } catch {
      // Dismissed
    }
  };

  const handleScroll = () => {
    const el = scrollContainerRef.current;
    if (!el) return;
    const maxScroll = Math.max(1, el.scrollHeight - el.clientHeight);
    setReadProgress(Math.max(0, Math.min(1, el.scrollTop / maxScroll)));

    if (narrationStatus !== 'idle') return;
    const top = el.scrollTop;
    if (top > lastScrollTop.current + 12 && top > 80) setToolbarHidden(true);
    else if (top < lastScrollTop.current - 6 || top < 40) setToolbarHidden(false);
    lastScrollTop.current = top;
  };

  const showStandfirst = useMemo(() => {
    if (!detail?.standfirst) return false;
    const first = detail.blocks.find((b) => !b.heading)?.text ?? '';
    return !first.startsWith(detail.standfirst.slice(0, 40));
  }, [detail]);

  const metaLine = useMemo(() => {
    if (!detail) return '';
    return [detail.author ? `By ${detail.author}` : null, detail.published].filter(Boolean).join(' · ');
  }, [detail]);

  const voiceLabel = voices[voiceIdx]?.name?.split(' ').slice(0, 2).join(' ') ?? '';
  const listening = narrationStatus !== 'idle';

  return (
    <div className="relative flex h-full flex-col bg-[var(--sr-surface)] text-[var(--sr-on-surface)]">
      {/* Top App Bar + live WavyProgressBar */}
      <header className="shrink-0 bg-[var(--sr-surface)] pb-1">
        <div className="flex h-13 items-center justify-between gap-1 px-1.5">
          <div className="flex min-w-0 items-center gap-0.5">
            <button
              type="button"
              onClick={() => {
                stopNarration();
                onBack();
              }}
              aria-label="Back to headlines"
              className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full hover:bg-[var(--sr-surface-high)]"
            >
              <ArrowLeft className="h-5 w-5" />
            </button>
            <span className="truncate text-[15px] font-semibold">{siteName}</span>
          </div>

          <div className="flex shrink-0 items-center gap-0.5">
            <button
              type="button"
              onClick={() => {
                try {
                  navigator.vibrate?.(8);
                } catch {
                  // Unsupported
                }
                onToggleBookmark(
                  detail
                    ? {
                        url: detail.url,
                        title: detail.title,
                        imageUrl: detail.imageUrl,
                        category: detail.category,
                        source: detail.source,
                        publishedAt: 0,
                      }
                    : article,
                );
              }}
              aria-label={isBookmarked ? 'Remove bookmark' : 'Save story'}
              className={`flex h-10 w-10 items-center justify-center rounded-full hover:bg-[var(--sr-surface-high)] ${
                isBookmarked ? 'text-[var(--sr-primary)]' : 'text-[var(--sr-on-surface)]'
              }`}
            >
              <Bookmark className={`h-[19px] w-[19px] ${isBookmarked ? 'fill-current' : ''}`} />
            </button>
            <button
              type="button"
              onClick={fetchSummary}
              disabled={!detail}
              aria-label="Summarise article"
              className="flex h-10 w-10 items-center justify-center rounded-full text-[var(--sr-primary)] hover:bg-[var(--sr-surface-high)] disabled:opacity-40"
            >
              <Sparkles className="h-[19px] w-[19px]" />
            </button>
            <button
              type="button"
              onClick={handleShare}
              aria-label="Share article"
              className="flex h-10 w-10 items-center justify-center rounded-full hover:bg-[var(--sr-surface-high)]"
            >
              <Share2 className="h-[18px] w-[18px]" />
            </button>
          </div>
        </div>
        {detail && <WavyProgressBar progress={readProgress} />}
      </header>

      <div
        ref={scrollContainerRef}
        onScroll={handleScroll}
        className="phone-scroll flex-1 overflow-y-auto px-5 pt-3 pb-32"
      >
        {loading && (
          <div className="flex min-h-[340px] flex-col items-center justify-center gap-4 text-center">
            <LoadingShape />
            <p className="font-editorial max-w-sm text-lg font-semibold leading-snug">{article.title}</p>
          </div>
        )}

        {!loading && error && (
          <div className="flex min-h-[340px] flex-col items-center justify-center gap-4 px-4 text-center">
            <p className="text-base font-medium leading-relaxed">{error}</p>
            <div className="flex flex-wrap justify-center gap-3">
              <button
                type="button"
                onClick={onRetry}
                className="rounded-full bg-[var(--sr-primary)] px-5 py-2.5 text-sm font-semibold text-[var(--sr-on-primary)]"
              >
                Retry
              </button>
              <a
                href={article.url}
                target="_blank"
                rel="noopener noreferrer"
                className="rounded-full border border-[var(--sr-outline)] px-5 py-2.5 text-sm font-semibold"
              >
                Open in browser
              </a>
            </div>
          </div>
        )}

        {!loading && !error && detail && (
          <article className="mx-auto max-w-[65ch] space-y-4">
            {detail.imageUrl && (
              <NewsImage
                url={detail.imageUrl}
                source={detail.source}
                alt={detail.title}
                className="aspect-[16/10] w-full rounded-[26px]"
              />
            )}

            <div className="text-xs font-bold text-[var(--sr-primary)]">{articleTag(detail, true)}</div>

            <h1
              ref={(el) => {
                if (el) blockRefs.current.set(-1, el);
              }}
              className={`font-editorial rounded-[16px] text-[26px] leading-[1.18] font-bold transition-colors duration-200 text-balance ${
                listening && narratedIndex === -1 ? 'bg-[var(--sr-secondary-container)] px-3 py-2 -mx-3' : ''
              }`}
            >
              {detail.title}
            </h1>

            {metaLine && (
              <p className="text-xs font-medium text-[var(--sr-on-surface-variant)]">{metaLine}</p>
            )}

            {showStandfirst && (
              <p className="font-editorial text-[16.5px] leading-relaxed italic text-[var(--sr-on-surface-variant)]">
                {detail.standfirst}
              </p>
            )}

            <div className="space-y-4 pt-1">
              {detail.blocks.map((block, i) => {
                const active = listening && narratedIndex === i;
                const highlight = active
                  ? 'bg-[var(--sr-secondary-container)] px-3 py-2 -mx-3 rounded-[16px]'
                  : '';
                const bodyStyle = { fontSize: `${17 * fontScale}px`, lineHeight: 1.68 };
                if (block.heading) {
                  return (
                    <h2
                      key={i}
                      ref={(el) => {
                        if (el) blockRefs.current.set(i, el);
                      }}
                      className={`font-editorial pt-2 text-xl font-bold leading-snug ${highlight}`}
                    >
                      {block.text}
                    </h2>
                  );
                }
                if (block.bullet) {
                  return (
                    <div
                      key={i}
                      ref={(el) => {
                        if (el) blockRefs.current.set(i, el);
                      }}
                      className={`flex gap-3 ${highlight}`}
                      style={bodyStyle}
                    >
                      <span className="font-bold text-[var(--sr-primary)]" aria-hidden="true">
                        •
                      </span>
                      <p className="font-editorial flex-1">{block.text}</p>
                    </div>
                  );
                }
                return (
                  <p
                    key={i}
                    ref={(el) => {
                      if (el) blockRefs.current.set(i, el);
                    }}
                    className={`font-editorial ${highlight}`}
                    style={bodyStyle}
                  >
                    {block.text}
                  </p>
                );
              })}
            </div>

            <div className="space-y-3 pt-4">
              <a
                href={detail.url}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex items-center gap-2 rounded-full bg-[var(--sr-secondary-container)] px-5 py-2.5 text-sm font-semibold text-[var(--sr-on-secondary-container)] hover:bg-[var(--sr-surface-highest)]"
              >
                Read on {siteName}
                <ExternalLink className="h-4 w-4" />
              </a>
              <p className="text-xs leading-relaxed text-[var(--sr-on-surface-variant)]">
                Content belongs to {siteName}. Unofficial personal reader preview.
              </p>
            </div>
          </article>
        )}
      </div>

      {/* Floating reader toolbar -> morphs into expressive Narration Player */}
      {!loading && detail && (
        <div
          className={`pointer-events-none absolute inset-x-0 bottom-4 z-30 flex justify-center px-3 transition-transform duration-200 ${
            toolbarHidden && !listening ? 'translate-y-24' : 'translate-y-0'
          }`}
        >
          <div
            className={`spring-morph pointer-events-auto bg-[var(--sr-secondary-container)] text-[var(--sr-on-secondary-container)] shadow-xl ${
              listening ? 'rounded-[30px] px-3 py-2.5' : 'rounded-full px-2 py-1.5'
            }`}
          >
            {listening ? (
              <div className="flex flex-col items-center gap-2">
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => handleStep(-1)}
                    aria-label="Previous paragraph"
                    className="flex h-10 w-10 items-center justify-center rounded-full hover:bg-black/10"
                  >
                    <SkipBack className="h-5 w-5" />
                  </button>
                  <button
                    type="button"
                    onClick={handleTogglePlay}
                    aria-label={narrationStatus === 'playing' ? 'Pause' : 'Resume'}
                    className={`spring-morph flex h-13 w-13 items-center justify-center bg-[var(--sr-primary)] text-[var(--sr-on-primary)] ${
                      narrationStatus === 'playing' ? 'rounded-[16px]' : 'rounded-full'
                    }`}
                  >
                    {narrationStatus === 'playing' ? (
                      <Pause className="h-6 w-6 fill-current" />
                    ) : (
                      <Play className="ml-0.5 h-6 w-6 fill-current" />
                    )}
                  </button>
                  <button
                    type="button"
                    onClick={() => handleStep(1)}
                    aria-label="Next paragraph"
                    className="flex h-10 w-10 items-center justify-center rounded-full hover:bg-black/10"
                  >
                    <SkipForward className="h-5 w-5" />
                  </button>
                  <button
                    type="button"
                    onClick={stopNarration}
                    aria-label="Stop listening"
                    className="flex h-10 w-10 items-center justify-center rounded-full hover:bg-black/10"
                  >
                    <X className="h-5 w-5" />
                  </button>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={handleCycleRate}
                    className="rounded-full bg-[var(--sr-surface)]/80 px-3 py-1 text-xs font-bold whitespace-nowrap tabular-nums"
                  >
                    Speed {RATES[rateIdx]}×
                  </button>
                  {voiceLabel && (
                    <button
                      type="button"
                      onClick={handleCycleVoice}
                      className="max-w-[140px] truncate rounded-full bg-[var(--sr-surface)]/80 px-3 py-1 text-xs font-bold whitespace-nowrap"
                    >
                      {voiceLabel}
                    </button>
                  )}
                </div>
              </div>
            ) : (
              <div className="flex items-center gap-1">
                <button
                  type="button"
                  onClick={() => onFontScale(Math.max(0.8, Number((fontScale - 0.1).toFixed(1))))}
                  className="flex h-10 min-w-[40px] items-center justify-center rounded-full px-2 text-sm font-bold hover:bg-black/10"
                >
                  A−
                </button>
                <span className="min-w-[42px] text-center text-xs font-bold tabular-nums">
                  {Math.round(fontScale * 100)}%
                </span>
                <button
                  type="button"
                  onClick={() => onFontScale(Math.min(1.6, Number((fontScale + 0.1).toFixed(1))))}
                  className="flex h-10 min-w-[40px] items-center justify-center rounded-full px-2 text-sm font-bold hover:bg-black/10"
                >
                  A+
                </button>
                <div className="mx-1 h-5 w-px bg-[var(--sr-on-secondary-container)]/20" />
                <button
                  type="button"
                  onClick={() => speakFrom(0)}
                  className="flex h-10 items-center gap-1.5 rounded-full bg-[var(--sr-primary)] px-4 text-sm font-bold text-[var(--sr-on-primary)] whitespace-nowrap hover:opacity-95"
                >
                  <Play className="h-4 w-4 fill-current" />
                  Listen
                </button>
              </div>
            )}
          </div>
        </div>
      )}

      {toast && (
        <div className="pointer-events-none absolute inset-x-0 bottom-24 z-40 flex justify-center px-4">
          <div className="rounded-full bg-[var(--sr-on-surface)] px-4 py-2 text-xs font-semibold text-[var(--sr-surface)] shadow-md">
            {toast}
          </div>
        </div>
      )}

      <SummarySheet
        open={summaryOpen}
        loading={summaryLoading}
        summary={summaryText}
        error={summaryError}
        onDismiss={() => setSummaryOpen(false)}
        onRegenerate={fetchSummary}
      />
    </div>
  );
}
