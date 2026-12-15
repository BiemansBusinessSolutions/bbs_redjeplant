# Deploy pipeline: GitHub → Infomaniak (design)

**Status:** approved by the owner (2026-12-15), built · **Date:** 2026-12-15 · **Replaces:** ARCHITECTURE.md §11 "deploy workflow (SSH)"

## Intent

Every push to `main` that passes CI goes live on redjeplant.nl by itself, the way mijnenquete.nl already
works for the owner, but held to current best practice: no server credential and no deploy secret in
GitHub, every release immutable and traceable to one commit, an atomic switch, and instant rollback.

## Goals

- Push to `main` → checks → live, with no manual step.
- **No long-lived secret in GitHub.** The server trusts a short-lived GitHub OIDC token instead.
- **The server pulls.** A request can only ever deploy an artifact GitHub built from `main`.
- **Build once:** one immutable archive per commit, with a sha256 and a build-provenance attestation.
- **Atomic switch** via a `current` symlink; the last 5 releases stay on disk for rollback.
- A health check after every deploy that reports the live commit.

## Non-goals

- Building the real web app (Phase 3). The first release is a placeholder page plus `/healthz`.
- Database migrations during deploy (no database yet; added with the API in a later phase).
- Verifying Sigstore attestations on the server (too heavy for PHP on shared hosting; see "Trust").
- Staging environments.

## Anti-goals (a failure even if it works)

- Any password, SSH key or API token for the server stored in GitHub.
- A request body that decides *what* gets deployed.
- Repo files outside the release (docs, shared, tests) reachable from the web.
- Anything that overwrites `~/sites/redjeplant.env` or other sites on the hosting account.

## Approaches considered

| | Approach | Trade-off | Verdict |
|---|---|---|---|
| A | Build output committed to a `deploy` branch; server does `git fetch` + `git reset` (mijnenquete's model plus a build) | Simplest, proven for the owner; but a mutable branch, build output in the repo, and a non-atomic in-place reset | Rejected |
| **B** | **Immutable release archive per commit; server downloads, verifies, unpacks, switches a symlink; trigger authenticated by GitHub OIDC** | More code (JWT check, release handling); no stored secrets, atomic, instant rollback, auditable | **Chosen by the owner (2026-12-15)** |
| C | GitHub pushes over SSH (the old §11 plan) | A server login in GitHub; the opposite of the pull principle | Rejected |

## Design

### 1. Release layout on the server

```
~/sites/redjeplant.env                  untracked config (unchanged by deploys)
~/sites/redjeplant.nl/                  Infomaniak document root (a real folder)
  .htaccess                             stable; routes everything into current/public/
  deploy-hook.php                       stable; installed by the setup script, not by releases
  .deploy/                              denied by .htaccess: lock, jti cache, JWKS cache, log
  releases/<40-hex sha>/                one unpacked archive each; denied directly by .htaccess
  current -> releases/<sha>             relative symlink, switched atomically
```

- The release archive contains `public/` (the only web-reachable part: `index.php`, static assets)
  and `src/` (PHP outside `public/`), matching SECURITY.md "only `server/public/index.php` is web-reachable".
- **The deployer is not part of what it deploys.** `deploy-hook.php` and the root `.htaccess` live
  outside the releases, so a broken release can never break the deploy route. They change only via
  the setup script.
- Phase 0 confirmed that Apache follows symlinks inside the site folder. A relative symlink avoids
  the known chroot problem with absolute links on shared hosting.
- Infomaniak's default `index.html`, `.htaccess` and `.user.ini` move to `.infomaniak-defaults/`
  (as in mijnenquete); `.infomaniak-maintenance.html` stays untouched.

### 2. Build (GitHub Actions, `.github/workflows/deploy.yml`)

1. Triggers: push to `main`, plus `workflow_dispatch`. A `concurrency: deploy` group, no cancelling.
2. The job `build` runs the existing checks, then assembles `site/` (for now: the placeholder) and creates
   a **reproducible** `site-<sha>.tar.gz` (sorted entries, fixed mtime/owner, `gzip -n`) plus a `.sha256` file.
3. `actions/attest-build-provenance` signs the archive (free for public repos; anyone can check it with
   `gh attestation verify site-<sha>.tar.gz -R BiemansBusinessSolutions/bbs_redjeplant`).
4. The archive and its hash are uploaded as assets of a GitHub Release tagged `site-<sha>` (prerelease).
   Old `site-*` releases beyond the most recent 20 are deleted by the workflow.
5. Job `deploy` (environment `production`, restricted to `main`; permission `id-token: write`) requests an
   OIDC token with audience `https://redjeplant.nl/deploy-hook` and POSTs it to the hook. The JSON body carries
   only `{"sha256": "<digest of the archive built in step 2>"}`. **The commit to deploy comes from the token's
   verified claims, never from the body.**
6. Then it polls `GET /healthz` until it reports `revision == github.sha` (max. 2 minutes), else it fails.

All actions are pinned to a full commit SHA (as in `ci-shared.yml`), with `persist-credentials: false`.

### 3. The hook (`deploy-hook.php`, PHP 8.4, no `exec`)

In order. Any failure → a generic 4xx/5xx with no detail, logged in `.deploy/log`:

1. Only `POST`, only `Authorization: Bearer <jwt>`, at most 8 KiB.
2. **Verify the JWT (RS256 only).**
   - Key: from GitHub's JWKS `https://token.actions.githubusercontent.com/.well-known/jwks`, chosen by `kid`.
     The JWKS is cached for 1 hour in `.deploy/`; on an unknown `kid` it is refreshed at most once a minute.
   - Signature: `openssl_verify`.
   - Fixed claims: `iss` = `https://token.actions.githubusercontent.com`;
     `aud` = `https://redjeplant.nl/deploy-hook`.
   - Time: `exp`/`nbf`/`iat` with 60 s leeway, and the token is at most 10 minutes old.
   - Origin: **`repository_id`** (numeric, immune to renames) and `repository_owner_id`; `ref` = `refs/heads/main`;
     `environment` = `production`; `job_workflow_ref` = `<repo>/.github/workflows/deploy.yml@refs/heads/main`;
     `event_name` ∈ {`push`, `workflow_dispatch`}.
   - Replay: the `jti` has not been seen before (kept until `exp`).
3. Take `sha` from the verified token only; it must match `^[0-9a-f]{40}$`.
4. `flock` on `.deploy/lock` (non-blocking → 409 "deploy in progress").
5. If `releases/<sha>` exists and `current` points at it → 200 (idempotent).
6. **Download** `https://github.com/<repo>/releases/download/site-<sha>/site-<sha>.tar.gz` with curl: HTTPS
   only, certificate checked, only GitHub hosts in redirects, max. 50 MiB. Compare its sha256 **in constant
   time** with the digest from the body. The body is accepted only after step 2 has verified the token.
7. **Unpack** with an own strict ustar reader (not `PharData`, which may normalise or skip odd entries) into `releases/.tmp-<sha>/`. First validate every entry: regular files and
   folders only (no symlinks or hard links), no absolute paths, no `..`, the name must match
   `^(public|src)/[A-Za-z0-9._/-]+$`, max. 5,000 files / 100 MiB. Then rename to `releases/<sha>`.
8. **Switch:** `symlink('releases/<sha>', 'current.tmp')`, then `rename('current.tmp', 'current')`
   (an atomic replace on POSIX).
9. Delete releases beyond the newest 5, never the current or previous one. Answer 200 with
   `{"ok":true,"live":"<sha>"}`.

The hook is the single endpoint that changes the server. `/healthz` (inside the release) answers
`{"status":"ok","revision":"<sha>"}`, with the sha read from a `REVISION` file baked in at build time.

### 4. Trust: what protects what

- **Who may trigger:** only this repository's `deploy.yml` on `main` in the `production` environment, as
  proved by a token GitHub signs and that expires within minutes. There is no shared secret to leak.
- **What gets deployed:** only an archive GitHub built from that exact commit (the sha comes from the
  token), fetched by the server from GitHub over verified TLS, and checked against its hash.
- **Swapped assets:** the server accepts the download only if it matches the sha256 that the same
  authenticated workflow run computed at build time. An asset replaced on GitHub afterwards is refused.
  Immutable releases and the attestation add audit on top.
- **Residual risk:** whoever controls `main` controls production; accepted (true of any CI/CD).
- **Commit ids:** this repository uses SHA-256 object ids (64 hex); 40-hex ids are accepted as well.

### 5. Cloudflare and caching

- SSL mode Full (strict). This only works once Infomaniak has fixed the 525 (SECURITY.md §10); until
  then the zone is DNS-only and the pipeline works the same way.
- A WAF **skip** rule for `POST /deploy-hook` (Bot Fight Mode / security level may challenge GitHub's
  datacentre addresses). It is set by the setup script with the local `CF_TOKEN` (never in GitHub).
- **No cache-purge token:** build assets carry a content hash in their file name and are sent with
  `Cache-Control: public, max-age=31536000, immutable`; HTML, `sw.js`, the manifest and `/healthz` are
  sent with `no-cache`. That is set in the root `.htaccess`.

### 6. Setup (once): `scripts/setup-deploy.sh <user>@<host>`

Over SSH (password asked interactively, never stored), and idempotent:
- creates the layout and moves the Infomaniak defaults;
- installs `deploy-hook.php` and the root `.htaccess` from `server/deploy/`;
- writes a `.deploy/config.php` holding only *public* values: repository id, owner id, audience;
- locally, with `gh`, creates the `production` environment restricted to `main` and turns on immutable releases;
- with `CF_TOKEN`, adds the WAF skip rule;
- finally runs the workflow once by hand and checks `/healthz`.

### 7. Rollback

- Normal: `git revert` on `main` → a new release (GitOps; the history stays honest).
- Emergency, over SSH: `scripts/rollback.sh <user>@<host> [<sha>]` repoints `current` to the previous
  (or a named) release that is still on disk. It is the same atomic switch.

## Tests

- **PHP (`server/deploy/tests/`, run in CI on PHP 8.4):** JWT verification against locally generated
  RSA keys and a fake JWKS. Cases: valid; wrong `alg` (`none`, `HS256`); wrong signature, `iss`, `aud`,
  `repository_id`, `ref`, `environment`, `job_workflow_ref`, `event_name`; expired; future `nbf`;
  replayed `jti`; unknown `kid`; malformed base64.
- **Archive validation:** symlink, hard link, `../`, an absolute path, a name outside `public|src`, too
  many files, too large. Every one is rejected.
- **Switch:** symlink + rename leaves `current` valid at every moment; pruning keeps the current and
  previous release.
- **Workflow:** the archive builds reproducibly (two builds give the same sha256).

## Left to the builder

- Exact PHP file split under `server/deploy/`, names of helper functions, and the log format.
- Whether the old-release cleanup runs in the workflow or in a separate scheduled job.

## Calls made by Claude (the owner can overrule them)

- The hook lives outside the releases (stable deployer), unlike mijnenquete, where it is part of the app.
- No `exec`/`proc_open`: everything in PHP (`PharData`, `symlink`, `rename`). So the Infomaniak
  "exec" setting stays off.
- Keep 5 releases on the server and 20 on GitHub.
- An empty request body: the sha comes from the token, never from the body.
