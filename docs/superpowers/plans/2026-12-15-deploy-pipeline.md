# Deploy Pipeline Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every push to `main` that passes the checks is built into an immutable, attested release archive and pulled, verified and switched live on Infomaniak by a PHP hook that trusts only a GitHub OIDC token.

**Architecture:** A stable deployer (`deploy-hook.php` + `.deploy/lib/*.php`) sits in the document root next to a `releases/<sha>/` store and a `current` symlink. The root `.htaccess` routes every request into `current/public/`. GitHub Actions builds `site-<sha>.tar.gz`, attests it, publishes it as a release, then calls the hook with an OIDC token. The hook verifies the token, downloads and hash-checks the archive, unpacks it safely and switches atomically.

**Tech Stack:** PHP 8.4 (no Composer, no exec), a plain PHP test runner, Bash, GitHub Actions (OIDC, attest-build-provenance, gh CLI), Apache `.htaccess`, Cloudflare Rulesets API.

**Spec:** `docs/superpowers/specs/2026-12-15-deploy-pipeline-design.md`

## Global Constraints

- PHP code must run on PHP 8.4 with the extensions openssl, curl, phar and zlib, and must **never** call `exec`, `shell_exec`, `system`, `passthru`, `proc_open` or `popen`.
- Repository: `BiemansBusinessSolutions/bbs_redjeplant`, `repository_id` **1497529178**, `repository_owner_id` **357841332** (public).
- OIDC: `iss` = `https://token.actions.githubusercontent.com`, `aud` = `https://redjeplant.nl/deploy-hook`, RS256 only, 60 s leeway, `iat` at most 600 s old, `ref` = `refs/heads/main`, `environment` = `production`, `job_workflow_ref` = `BiemansBusinessSolutions/bbs_redjeplant/.github/workflows/deploy.yml@refs/heads/main`, `event_name` ∈ {`push`, `workflow_dispatch`}.
- Archive: names match `^(public|src)/[A-Za-z0-9._/-]+$` plus the top-level `REVISION` file; no `..` segment; regular files and directories only; at most 5,000 entries, 100 MiB unpacked, 50 MiB download.
- Release asset URL: `https://github.com/BiemansBusinessSolutions/bbs_redjeplant/releases/download/site-<sha>/site-<sha>.tar.gz` (+ `.sha256`). Redirects are followed only to hosts ending in `.githubusercontent.com` or equal to `github.com`.
- Keep 5 releases on the server and 20 `site-*` releases on GitHub.
- All code, comments and commits are in English. User-facing text (the placeholder page) is Dutch and lives in an i18n file (AGENTS.md rule 1).
- Never commit secrets or company registration details (AGENTS.md rule 8). `.env` values are read literally, never printed.
- GitHub Actions are pinned to full commit SHAs, with `persist-credentials: false` and least-privilege `permissions`.
- Local PHP test command (Windows): `php -d extension_dir="$(dirname "$(command -v php)")/ext" -d extension=openssl -d extension=curl server/deploy/tests/run.php` with `OPENSSL_CONF="$(dirname "$(command -v php)")/extras/ssl/openssl.cnf"`. This is wrapped in `scripts/test-php.sh`.

## Review Focus

1. **Algorithm confusion:** a token with `alg: none`, `HS256` (keyed with the PEM), or a `kid` missing from the JWKS must be rejected before any claim is read. Tests in Task 1.
2. **Zip-slip / link entries:** a tar holding `public/../../x`, an absolute path, a symlink or a hard link must unpack nothing at all. Tests in Task 3.
3. **A crash mid-switch** must leave `current` pointing at a complete release, never at a missing or partial one. The test in Task 4 checks the state after each step.
4. **Replay:** the same valid token sent twice must deploy once and then be refused. Test in Task 2.
5. **Deleting the live release:** pruning must never remove the release `current` points at, nor the previous one. Test in Task 4.

---

### Task 1: Test runner and JWT verification

**Files:**
- Create: `server/deploy/lib/DeployError.php`, `server/deploy/lib/Jwt.php`
- Create: `server/deploy/tests/run.php`, `server/deploy/tests/JwtTest.php`, `server/deploy/tests/support.php`
- Create: `scripts/test-php.sh`

**Interfaces:**
- Produces: `final class DeployError extends RuntimeException` (its `getCode()` is the HTTP status: 400/401/403/409/500/502).
- Produces: `Jwt::verify(string $token, array $jwks, array $expect, int $now): array`. Returns the claims or throws `DeployError(401)`. `$jwks` is the decoded JWKS `['keys'=>[...]]`. `$expect` is `['iss','aud','repository_id','repository_owner_id','ref','environment','job_workflow_ref','event_names'=>[...]]`.
- Produces: `Jwt::jwkToPem(array $jwk): string` (RSA `n`/`e` → SubjectPublicKeyInfo PEM).
- Produces (tests): `support.php` with `test(string $name, callable $fn)`, `assertSame`, `assertThrows(callable, int $code)`, plus `makeKeyPair(): array{private: OpenSSLAsymmetricKey, jwk: array}` and `signJwt(array $header, array $claims, $privateKey): string`.

- [ ] **Step 1:** Write `support.php`, `run.php` (it requires every `*Test.php`, counts failures, exits 1 on failure and prints `N passed, M failed`) and `scripts/test-php.sh`.
- [ ] **Step 2:** Write `JwtTest.php`:
  - `valid token returns claims` (`sha` read back);
  - rejects `alg none`, `alg HS256`, unknown `kid`, a tampered payload (one byte flipped), malformed base64, and 2 or 4 segments;
  - rejects a wrong `iss`, `aud` (string and array forms), `repository_id`, `repository_owner_id`, `ref`, `environment`, `job_workflow_ref` and `event_name` (`pull_request`);
  - rejects `exp` in the past beyond the leeway, `nbf` in the future beyond the leeway, and `iat` older than 600 s;
  - `jwkToPem round-trips` (verifies a signature made by the matching private key).

  Each rejection asserts code 401.
- [ ] **Step 3:** Run `bash scripts/test-php.sh`. Expected: FAIL (class Jwt not found).
- [ ] **Step 4:** Implement `Jwt`:
  - Base64url decoding is strict (invalid characters → 401).
  - The header `alg` must be exactly `RS256` and the `kid` must match a JWKS key with `kty: RSA`.
  - `openssl_verify(..., OPENSSL_ALGO_SHA256) === 1`.
  - `aud` may be a string or an array containing the expected value.
  - `repository_id`/`repository_owner_id` are compared as strings.
  - `jwkToPem` builds DER: `SEQUENCE{ SEQUENCE{ OID 1.2.840.113549.1.1.1, NULL }, BIT STRING{ SEQUENCE{ INTEGER n, INTEGER e } } }`, with a leading 0x00 added to an INTEGER whose high bit is set.
- [ ] **Step 5:** Run `bash scripts/test-php.sh`. Expected: all pass.
- [ ] **Step 6:** Commit `feat(deploy): verify GitHub OIDC tokens in PHP`.

### Task 2: JWKS cache and replay guard

**Files:**
- Create: `server/deploy/lib/Jwks.php`, `server/deploy/lib/ReplayGuard.php`
- Test: `server/deploy/tests/JwksTest.php`, `server/deploy/tests/ReplayGuardTest.php`

**Interfaces:**
- Consumes: `DeployError`.
- Produces: `new Jwks(string $cacheFile, callable $fetch /* fn(): string json */, int $ttl = 3600, int $refreshFloor = 60)`, with `->get(int $now): array` and `->refreshIfAllowed(int $now): ?array`. The caller retries with a refreshed set when a `kid` is unknown.
- Produces: `new ReplayGuard(string $file)`, with `->claim(string $jti, int $exp, int $now): void`. It throws `DeployError(401)` on a jti already seen, and drops expired entries.

- [ ] **Step 1:** Tests:
  - JWKS: fetched once within the TTL; refetched after the TTL; `refreshIfAllowed` returns null within 60 s of the last fetch; a fetch failure with no cache → `DeployError(502)`; a fetch failure with a stale cache → the stale keys.
  - Replay guard: the first claim passes; a second claim of the same jti → 401; expired entries are purged; an empty jti → 401.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. Writes go to a temp file followed by `rename`; reads use `flock(LOCK_SH)`.
- [ ] **Step 4:** Run. Expected: all pass.
- [ ] **Step 5:** Commit `feat(deploy): cache GitHub JWKS and refuse replayed tokens`.

### Task 3: Download check and safe unpacking

**Files:**
- Create: `server/deploy/lib/Fetch.php`, `server/deploy/lib/Archive.php`
- Test: `server/deploy/tests/FetchTest.php`, `server/deploy/tests/ArchiveTest.php`

**Interfaces:**
- Produces: `Fetch::isAllowedHost(string $url): bool`; `Fetch::download(string $url, string $dest, int $maxBytes): void` (curl: HTTPS only, `CURLOPT_PROTOCOLS`/`REDIR_PROTOCOLS` = HTTPS, max. 5 redirects, each redirect target checked with `isAllowedHost` via the header callback, and the size limit enforced while streaming → `DeployError(502)`); `Fetch::checkSha256(string $file, string $sha256File): void` (parses `<64 hex>  name`, compares with `hash_equals` → `DeployError(502)`).
- Produces: `Archive::extract(string $tarGz, string $destDir): void`. It validates every entry before writing anything and throws `DeployError(400)` on any violation. It writes into `$destDir`, which must not exist yet.

- [ ] **Step 1:** Tests:
  - Host checks: `github.com` and `objects.githubusercontent.com` / `release-assets.githubusercontent.com` are allowed; `evil.com`, `github.com.evil.com`, `http://github.com` and a userinfo trick `https://github.com@evil.com/` are not.
  - `checkSha256` passes on a match and fails on a mismatch or a malformed file.
  - The archive tests build tar.gz files with `PharData` in a temp dir:
    - a valid `public/index.php` + `src/a.php` + `REVISION` unpacks;
    - rejected, each with nothing written: `public/../../x`, `/etc/x`, `other/x`, a name with a space, more than 5,000 entries, and a symlink/hard-link entry (built from a raw tar header with typeflag `2`/`1`, written by a helper).
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
  - `Archive` iterates `new RecursiveIteratorIterator(new PharData($file))`. It rejects entries whose `isLink()` is true or that are not files/dirs, and checks each path relative to the archive root against the constraints.
  - Link typeflags are also rejected by reading the raw tar headers (512-byte blocks after gzip-decoding to a temp file), because PharData may silently skip links.
  - Only then does it call `extractTo($destDir)`.
- [ ] **Step 4:** Run. Expected: all pass.
- [ ] **Step 5:** Commit `feat(deploy): verify downloads and unpack archives safely`.

### Task 4: Atomic switch and pruning

**Files:**
- Create: `server/deploy/lib/Releases.php`
- Test: `server/deploy/tests/ReleasesTest.php`

**Interfaces:**
- Produces: `new Releases(string $root)` (`$root` is the docroot holding `releases/` and `current`), with:
  - `->current(): ?string` (the sha, or null);
  - `->has(string $sha): bool`;
  - `->install(string $sha, callable $unpack /* fn(string $tmpDir): void */): void` (unpacks to `releases/.tmp-<sha>`, then renames to `releases/<sha>`; any leftover tmp dir is removed first);
  - `->activate(string $sha): void` (`symlink("releases/$sha", "current.tmp")`, then `rename("current.tmp", "current")`; the link is relative);
  - `->prune(int $keep = 5): void` (never removes the current or the previously active release; the previous sha is recorded in `.deploy/previous`).

- [ ] **Step 1:** Tests (skipped with the message `symlinks unsupported here` when `@symlink` fails, as on Windows):
  - `activate` switches and `current()` reports it;
  - after `activate(b)`, `readlink('current') === 'releases/b'`, i.e. relative;
  - a leftover `current.tmp` from a crashed run is replaced;
  - with 8 releases, `prune(5)` keeps the newest 5 by mtime **plus** the current and previous ones;
  - `install` cleans a stale `.tmp-<sha>`;
  - a sha that is not 40 hex characters → `DeployError(400)`.
- [ ] **Step 2:** Run on Windows. Expected: the Releases tests are skipped and the others still pass. CI (Linux) runs them.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: pass (the skips are counted separately).
- [ ] **Step 5:** Commit `feat(deploy): switch releases atomically and prune old ones`.

### Task 5: Hook, root routing, placeholder site, reproducible build

**Files:**
- Create: `server/deploy/lib/Hook.php`, `server/deploy/deploy-hook.php`, `server/deploy/root.htaccess`, `server/deploy/config.example.php`
- Create: `server/site/public/index.php`, `server/site/public/healthz.php`, `server/site/public/.htaccess`, `server/site/src/i18n.php`, `server/site/i18n/nl.json`
- Create: `scripts/build-site.sh`
- Test: `server/deploy/tests/HookTest.php`

**Interfaces:**
- Consumes: everything from Tasks 1–4.
- Produces: `new Hook(array $config, Jwks $jwks, ReplayGuard $guard, Releases $releases, callable $download /* fn(string $url, string $dest): void */, callable $now)`, with `->handle(string $method, ?string $authorization, int $contentLength): array{status:int, body:array}`.
  - Order: method → bearer → JWT (with one JWKS refresh on an unknown kid) → replay → sha regex → lock (`flock` LOCK_EX|LOCK_NB on `.deploy/lock`, else 409) → idempotent check → download archive + `.sha256` → checksum → `install` → `activate` → `prune`.
  - Success: `['status'=>200,'body'=>['ok'=>true,'live'=>$sha]]`. Failure: `['ok'=>false]` with the error's code; details go only to `.deploy/log`.
- Produces: `deploy-hook.php` wires real dependencies from `.deploy/config.php`, sets `Content-Type: application/json` and `Cache-Control: no-store`, and enforces the 8 KiB header limit.
- Produces: `/healthz` → `{"status":"ok","revision":"<sha>"}`, read from `../REVISION`.
- Produces: `scripts/build-site.sh <sha> <outdir>` → `<outdir>/site-<sha>.tar.gz` + `.sha256`, built with `tar --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner` and `gzip -n`.

- [ ] **Step 1:** `HookTest.php` uses a fake download that serves a fixture archive. Cases:
  - GET → 405;
  - no bearer → 401;
  - a valid token → 200 and `current` == the sha (skipped where symlinks are unsupported);
  - the same token again → 401 (replay);
  - a new token for the live sha → 200 without a download (idempotent: the fake asserts it is not called);
  - a checksum mismatch → 502 and `current` unchanged;
  - lock held → 409.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement `Hook`, `deploy-hook.php` and `config.example.php`. The config holds only public values: the ids, audience, repo slug and paths.
- [ ] **Step 4:** Write `root.htaccess`. It keeps Infomaniak's DEFLATE and git-protection lines, then:

  ```apache
  Options -Indexes
  RewriteEngine On
  RewriteRule ^(\.deploy|releases|\.infomaniak-defaults)(/|$) - [R=404,L]
  RewriteRule ^deploy-hook$ deploy-hook.php [END]
  RewriteCond %{REQUEST_URI} !^/current/public/
  RewriteRule ^(.*)$ current/public/$1 [L]
  <IfModule mod_headers.c>
    <FilesMatch "\.[0-9a-f]{8,}\.(js|css|woff2|svg|png|webp|avif)$">
      Header set Cache-Control "public, max-age=31536000, immutable"
    </FilesMatch>
    <FilesMatch "(\.html|\.php|sw\.js|\.webmanifest)$">
      Header set Cache-Control "no-cache"
    </FilesMatch>
  </IfModule>
  ```

  `server/site/public/.htaccess` routes `healthz` → `healthz.php` and unknown paths → `index.php`, with `[END]`.
- [ ] **Step 5:** Placeholder page: `index.php` renders a minimal Dutch "Red je plant komt eraan" page from `i18n/nl.json` (keys `title`, `lead`), with `<html lang="nl">`, a CSP header `default-src 'self'` and no external resources.
- [ ] **Step 6:** `scripts/build-site.sh`: copy `server/site/{public,src,i18n}` → staging, so `i18n` sits under `src/i18n` to stay inside `public|src`; write `REVISION`; then tar + gzip + sha256.
- [ ] **Step 7:** Run the PHP tests, and `bash scripts/build-site.sh $(git rev-parse HEAD) "$TMP/a"` twice into two dirs. Expected: tests pass and both `.sha256` files are identical. On Windows, GNU tar options may be missing: then this check runs in CI only, and that is recorded as a ruling.
- [ ] **Step 8:** Commit `feat(deploy): deploy hook, root routing and placeholder site`.

### Task 6: Workflows

**Files:**
- Create: `.github/workflows/ci-server.yml`, `.github/workflows/deploy.yml`
- Modify: `.github/dependabot.yml` only if needed (github-actions is already covered).

**Interfaces:**
- Consumes: `scripts/build-site.sh`, `server/deploy/tests/run.php`.

- [ ] **Step 1:** `ci-server.yml` (pull_request + push main; `contents: read`): checkout, then setup-php 8.4 (`shivammathur/setup-php` pinned to a SHA; extensions openssl, curl, phar, zlib). Then `php server/deploy/tests/run.php`, a `php -l` over `server/`, and a reproducibility check (build twice, then `cmp` the two `.sha256` files).
- [ ] **Step 2:** `deploy.yml` (push main + workflow_dispatch; `concurrency: deploy`, `cancel-in-progress: false`):
  - Job `release`:
    - Permissions: `contents: write`, `id-token: write`, `attestations: write`.
    - Steps: tests → build → `actions/attest-build-provenance` (pinned) on the tar.gz → `gh release create site-$SHA --prerelease --target $SHA` with both files (skip if it already exists) → prune `site-*` releases beyond the newest 20 (`gh release delete --cleanup-tag --yes`).
  - Job `deploy`:
    - Runs after `release`; `if: vars.DEPLOY_ENABLED == '1'`.
    - `environment: production`; permissions `id-token: write`, `contents: read`.
    - Gets a token: `curl -sSf -H "Authorization: bearer $ACTIONS_ID_TOKEN_REQUEST_TOKEN" "$ACTIONS_ID_TOKEN_REQUEST_URL&audience=https://redjeplant.nl/deploy-hook"`, then `::add-mask::`.
    - POSTs it to `https://redjeplant.nl/deploy-hook`. Fails unless HTTP 200 and `live == github.sha`.
    - Polls `https://redjeplant.nl/healthz` until `revision == github.sha` (12 × 10 s).
- [ ] **Step 3:** Resolve every action SHA with `gh api repos/<action>/git/ref/tags/<tag>`, and dereference annotated tags. Check the YAML with `node -e` + a YAML parse, or `actionlint` if available.
- [ ] **Step 4:** Commit `ci: build, attest, release and deploy the site`.

### Task 7: Setup and rollback scripts, docs

**Files:**
- Create: `scripts/setup-deploy.sh`, `scripts/rollback.sh`
- Modify: `docs/architecture/ARCHITECTURE.md` §11, `docs/architecture/SECURITY.md` (the deploy trust model), `docs/PLAN.md` (Phase 0/3 notes), `README.md` (a short "Deploying" section)

**Interfaces:**
- `scripts/setup-deploy.sh <user>@<host> [--port N]`. SSH uses the user's interactive password (`SSH_ASKPASS` is honoured if set). It is idempotent:
  - On the server it creates `.deploy/lib`, `releases/`, `.infomaniak-defaults/`, and moves `index.html`, `.htaccess` and `.user.ini` there once.
  - It uploads `deploy-hook.php`, `lib/*.php` and `root.htaccess` → `.htaccess` (re-appending the `.user.ini` content to a fresh `.user.ini`), and writes `.deploy/config.php` from `config.example.php`. Files go as a tar stream over ssh stdin.
  - Locally: `gh api -X PUT repos/<repo>/environments/production` with `deployment_branch_policy {protected_branches:false, custom_branch_policies:true}` plus a branch policy `main`; and `gh api -X PUT repos/<repo>/immutable-releases` (its result is reported, not fatal).
  - With `CF_TOKEN` from `.env` (read literally), it adds the custom-rules skip rule `POST /deploy-hook` to the zone entrypoint, merging with existing rules.
- `scripts/rollback.sh <user>@<host> [<sha>]` runs one PHP one-liner on the server that activates the previous (or a named) release present on disk, through the same `Releases` class.

- [ ] **Step 1:** Write both scripts. Run `bash -n` on each. Expected: no syntax errors.
- [ ] **Step 2:** Update the docs:
  - ARCHITECTURE §11: new diagram and text (pull model, OIDC, releases, `current`); decision-log entry 12.
  - SECURITY: "Deploy trust" (who may trigger, what gets deployed, the residual risk) and the `deny_unmatched_requests` note.
  - PLAN.md: Phase 3's deploy bullet → done by this plan.
  - README: Deploying.
- [ ] **Step 3:** Commit `feat(deploy): setup and rollback scripts; document the deploy pipeline`.

### Task 8: Go live

- [ ] **Step 1:** Run `bash scripts/setup-deploy.sh` against Infomaniak, using the `.env` SSH values. Expected: the layout exists; `https://redjeplant.nl/deploy-hook` answers GET with 405 (through Cloudflare); `/releases/` answers 404.
- [ ] **Step 2:** On the server, run the Releases tests with real symlinks: `php .deploy/lib/selftest.php`, or upload and run the test suite in a temp dir that is removed afterwards. Expected: pass.
- [ ] **Step 3:** Merge to `main` and push, then set `gh variable set DEPLOY_ENABLED --body 1` and run `gh workflow run deploy.yml`. Expected: release `site-<sha>` exists, the attestation verifies (`gh attestation verify`), and `/healthz` reports the sha.
- [ ] **Step 4:** Check the security properties live:
  - a replayed or garbage token → 401;
  - `/current/src/...`, `/.deploy/config.php` and `/releases/...` → 404;
  - the page answers with the CSP header.
