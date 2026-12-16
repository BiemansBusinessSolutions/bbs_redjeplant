#!/usr/bin/env bash
# Verify a signed plant-DB release: the ML-DSA-65 signature over manifest.json, then plant.db's size and
# SHA-384 against the manifest. Usage: verify.sh <dir> [public key PEM]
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
PY
echo "verified $dir"
