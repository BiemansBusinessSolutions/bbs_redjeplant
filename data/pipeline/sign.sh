#!/usr/bin/env bash
# Sign a plant-DB manifest with ML-DSA-65. The PEM private key comes from $PLANT_DB_SIGNING_KEY. OpenSSL
# needs it as a file, so it lives in a private temp dir (mode 700) only for the one call and is removed on
# exit. Usage: sign.sh <dir containing manifest.json>
set -euo pipefail
dir=${1:?usage: sign.sh <dir>}
: "${PLANT_DB_SIGNING_KEY:?PLANT_DB_SIGNING_KEY is not set}"
umask 077
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
printf '%s\n' "$PLANT_DB_SIGNING_KEY" > "$tmp/key.pem"
openssl pkeyutl -sign -rawin -inkey "$tmp/key.pem" -in "$dir/manifest.json" -out "$dir/manifest.sig"
echo "signed $dir/manifest.json"
