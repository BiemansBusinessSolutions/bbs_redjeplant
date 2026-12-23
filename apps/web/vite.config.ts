import adapter from '@sveltejs/adapter-static';
import { sveltekit } from '@sveltejs/kit/vite';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [
    sveltekit({
      // Single-page app: Apache serves index.html for every app route (server/site/public/.htaccess).
      adapter: adapter({ fallback: 'index.html', strict: true }),
      // Absolute asset URLs in every page SvelteKit renders. The service worker serves one cached shell for
      // every route offline; relative ./_app/ paths in it would resolve to /species/_app/... on deep links.
      paths: { relative: false },
      // A fixed version keeps the build reproducible (the default is a timestamp). The deploy passes the commit.
      version: { name: process.env.RJP_REVISION ?? 'dev', pollInterval: 0 },
      csp: {
        mode: 'hash',
        directives: {
          'default-src': ['self'],
          'script-src': ['self', 'wasm-unsafe-eval'],
          'worker-src': ['self'],
          'connect-src': ['self'],
          // blob: is a photo of the user's own plant, read from the user DB on the device.
          'img-src': ['self', 'data:', 'blob:'],
          'style-src': ['self', 'unsafe-inline'],
          'font-src': ['self'],
          'manifest-src': ['self'],
          'object-src': ['none'],
          'base-uri': ['self'],
          'form-action': ['self']
        }
      }
    })
  ],
  server: { fs: { allow: ['../../shared'] } },
  // sqlite-wasm and onnxruntime-web load their .wasm and worker files themselves; pre-bundling breaks those URLs.
  optimizeDeps: { exclude: ['@sqlite.org/sqlite-wasm', 'onnxruntime-web'] },
  build: { target: 'es2023' },
  test: { include: ['test/**/*.test.ts'], environment: 'node' }
});
