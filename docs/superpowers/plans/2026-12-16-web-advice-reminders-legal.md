# Web app slices 4–6: care advice, reminders + backup, legal details — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Finish the Phase 3 web MVP. The plant page gives clear care advice. People can set reminders, back up and restore their data as a JSON file, and install the app. The app works offline. The company details appear in the footer and the About section, loaded at runtime from untracked server config.

**Architecture:** Advice is computed in the page from the care profile (plant DB) and the care log (user DB) with `@rjp/care-engine`, and rendered as i18n template text. Reminders use the existing `reminder` table; their due dates are recomputed in the same transaction as every care-log write. Export and import go through the user-DB worker as one versioned JSON document. A SvelteKit service worker precaches the app shell, which gives offline use, and shows notifications. `GET /v1/legal` is a plain PHP endpoint that reads `.deploy/legal.php` beside the releases.

**Tech Stack:** Svelte 5 / SvelteKit 3 (SPA), TypeScript 6, `@sqlite.org/sqlite-wasm`, Vitest 5, PHP 8.4.

**Spec:** [docs/superpowers/specs/2026-12-16-web-app-mvp-design.md](../specs/2026-12-16-web-app-mvp-design.md), slices 4–6.

## Global Constraints
- All the global constraints of [slice 3](2026-12-16-web-my-plants-and-care-log.md) still apply: English code, Dutch-first i18n with identical key sets, `#lib/...` imports, UUIDv7 ids, the HLC, tombstones, local `occurred_at`, and no new migration.
- **No new contract without its vectors.** This plan adds no care rule and no facts field. Two conventions that iOS must follow are written down in `shared/`:
  - the `reminder.next_due_at` format and its recompute rule (`shared/user-db/README.md`);
  - the export file format (`shared/user-db/EXPORT.md`).
- **Nothing personal leaves the device.** Export is a local file download, and import reads a local file. Notifications are shown locally, with no push service.
- **Charter §3.5 / hard rule 8:** no company details anywhere in the repo, including tests and fixtures. The example config and the tests use obvious placeholders (`Voorbeeld B.V.`, `00000000`).
- Commands: `export PATH="$LOCALAPPDATA/node/corepack/v1/pnpm/12.29.0:$PATH"`. From `apps/web`: `pnpm test`, `pnpm run check`, `pnpm run build`. PHP: `php server/deploy/tests/run.php`.
- One branch and one PR per slice: `feat/web-care-advice`, `feat/web-reminders-backup`, `feat/web-legal`.

## Review Focus
1. Undoing a logged watering must also move the reminder's due date back.
2. An import must never bring back a row that is tombstoned locally with a larger `hlc`. After an import, the next local write must get an `hlc` above every imported one.
3. Neither the export nor the import may touch `setting.device_id` or `sync_meta`.
4. A plant without a species, or a species without a care profile, shows no advice and does not crash.
5. `/v1/legal` never reveals a file path or a PHP error. With the config missing it returns `503 {"available": false}`.
6. The service worker must never serve a stale `index.html` after a deploy. It works network-first for navigations and keeps one cache per build version.

---

## Slice 4 — Care advice (`feat/web-care-advice`)

### Task 4.1: Advice model
**Files:** create `apps/web/src/lib/advice/advice.ts` and `apps/web/src/lib/advice/rules.ts`; test in `apps/web/test/advice.test.ts`.

**Interfaces:**
- `rules.ts`: `export const RULES: Rule[]`, built from `import.meta.glob('../../../../../shared/care-rules/rules/*.json', { eager: true, import: 'default' })` and sorted by file name.
- `advice.ts`:
  - `interface CareAdvice { urgent: Advice[]; tips: Tip[]; last: { watered: number | null; fertilised: number | null; repotted: number | null }; season: Season }`
  - `type Tip = { key: string; params?: Record<string, string | number> }`
  - `buildAdvice(profile: CareProfile, events: CareEventRow[], today: string, rules?: Rule[]): CareAdvice` → maps the events to `{type, occurred_at}`, calls `computeFacts` (with `symptoms: []`) and `evaluateRules`, then builds the tips:
    - watering, from `soil_moisture` (`advice.water.dry_between | slightly_moist | moist`), plus `advice.water.winter` in winter;
    - light (`advice.light.<light>`);
    - feeding: `advice.feed.every_weeks {weeks}` in spring and summer when `fertilize_weeks` is set; `advice.feed.rest` in autumn and winter; nothing when it is null;
    - repotting: `advice.repot.every_months {months}`.

- [ ] Write tests (fail first):
  - a moist profile in July, watered 8 days ago → `urgent[0].rule_id === 'water.thirsty.moist_pref'`;
  - the same in December → `urgent` is empty, and the tips include `advice.water.winter`;
  - repotted 400 days ago with a 12-month interval → `repot.due`;
  - no events → every `last` value is null and `urgent` is empty;
  - the feed tip appears only in the growing season;
  - every tip key exists in nl and en.
- [ ] Implement, then run `pnpm test`.
- [ ] Commit `feat(web): care advice model from the care engine`.

### Task 4.2: Advice on the plant page and a hint on My plants
**Files:** modify `routes/plants/[id]/+page.svelte`, `routes/+page.svelte`, `nl.json` and `en.json`.
- [ ] On the plant page, show an "Advice" section above the quick log:
  - each urgent item: its `cause` text, followed by its action texts;
  - otherwise "Nothing urgent right now";
  - then the tips;
  - then the confidence of the profile and a note that this is general advice.
  - With no species or profile, say that there is no advice for an unknown plant.
- [ ] On My plants, add a small "Needs attention" marker on cards whose advice has urgent items.
- [ ] Run `pnpm test`, `pnpm run check` and the browser check (390 px, light and dark).
- [ ] Commit `feat(web): show care advice on the plant page`.
- [ ] Open the PR, wait for green checks, merge, and check the deploy.

## Slice 5 — Reminders, backup, offline (`feat/web-reminders-backup`)

### Task 5.1: Reminders in the repository
**Conventions (written into `shared/user-db/README.md`):**
- `next_due_at` is a local date, `YYYY-MM-DD`.
- It equals the local date of the latest live event of the matching type (water → `watered`, fertilise → `fertilised`, repot → `repotted`) plus `interval_days`.
- If no such event exists, it is the local date on which the reminder was set or changed.
- Every write that changes those events recomputes it in the same transaction.
- Suggested intervals: water `low` 14, `medium` 7, `high` 4 days; fertilise `fertilize_weeks × 7`; repot `repot_interval_months × 30`. The user can change every interval.

**Repo methods:**
- `setReminder(plantId, kind, intervalDays): string` upserts the live reminder of that kind.
- `deleteReminder(plantId, kind)` tombstones it.
- `listReminders(plantId?): ReminderRow[]` returns `{ id, plantId, kind, intervalDays, nextDueAt }`.
- `logCare`, `deleteCareEvent` and `restoreCareEvent` recompute the matching reminder's due date.
- `deletePlant` tombstones the plant's reminders.
- The repo computes today's local date with `localToday(now())`.
- Add the new methods to `REPO_METHODS` and the writes to `WRITE_METHODS`.

- [ ] Tests:
  - set a reminder with no events → due today;
  - log a watering on 2026-01-30 with a 7-day interval → `2026-02-06`;
  - undo → due date back to today;
  - delete the plant → the reminder is gone;
  - an invalid interval (0 or a fraction) throws.
- [ ] Commit `feat(web): reminders in the user DB`.

### Task 5.2: Export and import
**Format (`shared/user-db/EXPORT.md`):** the document is

```
{ "format": "redjeplant-export", "version": 1, "exported_at": <UTC>, "migrations": [...applied names],
  "plant": [...], "care_event": [...], "reminder": [...] }
```

- Rows use the table's snake_case columns, including tombstones and `hlc`.
- `photo` and `observation` are empty in version 1 (the web has neither).
- `setting` and `sync_meta` are never exported.

**Repo:**
- `exportData(): ExportV1`.
- `importData(doc: unknown): { inserted: number; updated: number; skipped: number }`:
  - validates the whole document first (format, version, every field's type and shape; ids are lowercase UUIDs; enums; `hlc` shape). On any problem it throws `ImportError` and writes nothing.
  - Then, in one transaction, for each row by id: insert it when it is new; replace it when the incoming `hlc` is larger; skip it otherwise. Parents come before children. A care event or reminder whose plant exists in neither the file nor the DB is skipped.
  - Afterwards it advances the clock above the largest imported `hlc`.

- [ ] Tests:
  - round trip into a fresh DB gives the same live rows;
  - an old backup does not resurrect a locally deleted plant;
  - a newer tombstone in the file deletes the local row;
  - a bad id or enum is refused, with no rows changed;
  - after an import, the next write's `hlc` is greater than every imported `hlc`;
  - `device_id` is unchanged and not in the export.
- [ ] Commit `feat(web): JSON export and import of the user DB`.

### Task 5.3: Service worker, notifications, persistence, install
**Files:** `src/service-worker.ts`, `src/lib/pwa/notify.ts`, `src/lib/pwa/install.svelte.ts`, `src/lib/pwa/InstallHint.svelte`.

- **Service worker:**
  - precaches `build` and `files` into `rjp-app-<version>` and deletes the other `rjp-app-*` caches on activate;
  - navigations are network-first, falling back to the cached `/index.html`;
  - other same-origin GETs of precached assets are cache-first;
  - `/v1/`, `/data/` and `/healthz` are never touched;
  - registered from the layout in production only.
- **Notifications (`notify.ts`):**
  - `dueReminders(reminders, today)` is pure and tested;
  - on start and on `visibilitychange` → visible: if notifications are on (localStorage `rjp.notify`) and the permission is granted, show one notification through `registration.showNotification` for the due reminders not yet notified today (localStorage `rjp.notified.<date>`, which holds only reminder ids);
  - permission is only asked from the settings toggle (a user gesture).
- **Persistent storage:** call `navigator.storage.persist()` once, after the first `addPlant`.
- **Install hint:**
  - Chromium: keep `beforeinstallprompt` and show an "Install" button;
  - iOS Safari, not standalone: show "Share → Add to Home Screen";
  - the hint can be dismissed (localStorage).
- **UI:**
  - plant page: a "Reminders" section (water, fertilise, repot toggles with an interval in days, prefilled with the suggestion);
  - My plants: a "Today" list of due reminders on top;
  - settings: notifications on/off, "Save a backup" (download `redjeplant-backup-<date>.json`), "Restore from a backup" (file input, with a confirm step and a result message), persistent-storage status.
- [ ] Tests:
  - `dueReminders`;
  - the suggestion mapping;
  - the export file name.
- [ ] Browser check:
  - offline reload works after a first visit (DevTools offline);
  - export, clear the site data, import → the plants are back;
  - no CSP violations.
- [ ] Commit `feat(web): offline app shell, reminders, backup and install hint`.
- [ ] Open the PR, merge, and check the deploy.

## Slice 6 — Legal details (`feat/web-legal`)

### Task 6.1: `GET /v1/legal`
**Files:**
- `server/site/src/Legal.php`: the pure logic `Legal::response(?array $config): array{status:int, body:array}`;
- `server/site/public/v1/legal.php`: a thin wrapper;
- `server/site/legal.example.php`;
- `server/deploy/tests/LegalTest.php`;
- `scripts/setup-deploy.sh`: a note only. The owner creates the config by hand.

**Behaviour:**
- **Config location:** `<site root>/.deploy/legal.php`. The site root is the first ancestor of `__DIR__` that contains `.deploy/`, checked for at most 6 levels. That location is outside every release and already returns 404 from the root `.htaccess`.
- **Config shape:** `return ['name' => ..., 'kvk' => ..., 'vat' => ..., 'address' => [...lines], 'email' => ...];`
- **Response:** only these keys are passed through, as trimmed strings (`address` as a list of strings). Anything missing or invalid becomes `503 {"available": false}`.
- **Headers:** `Content-Type: application/json`, `Cache-Control: public, max-age=3600`, `X-Robots-Tag: noindex`.
- **Errors:** a failure to read the file is caught, and nothing about it is echoed.
- **Packaging:** `server/site/src` already goes into the archive (build-site.sh).

- [ ] PHP tests, with placeholder values only:
  - a valid config → 200 with exactly the allowed keys;
  - an extra key is dropped;
  - a non-string → 503;
  - no config → 503.
- [ ] Commit `feat(server): GET /v1/legal from untracked config`.

### Task 6.2: Footer and About
**Files:**
- `src/lib/legal/legal.svelte.ts`: fetch `/v1/legal`, validate, and cache the last good copy in localStorage for offline use. It is a fetch to our own origin, which the CSP already allows.
- `src/lib/legal/LegalDetails.svelte`;
- the layout footer;
- the settings About section.

When the endpoint is unavailable, the footer shows only the app name and a link to the source code, and nothing breaks.
- [ ] Tests: the response validator.
- [ ] Commit `feat(web): company details in the footer and About`.
- [ ] Update the spec's config location line and `docs/PLAN.md`'s Phase 3 status.
- [ ] Open the PR, merge, and check the deploy.
- [ ] **Owner action:** create `~/sites/redjeplant.nl/.deploy/legal.php` from `server/site/legal.example.php`.
