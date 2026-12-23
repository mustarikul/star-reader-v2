export function LoadingShape({ label }: { label?: string }) {
  return (
    <div className="flex flex-col items-center justify-center gap-3 py-6" role="status" aria-live="polite">
      <div className="flex h-12 w-12 items-center justify-center rounded-full bg-[var(--sr-primary-container)]">
        <div
          className="animate-sr-loader h-6 w-6 rounded-[8px] bg-[var(--sr-primary)]"
          aria-hidden="true"
        />
      </div>
      {label ? (
        <span className="text-sm font-medium text-[var(--sr-on-surface-variant)]">{label}</span>
      ) : (
        <span className="sr-only">Loading</span>
      )}
    </div>
  );
}
