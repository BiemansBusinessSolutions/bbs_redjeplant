"""Reference photos per species: open-licensed iNaturalist photos, picked for a "garden centre" look.

Steps (charter §8.3, PLAN.md Phase 2B):
  candidates  ask iNaturalist for open-licensed photos per curated plant; cache in data/sources/inaturalist.json
              (committed, like the other source caches). Cultivated (captive) observations come first: they are
              mostly potted plants in good light, which is what people compare with.
  verify      ask iNaturalist who identified each candidate's observation. A photo counts as verified when someone
              other than the observer agrees on this plant (or a variety of it) and nobody disagrees. Cultivated
              observations are never "research grade", so this is the species check; CI refuses unverified picks.
  pick        rank the cached candidates by a "catalogue look" score (plain border, sharp centre) and write the
              best one per plant to data/curated/images.tsv. Rows marked `reviewed` are kept as they are.
  render      make the WebP files the apps show (a square thumbnail and a detail image) and images.json, the
              SHA-384 of every file. The data release pins images.json in the signed manifest.

Only CC0, CC BY and CC BY-SA photos are used: no NC (sync is a paid service), no ND (photos are resized).
  choose      set one plant's photo by hand: choose "<scientific name>" <photo id>, or `none` (marked reviewed).
  gallery     set the other photos of one plant, best first: gallery "<scientific name>" <photo id>... (none: no gallery).
              They go to data/curated/gallery.tsv. The server fetches them from iNaturalist when someone opens the gallery.
Usage: python -m data.pipeline.images candidates [--refresh] | pick | choose "<name>" <id|none> | gallery "<name>" <id>... |
       render <out_dir> | check
`pick`, `choose`, `gallery` and `render` need Pillow (pip install pillow); the rest is standard library.
"""
from __future__ import annotations

import argparse
import csv
import datetime
import hashlib
import http.client
import io
import json
import sys
import time
from concurrent.futures import ThreadPoolExecutor
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path

from data.pipeline.curated import Plant, load

ROOT = Path(__file__).resolve().parents[2]
CACHE = ROOT / "data/sources/inaturalist.json"
CURATED = ROOT / "data/curated/images.tsv"
GALLERY = ROOT / "data/curated/gallery.tsv"
DOWNLOADS = ROOT / "data/.cache/inaturalist"
API = "https://api.inaturalist.org/v1"
PHOTOS = "https://inaturalist-open-data.s3.amazonaws.com/photos"
USER_AGENT = "redjeplant-data-pipeline/1.0 (https://github.com/BiemansBusinessSolutions/bbs_redjeplant)"

# iNaturalist licence code -> SPDX id. Anything else is refused.
LICENCES = {"cc0": "CC0-1.0", "cc-by": "CC-BY-4.0", "cc-by-sa": "CC-BY-SA-4.0"}
HEADER = ["scientific_name", "source", "photo_id", "width", "height", "review"]
REVIEW = ("auto", "reviewed", "none")  # none: checked, no candidate is good enough (photo_id 0)
MAX_CANDIDATES = 8
THUMB = 320    # square thumbnail, px
DETAIL = 1024  # long side of the detail image, px (iNaturalist's "large" size)
URL_PREFIX = "/data/plant-images/"
GALLERY_HEADER = ["scientific_name", "photo_id", "extension", "width", "height"]
GALLERY_PREFIX = "/data/gallery/"
MAX_GALLERY = 11  # next to the reference photo


class ImageError(ValueError):
    pass


@dataclass(frozen=True)
class Chosen:
    scientific_name: str
    source: str
    photo_id: int
    width: int
    height: int
    review: str

    @property
    def has_photo(self) -> bool:
        return self.review != "none"

    @property
    def thumb_name(self) -> str:
        return f"inat-{self.photo_id}-t.webp"

    @property
    def detail_name(self) -> str:
        return f"inat-{self.photo_id}-d.webp"


@dataclass(frozen=True)
class GalleryPhoto:
    """A photo that is only in the gallery. The size is that of iNaturalist's "large" file, which is shown unchanged."""
    scientific_name: str
    photo_id: int
    extension: str
    width: int
    height: int

    @property
    def large_name(self) -> str:
        return f"inat-{self.photo_id}-l.{self.extension}"

    @property
    def medium_name(self) -> str:
        return f"inat-{self.photo_id}-m.{self.extension}"


# --- curated file -------------------------------------------------------------------------------

def load_chosen(path: Path = CURATED) -> list[Chosen]:
    if not path.exists():
        return []
    with path.open(encoding="utf-8", newline="") as f:
        rows = list(csv.reader(f, delimiter="\t"))
    if not rows or rows[0] != HEADER:
        raise ImageError(f"{path.name}: header must be {HEADER}")
    chosen, seen = [], set()
    for n, row in enumerate(rows[1:], start=2):
        if len(row) != len(HEADER):
            raise ImageError(f"{path.name}:{n}: expected {len(HEADER)} columns, got {len(row)}")
        name, source, photo, width, height, review = row
        if source != "inaturalist":
            raise ImageError(f"{path.name}:{n}: unknown source {source!r}")
        if review not in REVIEW:
            raise ImageError(f"{path.name}:{n}: review must be one of {REVIEW}")
        if not (photo.isdigit() and width.isdigit() and height.isdigit()):
            raise ImageError(f"{path.name}:{n}: photo_id, width and height must be whole numbers")
        if name in seen:
            raise ImageError(f"{path.name}:{n}: {name} is listed twice")
        seen.add(name)
        w, h = int(width), int(height)
        if review == "none":
            if (int(photo), w, h) != (0, 0, 0):
                raise ImageError(f"{path.name}:{n}: a `none` row has photo_id, width and height 0")
        elif not (0 < w <= DETAIL and 0 < h <= DETAIL and max(w, h) >= THUMB):
            raise ImageError(f"{path.name}:{n}: {w}x{h} is outside {THUMB}..{DETAIL} px")
        chosen.append(Chosen(name, source, int(photo), w, h, review))
    return chosen


def write_chosen(chosen: list[Chosen], path: Path = CURATED) -> None:
    with path.open("w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, delimiter="\t", lineterminator="\n")
        w.writerow(HEADER)
        for c in sorted(chosen, key=lambda c: c.scientific_name):
            w.writerow([c.scientific_name, c.source, c.photo_id, c.width, c.height, c.review])


def load_gallery(path: Path = GALLERY) -> list[GalleryPhoto]:
    """The photos of each plant's gallery, in the order of the file."""
    if not path.exists():
        return []
    with path.open(encoding="utf-8", newline="") as f:
        rows = list(csv.reader(f, delimiter="\t"))
    if not rows or rows[0] != GALLERY_HEADER:
        raise ImageError(f"{path.name}: header must be {GALLERY_HEADER}")
    photos = []
    for n, row in enumerate(rows[1:], start=2):
        if len(row) != len(GALLERY_HEADER):
            raise ImageError(f"{path.name}:{n}: expected {len(GALLERY_HEADER)} columns, got {len(row)}")
        name, photo, extension, width, height = row
        if extension not in GALLERY_EXTENSIONS:
            raise ImageError(f"{path.name}:{n}: extension must be one of {GALLERY_EXTENSIONS}")
        if not (photo.isdigit() and width.isdigit() and height.isdigit()):
            raise ImageError(f"{path.name}:{n}: photo_id, width and height must be whole numbers")
        w, h = int(width), int(height)
        if not (0 < w <= DETAIL and 0 < h <= DETAIL and max(w, h) >= THUMB):
            raise ImageError(f"{path.name}:{n}: {w}x{h} is outside {THUMB}..{DETAIL} px")
        photos.append(GalleryPhoto(name, int(photo), extension, w, h))
    return photos


def write_gallery(photos: list[GalleryPhoto], path: Path = GALLERY) -> None:
    with path.open("w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, delimiter="\t", lineterminator="\n")
        w.writerow(GALLERY_HEADER)
        for p in sorted(photos, key=lambda p: p.scientific_name):  # stable: a plant keeps its order
            w.writerow([p.scientific_name, p.photo_id, p.extension, p.width, p.height])


def check_gallery(gallery: list[GalleryPhoto], chosen: list[Chosen], plants: list[Plant], cache: dict) -> list[str]:
    """The same rules as for the reference photos, and no photo twice."""
    errors = []
    names = {p.scientific_name for p in plants}
    used = {c.photo_id: c.scientific_name for c in chosen if c.has_photo}
    count: dict[str, int] = {}
    for g in gallery:
        where = f"gallery.tsv: {g.scientific_name}: photo {g.photo_id}"
        if g.photo_id in used:
            errors.append(f"{where} is already used for {used[g.photo_id]}")
        used.setdefault(g.photo_id, g.scientific_name)
        count[g.scientific_name] = count.get(g.scientific_name, 0) + 1
        if g.scientific_name not in names:
            errors.append(f"{where}: not a curated plant")
            continue
        photo = photo_info(cache, g)
        if photo is None:
            errors.append(f"{where} is not in inaturalist.json")
        elif photo["licence"] not in LICENCES:
            errors.append(f"{where}: licence {photo['licence']!r} is not allowed")
        elif not photo.get("attribution", "").strip():
            errors.append(f"{where} has no attribution")
        elif not photo.get("id_check", {}).get("ok"):
            errors.append(f"{where} has no verified species ID")
    errors += [f"gallery.tsv: {name} has {n} photos, at most {MAX_GALLERY}" for name, n in count.items() if n > MAX_GALLERY]
    return errors


def check(chosen: list[Chosen], plants: list[Plant], cache: dict) -> list[str]:
    """What CI checks: every chosen photo is a cached candidate of that plant with an allowed licence."""
    errors = []
    names = {p.scientific_name for p in plants}
    used: dict[int, str] = {}
    for c in chosen:
        if c.has_photo and c.photo_id in used:
            errors.append(f"images.tsv: {c.scientific_name} and {used[c.photo_id]} share photo {c.photo_id}")
        used.setdefault(c.photo_id, c.scientific_name)
        if c.scientific_name not in names:
            errors.append(f"images.tsv: {c.scientific_name} is not a curated plant")
            continue
        if not c.has_photo:
            continue
        photo = photo_info(cache, c)
        if photo is None:
            errors.append(f"images.tsv: {c.scientific_name}: photo {c.photo_id} is not in inaturalist.json")
        elif photo["licence"] not in LICENCES:
            errors.append(f"images.tsv: {c.scientific_name}: licence {photo['licence']!r} is not allowed")
        elif not photo.get("attribution", "").strip():
            errors.append(f"images.tsv: {c.scientific_name}: photo {c.photo_id} has no attribution")
        elif not photo.get("id_check", {}).get("ok"):
            errors.append(f"images.tsv: {c.scientific_name}: photo {c.photo_id} has no verified species ID "
                          "(run `images verify`, or choose another photo)")
    return errors


def photo_info(cache: dict, c: Chosen | GalleryPhoto) -> dict | None:
    for p in cache.get(c.scientific_name, {}).get("photos", []):
        if p["id"] == c.photo_id:
            return p
    return None


def detail_size(width: int, height: int) -> tuple[int, int]:
    """The detail image keeps the aspect ratio, long side at most DETAIL."""
    scale = min(1.0, DETAIL / max(width, height))
    return max(1, round(width * scale)), max(1, round(height * scale))


# --- candidates (network) -----------------------------------------------------------------------

def _get(url: str) -> dict:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    for attempt in range(5):
        try:
            with urllib.request.urlopen(request, timeout=60) as r:
                return json.load(r)
        except Exception:
            if attempt == 4:
                raise
            time.sleep(5 * (attempt + 1))
    raise AssertionError("unreachable")


def _throttled(url: str) -> dict:
    time.sleep(1.1)  # iNaturalist asks for at most ~60 requests per minute
    return _get(url)


def parse_taxon(response: dict, names: list[str]) -> dict | None:
    """The active taxon whose name or matched term is exactly one of `names` (curated name first).

    A taxon's own name beats a matched term: a genus or section can match on the name of a species in it
    ("Antirrhinum" for "Antirrhinum majus").
    """
    wanted = [_plain(n) for n in names]
    best = None
    for t in response.get("results", []):
        if not t.get("is_active", True):
            continue
        own, term = _plain(t.get("name", "")), _plain(t.get("matched_term") or "")
        for position, name in enumerate(wanted):
            if name not in (own, term):
                continue
            rank = (position, name != own)
            if best is None or rank < best[0]:
                best = (rank, {"taxon_id": t["id"], "taxon_name": t["name"]})
    return best[1] if best else None


def _plain(name: str) -> str:
    """Compare names without the hybrid sign: iNaturalist writes "Alocasia amazonica" or "Alocasia × amazonica"."""
    return " ".join(w for w in name.casefold().replace("×", " ").split() if w != "x")


def parse_photos(response: dict, captive: bool) -> list[dict]:
    photos = []
    for obs in response.get("results", []):
        for position, p in enumerate(obs.get("photos", [])):
            code = p.get("license_code")
            dims = p.get("original_dimensions") or {}
            if code not in LICENCES or not dims.get("width") or not dims.get("height"):
                continue
            photos.append({
                "id": p["id"], "licence": code, "attribution": p.get("attribution", ""),
                "width": dims["width"], "height": dims["height"], "observation": obs["id"],
                "captive": captive, "faves": obs.get("faves_count", 0), "position": position,
            })
    return photos


def candidates(plants: list[Plant], cache: dict, refresh: bool, today: str, save=None) -> dict:
    out = dict(cache)
    for i, p in enumerate(plants, start=1):
        if p.scientific_name in out and not refresh and not out[p.scientific_name].get("missing"):
            continue
        names = [p.scientific_name, *p.synonyms_la]
        names += [_plain(n).capitalize() for n in names if "×" in n]  # the search itself needs a plain name
        taxon = None
        for name in names:
            q = urllib.parse.urlencode({"q": name, "is_active": "true", "per_page": 30})
            taxon = parse_taxon(_throttled(f"{API}/taxa?{q}"), names)
            if taxon:
                break
        entry: dict = {"retrieved_on": today}
        if not taxon:
            entry["missing"] = True
            out[p.scientific_name] = entry
            print(f"[{i}/{len(plants)}] {p.scientific_name}: no iNaturalist taxon", file=sys.stderr)
            continue
        entry.update(taxon)
        photos: list[dict] = []
        for captive, extra in ((True, {}), (False, {"quality_grade": "research"})):
            q = urllib.parse.urlencode({
                "taxon_id": taxon["taxon_id"], "captive": str(captive).lower(), "photos": "true",
                "photo_license": ",".join(LICENCES), "identifications": "most_agree", "order_by": "votes",
                "per_page": 30, **extra})
            photos += parse_photos(_throttled(f"{API}/observations?{q}"), captive)
            if len(photos) >= MAX_CANDIDATES * 2:
                break
        seen, unique = set(), []
        for ph in photos:
            if ph["id"] not in seen and min(ph["width"], ph["height"]) >= THUMB:
                seen.add(ph["id"])
                unique.append(ph)
        entry["photos"] = unique[: MAX_CANDIDATES * 3]
        out[p.scientific_name] = entry
        print(f"[{i}/{len(plants)}] {p.scientific_name}: {len(entry['photos'])} photos", file=sys.stderr)
        if save and i % 10 == 0:
            save(dict(sorted(out.items())))
    return dict(sorted(out.items()))


def parse_id_check(obs: dict, taxon_id: int) -> dict:
    """Independent agreement on `taxon_id` (or a descendant) for one observation; ok = verified."""
    def within(t: dict) -> bool:
        return t.get("id") == taxon_id or taxon_id in (t.get("ancestor_ids") or [])
    owner = (obs.get("user") or {}).get("id")
    agree = sum(1 for i in obs.get("identifications", [])
                if i.get("current") and (i.get("user") or {}).get("id") != owner and within(i.get("taxon") or {}))
    disagree = obs.get("num_identification_disagreements") or 0
    return {"agree": agree, "disagree": disagree, "ok": agree >= 1 and disagree == 0 and within(obs.get("taxon") or {})}


def verify_ids(cache: dict, today: str) -> dict:
    """Store an id_check on every cached candidate photo (batched: 200 observations per request)."""
    wanted: dict[int, int] = {}
    for entry in cache.values():
        for ph in entry.get("photos", []):
            wanted[ph["observation"]] = entry["taxon_id"]
    checks: dict[int, dict] = {}
    ids = sorted(wanted)
    for n in range(0, len(ids), 200):
        batch = ids[n:n + 200]
        q = urllib.parse.urlencode({"id": ",".join(map(str, batch)), "per_page": 200})
        for obs in _throttled(f"{API}/observations?{q}").get("results", []):
            checks[obs["id"]] = parse_id_check(obs, wanted[obs["id"]])
        print(f"verified {min(n + 200, len(ids))}/{len(ids)} observations", file=sys.stderr)
    for entry in cache.values():
        for ph in entry.get("photos", []):
            # An observation that no longer exists (deleted, or made private) is not verified.
            ph["id_check"] = dict(checks.get(ph["observation"], {"agree": 0, "disagree": 0, "ok": False}), on=today)
    return cache


# --- pick (network for the small previews, Pillow) ----------------------------------------------

EXTENSIONS = ("jpg", "jpeg", "png")  # iNaturalist keeps the uploaded file's extension
GALLERY_EXTENSIONS = ("jpg", "jpeg")  # the server sends gallery photos as image/jpeg


def _fetch(url: str) -> bytes:
    """A file of the photo bucket. A photo that is not there (403, 404) raises HTTPError at once, anything else after four tries."""
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(request, timeout=60) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if attempt == 3 or e.code in (403, 404):
                raise
        except (OSError, http.client.IncompleteRead):
            if attempt == 3:
                raise
        time.sleep(3 * (attempt + 1))
    raise AssertionError("unreachable")


def _download(photo_id: int, size: str) -> bytes:
    """One size of a photo, cached in data/.cache. A missing photo raises ImageError at once (no retry)."""
    path = DOWNLOADS / size / f"{photo_id}.img"
    if path.exists():
        return path.read_bytes()
    data = None
    for ext in EXTENSIONS:
        try:
            data = _fetch(f"{PHOTOS}/{photo_id}/{size}.{ext}")
            break
        except urllib.error.HTTPError as e:
            if e.code not in (403, 404):
                raise
    if data is None:
        raise ImageError(f"photo {photo_id} ({size}) is not on iNaturalist's open-data bucket")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
    return data


def look_score(image) -> float:
    """Higher is more "garden centre": a plain, calm border around a sharp, well-lit centre."""
    from PIL import ImageFilter, ImageStat

    img = image.convert("L").resize((96, 96))
    border = [img.crop(b) for b in ((0, 0, 96, 12), (0, 84, 96, 96), (0, 12, 12, 84), (84, 12, 96, 84))]
    border_std = sum(ImageStat.Stat(b).stddev[0] for b in border) / 4
    border_edges = sum(ImageStat.Stat(b.filter(ImageFilter.FIND_EDGES)).mean[0] for b in border) / 4
    centre = img.crop((24, 24, 72, 72))
    sharp = ImageStat.Stat(centre.filter(ImageFilter.FIND_EDGES)).stddev[0]
    light = ImageStat.Stat(img).mean[0]
    exposure = 1 - abs(light - 135) / 135
    return sharp * 0.6 - border_std * 0.8 - border_edges * 1.5 + exposure * 20


def rank(photos: list[dict], scores: dict[int, float]) -> list[dict]:
    def key(p: dict) -> float:
        aspect = max(p["width"], p["height"]) / min(p["width"], p["height"])
        verified = p.get("id_check", {}).get("ok", False)
        return (scores.get(p["id"], -1e9) + (60 if verified else 0) + (15 if p["captive"] else 0) + min(p["faves"], 5) * 2
                - (8 if aspect > 1.8 else 0) - p["position"] * 2)
    return sorted(photos, key=key, reverse=True)


def _try(fn):
    try:
        return fn()
    except Exception as e:
        return e


def pick(plants: list[Plant], cache: dict, chosen: list[Chosen]) -> list[Chosen]:
    from PIL import Image, ImageOps

    keep = {c.scientific_name: c for c in chosen if c.review != "auto"}
    result = list(keep.values())
    for i, p in enumerate(plants, start=1):
        if p.scientific_name in keep:
            continue
        photos = cache.get(p.scientific_name, {}).get("photos", [])[: MAX_CANDIDATES * 2]
        if not photos:
            continue
        scores = {}
        with ThreadPoolExecutor(8) as pool:  # the photo bucket is S3, not the rate-limited API
            previews = dict(zip([ph["id"] for ph in photos],
                                pool.map(lambda ph: _try(lambda: _download(ph["id"], "small")), photos)))
        for pid, data in previews.items():
            if isinstance(data, bytes):
                scores[pid] = look_score(Image.open(io.BytesIO(data)))
            else:  # a missing preview drops that candidate
                print(f"  {pid}: {data}", file=sys.stderr)
        large = None
        for best in rank([ph for ph in photos if ph["id"] in scores], scores):
            try:
                large = ImageOps.exif_transpose(Image.open(io.BytesIO(_download(best["id"], "large"))))
                break
            except ImageError:
                continue
        if large is None:
            continue
        w, h = detail_size(*large.size)
        result.append(Chosen(p.scientific_name, "inaturalist", best["id"], w, h, "auto"))
        print(f"[{i}/{len(plants)}] {p.scientific_name}: {best['id']}", file=sys.stderr)
    return result


# --- render (network for the large originals, Pillow) -------------------------------------------

def choose(chosen: list[Chosen], cache: dict, name: str, photo: str) -> list[Chosen]:
    """Set one plant's photo by hand (review = reviewed), or `none` when no candidate is good enough."""
    from PIL import Image, ImageOps

    if name not in cache:
        raise ImageError(f"{name}: not in inaturalist.json; run `candidates` first")
    if photo == "none":
        new = Chosen(name, "inaturalist", 0, 0, 0, "none")
    else:
        if not photo.isdigit():
            raise ImageError(f"photo must be an iNaturalist photo id or `none`, not {photo!r}")
        c = Chosen(name, "inaturalist", int(photo), 0, 0, "reviewed")
        info = photo_info(cache, c)
        if info is None or info["licence"] not in LICENCES:
            raise ImageError(f"{name}: photo {photo} is not an open-licensed candidate of this plant")
        large = ImageOps.exif_transpose(Image.open(io.BytesIO(_download(int(photo), "large"))))
        new = Chosen(name, "inaturalist", int(photo), *detail_size(*large.size), "reviewed")
    return [c for c in chosen if c.scientific_name != name] + [new]


def set_gallery(gallery: list[GalleryPhoto], cache: dict, name: str, ids: list[str]) -> list[GalleryPhoto]:
    """The gallery with these photos for one plant, best first."""
    from PIL import Image

    new = []
    for pid in ids:
        info = photo_info(cache, GalleryPhoto(name, int(pid), "", 0, 0)) if pid.isdigit() else None
        if info is None or info["licence"] not in LICENCES:
            raise ImageError(f"{name}: photo {pid} is not an open-licensed candidate of this plant")
        for extension in GALLERY_EXTENSIONS:
            try:
                size = Image.open(io.BytesIO(_fetch(f"{PHOTOS}/{pid}/large.{extension}"))).size
                break
            except urllib.error.HTTPError as e:
                if e.code not in (403, 404):
                    raise
        else:
            raise ImageError(f"{name}: photo {pid} is not a JPEG on iNaturalist's open-data bucket")
        new.append(GalleryPhoto(name, int(pid), extension, *size))
    return [g for g in gallery if g.scientific_name != name] + new


def render_one(data: bytes, width: int, height: int) -> tuple[bytes, bytes]:
    """(thumbnail, detail) WebP bytes without metadata. The detail image is exactly width x height."""
    from PIL import Image, ImageOps

    img = ImageOps.exif_transpose(Image.open(io.BytesIO(data))).convert("RGB")
    if abs(img.width / img.height - width / height) > 0.02:
        raise ImageError(f"aspect ratio {img.width}x{img.height} does not match {width}x{height}")
    detail = img.resize((width, height), Image.Resampling.LANCZOS) if img.size != (width, height) else img
    thumb = ImageOps.fit(img, (THUMB, THUMB), Image.Resampling.LANCZOS, centering=(0.5, 0.45))
    out = []
    for image, quality in ((thumb, 72), (detail, 74)):
        buf = io.BytesIO()
        image.save(buf, "WEBP", quality=quality, method=6)
        out.append(buf.getvalue())
    return out[0], out[1]


def render(chosen: list[Chosen], out: Path) -> dict:
    out.mkdir(parents=True, exist_ok=True)
    files = {}
    todo = sorted((c for c in chosen if c.has_photo), key=lambda c: c.photo_id)
    with ThreadPoolExecutor(8) as pool:  # fill the download cache in parallel; a failure raises below
        list(pool.map(lambda c: _try(lambda: _download(c.photo_id, "large")), todo))
    for c in todo:
        thumb, detail = render_one(_download(c.photo_id, "large"), c.width, c.height)
        for name, data in ((c.thumb_name, thumb), (c.detail_name, detail)):
            (out / name).write_bytes(data)
            files[name] = {"size": len(data), "sha384": hashlib.sha384(data).hexdigest()}
    index = {"files": dict(sorted(files.items()))}
    (out / "images.json").write_text(json.dumps(index, indent=1) + "\n", encoding="utf-8", newline="\n")
    return index


# --- command line -------------------------------------------------------------------------------

def write_cache(taxa: dict) -> None:
    CACHE.write_text(json.dumps({"source": "iNaturalist API v1 (open-licensed photos only)", "taxa": taxa},
                                indent=1, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def read_cache() -> dict:
    return json.loads(CACHE.read_text(encoding="utf-8"))["taxa"] if CACHE.exists() else {}


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("step", choices=("candidates", "verify", "pick", "choose", "gallery", "render", "check"))
    parser.add_argument("args", nargs="*", help="render: <out_dir>; choose: <scientific name> <photo id | none>; gallery: <scientific name> <photo id>...")
    parser.add_argument("--refresh", action="store_true")
    args = parser.parse_args(argv)

    plants = load(ROOT / "data/curated/plants.tsv")
    cache = read_cache()
    try:
        if args.step == "candidates":
            today = datetime.date.today().isoformat()
            write_cache(candidates(plants, cache, args.refresh, today, save=write_cache))
        elif args.step == "verify":
            write_cache(verify_ids(cache, datetime.date.today().isoformat()))
            bad = [c for c in load_chosen() if c.has_photo
                   and not (photo_info(cache, c) or {}).get("id_check", {}).get("ok")]
            for c in bad:
                print(f"unverified: {c.scientific_name} ({c.photo_id}, {c.review})", file=sys.stderr)
        elif args.step == "choose":
            if len(args.args) != 2:
                parser.error('choose needs "<scientific name>" <photo id | none>')
            write_chosen(choose(load_chosen(), cache, *args.args))
        elif args.step == "gallery":
            if not args.args:
                parser.error('gallery needs "<scientific name>" <photo id>...')
            write_gallery(set_gallery(load_gallery(), cache, args.args[0], args.args[1:]))
        elif args.step == "pick":
            write_chosen(pick(plants, cache, load_chosen()))
        elif args.step == "check":
            chosen = load_chosen()
            errors = check(chosen, plants, cache) + check_gallery(load_gallery(), chosen, plants, cache)
            if errors:
                print("\n".join(errors), file=sys.stderr)
                return 1
        else:
            if len(args.args) != 1:
                parser.error("render needs an out_dir")
            index = render(load_chosen(), Path(args.args[0]))
            total = sum(f["size"] for f in index["files"].values())
            print(f"{len(index['files'])} files, {total / 1e6:.1f} MB", file=sys.stderr)
    except ImageError as e:
        print(e, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
