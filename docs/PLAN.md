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
  P3 --> P3B["3B Google Play app"]
  P3 & P4 --> P5["5 Identification"]
  P3B --> P7
  P5 --> P6["6 Advice + search intelligence"]
  P6 --> P7["7 Launch release 1<br/>(free, local-only)"]
  P7 --> P8["8 Release 1.1<br/>accounts + E2E sync + billing"]
```

Phases 3 and 4 can run in parallel once Phases 1 and 2 are done. The web app may launch a few weeks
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
- Built: care advice; reminders with a daily local notification while the app runs; JSON backup and restore; an offline app shell (service worker); the install hint; `GET /v1/legal` with the footer and About.
- Still open:
  - **Owner action:** create `~/sites/redjeplant.nl/.deploy/legal.php` from `server/site/legal.example.php`. Until then, the footer shows only the source link.
  - A Lighthouse run against the live site to check the budgets.

## Phase 3B — Google Play app (Trusted Web Activity)
**Decision:** [ADR 0013](adr/0013-android-trusted-web-activity.md). Starts once the web MVP installs as a PWA.
- Owner: create the Play developer account. Decide first between personal (12 testers × 14 days closed test) and organization (D-U-N-S, exempt), and decide **D12** (public EU trader address) for both stores.
- `apps/android/`: a Bubblewrap project generated from `manifest.webmanifest` (package id, icons incl. maskable, splash, theme colours); a `ci-android` workflow that builds the app bundle (AAB). Upload key outside the repo; Play App Signing on.
- `server/site/public/.well-known/assetlinks.json` with the Play signing certificate fingerprint, served as `application/json`; a CI check that it parses.
- Web app: the manifest and icons meet Play/TWA quality checks; Android back button and notifications behave inside the TWA.
- Closed test in Play Console (start early: the 14-day clock), store listing (nl/en), Data safety form ("no data collected" without an account).

**Done when:** the AAB builds in CI; the app opens full screen without a browser bar on a physical Android phone; the closed test has run its required period; the app is ready for production review.

## Phase 4 — iOS app MVP (local-only)
- An Xcode project (SwiftUI, Swift 6, iOS 26+) with packages RJPCore, RJPData, RJPML.
- GRDB running the same migrations; the bundled plant DB with SHA-384 + ML-DSA-65 verification.
- An in-house JsonLogic evaluator that passes the official JsonLogic tests (for the subset used) and all care-engine vectors.
- The same screens as the web app; local notifications; export/import; About screen using `/v1/legal`.
- A `ci-ios` workflow on macOS runners.

**Done when:** feature parity with the web MVP; all conformance vectors pass in Swift; it runs on a physical iPhone via TestFlight.

## Phase 5 — Identification
- A spike to decide **D5** (BioCLIP vs a fine-tuned compact model), measured on a shared evaluation set.
- `ml/`: training/export to ONNX (web) and Core ML (iOS).
- Server `POST /v1/identify`: the Pl@ntNet proxy with daily quota counter, Turnstile (web), App Attest (iOS), no storage; "unavailable right now" when the quota is used up.
- Clients: on-device first, then online when allowed (setting: never / ask / always); EXIF stripping; candidate picker.

**Done when:** top-5 accuracy on the evaluation set is recorded for both paths; the quota fallback is tested; no photo is stored server-side (verified by test).

## Phase 6 — Advice and search intelligence
- Symptom vocabulary + observations UI; a photo symptom classifier (on-device).
- Semantic search: embeddings in the plant DB; iOS model bundled; web model as an opt-in download; RRF merge with FTS5; embedding parity vectors.
- Generative advice through the OS model (Foundation Models on iOS, Chrome Prompt API on the web), grounded in care-engine output, with template fallback.

**Done when:** the embedding conformance vectors pass (cosine ≥ 0.99); advice works with and without a local model; no user context leaves the device (verified by network test).

## Phase 7 — Launch release 1 (free, local-only)
- Privacy statement (nl/en), legal footer/About from config, App Store listing + privacy label, Play store listing + Data safety form.
- Decide **D12** (EU trader address, shown by both stores) before submission.
- WCAG 2.2 AA audit, MASVS L1 checklist, performance check.
- Launch the web app first, then publish the Play app and submit to the App Store.

**Done when:** the web app is live; the Play app and the iOS app are approved and live.

## Phase 8 — Release 1.1: accounts, E2E sync, billing
- `shared/crypto/SPEC.md`, `shared/sync/SPEC.md`, `shared/api/openapi.yaml`, each with conformance vectors.
- Server: accounts, passkeys, e-mail codes, sessions, key bundle, sync API, blobs, `410 Gone` full re-sync, quotas (~2 GB), subscription lifecycle (90-day retention).
- Clients: libsodium crypto, the sync engine (HLC, optimistic concurrency), recovery-key flow, device sessions UI.
- Billing: Stripe Billing + Checkout + customer portal (web, the owner's existing account), StoreKit 2 + App Store Server API + Notifications V2 (iOS), Google Play Billing via the Digital Goods API + Play Developer API + real-time developer notifications (Play app); one entitlement for all.
- Security gate: ASVS L2 self-assessment, external review of the crypto spec, restore/rotation drills.

**Done when:** two devices (iOS + web) sync E2E-encrypted under every conformance vector; the server DB contains only ciphertext for user content; the security gate has passed.

## Ongoing
- Plant data releases (scheduled pipeline run + owner review).
- A yearly post-quantum posture review (SECURITY.md §3).
- Dependency updates via Dependabot.
