# Phase 0–1: Foundations and Shared Contracts — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Set up the repository, CI and hosting baseline (Phase 0), then create every language-neutral contract both apps depend on: IDs, database schemas, care rules with a reference engine, i18n vocabulary and design tokens. All are enforced by tests in CI (Phase 1).

**Architecture:** A pnpm monorepo. `shared/` holds contracts as plain files (SQL, JSON, Markdown specs, test vectors). `packages/care-engine` is the TypeScript reference care engine, which the web app will reuse; it proves the vectors are correct. `tools/shared-check` validates every other shared artefact. Nothing here is app UI.

**Tech Stack:** Node 24 LTS, pnpm 12 (via Corepack), TypeScript (strict), Vitest, ajv, uuid, better-sqlite3, json-logic-js, Style Dictionary 5, GitHub Actions. OpenSSL 3.5 for the infrastructure checks.

**Spec:** [docs/architecture/ARCHITECTURE.md](../../architecture/ARCHITECTURE.md), [docs/architecture/SECURITY.md](../../architecture/SECURITY.md), [docs/PROJECT_CHARTER.md](../../PROJECT_CHARTER.md), roadmap [docs/PLAN.md](../../PLAN.md).

## Global Constraints

- All code, identifiers, comments, commit messages and docs are in **English**; user-facing copy lives only in `shared/i18n` (Dutch first).
- **Never commit** company registration details (Chamber of Commerce number, VAT ID, address) or secrets anywhere (AGENTS.md rule 8).
- UUIDs: **lowercase, 36 characters**; UUIDv7 for user data, UUIDv5 with namespace `897fbd33-025e-4924-985e-01cd29f47153` for plant-DB entities.
- Timestamps in data: RFC 3339 UTC with milliseconds, e.g. `2026-12-15T10:33:00.000Z`. Dates: `YYYY-MM-DD`.
- Shared JSON contracts use **snake_case** keys; TypeScript types mirror them as-is.
- Line endings **LF** everywhere.
- Commits follow Conventional Commits and end with the trailer `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; the commit author is set per repo (Biemans Business Solutions).
- TypeScript `strict: true`; ESM only (`"type": "module"`).
- Every SQLite table is `STRICT`; the FTS5 tokenizer is `trigram` without `remove_diacritics` (iOS system SQLite compatibility).

## Review Focus

1. **Null facts in rule comparisons.** In JavaScript, `null >= 0` is `true`, so an unguarded rule would fire for a plant that was never watered. Expected: rules with nullable facts never match without data. → Task 9, `validateRuleSafety` tests + vector 005.
2. **Event times near midnight and in other offsets.** `2026-01-30T20:00:00+01:00` counts as 30 January, not as the UTC date. → Task 8 test + vector 003.
3. **Future-dated and unsorted events.** A mistyped future date must not reset "days since watered", and event order must not matter. → Task 8 tests + vectors 006, 007.
4. **Malformed or uppercase UUIDs reaching the user DB.** The DB must reject them, not store them. → Task 5 test.
5. **A shipped migration being edited.** Silently changing `0001_init.sql` would make installed apps' schemas diverge. → Task 5 checksum-lock test.

---

## File Structure

```
.gitattributes .editorconfig .gitignore package.json pnpm-workspace.yaml tsconfig.base.json
CONTRIBUTING.md SECURITY.md
.github/ISSUE_TEMPLATE/{bug_report.yml,plant_data_correction.yml,config.yml}
.github/dependabot.yml  .github/workflows/ci-shared.yml
docs/adr/{README.md,0000-template.md,0001-…0011-*.md}
server/tools/env-check.php                      # infra diagnostic, CLI only
shared/ids/SPEC.md
shared/user-db/{README.md,migrations/0001_init.sql,migrations.lock.json}
shared/plant-db/{README.md,schema.sql}
shared/care-rules/{README.md,rule.schema.json,facts.schema.json,rules/water.json,rules/repot.json}
shared/i18n/{domain.nl.json,domain.en.json}
shared/design-tokens/{tokens.json,style-dictionary.config.mjs}
shared/conformance/ids/{uuidv5.json,uuidv7-format.json}
shared/conformance/care-engine/{001…007}-*.json
packages/care-engine/{package.json,tsconfig.json,src/{types.ts,facts.ts,rules.ts,safety.ts,index.ts},test/*.test.ts}
tools/shared-check/{package.json,tsconfig.json,src/paths.ts,test/*.test.ts}
```

---

## Phase 0 — Foundations

### Task 1: Repository hygiene and pnpm workspace

**Files:**
- Create: `.gitattributes`, `.editorconfig`, `.gitignore`, `package.json`, `pnpm-workspace.yaml`, `tsconfig.base.json`, `.nvmrc`

**Interfaces:**
- Produces: the root script `pnpm test` (runs `pnpm -r --if-present test`); the workspace globs `packages/*`, `tools/*`, `apps/web`.

- [ ] **Step 1:** Create `.gitattributes` with `* text=auto eol=lf` plus `binary` for `*.png *.jpg *.webp *.db *.onnx *.mlmodel *.mlpackage`.
- [ ] **Step 2:** Create `.editorconfig` (utf-8, lf, final newline, 2-space indent; 4 spaces for `*.php`, `*.py`, `*.swift`).
- [ ] **Step 3:** Create `.gitignore`: `node_modules/`, `dist/`, `coverage/`, `.DS_Store`, `*.log`, `.env*`, `server/config/*.php` with `!server/config/*.example.php`, `xcuserdata/`, `DerivedData/`, `__pycache__/`, `.venv/`, `shared/design-tokens/dist/`.
- [ ] **Step 4:** Create `.nvmrc` containing `24`. Run `corepack enable` then `corepack use pnpm@12`. Expected: `package.json` gains a `"packageManager": "pnpm@12.…"` field.
- [ ] **Step 5:** Root `package.json`: `{"name":"redjeplant","private":true,"type":"module","scripts":{"test":"pnpm -r --if-present test"}}` (keep the `packageManager` field). Create `pnpm-workspace.yaml` with the three globs above. Create `tsconfig.base.json` with `strict`, `module`/`moduleResolution` `NodeNext`, `target` `ES2023`, `resolveJsonModule`, `noUncheckedIndexedAccess`.
- [ ] **Step 6:** Run `pnpm install`, then `pnpm test`. Expected: exits 0 (no packages yet).
- [ ] **Step 7:** Normalise existing files: `git add --renormalize .`. Expected: `git status` shows only the new files and line-ending changes.
- [ ] **Step 8: Commit** — `chore: add repo hygiene files and pnpm workspace`

### Task 2: Community files, Dependabot and ADRs

**Files:**
- Create: `CONTRIBUTING.md`, `SECURITY.md`, `.github/ISSUE_TEMPLATE/{bug_report.yml,plant_data_correction.yml,config.yml}`, `.github/dependabot.yml`, `docs/adr/README.md`, `docs/adr/0000-template.md`, `docs/adr/0001-…` to `0011-…`

- [ ] **Step 1:** `CONTRIBUTING.md`:
  - contributions are welcome but limited and reviewed case by case;
  - **a CLA is agreed with the maintainer before any merge** (charter §3.3);
  - open an issue before starting work;
  - English only; Conventional Commits; tests required;
  - point to AGENTS.md and the charter.
- [ ] **Step 2:** `SECURITY.md`: report vulnerabilities **only via GitHub private vulnerability reporting** (Security tab → "Report a vulnerability"). No e-mail address and no company details (charter §3.5). In scope: this repo and redjeplant.nl.
- [ ] **Step 3:** Issue forms.
  - `bug_report.yml`: platform (iOS/web), version, steps, expected, actual.
  - `plant_data_correction.yml`: scientific name, field, current value, proposed value, open source or reference URL, with a checkbox "I did not copy text from a copyrighted site".
  - `config.yml`: `blank_issues_enabled: false`.
- [ ] **Step 4:** `.github/dependabot.yml`: ecosystems `npm` (directory `/`) and `github-actions` (directory `/`), weekly, grouped minor/patch updates. (Composer, pip and Swift are added in the phases that create those manifests.)
- [ ] **Step 5:** ADRs in [MADR](https://adr.github.io/madr/) format: `0000-template.md`, plus one ADR per row of ARCHITECTURE.md §12 (decisions 1–11). Each has the status `accepted` and the date 2026-12-15, and its "Decision drivers" and "Considered options" are copied from ARCHITECTURE.md §2/§12. `docs/adr/README.md` is an index table.
- [ ] **Step 6:** Enable on GitHub (as the repo owner): Settings → Code security → **Private vulnerability reporting**, **Secret scanning**, **Push protection**, **Dependabot alerts**. Verify: `gh api repos/BiemansBusinessSolutions/bbs_redjeplant --jq .security_and_analysis` shows `secret_scanning` and `secret_scanning_push_protection` as `enabled`.
- [ ] **Step 7: Commit** — `docs: add contributing, security policy, issue forms, dependabot and ADRs`

### Task 3: Infrastructure setup and verification (owner-assisted)

The owner performs the account steps; the agent prepares the script and records the results.

**Files:**
- Create: `server/tools/env-check.php`
- Modify: `docs/architecture/SECURITY.md` §10 (record the results)

**Interfaces:**
- Produces: `php server/tools/env-check.php` prints one JSON object with the keys `php_version`, `extensions` (an object of booleans for `sodium`, `pdo_mysql`, `mbstring`, `intl`, `openssl`, `curl`), `openssl_version`, `argon2id` (bool: `defined('PASSWORD_ARGON2ID')`). The script is CLI-only: it exits with code 1 if `PHP_SAPI !== 'cli'`.

- [ ] **Step 1:** Write `env-check.php` as specified. Run it locally: `php server/tools/env-check.php`. Expected: valid JSON; `extensions.sodium` is `true` on PHP 8.4.
- [ ] **Step 2 (owner):** DNS. At Porkbun, set the nameservers for `redjeplant.nl` to the ones Cloudflare assigns; in Cloudflare, add the site, set SSL/TLS to **Full (strict)**, and enable "Always Use HTTPS". At Infomaniak, attach the domain to the hosting and enable a Let's Encrypt certificate. Expected: `curl -sI https://redjeplant.nl` returns an HTTP status and a `server: cloudflare` header.
- [ ] **Step 3 (owner):** Open `https://redjeplant.nl/cdn-cgi/trace` in current Chrome and in Safari on an iPhone (iOS 26). Expected line: `kex=X25519MLKEM768`.
- [ ] **Step 4 (owner + agent):** Over SSH to Infomaniak, upload and run `php env-check.php` (CLI only; never place it in the web root). Expected: `php_version` ≥ `8.3`, `sodium`, `pdo_mysql` and `argon2id` all `true`. Also run `mysql --version` or `SELECT VERSION();`. Record the MariaDB version.
- [ ] **Step 5:** Origin post-quantum TLS check from a machine with OpenSSL 3.5: `openssl s_client -connect <infomaniak-hostname>:443 -servername redjeplant.nl -groups X25519MLKEM768 </dev/null 2>&1 | grep -i "group"`. Expected: either `Negotiated TLS1.3 group: X25519MLKEM768` (PQ supported) or a handshake failure (not supported). Record which one.
- [ ] **Step 6 (owner + agent):** Symlink test over SSH. Create `releases/test/index.html` and a symlink `current -> releases/test`, point a test subdomain's document root at `current`, and fetch it. Expected: the page is served (symlinks work). Record the result; if it fails, ARCHITECTURE.md §11 falls back to an rsync-in-place deploy.
- [ ] **Step 7:** Fill in SECURITY.md §10 with the results and dates (tick the boxes that passed; add a note for any failure). Do **not** record hostnames that reveal account details.
- [ ] **Step 8: Commit** — `chore: add environment check and record infrastructure verification`

---

## Phase 1 — Shared contracts

### Task 4: Identifier spec and vectors

**Files:**
- Create: `shared/ids/SPEC.md`, `shared/conformance/ids/uuidv5.json`, `shared/conformance/ids/uuidv7-format.json`
- Create: `tools/shared-check/package.json` (`@rjp/shared-check`; devDependencies `vitest`, `uuid`, `ajv`, `better-sqlite3`, `@types/better-sqlite3`, `typescript`; script `"test": "vitest run"`), `tools/shared-check/tsconfig.json`, `tools/shared-check/src/paths.ts`
- Test: `tools/shared-check/test/ids.test.ts`

**Interfaces:**
- Produces: `paths.ts` exports `repoRoot: string` and `sharedPath(...segments: string[]): string`.
- Produces (spec): the UUIDv7 regex `^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$`; the HLC string format `<unix_ms: 13 digits, zero-padded>-<counter: 4 lowercase hex>-<device_id: UUIDv7>`, which compares correctly as a plain string.

- [ ] **Step 1:** Write `SPEC.md`:
  - the ID kinds table from ARCHITECTURE.md §6;
  - the namespace `897fbd33-025e-4924-985e-01cd29f47153`;
  - source keys `wikidata:<QID>` (preferred), else `gbif:<taxonKey>`;
  - the v7 regex; the HLC format;
  - "IDs are never reused; renamed or merged species keep their old ID in `species_alias`".
- [ ] **Step 2:** `uuidv5.json`:
  ```json
  {"namespace":"897fbd33-025e-4924-985e-01cd29f47153","cases":[
    {"name":"wikidata:Q159407","uuid":"5394649a-ba7c-561d-8d8a-8a9a6e256f0b"},
    {"name":"wikidata:Q1140447","uuid":"2a0c1de0-acd6-53d1-894b-00be8f750bc4"},
    {"name":"gbif:2868241","uuid":"3a0d30ad-8e9b-56ef-8107-c5967c422e04"}]}
  ```
  (The names are test inputs, not claims about which species they are.)
  `uuidv7-format.json`: `valid: ["01a27998-d2ba-76e8-a28f-e7d152df59ba"]`, `invalid: ["01A27998-D2BA-76E8-A28F-E7D152DF59BA","fdae4a4a-27f6-4d94-a201-68091aac38af","01a27998d2ba76e8a28fe7d152df59ba",""]`.
- [ ] **Step 3: Write the failing test** `ids.test.ts`:
  - `uuidv5 vectors reproduce` (`v5(case.name, namespace) === case.uuid` for every case);
  - `uuidv7 format vectors` (the regex accepts every valid entry and rejects every invalid one);
  - `generated v7 matches regex` (`v7()` from `uuid`, 100 times).
- [ ] **Step 4:** Run `pnpm install && pnpm --filter @rjp/shared-check test`. Expected: PASS for the vectors. If any fails, the vector file is wrong; fix the vector, never the test.
- [ ] **Step 5: Commit** — `feat(shared): add identifier spec and conformance vectors`

### Task 5: User DB migrations

**Files:**
- Create: `shared/user-db/README.md`, `shared/user-db/migrations/0001_init.sql`, `shared/user-db/migrations.lock.json`
- Test: `tools/shared-check/test/user-db.test.ts`

**Interfaces:**
- Produces: the table and column names below; the care-event types `watered|fertilised|repotted|moved|pruned|pest_treated|note`; the lock file format `{"<file>": "<sha256 hex of file bytes>"}`.
- Consumes: the UUID rules from Task 4.

- [ ] **Step 1:** `README.md`:
  - migrations are append-only;
  - files run in lexical order, each once;
  - every platform runner enables `PRAGMA foreign_keys = ON` per connection;
  - **never edit a migration once merged; add a new one and update `migrations.lock.json`**;
  - each platform keeps its own applied-migrations bookkeeping (e.g. GRDB's).
- [ ] **Step 2:** `0001_init.sql`. All tables are `STRICT`.
  - Every `id` is `TEXT PRIMARY KEY CHECK (length(id) = 36 AND id = lower(id))`.
  - Every syncable table also has `created_at TEXT NOT NULL`, `updated_at TEXT NOT NULL`, `deleted_at TEXT`, `hlc TEXT NOT NULL`.

  | Table | Columns (besides id + sync columns) |
  |-------|-------------------------------------|
  | `plant` | `species_id TEXT` (nullable, same UUID check when not null), `nickname TEXT`, `location TEXT`, `light_at_location TEXT CHECK (IN ('full_sun','bright_indirect','partial_shade','shade'))`, `acquired_on TEXT` |
  | `care_event` | `plant_id TEXT NOT NULL REFERENCES plant(id)`, `type TEXT NOT NULL CHECK (IN the 7 types)`, `occurred_at TEXT NOT NULL`, `note TEXT` |
  | `observation` | `plant_id … REFERENCES plant(id)`, `symptoms TEXT NOT NULL CHECK (json_valid(symptoms))`, `source TEXT NOT NULL CHECK (IN ('user','photo'))`, `photo_id TEXT REFERENCES photo(id)`, `occurred_at TEXT NOT NULL` |
  | `photo` | `plant_id … REFERENCES plant(id)`, `local_path TEXT NOT NULL`, `sha256 TEXT NOT NULL`, `width INTEGER NOT NULL`, `height INTEGER NOT NULL`, `blob_key TEXT` |
  | `reminder` | `plant_id … REFERENCES plant(id)`, `kind TEXT NOT NULL CHECK (IN ('water','fertilise','repot'))`, `interval_days INTEGER NOT NULL CHECK (interval_days > 0)`, `next_due_at TEXT NOT NULL` |
  | `setting` (not synced, no sync columns, `key TEXT PRIMARY KEY`) | `value TEXT NOT NULL` |
  | `sync_meta` (not synced, `record_id TEXT PRIMARY KEY`) | `table_name TEXT NOT NULL`, `server_version INTEGER NOT NULL DEFAULT 0`, `dirty INTEGER NOT NULL CHECK (dirty IN (0,1))` |

  Indexes: `care_event(plant_id, type, occurred_at)`, `observation(plant_id, occurred_at)`, `reminder(next_due_at)`.
  `photo` must be created before `observation`.
- [ ] **Step 3: Write the failing test** `user-db.test.ts`:
  - `migrations apply cleanly` (in-memory better-sqlite3, `foreign_keys=ON`, run every file in order, `PRAGMA foreign_key_check` returns `[]`);
  - `rejects uppercase id` (inserting a plant with `id = '01A27998-D2BA-76E8-A28F-E7D152DF59BA'` throws a CHECK error);
  - `rejects short id`;
  - `rejects unknown care_event type` (`'watering'`);
  - `rejects care_event for missing plant` (FK error);
  - `lock file matches` (every `.sql` file has an entry in the lock and its SHA-256 matches; there are no extra entries).
- [ ] **Step 4:** Run `pnpm --filter @rjp/shared-check test`. Expected: the lock test FAILS (no lock yet); the others PASS.
- [ ] **Step 5:** Generate `migrations.lock.json` from the current file hashes. Run again. Expected: all PASS.
- [ ] **Step 6: Commit** — `feat(shared): add user DB schema with checksum lock`

### Task 6: Plant DB schema

**Files:**
- Create: `shared/plant-db/README.md`, `shared/plant-db/schema.sql`
- Test: `tools/shared-check/test/plant-db.test.ts`

**Interfaces:**
- Produces: the tables `db_meta(key,value)`, `species`, `species_name`, `care_profile`, `species_alias(old_id, species_id)`, `species_image`, `species_embedding(species_id, kind, model, vector BLOB)`, `provenance`, and the FTS table `fts_species(species_id UNINDEXED, name)`. The Phase 2 pipeline and both apps rely on these names.
- `care_profile` columns:
  - `species_id` (PK, FK)
  - `water_need` ∈ `low|medium|high`
  - `soil_moisture` ∈ `dry_between|slightly_moist|moist`
  - `light` ∈ `full_sun|bright_indirect|partial_shade|shade`
  - `temp_min_c INTEGER`, `temp_max_c INTEGER`
  - `humidity` ∈ `low|medium|high`
  - `repot_interval_months INTEGER CHECK (> 0)`
  - `toxicity_pets`, `toxicity_children` ∈ `none|mild|toxic|unknown`

- [ ] **Step 1:** Write `schema.sql`. All tables are `STRICT` with UUID checks as in Task 5.
  - `species_name(species_id, lang CHECK IN ('nl','en','la'), name, is_primary CHECK IN (0,1))`, PK `(species_id, lang, name)`.
  - `provenance(id, entity_id, field, source, licence, retrieved_on, url)`.
  - FTS: `CREATE VIRTUAL TABLE fts_species USING fts5(species_id UNINDEXED, name, tokenize = 'trigram')`.
  - `README.md` documents that `db_meta` holds `schema_version`, `data_version` and `built_at`, and that the pipeline adds accent-stripped name variants to `fts_species` (the trigram tokenizer does not fold diacritics).
- [ ] **Step 2: Write the failing test** `plant-db.test.ts`:
  - `schema applies`;
  - `fts finds substring` (insert species `5394649a-ba7c-561d-8d8a-8a9a6e256f0b` with the names `Monstera deliciosa` (la) and `Gatenplant` (nl); `SELECT species_id FROM fts_species WHERE fts_species MATCH 'stera'` returns that ID; `MATCH 'gatenp'` returns it as well);
  - `fts is case-insensitive` (`MATCH 'MONSTERA'` returns it);
  - `rejects invalid light value`.
- [ ] **Step 3:** Run tests. Expected: PASS.
- [ ] **Step 4: Commit** — `feat(shared): add plant DB schema with trigram FTS5`

### Task 7: Domain i18n vocabulary

**Files:**
- Create: `shared/i18n/domain.nl.json`, `shared/i18n/domain.en.json`
- Test: `tools/shared-check/test/i18n.test.ts`

**Interfaces:**
- Produces: the key families `symptom.*`, `cause.*`, `action.*`, `care_event.*`, `error.*`. Rules (Task 9) may only reference keys defined here.

- [ ] **Step 1:** Write both files (flat key → string). This is the exact copy:

  | Key | nl | en |
  |-----|----|----|
  | symptom.drooping | Hangende bladeren | Drooping leaves |
  | symptom.yellow_leaves | Gele bladeren | Yellow leaves |
  | symptom.brown_tips | Bruine puntjes | Brown leaf tips |
  | symptom.dry_soil | Droge grond | Dry soil |
  | symptom.wet_soil | Natte grond | Wet soil |
  | symptom.spots | Vlekken op de bladeren | Spots on the leaves |
  | symptom.pests | Beestjes of plagen | Pests |
  | symptom.leaf_drop | Bladverlies | Leaf drop |
  | cause.thirsty | Je plant heeft waarschijnlijk dorst. | Your plant is probably thirsty. |
  | cause.overwatered | Je plant krijgt waarschijnlijk te veel water. | Your plant is probably getting too much water. |
  | cause.repot_due | Je plant is toe aan een grotere pot. | Your plant is ready for a bigger pot. |
  | action.water_thoroughly | Geef goed water, tot het onderin uit de pot loopt. | Water thoroughly until water runs out of the drainage hole. |
  | action.let_soil_dry | Laat de bovenste laag grond eerst opdrogen. | Let the top layer of soil dry out first. |
  | action.check_drainage | Controleer of overtollig water weg kan. | Check that excess water can drain away. |
  | action.repot | Verpot in een pot die een maat groter is. | Repot into a pot one size larger. |
  | care_event.watered | Water gegeven | Watered |
  | care_event.fertilised | Gevoed | Fertilised |
  | care_event.repotted | Verpot | Repotted |
  | care_event.moved | Verplaatst | Moved |
  | care_event.pruned | Gesnoeid | Pruned |
  | care_event.pest_treated | Behandeld tegen plagen | Treated for pests |
  | care_event.note | Notitie | Note |
  | error.identify_unavailable | Online herkenning is nu niet beschikbaar | Online recognition is unavailable right now |

- [ ] **Step 2: Write the failing test** `i18n.test.ts`:
  - `nl and en have identical key sets`;
  - `no empty strings`;
  - `every care_event type has a key` (parse the type list from the CHECK constraint in `0001_init.sql`, or keep a constant in sync and assert it equals the CHECK list);
  - `error.identify_unavailable nl copy is exact` (`=== 'Online herkenning is nu niet beschikbaar'`).
- [ ] **Step 3:** Run tests. Expected: PASS.
- [ ] **Step 4: Commit** — `feat(shared): add domain vocabulary in Dutch and English`

### Task 8: Care engine package — facts

**Files:**
- Create: `packages/care-engine/package.json` (`@rjp/care-engine`, deps `json-logic-js`, devDeps `@types/json-logic-js`, `vitest`, `typescript`; `"test": "vitest run"`; `"exports": "./src/index.ts"`), `tsconfig.json`, `src/types.ts`, `src/facts.ts`, `src/index.ts`
- Create: `shared/care-rules/facts.schema.json`, `shared/care-rules/README.md`
- Test: `packages/care-engine/test/facts.test.ts`

**Interfaces:**
- Produces (in `types.ts`, re-exported from `index.ts`):
  ```ts
  export type CareEventType = 'watered'|'fertilised'|'repotted'|'moved'|'pruned'|'pest_treated'|'note';
  export type Season = 'winter'|'spring'|'summer'|'autumn';
  export interface CareProfileInput { water_need: 'low'|'medium'|'high'; soil_moisture: 'dry_between'|'slightly_moist'|'moist'; light: 'full_sun'|'bright_indirect'|'partial_shade'|'shade'; repot_interval_months: number; }
  export interface CareEventInput { type: CareEventType; occurred_at: string; }  // RFC 3339 with offset
  export interface FactsInput { profile: CareProfileInput; events: CareEventInput[]; symptoms: string[]; today: string; } // today = YYYY-MM-DD
  export interface Facts { days_since_watered: number|null; days_since_fertilised: number|null; days_since_repotted: number|null; season: Season; water_need: CareProfileInput['water_need']; soil_moisture_pref: CareProfileInput['soil_moisture']; light_pref: CareProfileInput['light']; repot_interval_months: number; symptoms: string[]; }
  export function computeFacts(input: FactsInput): Facts;  // in facts.ts
  ```
- Fact rules (they go into `shared/care-rules/README.md` verbatim; Swift must match them):
  1. An event's **local date** is the first 10 characters of `occurred_at` (the date as written, in its own offset). It is never converted to UTC.
  2. `days_since_<type>` = calendar days from the **latest** local date of that type that is **≤ `today`**, to `today`. Events dated after `today` are ignored. It is `null` if there is none.
  3. `season` comes from the month of `today` (meteorological, northern hemisphere): Dec–Feb `winter`, Mar–May `spring`, Jun–Aug `summer`, Sep–Nov `autumn`.
  4. `symptoms` = the input symptoms, de-duplicated and sorted ascending.

- [ ] **Step 1:** Write `facts.schema.json` (JSON Schema 2020-12) for `Facts`; the three `days_since_*` fields have type `["integer","null"]`.
- [ ] **Step 2: Write the failing tests** `facts.test.ts`:
  - `uses local date not UTC` (`occurred_at '2026-01-30T20:00:00+01:00'`, `today '2026-02-01'` → `days_since_watered === 2`; `'2026-01-30T23:30:00-05:00'` also → 2);
  - `latest event wins regardless of order` (watered `2026-03-20…` and `2026-03-01…` listed in that order; `today '2026-03-30'` → 10);
  - `future events ignored` (watered `2026-08-01…` and `2026-07-01…`; `today '2026-07-10'` → 9);
  - `null when no event` (→ `days_since_repotted === null`);
  - `season boundaries` (`'2026-02-28'` → winter, `'2026-03-01'` → spring, `'2026-11-30'` → autumn, `'2026-12-01'` → winter);
  - `symptoms deduplicated and sorted`;
  - `days across a year` (repotted `2025-05-01T10:00:00+02:00`, `today '2026-05-30'` → 394).
- [ ] **Step 3:** Run `pnpm --filter @rjp/care-engine test`. Expected: FAIL (`computeFacts` not defined).
- [ ] **Step 4:** Implement `computeFacts` in `facts.ts`. Count days with `Date.UTC(y, m-1, d)` differences divided by 86 400 000, using only the parsed `YYYY-MM-DD` parts; no time-zone library.
- [ ] **Step 5:** Run tests. Expected: PASS.
- [ ] **Step 6: Commit** — `feat(care-engine): compute care facts from profile, events and symptoms`

### Task 9: Care rules, rule safety, evaluation and conformance vectors

**Files:**
- Create: `packages/care-engine/src/rules.ts`, `packages/care-engine/src/safety.ts`; modify `src/index.ts` (exports)
- Create: `shared/care-rules/rule.schema.json`, `shared/care-rules/rules/water.json`, `shared/care-rules/rules/repot.json`
- Create: `shared/conformance/care-engine/001-thirsty-moist-summer.json` … `007-future-event-ignored.json`
- Test: `packages/care-engine/test/rules.test.ts`, `packages/care-engine/test/safety.test.ts`, `packages/care-engine/test/conformance.test.ts`, `tools/shared-check/test/care-rules.test.ts`

**Interfaces:**
- Consumes: `Facts`, `computeFacts` (Task 8); i18n keys (Task 7).
- Produces:
  ```ts
  export interface Rule { id: string; when: Record<string, unknown>; cause: string; actions: string[]; weight: number; }
  export interface Advice { rule_id: string; cause: string; actions: string[]; weight: number; }
  export function evaluateRules(facts: Facts, rules: readonly Rule[]): Advice[];   // rules.ts
  export const ALLOWED_OPERATORS: readonly string[];                                // safety.ts
  export const NULLABLE_FACTS: readonly string[];                                   // safety.ts
  export function validateRuleSafety(rule: Rule): string[];                         // safety.ts; [] = safe
  ```
- Evaluation semantics (they go into `shared/care-rules/README.md`; Swift must match them):
  - A rule matches when `jsonLogic.truthy(jsonLogic.apply(rule.when, facts))`.
  - The result is the matched rules sorted by `weight` descending, then `id` ascending.
  - `ALLOWED_OPERATORS = ['var','===','!==','<','<=','>','>=','and','or','!','in','*']`.
  - `NULLABLE_FACTS = ['days_since_watered','days_since_fertilised','days_since_repotted']`.
  - **Guard rule:** any `<`, `<=`, `>` or `>=` with an operand `{"var": X}`, where X is a nullable fact, must sit inside an `and` that contains `{"!==":[{"var":X},null]}` **before** it.

- [ ] **Step 1:** `rule.schema.json`:
  - top level `{"rules": Rule[]}`;
  - `id` pattern `^[a-z]+(\.[a-z_]+)+$`;
  - `cause` pattern `^cause\.[a-z_]+$`;
  - `actions` is an array (minItems 1) with pattern `^action\.[a-z_]+$`;
  - `weight` is an integer from 1 to 100;
  - `when` is an object; `additionalProperties: false`.
- [ ] **Step 2:** Write the rules exactly:
  - `water.json`:
    ```json
    {"rules":[
     {"id":"water.thirsty.drooping","weight":90,"cause":"cause.thirsty","actions":["action.water_thoroughly"],
      "when":{"and":[{"in":["symptom.drooping",{"var":"symptoms"}]},{"!==":[{"var":"days_since_watered"},null]},{">=":[{"var":"days_since_watered"},5]}]}},
     {"id":"water.overwatered.yellowing","weight":85,"cause":"cause.overwatered","actions":["action.let_soil_dry","action.check_drainage"],
      "when":{"and":[{"in":["symptom.yellow_leaves",{"var":"symptoms"}]},{"===":[{"var":"soil_moisture_pref"},"dry_between"]},{"!==":[{"var":"days_since_watered"},null]},{"<=":[{"var":"days_since_watered"},3]}]}},
     {"id":"water.thirsty.moist_pref","weight":80,"cause":"cause.thirsty","actions":["action.water_thoroughly"],
      "when":{"and":[{"===":[{"var":"soil_moisture_pref"},"moist"]},{"in":[{"var":"season"},["spring","summer"]]},{"!==":[{"var":"days_since_watered"},null]},{">=":[{"var":"days_since_watered"},7]}]}}]}
    ```
  - `repot.json`:
    ```json
    {"rules":[
     {"id":"repot.due","weight":40,"cause":"cause.repot_due","actions":["action.repot"],
      "when":{"and":[{"!==":[{"var":"days_since_repotted"},null]},{">=":[{"var":"days_since_repotted"},{"*":[{"var":"repot_interval_months"},30]}]}]}}]}
    ```
- [ ] **Step 3:** Write the vectors. Each file is `{"name","input":FactsInput,"expected_facts":Facts,"expected_advice":[rule_id,…]}`; the order of `expected_advice` matters. Write every `expected_facts` in full, following Task 8's rules. In the table, "watered 07-02" means `occurred_at` on that date at `09:00:00+02:00` (summer) or `+01:00` (winter), unless the time is given.

  | File | Profile (water_need / soil_moisture / light / repot months) | Events | Symptoms | today | expected_advice |
  |------|------|--------|----------|-------|-----------------|
  | 001-thirsty-moist-summer | high / moist / bright_indirect / 12 | watered 2026-07-02 | – | 2026-07-10 | `["water.thirsty.moist_pref"]` |
  | 002-drooping | medium / slightly_moist / bright_indirect / 24 | watered 2026-04-10 | `symptom.drooping` | 2026-04-16 | `["water.thirsty.drooping"]` |
  | 003-overwatered-offset | low / dry_between / full_sun / 24 | watered `2026-01-30T20:00:00+01:00` | `symptom.yellow_leaves` | 2026-02-01 | `["water.overwatered.yellowing"]` |
  | 004-thirsty-and-repot | high / moist / bright_indirect / 12 | repotted `2025-05-01T10:00:00+02:00`, watered `2026-05-20T08:00:00+02:00` | – | 2026-05-30 | `["water.thirsty.moist_pref","repot.due"]` |
  | 005-nothing-logged | medium / slightly_moist / partial_shade / 24 | – | – | 2026-10-05 | `[]` |
  | 006-unsorted-events | high / moist / bright_indirect / 12 | watered `2026-03-20T18:00:00+01:00`, watered `2026-03-01T09:00:00+01:00`, fertilised `2026-03-15T10:00:00+01:00` | – | 2026-03-30 | `["water.thirsty.moist_pref"]` |
  | 007-future-event-ignored | medium / slightly_moist / bright_indirect / 24 | watered `2026-08-01T09:00:00+02:00`, watered `2026-07-01T09:00:00+02:00` | – | 2026-07-10 | `[]` |

  Key facts for cross-checking: 001 → 8, summer; 002 → 6; 003 → 2, winter; 004 → watered 10 and repotted 394, spring; 005 → all `null`, autumn; 006 → watered 10 and fertilised 15; 007 → 9.
- [ ] **Step 4: Write the failing tests.**
  - `safety.test.ts`:
    - `real rules are safe` (every rule in `shared/care-rules/rules/*.json` → `[]`);
    - `unguarded comparison is flagged` (`{">=":[{"var":"days_since_watered"},7]}` alone → a non-empty array);
    - `guard after comparison is flagged`;
    - `unknown operator is flagged` (`{"==":[1,1]}` → non-empty).
  - `rules.test.ts`:
    - `sorts by weight desc then id asc` (two matching rules of weight 50, ids `b.x` and `a.x` → `a.x` first);
    - `non-matching rules omitted`.
  - `conformance.test.ts`: for every vector file, `computeFacts(input)` deep-equals `expected_facts`, and `evaluateRules(facts, allRules).map(a => a.rule_id)` equals `expected_advice`.
  - `tools/shared-check/test/care-rules.test.ts`:
    - `rule files match schema` (ajv);
    - `rule ids unique across files`;
    - `every cause/action key exists in domain.nl.json`;
    - `every symptom key used in rules or vectors exists`.
- [ ] **Step 5:** Run `pnpm test`. Expected: FAIL (`evaluateRules`, `validateRuleSafety` not defined).
- [ ] **Step 6:** Implement `validateRuleSafety` (walk the `when` tree; track the guards seen so far within each `and`), and `evaluateRules` (`json-logic-js` `apply` + `truthy`, then sort).
- [ ] **Step 7:** Run `pnpm test`. Expected: all PASS. If a vector fails, recompute it by hand against Task 8's rules before touching code; the vectors are the contract.
- [ ] **Step 8: Commit** — `feat(care-engine): add shared care rules, safety check and conformance vectors`

### Task 10: Design tokens

**Files:**
- Create: `shared/design-tokens/tokens.json` (DTCG format, `$value`/`$type`), `shared/design-tokens/style-dictionary.config.mjs`
- Modify: `tools/shared-check/package.json` (devDep `style-dictionary`; script `"tokens": "style-dictionary build --config ../../shared/design-tokens/style-dictionary.config.mjs"`)
- Test: `tools/shared-check/test/tokens.test.ts`

**Interfaces:**
- Produces: `shared/design-tokens/dist/tokens.css` (format `css/variables`, prefix `rjp`, selector `:root`) and `shared/design-tokens/dist/Tokens.swift` (format `ios-swift/class.swift`, class `RJPTokens`). Phases 3 and 4 copy or wire these into the apps.

- [ ] **Step 1:** `tokens.json` values (exact; all text pairs are verified ≥ 4.5:1):

  | Token | Light | Dark |
  |-------|-------|------|
  | color.{light,dark}.primary | #1F4D2B | #7FBF8E |
  | color.{light,dark}.on-primary | #FFFFFF | #0F1A13 |
  | color.{light,dark}.background | #F7F5F0 | #0F1A13 |
  | color.{light,dark}.surface | #FFFFFF | #16251B |
  | color.{light,dark}.text | #1C1F1D | #E8EDE9 |
  | color.{light,dark}.text-muted | #5A635D | #A3B0A7 |
  | color.{light,dark}.warning | #A64B17 | #F0A070 |

  Plus `spacing.{xs,sm,md,lg,xl}` = 4, 8, 16, 24, 32 (px); `radius.{sm,md,lg}` = 6, 12, 20 (px); `font.family.base` = `system-ui, -apple-system, "Segoe UI", Roboto, sans-serif`.
- [ ] **Step 2: Write the failing test** `tokens.test.ts`:
  - `WCAG AA contrast` (compute the WCAG 2.x contrast ratio and assert ≥ 4.5 for text/background, text-muted/background, on-primary/primary, primary/background and warning/surface, in both modes);
  - `css output contains primary` (after running the build in `beforeAll` via Style Dictionary's Node API, `dist/tokens.css` matches `/--rjp-color-light-primary:\s*#1f4d2b/i`);
  - `swift output declares RJPTokens`.
- [ ] **Step 3:** Run tests. Expected: FAIL (no config yet). Write `style-dictionary.config.mjs`. Run again. Expected: PASS.
- [ ] **Step 4: Commit** — `feat(shared): add design tokens with contrast checks and CSS/Swift outputs`

### Task 11: CI, branch protection and architecture update

**Files:**
- Create: `.github/workflows/ci-shared.yml`
- Modify: `docs/architecture/ARCHITECTURE.md` §4 (add `packages/care-engine` and `tools/shared-check` to the tree; note that the web app imports `@rjp/care-engine`), `docs/PLAN.md` (tick off Phases 0–1 once done)

- [ ] **Step 1:** `ci-shared.yml`:
  - name `ci-shared`; triggers `pull_request`, and `push` on `main`; `permissions: contents: read`;
  - one job, `test`, on `ubuntu-latest`: checkout → setup-node (`node-version-file: .nvmrc`) → `corepack enable` → `pnpm install --frozen-lockfile` → `pnpm test`;
  - **pin every action to a full commit SHA** with a version comment (e.g. `actions/checkout@<sha> # v5`).
- [ ] **Step 2:** Push on a branch and open a PR: `git switch -c chore/phase-0-1`, push, `gh pr create`. Expected: the `ci-shared / test` check is green.
- [ ] **Step 3 (owner):** After merging, enable branch protection with the owner account:
  ```bash
  gh api -X PUT repos/BiemansBusinessSolutions/bbs_redjeplant/branches/main/protection --input - <<'EOF'
  {"required_status_checks":{"strict":true,"contexts":["test"]},
   "enforce_admins":false,
   "required_pull_request_reviews":{"required_approving_review_count":0},
   "restrictions":null,"allow_force_pushes":false,"allow_deletions":false}
  EOF
  ```
  Expected: `gh api repos/BiemansBusinessSolutions/bbs_redjeplant/branches/main/protection --jq .allow_force_pushes.enabled` → `false`. From now on, all work lands through PRs.
- [ ] **Step 4:** Update ARCHITECTURE.md §4 and tick the Phase 0–1 boxes in PLAN.md.
- [ ] **Step 5: Commit** — `ci: add shared contracts workflow; docs: update structure`
