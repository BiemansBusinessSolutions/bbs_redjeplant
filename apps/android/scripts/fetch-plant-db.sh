#!/usr/bin/env bash
# Fetch the signed plant-DB release that the app bundles into apps/android/plant-db/ (git-ignored; plant.db, manifest.json,
# manifest.sig, and the thumbnails of all plants in thumbs/). The build copies them into the app's assets; the core tests check the ML-DSA-65 signature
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
for name in plant.db manifest.json manifest.sig images.json plant-images.tar; do
  id=$(gh api "repos/$repo/releases/tags/$tag" --jq ".assets[] | select(.name == \"$name\") | .id")
  [ -n "$id" ] || { echo "$tag has no $name" >&2; exit 1; }
  gh api -H "Accept: application/octet-stream" "repos/$repo/releases/assets/$id" > "$tmp/$name"
done
python3 - "$tmp" <<'PY'
import hashlib, json, re, sys, tarfile
from pathlib import Path
d = Path(sys.argv[1]); m = json.loads((d / "manifest.json").read_text(encoding="utf-8"))
data = (d / "plant.db").read_bytes()
if m["file"] != "plant.db" or len(data) != m["size"] or hashlib.sha384(data).hexdigest() != m["sha384"]:
    sys.exit("plant.db does not match manifest.json")
# manifest.json pins images.json, which pins every photo.
listing = (d / "images.json").read_bytes()
if len(listing) != m["images"]["size"] or hashlib.sha384(listing).hexdigest() != m["images"]["sha384"]:
    sys.exit("images.json does not match manifest.json")
thumbs = {n: f for n, f in json.loads(listing)["files"].items() if re.fullmatch(r"inat-\d+-t\.webp", n)}
(d / "thumbs").mkdir()
with tarfile.open(d / "plant-images.tar") as tar:
    for member in tar:
        want = thumbs.pop(member.name, None)
        if want and member.isfile():
            data = tar.extractfile(member).read()
            if len(data) != want["size"] or hashlib.sha384(data).hexdigest() != want["sha384"]:
                sys.exit(f"{member.name} does not match images.json")
            (d / "thumbs" / member.name).write_bytes(data)
if thumbs:
    sys.exit(f"no photo for {sorted(thumbs)}")
PY
rm -rf "$out"
mkdir -p "$out"
cp -r "$tmp/plant.db" "$tmp/manifest.json" "$tmp/manifest.sig" "$tmp/thumbs" "$out/"
echo "$tag -> $out"
