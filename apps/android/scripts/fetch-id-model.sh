#!/usr/bin/env bash
# Fetch the identification model named in shared/identification/model.json into apps/android/id-model/ (git-ignored),
# and check every file against the SHA-384 there. The build copies the files into the app's assets.
#   bash apps/android/scripts/fetch-id-model.sh
# Needs gh (GH_TOKEN in CI) and python3. Uses only the REST API.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
config="$here/../../shared/identification/model.json"
repo=${GITHUB_REPOSITORY:-BiemansBusinessSolutions/bbs_redjeplant}
tag=$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["release"])' "$config")

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
assets=$(gh api "repos/$repo/releases/tags/$tag" --jq '.assets[] | "\(.id) \(.name)"')
while read -r sha name; do
  id=$(awk -v n="$name" '$2 == n { print $1 }' <<< "$assets")
  [ -n "$id" ] || { echo "$tag has no $name" >&2; exit 1; }
  gh api -H "Accept: application/octet-stream" "repos/$repo/releases/assets/$id" > "$tmp/$name"
  echo "$sha  $tmp/$name" | sha384sum -c --quiet -
done < <(python3 -c 'import json, sys; [print(v, k) for k, v in json.load(open(sys.argv[1]))["files"].items()]' "$config")
rm -rf "$here/id-model"
mkdir -p "$here/id-model"
cp "$tmp"/* "$here/id-model/"
echo "$tag -> $here/id-model"
