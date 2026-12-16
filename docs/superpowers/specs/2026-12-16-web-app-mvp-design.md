# Web app MVP (Phase 3) — design

Status: approach chosen by the agent. The owner handed over the "how" ("just start and fly"), so every call below is the agent's and can be corrected.

## Intent
A Dutch-first, local-only PWA on redjeplant.nl that lets someone without plant knowledge:
- find a plant by any name they know;
- add it to *My plants*;
- log care in at most two taps;
- get clear advice on what to do next.

Nothing personal leaves the device (charter P2/P3).

## Goals and non-goals
- **Goals:**
  - works offline after the first visit;
  - encyclopedia search over the plant DB;
  - *My plants* with a care log;
  - care advice from the shared engine;
  - reminders where the browser supports them;
  - JSON export and import;
  - legal details in the footer, fetched at runtime.
- **Non-goals (later phases):**
  - photo identification and the camera flow (Phase 5);
  - sync and accounts (Release 1.1);
  - the on-device language model;
  - ML-DSA signature checks in the browser.
- **Anti-goals:**
  - trackers or third-party requests;
  - the company registration details in the repo, the bundle or a GitHub release;
  - a free feature behind a paywall.

## Approaches considered
1. **SvelteKit static SPA, plant DB in SQLite WASM, same origin (chosen).** This is what ARCHITECTURE §10 already prescribes. It is a small bundle, uses the same SQL schema as iOS, and Apache serves it as static files.
2. **Server-rendered PHP pages with a JSON plant API.** Rejected: it needs the network for search, breaks offline use, and gives up the shared SQL.
3. **The plant DB as a JSON index without SQLite.** Rejected: search would differ from iOS (FTS5 trigram), and there would be two data formats to keep in step.

## Decisions
- **Stack:**
  - Svelte 5 + SvelteKit 3 with `adapter-static` in SPA mode (fallback `index.html`), TypeScript, Vite;
  - Vitest for tests, `svelte-check` for types;
  - icons from `@lucide/svelte` (ISC licence).
- **Location:** `apps/web/`, a pnpm workspace package `@rjp/web` that imports `@rjp/care-engine`.
- **Routes** (paths are not user-facing text, so they are English):
  - `/`: My plants;
  - `/search`: the encyclopedia;
  - `/species/[id]`: a species page;
  - `/plants/[id]`: one of my plants;
  - `/settings`: export/import, language, about and legal.
  - In SPA mode every route is client-side.
- **i18n:**
  - `apps/web/src/lib/i18n/{nl,en}.json` for UI text, merged with `shared/i18n/domain.*.json` for the domain vocabulary;
  - a test enforces identical key sets;
  - Dutch is the default; the language is chosen from `navigator.language` and can be changed in settings.
- **Design:**
  - `shared/design-tokens/dist/tokens.css` (light and dark), WCAG 2.2 AA, touch targets of at least 44 px;
  - a bottom tab bar on mobile (My plants, Search, Settings) and a top bar on wide screens.
- **Plant DB delivery:**
  - The `deploy` workflow downloads the newest `plant-db-*` release, runs `verify.sh` on it (ML-DSA-65 + SHA-384), and places it in the site.
  - The database goes at `public/data/plant-db/<sha384>.db`, together with `public/data/plant-db/manifest.json` (served no-cache).
  - The browser fetches the manifest, then the database, and checks the SHA-384 with SubtleCrypto before using it.
  - The database is opened read-only in memory with `@sqlite.org/sqlite-wasm`.
  - The bytes are cached by the service worker. A newer manifest replaces them.
  - Known gap: there is no ML-DSA check in the browser. Same-origin delivery plus the attested site release cover this for the web. The iOS app verifies signatures.
- **User DB:**
  - SQLite WASM on the `opfs-sahpool` VFS (no COOP/COEP needed), in a dedicated worker;
  - runs `shared/user-db/migrations/*.sql` in order, checked against `migrations.lock.json`;
  - one tab owns the database (Web Locks); another tab shows a "the app is open in another tab" notice;
  - asks for `navigator.storage.persist()` after the first plant is added; prompts the user to install the app on iOS Safari.
- **Care advice:** facts are computed with `@rjp/care-engine` (`computeFacts`, `evaluateRules`) from the care profile, the care log and the season; the output is i18n keys rendered as template text.
- **Hosting (site archive):**
  - The SvelteKit build output goes under `public/`.
  - `public/.htaccess` handles the SPA fallback. It keeps `/healthz`, `/v1/*` and `/data/*`, serves `.wasm` as `application/wasm`, and adds security headers.
  - The archive is still `REVISION`, `public/` and `src/` only (the deploy hook's limits are 5000 entries and 100 MB).
- **CSP:**
  - SvelteKit generates a `<meta>` CSP with script hashes (`kit.csp.mode = 'hash'`), including `'wasm-unsafe-eval'` and `worker-src 'self'`.
  - The Apache header CSP sets only what a meta CSP cannot or need not: `frame-ancestors 'none'; base-uri 'self'; form-action 'self'; object-src 'none'`. It sets no `default-src` that would block the hashed inline bootstrap.
  - Also set: HSTS (as now), nosniff, Referrer-Policy and Permissions-Policy.
- **Legal details:**
  - `GET /v1/legal` is a plain PHP endpoint (`public/v1/legal.php`). It reads an untracked config file outside every release directory, `<site root>/.deploy/legal.php`, next to the deploy config. The root `.htaccess` already hides that folder. The endpoint returns JSON. The template is `server/site/legal.example.php`.
  - The footer and the About section fetch it at runtime. Nothing about them is in the repo or the bundle.
  - Slim 4 (ARCHITECTURE §10) arrives with the sync API. One endpoint does not justify it now (ARCHITECTURE decision log entry).
- **CI:**
  - The `ci-web` job is named `test`, so the ruleset's required check covers it. It runs svelte-check, Vitest and a build.
  - `ci-server`'s reproducibility check covers the site archive including the web build, so the Vite output must be deterministic.

## Slices (each one deployable)
1. The app shell, i18n, tokens and headers, deployed in place of the placeholder page.
2. Plant DB delivery and the encyclopedia (search + species page with care profile, toxicity, confidence, a disclosure and "report a mistake").
3. User DB, My plants and the care log.
4. Care advice.
5. Reminders, export/import, persistent storage and the install prompt.
6. The `/v1/legal` endpoint, the footer and About.

## Left to the builder
Component structure, styling details within the tokens, test layout, and the exact copy (Dutch first, through i18n).
