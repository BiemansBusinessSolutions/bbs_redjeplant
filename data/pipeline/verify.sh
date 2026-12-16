#!/usr/bin/env bash
# Verify a signed plant-DB release: the ML-DSA-65 signature over manifest.json, then plant.db's size and
# SHA-384 against the manifest. When the manifest pins reference photos, also images.json (size, SHA-384) and
# every file in plant-images.tar against images.json: plain files only, exactly the listed names.
# Usage: verify.sh <dir> [public key PEM]
set -euo pipefail
dir=${1:?usage: verify.sh <dir> [pubkey]}
root=$(cd "$(dirname "$0")/../.." && pwd)
pub=${2:-$root/shared/plant-db/keys/plant-db-mldsa65.pub.pem}
openssl pkeyutl -verify -rawin -pubin -inkey "$pub" -in "$dir/manifest.json" -sigfile "$dir/manifest.sig" >/dev/null
python - "$dir" <<'PY'
import hashlib, json, sys
from pathlib import Path
d = Path(sys.argv[1]); m = json.loads((d / "manifest.json").read_text(encoding="utf-8"))
data = (d / m["file"]).read_bytes()
if m["file"] != "plant.db" or len(data) != m["size"] or hashlib.sha384(data).hexdigest() != m["sha384"]:
    sys.exit(f"{d}: plant.db does not match manifest.json")
img = m.get("images")
if img:
    import re, tarfile
    index = (d / "images.json").read_bytes()
    if img["file"] != "images.json" or len(index) != img["size"] or hashlib.sha384(index).hexdigest() != img["sha384"]:
        sys.exit(f"{d}: images.json does not match manifest.json")
    files = json.loads(index)["files"]
    seen = set()
    with tarfile.open(d / "plant-images.tar", "r:") as tar:
        for member in tar:
            name = member.name.removeprefix("./")
            if not member.isfile() or not re.fullmatch(r"inat-[0-9]+-[td]\.webp", name) or name in seen:
                sys.exit(f"{d}: unexpected entry in plant-images.tar: {member.name!r}")
            data = tar.extractfile(member).read()
            want = files.get(name)
            if not want or len(data) != want["size"] or hashlib.sha384(data).hexdigest() != want["sha384"]:
                sys.exit(f"{d}: {name} does not match images.json")
            seen.add(name)
    if seen != set(files) or len(files) != img["count"]:
        sys.exit(f"{d}: plant-images.tar is missing files")
PY
echo "verified $dir"
