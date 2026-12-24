/**
 * Persistent 48-hour IndexedDB cache for narrated PCM audio in the web preview.
 */
const DB_NAME = 'starreader_tts_cache_v1';
const STORE = 'clips';
const TTL_MS = 48 * 60 * 60 * 1000;

export interface CachedTtsClip {
  key: string;
  pcm: ArrayBuffer;
  sampleRate: number;
  model: string;
  createdAt: number;
}

function openDb(): Promise<IDBDatabase | null> {
  if (typeof indexedDB === 'undefined') return Promise.resolve(null);
  return new Promise((resolve) => {
    try {
      const req = indexedDB.open(DB_NAME, 1);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains(STORE)) {
          db.createObjectStore(STORE, { keyPath: 'key' });
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

export async function getCachedTts(
  key: string,
): Promise<{ pcm: Uint8Array; sampleRate: number; model: string } | null> {
  const db = await openDb();
  if (!db) return null;
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(STORE, 'readwrite');
      const store = tx.objectStore(STORE);
      const req = store.get(key);
      req.onsuccess = () => {
        const row = req.result as CachedTtsClip | undefined;
        if (!row) {
          resolve(null);
          return;
        }
        if (Date.now() - row.createdAt > TTL_MS) {
          store.delete(key);
          resolve(null);
          return;
        }
        resolve({
          pcm: new Uint8Array(row.pcm),
          sampleRate: row.sampleRate || 24000,
          model: row.model || 'gemini-3.8-flash-tts',
        });
      };
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

export async function putCachedTts(
  key: string,
  pcm: Uint8Array,
  sampleRate: number,
  model: string,
): Promise<void> {
  const db = await openDb();
  if (!db || !pcm.byteLength) return;
  try {
    const copy = pcm.slice().buffer;
    const tx = db.transaction(STORE, 'readwrite');
    tx.objectStore(STORE).put({
      key,
      pcm: copy,
      sampleRate,
      model,
      createdAt: Date.now(),
    } satisfies CachedTtsClip);
  } catch {
    // Ignore storage quota errors
  }
}

export async function getTtsCacheBytes(): Promise<number> {
  const db = await openDb();
  if (!db) return 0;
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(STORE, 'readwrite');
      const store = tx.objectStore(STORE);
      const req = store.getAll();
      req.onsuccess = () => {
        const now = Date.now();
        let total = 0;
        for (const row of (req.result ?? []) as CachedTtsClip[]) {
          if (now - row.createdAt > TTL_MS) {
            store.delete(row.key);
          } else {
            total += row.pcm?.byteLength ?? 0;
          }
        }
        resolve(total);
      };
      req.onerror = () => resolve(0);
    } catch {
      resolve(0);
    }
  });
}

export async function clearTtsCache(): Promise<void> {
  const db = await openDb();
  if (!db) return;
  return new Promise((resolve) => {
    try {
      const tx = db.transaction(STORE, 'readwrite');
      tx.objectStore(STORE).clear();
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    } catch {
      resolve();
    }
  });
}
