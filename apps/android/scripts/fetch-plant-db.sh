#!/usr/bin/env bash
# Fetch the signed plant-DB release that the app bundles into apps/android/plant-db/ (git-ignored; plant.db, manifest.json,
# manifest.sig). The build copies them into the app's assets; the core tests check the ML-DSA-65 signature
# and the SHA-384 (PlantDbReleaseTest), and the app checks both again before first use.
#   bash apps/android/scripts/fetch-plant-db.sh [release tag]     (default: the newest plant-db-* release)
# Needs gh (GH_TOKEN in CI) and python3. Uses only the REST API.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
repo=${GITHUB_REPOSITORY:-BiemansBusinessSolutions/bbs_redjeplant}
tag=${1:-}
if [ -z "$tag" ]; then
  tag=$(gh api "repos/$repo/releases?per_page=100" \
    --jq '[.[] | select(.draft | not) | .tag_name | select(startswith("plant-db-"))] | sort | last // empty')
fi
[[ "$tag" =~ ^plant-db-[0-9]{4}\.[0-9]{2}\.[0-9]{2}$ ]] || { echo "no plant-db release found (got '$tag')" >&2; exit 1; }

out="$here/plant-db"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for name in plant.db manifest.json manifest.sig; do
  id=$(gh api "repos/$repo/releases/tags/$tag" --jq ".assets[] | select(.name == \"$name\") | .id")
  [ -n "$id" ] || { echo "$tag has no $name" >&2; exit 1; }
  gh api -H "Accept: application/octet-stream" "repos/$repo/releases/assets/$id" > "$tmp/$name"
done
python3 - "$tmp" <<'PY'
import hashlib, json, sys
from pathlib import Path
d = Path(sys.argv[1]); m = json.loads((d / "manifest.json").read_text(encoding="utf-8"))
data = (d / "plant.db").read_bytes()
if m["file"] != "plant.db" or len(data) != m["size"] or hashlib.sha384(data).hexdigest() != m["sha384"]:
    sys.exit("plant.db does not match manifest.json")
PY
mkdir -p "$out"
cp "$tmp/plant.db" "$tmp/manifest.json" "$tmp/manifest.sig" "$out/"
echo "$tag -> $out"
