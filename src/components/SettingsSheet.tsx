import { Download, ExternalLink, X } from 'lucide-react';
import { LoadingShape } from './LoadingShape';

export interface ReleasePayload {
  tagName: string;
  name: string;
  notes: string;
  publishedAt: string;
  htmlUrl: string;
  apkName: string | null;
  apkSizeBytes: number;
  apkUrl: string | null;
}

export type ThemeMode = 'system' | 'light' | 'dark';

export type TtsEngineMode = 'gemini' | 'local';

interface SettingsSheetProps {
  open: boolean;
  themeMode: ThemeMode;
  amoled: boolean;
  fontScale: number;
  ttsEngine: TtsEngineMode;
  audioCacheBytes: number;
  updateLoading: boolean;
  updateRelease: ReleasePayload | null;
  updateChecked: boolean;
  updateError: string | null;
  onDismiss: () => void;
  onThemeMode: (mode: ThemeMode) => void;
  onAmoled: (next: boolean) => void;
  onFontScale: (next: number) => void;
  onTtsEngine: (engine: TtsEngineMode) => void;
  onClearAudioCache: () => void;
  onCheckUpdate: () => void;
}

export function SettingsSheet({
  open,
  themeMode,
  amoled,
  fontScale,
  ttsEngine,
  audioCacheBytes,
  updateLoading,
  updateRelease,
  updateChecked,
  updateError,
  onDismiss,
  onThemeMode,
  onAmoled,
  onFontScale,
  onTtsEngine,
  onClearAudioCache,
  onCheckUpdate,
}: SettingsSheetProps) {
  if (!open) return null;

  return (
    <div
      className="absolute inset-0 z-50 flex items-end bg-black/45 backdrop-blur-[2px]"
      onClick={onDismiss}
      role="dialog"
      aria-modal="true"
      aria-label="Settings"
    >
      <div
        className="animate-sheet-up phone-scroll max-h-[86%] w-full overflow-y-auto rounded-t-[36px] bg-[var(--sr-surface-low)] px-5 pt-3 pb-8 text-[var(--sr-on-surface)] shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mx-auto mb-4 h-1 w-10 rounded-full bg-[var(--sr-outline)]/40" />

        <div className="mb-4 flex items-center justify-between px-1">
          <h2 className="font-editorial text-[26px] font-bold">Settings</h2>
          <button
            type="button"
            onClick={onDismiss}
            aria-label="Close settings"
            className="flex h-10 w-10 items-center justify-center rounded-full text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-highest)]"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="space-y-3.5">
          {/* App updates card (live GitHub Releases check) */}
          <div
            className={`rounded-[28px] p-4 ${
              updateRelease
                ? 'bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)]'
                : 'bg-[var(--sr-surface-high)]'
            }`}
          >
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 className="text-[15px] font-bold">App updates</h3>
                <p className="mt-0.5 text-xs opacity-80">v2.0 · mustarikul/star-reader-v2</p>
              </div>
              <div className="flex h-9 w-9 items-center justify-center rounded-[12px] bg-[var(--sr-surface)]/70 text-[var(--sr-primary)]">
                <Download className="h-4 w-4" />
              </div>
            </div>

            <div className="mt-3">
              {updateLoading ? (
                <div className="flex items-center gap-3 py-1">
                  <LoadingShape />
                  <span className="text-xs font-medium">Checking GitHub Releases…</span>
                </div>
              ) : updateError ? (
                <div className="space-y-2">
                  <p className="text-xs text-[var(--sr-error)]">{updateError}</p>
                  <button
                    type="button"
                    onClick={onCheckUpdate}
                    className="rounded-full bg-[var(--sr-surface-highest)] px-4 py-1.5 text-xs font-bold"
                  >
                    Try again
                  </button>
                </div>
              ) : updateRelease ? (
                <div className="space-y-2.5">
                  <p className="text-sm font-semibold">
                    Latest release: {updateRelease.tagName}
                    {updateRelease.apkSizeBytes > 0
                      ? ` · ${(updateRelease.apkSizeBytes / 1_048_576).toFixed(1)} MB`
                      : ''}
                  </p>
                  {updateRelease.notes && (
                    <p className="whitespace-pre-line text-xs leading-relaxed opacity-85">{updateRelease.notes}</p>
                  )}
                  <div className="flex flex-wrap gap-2">
                    {updateRelease.apkUrl && (
                      <a
                        href={updateRelease.apkUrl}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="inline-flex items-center gap-1.5 rounded-full bg-[var(--sr-primary)] px-4 py-2 text-xs font-bold text-[var(--sr-on-primary)]"
                      >
                        <Download className="h-3.5 w-3.5" />
                        Download APK
                      </a>
                    )}
                    <a
                      href={updateRelease.htmlUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="inline-flex items-center gap-1.5 rounded-full bg-[var(--sr-surface)]/75 px-4 py-2 text-xs font-bold text-[var(--sr-on-surface)]"
                    >
                      Release notes
                      <ExternalLink className="h-3.5 w-3.5 shrink-0" />
                    </a>
                  </div>
                </div>
              ) : (
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs text-[var(--sr-on-surface-variant)]">
                    {updateChecked ? 'No published releases found yet.' : 'Checks your GitHub Releases feed.'}
                  </span>
                  <button
                    type="button"
                    onClick={onCheckUpdate}
                    className="rounded-full bg-[var(--sr-secondary-container)] px-3.5 py-1.5 text-xs font-bold text-[var(--sr-on-secondary-container)] whitespace-nowrap"
                  >
                    Check now
                  </button>
                </div>
              )}
            </div>
          </div>

          {/* Appearance */}
          <div className="space-y-3 rounded-[28px] bg-[var(--sr-surface-high)] p-4">
            <h3 className="text-[15px] font-bold">Appearance</h3>
            <div className="grid grid-cols-3 gap-1.5 rounded-full bg-[var(--sr-surface-highest)] p-1">
              {(['system', 'light', 'dark'] as ThemeMode[]).map((mode) => {
                const selected = themeMode === mode;
                return (
                  <button
                    key={mode}
                    type="button"
                    onClick={() => onThemeMode(mode)}
                    className={`spring-morph rounded-full py-2 text-xs font-bold capitalize ${
                      selected
                        ? 'bg-[var(--sr-primary)] text-[var(--sr-on-primary)]'
                        : 'text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-high)]'
                    }`}
                  >
                    {mode}
                  </button>
                );
              })}
            </div>

            <div className="flex items-center justify-between gap-3 pt-1">
              <div>
                <div className="text-sm font-semibold">Pure black dark mode</div>
                <div className="text-xs text-[var(--sr-on-surface-variant)]">
                  OLED canvas when dark theme is active.
                </div>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={amoled}
                onClick={() => onAmoled(!amoled)}
                className={`relative h-7 w-12 shrink-0 rounded-full transition-colors ${
                  amoled ? 'bg-[var(--sr-primary)]' : 'bg-[var(--sr-outline)]/40'
                }`}
              >
                <span
                  className={`absolute top-1 left-1 h-5 w-5 rounded-full bg-white shadow transition-transform ${
                    amoled ? 'translate-x-5' : 'translate-x-0'
                  }`}
                />
              </button>
            </div>
          </div>

          {/* Reader text size */}
          <div className="space-y-2.5 rounded-[28px] bg-[var(--sr-surface-high)] p-4">
            <div className="flex items-center justify-between">
              <h3 className="text-[15px] font-bold">Reader text size</h3>
              <span className="text-xs font-bold text-[var(--sr-primary)] tabular-nums">
                {Math.round(fontScale * 100)}%
              </span>
            </div>
            <p
              className="font-editorial text-[var(--sr-on-surface-variant)]"
              style={{ fontSize: `${15 * fontScale}px`, lineHeight: 1.55 }}
            >
              Morning headlines read clearly with generous line height.
            </p>
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => onFontScale(Math.max(0.8, Number((fontScale - 0.1).toFixed(1))))}
                className="rounded-full bg-[var(--sr-secondary-container)] px-4 py-1.5 text-xs font-bold text-[var(--sr-on-secondary-container)]"
              >
                A−
              </button>
              <button
                type="button"
                onClick={() => onFontScale(1)}
                className="rounded-full bg-[var(--sr-secondary-container)] px-4 py-1.5 text-xs font-bold text-[var(--sr-on-secondary-container)]"
              >
                Reset
              </button>
              <button
                type="button"
                onClick={() => onFontScale(Math.min(1.6, Number((fontScale + 0.1).toFixed(1))))}
                className="rounded-full bg-[var(--sr-secondary-container)] px-4 py-1.5 text-xs font-bold text-[var(--sr-on-secondary-container)]"
              >
                A+
              </button>
            </div>
          </div>

          {/* Speech engine (Gemini default vs On-device) + 48h audio cache */}
          <div className="space-y-3 rounded-[28px] bg-[var(--sr-surface-high)] p-4">
            <div>
              <h3 className="text-[15px] font-bold">Speech engine</h3>
              <p className="mt-0.5 text-xs text-[var(--sr-on-surface-variant)]">
                Gemini tries Flash TTS, then Flash Lite TTS. On-device uses browser speech with no limits.
              </p>
            </div>
            <div className="grid grid-cols-2 gap-1.5 rounded-full bg-[var(--sr-surface-highest)] p-1">
              {(
                [
                  ['gemini', 'Gemini'],
                  ['local', 'On-device'],
                ] as Array<[TtsEngineMode, string]>
              ).map(([value, label]) => {
                const selected = ttsEngine === value;
                return (
                  <button
                    key={value}
                    type="button"
                    onClick={() => onTtsEngine(value)}
                    className={`spring-morph rounded-full py-2 text-xs font-bold ${
                      selected
                        ? 'bg-[var(--sr-primary)] text-[var(--sr-on-primary)]'
                        : 'text-[var(--sr-on-surface-variant)] hover:bg-[var(--sr-surface-high)]'
                    }`}
                  >
                    {label}
                  </button>
                );
              })}
            </div>
            <div className="flex items-center justify-between gap-3 pt-1">
              <div>
                <div className="text-sm font-semibold">Cached narration</div>
                <div className="text-xs text-[var(--sr-on-surface-variant)]">
                  {audioCacheBytes <= 0
                    ? 'No cached narration yet (saved for 48 hours)'
                    : audioCacheBytes / 1_048_576 < 0.1
                      ? 'Less than 0.1 MB saved (48-hour cache)'
                      : `${(audioCacheBytes / 1_048_576).toFixed(1)} MB saved (48-hour cache)`}
                </div>
              </div>
              {audioCacheBytes > 0 && (
                <button
                  type="button"
                  onClick={onClearAudioCache}
                  className="shrink-0 rounded-full bg-[var(--sr-secondary-container)] px-3.5 py-1.5 text-xs font-bold text-[var(--sr-on-secondary-container)]"
                >
                  Clear
                </button>
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
