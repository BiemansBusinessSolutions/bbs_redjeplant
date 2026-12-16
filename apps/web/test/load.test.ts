import { describe, expect, it } from 'vitest';
import { fetchPlantDbBytes, type BytesCache } from '../src/lib/plantdb/load.ts';
import { builtPlantDb } from './helpers/plantdb.ts';

function memoryCache(): BytesCache & { store: Map<string, Uint8Array> } {
  const store = new Map<string, Uint8Array>();
  return {
    store,
    get: async (url) => store.get(url),
    put: async (url, bytes) => void store.set(url, bytes),
    latest: async () => [...store.entries()].at(-1)
  };
}

function server(files: Record<string, Uint8Array | object | number>) {
  const calls: string[] = [];
  const fetch = async (url: string) => {
    calls.push(url);
    const body = files[url];
    if (typeof body === 'number') return new Response(null, { status: body });
    if (body === undefined) return new Response(null, { status: 404 });
    return body instanceof Uint8Array ? new Response(body as Uint8Array<ArrayBuffer>) : Response.json(body);
  };
  return { fetch, calls };
}

describe('fetchPlantDbBytes', () => {
  const { bytes, manifest } = builtPlantDb();
  const m = { ...manifest, url: `/data/plant-db/${manifest.sha384}.db` };

  it('downloads, verifies and caches a new database', async () => {
    const cache = memoryCache();
    const { fetch } = server({ '/data/plant-db/manifest.json': m, [m.url]: bytes });
    const got = await fetchPlantDbBytes(fetch, cache);
    expect(got.bytes.byteLength).toBe(manifest.size);
    expect(cache.store.has(m.url)).toBe(true);
  });

  it('uses the cached copy without downloading it again', async () => {
    const cache = memoryCache();
    await cache.put(m.url, bytes);
    const { fetch, calls } = server({ '/data/plant-db/manifest.json': m });
    await fetchPlantDbBytes(fetch, cache);
    expect(calls).toEqual(['/data/plant-db/manifest.json']);
  });

  it('keeps the last good copy when a new download does not verify', async () => {
    const cache = memoryCache();
    await cache.put('/data/plant-db/old.db', bytes);
    const bad = bytes.slice();
    bad[0] = (bad[0] ?? 0) ^ 1;
    const { fetch } = server({ '/data/plant-db/manifest.json': m, [m.url]: bad });
    const got = await fetchPlantDbBytes(fetch, cache);
    expect(got.stale).toBe(true);
    expect(got.bytes).toBe(bytes);
    expect(cache.store.has(m.url)).toBe(false);
  });

  it('works offline from the cache', async () => {
    const cache = memoryCache();
    await cache.put(m.url, bytes);
    const fetch = async (): Promise<Response> => { throw new TypeError('offline'); };
    const got = await fetchPlantDbBytes(fetch, cache);
    expect(got.stale).toBe(true);
  });

  it('fails when there is no good copy at all', async () => {
    const { fetch } = server({ '/data/plant-db/manifest.json': 500 });
    await expect(fetchPlantDbBytes(fetch, memoryCache())).rejects.toThrow();
  });
});
