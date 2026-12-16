# Web MVP slices 1–2: shell and encyclopedia — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Deploy the SvelteKit PWA shell to redjeplant.nl and make the plant encyclopedia searchable offline.

**Architecture:** SvelteKit static SPA in `apps/web`, built into the site archive's `public/`. The verified plant DB is copied in at deploy time and opened in the browser with SQLite WASM.

**Tech Stack:** Svelte 5.61, SvelteKit 3.5, adapter-static 4, Vite 8, Vitest 5, @sqlite.org/sqlite-wasm 3.55, @lucide/svelte, pnpm 12, Node 24.

**Spec:** [docs/superpowers/specs/2026-12-16-web-app-mvp-design.md](../specs/2026-12-16-web-app-mvp-design.md)

## Global Constraints
- English code; all user-facing text through i18n, Dutch first, with identical key sets for nl and en.
- No third-party requests at runtime; no company registration details anywhere in the repo or the bundle.
- The site archive holds only `REVISION`, `public/` and `src/`; at most 5000 entries and 100 MB; the build is reproducible.
- WCAG 2.2 AA; touch targets ≥ 44 px; tokens from `shared/design-tokens/dist/tokens.css`.
- Actions pinned by commit sha; the CI job is named `test`.

## Review Focus
1. A plant DB whose SHA-384 doesn't match the manifest must not be opened; the app shows an error and keeps the last good copy.
2. A search query with FTS5 syntax characters (`"`, `*`, `-`, `:`) or fewer than 3 characters must not throw.
3. Unknown routes and deep links (`/species/<id>` on reload) must load the app, not a 404, while `/healthz` still answers.
4. Dark mode and the Dutch/English switch must cover every screen.
5. The deploy job must fail closed when the plant-DB release does not verify.

---

### Task 1: SvelteKit shell
**Files:** `apps/web/**`, `pnpm-workspace.yaml` (already lists `apps/web`)
- [ ] Scaffold `@rjp/web`: SvelteKit 3 + adapter-static (`fallback: 'index.html'`), TypeScript, Vitest, `kit.csp` with `mode: 'hash'` and the directives from the spec.
- [ ] `src/lib/i18n/`: `nl.json`, `en.json`, plus the domain vocabulary from `shared/i18n`; `t(key, params?)`; a store for the current language.
  - Test `i18n.test.ts`: the key sets are equal (UI and domain); a missing key throws in dev; `{name}` placeholders are filled in.
- [ ] Layout: tokens.css; a bottom tab bar (My plants, Search, Settings) with lucide icons and aria labels; light and dark mode via `prefers-color-scheme`.
- [ ] Placeholder screens for the three tabs (empty states in Dutch).
- [ ] Verify: `pnpm --filter @rjp/web test`, `pnpm --filter @rjp/web check`, `pnpm --filter @rjp/web build` → `apps/web/build/index.html`.

### Task 2: CI and site integration
**Files:** `.github/workflows/ci-web.yml`, `scripts/build-site.sh`, `server/site/public/.htaccess`, `.github/workflows/deploy.yml`, `.github/workflows/ci-server.yml`
- [ ] `ci-web.yml`: job `test`, Node 24 + pnpm (pinned actions), `pnpm install --frozen-lockfile`, then check, test and build.
- [ ] `build-site.sh`: if `apps/web/build` exists, copy it into `public/` (removing the PHP placeholder `index.php` and `src/i18n*`). An optional third argument is a verified plant-DB directory, copied to `public/data/plant-db/`.
- [ ] `.htaccess`:
  - SPA fallback to `/index.html`, except existing files, `/healthz` and `/v1/*`;
  - `AddType application/wasm .wasm`;
  - long cache for `/_app/immutable/*` and `/data/plant-db/*.db`, no-cache for `index.html` and `manifest.json`;
  - security headers per the spec.
- [ ] The `deploy.yml` release job and `ci-server.yml` set up Node + pnpm and build the web app before `build-site.sh`. The reproducibility check still runs `cmp` on two archives.
- [ ] Verify: `bash scripts/build-site.sh <sha> out` twice → identical; tar listing passes `server/deploy` Archive rules (`php server/deploy/tests/run.php` stays green).

### Task 3: Plant DB into the site
**Files:** `scripts/fetch-plant-db.sh`, `deploy.yml`, `build-site.sh`
- [ ] `fetch-plant-db.sh <outdir>`:
  - downloads the newest `plant-db-*` release with `gh`;
  - runs `data/pipeline/verify.sh` (fails closed);
  - writes `<sha384>.db` and a `manifest.json` that adds `"url": "/data/plant-db/<sha384>.db"`.
- [ ] The deploy release job runs it (ubuntu-26.04 for OpenSSL 3.5) and passes the directory to `build-site.sh`.
- [ ] Verify locally with the published release: the directory contains the `.db` and `manifest.json`, and the hash matches.

### Task 4: Plant DB in the browser
**Files:** `apps/web/src/lib/plantdb/*.ts`, tests
- [ ] `loadPlantDb(fetch)`:
  - fetches the manifest and the database;
  - checks size and SHA-384 (SubtleCrypto);
  - opens it in memory with sqlite-wasm (`sqlite3_deserialize`, read-only);
  - keeps the last good bytes in Cache Storage.
- [ ] `searchSpecies(db, query, lang)`:
  - for ≥ 3 characters, a trigram FTS `MATCH` on the quoted, escaped query;
  - for shorter queries, a `LIKE` prefix match on names;
  - returns `{id, scientificName, primaryName, matchedName}`, deduplicated by species, primary-name matches first, max 50.
- [ ] `getSpecies(db, id, lang)`: species, all names by language, care profile, provenance.
- [ ] Tests on the real `plant.db` (built by the data pipeline in CI, or the release in `apps/web/test/fixtures` fetched by the test script):
  - "vrouwentong", "sansevieria trifasciata", "creme", `"` and `a*` all behave;
  - a hash mismatch is rejected.

### Task 5: Encyclopedia UI
**Files:** `apps/web/src/routes/search/+page.svelte`, `apps/web/src/routes/species/[id]/+page.svelte`, components
- [ ] Search: a debounced input; results show the primary name, the scientific name in italics, and the matched alias when different.
- [ ] The species page shows:
  - names;
  - care profile as plain-language cards (water, light, temperature, humidity, repotting, feeding) using i18n labels;
  - toxicity for pets and children, with a warning style for toxic and "unknown, be careful" for unknown;
  - category and hardiness;
  - a confidence badge;
  - a disclosure ("compiled from public sources") and a "report a mistake" link to the GitHub issue form, prefilled with the species id.
- [ ] Verify: build, a manual run via `pnpm --filter @rjp/web preview`, and a screenshot of search and a species page in both themes.

Slices 3–6 get their own plan once this one is live.
