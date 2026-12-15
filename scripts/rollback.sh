#!/usr/bin/env bash
# Emergency rollback: point `current` back to the previous release (or a named one) that is still
# on the server. The normal way back is a `git revert` on main, which deploys a new release.
#
#   bash scripts/rollback.sh <user>@<host> [port] [<commit sha>]
set -euo pipefail

target=${1:?usage: rollback.sh <user>@<host> [port] [<sha>]}
port=${2:-22}
sha=${3:-}
if [ -n "$sha" ] && ! [[ $sha =~ ^([0-9a-f]{40}|[0-9a-f]{64})$ ]]; then
  echo "not a full commit sha: $sha" >&2
  exit 1
fi

# shellcheck disable=SC2086
ssh ${SSH_OPTS:-} -p "$port" "$target" "cd ~/sites/redjeplant.nl && php -r '
  foreach (glob(\".deploy/lib/*.php\") as \$f) { require_once \$f; }
  \$r = new Releases(getcwd());
  \$to = \$argv[1] !== \"\" ? \$argv[1] : \$r->previous();
  if (\$to === null) { fwrite(STDERR, \"no previous release recorded\n\"); exit(1); }
  \$from = \$r->current();
  \$r->activate(\$to);
  echo \"live: \$to (was \$from)\n\";
' -- '$sha'"
