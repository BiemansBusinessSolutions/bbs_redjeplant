# Red je plant — Architecture

> **Status:** design for approval · **Date:** 2026-12-15
> **Read first:** [Project charter](../PROJECT_CHARTER.md) (the *what* and *why*). This document is
> the *how*. Security is detailed in [SECURITY.md](SECURITY.md).
> Diagrams are [Mermaid](https://mermaid.js.org/) and render on GitHub.

---

## 1. Intent

Red je plant is a **mobile-first** plant-care product: a **native iPhone app**, which is the main product,
a **native Android app** in Google Play ([ADR 0016](../adr/0016-native-android-app.md)), plus a **full web app**
at redjeplant.nl. The web app serves desktop users and Android users outside Play, account and
subscription management, and launches before the store reviews are done. Both work fully
**offline and without an account**. An optional paid account adds **end-to-end encrypted sync**.

### 1.1 Goals
- Three first-class clients (SwiftUI, Kotlin/Compose and web) that **behave identically**, because they
  share specifications and data, not code.
- A security design that is **post-quantum resistant where it matters** (stored and synced user data)
  and built from **proven, standard primitives and libraries**.
- **Client-generated GUIDs** (UUIDs) for every entity, so offline creation and sync never collide.
- A repository layout that makes the shared parts obvious and enforces them with **conformance tests**.

### 1.2 Non-goals
- Sharing *code* between iOS, Android and web (no cross-compiling, no web view inside the native apps).
- Server-side processing of user content. The server stores ciphertext and handles accounts and billing.

### 1.3 Anti-goals (would be a failure even if it "works")
- The apps drift apart: different advice for the same plant, or one can't read the other's sync data.
- The server, a hosting provider or a database leak can read users' plants, notes or photos.
- Home-grown cryptography or a custom protocol where a standard one exists.
- Company registration details ending up in the repository (charter §3.5).

---

## 2. Approaches considered

| Approach | Trade-off | Decision |
|----------|-----------|----------|
| **A. Two native apps sharing specs and data** (SwiftUI + web) | Best native feel and App Store appeal; logic is written twice, so it must be kept in sync by specs and test vectors | ✅ **Chosen by the founder (2026-12-15)** |
| B. One web codebase + native shell (Capacitor) with Swift plugins | One codebase; less native feel, weaker App Store pitch | Rejected |
| C. Native iOS app; web is only a landing and account page | Least work; Android and desktop users get no app, and sync is worth less | Rejected: the web app stays a full, mobile-first app |

**Consequence of A:** everything that *can* be expressed as language-neutral data or a specification
lives once in `shared/` and is consumed by both apps. Logic that must be code (care engine,
crypto calls, sync client) is written twice **against the same conformance test vectors**, and CI
fails if either implementation disagrees.

---

## 3. System overview

```mermaid
flowchart LR
  subgraph Device["User device (free, no account)"]
    IOS["iPhone app<br/>SwiftUI"]
    WEB["Web app (PWA)<br/>Svelte + TypeScript"]
    PDB[("Plant DB<br/>SQLite, read-only")]
    UDB[("User DB<br/>SQLite, local")]
    ML["On-device models<br/>identification, symptoms,<br/>embeddings, OS language model"]
  end

  subgraph Edge["Cloudflare"]
    CF["DNS, TLS (hybrid post-quantum),<br/>CDN, WAF, rate limiting"]
  end

  subgraph Origin["Infomaniak (Apache + PHP + MariaDB)"]
    STATIC["Static files<br/>web app, plant DB releases, models"]
    API["PHP API<br/>auth, sync, billing"]
    DB[("MariaDB<br/>accounts, ciphertext, billing")]
    FILES[("Encrypted photo blobs")]
  end

  STRIPE["Stripe"]
  APPLE["App Store Server API"]

  IOS --- PDB & UDB & ML
  WEB --- PDB & UDB & ML
  IOS -- HTTPS --> CF
  WEB -- HTTPS --> CF
  CF --> STATIC
  CF --> API
  API --> DB
  API --> FILES
  API --> STRIPE
  API --> APPLE
```

**Key points**
- Everything personal is processed **on the device**. The server never sees plaintext user data.
- The web app, plant DB releases and ML models are **static files** served from Infomaniak and cached by Cloudflare.
- The PHP API is small: accounts (passkeys/e-mail), encrypted
  sync storage, and billing webhooks.

---

## 4. Repository structure

A single monorepo. `shared/` is the single source of truth for everything both apps must agree on.

```
bbs_redjeplant/
├── AGENTS.md                     # rules for agents (read first)
├── README.md
├── LICENSE                       # PolyForm Noncommercial 1.0.0
├── docs/
│   ├── PROJECT_CHARTER.md        # what & why
│   ├── PLAN.md                   # step-by-step execution plan (phases)
│   ├── architecture/
│   │   ├── ARCHITECTURE.md       # this document
│   │   └── SECURITY.md           # threat model, crypto, post-quantum posture
│   └── adr/                      # Architecture Decision Records (0001-*.md, …)
│
├── shared/                       # LANGUAGE-NEUTRAL CONTRACTS (single source of truth)
│   ├── ids/                      # UUID rules + namespace UUIDs (SPEC.md)
│   ├── plant-db/                 # plant DB schema.sql + JSON schema of source records
│   ├── user-db/                  # user DB migrations: 0001_init.sql, 0002_….sql
│   ├── care-rules/               # rules/*.json (JsonLogic) + rules.schema.json
│   ├── crypto/                   # SPEC.md (key hierarchy, formats)
│   ├── sync/                     # SPEC.md (protocol, record envelope, conflict rules)
│   ├── api/                      # openapi.yaml (server API contract)
│   ├── design-tokens/            # tokens.json (colours, spacing, type, radii)
│   ├── i18n/                     # domain vocabulary keys (symptoms, care actions) nl/en/fr/de
│   └── conformance/              # TEST VECTORS both apps must pass
│       ├── care-engine/          #   input (profile + log + symptoms) → expected advice
│       ├── crypto/               #   key derivation, encrypt/decrypt, wrap/unwrap
│       ├── sync/                 #   envelope encode/decode, conflict resolution
│       ├── ids/                  #   UUIDv5 species IDs, UUIDv7 format checks
│       └── embeddings/           #   query text → reference vector (tolerance)
│
├── apps/
│   ├── ios/                      # Xcode project (SwiftUI, Swift 6), Swift packages:
│   │   ├── RedJePlant/           #   app target (UI)
│   │   └── Packages/             #   RJPCore (care engine), RJPData (GRDB), RJPCrypto, RJPSync, RJPML
│   ├── web/                      # Svelte 5 + SvelteKit (static adapter) + TypeScript, PWA
│   │   └── src/lib/              #   core/ (care engine), data/ (SQLite WASM), crypto/, sync/, ml/
│   └── android/                  # Kotlin + Jetpack Compose app for Google Play (ADR 0016):
│                                 #   core/ (JVM: IDs, care engine, plant DB, user DB), app/ (UI)
│
├── server/                       # PHP 8.3+, Slim 4, PSR-12
│   ├── public/index.php          # front controller (only public PHP file)
│   ├── src/                      # Http/, Domain/, Infrastructure/
│   ├── migrations/               # MariaDB migrations
│   ├── config/                   # *.example.php committed; real config is UNTRACKED on the server
│   └── tests/
│
├── data/                         # plant data pipeline (Python 3.12)
│   ├── sources/                  # source adapters: wikidata, gbif, wikipedia, curated
│   ├── curated/                  # hand-written care profiles (YAML, reviewed via PRs)
│   ├── build/                    # normalise → validate → plant.db + FTS5 + embeddings
│   └── tests/
│
├── ml/                           # model training/export (Python): ONNX (web) + Core ML (iOS)
│
├── packages/
│   └── care-engine/              # TypeScript REFERENCE care engine (facts + JsonLogic rules);
│                                 # proves the conformance vectors; imported by apps/web
│
├── tools/
│   └── shared-check/             # CI tests for everything in shared/ (IDs, schemas, rules, i18n,
│                                 # tokens build); later: OpenAPI → TS/Swift client generators
└── .github/
    ├── workflows/                # ci-web, ci-ios (macOS), ci-android, ci-server, ci-shared, data-release, deploy
    ├── ISSUE_TEMPLATE/
    └── dependabot.yml
```

Large build outputs (plant DB files, ML models) are **not committed**. They are published as
versioned **GitHub Release assets** and deployed to Infomaniak under `/releases/plant-db/<version>/`
and `/releases/models/<name>/<version>/`.

---

## 5. What is shared, and how

```mermaid
flowchart TB
  subgraph shared["shared/ (single source of truth)"]
    S1["user-db migrations (.sql)"]
    S2["plant-db schema + built plant.db"]
    S3["care rules (JsonLogic JSON)"]
    S4["crypto + sync SPEC"]
    S5["openapi.yaml"]
    S6["design tokens"]
    S7["i18n domain keys"]
    CV["conformance test vectors"]
  end

  subgraph ios["apps/ios (Swift)"]
    I1["GRDB runs the same .sql migrations"]
    I2["Care engine (Swift)"]
    I3["Crypto + sync (swift-sodium)"]
    I4["API client (swift-openapi-generator)"]
    I5["Colours/typography (generated)"]
  end

  subgraph web["apps/web (TypeScript)"]
    W1["SQLite WASM runs the same .sql migrations"]
    W2["Care engine (TS)"]
    W3["Crypto + sync (libsodium.js)"]
    W4["API client (openapi-typescript)"]
    W5["CSS variables (generated)"]
  end

  S1 --> I1 & W1
  S2 --> I1 & W1
  S3 --> I2 & W2
  S4 --> I3 & W3
  S5 --> I4 & W4
  S6 --> I5 & W5
  CV -. "CI: both must pass" .-> I2 & W2 & I3 & W3
```

| Shared artefact | Format | Consumed by iOS | Consumed by web | How agreement is enforced |
|-----------------|--------|-----------------|-----------------|---------------------------|
| **Plant DB** | One built SQLite file + `manifest.json` | GRDB (read-only) | [SQLite WASM](https://sqlite.org/wasm) + OPFS | Same file, same SHA-384 |
| **User DB schema** | Plain `.sql` migration files | GRDB migrator | SQLite WASM migrator | Both run identical files; schema hash check in CI |
| **Care rules** | Declarative JSON using [JsonLogic](https://jsonlogic.com/) conditions + outcome keys, evaluated over a shared, precomputed **facts** object | A small in-house evaluator for the JsonLogic subset we use. The existing Swift library is little maintained (last change May 2024) | [json-logic-js](https://github.com/jwadhams/json-logic-js) | Both evaluators pass the [official JsonLogic test suite](https://jsonlogic.com/tests.json) for that subset, plus the `conformance/care-engine` vectors |
| **Crypto + sync** | Written spec + vectors | [swift-sodium](https://github.com/jedisct1/swift-sodium) (libsodium) | [libsodium.js](https://github.com/jedisct1/libsodium.js) (sumo build) | `conformance/crypto`, `conformance/sync` vectors, plus a cross-client round-trip test |
| **Server API** | [OpenAPI 3.1](https://spec.openapis.org/oas/v3.1.0) | [swift-openapi-generator](https://github.com/apple/swift-openapi-generator) | [openapi-typescript](https://openapi-ts.dev/) | Generated clients; server contract tests |
| **Design tokens** | `tokens.json` | Generated Swift colours/fonts | Generated CSS custom properties | [Style Dictionary](https://styledictionary.com/) build |
| **Domain vocabulary** | i18n keys (nl/en/fr/de) for symptoms, actions, care terms | Generated String Catalog | Generated TS dictionary | Key-coverage check in CI |
| **ML models** | One training source → ONNX + Core ML exports | Core ML | [ONNX Runtime Web](https://onnxruntime.ai/docs/tutorials/web/) | `conformance/embeddings` (cosine ≥ 0.99 to reference) and a shared identification eval set |

Both apps use the **same libsodium library** underneath for crypto, which removes a whole class of
interoperability bugs. UI strings that are specific to one platform stay in that app.

---

## 6. Identifiers (GUIDs)

Per the founder's preference, **every entity has a UUID**; there are no auto-increment IDs in APIs or sync.

| Kind | UUID version | Why | Spec |
|------|--------------|-----|------|
| User data (plants, care events, photos, observations), accounts, sessions, sync records | **UUIDv7** | Generated on the device (works offline); time-ordered, so database indexes stay efficient | [RFC 9562 §5.7](https://www.rfc-editor.org/rfc/rfc9562#section-5.7) |
| Plant species and other plant-DB entities | **UUIDv5** (name-based, SHA-1) from a fixed project namespace + stable source key, e.g. `wikidata:Q12345` | **Deterministic**: the same species gets the same ID in every DB rebuild, so users' plants never lose their species link | [RFC 9562 §5.5](https://www.rfc-editor.org/rfc/rfc9562#section-5.5) |
| Secrets (session tokens, e-mail codes, recovery keys) | **Not UUIDs**: 256-bit random values | UUIDs are identifiers, not secrets | — |

- Storage: `TEXT` (canonical lowercase, 36 chars) in local SQLite for readability and JSON export;
  `BINARY(16)` in MariaDB.
- A UUIDv7 reveals its creation time. That's acceptable for record IDs; the server only sees them
  next to ciphertext.
- Taxonomic merges and renames are handled by a `species_alias` table that maps old IDs to the
  current one. IDs are never reused.

---

## 7. Data model

### 7.1 Plant DB (read-only, shipped, versioned)

```mermaid
erDiagram
  SPECIES ||--o{ SPECIES_NAME : "has names"
  SPECIES ||--|| CARE_PROFILE : "has"
  SPECIES ||--o{ SPECIES_ALIAS : "replaces"
  SPECIES ||--o{ SPECIES_IMAGE : "reference photos"
  SPECIES ||--o{ SPECIES_EMBEDDING : "search vectors"
  SPECIES {
    uuid id "UUIDv5"
    text scientific_name
    text family
    text wikidata_qid
    text gbif_key
  }
  SPECIES_NAME {
    uuid species_id
    text lang "nl | en | la"
    text name
    bool is_primary
  }
  CARE_PROFILE {
    uuid species_id
    text water_need "low | medium | high"
    text soil_moisture "dry_between | slightly_moist | moist"
    text light "full_sun | bright_indirect | partial_shade | shade"
    int temp_min_c
    int temp_max_c
    text humidity
    int repot_interval_months
    text toxicity_pets
    text source_ids "provenance"
  }
```

Plus `fts_species` (an [FTS5](https://sqlite.org/fts5.html) virtual table over all names and
synonyms, trigram tokenizer for typos), `provenance` (source, licence, retrieved date per record)
and `db_meta` (version, build date).

**Delivery:** v1 ships the **whole** plant DB file per release, which is simple and verifiable.
Target: ≤ 25 MB compressed, including embeddings (≈ 1.5 KB per row as float32, or ≈ 0.4 KB as int8).
The iOS app bundles the current DB, so it works on first launch; both apps download newer releases
themselves (Android: [ADR 0021](../adr/0021-plant-data-updates-on-android.md)). Incremental deltas are only added if releases grow past that budget.

**Reference photos** ([ADR 0014](../adr/0014-reference-photos.md)) are not stored in the plant DB. `species_image`
holds their paths, size, licence and attribution. The files themselves are WebP (a 320 px square thumbnail and a
detail image of at most 1024 px) from open-licensed iNaturalist photos. They are published with each data
release as `plant-images.tar` plus `images.json` (SHA-384 per file, pinned by the signed manifest), verified at
deploy, and served from `/data/plant-images/` as immutable files. They are never hotlinked, so no third party
sees what users look at. Thumbnails of all plants come with the app. Detail images load when shown and are then kept
on the device; optional photo packs (houseplants, garden) download them in one go for offline use ([ADR 0017](../adr/0017-on-device-identification-only.md)).

**Recognition vectors:** `species_embedding` also holds one 768-dimensional vector per species for the identification
model (1.5 KB each as fp16), for all plants. The model file is a separate release asset, pinned by the signed manifest.

**Semantic search** uses 384-dimensional embeddings stored as BLOBs. The multilingual query-embedding
model (e.g. multilingual-e5-small) is about 120 MB even quantised, which is too large for the web
budget. So: **iOS** bundles it (Core ML) or downloads it once. On the **web**, semantic search is an
optional download the user agrees to. Without it, search uses FTS5 plus a symptom/synonym vocabulary
from `shared/i18n`, which already covers phrases like "gele bladeren" ("yellow leaves").
The final model choice is made in the ML phase (charter D5). With thousands to tens of
thousands of rows, a **brute-force cosine search** (vDSP/Accelerate on iOS, a `Float32Array` loop on
the web) takes a few milliseconds. That is simpler and better proven than a vector extension, which iOS's
system SQLite can't load anyway. Results are merged with FTS5 results by
[reciprocal rank fusion](https://plg.uwaterloo.ca/~gvcormac/cormacksigir09-rrf.pdf).

### 7.2 User DB (local, synced optionally)

| Table | Key fields |
|-------|------------|
| `plant` | `id` (v7), `species_id` (v5), `nickname`, `location`, `light_at_location`, `acquired_on`; chosen by the user: `pot_colour`, `pot_shape`, `pot_decoration`, `pot_diameter_cm`, `height_cm`, `drawing`, `water_interval_days`; `rhythm_since` |
| `care_event` | `id`, `plant_id`, `type` (`watered`, `soil_wet`, `fertilised`, `repotted`, `moved`, `pruned`, `pest_treated`, `note`), `occurred_at`, `note` |
| `observation` | `id`, `plant_id`, `symptoms` (JSON array of vocabulary keys), `source` (`user`/`photo`), `photo_id`, `occurred_at`; for a plant check also `answers`, `result`, `causes`, `outcome` |
| `photo` | `id`, `plant_id`, `width`, `height`, `cutout` (which part is the plant), `blob_key` (sync only) |
| `photo_file` | `photo_id`, `jpeg`: the picture, made smaller and without camera metadata. Device-local; sync sends it as an encrypted blob |
| `reminder` | `id`, `plant_id`, `kind`, `interval_days`, `next_due_at` |
| `setting` | `key`, `value` (e.g. downloaded photo packs) |
| `sync_meta` | `record_id`, `server_version`, `dirty`, `hlc` |

Every syncable row carries `created_at`, `updated_at`, `deleted_at` (tombstone) and `hlc` (a hybrid
logical clock for conflict resolution; see [sync spec §9](#9-sync)).

### 7.3 Server DB (MariaDB)

`account`, `passkey_credential`, `session`, `email_code`, `key_bundle`, `sync_record`, `blob`,
`subscription`. All IDs are `BINARY(16)` UUIDs. Details are in [SECURITY.md](SECURITY.md) §6.

---

## 8. Key flows

### 8.1 Add a plant by photo

```mermaid
sequenceDiagram
  actor U as User
  participant App as App
  participant Local as On-device model
  participant DB as Plant DB (on device)

  U->>App: Take photo
  App->>Local: Photo
  Local->>DB: Compare with the vector of every plant
  DB-->>App: Top-N + confidence
  alt Confident
    App-->>U: Suggest top match, confirm
  else Unsure
    App-->>U: List of likely plants, or "none of these"
    U->>App: Pick one, search, or add under an own name
  end
  App->>App: Save plant + photo in local DB
```

There is no online recognition service ([ADR 0017](../adr/0017-on-device-identification-only.md)).

### 8.2 Care advice

```mermaid
flowchart LR
  P["Care profile<br/>(plant DB)"] --> E
  L["Care log<br/>(user DB)"] --> E
  S["Symptoms<br/>(user input + photo classifier)"] --> E
  X["Context<br/>(season, location light)"] --> E
  E["Care engine<br/>(shared JsonLogic rules)"] --> R["Ranked causes + actions<br/>(i18n keys)"]
  R --> T["Template text<br/>(always available)"]
  R --> G["OS language model, if present<br/>(Foundation Models / Chrome Prompt API)"]
  G --> A["Personal advice in Dutch"]
  T --> A
```

The care engine is **deterministic** and covered by conformance vectors. The language model only
rephrases and personalises its output; it never invents care facts (charter §7.3).

**Facts, not date logic, in rules.** JsonLogic has no date arithmetic. Each app therefore first
computes a **facts object** defined in `shared/care-rules/facts.schema.json`, for example
`days_since_watered`, `days_since_repotted`, `season`, `water_need`, `soil_moisture_pref` and `symptoms[]`.
The rules only compare facts. How each fact is computed is specified once, and covered by
conformance vectors with fixed "today" dates and time zones.

---

## 9. Sync

Sync is opt-in and paid. Full details are in `shared/sync/SPEC.md` (to be written in Phase 1); the design is:

- **Unit of sync:** one encrypted **record** per row (`plant`, `care_event`, …). Photos are separate encrypted **blobs**.
- **Envelope:** `{ id (UUIDv7), version, ciphertext }`. The record type, timestamps and content are
  *inside* the ciphertext. The server sees only IDs, sizes, versions and its own sequence numbers.
- **Protocol:** a per-account, server-assigned, monotonically increasing **change sequence**.
  - `pull(since=seq)` returns all records changed after `seq`.
  - `push([{id, base_version, ciphertext}])` uses **optimistic concurrency**: the server accepts a
    record only if `base_version` matches the stored version, and otherwise returns the current one.
- **Conflict resolution (client-side):** last-writer-wins per record by **hybrid logical clock**
  ([Kulkarni et al., 2014](https://cse.buffalo.edu/tech-reports/2014-04.pdf)), then device ID as a
  tie-breaker. Care events are append-mostly, so real conflicts are rare.
- **Deletes:** tombstones are kept for 90 days.
- **Devices offline for longer than 90 days:** if a device's `since` cursor is older than the oldest
  retained tombstone, the server answers `410 Gone`. The device then does a **full re-sync**: it
  pulls everything, drops local records the server no longer has (unless they were created or changed
  locally after the last sync), and pushes its own changes. This prevents deleted records from coming back.

```mermaid
sequenceDiagram
  participant A as Device A
  participant S as Sync API
  participant B as Device B
  A->>A: Encrypt changed rows (XChaCha20-Poly1305)
  A->>S: push(records, base_version)
  S-->>A: accepted (new versions, seq) / conflicts
  B->>S: pull(since = last_seq)
  S-->>B: changed records (ciphertext)
  B->>B: Decrypt, resolve by HLC, apply to local DB
```

---

## 10. Technology choices

| Area | Choice | Why (proven) |
|------|--------|--------------|
| iOS | Swift 6, SwiftUI, **minimum iOS 26** | Needed for Foundation Models, CryptoKit ML-DSA/ML-KEM, and current SwiftUI |
| iOS storage | [GRDB.swift](https://github.com/groue/GRDB.swift) (SQLite, FTS5) | Mature; runs the shared `.sql` migrations as-is |
| iOS ML | [Core ML](https://developer.apple.com/documentation/coreml) + [Vision](https://developer.apple.com/documentation/vision); [Foundation Models](https://developer.apple.com/documentation/foundationmodels) | Native, on-device |
| Android | Kotlin, [Jetpack Compose](https://developer.android.com/compose) + Material 3, **minimum Android 10 (API 29)** | Native app for Google Play ([ADR 0016](../adr/0016-native-android-app.md)) |
| Android storage | [Bundled SQLite driver](https://developer.android.com/kotlin/multiplatform/sqlite) (`androidx.sqlite:sqlite-bundled`) | Same SQLite (STRICT, FTS5 trigram) on every Android version; runs the shared `.sql` migrations as-is |
| Android ML | [ONNX Runtime](https://onnxruntime.ai/docs/tutorials/mobile/) 1.23 | Runs the same model file as the web app ([ADR 0018](../adr/0018-onnx-runtime-on-android.md)) |
| Web | [Svelte 5 + SvelteKit static adapter](https://svelte.dev/docs/kit/adapter-static), TypeScript, Vite | Small bundles, static output served by Apache |
| Web storage | [SQLite WASM](https://sqlite.org/wasm) with [OPFS persistence](https://sqlite.org/wasm/doc/trunk/persistence.md) | Same SQL engine and schema as iOS |
| Web ML | [ONNX Runtime Web](https://onnxruntime.ai/docs/tutorials/web/) (WebGPU, WASM fallback) | Runs the same exported models |
| Crypto (all) | [libsodium](https://doc.libsodium.org/) (+ CryptoKit for ML-DSA on iOS, Bouncy Castle on Android) | Audited, widely used, one implementation everywhere |
| Server | PHP 8.3+, [Slim 4](https://www.slimframework.com/docs/v4/), Composer, PSR-12, PHPStan | Small, standard, runs on Infomaniak shared hosting |
| Server DB | MariaDB (Infomaniak) | Provided by the host |
| Passkeys (server) | [webauthn-framework](https://github.com/web-auth/webauthn-framework) | Maintained, spec-complete PHP library |
| Payments | [Stripe Billing](https://docs.stripe.com/billing) (web, iDEAL + cards; Checkout and the customer portal), [StoreKit 2](https://developer.apple.com/documentation/storekit/in-app-purchase) + [App Store Server API](https://developer.apple.com/documentation/appstoreserverapi) (iOS), [Play Billing Library](https://developer.android.com/google/play/billing) + Google Play Developer API (Android) | Required/standard in NL, on iOS and in Google Play |
| Data pipeline + ML | Python 3.12, [coremltools](https://apple.github.io/coremltools/docs-guides/), ONNX | Standard data/ML tooling; coremltools is Python-only |
| CI/CD | GitHub Actions (macOS runners for iOS) | Free for public repos |

---

## 11. Deployment

```mermaid
flowchart LR
  DEV["Developer / agent"] -- "PR" --> GH["GitHub<br/>BiemansBusinessSolutions/bbs_redjeplant"]
  GH -- "CI: tests + conformance" --> GH
  GH -- "data-release workflow" --> REL["GitHub Release<br/>plant.db, manifest, signature, models"]
  GH -- "deploy workflow: build + attest" --> SITE["GitHub Release<br/>site-&lt;sha&gt;.tar.gz"]
  GH -- "POST /deploy-hook<br/>OIDC token + archive sha256" --> INF["Infomaniak<br/>deploy-hook.php"]
  INF -- "pulls + verifies" --> SITE
  INF --> CUR["releases/&lt;sha&gt;<br/>current → symlink"]
  CUR --> CF["Cloudflare cache"]
  MAC["Owner's Mac / Xcode Cloud"] -- "archive + upload" --> ASC["App Store Connect"]
```

- **Web + API: the server pulls.** Design: [deploy pipeline](../superpowers/specs/2026-12-15-deploy-pipeline-design.md).
  1. On every push to `main`, the `deploy` workflow tests and builds a reproducible `site-<sha>.tar.gz`, signs a
     build-provenance attestation, and publishes it as a GitHub Release.
  2. It then calls `POST https://redjeplant.nl/deploy-hook` with a short-lived **GitHub OIDC token** and the
     archive's sha256. **GitHub holds no credential for the server.**
  3. The hook (PHP, no `exec`) checks the token's signature and claims: repository id, `main`, environment
     `production`, `deploy.yml`, and that the token is not replayed. It takes the commit to deploy from the token
     only, downloads that release from GitHub, and checks it against the digest.
  4. It unpacks the archive with a strict ustar reader (`public/`, `src/`, `REVISION` only; no links, no `..`)
     into `releases/<sha>/`, then switches the relative `current` symlink atomically. The last 5 releases stay on
     the server for rollback (`scripts/rollback.sh`).
  5. The site archive includes the newest plant-db release (database and photos), so a new data release goes live
     with the **next push to `main`**. A release is immutable and the hook installs each commit once, so re-running
     the workflow for a commit that already has a release cannot ship new data; it fails if the rebuild differs.
- **Document root:** `~/sites/redjeplant.nl` is a real folder. It holds only the stable deployer (`deploy-hook.php`,
  `.deploy/`) and a root `.htaccess` that serves everything from `current/public/`. Releases never change the deployer.
- **Caching:** hashed assets are `immutable` for a year; HTML, `sw.js` and the manifest are `no-cache`. So no Cloudflare
  purge token is needed.
- **Server secrets** (database credentials, Stripe secret key and webhook signing secret, Apple keys, legal details)
  live in **untracked config files on the server**, never in GitHub Actions artifacts.
  Following the hosting account's existing convention, that is `~/sites/redjeplant.env`, outside
  the document root `~/sites/redjeplant.nl`. Artifacts of
  a public repository can be downloaded by anyone.
- **Legal details** for the web footer and the About part of the mobile apps are served at runtime by
  `GET /v1/legal` from that untracked config, and cached by the apps (charter §3.5).
- **iOS:** archived and uploaded from the owner's Mac or Xcode Cloud; signing keys never enter the repo.

---

## 12. Decision log

| # | Decision | Date |
|---|----------|------|
| 1 | Two native clients (SwiftUI + web), sharing specs and data, not code | 2026-12-15 |
| 2 | Web app is a full, mobile-first app (not a landing page) | 2026-12-15 |
| 3 | UUIDv7 for user data, UUIDv5 for plant-DB entities, random 256-bit values for secrets | 2026-12-15 (proposal) |
| 4 | libsodium on all platforms; symmetric-only encryption for user data (post-quantum resistant) | 2026-12-15 (proposal) |
| 5 | Care rules as JsonLogic data over a shared facts object, with shared conformance vectors; in-house Swift evaluator | 2026-12-15 (proposal) |
| 6 | Svelte 5/SvelteKit (web), Slim 4 (server), GRDB (iOS), Python (pipeline/ML) | 2026-12-15 (proposal) |
| 7 | Minimum iOS 26 | 2026-12-15 (proposal) |
| 8 | Launch content: 200–300 most common NL/BE houseplants and garden plants. Care profiles are compiled from the consensus of public sources, with a confidence level, conservative toxicity and an independent automated check in CI. **No per-plant owner review** (charter §8.4, revised 2026-12-15). Corrections come in through user reports | 2026-12-15 |
| 9 | Release 1 = iOS app + web app (+ the Google Play app, added 2026-12-16), all free and local-only. Release 1.1 = paid account with E2E sync. The web app may go live a few weeks before the App Store release | 2026-12-15 |
| 10 | One subscription works on all platforms, whether bought via Stripe (Mollie until 2026-12-16), Apple or Google Play (the iOS app always offers In-App Purchase, per [App Review §3.1.3(b)](https://developer.apple.com/app-store/review/guidelines/#multiplatform-services)). When it ends, device data is untouched; server ciphertext is kept 90 days with reminder e-mails, then deleted. Photos are downscaled before sync; fair-use limit about 2 GB per account | 2026-12-15 |
| 11 | **No scraping** of third-party plant sites (database right, terms of service, competitors). Care data comes from open sources (Wikidata, Wikipedia as facts only, USDA PLANTS, GBIF); other sites are used only for manual spot-checks during review. Goal: minimal legal exposure | 2026-12-15 |
| 12 | **Pull-based deploys:** GitHub builds an immutable, attested release per commit; the site pulls it after verifying a GitHub OIDC token and the archive digest, and switches a `current` symlink. No server credential or deploy secret in GitHub ([design](../superpowers/specs/2026-12-15-deploy-pipeline-design.md)) | 2026-12-15 |
| 13 | ~~Google Play app = the PWA as a Trusted Web Activity~~ ([ADR 0013](../adr/0013-android-trusted-web-activity.md)), superseded by 15 | 2026-12-16 |
| 14 | **Reference photos:** open-licensed (CC0/CC BY/CC BY-SA) iNaturalist photos, ranked for a garden-centre look, self-hosted as WebP with attribution ([ADR 0014](../adr/0014-reference-photos.md)) | 2026-12-16 |
| 15 | **Native Android app** (Kotlin, Jetpack Compose, bundled SQLite, Kotlin care engine against the shared vectors, Play Billing Library in 1.1) replaces the TWA in Google Play ([ADR 0016](../adr/0016-native-android-app.md)) | 2026-12-21 |
| 16 | **Identification only on the device**, without Pl@ntNet; recognition data for all plants ships to everyone; optional photo packs for offline use; about 130 garden plants added ([ADR 0017](../adr/0017-on-device-identification-only.md)) | 2026-12-22 |

Each decision becomes a short ADR in `docs/adr/` during Phase 0.

---

## 13. Left to the builder

- Exact UI layouts and component structure within each app (follow charter §10 and the design tokens).
- Internal module boundaries inside `server/src` and the Swift packages, within the structure above.
- Choice of test frameworks (XCTest/Swift Testing, Vitest, PHPUnit, pytest are the defaults).
- Exact retention periods beyond those stated (tombstones 90 days, logs in SECURITY.md).
