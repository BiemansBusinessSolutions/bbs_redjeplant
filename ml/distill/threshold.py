"""How often the app would call one plant the probable one, and how often that is right, per threshold.

    python ml/distill/threshold.py apps/android/id-model

Uses the test split of ml/spike-d5/eval-set.tsv for the plants the model knows. For plants it does not know it uses up to
eight checked photos each from data/sources/inaturalist.json; those are not test photos, but the model never saw these plants.
"""
import io
import json
import random
import sys
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np

from idmodel import CONFIG, ROOT, IdModel

model = IdModel(Path(sys.argv[1]))
row = {name: i for i, name in enumerate(model.species)}
photos = []
for line in (ROOT / "ml/spike-d5/eval-set.tsv").read_text(encoding="utf-8").splitlines()[1:]:
    name, split, _, photo = line.split("\t")[:4]
    if split == "test" and name in row:
        photos.append((row[name], photo))
rng = random.Random(1)
for name, taxon in sorted(json.loads((ROOT / "data/sources/inaturalist.json").read_text(encoding="utf-8"))["taxa"].items()):
    if name not in row:
        one_per_observation = {p["observation"]: p["id"] for p in reversed(taxon.get("photos", [])) if p.get("id_check", {}).get("ok")}
        photos += [(-1, str(p)) for p in rng.sample(sorted(one_per_observation.values()), min(8, len(one_per_observation)))]


def similarities(item):
    for ext in ("jpg", "jpeg", "png"):
        try:
            with urllib.request.urlopen(f"https://inaturalist-open-data.s3.amazonaws.com/photos/{item[1]}/medium.{ext}", timeout=30) as r:
                return item[0], model.similarities(io.BytesIO(r.read()))
        except (urllib.error.URLError, TimeoutError):
            continue
    return None


with ThreadPoolExecutor(12) as pool:
    found = [r for r in pool.map(similarities, photos) if r]
truth = np.array([t for t, _ in found])
sim = np.array([s for _, s in found])
prob, best, known = model.probabilities(sim).max(1), sim.argmax(1), truth >= 0
print(f"{known.sum()} photos of known plants, {(~known).sum()} of unknown plants ({len(photos) - len(found)} photos not found)")
print(f"top-1 {(best[known] == truth[known]).mean():.3f}")
print("probability  similarity  known: named  right  unknown: named")
now = CONFIG["sure"]
for p in sorted({0.8, 0.9, 0.95, now["probability"]}):
    for s in sorted({0.0, 0.75, 0.76, 0.77, 0.78, now["similarity"]}):
        named = (prob >= p) & (sim.max(1) >= s)
        right = (best == truth)[named & known].mean()
        mark = "  <- model.json" if (p, s) == (now["probability"], now["similarity"]) else ""
        print(f"{p:11.2f}  {s:10.3f}  {named[known].mean():12.3f}  {right:5.3f}  {named[~known].mean():14.3f}{mark}")
