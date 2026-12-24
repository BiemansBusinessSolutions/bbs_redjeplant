#!/usr/bin/env bash
# Fetch what the app needs and the repository does not hold: the signed plant data and the identification model, with the
# Android app's scripts (into apps/android/plant-db/ and apps/android/id-model/), and ONNX Runtime. All are git-ignored.
#   bash apps/ios/scripts/fetch-releases.sh
# Needs gh (GH_TOKEN in CI), python3 and sha384sum (`brew install coreutils`).
set -euo pipefail
android=$(cd "$(dirname "$0")/../../android" && pwd)
bash "$android/scripts/fetch-plant-db.sh"
bash "$android/scripts/fetch-id-model.sh"

# ONNX Runtime for iOS, out of the package that Microsoft signs for NuGet: the server with its CocoaPods archive has no valid
# certificate (December 2026). Keep the version at 1.23 (ADR 0018), the same as the headers in Sources/COnnxRuntime/vendor.
version=1.23.0
sum=cadbf21358de4b6002eddce08329465071271d52bb1483779f6f09670af281fc
frameworks=$(cd "$(dirname "$0")/../Packages/RJPVision" && pwd)/Frameworks
[ "$(cat "$frameworks/version" 2>/dev/null)" = "$sum" ] && exit 0
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
curl -sSfL --retry 3 -o "$work/package.zip" "https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime/$version/microsoft.ml.onnxruntime.$version.nupkg"
python3 - "$work/package.zip" "$sum" <<'PY'
import hashlib, sys
with open(sys.argv[1], "rb") as file:
    found = hashlib.file_digest(file, "sha256").hexdigest()
if found != sys.argv[2]:
    sys.exit(f"ONNX Runtime has another checksum: {found}")
PY
unzip -q "$work/package.zip" runtimes/ios/native/onnxruntime.xcframework.zip -d "$work"
rm -rf "$frameworks"
mkdir -p "$frameworks"
unzip -q "$work/runtimes/ios/native/onnxruntime.xcframework.zip" -d "$frameworks"
echo "$sum" > "$frameworks/version"
echo "ONNX Runtime $version is in $frameworks"
