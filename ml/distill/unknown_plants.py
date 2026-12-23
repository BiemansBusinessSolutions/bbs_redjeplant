"""Collect photos of plants that are not in our guide, for ml/distill/threshold.py: ml/distill/unknown-plants.tsv.

    python ml/distill/unknown_plants.py

The species are those listed as "next in line" in docs/superpowers/specs/2026-12-22-on-device-identification-design.md, the
garden plants people are most likely to photograph while the app cannot know them. Up to eight iNaturalist photos each, CC0
or CC BY, ID confirmed by someone else and nobody disagreeing, one per photographer, cultivated plants first.
"""
import csv
import json
import re
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SPEC = ROOT / "docs/superpowers/specs/2026-12-22-on-device-identification-design.md"
PER_SPECIES = 8


def get(path, **query):
    url = f"https://api.inaturalist.org/v1/{path}?{urllib.parse.urlencode(query)}"
    for attempt in range(5):
        time.sleep(1.05 + 5 * attempt)
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "plant-photo-evaluation/0.1"}), timeout=60) as r:
                return json.load(r)["results"]
        except OSError as e:
            print("retry", e, file=sys.stderr)
    raise RuntimeError(url)


names = re.findall(r"\*([A-Z][^*]+)\*", SPEC.read_text(encoding="utf-8").split("### Next in line")[1])
with open(ROOT / "data/curated/plants.tsv", encoding="utf-8") as f:
    ours = {row["scientific_name"] for row in csv.DictReader(f, delimiter="\t")}
rows = []
for name in names:
    if name in ours:
        continue
    taxon = next((t["id"] for t in get("taxa", q=name.replace("× ", ""), per_page=10)
                  if name.replace("× ", "") in (t["name"], t.get("matched_term"))), None)
    if taxon is None:
        print("no taxon:", name, file=sys.stderr)
        continue
    photographers = set()
    for captive in ("true", "false"):
        for o in get("observations", taxon_id=taxon, captive=captive, photos="true", photo_license="cc0,cc-by", per_page=100, order_by="id", order="desc"):
            user = o["user"]["id"]
            agree = any(i["current"] and i["user"]["id"] != user and taxon in [i["taxon"]["id"], *(i["taxon"].get("ancestor_ids") or [])]
                        for i in o.get("identifications", []) if i.get("taxon"))
            photo = (o.get("photos") or [{}])[0]
            if (len(photographers) < PER_SPECIES and user not in photographers and agree and not o.get("num_identification_disagreements")
                    and photo.get("license_code") in ("cc0", "cc-by")):
                photographers.add(user)
                rows.append([name, o["id"], photo["id"], captive, photo["license_code"]])
    print(name, len(photographers), file=sys.stderr)
with open(ROOT / "ml/distill/unknown-plants.tsv", "w", newline="", encoding="utf-8") as f:
    out = csv.writer(f, delimiter="\t", lineterminator="\n")
    out.writerow(["scientific_name", "observation_id", "photo_id", "captive", "licence"])
    out.writerows(rows)
