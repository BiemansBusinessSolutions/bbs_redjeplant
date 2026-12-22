"""Write what the shipped model says about the photos in shared/conformance/identification/, for the apps' tests.

    python ml/distill/reference.py apps/android/id-model
"""
import json
import sys
from pathlib import Path

from idmodel import CONFIG, ROOT, IdModel

model = IdModel(Path(sys.argv[1]))
folder = ROOT / "shared/conformance/identification"
photos = {}
for photo in sorted(folder.glob("*.jpg")):
    sim = model.similarities(photo)
    prob = model.probabilities(sim)
    best = [int(i) for i in (-sim).argsort()[:5]]
    sure = bool(prob[best[0]] >= CONFIG["sure"]["probability"] and sim[best[0]] >= CONFIG["sure"]["similarity"])
    photos[photo.name] = {"sure": sure, "candidates": [
        {"species": model.species[i], "similarity": round(float(sim[i]), 4), "probability": round(float(prob[i]), 4)} for i in best]}
(folder / "expected.json").write_text(json.dumps({"release": CONFIG["release"], "photos": photos}, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
