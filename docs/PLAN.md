# Red je plant — Execution Plan (roadmap)

> **Status:** approved design → execution · **Date:** 2026-12-15
> **Inputs:** [Charter](PROJECT_CHARTER.md) · [Architecture](architecture/ARCHITECTURE.md) · [Security](architecture/SECURITY.md)
>
> This roadmap orders the work into **phases**. Each phase gets its own **detailed implementation
> plan** in `docs/superpowers/plans/` (task-by-task, test-first) when it starts, so it builds on what
> actually exists by then. Tick a phase off only when every "Done when" line is true.

```mermaid
flowchart LR
  P0["0 Foundations"] --> P1["1 Shared contracts"]
  P1 --> P2["2 Plant data v1"]
  P1 --> P3["3 Web app MVP"]
  P1 --> P4["4 iOS app MVP"]
  P2 --> P3 & P4
  P2 --> P2B["2B Reference photos"]
  P2B --> P3 & P4 & P5
  P1 --> P3B["3B Android app"]
  P2 --> P3B
  P3 & P4 --> P5["5 Identification"]
  P3B --> P5
  P3B --> P7
  P5 --> P6["6 Advice + search intelligence"]
  P6 --> P7["7 Launch release 1<br/>(free, local-only)"]
  P7 --> P8["8 Release 1.1<br/>E2E sync + billing"]
```

Phases 3, 3B and 4 can run in parallel once Phases 1 and 2 are done. The web app may launch a few weeks
before the iOS app (decision 9).

---

## Phase 0 — Foundations
**Detailed plan:** [2026-12-15-phase-0-1-foundations-and-shared-contracts.md](superpowers/plans/2026-12-15-phase-0-1-foundations-and-shared-contracts.md)

- Repository hygiene: `.gitattributes` (LF), `.editorconfig`, `.gitignore`, pnpm workspace, Node 24 / Python 3.12 pins.
- Community files: `CONTRIBUTING.md` (CLA note), `SECURITY.md` policy (private vulnerability reporting), issue templates (bug, plant-data correction).
- CI skeleton, Dependabot, branch protection on `main`, secret scanning + push protection.
- ADRs `docs/adr/0001–0011` from the architecture decision log.
- **Infrastructure verification** (owner + agent): Cloudflare PQ key exchange, Infomaniak PHP/extensions/MariaDB/SSH/symlinks, origin TLS.

**Done when:** CI runs green on a PR; branch protection is active; the infrastructure results are recorded in SECURITY.md §10.

**Status (2026-12-15):** ✅ done. Repo files, ADRs, CI, edge PQ, the browser trace and the Infomaniak checks are done (results in SECURITY.md §10). Cloudflare runs in Full (strict) with a valid Let's Encrypt certificate on Infomaniak. Branch protection (ruleset: PR + `test` check), secret scanning, push protection, Dependabot and private vulnerability reporting are on.

## Phase 1 — Shared contracts
**Detailed plan:** same file as Phase 0.

- `shared/ids` (UUIDv7/v5 spec, namespace, vectors).
- `shared/user-db` migrations, `shared/plant-db` schema with FTS5.
- `shared/care-rules`: rules + facts schemas, starter rules, conformance vectors, and the **reference care engine** (`packages/care-engine`, TypeScript), which the web app reuses.
- `shared/design-tokens` with generated CSS and Swift outputs.
- `shared/i18n` domain vocabulary (nl/en).
- The `tools/shared-check` test suite, run in CI.

**Done when:** all shared artefacts validate in CI, and the reference engine passes every care-engine vector.

**Status (2026-12-15):** ✅ done (merged, CI green).

## Phase 2 — Plant data v1
- `data/` pipeline (Python 3.12): adapters for Wikidata, GBIF and USDA PLANTS (open sources only; decision 11).
- The species list: 200–300 most common NL/BE houseplants and garden plants.
- Care profiles compiled from public-source consensus into `data/curated/`, with confidence levels and an independent automated check in CI (charter §8.4; owner review dropped 2026-12-15). Every field carries provenance.
- Build `plant.db` (schema from Phase 1, FTS5, UUIDv5 IDs); `manifest.json` with SHA-384; **ML-DSA-65 signature** made with OpenSSL 3.5.
- An interop test: the signature verifies in CryptoKit (macOS CI runner).
- A `data-release` workflow (protected environment, manual approval) publishing to GitHub Releases.

**Done when:** a signed release with ≥ 200 species that pass the automated checks exists; ID vectors are reproduced by the pipeline; the size is ≤ 25 MB compressed.

**Detailed plan:** [2026-12-15-plant-data-v1.md](superpowers/plans/2026-12-15-plant-data-v1.md)

**Status (2026-12-15):** built; the first signed release follows the merge (owner approves the `data-release` run).
- 282 plants in `data/curated/plants.tsv`, 0 problems from `data/pipeline/validate.py`; reproducible `plant.db` of about 0.7 MB.
- Names from Wikidata and GBIF only; USDA PLANTS is not needed for the NL/BE list and was left out.
- Toxicity is conservative: `none` only where a sourced genus rule in `data/rules/toxicity.toml` says so; 84 plants are `unknown` for pets.
- The CryptoKit interop test moves to Phase 4, where the iOS app verifies the signature for real. The signature is standard ML-DSA-65 (FIPS 204, empty context), verified in CI with OpenSSL 3.5.

## Phase 2B — Reference photos
**Added 2026-12-16.** Search results and plant pages show no pictures yet. Most users pick the right
plant by comparing photos: they scan the results by image, pick one, then enlarge the photo to check
it really is their plant. So every species needs a good reference photo, small enough to work offline.
This phase comes after Phase 2. The web app (Phase 3, already built) gets it as a retrofit. Phase 4
needs it for parity, and Phase 5's candidate picker shows these photos (charter §7.1, step 5).

**Wanted look: "tuincentrum", not encyclopedia.** A potted plant, or its typical leaf, sharp and evenly
lit, on a plain background. That shows the details people use to identify a plant. The typical field
shot (plant in the wild, busy background, harsh light) is not wanted. This look is a **selection
criterion**, not a source: charter §8.3 and [ADR 0011](adr/0011-no-scraping.md) forbid copying
photos from garden-centre or other commercial sites.

- **Sources** (open licences only, provenance per image):
  - [iNaturalist](https://api.inaturalist.org/v1/docs/), already allowed by charter §8.3. Prefer
    *captive/cultivated* observations, which are often potted plants indoors, and require a
    community-agreed species ID. Those observations are not "research grade", so the ID must be
    checked. Check the exact API filters in the detailed plan.
  - Optional: [Wikimedia Commons](https://commons.wikimedia.org/). It is not in charter §8.3 yet, so
    add a row there first, in its own commit (AGENTS.md).
  - Optional, later: photos the owner takes of potted plants (for example in a garden centre, with no
    labels, prices or branding in shot), published under the project's content licence (charter §3.2).
    This is the only way to get the real tuincentrum look for gaps.
- **Licence whitelist: CC0, CC BY, CC BY-SA.** No NC, because sync is a paid service, and no ND, because
  images are resized and cropped. Each image records its licence, author, source URL and retrieval date
  in `species_image` + `provenance`. Many iNaturalist photos are CC BY-NC, so some species will have
  no photo. The UI shows a neutral placeholder for them; the coverage goal is in "Done when".
- **Curation:** `data/curated/images.tsv` holds one chosen photo per species, plus an optional second
  photo (e.g. a leaf close-up). A scripted pre-filter ranks candidates by licence, resolution and
  aspect ratio. A person makes the final choice against a short rubric: right species, whole plant or
  typical leaf, sharp, even light, plain background, no people or text. CI checks the licence
  whitelist and that every row has an attribution.
- **Format and sizes:** WebP in two variants: a **thumbnail** (about 320 px, target ≤ 15 KB) for
  search results and a **detail image** (about 1200 px on the long side, target ≤ 120 KB) for the
  enlarged view. Both are made by the pipeline from the original, with metadata stripped. Extend
  `species_image` with width/height, variant and `is_primary`; the schema change goes into
  `shared/plant-db` and the conformance checks.
- **Delivery:** images stay **out of git and out of `plant.db`** (the plant.db budget is 25 MB).
  They are published as a versioned release asset next to the plant DB
  (`/releases/plant-images/<version>/`), with a SHA-384 for every file in the signed manifest.
  **Always self-hosted, never hotlinked:** that keeps `img-src 'self'` in the CSP, and it stops third
  parties from seeing users' IPs and searches.
- **Web app:**
  - A thumbnail on every search result and in *My plants*.
  - The detail image on the species and plant pages, with tap-to-enlarge.
  - Attribution (author, licence, link) shown visibly next to the enlarged image, as CC BY requires.
  - Explicit width/height, `loading="lazy"`. Photos are named by photo id and served as immutable; the service
    worker keeps every photo it has shown (its own cache), so it still shows offline.
- **iOS (Phase 4):** the same thumbnails are bundled; detail images are downloaded and verified on demand.
- Record the design in an ADR (`docs/adr/0014-reference-photos.md`) and in ARCHITECTURE §7.1 (delivery).

**Status (2026-12-16):** built on `feat/reference-photos` ([ADR 0014](adr/0014-reference-photos.md)).
- `data/pipeline/images.py` (candidates → verify → pick → choose → render), `data/curated/images.tsv`,
  `data/sources/inaturalist.json`; schema v2 `species_image`. The data release renders the photos in a job without
  secrets, then signs and publishes them; the deploy verifies every file.
- **279 of 282 plants have a photo**, every one with a verified species ID (someone besides the observer agrees,
  nobody disagrees). All picks were checked by eye; 56 weak automatic picks were replaced by hand (`reviewed`).
  No usable open-licensed photo: Bergenia cordifolia, Astilbe × arendsii, Streptocarpus (placeholder shown).
- Sizes: thumbnails 14 KB on average, detail images 62 KB; 21.6 MB for all photos.
- The web app shows thumbnails in search results and My plants, and the photo with tap-to-enlarge and attribution on
  the species and plant pages; photos once shown stay available offline.
- Still open: the first data release with photos (owner approves the `data-release` run); optionally an owner pass
  over the remaining `auto` rows; the iOS part follows in Phase 4.
- Found while testing (not part of this phase): offline, the app shell rendered blank on two-level routes
  (`/species/<id>`, `/plants/<id>`) where the server has no `/index.html` (such as `vite preview`): the cached
  shell used relative `./_app/` paths. Fixed with `paths.relative: false`; `apps/web/e2e/offline.test.ts` covers it.

**Done when:**
- ≥ 90 % of species have a primary photo that is licence-checked and attributed, and the rest show the placeholder.
- Every image passes the CI licence check, and its SHA-384 is in the manifest.
- Thumbnails appear in search results, and the enlarged photo with attribution appears on the detail
  pages, also offline once viewed.
- The Phase 3 Lighthouse budgets still hold, and there are no CSP violations.

## Phase 3 — Web app MVP (local-only)
- SvelteKit (static adapter) + TypeScript PWA; design tokens; Dutch-first i18n.
- SQLite WASM + OPFS running the shared user-db migrations; plant DB download + SHA-384 verification.
- Screens: *My plants*, plant detail + one-tap care log, encyclopedia search (FTS5), care advice (care engine + template text).
- Reminders (Notifications API where supported), JSON export/import, persistent-storage request, install nudge.
- Minimal PHP server (Slim 4): `GET /v1/legal` from untracked config; Apache/CSP/security headers.
- ✅ The deploy pipeline to Infomaniak (pull-based, OIDC, versioned releases + `current` symlink): built ahead of Phase 3 by
  [the deploy pipeline plan](superpowers/plans/2026-12-15-deploy-pipeline.md); the web app plugs into `scripts/build-site.sh`.

**Done when:** the web app works offline end-to-end; it is deployed to redjeplant.nl; Lighthouse PWA/performance budgets are met; CSP is enforced without violations.

**Status (2026-12-16):** all six slices are built. Plans: [slices 1–2](superpowers/plans/2026-12-16-web-mvp-shell-and-encyclopedia.md), [slice 3](superpowers/plans/2026-12-16-web-my-plants-and-care-log.md), [slices 4–6](superpowers/plans/2026-12-16-web-advice-reminders-legal.md).
- Built: care advice; reminders with a daily local notification while the app runs; JSON backup and restore (removed again once there was sync, [ADR 0025](adr/0025-devices-and-reversed-qr.md)); an offline app shell (service worker); the install hint; `GET /v1/legal` with the footer and About.
- Still open:
  - A Lighthouse run against the live site to check the budgets.

## Phase 3B — Native Android app (Google Play)
**Decision:** [ADR 0016](adr/0016-native-android-app.md) (2026-12-21), which supersedes the Trusted Web Activity
of [ADR 0013](adr/0013-android-trusted-web-activity.md). The TWA shell was built (PRs #21, #22, #24) but never
published; the native app replaces it in `apps/android/` under the same package name.

Unchanged from the TWA plan:
- Owner: create the Play developer account. **Decided 2026-12-18: an organization account** (needs a D-U-N-S number; exempt from the 12 testers × 14 days closed test that personal accounts need), so the app is listed as built by the company. **D12** decided the same day: the stores show the company's registered address (from the D-U-N-S record); no separate address.
- Package name: **`nl.redjeplant.app`** (decided 2026-12-18; it can never change).
- Upload key outside the repo (GitHub environment `play`); Play App Signing on; `ci-android` builds the AAB.

Slices, each its own pull request:
1. **Scaffold and shared core.** Gradle project (Kotlin, Jetpack Compose, Material 3, min API 29); a JVM `core`
   module with UUIDv5/v7, the care engine (facts + JsonLogic subset) passing every vector in
   `shared/conformance/`, the user-DB migration runner over `shared/user-db/migrations/` (bundled SQLite), and
   plant-DB verification (ML-DSA-65 over `manifest.json`, then size and SHA-384). The build bundles the latest
   signed plant DB. A first screen: encyclopedia search (FTS5) and the species page. `ci-android` runs the unit
   tests and builds the AAB.
2. **My plants and care log:** add a plant (from a species or free), one-tap care log with undo, plant detail.
3. **Care advice and reminders:** advice from the care engine with the i18n texts; reminders per the user-DB
   README, scheduled with WorkManager and shown as notifications (Android 13+ permission prompt).
4. **Reference photos:** thumbnails bundled or fetched and verified against `images.json`; detail image with
   attribution.
5. **Backup and About:** JSON export/import (removed again once there was sync), About screen with `/v1/legal`.
6. **Plant DB updates:** the app fetches newer signed releases from the site ([ADR 0021](adr/0021-plant-data-updates-on-android.md)).
   Built 2026-12-23.
7. **Store readiness:** store listing (nl/en), Data safety form ("no data collected" without an account),
   screenshots, accessibility pass (TalkBack, font scaling).

**Status (2026-12-21):** slice 1 merged (PR #27): ADR 0016, the scaffold, search and species page; CI runs the
conformance vectors and an emulator smoke test. Slice 2 (My plants and care log) built: `UserRepo` in `core` is a port
of the web app's repository (with reminder due dates, ahead of slice 3), and the care vocabulary strings are generated
from `shared/i18n` at build time.

**Status (2026-12-22):** slices 1 and 2 merged. Slice 3 built: advice from the shared rules, reminders per plant, and
one notification around 9:00 with everything that is due (WorkManager; Android may run it somewhat later). My plants
lists the thirstiest plant first. Order for the first release, agreed with the owner: slice 3, the drawn design
([drawn-plants.md](design/drawn-plants.md)), slice 5, slice 7. Slices 4 and 6 and identification come after it.
Slice 3 merged (PR #42). The drawn design merged (PR #44): the drawings in
Kotlin, all screens, the font and the icon. Slice 5 built: a settings screen with backup, language and About.
Slice 7 prepared: [store images, data safety answers and accessibility](../apps/android/store/README.md); still open are a
TalkBack round on a phone and the entry in Play Console.

Identification (Phase 5) adds the student model, run by ONNX Runtime ([ADR 0018](adr/0018-onnx-runtime-on-android.md)), and photos; billing for sync comes in Phase 8 with
the Play Billing Library.

**Done when:** feature parity with the web MVP; all conformance vectors pass in Kotlin in CI; the signed AAB
builds in CI; the app runs on a physical Android phone; the app is ready for production review.

## Phase 4 — iOS app MVP (local-only)
Built 2026-12-24 ([apps/ios](../apps/ios/README.md), [ADR 0023](adr/0023-iphone-app.md)), with sync and the app side of paying through Apple. Still to do, after the Apple
fee is paid: signing, TestFlight on a real iPhone, and the server side of Apple's payments. The list is in the README of the app.

- An Xcode project (SwiftUI, Swift 6, iOS 26+) with packages RJPCore and RJPVision.
- SQLite running the same migrations; the bundled plant DB with SHA-384 + ML-DSA-65 verification.
- An in-house JsonLogic evaluator that passes the official JsonLogic tests (for the subset used) and all care-engine vectors.
- The same screens as the web app; local notifications; About screen using `/v1/legal`.
- A `ci-ios` workflow on macOS runners.

**Done when:** feature parity with the web MVP; all conformance vectors pass in Swift; it runs on a physical iPhone via TestFlight.

## Phase 5 — Identification
- A spike to decide **D5** (BioCLIP vs a fine-tuned compact model), measured on a shared evaluation set.
  Spike done 2026-12-18: [report](spikes/2026-12-18-d5-identification-model.md), decided in [ADR 0015](adr/0015-on-device-identification-model.md); evaluation set in `ml/spike-d5/eval-set.tsv`.
- `ml/`: training/export to ONNX, for every app.
  Student trained 2026-12-22 with `ml/distill/`: 79.3% top-1 / 92.5% top-5 at 18.8 MB (fp16 ONNX), go per [ADR 0015](adr/0015-on-device-identification-model.md#result-2026-12-22-go).
- **Only on the device** ([ADR 0017](adr/0017-on-device-identification-only.md), 2026-12-22): no server part. Design and steps:
  [on-device identification](superpowers/specs/2026-12-22-on-device-identification-design.md).
  1. Add the 130 garden plants to the plant data, with care profiles, toxicity rules and reference photos.
     Done 2026-12-22: 412 plants, 409 with a photo. No public toxicity information was found for 35 of the new plants: `unknown`.
  2. Extend the evaluation set with them and train the model again, in one GPU run.
     Done 2026-12-23: 1,204 test photos for 124 added plants; existing plants 80.1% / 92.2%, added 86.0% / 94.6%,
     21.8 MB, go ([ADR 0017](adr/0017-on-device-identification-only.md#result-of-the-training-run-2026-12-23-go)).
     A second run that also uses the photos' species labels: 80.9% / 93.8% and 86.0% / 95.2% (release `id-model-2026.12.24`).
  3. Ship model, vectors, care information and thumbnails for all plants with the apps; candidate picker with "none of these".
     Android built 2026-12-22, with the model that knows all 412 plants since 2026-12-23; it says "probably" only above a
     [measured threshold](../shared/identification/README.md). A next model replaces it through `shared/identification/model.json`.
  4. Optional packs of large photos (houseplants, garden) for offline use.
  5. Remove the unused text `error.identify_unavailable` from `shared/i18n` and its test.

**Done when:** top-1 ≥ 75% and top-5 ≥ 90%, for the 282 existing plants and for the added plants separately; identification
works in airplane mode on a phone; a network test shows that no photo is sent.

## Phase 6 — Advice and search intelligence
**The plant check ("Red mij", [ADR 0019](adr/0019-plant-check-routes.md))** is brought forward to the next app version,
in three steps: 1. the data and question routes in `plant.db`; 2. the check on the site and in the Android app; 3. keeping
the checks, so a later check asks less and compares. All three are built. The site and the app show the check only with
plant data that has it (schema v3 with names). The next-best causes of step 3 need one more plant data release. Whether the advice is right has not
been tried on real ill plants yet.

- Symptom vocabulary + observations UI; a photo symptom classifier (on-device).
- Semantic search: embeddings in the plant DB; iOS model bundled; web model as an opt-in download; RRF merge with FTS5; embedding parity vectors.
- Generative advice through the OS model (Foundation Models on iOS, Chrome Prompt API on the web), grounded in care-engine output, with template fallback.

**Done when:** the embedding conformance vectors pass (cosine ≥ 0.99); advice works with and without a local model; no user context leaves the device (verified by network test).

## Phase 7 — Launch release 1 (free, local-only)
- Privacy statement (nl/en), legal footer/About from config, App Store listing + privacy label, Play store listing + Data safety form.
- ~~Decide **D12**~~ (decided 2026-12-18: the registered company address is shown by both stores).
- WCAG 2.2 AA audit, MASVS L1 checklist, performance check.
- Launch the web app first, then publish the Play app and submit to the App Store.

**Done when:** the web app is live; the Play app and the iOS app are approved and live.

## Phase 8 — Release 1.1: E2E sync, billing
- `shared/sync/SPEC.md` with conformance vectors; a plant code instead of accounts ([ADR 0022](adr/0022-sync-with-a-plant-code.md)).
- Server: sync API, encrypted photos, limits (1 GB), subscription lifecycle (90-day retention).
- Clients: crypto, the sync engine (HLC, optimistic concurrency), showing, scanning, typing and replacing the plant code.
- Billing: Stripe Billing + Checkout + customer portal (web, the owner's existing account), StoreKit 2 + App Store Server API + Notifications V2 (iOS), Play Billing Library + Play Developer API, asked again instead of real-time notifications ([GOOGLE_PLAY.md](../server/GOOGLE_PLAY.md)) (Android); one entitlement for all.
- Security gate: ASVS L2 self-assessment, external review of the crypto spec, restore/rotation drills.

**Done when:** devices on iOS, Android and the web sync E2E-encrypted under every conformance vector; the server DB contains only ciphertext for user content; the security gate has passed.

## Ongoing
- Plant data releases (scheduled pipeline run + owner review).
- A yearly post-quantum posture review (SECURITY.md §3).
- Dependency updates via Dependabot.
