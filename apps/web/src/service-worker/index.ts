// Offline app shell. One cache per build: the app's own files, precached on install.
// Navigations go to the network first, so a deploy is picked up at once; offline they get the cached
// index.html (the app is a single-page app). API, plant data and health checks are never touched:
// the plant DB has its own verified cache (src/lib/plantdb/load.ts). Photos of the plant guide are the exception: each one
// is kept once it has been shown (cache-first), so the plant pages keep their photos offline. Their names never
// change content, and the cache outlives app updates.
import { version } from '$app/env';
import { assets, immutable } from '$app/manifest';

const sw = self as unknown as ServiceWorkerGlobalScope;
const PREFIX = 'rjp-app-';
// The cache key of the single-page app shell (index.html).
const SHELL = '/';
const CACHE = `${PREFIX}${version}`;
const BYPASS = /^\/(v1|data)\/|^\/healthz$/;
const PHOTOS = 'rjp-plant-images';
const PHOTO = /^\/data\/(plant-images\/inat-\d+-[td]\.webp|gallery\/inat-\d+-[lm]\.jpe?g)$/;
const abs = (path: string) => `/${path.replace(/^\/+/, '')}`;
/** What cuts a plant out of its photo: 30 MB, only for who asks for it. The browser keeps it by itself. */
const CUTOUT = /\.onnx$|\/ort-wasm[^/]*\.wasm$/;
const ASSETS = [...immutable, ...assets].map((f) => abs(f.path)).filter((p) => !BYPASS.test(p) && !CUTOUT.test(p));
const PRECACHED = new Set([...ASSETS, SHELL]);

/** The built index.html; `/` where the server has no such file. Both use absolute asset paths (`paths.relative: false`), so the shell is valid at any depth. */
async function fetchShell(): Promise<Response> {
  const file = await fetch('/index.html', { cache: 'no-cache' });
  if (file.ok) return file;
  const root = await fetch(SHELL, { cache: 'no-cache' });
  if (!root.ok) throw new Error(`app shell: HTTP ${root.status}`);
  return root;
}

sw.addEventListener('install', (event) => {
  event.waitUntil(
    (async () => {
      const cache = await caches.open(CACHE);
      await cache.addAll(ASSETS);
      await cache.put(SHELL, await fetchShell());
      await sw.skipWaiting();
    })()
  );
});

sw.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) => Promise.all(keys.filter((k) => k.startsWith(PREFIX) && k !== CACHE).map((k) => caches.delete(k))))
      .then(() => sw.clients.claim())
  );
});

sw.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);
  if (url.origin !== sw.location.origin) return;
  if (PHOTO.test(url.pathname)) {
    event.respondWith(cachedPhoto(request));
    return;
  }
  if (BYPASS.test(url.pathname)) return;

  if (request.mode === 'navigate') {
    event.respondWith(
      fetch(request).catch(async () => (await caches.match(SHELL, { cacheName: CACHE })) ?? Response.error())
    );
    return;
  }
  if (PRECACHED.has(url.pathname)) {
    event.respondWith(caches.match(url.pathname, { cacheName: CACHE }).then((hit) => hit ?? fetch(request)));
  }
});

async function cachedPhoto(request: Request): Promise<Response> {
  const cache = await caches.open(PHOTOS);
  const hit = await cache.match(request, { ignoreSearch: true });
  if (hit) return hit;
  const response = await fetch(request);
  if (response.ok) await cache.put(request, response.clone());
  return response;
}

// A reminder notification opens (or focuses) the app on My plants.
sw.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil(
    sw.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((windows) => {
      const open = windows[0];
      return open ? open.focus() : sw.clients.openWindow('/');
    })
  );
});
