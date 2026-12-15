#!/usr/bin/env bash
# One-time (and repeatable) setup of the deploy route GitHub → Infomaniak.
#
#   bash scripts/setup-deploy.sh <user>@<host> [port]
#
# On the server (~/sites/redjeplant.nl), over SSH:
#   - creates .deploy/ (hook code, config, state), releases/ and .infomaniak-defaults/;
#   - moves Infomaniak's default index.html, .htaccess and .user.ini aside once;
#   - installs deploy-hook.php, the root .htaccess and .deploy/config.php (public values only).
# On GitHub (needs `gh` logged in with admin rights on the repository):
#   - the `production` environment, deployable from `main` only;
#   - immutable releases;
#   - the variable DEPLOY_ENABLED=1, which switches the deploy job on.
# On Cloudflare (needs CF_TOKEN in .env, never stored anywhere else):
#   - a WAF skip rule so challenges do not block GitHub's POST /deploy-hook.
#
# SSH asks for the password interactively; extra ssh options can be passed in SSH_OPTS.
set -euo pipefail

target=${1:?usage: setup-deploy.sh <user>@<host> [port]}
port=${2:-22}
repo=BiemansBusinessSolutions/bbs_redjeplant
root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"

echo "== Server: installing the deployer in ~/sites/redjeplant.nl"
# The remote script is the ssh command itself; the files travel as a tar stream on stdin.
read -r -d '' remote <<'REMOTE' || true
set -euo pipefail
site="$HOME/sites/redjeplant.nl"
[ -d "$site" ] || { echo "missing $site" >&2; exit 1; }
cd "$site"
mkdir -p .deploy/lib releases .infomaniak-defaults
chmod 700 .deploy
for f in index.html .htaccess .user.ini; do
  if [ -f "$f" ] && [ ! -e ".infomaniak-defaults/$f" ]; then mv "$f" .infomaniak-defaults/; fi
done
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
tar -xf - -C "$tmp"
rm -f .deploy/lib/*.php
cp "$tmp"/server/deploy/lib/*.php .deploy/lib/
cp "$tmp"/server/deploy/config.example.php .deploy/config.php.new && mv .deploy/config.php.new .deploy/config.php
cp "$tmp"/server/deploy/deploy-hook.php deploy-hook.php.new && mv deploy-hook.php.new deploy-hook.php
cp "$tmp"/server/deploy/root.htaccess .htaccess.new && mv .htaccess.new .htaccess
if [ -f .infomaniak-defaults/.user.ini ] && [ ! -f .user.ini ]; then cp .infomaniak-defaults/.user.ini .user.ini; fi
php -l deploy-hook.php > /dev/null
for f in .deploy/lib/*.php; do php -l "$f" > /dev/null; done
echo "installed; live release: $(readlink current 2>/dev/null || echo none yet)"
REMOTE
# shellcheck disable=SC2086
tar -cf - server/deploy/deploy-hook.php server/deploy/root.htaccess server/deploy/config.example.php server/deploy/lib |
  ssh ${SSH_OPTS:-} -p "$port" "$target" "bash -c $(printf '%q' "$remote")"

echo "== GitHub: production environment (main only), immutable releases"
gh api -X PUT "repos/$repo/environments/production" --input - > /dev/null <<'JSON'
{"deployment_branch_policy": {"protected_branches": false, "custom_branch_policies": true}}
JSON
if ! gh api "repos/$repo/environments/production/deployment-branch-policies" --jq '.branch_policies[].name' | grep -qx main; then
  gh api -X POST "repos/$repo/environments/production/deployment-branch-policies" -f name=main -f type=branch > /dev/null
fi
gh api -X PUT "repos/$repo/immutable-releases" > /dev/null 2>&1 \
  && echo "immutable releases: on" \
  || echo "immutable releases: could not be enabled via the API; turn it on in Settings > General > Releases" >&2

echo "== Cloudflare: WAF skip rule for POST /deploy-hook"
if grep -q '^CF_TOKEN=' .env 2>/dev/null; then
  CF_TOKEN=$(grep -m1 '^CF_TOKEN=' .env | cut -d= -f2- | tr -d '\r"'"'") node scripts/cloudflare-deploy-rule.mjs redjeplant.nl
else
  echo "CF_TOKEN not in .env; add the skip rule by hand (see README, Deploying)" >&2
fi

echo "== GitHub: switching deploys on"
gh variable set DEPLOY_ENABLED --repo "$repo" --body 1
echo "Done. Run the first deploy with: gh workflow run deploy.yml --repo $repo --ref main"
