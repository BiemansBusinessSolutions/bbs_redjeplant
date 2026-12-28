#!/usr/bin/env bash
# Builds the release archive for one commit, reproducibly: the same tree gives the same bytes.
#   bash scripts/build-site.sh <sha> <outdir> [plant-db dir]
# Writes <outdir>/site-<sha>.tar.gz and site-<sha>.tar.gz.sha256. The archive holds REVISION,
# public/ and src/ only, as plain ustar entries (the deploy hook refuses anything else).
# public/ = server/site/public (PHP endpoints, .htaccess) + the web app build (apps/web/build, built
# here with RJP_REVISION=<sha>) + the verified plant DB and its photos from scripts/fetch-plant-db.sh, if given.
# src/ = server/site/src + the list of gallery photos from that same plant DB.
set -euo pipefail

sha=${1:?usage: build-site.sh <sha> <outdir> [plant-db dir]}
out=${2:?usage: build-site.sh <sha> <outdir> [plant-db dir]}
plantdb=${3:-}
[[ $sha =~ ^([0-9a-f]{40}|[0-9a-f]{64})$ ]] || { echo "not a full commit sha: $sha" >&2; exit 1; }
root=$(cd "$(dirname "$0")/.." && pwd)

stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
(cd "$root/apps/web" && RJP_REVISION="$sha" pnpm run build >&2)
mkdir -p "$stage/public" "$stage/src"
cp -R "$root/apps/web/build/." "$stage/public/"
cp -R "$root/server/site/public/." "$stage/public/"
if [ -d "$root/server/site/src" ]; then cp -R "$root/server/site/src/." "$stage/src/"; fi
if [ -n "$plantdb" ]; then
  mkdir -p "$stage/public/data/plant-db"
  cp "$plantdb"/*.db "$plantdb/manifest.json" "$stage/public/data/plant-db/"
  cp -R "$plantdb/signed" "$stage/public/data/plant-db/"
  cp "$plantdb/gallery.json" "$stage/src/"
  if [ -d "$plantdb/images" ]; then
    mkdir -p "$stage/public/data/plant-images"
    cp "$plantdb"/images/*.webp "$stage/public/data/plant-images/"
  fi
fi
printf '%s\n' "$sha" > "$stage/REVISION"
find "$stage" -type d -exec chmod 755 {} +
find "$stage" -type f -exec chmod 644 {} +

mkdir -p "$out"
name="site-$sha.tar.gz"
(cd "$stage" && LC_ALL=C tar --format=ustar --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner \
  -cf - REVISION public src) | gzip -n -9 > "$out/$name"
(cd "$out" && sha256sum "$name" > "$name.sha256")
echo "$out/$name"
