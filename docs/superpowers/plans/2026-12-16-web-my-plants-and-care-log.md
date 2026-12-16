# Web app slice 3: My plants and the care log — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** People can add plants from the encyclopedia to *My plants*, log care in at most two taps, and see each plant's history, all stored only on their device.

**Architecture:** A user DB in SQLite WASM on the `opfs-sahpool` VFS, inside a dedicated worker. The worker runs the shared migrations (checked against `migrations.lock.json`) and answers typed requests from the page. The SQL logic (migrations, repository, ids, HLC, time) is plain TypeScript over an `oo1` database, tested in Node with an in-memory database. The worker is a thin dispatcher around it. One tab owns the database through a Web Lock.

**Tech Stack:** Svelte 5 / SvelteKit 3 (SPA), TypeScript 6, `@sqlite.org/sqlite-wasm` 3.55, Vitest 5, `@lucide/svelte`.

**Spec:** [docs/superpowers/specs/2026-12-16-web-app-mvp-design.md](../specs/2026-12-16-web-app-mvp-design.md) (section "User DB", slice 3).

## Global Constraints
- All code, identifiers and comments in English; every user-facing string goes through `apps/web/src/lib/i18n/{nl,en}.json` (Dutch first, identical key sets — `test/i18n.test.ts` enforces it). Care-event labels come from the shared `care_event.*` keys.
- Nothing personal leaves the device: no network request carries user-DB data.
- Never edit `shared/user-db/migrations/*.sql` or `migrations.lock.json`; this slice adds no migration.
- Imports inside `apps/web` use `#lib/...` with explicit `.ts`/`.svelte` extensions (SvelteKit 3). Tests live in `apps/web/test/**/*.test.ts`.
- IDs: UUIDv7, lowercase, matching `^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$` (`shared/ids/SPEC.md`).
- HLC string: `<unix_ms 13 digits>-<counter 4 lowercase hex>-<device uuidv7>`; strictly increasing per device, also across reloads.
- Record timestamps (`created_at`, `updated_at`, `deleted_at`): UTC with milliseconds, `2026-12-15T10:33:00.000Z`. `care_event.occurred_at`: local time with the local offset, `2026-01-30T00:30:00+01:00`, **never converted to UTC**.
- Deletes are tombstones (`deleted_at`, new `updated_at` + `hlc`); every list query excludes tombstoned rows. Deleting a plant also tombstones its care events.
- `PRAGMA foreign_keys = ON` on the user DB connection.
- CSP stays as it is (`worker-src 'self'`, `'wasm-unsafe-eval'` already allowed); no new third-party origin.
- Commands: `export PATH="$LOCALAPPDATA/node/corepack/v1/pnpm/12.29.0:$PATH"`; from `apps/web`: `pnpm test`, `pnpm run check`, `pnpm run build`.

## Review Focus
1. A migration file whose bytes do not match the lock (or a lock entry with no file) must stop the DB from opening, with a clear error — never apply a changed migration.
2. Logging care right after midnight in winter (`+01:00`) and summer (`+02:00`) must store the local date as written; the stored string must keep the offset.
3. Two tabs: the second tab must show the "open in another tab" notice and must not open the database (OPFS access handles are exclusive and would throw).
4. A plant whose species is missing from a newer plant DB must still list and open (show the nickname, or a neutral fallback), not crash.
5. HLC after a reload in the same millisecond, or with the clock set back, must still be larger than every stored `hlc`.

---

### Task 1: User DB core — migrations, ids, HLC, time

**Files:**
- Create: `apps/web/src/lib/userdb/migrate.ts`, `apps/web/src/lib/userdb/ids.ts`, `apps/web/src/lib/userdb/time.ts`, `apps/web/src/lib/userdb/migrations.ts`
- Test: `apps/web/test/userdb-core.test.ts`, `apps/web/test/helpers/userdb.ts`

**Interfaces:**
- Produces:
  - `type Migration = { name: string; sql: string }`
  - `runMigrations(db: Database, migrations: Migration[], lock: Record<string, string>): Promise<string[]>` — returns the names it applied. Before applying anything: the set of names must equal the lock's keys, and the SHA-256 (hex, via `crypto.subtle`, over the UTF-8 bytes) of each `sql` must equal its lock entry; otherwise throws `MigrationIntegrityError` naming the file. Applies the not-yet-applied ones in name order, each in its own transaction, recording `(name, applied_at)` in table `rjp_migration` (created if missing; platform bookkeeping, not a shared migration). Sets `PRAGMA foreign_keys = ON`.
  - `migrations.ts`: `export const MIGRATIONS: Migration[]` and `export const LOCK: Record<string,string>` built with `import.meta.glob('../../../../../shared/user-db/migrations/*.sql', { query: '?raw', import: 'default', eager: true })` and a JSON import of the lock (add `server.fs.allow` only if needed; `../../shared` is already allowed).
  - `uuidv7(now?: number, random?: (n: number) => Uint8Array): string`
  - `class HlcClock { constructor(deviceId: string, last?: string, now?: () => number); tick(): string }` — `ms = max(now(), lastMs)`; counter resets to 0 when ms advances, else increments.
  - `nowUtc(date?: Date): string` → `YYYY-MM-DDTHH:MM:SS.mmmZ`
  - `localTimestamp(date?: Date): string` → local time with the offset of that moment, seconds precision, e.g. `2026-01-30T00:30:00+01:00`.
- Test helper: `openMemoryUserDb(): Promise<Database>` — a fresh in-memory `oo1.DB` with the real migrations applied (read from disk with `node:fs`, lock from disk).

- [ ] **Step 1: Write the failing tests** in `test/userdb-core.test.ts`:
  - `runMigrations` on a fresh DB applies `['0001_init.sql']`; a second run applies `[]`; `SELECT count(*) FROM rjp_migration` is 1.
  - A migration whose `sql` has one extra space throws `MigrationIntegrityError` mentioning `0001_init.sql`, and no `plant` table exists afterwards.
  - A lock with an extra entry `0002_x.sql` and no file throws `MigrationIntegrityError`.
  - `PRAGMA foreign_keys` returns 1 after `runMigrations`.
  - `uuidv7()` matches the v7 pattern from `shared/conformance/ids/uuidv7-format.json`; two calls in the same ms differ; ids from increasing `now` sort increasing.
  - `HlcClock`: same `now` twice → counters `0000` then `0001`; `now` going back 5 s → ms stays at the last ms and the counter increments; constructed with `last = '1797328380000-00ff-<dev>'` and `now = 1797328380000` → next is `...-0100-<dev>`; every string sorts above the previous one.
  - `localTimestamp` with `TZ` fixed: run the assertions through `vi.stubEnv` is not possible for TZ, so test the pure formatter `formatLocal(date: Date, offsetMinutes: number)` (export it from `time.ts`; `localTimestamp` calls it with `-date.getTimezoneOffset()`): `formatLocal(new Date('2026-01-29T23:30:00Z'), 60)` = `2026-01-30T00:30:00+01:00`; `formatLocal(new Date('2026-07-01T22:15:00Z'), 120)` = `2026-07-02T00:15:00+02:00`; `formatLocal(new Date('2026-07-01T12:00:00Z'), -150)` = `2026-07-01T09:30:00-02:30`.
  - `nowUtc(new Date('2026-12-15T10:33:00Z'))` = `2026-12-15T10:33:00.000Z`.
- [ ] **Step 2: Run** `pnpm test -- userdb-core` — Expected: FAIL (modules not found).
- [ ] **Step 3: Implement** the four modules above.
- [ ] **Step 4: Run** `pnpm test` — Expected: all tests pass (the 23 existing + the new ones).
- [ ] **Step 5: Commit** `feat(web): user DB migrations runner, UUIDv7, HLC and local timestamps`.

### Task 2: User DB repository

**Files:**
- Create: `apps/web/src/lib/userdb/repo.ts`
- Test: `apps/web/test/userdb-repo.test.ts`

**Interfaces:**
- Consumes: Task 1 (`uuidv7`, `HlcClock`, `nowUtc`, `openMemoryUserDb`).
- Produces (all synchronous, over an open, migrated `Database`):
  - `type CareEventType` (re-export from `@rjp/care-engine`)
  - `interface PlantRow { id: string; speciesId: string | null; nickname: string | null; location: string | null; createdAt: string; lastWateredAt: string | null }`
  - `interface CareEventRow { id: string; plantId: string; type: CareEventType; occurredAt: string; note: string | null }`
  - `class UserRepo { constructor(db: Database, clock: HlcClock, now?: () => Date) }` with:
    - `static open(db: Database, now?: () => Date): UserRepo` — reads or creates `setting` key `device_id` (a UUIDv7), builds the clock from the largest `hlc` in `plant` and `care_event`.
    - `addPlant(input: { speciesId: string | null; nickname?: string | null; location?: string | null }): string`
    - `updatePlant(id: string, patch: { nickname?: string | null; location?: string | null }): void` — empty strings are stored as `null`; trims.
    - `deletePlant(id: string): void` — tombstones the plant and its care events.
    - `listPlants(): PlantRow[]` — newest first; `lastWateredAt` = latest non-deleted `watered` `occurred_at`.
    - `getPlant(id: string): PlantRow | undefined` (tombstoned → `undefined`)
    - `logCare(plantId: string, type: CareEventType, occurredAt: string, note?: string | null): string` — rejects an unknown or tombstoned plant with an `Error`.
    - `listCareEvents(plantId: string): CareEventRow[]` — newest `occurred_at` first.
    - `deleteCareEvent(id: string): void` (tombstone)
  - Every write sets `created_at`/`updated_at` with `nowUtc`, a fresh `clock.tick()` as `hlc`, and runs in a transaction.

- [ ] **Step 1: Write the failing tests**:
  - `addPlant` → `listPlants()` has one row with that species id, `lastWateredAt` null, id v7.
  - `logCare(id, 'watered', '2026-01-30T00:30:00+01:00')` → `listCareEvents` returns that exact string (offset kept); `listPlants()[0].lastWateredAt` equals it; a later `fertilised` does not change `lastWateredAt`.
  - `deleteCareEvent` hides the event and restores the previous `lastWateredAt`.
  - `deletePlant` → `listPlants()` empty, `getPlant` undefined, and the raw `care_event` rows have `deleted_at` set.
  - `logCare` on a deleted plant throws.
  - `updatePlant(id, { nickname: '  Fikkie  ', location: '' })` → nickname `Fikkie`, location `null`.
  - Every write's `hlc` is larger than the one before it; `UserRepo.open` twice on the same DB keeps the same `device_id`, and the second repo's first `hlc` is larger than every stored `hlc`.
- [ ] **Step 2: Run** `pnpm test -- userdb-repo` — Expected: FAIL.
- [ ] **Step 3: Implement** `repo.ts`.
- [ ] **Step 4: Run** `pnpm test` — Expected: all pass.
- [ ] **Step 5: Commit** `feat(web): user DB repository for plants and care events`.

### Task 3: Worker, client and single-tab lock

**Files:**
- Create: `apps/web/src/lib/userdb/protocol.ts`, `apps/web/src/lib/userdb/worker.ts`, `apps/web/src/lib/userdb/client.ts`, `apps/web/src/lib/userdb/index.svelte.ts`
- Test: `apps/web/test/userdb-protocol.test.ts`

**Interfaces:**
- Consumes: Task 1 (`runMigrations`, `MIGRATIONS`, `LOCK`), Task 2 (`UserRepo`).
- Produces:
  - `protocol.ts`: `type RepoMethod = 'addPlant' | 'updatePlant' | 'deletePlant' | 'listPlants' | 'getPlant' | 'logCare' | 'listCareEvents' | 'deleteCareEvent'`; `type Request = { id: number; method: RepoMethod; args: unknown[] }`; `type Response = { id: number; ok: true; value: unknown } | { id: number; ok: false; error: string }`; `handleRequest(repo: UserRepo, req: Request): Response` (unknown method → `ok: false`).
  - `worker.ts`: on start, `sqlite3InitModule()`, `installOpfsSAHPoolVfs({ name: 'rjp-user' })`, opens `/user.db` with the pool's `OpfsSAHPoolDb`, `runMigrations`, `UserRepo.open`; posts `{ ready: true }` or `{ ready: false, error }`; then answers `Request`s with `handleRequest`.
  - `client.ts`: `class UserDbClient { static start(): Promise<UserDbClient>; call<M extends RepoMethod>(method: M, ...args: Parameters<UserRepo[M]>): Promise<ReturnType<UserRepo[M]>> }` — `new Worker(new URL('./worker.ts', import.meta.url), { type: 'module' })`.
  - `index.svelte.ts`: `userDb` state with `status: 'idle' | 'loading' | 'ready' | 'other-tab' | 'unsupported' | 'error'`, `start(): Promise<void>`, `call(...)` (same signature as the client), and a `revision` `$state` counter bumped after every write so screens re-query. `start()` first takes `navigator.locks.request('rjp-user-db', { ifAvailable: true }, ...)` and holds it for the page's life; no lock → `other-tab`; no `navigator.storage.getDirectory` or no `navigator.locks` → `unsupported`.
- [ ] **Step 1: Write the failing test** `userdb-protocol.test.ts`: with an in-memory repo, `handleRequest(repo, {id: 1, method: 'addPlant', args: [{speciesId: null}]})` returns `ok: true` with a v7 id; `listPlants` then returns one row; `{method: 'dropTables'}` returns `ok: false`; a repo error (`logCare` on an unknown plant) returns `ok: false` with the message.
- [ ] **Step 2: Run** — Expected: FAIL.
- [ ] **Step 3: Implement** the four modules.
- [ ] **Step 4: Run** `pnpm test` and `pnpm run check` — Expected: all tests pass; svelte-check 0 errors, 0 warnings.
- [ ] **Step 5: Verify in a browser** (`pnpm run build && pnpm exec vite preview`, plant DB copied into `static/data/` as in slice 2 and removed before committing): a call from the console through the app adds a row that survives a reload; a second tab shows status `other-tab`; the console shows no CSP violation.
- [ ] **Step 6: Commit** `feat(web): user DB worker on OPFS with a single-tab lock`.

### Task 4: My plants, plant page and quick care log

**Files:**
- Modify: `apps/web/src/routes/+page.svelte`, `apps/web/src/routes/species/[id]/+page.svelte`, `apps/web/src/lib/i18n/nl.json`, `apps/web/src/lib/i18n/en.json`
- Create: `apps/web/src/routes/plants/[id]/+page.svelte`, `apps/web/src/lib/plants/format.ts`
- Test: `apps/web/test/plants-format.test.ts`

**Interfaces:**
- Consumes: Task 3 (`userDb`), slice 2 (`plantDb`, `getSpecies`), Task 1 (`localTimestamp`).
- Produces: `format.ts`: `daysAgo(occurredAt: string, today: string): number` (counts local calendar dates as written, like the care engine) and `localToday(date?: Date): string` (`YYYY-MM-DD`, local).

- [ ] **Step 1: Write the failing test** `plants-format.test.ts`: `daysAgo('2026-01-30T00:30:00+01:00', '2026-01-30')` = 0; `daysAgo('2026-01-29T23:59:00+01:00', '2026-01-30')` = 1; `daysAgo('2025-12-31T12:00:00+01:00', '2026-01-02')` = 2.
- [ ] **Step 2: Run** — Expected: FAIL.
- [ ] **Step 3: Implement** `format.ts`, then the screens:
  - Species page: an "Add to My plants" button → `addPlant({ speciesId })` → navigate to `/plants/<id>`.
  - `/`: when `userDb` is ready and has plants, a list of cards (name = nickname, else the species' primary name in the current language, else `plants.unknown_species`; Latin name below; "watered N days ago" / "not watered yet"); otherwise the existing empty state. `other-tab`, `unsupported` and `error` each show their own message.
  - `/plants/[id]`: header with the name and a link to the species page; a row of quick-log buttons (watered, fertilised, repotted, pruned, pest_treated, moved) — one tap logs it now (`localTimestamp()`) and shows a short confirmation with "Undo" (deletes that event); the history list (type label, local date/time, delete); an edit form for nickname and location; "Remove plant" with a confirmation step. Unknown or deleted id → a not-found message with a link back.
  - New i18n keys (nl and en): `plants.add`, `plants.added`, `plants.unknown_species`, `plants.watered_days_ago` (`{days}`), `plants.watered_today`, `plants.never_watered`, `plants.log_title`, `plants.logged` (`{event}`), `plants.undo`, `plants.history`, `plants.history_empty`, `plants.edit`, `plants.nickname`, `plants.location`, `plants.save`, `plants.remove`, `plants.remove_confirm`, `plants.not_found`, `plants.back`, `userdb.other_tab`, `userdb.unsupported`, `userdb.error`, `userdb.loading`.
- [ ] **Step 4: Run** `pnpm test` and `pnpm run check` — Expected: all pass, 0 errors, 0 warnings.
- [ ] **Step 5: Verify in a browser at 390 px, light and dark**: search "vrouwentong" → species → add → plant page; tap "Water gegeven" → confirmation, history row, home shows "vandaag water gegeven"; undo removes it; edit nickname; remove plant → home empty; reload keeps data; no console errors.
- [ ] **Step 6: Commit** `feat(web): My plants, plant page and two-tap care log`.

### Task 5: Ship

- [ ] **Step 1:** `pnpm test`, `pnpm run check`, `pnpm run build` twice + `diff -r` of the build output — Expected: green, identical.
- [ ] **Step 2:** Push the branch, `gh pr create --base main --head feat/web-my-plants --title "feat(web): My plants and the care log" --body …`, wait for checks, `gh pr merge <n> --merge`.
- [ ] **Step 3:** After the deploy run succeeds, check https://redjeplant.nl in a browser: add a plant, log watering, reload — data kept; no console errors.
