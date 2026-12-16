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
4. **Account integrity.** Only the user can sign in, sync or manage billing.
5. **Availability of the free features.** They work offline and do not depend on our server.
6. **Privacy by design** under the GDPR/AVG (charter §11), including minimal collection.

## 2. Threat model

### 2.1 Assets
| Asset | Where | Sensitivity |
|-------|-------|-------------|
| User plant data, notes, photos | Device; server (ciphertext, sync only) | Personal |
| Account Data Key (ADK) | Device only | Critical |
| Passphrase / recovery key | User's head / paper | Critical |
| E-mail address, passkey public keys, sessions | Server | Personal |
| Payment status | Server, Stripe, Apple, Google | Personal |
| Plant DB, models, web code | Server/CDN, devices | Integrity-critical |
| API keys (Pl@ntNet, Stripe, Apple, Google), Stripe webhook signing secret, DB credentials, legal details | Untracked server config | Secret |

### 2.2 Adversaries
- **Network attacker**, including one recording traffic for later quantum decryption.
- **Server-side attacker:** a compromised Infomaniak account, SQL injection, a leaked backup, a rogue insider.
- **Malicious web content:** XSS or a compromised npm dependency.
- **Abusive clients:** quota draining on the identification proxy, credential stuffing, spam sign-ups.
- **Device thief** (a locked or unlocked phone).
- **Supply chain:** a compromised dependency or CI workflow in this public repo.

### 2.3 Trust boundaries

```mermaid
flowchart LR
  subgraph T1["Trusted: user's device"]
    APP["App + local DBs + ADK"]
  end
  subgraph T2["Semi-trusted: transport + edge"]
    CF["Cloudflare (TLS terminates here)"]
  end
  subgraph T3["Untrusted for content: our server"]
    API["PHP API"]
    DB[("MariaDB: ciphertext,<br/>accounts, billing")]
  end
  subgraph T4["Third parties"]
    PN["Pl@ntNet (stripped photo only)"]
    PAY["Stripe / Apple / Google"]
  end
  APP -- "TLS 1.3 hybrid PQ" --> CF
  CF -- "TLS (PQ if origin supports)" --> API
  API --> DB
  API --> PN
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
| Passphrase → key | Argon2id ([RFC 9106](https://www.rfc-editor.org/rfc/rfc9106)) | ✅ resistant | Grover gives no meaningful speed-up against memory-hard KDFs |
| Key derivation | BLAKE2b (libsodium `crypto_kdf`) | ✅ resistant | |
| Browser → Cloudflare | TLS 1.3 hybrid **X25519MLKEM768** | ✅ hybrid PQ | Enabled by Cloudflare for clients that support it ([Cloudflare PQ docs](https://developers.cloudflare.com/ssl/post-quantum-cryptography/)) |
| iOS app → Cloudflare | TLS 1.3 hybrid X25519MLKEM768 | ✅ hybrid PQ | iOS 26 networking offers it by default; verified in Phase 0 (see §10) |
| Cloudflare → Infomaniak | TLS 1.3 | ⚠️ depends on the origin | PQ only if Infomaniak's TLS stack supports ML-KEM (e.g. OpenSSL ≥ 3.5); verify in Phase 0. Content is E2E-encrypted, so the impact is limited to metadata and billing |
| Plant DB/model integrity (iOS) | **ML-DSA-65** signature ([CryptoKit `MLDSA65`](https://developer.apple.com/documentation/cryptokit/mldsa65), iOS 26+), signed in CI with [OpenSSL 3.5](https://openssl-library.org/news/openssl-3.5-notes/) | ✅ PQ | Public key pinned in the app; interop proven by a conformance vector |
| Web code + data integrity | TLS + SHA-384 hashes in the manifest, plus Subresource Integrity | ✅ via hybrid TLS | A signature adds nothing on the web: whoever can alter the manifest can alter the JS |
| Sign-in | Passkeys (WebAuthn, ECDSA P-256) | ❌ not PQ | Accepted risk: authentication is not "harvest now, decrypt later". A forged login yields only ciphertext. Move to PQ when WebAuthn/platforms support it |
| Session tokens | 256-bit random; stored as SHA-256 hash | ✅ resistant | |
| E-mail codes | 8 characters (~40 bits); stored as HMAC-SHA-256 with a server-side secret key | ✅ resistant | The secret key (in untracked config) prevents offline guessing from a DB dump alone |

**Re-evaluation:** this table is reviewed yearly, and whenever WebCrypto, WebAuthn or Infomaniak gain
PQ support. Algorithms are **versioned** in every stored format (§5.4), so they can be migrated.

---

## 4. Authentication and sessions

- **Primary:** passkeys ([WebAuthn Level 3](https://www.w3.org/TR/webauthn-3/)); on iOS via
  AuthenticationServices with an [associated domain](https://developer.apple.com/documentation/xcode/supporting-associated-domains).
  Server-side verification with [webauthn-framework](https://github.com/web-auth/webauthn-framework).
- **Fallback and recovery:** an e-mail one-time code. 8 characters from an unambiguous 32-character
  alphabet, valid for 10 minutes, at most 5 attempts, single use. Stored as
  `HMAC-SHA-256(server_secret, code)`, so a database dump alone is not enough to guess it offline.
- **No passwords for login.** The passphrase in §5 is *only* for encryption and is **never sent** to the server.
- **Sessions** ([OWASP Session Management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)):
  opaque 256-bit random tokens; the server stores `SHA-256(token)`.
  - Web: cookie `__Host-rjp_session`; `Secure; HttpOnly; SameSite=Strict; Path=/`.
  - iOS: bearer token in the Keychain (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`).
  - Idle timeout 30 days, absolute timeout 180 days; users can list and revoke sessions per device.
- **CSRF:** `SameSite=Strict` plus an `Origin` header check on every state-changing request.
- **Abuse protection:**
  - Cloudflare WAF and rate-limiting rules, plus per-account and per-IP limits in PHP (using `CF-Connecting-IP`).
  - [Cloudflare Turnstile](https://developers.cloudflare.com/turnstile/) on web sign-up and on the
    identify endpoint. Turnstile loads a script and iframe from `challenges.cloudflare.com`; this is
    the **only** allowed third party, permitted by the CSP **only on the pages that need it** (§7).
  - [App Attest](https://developer.apple.com/documentation/devicecheck/establishing-your-app-s-integrity)
    for the same endpoints from iOS. App Attest requires the server to store, per app installation,
    the attested key ID, its public key and a counter (table `app_attest_key`). This record is **not
    linked to an account or to photos**, and is deleted after 180 days of inactivity. It is a
    pseudonymous per-installation identifier and must be considered for the App Store privacy label (§9).

---

## 5. End-to-end encryption (sync)

Modelled on proven password-manager designs: a random data key, wrapped by keys derived from user
secrets. **All primitives come from libsodium** ([docs](https://doc.libsodium.org/)), used through
[swift-sodium](https://github.com/jedisct1/swift-sodium) on iOS and the
[libsodium.js](https://github.com/jedisct1/libsodium.js) *sumo* build (which includes Argon2id) on the web.

### 5.1 Key hierarchy

```mermaid
flowchart TB
  PP["Passphrase (user)"] -- "Argon2id<br/>salt 16 B, t=3, m=64 MiB" --> KEKP["KEK_pass (32 B)"]
  RK["Recovery key (32 B random,<br/>shown once as printable code)"] --> KEKR["KEK_recovery"]
  ADK["Account Data Key, ADK<br/>(32 B random, created on first device)"]
  KEKP -- "wraps (XChaCha20-Poly1305)" --> W1["wrapped_adk_pass"]
  KEKR -- "wraps" --> W2["wrapped_adk_recovery"]
  ADK -.-> W1 & W2
  ADK -- "crypto_kdf ctx 'rjp_recs'" --> RKEY["Record key"]
  RKEY --> REC["Each record: XChaCha20-Poly1305<br/>random 24 B nonce"]
  REC -- "photo record contains" --> PK["Per-photo key (32 B random)"]
  PK --> PH["Photo blob: secretstream"]
```

- The **server stores** `wrapped_adk_pass`, `wrapped_adk_recovery`, the salt and the KDF parameters
  (the `key_bundle` table). It **never** receives the passphrase, the recovery key or the ADK.
- Downloading the key bundle requires an authenticated session, so an attacker without a DB dump
  cannot even start an offline passphrase-guessing attack.
- **Argon2id parameters:** t=3, m=64 MiB, p=1 (libsodium always uses p=1). This is well above
  [OWASP's minimum](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)
  (m=19 MiB, t=2) and still fast enough on phones. Both apps use libsodium, so they produce identical
  keys. Parameters are stored per bundle, so they can be raised later.
- **Passphrase rules:** at least 12 characters, checked against a local list of common passwords.
  The app offers a generated passphrase.

### 5.2 Record encryption
- `crypto_aead_xchacha20poly1305_ietf_encrypt` ([construction](https://doc.libsodium.org/secret-key_cryptography/aead/chacha20-poly1305/xchacha20-poly1305_construction)),
  random 24-byte nonce per encryption. With 192-bit nonces, random nonces are safe.
- **Associated data** = `"rjp-rec-v1" ‖ record_uuid ‖ record_version`. This binds ciphertext to its
  record, so the server cannot swap or replay records between IDs.
- **`record_version` is assigned by the client:** `base_version + 1`, so it is known when the record
  is encrypted. The server accepts a push only if its stored version equals `base_version`.
- **Rollback by the server (accepted, limited risk):** a malicious server could withhold updates or
  serve an older version. Clients remember the highest version they have seen per record and
  **reject lower versions**. A server could still hide brand-new records from a device. Detecting
  that would need a signed log with a public key per device, which adds complexity and non-PQ
  signatures. This is accepted for plant-care data and recorded as a known limitation.
- The plaintext is a JSON object holding the record type, all fields and the HLC timestamp.

### 5.3 Photos (blobs)
- A random 32-byte key per photo, used with `crypto_secretstream_xchacha20poly1305` (chunked, so large files stream).
- The per-photo key is stored *inside* the encrypted `photo` record, so deleting the record also destroys access to the photo.

### 5.4 Formats are versioned
Every ciphertext starts with a 1-byte format version. Version `0x01` is defined in
`shared/crypto/SPEC.md`. New algorithms get a new version; clients read all known versions.

### 5.5 Key lifecycle
| Event | Action |
|-------|--------|
| First sync device | Generate ADK and recovery key; the user stores the recovery key; upload the wrapped bundle |
| New device | Sign in with a passkey, download the bundle, enter the passphrase (or recovery key), store the ADK locally |
| Passphrase change | Re-wrap the ADK only; no data is re-encrypted |
| Suspected compromise | Rotate the ADK: new key, re-encrypt all records. Photo blobs keep their own keys, which live inside the (re-encrypted) photo records, so blobs are re-encrypted only if a photo key itself may have leaked |
| Lost passphrase *and* recovery key | Data is **unrecoverable**. This is stated clearly at sign-up |
| Account deletion | Server deletes everything immediately; backups expire within 30 days |
| Subscription ends | Sync stops; device data untouched; server ciphertext kept 90 days (reminder e-mails), then deleted as above |

### 5.6 Keys on the device
- **iOS:** the ADK is in the Keychain (`…AfterFirstUnlockThisDeviceOnly`), so it is excluded from
  backups and never leaves the device. The user DB is protected by iOS
  [Data Protection](https://developer.apple.com/documentation/foundation/nsfileprotectiontype)
  (`completeUntilFirstUserAuthentication`, so that reminders still work).
- **Web:** the ADK is in IndexedDB, protected by the origin sandbox and a strict CSP (§7). An optional
  "lock on this device" setting keeps only the passphrase-wrapped ADK and asks for the passphrase per session.
- **Local-only users** (no account) have no ADK. Their data is protected by the OS or browser sandbox.

---

## 6. Server security

### 6.1 Data held (MariaDB, all IDs `BINARY(16)` UUIDs)
| Table | Contents | Personal? |
|-------|----------|-----------|
| `account` | id, e-mail, verified-at, plan status, created-at | Yes (e-mail) |
| `passkey_credential` | credential ID, public key, sign count, transports | Pseudonymous |
| `session` | id, account_id, `token_hash`, device label, created/last-seen/expires | Yes |
| `email_code` | id, account_id, `code_hash`, expires, attempts | Yes, short-lived |
| `key_bundle` | wrapped ADKs, salt, KDF params, format version | Ciphertext |
| `sync_record` | record id, account id, seq, version, ciphertext, size, updated-at | Ciphertext |
| `blob` | id, account id, size, SHA-256 of ciphertext, storage path | Ciphertext |
| `subscription` | provider (`stripe`/`apple`/`google`), external id, status, period end | Yes |
| `identify_quota` | date, count | No |
| `app_attest_key` | key ID, public key, counter, last-used (per iOS installation, not linked to an account) | Pseudonymous |

### 6.2 Controls
- **Verification standard:** [OWASP ASVS](https://owasp.org/www-project-application-security-verification-standard/)
  Level 2 for the API; [OWASP MASVS](https://owasp.org/www-project-mobile-app-security/) L1 for the iOS app.
- **Queries:** PDO with prepared statements only, no string-built SQL. The DB user has only the privileges the app needs.
- **Input:** every request is validated against `shared/api/openapi.yaml`; unknown fields are rejected; size limits per endpoint.
- **Only `server/public/index.php` is web-reachable.** Everything else is outside the document root, or denied by `.htaccess`.
- **Secrets:** untracked `server/config/*.php` on the server (examples committed as `*.example.php`).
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
- **Identify proxy:** stores nothing and does not log photos; it counts the daily quota; the request size is capped (e.g. 2 MB).
- **Backups:** Infomaniak backups contain only ciphertext for user content; access to the hosting
  account is protected by MFA.

---

## 7. Client security

- **Web:**
  - A strict [Content Security Policy](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/CSP): `default-src 'self'`,
    no inline scripts, `connect-src` limited to our own origin, `wasm-unsafe-eval` only where SQLite/ONNX need it.
    The sign-up and identify pages additionally allow `https://challenges.cloudflare.com` in
    `script-src` and `frame-src` for Turnstile.
  - No third-party scripts other than Turnstile on those pages; no analytics SDKs.
  - Cross-origin isolation (COOP/COEP) is used **only if** SQLite WASM or ONNX needs threads. If it
    clashes with Turnstile, those pages run without isolation, using the single-threaded builds.
  - Further headers: HSTS (with preload), `X-Content-Type-Options`, `Referrer-Policy: no-referrer`,
    `Permissions-Policy` (camera only on the identify page), COOP/COEP where OPFS/WASM threads need them.
  - Dependencies pinned with a lockfile; `npm audit` in CI.
- **iOS:**
  - App Transport Security on, no exceptions; no third-party SDKs.
  - Photos are taken in-app and stripped of metadata before any upload.
  - App Attest for proxy calls.
- **Downloaded data:** the plant DB and models are verified (SHA-384 always; on iOS also the ML-DSA-65
  manifest signature) *before* use. A failed check keeps the previous version.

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
  `src/` plus `REVISION`. No links, no `..`, at most 5,000 entries and 100 MiB. The release only goes live through an
  atomic symlink switch, so a failure never leaves a half-deployed site.
- **Blast radius:** the hook can only switch between releases that GitHub built from `main`. Taking over the deploy
  route needs write access to `main` (protected by branch rules and CODEOWNERS for `.github/`).
- **Residual risk:** whoever controls `main` controls production. That is accepted, and is the same for every CI/CD setup.
- **Cloudflare:** a WAF skip rule exempts only `POST /deploy-hook` from bot checks; the hook authenticates every
  request itself. A new zone in this Cloudflare account must also be exempted from the Zero Trust setting
  "Block traffic to all domains in this account" (§10).

---

## 9. Privacy

- **No account:** no personal data is processed on our servers. Exception: the opt-in identify
  proxy forwards a stripped photo and stores nothing.
- **With an account:** e-mail address, passkey public keys, sessions, payment status and ciphertext.
  This is listed in the privacy statement, along with Pl@ntNet, Stripe, Apple, Google, Cloudflare and Infomaniak as processors/recipients.
- **Rights:** export (client-side, decrypted) and deletion (immediate) are self-service.
- **App Store privacy label:** "Data Not Collected" for users without an account, if Pl@ntNet's
  retention terms allow it; otherwise declare photos as "not linked to the user".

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

Revoke sessions and rotate server secrets; notify the Autoriteit Persoonsgegevens within 72 hours if
personal data is involved (GDPR Art. 33); inform users. Because content is end-to-end encrypted, a
server breach mainly exposes e-mail addresses and billing status. Contact for reports: see `SECURITY` policy (to add in Phase 0).
