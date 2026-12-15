# Plant Data v1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** A signed, reproducible `plant.db` with ≥ 200 plants that are relevant to Dutch households. Care profiles are compiled from public-source consensus and pass an independent automated check.

**Architecture:**
- **Data:** one human-readable TSV row per plant in `data/curated/plants.tsv` (one line of diff per change).
- **Enrichment:** `data/pipeline/enrich.py` resolves every scientific name against Wikidata (CC0) and GBIF, and caches the answers with retrieval dates in `data/sources/` so builds are offline and reproducible.
- **Validation:** `validate.py` checks the schema and runs the independent rule check against `data/rules/*.toml` (well-established botanical and toxicological facts).
- **Build:** `build.py` writes `plant.db` (the shared schema, FTS5 trigram, UUIDv5 ids) and `manifest.json` (SHA-384).
- **Signing:** `sign.sh` signs the manifest with ML-DSA-65 (OpenSSL ≥ 3.5) in the `data-release` workflow.

**Tech Stack:** Python ≥ 3.12, stdlib only (`csv`, `tomllib`, `sqlite3`, `uuid`, `urllib`, `unittest`); OpenSSL 3.5; GitHub Actions.

**Spec:**
- Charter §8.3/§8.4 (revised 2026-12-15).
- ARCHITECTURE.md §7.1 and decisions 8 and 11.
- `shared/plant-db/`, `shared/ids/SPEC.md`.
- SECURITY.md §8 (signing key = environment secret of `data-release`, owner as required reviewer).

## Global Constraints

- Open sources only, no scraping (decision 11). Popularity signals (news articles, store pages, forums) are read by hand, only to pick *which* plants; nothing is copied.
- Care facts are project content under CC BY-NC-SA 4.0. Every fact gets a `provenance` row: `source = redjeplant-consensus`, or `wikidata` (CC0), or `gbif` (CC BY 4.0).
- Toxicity is `none` only when it is well established. A genus listed in `data/rules/toxicity.toml` as toxic or mild can never be `none`.
- IDs: `uuidv5(897fbd33-025e-4924-985e-01cd29f47153, "wikidata:<QID>")`, falling back to `gbif:<key>`. The pipeline must reproduce `shared/conformance/ids/uuidv5.json`.
- Builds are reproducible: the same inputs give the same `plant.db` bytes. `built_at` is taken from `data_version`, not from the clock.
- Size ≤ 25 MB compressed.
- No new runtime dependencies.

## Review Focus

1. A plant whose genus is known to be toxic being marked `none`. The rule check must fail.
2. A scientific name that Wikidata resolves to the wrong taxon (homonyms, e.g. a genus vs. an animal). The match must require `P31 = taxon` and a matching `P225`.
3. A non-reproducible build caused by ordering or time. Two builds must give the same SHA-384.
4. Dutch names with diacritics (e.g. `Pannenkoekplant`, `Moederplant`) being unsearchable. Accent-stripped FTS variants are required.
5. The release workflow running without approval, or exposing the key to other steps.

---

### Task 1: Schema additions and the Python ID helper
- `shared/plant-db/schema.sql` gets new `care_profile` columns:
  - `category` (`indoor|outdoor|both`);
  - `hardiness` (`hardy|half_hardy|tender`, for a Dutch winter outdoors);
  - `difficulty` (`easy|medium|hard`);
  - `confidence` (`high|medium|low`);
  - `fertilize_weeks` (INTEGER NULL, the interval in the growing season).

  The README documents them. The existing shared-check tests must stay green.
- `data/pipeline/ids.py`: `species_id(source_key: str) -> str`. Test: `data/tests/test_ids.py` reproduces `uuidv5.json`.

### Task 2: Curated format, loader and validator
- `data/curated/plants.tsv` has the header: `scientific_name family category name_nl name_en water_need soil_moisture light temp_min_c temp_max_c humidity repot_interval_months fertilize_weeks toxicity_pets toxicity_children hardiness difficulty confidence`. Name fields separated by `|` (the first is primary).
- `data/pipeline/curated.py`: `load(path) -> list[Plant]` (a frozen dataclass), with strict enum and range checks. Errors carry the line number.
- `data/rules/toxicity.toml` (genus → level, source note) and `data/rules/care.toml` (family/genus → constraints, e.g. `Cactaceae: water_need=low, soil_moisture=dry_between`).
- `data/pipeline/validate.py`:
  - `check(plants, rules) -> list[str]`;
  - extra checks: duplicate names, `temp_min_c < temp_max_c`, indoor-only plants with `hardiness = hardy` are flagged, and `confidence = low` is capped at 15% of the plants.
- Tests: a toxic genus marked `none` fails; cactus with `water_need = high` fails; a duplicate scientific name fails; a valid sample passes.

### Task 3: Enrichment with a committed cache
- `data/pipeline/enrich.py`:
  - a Wikidata SPARQL query in batches of 50: `?t wdt:P225 ?name; wdt:P31 wd:Q16521` → QID, nl/en labels;
  - GBIF `species/match?strict=true&name=` → `usageKey`, `status`, `family`.
- It writes `data/sources/wikidata.json` and `data/sources/gbif.json`, with `retrieved_on` and the licence.
- A run with no changes doesn't modify the files (stable sort).
- An unresolved name is reported; the build then uses `gbif:` or fails.

### Task 4: Build, manifest, reproducibility
- `data/pipeline/build.py <out_dir> --data-version YYYY.MM.DD`:
  - creates the DB from `shared/plant-db/schema.sql`;
  - inserts species, names (`nl`, `en`, `la`; curated first, Wikidata labels as extras), care profiles and provenance;
  - fills FTS with plain plus accent-stripped names;
  - writes `db_meta` and runs `VACUUM`.
- `manifest.json`: `{schema_version, data_version, species_count, file, size, sha384}`.
- Tests: two builds give identical SHA-384; FTS finds `gatenplant`, `monstera` and the accent-stripped form; every species has nl, en and la names.

### Task 5: Signing and workflows
- `data/pipeline/sign.sh` / `verify.sh`: ML-DSA-65 over `manifest.json` with `openssl pkeyutl -sign -rawin`.
- The public key goes in `shared/plant-db/keys/plant-db-mldsa65.pub.pem`. The private key is generated once, stored as the environment secret `PLANT_DB_SIGNING_KEY`, and a copy goes to the owner for the password manager.
- `.github/workflows/ci-data.yml` (PR + main): unit tests, validation, build twice + compare.
- `.github/workflows/data-release.yml` (manual dispatch, environment `data-release` with the owner as required reviewer, `main` only):
  - builds, signs in one step that alone receives the key, and verifies with the public key;
  - publishes the release `plant-db-<data_version>` with `plant.db`, `manifest.json` and `manifest.sig`;
  - adds a provenance attestation.

### Task 6: The data
- About 250 plants for Dutch households:
  - houseplants: foliage, flowering, succulents/cacti, palms, ferns, orchids;
  - balcony/garden: shrubs, perennials, bedding plants, climbers, hedging, herbs, potted fruit.
- Batches of about 50, each validated and built.
- Spot-check toxicity claims of `none` against public lists (e.g. ASPCA). Facts only.

### Task 7 (best effort): CryptoKit interop
- On a macOS runner, a Swift script verifies `manifest.sig` with CryptoKit's ML-DSA-65. If no runner with the macOS 26 SDK is available, defer it to Phase 4 with a note.
