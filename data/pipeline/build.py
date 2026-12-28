"""Build the read-only plant.db and its manifest from the curated list and the source caches.

Usage: python -m data.pipeline.build <out_dir> --data-version YYYY.MM.DD
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sqlite3
import sys
import tomllib
import unicodedata
import uuid
from pathlib import Path

from data.pipeline.checks import SEASONS, UNKNOWN, Knowledge, Routes, in_text, place, symptoms_of
from data.pipeline.curated import LANGUAGES, Plant, load
from data.pipeline.descriptions import SECTIONS, Description
from data.pipeline.descriptions import check as check_descriptions, load as load_descriptions
from data.pipeline.ids import NAMESPACE, species_id
from data.pipeline.images import GALLERY_PREFIX, LICENCES, URL_PREFIX, Chosen, GalleryPhoto, ImageError, load_chosen, load_gallery, photo_info
from data.pipeline.validate import Rules, check

ROOT = Path(__file__).resolve().parents[2]
SCHEMA = ROOT / "shared/plant-db/schema.sql"
# 2: species_image has thumbnails, sizes and sources; 3: the plant check; 4: the texts of the plant check; 5: French and German.
# Installed apps only take data with the version they know (shared/plant-db/README.md, "Schema version").
SCHEMA_VERSION = "5"
DATA_VERSION = re.compile(r"(\d{4})\.(\d{2})\.(\d{2})\Z")
CHECKS = ROOT / "data/rules/checks.toml"
CHECK_TEXTS = ROOT / "shared/i18n"
CONSENSUS = ("redjeplant-consensus", "CC-BY-NC-SA-4.0")
DESCRIPTIONS = ("redjeplant-descriptions", "CC-BY-NC-SA-4.0")


class BuildError(ValueError):
    pass


def build(plants: list[Plant], wikidata: dict, gbif: dict, out: Path, data_version: str,
          overrides: dict[str, str] | None = None, images: list[Chosen] | None = None,
          inaturalist: dict | None = None, image_index: Path | None = None, gallery: list[GalleryPhoto] | None = None,
          descriptions: list[Description] | None = None) -> dict:
    """Write out/plant.db and out/manifest.json; return the manifest. Same input, same bytes.

    overrides maps a scientific name to the source key its id is pinned to (data/curated/ids.toml).
    images are the chosen reference photos (data/curated/images.tsv), described by the inaturalist cache;
    gallery are the other photos of each plant (data/curated/gallery.tsv);
    image_index is the images.json that `images render` wrote, pinned in the manifest;
    descriptions are the texts about each plant (data/curated/descriptions.tsv)."""
    overrides = overrides or {}
    by_name = {c.scientific_name: c for c in images or [] if c.has_photo}
    galleries: dict[str, list[GalleryPhoto]] = {}
    for g in gallery or []:
        galleries.setdefault(g.scientific_name, []).append(g)
    stray = sorted((set(by_name) | set(galleries)) - {p.scientific_name for p in plants})
    if stray:
        raise BuildError(f"images.tsv or gallery.tsv names plants that are not curated: {', '.join(stray)}")
    unknown = sorted(set(overrides) - {p.scientific_name for p in plants})
    if unknown:
        raise BuildError(f"ids.toml names plants that are not curated: {', '.join(unknown)}")
    m = DATA_VERSION.match(data_version)
    if not m:
        raise BuildError(f"data version must be YYYY.MM.DD: {data_version!r}")
    day = "-".join(m.groups())
    out.mkdir(parents=True, exist_ok=True)
    db_path = out / "plant.db"
    db_path.unlink(missing_ok=True)

    db = sqlite3.connect(db_path)
    try:
        db.executescript(SCHEMA.read_text(encoding="utf-8"))
        ids = {}
        for p in sorted(plants, key=lambda p: p.scientific_name):
            ids[p.scientific_name] = sid = _insert(db, p, wikidata.get(p.scientific_name, {}), gbif.get(p.scientific_name, {}), day,
                          overrides.get(p.scientific_name))
            if p.scientific_name in by_name:
                _insert_image(db, sid, by_name[p.scientific_name], inaturalist or {})
            for g in galleries.get(p.scientific_name, []):
                _insert_gallery_photo(db, sid, g, inaturalist or {})
        _insert_descriptions(db, descriptions or [], ids, day)
        _insert_checks(db, sorted(plants, key=lambda p: p.scientific_name), ids)
        db.executemany("INSERT INTO db_meta VALUES (?, ?)", [
            ("built_at", day), ("data_version", data_version), ("schema_version", SCHEMA_VERSION)])
        db.commit()
        if db.execute("PRAGMA foreign_key_check").fetchall():
            raise BuildError("foreign key check failed")
        db.execute("VACUUM")
    finally:
        db.close()

    data = db_path.read_bytes()
    manifest = {"schema_version": SCHEMA_VERSION, "data_version": data_version, "species_count": len(plants),
                "file": "plant.db", "size": len(data), "sha384": hashlib.sha384(data).hexdigest()}
    if image_index is not None:
        index = image_index.read_bytes()
        files = json.loads(index)["files"]
        wanted = {n for c in by_name.values() for n in (c.thumb_name, c.detail_name)}
        if set(files) != wanted:
            raise BuildError("images.json does not match images.tsv; run `python -m data.pipeline.images render` again")
        manifest["images"] = {"file": "images.json", "count": len(files), "size": len(index),
                              "sha384": hashlib.sha384(index).hexdigest()}
    (out / "manifest.json").write_text(json.dumps(manifest, indent=1) + "\n", encoding="utf-8", newline="\n")
    return manifest


def _insert(db: sqlite3.Connection, p: Plant, wd: dict, gb: dict, day: str, pinned: str | None) -> str:
    qid, key = wd.get("qid"), gb.get("key")
    if pinned:
        source, _, value = pinned.partition(":")
        if source == "wikidata":
            qid = value
            if wd.get("qid") != value:
                wd = {"retrieved_on": day}  # the cached labels belong to another (or no) item
        elif source == "gbif":
            key = int(value) if value.isdigit() else value
    elif "ambiguous" in wd:
        raise BuildError(f"{p.scientific_name}: Wikidata is ambiguous {wd['ambiguous']}; pin it in data/curated/ids.toml")
    if not qid and not key:
        raise BuildError(f"{p.scientific_name}: not found in Wikidata or GBIF; fix the name or pin it in data/curated/ids.toml")
    try:
        sid = species_id(pinned or (f"wikidata:{qid}" if qid else f"gbif:{key}"))
    except ValueError as e:
        raise BuildError(f"{p.scientific_name}: {e}") from None
    db.execute("INSERT INTO species VALUES (?, ?, ?, ?, ?)",
               (sid, p.scientific_name, p.family, qid, str(key) if key else None))

    names = _names(p, wd.get("labels", {}))
    db.executemany("INSERT INTO species_name VALUES (?, ?, ?, ?)", [(sid, *n) for n in names])
    search = []
    for _, name, _ in names:
        for variant in (name, _strip_accents(name)):
            if variant not in search:
                search.append(variant)
    db.executemany("INSERT INTO fts_species (species_id, name) VALUES (?, ?)", [(sid, n) for n in search])

    db.execute("INSERT INTO care_profile VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", (
        sid, p.water_need, p.soil_moisture, p.light, p.temp_min_c, p.temp_max_c, p.humidity,
        p.repot_interval_months, p.toxicity_pets, p.toxicity_children, p.category, p.hardiness,
        p.difficulty, p.confidence, p.fertilize_weeks))

    rows = [(sid, "care_profile", *CONSENSUS, day, None)]
    if qid:
        rows.append((sid, "names", "wikidata", "CC0-1.0", wd["retrieved_on"], f"https://www.wikidata.org/wiki/{qid}"))
    if key:
        rows.append((sid, "taxonomy", "gbif", "CC-BY-4.0", gb.get("retrieved_on", day), f"https://www.gbif.org/species/{key}"))
    db.executemany("INSERT INTO provenance VALUES (?, ?, ?, ?, ?, ?, ?)",
                   [(str(uuid.uuid5(NAMESPACE, f"provenance:{r[0]}:{r[2]}")), *r) for r in rows])
    return sid


def _insert_descriptions(db: sqlite3.Connection, descriptions: list[Description], ids: dict[str, str], day: str) -> None:
    stray = sorted({d.scientific_name for d in descriptions} - set(ids))
    if stray:
        raise BuildError(f"descriptions.tsv names plants that are not curated: {', '.join(stray)}")
    db.executemany("INSERT INTO species_text VALUES (?, ?, ?, ?)", [
        (ids[d.scientific_name], d.lang, section, text) for d in descriptions for section, text in zip(SECTIONS, d.texts)])
    db.executemany("INSERT INTO provenance VALUES (?, ?, ?, ?, ?, ?, ?)", [
        (str(uuid.uuid5(NAMESPACE, f"provenance:{sid}:{DESCRIPTIONS[0]}")), sid, "description", *DESCRIPTIONS, day, None)
        for sid in dict.fromkeys(ids[d.scientific_name] for d in descriptions)])


def _insert_checks(db: sqlite3.Connection, plants: list[Plant], ids: dict[str, str]) -> None:
    routes = Routes(Knowledge.load(CHECKS))
    sets: dict[tuple, int] = {}  # the first nodes for every season and symptom -> number
    for p in plants:
        starts = tuple((season, symptom, routes.start(p, season, symptom)) for season in SEASONS for symptom in symptoms_of(p))
        number = sets.setdefault(starts, len(sets) + 1)
        db.execute("INSERT INTO species_check VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                   (ids[p.scientific_name], p.plant_group, p.leaf_cycle, place(p),
                    *(in_text(p, lang) for lang in LANGUAGES), number))
    db.executemany("INSERT INTO check_question VALUES (?, ?)", [
        (name, json.dumps([*q.answers, UNKNOWN])) for name, q in routes.know.questions.items()])
    db.executemany("INSERT INTO check_node VALUES (?, ?)", enumerate(routes.nodes))
    db.executemany("INSERT INTO check_route VALUES (?, ?, ?, ?)", [
        (number, *start) for starts, number in sets.items() for start in starts])
    for lang in LANGUAGES:
        texts = json.loads((CHECK_TEXTS / f"checks.{lang}.json").read_text(encoding="utf-8"))
        db.executemany("INSERT INTO check_text VALUES (?, ?, ?)", [(lang, key, text) for key, text in texts.items()])


def _insert_image(db: sqlite3.Connection, sid: str, c: Chosen, inaturalist: dict) -> None:
    licence, attribution, url = _credit(c, inaturalist)
    db.execute("INSERT INTO species_image VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", (
        _photo_uuid(c.photo_id), sid, URL_PREFIX + c.detail_name, URL_PREFIX + c.thumb_name, c.width, c.height, licence, attribution, url, 1))
    retrieved = inaturalist[c.scientific_name]["retrieved_on"]
    db.execute("INSERT INTO provenance VALUES (?, ?, ?, ?, ?, ?, ?)", (
        str(uuid.uuid5(NAMESPACE, f"provenance:{sid}:inaturalist")), sid, "image", "inaturalist", licence, retrieved, url))


def _insert_gallery_photo(db: sqlite3.Connection, sid: str, g: GalleryPhoto, inaturalist: dict) -> None:
    licence, attribution, url = _credit(g, inaturalist)
    db.execute("INSERT INTO species_image VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", (
        _photo_uuid(g.photo_id), sid, GALLERY_PREFIX + g.large_name, GALLERY_PREFIX + g.medium_name, g.width, g.height,
        licence, attribution, url, 0))


def _photo_uuid(photo_id: int) -> str:
    return str(uuid.uuid5(NAMESPACE, f"image:inaturalist:{photo_id}"))


def _credit(c: Chosen | GalleryPhoto, inaturalist: dict) -> tuple[str, str, str]:
    """(licence, attribution, page) of a photo."""
    photo = photo_info(inaturalist, c)
    if photo is None:
        raise BuildError(f"{c.scientific_name}: photo {c.photo_id} is not in data/sources/inaturalist.json")
    licence = LICENCES.get(photo["licence"])
    if licence is None or not photo["attribution"].strip():
        raise BuildError(f"{c.scientific_name}: photo {c.photo_id} has no allowed licence or no attribution")
    return licence, photo["attribution"].strip(), f"https://www.inaturalist.org/photos/{c.photo_id}"


def _names(p: Plant, labels: dict) -> list[tuple[str, str, int]]:
    """(lang, name, is_primary): curated names first; Wikidata labels as extras when new."""
    names = [("la", p.scientific_name, 1)] + [("la", n, 0) for n in p.synonyms_la]
    for lang in LANGUAGES:
        curated = p.names(lang)
        names += [(lang, n, int(i == 0)) for i, n in enumerate(curated)]
        label = labels.get(lang, "").strip()
        known = {n.casefold() for n in curated} | {p.scientific_name.casefold()}
        if label and label.casefold() not in known:
            names.append((lang, label[0].upper() + label[1:], 0))
    return names


def _strip_accents(s: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFKD", s) if not unicodedata.combining(c))


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("out_dir", type=Path)
    parser.add_argument("--data-version", required=True)
    parser.add_argument("--images", type=Path, help="the directory `images render` wrote (pins images.json)")
    args = parser.parse_args(argv)

    plants = load(ROOT / "data/curated/plants.tsv")
    texts = load_descriptions(ROOT / "data/curated/descriptions.tsv")
    errors = check(plants, Rules.load(ROOT / "data/rules")) + check_descriptions(texts, plants)
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    sources = {s: json.loads((ROOT / f"data/sources/{s}.json").read_text(encoding="utf-8"))["taxa"]
               for s in ("wikidata", "gbif")}
    overrides = tomllib.loads((ROOT / "data/curated/ids.toml").read_text(encoding="utf-8")).get("ids", {})
    try:
        from data.pipeline.images import read_cache
        inaturalist = read_cache()
        manifest = build(plants, sources["wikidata"], sources["gbif"], args.out_dir, args.data_version, overrides,
                         load_chosen(), inaturalist, args.images / "images.json" if args.images else None, load_gallery(), texts)
    except (BuildError, ImageError) as e:
        print(e, file=sys.stderr)
        return 1
    print(json.dumps(manifest, indent=1))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
