#!/usr/bin/env bash
# Fetch the signed plant data and the identification model that the app bundles, with the Android app's scripts. The build
# takes them from apps/android/plant-db/ and apps/android/id-model/ (both git-ignored).
#   bash apps/ios/scripts/fetch-releases.sh
# Needs gh (GH_TOKEN in CI), python3 and sha384sum (`brew install coreutils`).
set -euo pipefail
android=$(cd "$(dirname "$0")/../../android" && pwd)
bash "$android/scripts/fetch-plant-db.sh"
bash "$android/scripts/fetch-id-model.sh"
