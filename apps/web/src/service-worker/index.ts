// Offline app shell. One cache per build: the app's own files, precached on install.
// Navigations go to the network first, so a deploy is picked up at once; offline they get the cached
// index.html (the app is a single-page app). API, plant data and health checks are never touched:
// the plant DB has its own verified cache (src/lib/plantdb/load.ts).
import { version } from '$app/env';
import { assets, immutable } from '$app/manifest';

const sw = self as unknown as ServiceWorkerGlobalScope;
const PREFIX = 'rjp-app-';
// The single-page app shell (index.html), as Apache and vite preview both serve it.
const SHELL = '/';
const CACHE = `${PREFIX}${version}`;
const BYPASS = /^\/(v1|data)\/|^\/healthz$/;
const abs = (path: string) => `/${path.replace(/^\/+/, '')}`;
const ASSETS = [...immutable, ...assets].map((f) => abs(f.path)).filter((p) => !BYPASS.test(p)).concat(SHELL);
const PRECACHED = new Set(ASSETS);

sw.addEventListener('install', (event) => {
  event.waitUntil(
    caches
      .open(CACHE)
      .then((cache) => cache.addAll(ASSETS))
      .then(() => sw.skipWaiting())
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
  if (url.origin !== sw.location.origin || BYPASS.test(url.pathname)) return;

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
