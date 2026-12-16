// Gets verified plant DB bytes: newest when online, otherwise (or when an update fails to verify)
// the last good copy from the cache. A copy is only cached after it verified.
import { verifyPlantDb, type PlantDbManifest } from './verify.ts';

export const MANIFEST_URL = '/data/plant-db/manifest.json';
const CACHE_NAME = 'rjp-plant-db';

export interface BytesCache {
  get(url: string): Promise<Uint8Array | undefined>;
  put(url: string, bytes: Uint8Array): Promise<void>;
  /** The most recently stored copy, if any. */
  latest(): Promise<[string, Uint8Array] | undefined>;
}

export interface LoadedPlantDb {
  bytes: Uint8Array;
  manifest?: PlantDbManifest;
  /** True when this is an older cached copy (offline, or the update did not verify). */
  stale: boolean;
}

type Fetch = (url: string, init?: RequestInit) => Promise<Response>;

export async function fetchPlantDbBytes(fetch: Fetch, cache: BytesCache): Promise<LoadedPlantDb> {
  try {
    const res = await fetch(MANIFEST_URL, { cache: 'no-cache' });
    if (!res.ok) throw new Error(`manifest: HTTP ${res.status}`);
    const manifest = (await res.json()) as PlantDbManifest;
    if (typeof manifest.url !== 'string' || !manifest.url.startsWith('/data/plant-db/')) {
      throw new Error('manifest: bad url');
    }
    const cached = await cache.get(manifest.url);
    if (cached) return { bytes: cached, manifest, stale: false };
    const db = await fetch(manifest.url);
    if (!db.ok) throw new Error(`plant DB: HTTP ${db.status}`);
    const bytes = new Uint8Array(await db.arrayBuffer());
    await verifyPlantDb(bytes, manifest);
    await cache.put(manifest.url, bytes);
    return { bytes, manifest, stale: false };
  } catch (error) {
    const last = await cache.latest();
    if (last) return { bytes: last[1], stale: true };
    throw error;
  }
}

/** Cache Storage implementation (browser). Keeps only the newest good copy. */
export function cacheStorageBytes(): BytesCache {
  const open = () => caches.open(CACHE_NAME);
  return {
    async get(url) {
      const res = await (await open()).match(url);
      return res ? new Uint8Array(await res.arrayBuffer()) : undefined;
    },
    async put(url, bytes) {
      const cache = await open();
      for (const old of await cache.keys()) await cache.delete(old);
      await cache.put(url, new Response(bytes as Uint8Array<ArrayBuffer>, { headers: { 'Content-Type': 'application/vnd.sqlite3' } }));
    },
    async latest() {
      const cache = await open();
      const [key] = await cache.keys();
      if (!key) return undefined;
      const res = await cache.match(key);
      return res ? [new URL(key.url).pathname, new Uint8Array(await res.arrayBuffer())] : undefined;
    }
  };
}
