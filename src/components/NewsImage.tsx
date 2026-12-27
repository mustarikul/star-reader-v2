import { useState } from 'react';
import { Newspaper } from 'lucide-react';
import { highResImage } from '../data/sources';

interface NewsImageProps {
  url: string | null;
  source: 'ds' | 'tbs' | 'na';
  alt: string;
  hq?: boolean;
  className?: string;
}

export function NewsImage({ url, source, alt, hq = false, className = '' }: NewsImageProps) {
  const [failed, setFailed] = useState(false);
  const [triedFallback, setTriedFallback] = useState(false);

  const primarySrc = url ? (hq ? highResImage(source, url) : url) : null;
  const activeSrc = primarySrc && !triedFallback ? primarySrc : url;

  if (!activeSrc || failed) {
    return (
      <div
        className={`flex items-center justify-center bg-[var(--sr-primary-container)] text-[var(--sr-on-primary-container)] ${className}`}
        aria-label={alt}
      >
        <Newspaper className="h-7 w-7 opacity-45" strokeWidth={1.6} />
      </div>
    );
  }

  return (
    <img
      src={activeSrc}
      alt={alt}
      referrerPolicy="no-referrer"
      loading="lazy"
      onError={() => {
        if (hq && url && !triedFallback && primarySrc !== url) {
          setTriedFallback(true);
        } else {
          setFailed(true);
        }
      }}
      className={`object-cover bg-[var(--sr-surface-variant)] ${className}`}
    />
  );
}
