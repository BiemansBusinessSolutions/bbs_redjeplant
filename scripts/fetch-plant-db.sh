#!/usr/bin/env bash
# Fetch the newest signed plant-DB release and prepare it for the site, failing closed.
#   bash scripts/fetch-plant-db.sh <outdir> [release tag]
# Verifies the ML-DSA-65 signature and the SHA-384 (data/pipeline/verify.sh), then writes
#   <outdir>/<sha384>.db       immutable, content-addressed
#   <outdir>/manifest.json     the signed manifest plus "url" (the browser checks size and sha384)
#   <outdir>/signed/          manifest.json and manifest.sig exactly as published, for the native apps
#   <outdir>/gallery.json      which gallery photos exist, for the server (server/site/src/Gallery.php)
#   <outdir>/images/*.webp     the reference photos, when the release has them (each checked against images.json)
# Needs gh (GH_TOKEN in CI), OpenSSL >= 3.5 and python3.
set -euo pipefail
out=${1:?usage: fetch-plant-db.sh <outdir> [tag]}
tag=${2:-}
root=$(cd "$(dirname "$0")/.." && pwd)

if [ -z "$tag" ]; then
  tag=$(gh release list --limit 100 --json tagName,isDraft \
    --jq '[.[] | select(.isDraft | not) | .tagName | select(startswith("plant-db-"))] | sort | last // empty')
fi
[[ "$tag" =~ ^plant-db-[0-9]{4}\.[0-9]{2}\.[0-9]{2}$ ]] || { echo "no plant-db release found (got '$tag')" >&2; exit 1; }

dl=$(mktemp -d)
trap 'rm -rf "$dl"' EXIT
gh release download "$tag" --dir "$dl" --pattern plant.db --pattern manifest.json --pattern manifest.sig
if python3 -c 'import json,sys; sys.exit(0 if "images" in json.load(open(sys.argv[1])) else 1)' "$dl/manifest.json"; then
  gh release download "$tag" --dir "$dl" --pattern images.json --pattern plant-images.tar
fi
bash "$root/data/pipeline/verify.sh" "$dl" >&2

mkdir -p "$out"
python3 - "$dl" "$out" <<'PY'
import json, shutil, sys
from pathlib import Path
src, out = Path(sys.argv[1]), Path(sys.argv[2])
m = json.loads((src / "manifest.json").read_text(encoding="utf-8"))
name = f"{m['sha384']}.db"
shutil.copyfile(src / "plant.db", out / name)
(out / "signed").mkdir(exist_ok=True)
for signed in ("manifest.json", "manifest.sig"):
    shutil.copyfile(src / signed, out / "signed" / signed)
m["url"] = f"/data/plant-db/{name}"
(out / "manifest.json").write_text(json.dumps(m, indent=1) + "\n", encoding="utf-8", newline="\n")
# From the verified database: the server fetches and counts likes for these photos only.
import sqlite3
from contextlib import closing
with closing(sqlite3.connect(out / name)) as db:
    rows = db.execute("SELECT id, species_id, url_path FROM species_image ORDER BY rowid").fetchall()
(out / "gallery.json").write_text(json.dumps({
    "photos": {photo: species for photo, species, _ in rows},
    "files": [path.rsplit("/", 1)[1] for _, _, path in rows if path.startswith("/data/gallery/")],
}, separators=(",", ":")) + "\n", encoding="utf-8", newline="\n")
if m.get("images"):  # verify.sh has checked every entry: plain files, listed names, matching SHA-384
    import tarfile
    (out / "images").mkdir(exist_ok=True)
    with tarfile.open(src / "plant-images.tar", "r:") as tar:
        for member in tar:
            name = Path(member.name).name
            (out / "images" / name).write_bytes(tar.extractfile(member).read())
print(f"{out}/{name}")
PY
