# Red je plant — Project Charter

> **Status:** living document · **Created:** 2026-12-15 · **Domain:** [redjeplant.nl](https://redjeplant.nl)
>
> This is the single source of truth for *what* Red je plant is and *why* it exists.
> Every contributor and every AI agent working on this repository should read it before making
> design, architecture or product decisions. If a change conflicts with this charter, either the
> change is wrong or this charter must be updated first, in a separate commit, with a reason.

---

## 1. Mission

**Red je plant** ("save your plant") is a simple but knowledgeable web app, later also an iOS app and an Android app in Google Play,
that helps people take care of their houseplants and garden plants.

Plant-care apps commonly ask high subscription fees for logic that should be free:
plant identification, care advice, watering reminders. Red je plant offers that logic **for free**.
Users pay **only** if they want *us* to store and sync their data across devices. That pays for
real infrastructure, security and hosting costs, not for the knowledge itself.

It follows the same model as [mijnenquete.nl](https://mijnenquete.nl):

> *The app is free. If you want to sync, we handle the infrastructure, security, architecture and
> pay to host your data, for which we ask a small compensation.*

### 1.1 Target users
- Primarily Dutch-speaking (NL/BE) plant owners, from beginners to enthusiasts.
- People who don't want an account, tracking or a subscription for basic plant care.

### 1.2 Success criteria
- A first-time user can identify a plant and get useful care advice within one minute, with no account.
- Core features work offline once the app is loaded and installed.
- No personal data leaves the device unless the user explicitly opts in to paid sync. Opt-in online
  identification sends only a stripped photo, without any identifiers.

---

## 2. Non-negotiable principles

These come straight from the founder's requirements (R1–R14, see [Appendix A](#appendix-a--original-requirements-traceability)).
They are **hard constraints**, not preferences.

| # | Principle | Summary |
|---|-----------|---------|
| P1 | **English code** | All code, identifiers, comments, commit messages, docs for developers and issues are in **English**, even though users are Dutch. User-facing text lives in translation files (Dutch first). |
| P2 | **Source-available, personal use only** | Anyone may read, run, modify and contribute to the code, for **non-commercial / personal use only**. See [§3 Licensing](#3-licensing). |
| P3 | **No account required** | Every core feature works without an account. |
| P4 | **Local-first data** | User data is stored on the user's device by default and never leaves it unless the user opts in to sync. |
| P5 | **Personal AI runs on the device** | All AI that works with the user's *own* context — care advice, symptom analysis, generative advice, semantic search — runs **locally on the user's device**. The plant list, care log, notes and context never go to a third-party AI service. **One exception:** *species identification* may use an external recognition service, only on explicit **opt-in**, and only with a stripped photo (see [§7.1](#71-add-a-plant-by-photo-r8)). |
| P6 | **Free logic, paid hosting** | Identification, care advice, the plant database and local storage are free forever. Only cross-device/cross-browser **sync** (an account) is paid. |
| P7 | **Honest communication** | The app explains clearly *why* sync costs money (see the quote in §1). No dark patterns, no nagging upsells. |
| P8 | **Simple, calm design** | Clean UI, good icons, **dark green** theme. See [§10](#10-design-and-ux). |

---

## 3. Licensing

**Requirement (R2):** the repository is public and anyone may view, use and contribute to it, but
**nobody may use it to make money**. Personal use only.

### 3.1 "Open source" vs. "source-available"
Strictly speaking, a licence that forbids commercial use is **not "open source"** under the
[Open Source Definition](https://opensource.org/osd) (criterion 6: *No Discrimination Against
Fields of Endeavor*). The correct term is **source-available**. Project texts should say
"source-available" or "public source code, free for personal use", not "OSI open source", to avoid
misleading people.

### 3.2 Licences (decided 2026-12-15)
- **Code:** [PolyForm Noncommercial License 1.0.0](https://polyformproject.org/licenses/noncommercial/1.0.0),
  in [`LICENSE`](../LICENSE). It is written for software and allows personal, research, hobby and
  non-profit use, but forbids commercial use. The project is described as **source-available**.
- **Plant content written by the project** (care texts, illustrations):
  [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/). Creative Commons
  licences are meant for content; they are [not recommended for software](https://creativecommons.org/faq/#can-i-apply-a-creative-commons-license-to-software).
- **Third-party data** keeps its own licence (see [§8.3](#83-data-sources-and-licences)).

### 3.3 Contributions and the paid sync tier
The project owner runs a **paid** sync service, which is commercial use. Under a pure
noncommercial licence, the owner would not be allowed to use *outside contributors'* code in that
service. Therefore (decided 2026-12-15):
- Outside contributions are **welcome but limited**: they are accepted case by case.
- **Before merging** any outside contribution, the project owner agrees a **Contributor License
  Agreement (CLA)** with the contributor, personally and manually. The CLA grants the project owner the right
  to use the contribution commercially (for the hosted sync service), while the public licence stays
  noncommercial.
- Agents and maintainers must **never merge an outside pull request** without a confirmed CLA from that contributor.
- If the volume of contributions grows, automate this with the
  [CLA Assistant GitHub Action](https://github.com/contributor-assistant/github-action).

### 3.4 Owner and brand
Red je plant is a product of **Biemans Business Solutions**, which holds the copyright (see `LICENSE`).
The name "Red je plant", the logo and the domain are **not** covered by the code licence. Forks must
use a different name. (Add a short `TRADEMARKS.md` once the logo exists.)

### 3.5 Legal company details (privacy rule)
The company's legal registration details (Chamber of Commerce number, VAT ID, address) are linked to
the owner's **private home address**. They must be available for legal purposes, but should not be
easy to stumble upon.
- **Show them only** in the **web app footer** and on the **About screen of the mobile app**.
- **Never** put them in the repository, README, docs, issues, PRs, commit messages, package metadata,
  code comments or test fixtures. Elsewhere, use the company **name** only, and use it sparingly.
- Because the footer and About screen are built from this public repo, the values are **injected at
  deploy/build time** from configuration that is not committed (e.g. an untracked PHP config file on
  the Infomaniak server, or a build secret for the app). The repo contains placeholders only (D11).
- **Heads-up for the App Store:** under the EU Digital Services Act, Apple shows a trader's contact details
  (address, phone, e-mail) publicly on the EU product page
  ([Apple: DSA trader requirements](https://developer.apple.com/help/app-store-connect/manage-compliance-information/manage-european-union-digital-services-act-trader-requirements)).
  Consider a business or virtual-office address before publishing (D12).

---

## 4. Platforms and delivery

**Requirements:** R2 (web hosting), R3 (App Store), R15 (Google Play).

| Phase | Platform | Approach |
|-------|----------|----------|
| 1 | **Web (PWA)** at redjeplant.nl | A full, **mobile-first** [Progressive Web App](https://web.dev/explore/progressive-web-apps) (decided 2026-12-15): works offline and can be added to the home screen. It is the app for desktop users and for Android users outside Google Play, and handles account/subscription management. On desktop it nudges people towards their phone. |
| 2 | **iOS App Store** | A **fully native SwiftUI app**, the main product (decided 2026-12-15): camera, on-device Core ML, local notifications, native storage, on-device language model. It shares *specifications and data* with the web app (plant DB, care rules, sync/crypto spec, API contract, design tokens), not code. See [ARCHITECTURE.md](architecture/ARCHITECTURE.md) §5. |
| 3 | **Google Play** | A **fully native Android app** in Kotlin and Jetpack Compose (decided 2026-12-21, [ADR 0016](adr/0016-native-android-app.md), replacing the Trusted Web Activity of ADR 0013): local notifications, camera, on-device identification, native storage. Like the iOS app, it shares *specifications and data* with the other apps, not code. |

### 4.1 App Store review risks (must be designed for from day one)
- **Minimum functionality:** Apple rejects apps that are "just a website in a wrapper"
  ([App Review Guidelines §4.2](https://developer.apple.com/app-store/review/guidelines/#minimum-functionality)).
  The iOS app must offer real native value: on-device Core ML identification, local notifications
  for watering, camera integration, offline storage.
- **Payments:** selling sync *inside* the iOS app must use **In-App Purchase**
  ([§3.1.1](https://developer.apple.com/app-store/review/guidelines/#in-app-purchase),
  [StoreKit](https://developer.apple.com/documentation/storekit)). Apple takes a commission
  (reduced rate via the [App Store Small Business Program](https://developer.apple.com/app-store/small-business-program/)).
  The pricing model must account for this. Web payments (e.g. iDEAL and cards via [Stripe](https://docs.stripe.com/))
  are fine on the website.
- **Privacy labels:** the App Store listing must declare data collection accurately
  ([App Privacy Details](https://developer.apple.com/app-store/app-privacy-details/)). The goal is
  "Data Not Collected" for users without an account. Apple does not count data that is only processed
  in real time and not retained as "collected", so this depends on the identification provider's
  retention terms (D8).

### 4.2 Google Play requirements (must be planned for)
- **Closed test first:** a *personal* Play developer account created after 13 November 2023 must run a
  closed test with at least 12 testers, opted in for 14 continuous days, before it can publish
  ([Play Console Help](https://support.google.com/googleplay/android-developer/answer/14151465)).
  An organization account (needs a D-U-N-S number) is exempt.
- **Payments:** selling sync inside a Play-distributed app must use **Google Play Billing**. The native
  app uses the [Play Billing Library](https://developer.android.com/google/play/billing).
  The web app keeps Stripe.
- **Trader details:** like Apple, Google Play shows a trader's contact details publicly in the EU (D12 applies to both stores).

---

## 5. Hosting and infrastructure

**Requirement (R2):** Apache/PHP hosting at **Infomaniak**, proxied and managed through
**Cloudflare**, domain registered at **Porkbun**.

```
User ──HTTPS──► Cloudflare (DNS, proxy, CDN, WAF, TLS) ──HTTPS──► Infomaniak (Apache + PHP + MySQL/MariaDB)
                     ▲
          Porkbun (registrar; nameservers point to Cloudflare)
```

### 5.1 Responsibilities
| Layer | Provider | Role | Docs |
|-------|----------|------|------|
| Registrar | Porkbun | Owns `redjeplant.nl`; nameservers set to Cloudflare | [Porkbun KB](https://kb.porkbun.com/) |
| DNS / proxy / CDN | Cloudflare | DNS, TLS, caching of static assets (app shell, plant DB bundles, models), WAF, rate limiting | [Cloudflare docs](https://developers.cloudflare.com/) |
| Origin | Infomaniak | Apache + PHP: serves the app and the **sync API** (accounts, encrypted blobs, payments) | [Infomaniak web hosting](https://www.infomaniak.com/en/hosting/web-hosting) |

### 5.2 Best practices
- **TLS:** Cloudflare SSL mode [Full (strict)](https://developers.cloudflare.com/ssl/origin-configuration/ssl-modes/full-strict/)
  with a valid certificate on the origin (Infomaniak Let's Encrypt or a [Cloudflare Origin CA certificate](https://developers.cloudflare.com/ssl/origin-configuration/origin-ca/)).
- **Real visitor IPs:** the origin must read `CF-Connecting-IP` for logging and rate limiting
  ([Restoring original visitor IPs](https://developers.cloudflare.com/support/troubleshooting/restoring-visitor-ips/restoring-original-visitor-ips/)).
- **Caching:** large static assets (ML models, plant DB bundles) get content-hashed filenames and
  long `Cache-Control` headers; see [Cloudflare cache docs](https://developers.cloudflare.com/cache/).
- **PHP:** a supported PHP version, Composer, PSR standards; follow [PHP: The Right Way](https://phptherightway.com/).
- **Security:** [OWASP ASVS](https://owasp.org/www-project-application-security-verification-standard/)
  for the sync API; passwords with [`password_hash()`](https://www.php.net/manual/en/function.password-hash.php)
  (Argon2id), or better, passkeys ([WebAuthn](https://developer.mozilla.org/en-US/docs/Web/API/Web_Authentication_API)).
- **Most of the app is static:** PHP is needed only for the sync API and account and payment
  handling. All other logic runs in the client.

---

## 6. Architecture overview

```
┌──────────────────────── User device (free, no account) ────────────────────────┐
│  UI (SwiftUI app / web PWA)                                                     │
│   ├─ Camera / photo picker                                                      │
│   ├─ Identification: on-device model and/or opt-in online service ──► top-N     │
│   ├─ On-device language model (where available) phrases the care advice         │
│   ├─ Plant knowledge DB (bundled, versioned, offline)                           │
│   │    ├─ Full-text index (SQLite FTS5)                                         │
│   │    └─ Vector index (embeddings) for semantic search                         │
│   ├─ Care engine (rules: species care profile × user log × symptoms → advice)   │
│   └─ Local user store (IndexedDB / OPFS / native SQLite)                        │
└──────────────────────────────────────┬──────────────────────────────────────────┘
                                       │ only if the user opts in to paid sync
                                       ▼  end-to-end encrypted blobs
                         Sync API (PHP on Infomaniak, behind Cloudflare)

Opt-in online identification (free, no account):
  stripped photo ──► ID proxy (PHP, stores nothing) ──► recognition service ──► candidates
```

---

## 7. Feature requirements

### 7.1 Add a plant by photo (R8)
1. The user takes or chooses a photo.
2. The photo is identified in one of two ways, depending on the user's setting
   (*never online* / *ask every time* (default) / *always online*):
   - **On-device model:** works offline, private, limited to a few hundred to a thousand common
     houseplants and garden plants.
   - **Online recognition service (opt-in):** much larger species coverage and higher accuracy.
3. Both return the top-N candidates with confidence scores, mapped to species in our own plant database.
4. **High confidence:** suggest the top match and let the user confirm it.
5. **Low confidence:** show a **list of likely plants** (photo, common Dutch name, scientific name).
   The user picks one, or searches the database manually.
6. The user's own copy of the photo stays on the device. With sync on, it is end-to-end encrypted.

**Why identification may go online (decided 2026-12-15):** identification is a *generic* question
("what species is this?") that needs no personal context, and large services are trained on tens of
millions of observations that a small app model cannot match. The *personal* AI (care advice based on
the user's plants, logs and context, §7.3) stays on the device.

**Rules for online identification:**
- Only after explicit consent, explained in plain Dutch (which service, what is sent, why).
- Send **only the photo**: re-encode it, strip EXIF/GPS metadata, downscale it. No user ID, no plant
  list, no care log.
- Calls go through a thin **ID proxy** on our PHP backend. It keeps the API key secret, rate-limits
  per IP, and **does not store or log photos**.
- The provider must be EU-based or GDPR-compliant, must not keep or train on photos without consent
  (check their terms), and must allow use in our app under its licence/plan.
- The proxy costs money per request at scale, while identification is a free feature. Run the on-device
  model first and only call the service when local confidence is low. Monitor usage against the provider's quota.
- The app works fully without online identification (offline, or the user declines).

**Provider (decided 2026-12-15): [Pl@ntNet API](https://my.plantnet.org/).** It is run by a French/EU
research consortium, has very large flora coverage, and its free plan allows commercial use up to
**500 identifications per day**.
- The quota is **per API key, so it is shared by all users of the app**, not per user. The proxy
  counts calls per day. When the quota is close to its limit, it stops calling Pl@ntNet and the app
  falls back to the on-device model, with a neutral message: **"online herkenning is nu niet
  beschikbaar"** ("online recognition is unavailable right now"). Do **not** mention a daily limit, a
  quota or "full for today". The text lives in the i18n files as a single string, so it can change
  later (e.g. if a paid plan with more identifications is chosen).
- The on-device-first rule above keeps usage within the quota. If demand regularly exceeds it, consider
  a paid Pl@ntNet plan (re-check their terms and pricing then).
- Attribute Pl@ntNet in the app as their terms require.
- Alternative if ever needed: [Plant.id by Kindwise](https://www.kindwise.com/plant-id) (EU/Czech, paid per request, with plant-health detection).

**On-device ML options:**
- Web: [ONNX Runtime Web](https://onnxruntime.ai/docs/tutorials/web/),
  [Transformers.js](https://huggingface.co/docs/transformers.js), [TensorFlow.js](https://www.tensorflow.org/js),
  accelerated by [WebGPU](https://developer.mozilla.org/en-US/docs/Web/API/WebGPU_API) where available, with a WASM fallback.
- iOS: [Core ML](https://developer.apple.com/documentation/coreml) with the
  [Vision framework](https://developer.apple.com/documentation/vision).
- Candidate models/datasets (check licences before use):
  [BioCLIP](https://huggingface.co/imageomics/bioclip) (zero-shot species classification),
  a fine-tuned small vision model (MobileNet/EfficientNet class) trained on
  [PlantNet-300K](https://github.com/plantnet/PlantNet-300K) or houseplant-focused data.
- Model size budget: aim for **≤ 30 MB** on the web; download lazily and cache it. A zero-shot
  model like BioCLIP is much larger and would need quantisation or a distilled version.
- **Chosen model (D5, decided 2026-12-18):** a compact student distilled from BioCLIP 2 that outputs an
  embedding, matched against one precomputed vector per species, so new species need no retraining. It ships
  only if it reaches top-1 ≥ 75% and top-5 ≥ 90% on the shared evaluation set; otherwise BioCLIP's image
  encoder (~90 MB) becomes an opt-in download, as the one exception to the 30 MB budget. The same model runs
  on the web and on iOS. See [ADR 0015](adr/0015-on-device-identification-model.md).

### 7.2 General care information (R9)
For each species, show a structured care profile, for example:
- Watering frequency ("1–2× per week in summer, less in winter"), soil moisture preference
  ("keep the soil moist" / "let the top layer dry out" / "doesn't like wet feet").
- Light (direct sun / bright indirect / shade), temperature range, humidity.
- Soil and pot type, repotting interval, fertilising schedule.
- Toxicity for pets and children.
- Common problems and their causes.

Care data is **structured** (machine-readable fields), not just text, so the care engine can reason with it.

### 7.3 Symptom-based enrichment (R10)
Users can report symptoms, or the image model can detect them from a photo:
*drooping leaves, yellow leaves, brown tips, dry soil, wet soil, spots, pests, leaf drop…*

The **care engine** combines:
`species care profile` × `reported symptoms` × `care log (last watering, last repot, season)`
→ likely causes, ranked, plus concrete actions.

Example: *drooping leaves* + *last watered 12 days ago* + *species likes moist soil* → "Probably
thirsty: water thoroughly until water runs out of the drainage hole."

Start with a transparent **rule-based** engine, so the advice is explainable and testable. Add
on-device ML only where it clearly helps.

**On-device generative care advice (the founder's core "local AI" idea):** a local language model
receives the plant, the context and the current photo, and writes personal care advice in Dutch.
To keep it reliable:
- **Grounded, not free-form:** the model receives the species care profile from our database, the care
  log, the reported/detected symptoms and the rule engine's ranked causes. It explains and personalises
  these; it does not invent care facts. (This is retrieval-augmented generation, using the §8 index.)
- **Photo → structured signals first:** a small on-device vision classifier turns the current photo into
  symptoms (yellowing, drooping, spots, …) that go into the prompt. Full vision-language models are
  still too heavy for most phones' browsers; use them only where the device can handle them.
- **Graceful degradation:** without a capable local model, the app shows the rule engine's advice as
  clear template text. Every user gets correct advice; a local LLM only makes it more natural and personal.
- **Runtimes (decided 2026-12-15): use whatever model the device or browser already provides.** We do
  not ship or host our own language model. The app detects what is available at runtime and otherwise
  falls back to template text:
  - iOS: Apple's on-device [Foundation Models framework](https://developer.apple.com/documentation/foundationmodels)
    (Apple Intelligence devices), with Core ML/Vision for image signals.
  - Web: the browser's built-in model where available, e.g. the [Chrome Prompt API](https://developer.chrome.com/docs/ai/prompt-api).
  - Downloadable in-browser models ([WebLLM](https://webllm.mlc.ai/), [Transformers.js](https://huggingface.co/docs/transformers.js))
    are not part of the plan for now. Their downloads are large (hundreds of MB to GBs).
- **Later (optional): bring your own model via [MCP](https://modelcontextprotocol.io/).** Users who
  want more capable models can connect their own AI assistant or provider through a Model Context
  Protocol integration, and **pay for that provider themselves**. Red je plant never pays for or
  resells AI usage. This is the user's explicit choice to share their plant context with a provider
  they picked, so it does not conflict with P5. Explain it clearly in the UI. Open design question:
  local-first data is not on our server, and synced data is end-to-end encrypted, so the MCP
  integration must run where the decrypted data is (in the client), not as a server reading user data.

### 7.4 My plants and care log (R11)
Stored locally (or synced, with an account):
- Plant entries: species, nickname, photo(s), location (room, light), date acquired.
- Quick-log events with **one tap**: watered, fertilised, repotted, moved, pruned, treated for pests,
  plus free-text notes and photos.
- Recommendations and reminders are based on this log (e.g. "Monstera: water in ~2 days").
- Local notifications for reminders (native on iOS; [Web Push / Notifications](https://developer.mozilla.org/en-US/docs/Web/API/Notifications_API) on the web where supported).
- **Export/import** (JSON) is always available for free, so users own their data and can make backups.

### 7.5 Plant database and search (R12)
See [§8](#8-plant-knowledge-base).

### 7.6 Accounts and sync (R5, R6)
- **No account:** all data stays local. On iOS: on the device, never synced by us.
- **With a paid account:** sync across devices and browsers.
  - Data is **end-to-end encrypted** on the client with [libsodium](https://doc.libsodium.org/)
    before upload (details: [SECURITY.md](architecture/SECURITY.md) §5). The server stores only ciphertext, following the same principle as mijnenquete.nl's encrypted surveys.
  - Clearly warn users: losing the encryption key/passphrase means losing synced data (offer a recovery key).
  - Sync is a simple, conflict-tolerant model: per-record last-writer-wins by hybrid logical clock ([ARCHITECTURE.md](architecture/ARCHITECTURE.md) §9).

---

## 8. Plant knowledge base

### 8.1 Requirements
- **Large:** thousands of species, prioritising common houseplants and garden plants in NL/BE.
- **Always available:** bundled with or downloaded into the app and **usable offline**.
- **Fast:** lookups and search feel instant (<100 ms) on mid-range phones.
- **Bilingual names:** Dutch common names, English common names, scientific names and synonyms.
- **Versioned:** each release of the DB has a version and checksum; the app downloads new releases in the background (whole file in v1, deltas only if needed).

### 8.2 Storage and search design
- Storage: [SQLite](https://sqlite.org/) on all platforms; on the web via
  [SQLite WASM](https://sqlite.org/wasm) with [OPFS](https://developer.mozilla.org/en-US/docs/Web/API/File_System_API/Origin_private_file_system) persistence.
- **Lexical search:** [SQLite FTS5](https://sqlite.org/fts5.html) for names and synonyms, with typo tolerance (trigram tokenizer).
- **Semantic search:** precomputed embeddings per species and per care/symptom text, queried
  on-device with a brute-force cosine search over the stored vectors (fast enough for this data size).
  Query embeddings come from a small multilingual model that runs locally, e.g.
  [multilingual-e5-small](https://huggingface.co/intfloat/multilingual-e5-small), so Dutch queries such as
  *"plant met gele bladeren en natte grond"* ("plant with yellow leaves and wet soil") find the right entries.
- **Hybrid ranking:** combine FTS5 and vector scores (e.g. reciprocal rank fusion).
- The index is **built at build time** (in CI) and shipped as a static, cacheable file. It is never built or queried on the server.

### 8.3 Data sources and licences
Only use sources whose licence allows redistribution inside the app. Record the source and licence
**per record** (provenance fields).

| Source | Use | Licence |
|--------|-----|---------|
| [Wikidata](https://www.wikidata.org/wiki/Wikidata:Data_access) | Taxonomy, names in many languages, identifiers | CC0 |
| [GBIF](https://www.gbif.org/developer/summary) / [GBIF Backbone Taxonomy](https://www.gbif.org/dataset/d7dddbf4-2cf0-4f39-9b2a-bb099caae36c) | Accepted names, synonyms | Per dataset (CC0 / CC BY) |
| [World Flora Online](https://www.worldfloraonline.org/) | Taxonomic backbone | Check terms |
| [Wikipedia](https://www.wikipedia.org/) (NL/EN) | Background text, *only* with attribution | CC BY-SA (share-alike: keep separate and attributed) |
| [iNaturalist](https://api.inaturalist.org/v1/docs/) | Reference photos (only CC-licensed ones) | Per photo |
| Project-authored care profiles | Structured care data compiled from the consensus of public sources and checked automatically (§8.4) | Project content licence (§3.2) |

**Not allowed:** scraping commercial plant apps or sites, or copying care texts from copyrighted
sources (e.g. garden-centre websites, books).

### 8.4 Continuous updates (R13)
- An **ingestion pipeline** (scripts in this repo, run in CI, e.g. GitHub Actions on a schedule)
  pulls from the sources above, normalises the data into the project schema, validates it, and
  rebuilds the DB and indexes.
- Changes go through a **pull request** with a human-readable diff of the data. Nothing is published without
  passing the automated checks in that pull request.
- **Care profiles are compiled, not owner-reviewed** (decided 2026-12-15). The owner is not a plant expert, so a human
  sign-off per plant would add little. Instead:
  - each profile records the **consensus** of public care guidance (facts only, no copied text) and a **confidence** level;
  - an **independent automated check** compares every profile with rules that encode well-established knowledge. For
    example: calcium-oxalate genera are toxic to pets; cacti need little water; ferns need humidity. A conflict fails CI;
  - **toxicity is conservative:** `none` only when it is well established; otherwise `mild`, `toxic` or `unknown`;
  - the apps say the data comes from public sources, show the confidence, and offer "report a mistake"
    (the "plant data correction" issue template).
- Released DB versions are published as static files; clients check a small manifest
  (version + hash) and download the new bundle in the background.
- Users and contributors can suggest corrections (issue template "plant data correction").

---

## 9. Monetisation (R5, R6, R14)

| Tier | Price | Includes |
|------|-------|----------|
| **Free** | €0, forever | Identification, care advice, full plant DB, symptom checker, local plant storage, reminders, export/import |
| **Sync** | Small fee (to be decided; monthly/yearly) | Account, end-to-end encrypted sync across devices and browsers, encrypted cloud backup |

- No ads, no selling data, no tracking SDKs.
- Free features are never moved behind the paywall later.
- Payment: [Stripe](https://docs.stripe.com/billing) (iDEAL, cards; decided 2026-12-16, the owner already has a Stripe account) on the web; Apple In-App Purchase in the iOS app (§4.1); Google Play Billing in the Play Store app (§4.2).
- Explain the reason in-app, in plain Dutch (see §1).

---

## 10. Design and UX

- **Theme:** dark green as the primary colour, on a pale green-white page, with **pink** as the one brand accent
  (what you type, what is due today, the logo) and a warm rust orange reserved for warnings (toxic, thirsty).
  Values live in `shared/design-tokens/tokens.json`. Support dark mode.
- **Visual idea:** the **plant label** from a garden-centre pot: a photo, a large name, a few pictograms, on a stake
  in the soil. The guide is a nursery bench: plants stand together by the light they want, and each kind of light
  has its own ground colour (yellow, sky blue, green, near-black), in the guide, on a plant's page and in
  *My plants*. See [design/plant-label.md](design/plant-label.md).
- **Icons:** one consistent open-licence icon set, e.g. [Lucide](https://lucide.dev/) (ISC) or
  [Phosphor](https://phosphoricons.com/) (MIT), plus custom plant/status icons in the same style.
- **Simplicity:** three main screens: *My plants*, *Add plant (camera)*, *Search/Encyclopedia*.
  Logging a care action takes at most two taps.
- **Accessibility:** [WCAG 2.2](https://www.w3.org/TR/WCAG22/) level AA (contrast, also for green on
  green; touch targets; screen-reader labels).
- **Platform guidelines:** follow Apple's [Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines/)
  for the iOS app.
- **Language:** Dutch first, with English as the second UI language. All strings go through i18n; nothing is hard-coded.

---

## 11. Privacy and security

- **GDPR / AVG compliance:** [GDPR text](https://eur-lex.europa.eu/eli/reg/2016/679/oj),
  Dutch regulator: [Autoriteit Persoonsgegevens](https://autoriteitpersoonsgegevens.nl/).
- **Data minimisation:** without an account we process **no** personal data on our servers. The only
  exception is the opt-in identification proxy (§7.1), which forwards a stripped photo and stores nothing.
  Mention the provider in the privacy statement and in the App Store privacy labels.
  With an account: only an e-mail address (or passkey), payment status and encrypted blobs.
- **No third-party trackers or analytics.** If usage statistics are ever needed, use privacy-friendly,
  cookieless, self-hosted tooling, and mention it in the privacy statement.
- **Local storage durability:**
  - Request persistent storage ([`StorageManager.persist()`](https://developer.mozilla.org/en-US/docs/Web/API/StorageManager/persist)).
  - Safari can evict script-writable storage of websites that are not used for 7 days
    ([WebKit tracking prevention](https://webkit.org/blog/10218/full-third-party-cookie-blocking-and-more/));
    installed home-screen web apps are exempt. Therefore encourage **installing the PWA** or the iOS app,
    and offer **export/backup** prominently.
- **Security headers** (CSP, HSTS, etc.) via Apache config or Cloudflare; see the
  [OWASP Secure Headers Project](https://owasp.org/www-project-secure-headers/).

---

## 12. Engineering conventions

- **Language:** English for code, comments, commits, issues and PRs (P1).
- **Commits:** [Conventional Commits](https://www.conventionalcommits.org/).
- **Versioning:** [Semantic Versioning](https://semver.org/); changelog per [Keep a Changelog](https://keepachangelog.com/).
- **Agent instructions:** [`AGENTS.md`](../AGENTS.md) at the repository root ([agents.md convention](https://agents.md/)) points to this charter.
- **Testing:** the care engine and the search ranking have unit tests with fixed fixtures. The
  identification model has an evaluation set with tracked accuracy (top-1 / top-5).
- **Performance budget:** first load of the app shell < 200 KB (gzip); ML models and the DB load lazily.
  Measure with [Lighthouse](https://developer.chrome.com/docs/lighthouse/overview).

---

## 13. Out of scope (for now)

- Social features, plant marketplaces, community feeds.
- Server-side AI of any kind that sees the user's personal context (care log, plant list, notes).
  Online species identification is the only, opt-in exception (§7.1).
- Ads or affiliate links.
- Smart-sensor / IoT integrations (could be considered later).

---

## 14. Open decisions

| # | Decision | Options | Notes |
|---|----------|---------|-------|
| D1 | ~~Code licence~~ | **Decided 2026-12-15:** PolyForm Noncommercial 1.0.0, source-available | `LICENSE` added (§3.2) |
| D2 | ~~Contributor terms~~ | **Decided 2026-12-15:** limited outside contributions; CLA agreed manually by the owner before merging | §3.3 |
| D13 | ~~Launch scope and order~~ | **Decided 2026-12-15:** release 1 = iOS + web, free and local-only; release 1.1 = paid E2E sync. **Amended 2026-12-16:** the Google Play app joins release 1 | ARCHITECTURE.md §12 |
| D16 | ~~Android / Google Play~~ | **Decided 2026-12-16:** the PWA as a Trusted Web Activity in Google Play. **Revised 2026-12-21:** a native Kotlin + Jetpack Compose app instead | [ADR 0016](adr/0016-native-android-app.md) (supersedes [0013](adr/0013-android-trusted-web-activity.md)) |
| D14 | ~~Subscription rules~~ | **Decided 2026-12-15:** one subscription for all platforms; 90-day retention after it ends; ~2 GB fair use | ARCHITECTURE.md §12 |
| D15 | ~~Launch content~~ | **Decided 2026-12-15:** 200–300 common plants, profiles compiled from public-source consensus with automated checks (owner review dropped the same day, see §8.4) | ARCHITECTURE.md §12 |
| D3 | Web framework | Proposed: Svelte 5 + SvelteKit (static) | [ARCHITECTURE.md](architecture/ARCHITECTURE.md) §10 |
| D4 | ~~iOS implementation~~ | **Decided 2026-12-15:** fully native SwiftUI; shares specs and data with the web app, not code | ARCHITECTURE.md §2 |
| D5 | ~~On-device identification model~~ | **Decided 2026-12-18:** both: a compact student (≤ 30 MB) distilled from BioCLIP 2, with BioCLIP as an opt-in download if the student misses BioCLIP's accuracy | [ADR 0015](adr/0015-on-device-identification-model.md), [spike](spikes/2026-12-18-d5-identification-model.md) |
| D6 | Sync price and billing period | — | Must cover hosting plus Apple's commission |
| D7 | Exact theme colours and logo | — | Design tokens file |
| D8 | ~~Online identification provider~~ | **Decided 2026-12-15:** Pl@ntNet API, free plan (500/day, commercial use allowed) | Quota shared by all users (§7.1) |
| D9 | ~~Local generative model~~ | **Decided 2026-12-15:** whatever the device/browser provides, template fallback; optional user-paid MCP later | §7.3 |
| D10 | ~~Copyright holder~~ | **Decided 2026-12-15:** Biemans Business Solutions | `LICENSE`, §3.4 |
| D11 | Where the legal details come from at build/run time | Untracked server config / environment variables / build secret | Keeps them out of the repo (§3.5) |
| D12 | ~~EU trader contact details on the App Store and Google Play~~ | **Decided 2026-12-18:** the company's registered address as it stands; no separate business address is available | Shown publicly on the EU product page of both stores (§3.5, §4.2). The stores take it from the owner's account; it still never goes in this repo |

---

## Appendix A — Original requirements traceability

The founder's original requirements (2026-12-15), numbered R1–R14, mapped to the sections above.

| Req | Original requirement (summary) | Section |
|-----|--------------------------------|---------|
| R1 | All code in English, despite Dutch users | P1, §12 |
| R2a | Public repository with proper licensing; personal use only, no making money from it | P2, §3 |
| R2b | Hosted on Infomaniak (Apache/PHP), proxied via Cloudflare, Porkbun as registrar | §5 |
| R3 | Will also be published in the App Store | §4 |
| R4 | Any AI runs locally on the user's device. *Clarified 2026-12-15:* this applies to the personal care-advice AI; species identification may use an online service on opt-in | P5, §7.1, §7.3, §8.2 |
| R5 | Same model as mijnenquete.nl: logic free, pay only if we handle your data | P6, §9 |
| R6 | No account needed; local on iPhone, never synced; paid account for cross-device sync, with a clear explanation why | P3, P4, P7, §7.6, §9 |
| R7 | Neatly designed, simple, nice icons, dark green theme | P8, §10 |
| R8 | Add a plant by photo; AI suggests the species; if unsure, the user picks from a list | §7.1 |
| R9 | General care information (watering, soil moisture, "dry feet", etc.) | §7.2 |
| R10 | Enrichment with plant-specific symptoms, from the photo or from the user | §7.3 |
| R11 | Store plants and quick-log events (watering, repotting, …) to drive recommendations | §7.4 |
| R12 | Large, always-available, fast plant DB with semantic search | §8.1, §8.2 |
| R13 | Continuously updated from external sources | §8.4 |
| R14 | Challenge expensive apps by offering the logic for free | §1, §9 |
| R15 | *Added 2026-12-16:* also published in the Google Play Store | §4, §4.2 |
