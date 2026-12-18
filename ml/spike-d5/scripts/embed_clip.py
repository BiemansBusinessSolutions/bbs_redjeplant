"""Image embeddings (L2-normalised) for a split with an open_clip model; text embeddings per prompt style."""
import json, sys, csv, time, numpy as np, torch, open_clip
from PIL import Image
from pathlib import Path
model_id, SPLIT, IMG, PLANTS, OUT, parts = sys.argv[1], Path(sys.argv[2]), Path(sys.argv[3]), Path(sys.argv[4]), Path(sys.argv[5]), sys.argv[6].split(",")
torch.set_num_threads(4)
model, _, pre = open_clip.create_model_and_transforms(f"hf-hub:{model_id}")
tok = open_clip.get_tokenizer(f"hf-hub:{model_id}")
model.eval()
split = json.load(open(SPLIT)); names = sorted(split)
rows = {r["scientific_name"]: r for r in csv.DictReader(open(PLANTS), delimiter="\t")}
OUT.mkdir(parents=True, exist_ok=True)
styles = {
  "sci": lambda n, r: [f"a photo of {n}."],
  "sci_common": lambda n, r: [f"a photo of {n} with common name {c}." for c in r["name_en"].split("|")[:2]],
  "family_sci_common": lambda n, r: [f"a photo of {r['family']} {n} with common name {c}." for c in r["name_en"].split("|")[:2]],
}
with torch.no_grad():
    for s, f in styles.items():
        embs = []
        for n in names:
            t = model.encode_text(tok(f(n, rows[n])))
            t = t / t.norm(dim=-1, keepdim=True); t = t.mean(0); embs.append((t / t.norm()).numpy())
        np.save(OUT / f"text_{s}.npy", np.stack(embs))
    for part in parts:
        items = [(i, o["photo"]) for i, n in enumerate(names) for o in split[n][part]]
        feats, t0 = [], time.time()
        for b in range(0, len(items), 32):
            x = torch.stack([pre(Image.open(IMG / f"{p}.jpg").convert("RGB")) for _, p in items[b:b+32]])
            e = model.encode_image(x); feats.append((e / e.norm(dim=-1, keepdim=True)).numpy())
            if b % 640 == 0: print(part, b, len(items), f"{time.time()-t0:.0f}s", flush=True)
        np.save(OUT / f"img_{part}.npy", np.concatenate(feats)); np.save(OUT / f"lab_{part}.npy", np.array([i for i, _ in items]))
        print(part, "done", len(items), f"{(time.time()-t0)/len(items)*1000:.0f} ms/img", flush=True)
json.dump(names, open(OUT / "names.json", "w"))
