# Red je plant — Security Design

> **Status:** design for approval · **Date:** 2026-12-15
> Companion to [ARCHITECTURE.md](ARCHITECTURE.md). Principles: **proven primitives and libraries only**,
> **post-quantum resistant where data must stay secret for years**, and **the server never sees user data**.

---

## 1. Security goals

1. **Confidentiality of user data.** Plants, notes, care logs and photos are readable only on the user's own devices,
   including when synced. A database dump, a hosting compromise or a subpoena yields ciphertext only.
2. **Resistance to "harvest now, decrypt later".** Synced data must stay confidential even if an
   adversary stores it today and has a cryptographically relevant quantum computer later.
3. **Integrity of what the apps download** (plant DB, models, web code).
4. **Garden integrity.** Only who has the plant code can sync or manage billing.
5. **Availability of the free features.** They work offline and do not depend on our server.
6. **Privacy by design** under the GDPR/AVG (charter §11), including minimal collection.

## 2. Threat model

### 2.1 Assets
| Asset | Where | Sensitivity |
|-------|-------|-------------|
| User plant data, notes, photos | Device; server (ciphertext, sync only) | Personal |
| Plant code and the keys from it | Devices; paper | Critical |
| Payment status | Server, Stripe, Apple, Google | Personal |
| Plant DB, models, web code | Server/CDN, devices | Integrity-critical |
| API keys (Stripe, Apple, Google), Stripe webhook signing secret, DB credentials, legal details | Untracked server config | Secret |

### 2.2 Adversaries
- **Network attacker**, including one recording traffic for later quantum decryption.
- **Server-side attacker:** a compromised Infomaniak account, SQL injection, a leaked backup, a rogue insider.
- **Malicious web content:** XSS or a compromised npm dependency.
- **Abusive clients:** filling the server with gardens.
- **Device thief** (a locked or unlocked phone).
- **Supply chain:** a compromised dependency or CI workflow in this public repo.

### 2.3 Trust boundaries

```mermaid
flowchart LR
  subgraph T1["Trusted: user's device"]
    APP["App + local DBs + plant code"]
  end
  subgraph T2["Semi-trusted: transport + edge"]
    CF["Cloudflare (TLS terminates here)"]
  end
  subgraph T3["Untrusted for content: our server"]
    API["PHP API"]
    DB[("MariaDB: ciphertext,<br/>billing state")]
  end
  subgraph T4["Third parties"]
    PAY["Stripe / Apple / Google"]
  end
  APP -- "TLS 1.3 hybrid PQ" --> CF
  CF -- "TLS (PQ if origin supports)" --> API
  API --> DB
  API --> PAY
```

Cloudflare and our server are trusted for **availability and billing**, not for **content**. User
content is end-to-end encrypted before it leaves the device.

---

## 3. Post-quantum posture

The NIST post-quantum standards are [FIPS 203 (ML-KEM)](https://csrc.nist.gov/pubs/fips/203/final),
[FIPS 204 (ML-DSA)](https://csrc.nist.gov/pubs/fips/204/final) and
[FIPS 205 (SLH-DSA)](https://csrc.nist.gov/pubs/fips/205/final). The migration timeline is in
[NIST IR 8547](https://csrc.nist.gov/pubs/ir/8547/ipd).

The guiding fact: quantum computers break today's **public-key** algorithms (RSA, ECDH, ECDSA). For
**symmetric** algorithms they at most halve the effective key strength, via Grover's algorithm, so
256-bit symmetric keys stay safe. The design therefore **keeps public-key cryptography out of the data
path**, and uses PQ public-key algorithms only where public-key crypto is unavoidable.

| Component | Algorithm | Quantum status | Notes |
|-----------|-----------|----------------|-------|
| Synced data at rest | XChaCha20-Poly1305, 256-bit keys | ✅ resistant | Symmetric only, no key exchange needed |
| Plant code → key | Argon2id ([RFC 9106](https://www.rfc-editor.org/rfc/rfc9106)) | ✅ resistant | Grover gives no meaningful speed-up against memory-hard KDFs |
| Key derivation | BLAKE2b (libsodium `crypto_kdf`) | ✅ resistant | |
| Plant code to a new device by QR code | X25519, XChaCha20-Poly1305 | ✅ against the server | The public key is only in the QR code; the sealed code exists for 10 minutes ([ADR 0025](../adr/0025-devices-and-reversed-qr.md)) |
| Browser → Cloudflare | TLS 1.3 hybrid **X25519MLKEM768** | ✅ hybrid PQ | Enabled by Cloudflare for clients that support it ([Cloudflare PQ docs](https://developers.cloudflare.com/ssl/post-quantum-cryptography/)) |
| iOS app → Cloudflare | TLS 1.3 hybrid X25519MLKEM768 | ✅ hybrid PQ | iOS 26 networking offers it by default; verified in Phase 0 (see §10) |
| Cloudflare → Infomaniak | TLS 1.3 | ⚠️ depends on the origin | PQ only if Infomaniak's TLS stack supports ML-KEM (e.g. OpenSSL ≥ 3.5); verify in Phase 0. Content is E2E-encrypted, so the impact is limited to metadata and billing |
| Plant DB/model integrity (iOS) | **ML-DSA-65** signature ([CryptoKit `MLDSA65`](https://developer.apple.com/documentation/cryptokit/mldsa65), iOS 26+), signed in CI with [OpenSSL 3.5](https://openssl-library.org/news/openssl-3.5-notes/) | ✅ PQ | Public key pinned in the app; interop proven by a conformance vector |
| Web code + data integrity | TLS + SHA-384 hashes in the manifest, plus Subresource Integrity | ✅ via hybrid TLS | A signature adds nothing on the web: whoever can alter the manifest can alter the JS |
| Access to the server | 256-bit secret; stored as SHA-256 hash | ✅ resistant | |

**Re-evaluation:** this table is reviewed yearly, and whenever WebCrypto, WebAuthn or Infomaniak gain
PQ support. Algorithms are **versioned** in every stored format (§5.4), so they can be migrated.

---

## 4. Access

There are no accounts, passwords or sessions ([ADR 0022](../adr/0022-sync-with-a-plant-code.md)). A garden is opened with a **plant code**: 112 random bits and a check of 8 bits, written
as twelve plant names. The device derives from it an id and a 256-bit secret for the server, separate from the encryption keys.

- **The server stores `SHA-256(secret)`.** Every request carries the id and the secret in the `Authorization` header. There are no cookies, so no CSRF.
- An unknown garden and a wrong secret give the same answer.
- **Who has the code has everything.** After somebody else saw it, the garden moves to a new code ([SPEC §7](../../shared/sync/SPEC.md)).
- **A device can be removed** ([SPEC §9](../../shared/sync/SPEC.md)): the server refuses its id, and its app deletes the code. This stops an app, not somebody who took the code out of it.
- **Handing the code to a new device** ([SPEC §10](../../shared/sync/SPEC.md)) needs a tap on the device that has it, and shows what the other one gets.
- **Abuse:** at most 20 new gardens a day from one address, counted with a keyed hash that is removed the day after. Nothing can be stored without a subscription.

---

## 5. End-to-end encryption (sync)

The exact formats are in [`shared/sync/SPEC.md`](../../shared/sync/SPEC.md). All algorithms are those of libsodium; the libraries per platform are in
[ADR 0022](../adr/0022-sync-with-a-plant-code.md), and all are tested against vectors made by libsodium.

### 5.1 Key hierarchy

```mermaid
flowchart TB
  CODE["Plant code (112 random bits)<br/>on the user's devices, or on paper"] -- "Argon2id, t=3, m=64 MiB" --> ROOT["root (32 B)"]
  ROOT -- "crypto_kdf 'rjp_sync' 1, 2" --> AUTH["garden id + secret<br/>(to the server)"]
  ROOT -- "3" --> REC["record key: XChaCha20-Poly1305"]
  ROOT -- "4" --> NAME["name key: hides record ids"]
  ROOT -- "5" --> PIC["photo key: XChaCha20-Poly1305"]
```

- The code is random, not chosen, so there is no weak one. Argon2id has a fixed salt, because the code alone must be enough on a new device.
- The server **never** receives the code, `root` or keys 3 to 5.

### 5.2 Record encryption
- `crypto_aead_xchacha20poly1305_ietf_encrypt` ([construction](https://doc.libsodium.org/secret-key_cryptography/aead/chacha20-poly1305/xchacha20-poly1305_construction)),
  random 24-byte nonce per encryption. With 192-bit nonces, random nonces are safe.
- **Associated data** = `"rjp-rec-v1" ‖ name ‖ version`. This binds ciphertext to its
  record, so the server cannot swap or replay records between names.
- **Names:** the server sees a keyed hash instead of the record id, because a UUIDv7 holds the time at which it was made.
- **Sizes** are rounded up to 256 bytes. The server still sees how many records there are, when they change, and which ones are photos.
- **The version is assigned by the client:** `base + 1`, so it is known when the record
  is encrypted. The server accepts a push only if its stored version equals `base`.
- **Rollback by the server (accepted, limited risk):** a malicious server could withhold updates or
  serve an older version. Clients remember the highest version they have seen per record and
  **reject lower versions**. A server could still hide brand-new records from a device. Detecting
  that would need a signed log with a public key per device, which adds complexity and non-PQ
  signatures. This is accepted for plant-care data and recorded as a known limitation.
- The plaintext is a JSON object holding the record type, all fields and the HLC timestamp.

### 5.3 Photos
- One encrypted file per photo, with the photo key and a random nonce. A photo is at most 2 MiB, so it does not have to be streamed.
- Deleting a photo deletes its file.

### 5.4 Formats are versioned
Every ciphertext starts with a 1-byte format version. Version `0x01` is defined in
`shared/sync/SPEC.md`. New algorithms get a new version; clients read all known versions.

### 5.5 Key lifecycle
| Event | Action |
|-------|--------|
| First device | Make the code and show it; the user keeps it |
| New device | Scan the QR code of another device, let another device scan its QR code, or type the code |
| Lost device | Remove it from the list: its app deletes the code when it next connects |
| A code somebody saw, or could have | A new code: everything is encrypted again, the subscription moves along, the old garden is deleted (SPEC §7) |
| Lost code *and* no device left | Data is **unrecoverable**. The app says this when it shows the code |
| Deleting | The server deletes everything immediately; Infomaniak's daily backups expire after 7 days. A single deleted plant stays as an encrypted tombstone |
| Subscription ends | Storing stops; device data untouched; the ciphertext can be read for 90 days, then it is deleted |

### 5.6 Keys on the device
- **iOS:** in the Keychain (`…AfterFirstUnlockThisDeviceOnly`), so excluded from backups. The user DB is protected by iOS
  [Data Protection](https://developer.apple.com/documentation/foundation/nsfileprotectiontype)
  (`completeUntilFirstUserAuthentication`, so that reminders still work).
- **Android:** encrypted with a key from the Android Keystore, in no-backup storage.
- **Web:** in the user DB, protected by the origin sandbox and a strict CSP (§7), like the plants themselves.
- **Without sync** there are no keys. The data is protected by the OS or browser sandbox.

---

## 6. Server security

### 6.1 Data held (MariaDB, all IDs `BINARY(16)` UUIDs)
| Table | Contents | Personal? |
|-------|----------|-----------|
| `garden` | id, SHA-256 of the secret, `billing_ref`, counters, created-at | Pseudonymous |
| `sync_record` | keyed hash of the record id, seq, version, ciphertext | Ciphertext |
| `sync_photo` + files in `.deploy/photos/` | keyed hash of the photo id, size, ciphertext | Ciphertext |
| `subscription` | provider (`stripe`/`apple`/`google`/`gift`), external id, access until, renews | Yes: the provider knows who it is |
| `sync_device` | random id, ciphertext (name, last seen), or that it was removed | Pseudonymous |
| `sync_pair` | hash of a public key, sealed plant code, at most 10 minutes | Ciphertext |
| `photo_vote` | photo of the plant guide, a random number that is another one for every photo, like or dislike | No: votes of one person cannot be put together |
| `rate_limit` | keyed hash of an address, one day | Pseudonymous, one day |

### 6.2 Controls
- **Verification standard:** [OWASP ASVS](https://owasp.org/www-project-application-security-verification-standard/)
  Level 2 for the API; [OWASP MASVS](https://owasp.org/www-project-mobile-app-security/) L1 for the iOS app.
- **Queries:** PDO with prepared statements only, no string-built SQL. The DB user has only the privileges the app needs.
- **Input:** every request is validated by hand against `shared/sync/SPEC.md`, with size limits per endpoint.
- **Only `server/site/public/` is web-reachable.** Everything else is outside the document root, or denied by `.htaccess`.
- **Secrets:** untracked `.deploy/*.php` on the server (examples committed as `server/site/*.example.php`).
- **Logs:** no request bodies, no tokens. IPs are kept at most 7 days, for abuse handling only.
- **Payments:**
  - Stripe webhooks are accepted only with a valid `Stripe-Signature` header, checked with the endpoint's
    signing secret and a timestamp tolerance ([Stripe webhook signatures](https://docs.stripe.com/webhooks#verify-events)).
    Events are processed idempotently by event id, and the server **re-fetches the subscription from the
    Stripe API** before changing an entitlement, so out-of-order events cannot downgrade or upgrade wrongly.
  - The web app never sees card details: payment runs on Stripe Checkout, and plan changes and
    cancellation on the Stripe customer portal.
  - Apple purchases are confirmed by calling the
    [App Store Server API](https://developer.apple.com/documentation/appstoreserverapi), not by trusting client claims.
  - [App Store Server Notifications V2](https://developer.apple.com/documentation/appstoreservernotifications)
    trigger such a re-check.
- **Backups:** Infomaniak backups contain only ciphertext for user content; access to the hosting
  account is protected by MFA.

---

## 7. Client security

- **Web:**
  - A strict [Content Security Policy](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/CSP): `default-src 'self'`,
    no inline scripts, `connect-src` limited to our own origin, `wasm-unsafe-eval` only where SQLite/ONNX need it.
  - No third-party scripts; no analytics SDKs.
  - Cross-origin isolation (COOP/COEP) is used **only if** SQLite WASM or ONNX needs threads.
  - Further headers: HSTS (with preload), `X-Content-Type-Options`, `Referrer-Policy: no-referrer`,
    `Permissions-Policy` (camera only for our own pages, to scan a QR code), COOP/COEP where OPFS/WASM threads need them.
  - Dependencies pinned with a lockfile; `npm audit` in CI.
- **iOS:**
  - App Transport Security on, no exceptions; no third-party SDKs.
  - Photos are taken in-app and stripped of metadata before any upload.
- **Downloaded data:** the plant DB and models are verified (SHA-384 always; in the native apps also the ML-DSA-65
  manifest signature) *before* use. The native apps also refuse a release that is older than the data they have. A failed check keeps the previous version.

---

## 8. Supply chain and repository

- Branch protection on `main`: pull requests, passing CI, no force-push (after the initial bootstrap).
- [Dependabot](https://docs.github.com/en/code-security/dependabot) for npm, Composer, Swift Package Manager, pip and GitHub Actions.
- GitHub Actions pinned to commit SHAs; least-privilege `permissions:` per workflow; no secrets in
  `pull_request` workflows from forks.
- [GitHub secret scanning and push protection](https://docs.github.com/en/code-security/secret-scanning)
  enabled. `AGENTS.md` forbids committing legal details or secrets.
- **GitHub secrets: only where nothing else works.** Deploys use OIDC (§8.1); server credentials live only in
  `~/sites/redjeplant.env`; releases use the per-job `GITHUB_TOKEN`. The single planned exception (owner's
  decision, 2026-12-15):
  - The ML-DSA-65 signing key for plant-DB releases is an **environment secret** of the `data-release` environment.
  - That environment has the owner as **required reviewer**, and only `main` may deploy to it.
  - The key is passed via `env:` to the one signing step only: never into the whole job, never through `${{ }}` in a
    `run:` line, and never in a workflow triggered by `pull_request_target`.
  - Rotation: a new key pair ships in an app update first; the old public key stays trusted until that update is
    the minimum version; then the old secret is deleted.
- Release artifacts get SHA-384 checksums and
  [build provenance attestations](https://docs.github.com/en/actions/security-for-github-actions/using-artifact-attestations).

### 8.1 Deploy trust (web + API)

Design: [deploy pipeline](../superpowers/specs/2026-12-15-deploy-pipeline-design.md).
- **Who may deploy:** only a GitHub OIDC token, signed by GitHub with RS256 and checked against GitHub's published
  keys, whose claims say:
  - repository id `1497529178` and owner id `357841332`;
  - `refs/heads/main`, environment `production`, workflow `deploy.yml@refs/heads/main`;
  - event `push` or `workflow_dispatch`.

  The token lives at most 10 minutes, and its `jti` is refused a second time. **No shared secret exists**:
  nothing in GitHub can log in to the server.
- **What gets deployed:** only the commit named in the verified token. The server downloads that release from
  GitHub over verified TLS. It accepts the bytes only if they match the sha256 sent by the same authenticated
  workflow run, so an asset swapped on GitHub afterwards is refused.
- **How it is unpacked:** a strict ustar reader that accepts only regular files and folders under `public/` and
  `src/` plus `REVISION`. No links, no `..`, at most 5,000 entries and 200 MiB. The release only goes live through an
  atomic symlink switch, so a failure never leaves a half-deployed site.
- **Blast radius:** the hook can only switch between releases that GitHub built from `main`. Taking over the deploy
  route needs write access to `main` (protected by branch rules and CODEOWNERS for `.github/`).
- **Residual risk:** whoever controls `main` controls production. That is accepted, and is the same for every CI/CD setup.
- **Cloudflare:** WAF skip rules exempt `POST /deploy-hook`, `/v1/sync/` and `/v1/billing/` from bot checks, which programs cannot
  solve; all three authenticate every request themselves. A new zone in this Cloudflare account must also be exempted from the Zero Trust setting
  "Block traffic to all domains in this account" (§10).

---

## 9. Privacy

- **Without sync:** no feature sends a user's content to our servers. Identification runs on the device
  ([ADR 0017](../adr/0017-on-device-identification-only.md)).
- **With sync:** ciphertext, the state of the subscription, and what a request always brings (§6.1). No name or e-mail address.
  This is listed in the privacy statement, along with Stripe, Apple, Google, Cloudflare and Infomaniak as processors/recipients.
- **Rights:** the user sees everything in the app, and deletes it there (immediate). We cannot read it, so we cannot hand it over either.
- **App Store privacy label:** "Data Not Collected" without sync.

---

## 10. Verification checklist (per phase)

- [x] Phase 0 (2026-12-15): Cloudflare's edge negotiates `X25519MLKEM768` for redjeplant.nl. Verified with
      `openssl s_client -groups X25519MLKEM768` (OpenSSL 3.5.7): "Negotiated TLS1.3 group: X25519MLKEM768".
      Nameservers point to Cloudflare.
- [x] Phase 0 (2026-12-15): `https://redjeplant.nl/cdn-cgi/trace` shows `kex=X25519MLKEM768` in the owner's browser (confirmed by the owner). Re-check from the iOS app in Phase 4.
- [x] Phase 0 (2026-12-15): Infomaniak origin TLS checked. TLS 1.3 works, but the host runs **OpenSSL 1.1.1w**. A handshake offering only `X25519MLKEM768` is refused, so
      **Cloudflare → origin is not post-quantum**. As §3 expects, the impact is limited to metadata and billing, because user
      content is end-to-end encrypted. Re-check yearly, or when Infomaniak upgrades OpenSSL (≥ 3.5).
- [x] Phase 0 (2026-12-15): origin certificate and **Full (strict)** work; redjeplant.nl and www answer 200 through
      Cloudflare. Correction: an earlier note said the origin certificate verified for redjeplant.nl; that check covered
      the chain only, and the origin then served Infomaniak's default `preview.infomaniak.website` certificate. Now it
      serves a Let's Encrypt certificate for redjeplant.nl and www. Two blockers, both on the Cloudflare side:
      1. `403 error code: 1050` on every request: the account's Zero Trust setting **"Block traffic to all domains in
         this account"** (`deny_unmatched_requests`). Fixed by exempting redjeplant.nl. A new zone in this account
         must be exempted (or get an Access application) before it can serve traffic.
      2. `525` after that: the zone's origin post-quantum setting was **"Requires TLS 1.3 and only sends post-quantum
         algorithms"**, which the origin's OpenSSL 1.1.1w refuses (see the line above). Fixed by setting it back to
         `supported` (`origin_pqe`), which offers PQ and falls back to X25519. Do not switch it to PQ-only until
         Infomaniak runs OpenSSL ≥ 3.5.
- [x] Phase 0 (2026-12-15): SSH to the hosting account offers **no post-quantum key exchange** (OpenSSH warning). This is the admin
      channel only; use key-based login and short-lived accounts, and re-check when Infomaniak upgrades.
- [x] Phase 0 (2026-12-15): `server/tools/env-check.php` on Infomaniak: PHP 8.4.27 with sodium, pdo_mysql, mbstring, intl, openssl and curl; Argon2id available. MariaDB client 10.11.
- [x] Phase 0 (2026-12-15): Apache follows symlinks inside the site directory (a test link served 200). Whether the document
      root *itself* can be a `current` symlink is decided when the deploy workflow is set up (Phase 3).
- [ ] Phase 1: crypto conformance vectors pass in Swift and TypeScript; ML-DSA-65 signature from OpenSSL 3.5 verifies in CryptoKit
- [ ] Before sync launch: ASVS L2 self-assessment, MASVS L1 checklist, and an external review of the crypto spec
- [ ] Before App Store launch: privacy label, privacy statement, DSA trader details (charter §3.5)

## 11. Incident response (summary)

Rotate server secrets; notify the Autoriteit Persoonsgegevens within 72 hours if
personal data is involved (GDPR Art. 33); inform users. Because content is end-to-end encrypted, a
server breach mainly exposes billing state. Contact for reports: see `SECURITY` policy (to add in Phase 0).
