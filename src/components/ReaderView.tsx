import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  BookOpen,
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
import { buildTonalPalette, extractSeedColor } from '../utils/dynamicColor';
import { haptics } from '../utils/haptics';
import { BookmarkButton } from './BookmarkButton';
import { LoadingShape } from './LoadingShape';
import { NewsImage } from './NewsImage';
import { SummarySheet } from './SummarySheet';
import { WavyProgressBar } from './WavyProgressBar';
import { getCachedTts, putCachedTts } from '../utils/ttsCache';
import type { TtsEngineMode } from './SettingsSheet';

const RATES = [0.85, 1, 1.15, 1.3, 1.5];
const GEMINI_VOICES = [
  { name: 'Charon', trait: 'Informative' },
  { name: 'Kore', trait: 'Firm' },
  { name: 'Zephyr', trait: 'Clear & bright' },
  { name: 'Orus', trait: 'Calm & firm' },
  { name: 'Iapetus', trait: 'Clear' },
  { name: 'Erinome', trait: 'Articulate' },
  { name: 'Schedar', trait: 'Even' },
  { name: 'Sadaltager', trait: 'Knowledgeable' },
  { name: 'Rasalgethi', trait: 'Broadcast' },
  { name: 'Gacrux', trait: 'Mature' },
  { name: 'Sulafat', trait: 'Warm' },
  { name: 'Aoede', trait: 'Breezy' },
  { name: 'Puck', trait: 'Upbeat' },
];

interface LiveTtsBuffer {
  batchIdx: number;
  cacheKey: string;
  chunks: Uint8Array[];
  flat: Uint8Array | null;
  totalBytes: number;
  sampleRate: number;
  model: string;
  done: boolean;
  error: Error | null;
  exhausted: boolean;
}

interface ReaderViewProps {
  article: Article;
  detail: ArticleDetail | null;
  isBookmarked: boolean;
  isDark: boolean;
  amoled: boolean;
  loading: boolean;
  error: string | null;
  fontScale: number;
  ttsEngine: TtsEngineMode;
  onTtsEngineChange: (next: TtsEngineMode) => void;
  onFontScale: (next: number) => void;
  onToggleBookmark: (article: Article) => void;
  onBack: () => void;
  onRetry: () => void;
}

export function ReaderView({
  article,
  detail,
  isBookmarked,
  isDark,
  amoled,
  loading,
  error,
  fontScale,
  ttsEngine,
  onTtsEngineChange,
  onFontScale,
  onToggleBookmark,
  onBack,
  onRetry,
}: ReaderViewProps) {
  const sourceMeta = sourceById(article.source);
  const siteName = sourceMeta?.name ?? 'Star Reader';
  const siteShortName = sourceMeta?.shortName ?? siteName;
  const [toast, setToast] = useState<string | null>(null);
  const [readProgress, setReadProgress] = useState(0);
  const [scrollTop, setScrollTop] = useState(0);
  const [toolbarHidden, setToolbarHidden] = useState(false);

  // Dynamic M3 Expressive palette extracted from the opened story's thumbnail
  const [seedHex, setSeedHex] = useState<string | null>(null);
  const heroUrl = detail?.imageUrl ?? article.imageUrl ?? null;

  useEffect(() => {
    let alive = true;
    setSeedHex(null);
    if (!heroUrl) return;
    extractSeedColor(heroUrl).then((hex) => {
      if (alive && hex) setSeedHex(hex);
    });
    return () => {
      alive = false;
    };
  }, [heroUrl]);

  const dynamicStyle = useMemo(
    () => buildTonalPalette(seedHex, isDark, amoled),
    [seedHex, isDark, amoled],
  );

  // Background AI summary state (non-blocking while reading)
  const [summaryOpen, setSummaryOpen] = useState(false);
  const [summaryStatus, setSummaryStatus] = useState<'idle' | 'loading' | 'ready' | 'error'>('idle');
  const [summarySeen, setSummarySeen] = useState(false);
  const [summaryText, setSummaryText] = useState<string | null>(null);
  const [summaryError, setSummaryError] = useState<string | null>(null);
  const summaryAbortRef = useRef<AbortController | null>(null);

  // Narration studio state (Gemini 3.8 Flash TTS primary + Web Speech fallback)
  const [narrationStatus, setNarrationStatus] = useState<'idle' | 'playing' | 'paused'>('idle');
  const [narratedIndex, setNarratedIndex] = useState<number>(-1);
  const [narratedPos, setNarratedPos] = useState<number>(0);
  const [rateIdx, setRateIdx] = useState<number>(() => {
    try {
      const saved = Number(localStorage.getItem('starreader_tts_rate_idx'));
      return Number.isInteger(saved) && saved >= 0 && saved < RATES.length ? saved : 1;
    } catch {
      return 1;
    }
  });
  const [buffering, setBuffering] = useState<boolean>(false);
  const [usingGemini, setUsingGemini] = useState<boolean>(ttsEngine === 'gemini');
  const [narrationNotice, setNarrationNotice] = useState<string | null>(null);
  const [narrationExhausted, setNarrationExhausted] = useState<boolean>(false);
  const [activeModelLabel, setActiveModelLabel] = useState<string>('Flash TTS');
  const [geminiVoiceIdx, setGeminiVoiceIdx] = useState<number>(() => {
    try {
      const saved = localStorage.getItem('starreader_gemini_voice');
      const idx = GEMINI_VOICES.findIndex((v) => v.name === saved);
      return idx >= 0 ? idx : 0;
    } catch {
      return 0;
    }
  });
  const [voices, setVoices] = useState<SpeechSynthesisVoice[]>([]);
  const [voiceIdx, setVoiceIdx] = useState<number>(0);

  const speechSupported = typeof window !== 'undefined' && 'speechSynthesis' in window;
  const scrollContainerRef = useRef<HTMLDivElement>(null);
  const blockRefs = useRef<Map<number, HTMLElement>>(new Map());
  const sessionRef = useRef(0);
  const lastScrollTop = useRef(0);
  const abortRef = useRef<AbortController | null>(null);
  const audioCtxRef = useRef<AudioContext | null>(null);
  const activeSourcesRef = useRef<Set<AudioBufferSourceNode>>(new Set());
  const nextStartTimeRef = useRef(0);
  const rateRef = useRef(RATES[1]);
  const ttsCacheRef = useRef<Map<string, { pcm: Uint8Array; sampleRate: number; model: string }>>(new Map());
  const liveBufferRef = useRef<LiveTtsBuffer | null>(null);
  const pendingSeekRef = useRef<number>(-1);

  useEffect(() => {
    rateRef.current = RATES[rateIdx] ?? 1;
    for (const src of activeSourcesRef.current) {
      try {
        src.playbackRate.value = rateRef.current;
      } catch {
        // Source already stopped
      }
    }
  }, [rateIdx]);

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

  const teardownAudio = useCallback(() => {
    abortRef.current?.abort();
    abortRef.current = null;
    for (const src of activeSourcesRef.current) {
      try {
        src.stop();
      } catch {
        // Ignore
      }
    }
    activeSourcesRef.current.clear();
    nextStartTimeRef.current = 0;
    const ctx = audioCtxRef.current;
    audioCtxRef.current = null;
    if (ctx && ctx.state !== 'closed') {
      ctx.close().catch(() => {});
    }
    if (speechSupported) window.speechSynthesis.cancel();
  }, [speechSupported]);

  const stopNarration = useCallback(() => {
    sessionRef.current += 1;
    liveBufferRef.current = null;
    pendingSeekRef.current = -1;
    teardownAudio();
    setNarrationStatus('idle');
    setBuffering(false);
    setNarratedIndex(-1);
    setNarratedPos(0);
    setNarrationNotice(null);
    setNarrationExhausted(false);
  }, [teardownAudio]);

  useEffect(() => {
    stopNarration();
    setUsingGemini(ttsEngine === 'gemini');
  }, [ttsEngine, stopNarration]);

  useEffect(() => {
    if (!narrationNotice || narrationExhausted) return;
    const id = window.setTimeout(() => setNarrationNotice(null), 4200);
    return () => window.clearTimeout(id);
  }, [narrationNotice, narrationExhausted]);

  useEffect(() => {
    setReadProgress(0);
    setScrollTop(0);
    setToolbarHidden(false);
    summaryAbortRef.current?.abort();
    summaryAbortRef.current = null;
    setSummaryOpen(false);
    setSummaryStatus('idle');
    setSummarySeen(false);
    setSummaryText(null);
    setSummaryError(null);
    return () => {
      sessionRef.current += 1;
      summaryAbortRef.current?.abort();
      teardownAudio();
    };
  }, [article.url, teardownAudio]);

  const segments = useMemo(() => {
    if (!detail) return [];
    return [
      { idx: -1, text: detail.title },
      ...detail.blocks.map((b, i) => ({ idx: i, text: b.text })),
    ];
  }, [detail]);

  const ttsBatches = useMemo(() => {
    if (!segments.length) return [];
    const maxChars = 5000;
    const out: Array<{
      index: number;
      text: string;
      segs: Array<{ pos: number; idx: number; startChar: number; endChar: number }>;
    }> = [];
    let text = '';
    let curSegs: Array<{ pos: number; idx: number; startChar: number; endChar: number }> = [];
    const flush = () => {
      if (!curSegs.length) return;
      out.push({ index: out.length, text, segs: curSegs });
      text = '';
      curSegs = [];
    };
    segments.forEach((seg, pos) => {
      const sep = text.length ? 2 : 0;
      if (curSegs.length && text.length + sep + seg.text.length > maxChars) {
        flush();
      }
      if (text.length) text += '\n\n';
      const startChar = text.length;
      text += seg.text;
      curSegs.push({ pos, idx: seg.idx, startChar, endChar: text.length });
    });
    flush();
    return out;
  }, [segments]);

  const readMinutes = useMemo(() => {
    if (!detail) return 1;
    const words = detail.blocks.reduce((sum, b) => sum + b.text.split(/\s+/).filter(Boolean).length, 0);
    return Math.max(1, Math.round(words / 210));
  }, [detail]);

  const speakLocalFrom = useCallback(
    (pos: number, mySession: number, customRateIdx = rateIdx, customVoiceIdx = voiceIdx) => {
      if (!speechSupported) {
        showToast('Speech playback is not supported in this browser');
        setNarrationStatus('idle');
        setBuffering(false);
        return;
      }
      if (pos >= segments.length) {
        stopNarration();
        return;
      }
      setUsingGemini(false);
      setBuffering(false);
      const seg = segments[pos];
      setNarratedIndex(seg.idx);
      setNarratedPos(pos);
      blockRefs.current.get(seg.idx)?.scrollIntoView({ behavior: 'smooth', block: 'center' });

      const utter = new SpeechSynthesisUtterance(seg.text);
      utter.rate = RATES[customRateIdx] ?? 1;
      if (voices[customVoiceIdx]) utter.voice = voices[customVoiceIdx];
      utter.onend = () => {
        if (sessionRef.current !== mySession) return;
        if (pos + 1 < segments.length) speakLocalFrom(pos + 1, mySession, customRateIdx, customVoiceIdx);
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

  const speakFrom = useCallback(
    async (pos: number, customRateIdx = rateIdx, customGeminiIdx = geminiVoiceIdx) => {
      if (!segments.length || !ttsBatches.length) return;
      if (pos < 0) pos = 0;
      if (pos >= segments.length) {
        stopNarration();
        return;
      }

      if (ttsEngine === 'local') {
        const mySession = ++sessionRef.current;
        teardownAudio();
        setNarrationNotice(null);
        setNarrationExhausted(false);
        setNarrationStatus('playing');
        setToolbarHidden(false);
        speakLocalFrom(pos, mySession, customRateIdx, voiceIdx);
        return;
      }

      const mySession = ++sessionRef.current;
      liveBufferRef.current = null;
      pendingSeekRef.current = -1;
      teardownAudio();

      const voiceName = GEMINI_VOICES[customGeminiIdx]?.name ?? 'Charon';
      setUsingGemini(true);
      setNarrationNotice(null);
      setNarrationExhausted(false);
      setNarrationStatus('playing');
      setToolbarHidden(false);

      const AudioCtx = window.AudioContext || (window as any).webkitAudioContext;
      if (!AudioCtx) {
        setNarrationStatus('idle');
        setBuffering(false);
        showToast('Audio playback is not supported in this browser.');
        return;
      }

      const ctx: AudioContext = new AudioCtx({ sampleRate: 24000 });
      audioCtxRef.current = ctx;
      nextStartTimeRef.current = ctx.currentTime + 0.04;

      const schedulePcm = (bytes: Uint8Array, sampleRate: number) => {
        const evenLen = bytes.byteLength - (bytes.byteLength % 2);
        if (evenLen <= 0) return 0;
        const samples = evenLen / 2;
        const buffer = ctx.createBuffer(1, samples, sampleRate);
        const out = buffer.getChannelData(0);
        const view = new DataView(bytes.buffer, bytes.byteOffset, evenLen);
        for (let s = 0; s < samples; s++) {
          out[s] = view.getInt16(s * 2, true) / 32768;
        }
        const node = ctx.createBufferSource();
        node.buffer = buffer;
        node.playbackRate.value = rateRef.current;
        node.connect(ctx.destination);
        const startAt = Math.max(ctx.currentTime + 0.02, nextStartTimeRef.current);
        node.start(startAt);
        nextStartTimeRef.current = startAt + buffer.duration / Math.max(0.5, rateRef.current);
        activeSourcesRef.current.add(node);
        node.onended = () => {
          activeSourcesRef.current.delete(node);
        };
        return evenLen;
      };

      const startBatchIdx = Math.max(
        0,
        ttsBatches.findIndex((b) => b.segs.some((s) => s.pos >= pos)),
      );

      const updateHighlight = (
        batch: (typeof ttsBatches)[number],
        bytePos: number,
        totalBytes: number,
        lastIdx: number,
      ) => {
        if (totalBytes <= 0 || !batch.text.length) return lastIdx;
        const charPos = Math.min(batch.text.length, Math.max(0, (bytePos / totalBytes) * batch.text.length));
        let active = batch.segs[0];
        for (const s of batch.segs) {
          if (charPos >= s.startChar) active = s;
        }
        if (active && active.idx !== lastIdx) {
          setNarratedIndex(active.idx);
          setNarratedPos(active.pos);
          blockRefs.current.get(active.idx)?.scrollIntoView({ behavior: 'smooth', block: 'center' });
          return active.idx;
        }
        return lastIdx;
      };

      const flattenBuffer = (buf: LiveTtsBuffer): Uint8Array => {
        if (buf.flat && buf.flat.byteLength === buf.totalBytes) return buf.flat;
        const out = new Uint8Array(buf.totalBytes);
        let writeAt = 0;
        for (const c of buf.chunks) {
          out.set(c, writeAt);
          writeAt += c.byteLength;
        }
        buf.flat = out;
        return out;
      };

      try {
        for (let bIdx = startBatchIdx; bIdx < ttsBatches.length; bIdx++) {
          if (sessionRef.current !== mySession) return;
          const batch = ttsBatches[bIdx];
          const targetPos = bIdx === startBatchIdx ? pos : batch.segs[0].pos;
          const firstSeg = batch.segs.find((s) => s.pos >= targetPos) ?? batch.segs[0];
          const cacheKey = `${article.url}|${voiceName}|b${bIdx}`;

          let cached = ttsCacheRef.current.get(cacheKey);
          if (!cached) {
            const disk = await getCachedTts(cacheKey);
            if (disk) {
              cached = disk;
              ttsCacheRef.current.set(cacheKey, disk);
            }
          }
          if (sessionRef.current !== mySession) return;

          const buf: LiveTtsBuffer = cached
            ? {
                batchIdx: bIdx,
                cacheKey,
                chunks: [cached.pcm],
                flat: cached.pcm,
                totalBytes: cached.pcm.byteLength,
                sampleRate: cached.sampleRate,
                model: cached.model,
                done: true,
                error: null,
                exhausted: false,
              }
            : {
                batchIdx: bIdx,
                cacheKey,
                chunks: [],
                flat: null,
                totalBytes: 0,
                sampleRate: 24000,
                model: 'gemini-3.8-flash-tts',
                done: false,
                error: null,
                exhausted: false,
              };
          liveBufferRef.current = buf;

          setNarratedIndex(firstSeg.idx);
          setNarratedPos(firstSeg.pos);
          blockRefs.current.get(firstSeg.idx)?.scrollIntoView({ behavior: 'smooth', block: 'center' });
          let lastIdx = firstSeg.idx;

          if (!cached) {
            setBuffering(true);
            void (async () => {
              try {
                await new Promise((r) => setTimeout(r, 140));
                if (sessionRef.current !== mySession) return;
                const controller = new AbortController();
                abortRef.current = controller;
                const res = await fetch('/api/tts', {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json' },
                  body: JSON.stringify({ text: batch.text, voice: voiceName }),
                  signal: controller.signal,
                });
                if (!res.ok || !res.body) {
                  const errJson = await res.json().catch(() => null);
                  buf.exhausted = Boolean(errJson?.exhausted);
                  const msg =
                    errJson?.error ||
                    (res.status === 429
                      ? 'All Gemini speech models have reached their limit. Try again later or switch to On-device in Settings.'
                      : `Gemini speech error (HTTP ${res.status}).`);
                  buf.error = new Error(msg);
                  buf.done = true;
                  return;
                }

                buf.sampleRate = Number(res.headers.get('X-Audio-Sample-Rate')) || 24000;
                const usedModel = res.headers.get('X-TTS-Model') || 'gemini-3.8-flash-tts';
                buf.model = usedModel;
                if (sessionRef.current === mySession) {
                  setActiveModelLabel(usedModel.includes('lite') ? 'Flash Lite TTS' : 'Flash TTS');
                  if (res.headers.get('X-TTS-Fallback') === '1') {
                    setNarrationNotice('Flash TTS reached its limit · Switched to Flash Lite TTS');
                  }
                }

                const reader = res.body.getReader();
                let leftover = new Uint8Array(0);
                while (sessionRef.current === mySession) {
                  const { value, done } = await reader.read();
                  if (done) break;
                  if (!value || value.byteLength === 0) continue;
                  const combined = new Uint8Array(leftover.byteLength + value.byteLength);
                  combined.set(leftover, 0);
                  combined.set(value, leftover.byteLength);
                  const evenLen = combined.byteLength - (combined.byteLength % 2);
                  leftover = combined.slice(evenLen);
                  if (evenLen === 0) continue;
                  const frame = combined.slice(0, evenLen);
                  buf.chunks.push(frame);
                  buf.flat = null;
                  buf.totalBytes += evenLen;
                }
                buf.done = true;
                if (sessionRef.current === mySession && buf.totalBytes > 0) {
                  const full = flattenBuffer(buf);
                  if (ttsCacheRef.current.size >= 16) {
                    const oldest = ttsCacheRef.current.keys().next().value;
                    if (oldest) ttsCacheRef.current.delete(oldest);
                  }
                  ttsCacheRef.current.set(cacheKey, { pcm: full, sampleRate: buf.sampleRate, model: buf.model });
                  void putCachedTts(cacheKey, full, buf.sampleRate, buf.model);
                }
              } catch (err: any) {
                if (err?.name !== 'AbortError') {
                  buf.error = err instanceof Error ? err : new Error('Gemini speech unavailable.');
                }
                buf.done = true;
              }
            })();
          } else {
            setActiveModelLabel(cached.model.includes('lite') ? 'Flash Lite TTS' : 'Flash TTS');
            setBuffering(false);
          }

          const startRatio = batch.text.length ? firstSeg.startChar / batch.text.length : 0;
          const initEst = cached
            ? cached.pcm.byteLength
            : Math.max(16384, batch.text.length * 3200);
          let readOffset = bIdx === startBatchIdx && startRatio > 0 ? Math.floor(startRatio * initEst) : 0;
          readOffset -= readOffset % 2;
          const chunkSize = 24000 * 2 * 2;

          while (sessionRef.current === mySession) {
            if (pendingSeekRef.current >= 0) {
              const target = pendingSeekRef.current;
              pendingSeekRef.current = -1;
              for (const src of activeSourcesRef.current) {
                try {
                  src.stop();
                } catch {
                  // Ignore
                }
              }
              activeSourcesRef.current.clear();
              nextStartTimeRef.current = ctx.currentTime + 0.04;
              readOffset = target - (target % 2);
            }

            if (buf.totalBytes > readOffset) {
              while (sessionRef.current === mySession && pendingSeekRef.current < 0 && nextStartTimeRef.current > ctx.currentTime + 2.2) {
                await new Promise((r) => setTimeout(r, 80));
              }
              if (sessionRef.current !== mySession) return;
              if (pendingSeekRef.current >= 0) continue;
              setBuffering(false);
              const flat = flattenBuffer(buf);
              const slice = flat.subarray(readOffset, Math.min(flat.byteLength, readOffset + chunkSize));
              readOffset += schedulePcm(slice, buf.sampleRate);
              const estTotal = buf.done
                ? buf.totalBytes
                : Math.max(readOffset, batch.text.length * 3200);
              lastIdx = updateHighlight(batch, readOffset, estTotal, lastIdx);
            } else if (buf.done) {
              if (buf.error) {
                const err: any = buf.error;
                err.exhausted = buf.exhausted;
                throw err;
              }
              break;
            } else {
              setBuffering(true);
              await new Promise((r) => setTimeout(r, 80));
            }
          }

          setBuffering(false);
          while (sessionRef.current === mySession && pendingSeekRef.current < 0 && nextStartTimeRef.current > ctx.currentTime + 0.08) {
            await new Promise((r) => setTimeout(r, 80));
          }
        }
        if (sessionRef.current === mySession) stopNarration();
      } catch (err: any) {
        if (sessionRef.current !== mySession || err?.name === 'AbortError') return;
        liveBufferRef.current = null;
        teardownAudio();
        setNarrationStatus('idle');
        setBuffering(false);
        setNarrationExhausted(Boolean(err?.exhausted));
        setNarrationNotice(err?.message || 'Gemini speech unavailable.');
      }
    },
    [article.url, geminiVoiceIdx, rateIdx, segments, showToast, speakLocalFrom, stopNarration, teardownAudio, ttsBatches, ttsEngine, voiceIdx],
  );

  const handleTogglePlay = () => {
    haptics.toggle(narrationStatus !== 'playing');
    if (narrationStatus === 'playing') {
      if (usingGemini && audioCtxRef.current) {
        audioCtxRef.current.suspend().catch(() => {});
      } else {
        sessionRef.current += 1;
        if (speechSupported) window.speechSynthesis.cancel();
      }
      setNarrationStatus('paused');
      setBuffering(false);
    } else if (usingGemini && audioCtxRef.current && audioCtxRef.current.state === 'suspended') {
      audioCtxRef.current.resume().catch(() => {});
      setNarrationStatus('playing');
    } else {
      const pos = Math.max(0, segments.findIndex((s) => s.idx === narratedIndex));
      speakFrom(pos);
    }
  };

  const handleStep = (delta: number) => {
    haptics.segmentTick();
    const cur = Math.max(0, segments.findIndex((s) => s.idx === narratedIndex));
    const nextPos = Math.max(0, Math.min(segments.length - 1, cur + delta));
    const buf = liveBufferRef.current;
    if (usingGemini && buf && !buf.error) {
      const targetBatchIdx = Math.max(0, ttsBatches.findIndex((b) => b.segs.some((s) => s.pos >= nextPos)));
      if (targetBatchIdx === buf.batchIdx) {
        const batch = ttsBatches[targetBatchIdx];
        const seg = batch.segs.find((s) => s.pos >= nextPos) ?? batch.segs[0];
        const ratio = batch.text.length ? seg.startChar / batch.text.length : 0;
        const estTotal = buf.done ? buf.totalBytes : Math.max(buf.totalBytes, batch.text.length * 3200);
        pendingSeekRef.current = Math.max(0, Math.floor(ratio * estTotal));
        setNarratedIndex(seg.idx);
        setNarratedPos(seg.pos);
        blockRefs.current.get(seg.idx)?.scrollIntoView({ behavior: 'smooth', block: 'center' });
        return;
      }
    }
    speakFrom(nextPos);
  };

  const handleCycleRate = () => {
    haptics.segmentTick();
    const next = (rateIdx + 1) % RATES.length;
    setRateIdx(next);
    try {
      localStorage.setItem('starreader_tts_rate_idx', String(next));
    } catch {
      // Ignore
    }
    if (!usingGemini && narrationStatus === 'playing') {
      speakLocalFrom(Math.max(0, segments.findIndex((s) => s.idx === narratedIndex)), ++sessionRef.current, next, voiceIdx);
    }
  };

  const handleCycleVoice = () => {
    haptics.segmentTick();
    if (usingGemini) {
      const next = (geminiVoiceIdx + 1) % GEMINI_VOICES.length;
      setGeminiVoiceIdx(next);
      try {
        localStorage.setItem('starreader_gemini_voice', GEMINI_VOICES[next].name);
      } catch {
        // Ignore
      }
      if (narrationStatus === 'playing') {
        speakFrom(Math.max(0, segments.findIndex((s) => s.idx === narratedIndex)), rateIdx, next);
      }
      return;
    }
    if (!voices.length) return;
    const next = (voiceIdx + 1) % voices.length;
    setVoiceIdx(next);
    if (narrationStatus === 'playing') {
      speakLocalFrom(Math.max(0, segments.findIndex((s) => s.idx === narratedIndex)), ++sessionRef.current, rateIdx, next);
    }
  };

  // Sync non-persistent OS / Quick Settings media control while listening
  const mediaHandlersRef = useRef({ handleTogglePlay, handleStep, stopNarration });
  mediaHandlersRef.current = { handleTogglePlay, handleStep, stopNarration };

  useEffect(() => {
    if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) return;
    const ms = navigator.mediaSession;
    const clearMedia = () => {
      try {
        ms.metadata = null;
        ms.playbackState = 'none';
        ms.setActionHandler('play', null);
        ms.setActionHandler('pause', null);
        ms.setActionHandler('previoustrack', null);
        ms.setActionHandler('nexttrack', null);
        ms.setActionHandler('stop', null);
      } catch {
        // Ignore unsupported handlers
      }
    };

    if (narrationStatus === 'idle' || !detail) {
      clearMedia();
      return;
    }

    const voiceLabel = usingGemini
      ? GEMINI_VOICES[geminiVoiceIdx]?.name ?? ''
      : voices[voiceIdx]?.name ?? '';
    const artist = voiceLabel ? `${siteName} · ${voiceLabel}` : siteName;
    const artworkSrc = heroUrl
      ? heroUrl.startsWith('http')
        ? `/api/image-proxy?url=${encodeURIComponent(heroUrl)}`
        : heroUrl
      : '';

    try {
      ms.metadata = new MediaMetadata({
        title: detail.title || article.title || 'Star Reader',
        artist,
        album: detail.category || siteName,
        artwork: artworkSrc ? [{ src: artworkSrc, sizes: '512x512', type: 'image/jpeg' }] : [],
      });
      ms.playbackState = narrationStatus === 'playing' ? 'playing' : 'paused';
      ms.setActionHandler('play', () => mediaHandlersRef.current.handleTogglePlay());
      ms.setActionHandler('pause', () => mediaHandlersRef.current.handleTogglePlay());
      ms.setActionHandler('previoustrack', () => mediaHandlersRef.current.handleStep(-1));
      ms.setActionHandler('nexttrack', () => mediaHandlersRef.current.handleStep(1));
      ms.setActionHandler('stop', () => mediaHandlersRef.current.stopNarration());
    } catch {
      // Ignore browsers lacking full MediaMetadata support
    }

    return clearMedia;
  }, [article.title, detail, geminiVoiceIdx, heroUrl, narrationStatus, siteName, usingGemini, voiceIdx, voices]);

  const fetchSummary = useCallback(
    async (force = false) => {
      if (!detail) return;
      if (!force) {
        if (summaryStatus === 'ready') {
          haptics.confirm();
          setSummarySeen(true);
          setSummaryOpen(true);
          return;
        }
        if (summaryStatus === 'error') {
          haptics.cardTap();
          setSummaryOpen(true);
          return;
        }
        if (summaryStatus === 'loading') {
          haptics.segmentTick();
          setSummaryOpen(true);
          return;
        }
      }

      haptics.confirm();
      summaryAbortRef.current?.abort();
      const controller = new AbortController();
      summaryAbortRef.current = controller;
      setSummaryOpen(true);
      setSummaryStatus('loading');
      setSummarySeen(true);
      setSummaryError(null);
      setSummaryText(null);
      try {
        const res = await fetch('/api/summarize', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Accept: 'text/event-stream',
          },
          body: JSON.stringify({ title: detail.title, blocks: detail.blocks }),
          signal: controller.signal,
        });

        const contentType = res.headers.get('content-type') ?? '';
        if (res.ok && contentType.includes('text/event-stream') && res.body) {
          const reader = res.body.getReader();
          const decoder = new TextDecoder();
          let buffer = '';
          let full = '';
          let streamError: string | null = null;
          let gotDone = false;

          const processBlock = (block: string) => {
            let eventName = 'message';
            const dataLines: string[] = [];
            for (const rawLine of block.split(/\r?\n/)) {
              if (rawLine.startsWith('event:')) eventName = rawLine.slice(6).trim();
              else if (rawLine.startsWith('data:')) dataLines.push(rawLine.slice(5).trim());
            }
            if (dataLines.length === 0) return;
            let payload: any = null;
            try {
              payload = JSON.parse(dataLines.join('\n'));
            } catch {
              return;
            }
            if (eventName === 'delta' && typeof payload?.text === 'string' && payload.text) {
              full += payload.text;
              setSummaryText(full);
            } else if (eventName === 'done') {
              gotDone = true;
              const finalText = typeof payload?.summary === 'string' ? payload.summary.trim() : full.trim();
              if (finalText) {
                full = finalText;
                setSummaryText(finalText);
              }
            } else if (eventName === 'error') {
              streamError = typeof payload?.error === 'string' ? payload.error : 'Could not generate summary.';
            }
          };

          while (true) {
            const { value, done } = await reader.read();
            if (controller.signal.aborted) return;
            if (done) break;
            buffer += decoder.decode(value, { stream: true });
            const blocks = buffer.split(/\r?\n\r?\n/);
            buffer = blocks.pop() ?? '';
            for (const b of blocks) {
              if (b.trim()) processBlock(b);
            }
          }
          buffer += decoder.decode();
          if (buffer.trim()) processBlock(buffer);

          if (controller.signal.aborted) return;
          if (streamError && !full.trim()) throw new Error(streamError);
          if (!full.trim() && !gotDone) throw new Error('Gemini returned an empty summary. Try again.');
          setSummaryStatus('ready');
          haptics.refreshDone();
          return;
        }

        const data = await res.json();
        if (!res.ok) throw new Error(data.error || 'Could not generate summary.');
        if (controller.signal.aborted) return;
        setSummaryText(data.summary);
        setSummaryStatus('ready');
        haptics.refreshDone();
      } catch (err: any) {
        if (err?.name === 'AbortError' || controller.signal.aborted) return;
        setSummaryError(err instanceof Error ? err.message : 'Could not generate summary.');
        setSummaryStatus('error');
      }
    },
    [detail, summaryStatus],
  );

  const handleShare = async () => {
    haptics.cardTap();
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
    const top = el.scrollTop;
    setScrollTop(top);
    const maxScroll = Math.max(1, el.scrollHeight - el.clientHeight);
    setReadProgress(Math.max(0, Math.min(1, top / maxScroll)));

    if (narrationStatus !== 'idle') return;
    if (top > lastScrollTop.current + 14 && top > 110) setToolbarHidden(true);
    else if (top < lastScrollTop.current - 6 || top < 60) setToolbarHidden(false);
    lastScrollTop.current = top;
  };

  const showStandfirst = useMemo(() => {
    if (!detail?.standfirst) return false;
    const first = detail.blocks.find((b) => !b.heading)?.text ?? '';
    return !first.startsWith(detail.standfirst.slice(0, 40));
  }, [detail]);

  const firstBodyIdx = useMemo(
    () => (detail ? detail.blocks.findIndex((b) => !b.heading && !b.bullet && b.text.length > 60) : -1),
    [detail],
  );

  const bookmarkTarget: Article = detail
    ? {
        url: detail.url,
        title: detail.title,
        imageUrl: detail.imageUrl,
        category: detail.category,
        source: detail.source,
        publishedAt: 0,
      }
    : article;

  const hasHero = Boolean(heroUrl && !error);
  const collapsed = hasHero ? scrollTop > 160 : scrollTop > 28;
  const parallaxY = Math.min(72, scrollTop * 0.36);
  const activeGeminiVoice = GEMINI_VOICES[geminiVoiceIdx] ?? GEMINI_VOICES[0];
  const voiceLabel = usingGemini
    ? activeGeminiVoice.name
    : voices[voiceIdx]?.name?.split(' ').slice(0, 2).join(' ') ?? '';
  const listening = narrationStatus !== 'idle';

  return (
    <div
      style={dynamicStyle}
      className="animate-reader-enter theme-morph relative flex h-full flex-col overflow-hidden bg-[var(--sr-surface)] text-[var(--sr-on-surface)]"
    >
      {/* Floating adaptive chrome bar that morphs from translucent hero buttons into a crisp tonal bar */}
      <header
        className={`theme-morph absolute inset-x-0 top-0 z-30 transition-all duration-300 ${
          collapsed || !hasHero
            ? 'bg-[var(--sr-surface-container)]/92 shadow-[0_1px_0_var(--sr-outline-variant)]/70 backdrop-blur-md'
            : 'bg-transparent'
        }`}
      >
        <div className="flex h-14 items-center justify-between gap-2 px-3">
          <div className="flex min-w-0 items-center gap-2">
            <button
              type="button"
              onClick={() => {
                haptics.cardTap();
                stopNarration();
                onBack();
              }}
              aria-label="Back to headlines"
              className={`spring-morph flex h-11 w-11 shrink-0 items-center justify-center rounded-full active:scale-90 ${
                collapsed || !hasHero
                  ? 'bg-[var(--sr-surface-highest)] text-[var(--sr-on-surface)]'
                  : 'bg-black/42 text-white backdrop-blur-md hover:bg-black/58'
              }`}
            >
              <ArrowLeft className="h-5 w-5" />
            </button>
            <div
              className={`min-w-0 transition-all duration-300 ${
                collapsed || !hasHero ? 'translate-y-0 opacity-100' : 'translate-y-1 opacity-0 pointer-events-none'
              }`}
            >
              <div className="truncate text-[13px] font-bold text-[var(--sr-on-surface)]">
                {detail?.title ?? siteName}
              </div>
              <div className="truncate text-[11px] font-medium text-[var(--sr-on-surface-variant)]">
                {siteName}
                {detail ? ` · ${readMinutes} min read` : ''}
              </div>
            </div>
          </div>

          <div className="flex shrink-0 items-center gap-1.5">
            <BookmarkButton
              saved={isBookmarked}
              variant={collapsed || !hasHero ? 'reader' : 'overlay'}
              onToggle={() => onToggleBookmark(bookmarkTarget)}
            />
            <button
              type="button"
              onClick={handleShare}
              aria-label="Share article"
              className={`spring-morph flex h-11 w-11 items-center justify-center rounded-full active:scale-90 ${
                collapsed || !hasHero
                  ? 'bg-[var(--sr-surface-container)] text-[var(--sr-on-surface)] hover:bg-[var(--sr-surface-highest)]'
                  : 'bg-black/42 text-white backdrop-blur-md hover:bg-black/58'
              }`}
            >
              <Share2 className="h-[18px] w-[18px]" />
            </button>
          </div>
        </div>

        {/* Live Wavy Reading Progress Bar anchored beneath the morphed top bar */}
        {detail && collapsed && (
          <div className="px-3 pb-1.5">
            <WavyProgressBar progress={readProgress} />
          </div>
        )}
      </header>

      {/* Material 3 Expressive pill notification shown only when the summary is ready (or errored) */}
      {!loading && detail && ((summaryStatus === 'ready' && !summarySeen) || summaryStatus === 'error') && (
        <div className="animate-pill-drop pointer-events-none absolute top-[74px] left-1/2 z-30">
          <div className="relative flex items-center justify-center">
            {summaryStatus === 'ready' && !summarySeen && (
              <span
                aria-hidden="true"
                className="animate-gemini-halo pointer-events-none absolute inset-0 rounded-full bg-[var(--sr-primary)]"
              />
            )}
            <button
              type="button"
              onClick={() => fetchSummary(false)}
              className={`spring-morph pointer-events-auto relative flex items-center gap-2.5 rounded-full border py-2 pl-2 pr-4 shadow-[0_12px_30px_-8px_rgba(0,0,0,0.36)] active:scale-[0.91] active:rounded-[16px] ${
                summaryStatus === 'error'
                  ? 'border-[#410002]/12 bg-[#ffdada] text-[#410002] dark:border-[#ffdad6]/14 dark:bg-[#93000a] dark:text-[#ffdad6]'
                  : 'border-white/14 bg-[var(--sr-primary)] text-[var(--sr-on-primary)]'
              }`}
            >
              <span className="flex h-7 w-7 items-center justify-center rounded-full bg-current/16">
                <Sparkles className="h-[15px] w-[15px]" />
              </span>
              <span className="text-[13.5px] font-bold whitespace-nowrap">
                {summaryStatus === 'error' ? 'Summary failed' : 'Summary ready'}
              </span>
              <span className="text-xs font-bold opacity-85 whitespace-nowrap">
                {summaryStatus === 'error' ? 'Retry' : 'View'}
              </span>
            </button>
          </div>
        </div>
      )}

      {/* Scrollable Article Experience */}
      <div
        ref={scrollContainerRef}
        onScroll={handleScroll}
        className="phone-scroll flex-1 overflow-y-auto pb-36"
      >
        {/* Full-bleed Parallax Hero Artwork */}
        {hasHero && heroUrl && (
          <div className="relative h-[272px] w-full overflow-hidden bg-[var(--sr-primary-container)]">
            <div
              className="h-[120%] w-full will-change-transform"
              style={{ transform: `translateY(${parallaxY}px)` }}
            >
              <NewsImage
                url={heroUrl}
                source={article.source}
                alt={detail?.title ?? article.title}
                hq
                className="h-full w-full"
              />
            </div>
            <div className="pointer-events-none absolute inset-0 bg-gradient-to-b from-black/45 via-transparent to-black/52" />
            <div className="pointer-events-none absolute inset-x-0 bottom-10 px-5">
              <div className="inline-flex items-center gap-1.5 text-[11.5px] font-bold tracking-wide text-white/95 drop-shadow">
                <span>{articleTag(detail ?? article, true)}</span>
                {seedHex && (
                  <span
                    className="inline-block h-2 w-2 rounded-full ring-2 ring-white/80"
                    style={{ backgroundColor: seedHex }}
                    aria-hidden="true"
                  />
                )}
              </div>
            </div>
          </div>
        )}

        {/* Curved expressive article sheet overlapping the hero */}
        <div
          className={`theme-morph relative bg-[var(--sr-surface)] ${
            hasHero ? '-mt-7 rounded-t-[36px] px-5 pt-6 shadow-[0_-10px_30px_-14px_rgba(0,0,0,0.2)]' : 'px-5 pt-20'
          }`}
        >
          {/* Loading state */}
          {loading && (
            <div className="flex min-h-[260px] flex-col items-center justify-center gap-5 py-10 text-center">
              <LoadingShape size="lg" />
              <div className="max-w-sm space-y-2">
                <p className="font-display-expressive text-[22px] font-bold leading-snug text-balance">
                  {article.title}
                </p>
                <p className="text-xs font-medium text-[var(--sr-on-surface-variant)]">
                  Preparing your expressive reading view…
                </p>
              </div>
            </div>
          )}

          {/* Error state */}
          {!loading && error && (
            <div className="flex min-h-[300px] flex-col items-center justify-center gap-4 px-4 py-12 text-center">
              <div className="flex h-20 w-20 items-center justify-center rounded-[28px] bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)]">
                <BookOpen className="h-9 w-9" />
              </div>
              <p className="max-w-xs text-base font-semibold leading-relaxed">{error}</p>
              <div className="flex flex-wrap justify-center gap-3">
                <button
                  type="button"
                  onClick={onRetry}
                  className="spring-morph rounded-full bg-[var(--sr-primary)] px-6 py-2.5 text-sm font-bold text-[var(--sr-on-primary)] active:scale-95"
                >
                  Retry
                </button>
                <a
                  href={article.url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="spring-morph rounded-full border border-[var(--sr-outline)] px-5 py-2.5 text-sm font-bold active:scale-95"
                >
                  Open in browser
                </a>
              </div>
            </div>
          )}

          {/* Full Expressive Article Body */}
          {!loading && !error && detail && (
            <article className="mx-auto max-w-[65ch] space-y-5">
              {/* Quiet metadata line above headline */}
              <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-xs font-bold text-[var(--sr-primary)]">
                {!hasHero && (
                  <>
                    <span>{articleTag(detail, true)}</span>
                    <span aria-hidden="true" className="opacity-45">·</span>
                  </>
                )}
                <span className="tabular-nums">{readMinutes} min read</span>
                {detail.published && (
                  <>
                    <span aria-hidden="true" className="opacity-45">·</span>
                    <span className="font-semibold text-[var(--sr-on-surface-variant)]">
                      {detail.published}
                    </span>
                  </>
                )}
              </div>

              {/* Expressive Variable Display Headline */}
              <h1
                ref={(el) => {
                  if (el) blockRefs.current.set(-1, el);
                }}
                className={`animate-pop-in font-display-expressive rounded-[20px] text-[28px] leading-[1.12] font-extrabold text-balance transition-colors duration-300 ${
                  listening && narratedIndex === -1
                    ? '-mx-3 bg-[var(--sr-primary-container)] px-3 py-2 text-[var(--sr-on-primary-container)]'
                    : ''
                }`}
              >
                {detail.title}
              </h1>

              {/* Author line + Quick AI Summary action row */}
              <div className="flex flex-wrap items-center justify-between gap-3 border-y border-[var(--sr-outline-variant)]/70 py-3">
                <div className="min-w-0 text-xs leading-snug">
                  <div className="font-bold text-[var(--sr-on-surface)]">
                    {detail.author ? `By ${detail.author}` : siteName}
                  </div>
                  <div className="text-[var(--sr-on-surface-variant)]">{siteName}</div>
                </div>
                <button
                  type="button"
                  onClick={() => fetchSummary(false)}
                  className="spring-morph inline-flex shrink-0 items-center gap-1.5 rounded-full bg-[var(--sr-primary-container)] px-4 py-2 text-xs font-bold text-[var(--sr-on-primary-container)] active:scale-95"
                >
                  <Sparkles className="h-3.5 w-3.5" />
                  Key points
                </button>
              </div>

              {/* Standfirst / Deck */}
              {showStandfirst && (
                <p
                  className="animate-pop-in font-editorial text-[18px] leading-[1.52] italic text-[var(--sr-on-surface-variant)]"
                  style={{ animationDelay: '55ms' }}
                >
                  {detail.standfirst}
                </p>
              )}

              {/* Article Paragraphs with drop cap on lead paragraph */}
              <div className="space-y-4.5 pt-1">
                {detail.blocks.map((block, i) => {
                  const active = listening && narratedIndex === i;
                  const highlight = active
                    ? '-mx-3 rounded-[18px] bg-[var(--sr-primary-container)] px-3 py-2 text-[var(--sr-on-primary-container)]'
                    : '';
                  const bodyStyle = { fontSize: `${17.2 * fontScale}px`, lineHeight: 1.72 };

                  if (block.heading) {
                    return (
                      <h2
                        key={i}
                        ref={(el) => {
                          if (el) blockRefs.current.set(i, el);
                        }}
                        className={`font-display-expressive pt-3 text-[22px] leading-tight font-bold transition-colors duration-300 ${highlight}`}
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
                        className={`flex gap-3 transition-colors duration-300 ${highlight}`}
                        style={bodyStyle}
                      >
                        <span
                          className="mt-[0.58em] h-2 w-2 shrink-0 rounded-[3px] bg-[var(--sr-primary)]"
                          aria-hidden="true"
                        />
                        <p className="font-reading flex-1">{block.text}</p>
                      </div>
                    );
                  }
                  return (
                    <p
                      key={i}
                      ref={(el) => {
                        if (el) blockRefs.current.set(i, el);
                      }}
                      className={`font-reading transition-colors duration-300 ${
                        i === firstBodyIdx && !active ? 'article-dropcap' : ''
                      } ${highlight}`}
                      style={bodyStyle}
                    >
                      {block.text}
                    </p>
                  );
                })}
              </div>

              {/* Expressive End-of-Story Card */}
              <div className="theme-morph mt-6 space-y-4 rounded-[30px] bg-[var(--sr-surface-high)] p-5">
                <div className="flex items-center justify-between gap-3">
                  <div>
                    <div className="font-display-expressive text-lg font-bold">Finished reading</div>
                    <p className="text-xs text-[var(--sr-on-surface-variant)]">
                      Story published by {siteName}
                    </p>
                  </div>
                  <BookmarkButton
                    saved={isBookmarked}
                    variant="reader"
                    onToggle={() => onToggleBookmark(bookmarkTarget)}
                  />
                </div>
                <div className="flex flex-wrap gap-2.5">
                  <button
                    type="button"
                    onClick={() => fetchSummary(false)}
                    className="spring-morph inline-flex h-10 items-center justify-center gap-1.5 whitespace-nowrap rounded-full bg-[var(--sr-primary)] px-4 text-[12.5px] font-bold leading-none text-[var(--sr-on-primary)] active:scale-95"
                  >
                    <Sparkles className="h-[15px] w-[15px] shrink-0" />
                    Summarize story
                  </button>
                  <a
                    href={detail.url}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="spring-morph inline-flex h-10 items-center justify-center gap-1.5 whitespace-nowrap rounded-full bg-[var(--sr-surface)] px-4 text-[12.5px] font-bold leading-none text-[var(--sr-on-surface)] active:scale-95"
                  >
                    Read on {siteShortName}
                    <ExternalLink className="h-[15px] w-[15px] shrink-0" />
                  </a>
                </div>
              </div>
            </article>
          )}
        </div>
      </div>

      {/* Reimagined Floating Reading Capsule -> Morphs into Expressive Narration Studio */}
      {!loading && detail && (
        <div
          className={`pointer-events-none absolute inset-x-0 bottom-4 z-30 flex justify-center px-3 transition-transform duration-300 ${
            toolbarHidden && !listening ? 'translate-y-28' : 'translate-y-0'
          }`}
          style={{ transitionTimingFunction: 'var(--spring-spatial)' }}
        >
          <div
            className={`spring-morph theme-morph pointer-events-auto shadow-[0_18px_42px_-12px_rgba(0,0,0,0.34)] ring-1 ring-[var(--sr-outline-variant)]/40 backdrop-blur-md ${
              listening
                ? 'w-full max-w-[368px] rounded-[32px] bg-[var(--sr-surface-highest)]/96 px-4 py-3 text-[var(--sr-on-surface)]'
                : 'rounded-full bg-[var(--sr-secondary-container)]/95 px-2 py-1.5 text-[var(--sr-on-secondary-container)]'
            }`}
          >
            {listening ? (
              <div className="space-y-3">
                {/* Equalizer + active paragraph position */}
                <div className="flex items-center justify-between gap-3">
                  <div className="flex items-center gap-2.5 min-w-0">
                    <div className="flex h-5 items-end gap-[3px]" aria-hidden="true">
                      {[0, 120, 240, 80].map((delay, idx) => (
                        <span
                          key={idx}
                          className={`w-[3px] rounded-full bg-[var(--sr-primary)] ${
                            narrationStatus === 'playing' ? 'animate-eq-bar h-full' : 'h-1.5'
                          }`}
                          style={{ animationDelay: `${delay}ms` }}
                        />
                      ))}
                    </div>
                    <div className="min-w-0">
                      <div className="truncate text-[12.5px] font-bold">
                        {buffering
                          ? 'Preparing broadcast…'
                          : narrationStatus === 'playing'
                            ? usingGemini
                              ? `${activeModelLabel} · ${activeGeminiVoice.name}`
                              : 'Listening live'
                            : 'Paused'}
                      </div>
                      <div className="text-[10.5px] font-medium text-[var(--sr-on-surface-variant)] tabular-nums">
                        Paragraph {Math.min(segments.length, narratedPos + 1)} of {segments.length}
                        {usingGemini ? ` · ${activeGeminiVoice.trait}` : ''}
                      </div>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => {
                      haptics.cardTap();
                      stopNarration();
                    }}
                    aria-label="Close audio player"
                    className="spring-morph flex h-9.5 w-9.5 shrink-0 items-center justify-center rounded-full bg-[var(--sr-surface)] text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-primary-container)] hover:text-[var(--sr-on-primary-container)] active:scale-[0.84] active:rounded-[12px]"
                  >
                    <X className="h-4 w-4" />
                  </button>
                </div>

                {/* Material 3 Expressive transport controls (no redundant seekbar) */}
                <div className="flex items-center justify-between gap-2">
                  <button
                    type="button"
                    onClick={handleCycleRate}
                    className="spring-morph flex h-9.5 min-w-[56px] items-center justify-center rounded-[20px] bg-[var(--sr-surface)] px-3.5 text-xs font-bold tabular-nums hover:bg-[var(--sr-primary-container)] hover:text-[var(--sr-on-primary-container)] active:scale-[0.88] active:rounded-[12px]"
                  >
                    <span key={rateIdx} className="animate-pop-in">
                      {RATES[rateIdx]}×
                    </span>
                  </button>

                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => handleStep(-1)}
                      aria-label="Previous paragraph"
                      className="spring-morph flex h-11 w-11 items-center justify-center rounded-full bg-[var(--sr-secondary-container)] text-[var(--sr-on-secondary-container)] hover:bg-[var(--sr-primary-container)] hover:text-[var(--sr-on-primary-container)] active:scale-[0.84] active:rounded-[13px]"
                    >
                      <SkipBack className="h-4.5 w-4.5" />
                    </button>
                    <button
                      type="button"
                      onClick={handleTogglePlay}
                      aria-label={narrationStatus === 'playing' ? 'Pause' : 'Resume'}
                      className={`spring-morph flex h-[54px] items-center justify-center bg-[var(--sr-primary)] text-[var(--sr-on-primary)] shadow-md active:scale-[0.86] active:rounded-[14px] ${
                        narrationStatus === 'playing' ? 'w-[66px] rounded-[18px]' : 'w-[56px] rounded-full'
                      }`}
                    >
                      <span key={narrationStatus} className="animate-pop-in flex items-center justify-center">
                        {narrationStatus === 'playing' ? (
                          <Pause className="h-6 w-6 fill-current" />
                        ) : (
                          <Play className="ml-0.5 h-6 w-6 fill-current" />
                        )}
                      </span>
                    </button>
                    <button
                      type="button"
                      onClick={() => handleStep(1)}
                      aria-label="Next paragraph"
                      className="spring-morph flex h-11 w-11 items-center justify-center rounded-full bg-[var(--sr-secondary-container)] text-[var(--sr-on-secondary-container)] hover:bg-[var(--sr-primary-container)] hover:text-[var(--sr-on-primary-container)] active:scale-[0.84] active:rounded-[13px]"
                    >
                      <SkipForward className="h-4.5 w-4.5" />
                    </button>
                  </div>

                  <button
                    type="button"
                    onClick={handleCycleVoice}
                    disabled={!voiceLabel}
                    className="spring-morph flex h-9.5 max-w-[96px] min-w-[60px] items-center justify-center truncate rounded-[20px] bg-[var(--sr-surface)] px-3.5 text-xs font-bold hover:bg-[var(--sr-primary-container)] hover:text-[var(--sr-on-primary-container)] disabled:opacity-40 active:scale-[0.88] active:rounded-[12px]"
                  >
                    <span key={voiceLabel} className="animate-pop-in truncate">
                      {voiceLabel || 'Voice'}
                    </span>
                  </button>
                </div>
              </div>
            ) : (
              <div className="flex items-center gap-0.5">
                <button
                  type="button"
                  onClick={() => fetchSummary(false)}
                  aria-label="Summarize article"
                  className={`spring-morph relative flex h-10 w-10 items-center justify-center rounded-full active:scale-90 ${
                    summaryStatus === 'ready' && !summarySeen
                      ? 'bg-[var(--sr-primary)] text-[var(--sr-on-primary)]'
                      : 'bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)]'
                  }`}
                >
                  {summaryStatus === 'loading' && (
                    <svg
                      viewBox="0 0 36 36"
                      className="h-8 w-8 animate-spin text-[var(--sr-primary)]"
                      aria-hidden="true"
                    >
                      <circle
                        cx="18"
                        cy="18"
                        r="14.5"
                        fill="none"
                        stroke="currentColor"
                        strokeOpacity="0.2"
                        strokeWidth="2.6"
                      />
                      <path
                        d="M18 3.5a14.5 14.5 0 0 1 12.5 7.2"
                        fill="none"
                        stroke="currentColor"
                        strokeWidth="2.6"
                        strokeLinecap="round"
                      />
                    </svg>
                  )}
                  <Sparkles className={summaryStatus === 'loading' ? 'absolute h-3.5 w-3.5' : 'h-[18px] w-[18px]'} />
                </button>
                <div className="mx-1 h-5 w-px bg-[var(--sr-on-secondary-container)]/18" />
                <button
                  type="button"
                  onClick={() => {
                    haptics.segmentTick();
                    onFontScale(Math.max(0.8, Number((fontScale - 0.1).toFixed(1))));
                  }}
                  aria-label="Decrease text size"
                  className="spring-morph flex h-10 min-w-[40px] items-center justify-center rounded-full px-2 text-sm font-extrabold hover:bg-black/8 active:scale-90"
                >
                  A−
                </button>
                <button
                  type="button"
                  onClick={() => {
                    haptics.segmentTick();
                    onFontScale(Math.min(1.6, Number((fontScale + 0.1).toFixed(1))));
                  }}
                  aria-label="Increase text size"
                  className="spring-morph flex h-10 min-w-[40px] items-center justify-center rounded-full px-2 text-sm font-extrabold hover:bg-black/8 active:scale-90"
                >
                  A+
                </button>
                <div className="mx-1 h-5 w-px bg-[var(--sr-on-secondary-container)]/18" />
                <button
                  type="button"
                  onClick={() => {
                    haptics.confirm();
                    speakFrom(0);
                  }}
                  className="spring-morph flex h-10 items-center gap-1.5 rounded-full bg-[var(--sr-primary)] px-4 text-sm font-bold text-[var(--sr-on-primary)] whitespace-nowrap active:scale-95"
                >
                  <Play className="h-4 w-4 fill-current" />
                  Listen
                </button>
              </div>
            )}
          </div>
        </div>
      )}

      {narrationNotice && (
        <div className="animate-pop-in absolute inset-x-0 bottom-24 z-40 flex justify-center px-4">
          <div
            className={`w-full max-w-[360px] rounded-[26px] border px-4 py-3 shadow-xl ${
              narrationExhausted
                ? 'border-[var(--sr-on-error-container)]/15 bg-[var(--sr-error-container)] text-[var(--sr-on-error-container)]'
                : 'border-[var(--sr-on-secondary-container)]/15 bg-[var(--sr-secondary-container)] text-[var(--sr-on-secondary-container)]'
            }`}
          >
            <div className="flex items-center gap-2.5">
              <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-current/12">
                <Sparkles className="h-3.5 w-3.5" />
              </div>
              <p className="flex-1 text-xs font-medium leading-snug">{narrationNotice}</p>
              {!narrationExhausted && (
                <button
                  type="button"
                  onClick={() => setNarrationNotice(null)}
                  aria-label="Dismiss notice"
                  className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full hover:bg-current/10"
                >
                  <X className="h-3.5 w-3.5" />
                </button>
              )}
            </div>
            {narrationExhausted && (
              <div className="mt-2.5 flex items-center gap-2 pl-9">
                <button
                  type="button"
                  onClick={() => {
                    haptics.confirm();
                    onTtsEngineChange('local');
                  }}
                  className="rounded-full bg-[var(--sr-error)] px-3.5 py-1.5 text-xs font-bold text-[var(--sr-on-error)]"
                >
                  Use On-device
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setNarrationNotice(null);
                    setNarrationExhausted(false);
                  }}
                  className="rounded-full bg-current/12 px-3.5 py-1.5 text-xs font-bold"
                >
                  Dismiss
                </button>
              </div>
            )}
          </div>
        </div>
      )}

      {toast && !narrationNotice && (
        <div className="animate-pop-in pointer-events-none absolute inset-x-0 bottom-24 z-40 flex justify-center px-4">
          <div className="rounded-full bg-[var(--sr-on-surface)] px-4 py-2 text-xs font-bold text-[var(--sr-surface)] shadow-lg">
            {toast}
          </div>
        </div>
      )}

      <SummarySheet
        open={summaryOpen}
        loading={summaryStatus === 'loading'}
        summary={summaryText}
        error={summaryError}
        onDismiss={() => setSummaryOpen(false)}
        onRegenerate={() => fetchSummary(true)}
      />
    </div>
  );
}
