"""Distil BioCLIP 2's image encoder into a compact student (ADR 0015) and measure it on the D5 evaluation set.

Steps (each resumable; `all` runs them in order):
  pool      collect open-licensed iNaturalist photos (no labels needed) and download them, small
  teacher   BioCLIP 2 text vectors per species, and image embeddings of every pool photo for a few fixed views
  train     train the student to reproduce the teacher embedding (cosine) and its species scores (KL)
  export    ONNX fp32 and fp16 of the student, text vectors, preprocessing, model card, photo attributions
  evaluate  top-1 / top-5 of the exported fp16 model on the test split of ml/spike-d5/eval-set.tsv, go / no-go
  fallback  BioCLIP (ViT-B/16) image encoder as fp16 ONNX with its text vectors, measured the same way

Test photographers are excluded from the pool, so the student never sees a test photo or its author's other photos.
Run `python distill.py all --work DIR` on a GPU, or add `--smoke` for a CPU check with a handful of photos.

Reuse between runs: `--save-state DIR` packs the photos, API cache, teacher embeddings and training checkpoint into
DIR after each step; `--restore-from DIR` (a saved state, or a results folder with pool.tsv and test.tsv) puts them
back before the run. A later run then skips what it already has: the photo search and downloads, the teacher views it
already computed (more `--views` only adds the new ones), and the training if its settings are unchanged.
"""
import argparse, csv, hashlib, io, json, math, random, shutil, subprocess, tarfile, time, urllib.parse, urllib.request
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image, ImageEnhance

REPO = Path(__file__).resolve().parents[2]
API = "https://api.inaturalist.org/v1"
UA = "redjeplant-ml-distill/0.1 (https://github.com/BiemansBusinessSolutions/bbs_redjeplant)"
PLANTAE = 47126
TEACHER = "hf-hub:imageomics/bioclip-2"
FALLBACK = "hf-hub:imageomics/bioclip"
IMAGENET = ([0.485, 0.456, 0.406], [0.229, 0.224, 0.225])
STORE_SHORT = 320  # pool photos are stored with this short side; views are cut from them


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


# ---------------------------------------------------------------- species, evaluation set

def species():
    """Scientific name -> row of data/curated/plants.tsv, in sorted order (class index = position)."""
    rows = {r["scientific_name"]: r for r in csv.DictReader(open(REPO / "data/curated/plants.tsv"), delimiter="\t")}
    return {n: rows[n] for n in sorted(rows)}


def eval_set():
    return list(csv.DictReader(open(REPO / "ml/spike-d5/eval-set.tsv"), delimiter="\t"))


# ---------------------------------------------------------------- views (shared by teacher and student)

def view_params(w, h, pid, v):
    """Crop box, flip and colour factors of view v of a photo. View 0 is the centre square (the eval view)."""
    if v == 0:
        s = min(w, h)
        return ((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s), False, (1.0, 1.0, 1.0)
    rng = random.Random(pid * 1009 + v)
    for _ in range(10):
        area = w * h * rng.uniform(0.25, 1.0)
        ar = math.exp(rng.uniform(math.log(3 / 4), math.log(4 / 3)))
        cw, ch = round(math.sqrt(area * ar)), round(math.sqrt(area / ar))
        if 0 < cw <= w and 0 < ch <= h:
            x, y = rng.randint(0, w - cw), rng.randint(0, h - ch)
            box = (x, y, x + cw, y + ch)
            break
    else:
        s = min(w, h); box = ((w - s) // 2, (h - s) // 2, (w - s) // 2 + s, (h - s) // 2 + s)
    return box, rng.random() < 0.5, tuple(rng.uniform(0.8, 1.2) for _ in range(3))


def make_view(img, pid, v, size):
    box, flip, (b, c, s) = view_params(*img.size, pid, v)
    out = img.crop(box).resize((size, size), Image.BICUBIC, reducing_gap=3.0)
    if flip:
        out = out.transpose(Image.FLIP_LEFT_RIGHT)
    if v:
        out = ImageEnhance.Color(ImageEnhance.Contrast(ImageEnhance.Brightness(out).enhance(b)).enhance(c)).enhance(s)
    return out


def to_tensor(img, mean, std):
    import torch
    x = torch.from_numpy(np.asarray(img, dtype=np.uint8).copy()).permute(2, 0, 1).float() / 255
    return (x - torch.tensor(mean).view(3, 1, 1)) / torch.tensor(std).view(3, 1, 1)


# ---------------------------------------------------------------- step 1: photo pool

class INat:
    def __init__(self, cache):
        self.cache = cache; cache.mkdir(parents=True, exist_ok=True); self.last = 0.0

    def get(self, path, **q):
        url = f"{API}/{path}?{urllib.parse.urlencode(q)}"
        f = self.cache / (hashlib.sha1(url.encode()).hexdigest() + ".json")
        if f.exists():
            return json.loads(f.read_text())
        for a in range(6):
            try:
                time.sleep(max(0.0, 1.05 - (time.time() - self.last)))  # iNaturalist asks for at most ~1 request/s
                self.last = time.time()
                with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": UA}), timeout=60) as r:
                    d = json.load(r)
                f.write_text(json.dumps(d)); return d
            except Exception as e:
                log("retry", e); time.sleep(5 * (a + 1))
        raise RuntimeError(f"iNaturalist request failed: {url}")

    def by_ids(self, ids):
        out = []
        for i in range(0, len(ids), 200):
            out += self.get("observations", id=",".join(map(str, ids[i:i + 200])), per_page=200)["results"]
        return out

    def search(self, limit, **q):
        """Up to `limit` observations, newest first, paged with id_below."""
        out, below = [], None
        while len(out) < limit:
            extra = {"id_below": below} if below else {}
            res = self.get("observations", per_page=200, order_by="id", order="desc", photos="true", **q, **extra)["results"]
            if not res:
                break
            out += res; below = res[-1]["id"]
            if len(res) < 200:
                break
        return out[:limit]


def photo_url(p, size="medium"):
    return (p.get("url") or "").replace("/square.", f"/{size}.")


def cmd_pool(a):
    """Build pool.tsv and test.tsv. With an existing pool (from --restore-from), only species never searched are added."""
    W = Path(a.work)
    sp = species(); names = list(sp)
    if a.smoke:  # the first species that have test photos
        in_test = {r["scientific_name"] for r in eval_set() if r["split"] == "test"}
        names = [n for n in names if n in in_test][: a.smoke_species]
    licences = a.licences.split(",")
    ref = json.load(open(REPO / "data/sources/inaturalist.json"))["taxa"]
    taxa = {n: ref[n]["taxon_id"] for n in names if n in ref}
    reuse = (W / "pool.tsv").exists() and (W / "test.tsv").exists() and not a.refetch
    pool = read_tsv(W / "pool.tsv") if reuse else []
    searched = set(json.load(open(W / "pool_species.json"))) if reuse and (W / "pool_species.json").exists() \
        else {r["source"] for r in pool}  # older pools: a species with photos was searched
    todo = {n: t for n, t in taxa.items() if n not in searched}
    if reuse:
        log(f"reusing pool.tsv ({len(pool)} photos); species not searched yet: {len(todo)} (use --refetch to search all again)")
    inat = INat(W / "cache/inat")
    ev = eval_set()
    test_rows = [r for r in ev if r["split"] == "test" and r["scientific_name"] in names]
    train_rows = [r for r in ev if r["split"] == "train" and r["scientific_name"] in names] if not reuse else []
    if a.smoke:
        test_rows = [r for n in names for r in [x for x in test_rows if x["scientific_name"] == n][: a.smoke_test]]
        train_rows = [r for n in names for r in [x for x in train_rows if x["scientific_name"] == n][: 2]]

    log(f"looking up {len(test_rows)} test and {len(train_rows)} train observations of the evaluation set")
    test_obs = {o["id"]: o for o in inat.by_ids(sorted({int(r["observation_id"]) for r in test_rows}))}
    train_obs = {o["id"]: o for o in inat.by_ids(sorted({int(r["observation_id"]) for r in train_rows}))}
    test_users = {(o.get("user") or {}).get("id") for o in test_obs.values()}
    ref_obs = {p["observation"] for t in ref.values() for p in t.get("photos", [])}
    skip_obs = set(test_obs) | ref_obs

    def photo_row(o, p, source):
        return {"photo_id": p["id"], "observation_id": o["id"], "source": source, "licence": p.get("license_code"),
                "attribution": p.get("attribution", ""), "captive": str(bool(o.get("captive"))).lower(), "url": photo_url(p),
                "user": (o.get("user") or {}).get("id", ""), "excluded": ""}

    if reuse:
        # the evaluation set may have grown since: keep every test observation and test photographer out of training.
        # Rows stay in pool.tsv (the teacher embeddings are aligned with it) but are marked excluded.
        unknown = sorted({int(r["observation_id"]) for r in pool if not r.get("user")})
        if unknown:
            log(f"looking up the photographers of {len(unknown)} pool observations (older pool without them)")
            users = {o["id"]: (o.get("user") or {}).get("id", "") for o in inat.by_ids(unknown)}
            for r in pool:
                if not r.get("user"):
                    r["user"] = users.get(int(r["observation_id"]), "")
        n_ex = 0
        for r in pool:
            bad = int(r["observation_id"]) in skip_obs or (r["user"] != "" and int(r["user"]) in test_users)
            r["excluded"] = "true" if bad else ""
            n_ex += bad
        log(f"pool photos excluded because of the evaluation set: {n_ex}")

    def find_photo(o, pid):
        return next((p for p in o.get("photos", []) if p["id"] == pid), None)

    test = []  # test split (evaluation only), rebuilt every time from eval-set.tsv
    for r in test_rows:
        o = test_obs.get(int(r["observation_id"])); p = o and find_photo(o, int(r["photo_id"]))
        if p:
            test.append(photo_row(o, p, r["scientific_name"]) | {"captive": r["captive"], "plant_set": r.get("plant_set", "")})
        else:
            log("test photo no longer available:", r["photo_id"])
    # pool: the eval train split first, then more observations per species, then any plants. New rows are appended.
    seen = {int(r["observation_id"]) for r in pool}

    def add(o, source, max_photos):
        if o["id"] in skip_obs or o["id"] in seen or (o.get("user") or {}).get("id") in test_users:
            return
        seen.add(o["id"])
        for p in [p for p in o.get("photos", []) if p.get("license_code") in licences][:max_photos]:
            pool.append(photo_row(o, p, source))

    for r in train_rows:
        o = train_obs.get(int(r["observation_id"]))
        p = o and find_photo(o, int(r["photo_id"]))
        if p and p.get("license_code") in licences and o["id"] not in seen:
            seen.add(o["id"]); pool.append(photo_row(o, p, r["scientific_name"]))
    per_species = a.smoke_pool if a.smoke else a.per_species
    for i, (n, tid) in enumerate(todo.items()):
        before = len(pool)
        for o in inat.search(per_species, taxon_id=tid, photo_license=",".join(licences)):
            add(o, n, a.photos_per_obs)
        searched.add(n)
        log(f"[{i + 1}/{len(todo)}] {n}: +{len(pool) - before} photos")
    if a.plantae and not a.smoke and not reuse:
        before = len(pool)
        for o in inat.search(a.plantae, taxon_id=PLANTAE, photo_license=",".join(licences), quality_grade="research"):
            add(o, "plantae", 1)
        log(f"other plants: +{len(pool) - before} photos")

    download(W, {"test": test, "pool": pool}, a.threads)
    json.dump(sorted(searched), open(W / "pool_species.json", "w"))
    json.dump(names, open(W / "names.json", "w"))


POOL_FIELDS = ["photo_id", "observation_id", "source", "licence", "attribution", "captive", "url", "user", "excluded", "plant_set"]
PLANT_SETS = {"d5": "existing plants", "added-2026-12-22": "added plants"}  # plant_set column of eval-set.tsv


def download(W, parts, threads):
    """Download missing photos (stored with a short side of STORE_SHORT) and write <part>.tsv with the ones present."""
    img = W / "img"; img.mkdir(parents=True, exist_ok=True)

    def dl(row):
        f = img / f"{row['photo_id']}.jpg"
        if f.exists():
            return True
        for _ in range(3):
            try:
                with urllib.request.urlopen(urllib.request.Request(row["url"], headers={"User-Agent": UA}), timeout=60) as r:
                    im = Image.open(io.BytesIO(r.read())).convert("RGB")
                s = STORE_SHORT / min(im.size)
                if s < 1:
                    im = im.resize((round(im.width * s), round(im.height * s)), Image.BICUBIC)
                im.save(f, quality=92); return True
            except Exception as e:
                err = e
        log("download failed", row["photo_id"], err); return False

    for name, rows in parts.items():
        missing = sum(not (img / f"{r['photo_id']}.jpg").exists() for r in rows)
        log(f"{name}: {len(rows)} photos, {missing} to download")
        with ThreadPoolExecutor(threads) as ex:
            ok = list(ex.map(dl, rows))
        kept = [r for r, k in zip(rows, ok) if k]
        with open(W / f"{name}.tsv", "w", newline="") as f:
            w = csv.DictWriter(f, fieldnames=POOL_FIELDS, delimiter="\t", extrasaction="ignore", restval="")
            w.writeheader(); w.writerows(kept)
        log(f"{name}: {len(kept)} photos")


def read_tsv(p):
    return list(csv.DictReader(open(p), delimiter="\t"))


# ---------------------------------------------------------------- step 2: teacher

def device():
    import torch
    return "cuda" if torch.cuda.is_available() else "cpu"


class ViewSet:
    """Photos x views as tensors for one model's input size and normalisation."""

    def __init__(self, img_dir, rows, views, size, mean, std):
        self.img, self.rows, self.views, self.size, self.mean, self.std = img_dir, rows, views, size, mean, std

    def __len__(self):
        return len(self.rows)

    def __getitem__(self, i):
        import torch
        pid = int(self.rows[i]["photo_id"])
        im = Image.open(self.img / f"{pid}.jpg").convert("RGB")
        return torch.stack([to_tensor(make_view(im, pid, v, self.size), self.mean, self.std) for v in self.views])


def embed(model_fn, ds, batch, workers):
    import torch
    dl = torch.utils.data.DataLoader(ds, batch_size=batch, num_workers=workers)
    out, t0, dev = [], time.time(), device()
    with torch.no_grad(), torch.autocast(dev, enabled=dev == "cuda"):
        for k, x in enumerate(dl):
            n, v = x.shape[:2]
            e = model_fn(x.flatten(0, 1).to(dev, non_blocking=True)).float()
            out.append(torch.nn.functional.normalize(e, dim=-1).view(n, v, -1).cpu().half().numpy())
            if k % 50 == 0:
                log(f"  {k * batch}/{len(ds)} photos, {time.time() - t0:.0f}s")
    return np.concatenate(out)


def clip_model(name):
    import open_clip
    m, _, _ = open_clip.create_model_and_transforms(name)
    cfg = m.visual.preprocess_cfg
    return m.eval().to(device()), open_clip.get_tokenizer(name), cfg["size"][0], cfg["mean"], cfg["std"]


def text_vectors(model, tok, names, sp):
    import torch
    styles = {
        "sci": lambda n: [f"a photo of {n}."],
        "sci_common": lambda n: [f"a photo of {n} with common name {c}." for c in sp[n]["name_en"].split("|")[:2]],
    }
    out = {}
    with torch.no_grad():
        for s, f in styles.items():
            vs = []
            for n in names:
                t = model.encode_text(tok(f(n)).to(device())).float()
                t = torch.nn.functional.normalize(t, dim=-1).mean(0); vs.append(torch.nn.functional.normalize(t, dim=0).cpu().numpy())
            out[s] = np.stack(vs)
    return out


def topk(S, y):
    r = (S > S[np.arange(len(y)), y][:, None]).sum(1)
    return float(np.mean(r < 1)), float(np.mean(r < 5))


def cmd_teacher(a):
    W = Path(a.work); T = W / "teacher"; T.mkdir(exist_ok=True)
    sp = species(); names = list(sp); idx = {n: i for i, n in enumerate(names)}
    model, tok, size, mean, std = clip_model(TEACHER)
    meta = json.load(open(T / "text.json")) if (T / "text.json").exists() else {}
    if (T / "text.npy").exists() and len(np.load(T / "text.npy")) != len(names):
        # the species list changed: new vectors with the prompt style chosen before (older states lack the list)
        log(f"species list changed ({len(np.load(T / 'text.npy'))} -> {len(names)}): recomputing the text vectors")
        np.save(T / "text.npy", text_vectors(model, tok, names, sp)[meta["prompt_style"]].astype(np.float32))
        json.dump(meta | {"species": len(names)}, open(T / "text.json", "w"))
    if not (T / "text.npy").exists():
        tv = text_vectors(model, tok, names, sp)
        # choose the prompt style on the labelled photos of the eval train split (never on the test split)
        pool = read_tsv(W / "pool.tsv")
        lab = [(k, idx[pool[k]["source"]]) for k in training_rows(pool) if pool[k]["source"] in idx][:3000]
        X = embed(model.encode_image, ViewSet(W / "img", [pool[k] for k, _ in lab], [0], size, mean, std), a.batch, a.workers)[:, 0].astype(np.float32)
        y = np.array([c for _, c in lab])
        scores = {s: topk(X @ v.T, y)[0] for s, v in tv.items()}
        best = max(scores, key=scores.get)
        log("prompt style top-1 on pool photos of our species:", scores, "->", best)
        np.save(T / "text.npy", tv[best].astype(np.float32))
        json.dump({"prompt_style": best, "scores": scores, "logit_scale": model.logit_scale.exp().item(), "species": len(names)},
                  open(T / "text.json", "w"))
    chunk = json.load(open(T / "chunks.json"))["chunk"] if (T / "chunks.json").exists() else a.chunk  # keep the old chunking
    json.dump({"chunk": chunk}, open(T / "chunks.json", "w"))
    for part, rows, nv in (("test", read_tsv(W / "test.tsv"), 1), ("pool", read_tsv(W / "pool.tsv"), a.views)):
        # embeddings are stored in row order: check that the rows they were made for are still the first rows
        # test ids live in test_rows.json: a test_ids.json from before 2026-12-23 may list ids that do not match its
        # embeddings (written after reusing embeddings of an older, shorter test split), so it is not trusted
        ids, idf = [r["photo_id"] for r in rows], T / ("test_rows.json" if part == "test" else "pool_ids.json")
        old = json.load(open(idf)) if idf.exists() else None
        unknown_test = part == "test" and old is None and any(T.glob("test_0*.npy"))
        if unknown_test or (old is not None and ids[:len(old)] != old):
            if part == "test":  # cheap: embed the test split again
                log("test split changed: embedding it again")
                for f in T.glob("test_0*.npy"):
                    f.unlink()
            else:
                raise SystemExit("pool.tsv no longer starts with the photos the teacher embedded; delete the teacher directory and rerun")
        json.dump(ids, open(idf, "w"))
        for c in range(0, len(rows), chunk):
            f = T / f"{part}_{c // chunk:04d}.npy"
            rs = rows[c:c + chunk]
            have = np.load(f) if f.exists() else None
            n_have, done = (0, 0) if have is None else have.shape[:2]
            changed = False
            if n_have > len(rs):
                raise SystemExit(f"{f} has more photos than {part}.tsv; delete the teacher directory and rerun")
            if have is not None and done < nv:  # more views for the photos it has
                log(f"teacher {part} photos {c}..{c + n_have}: views {done}..{nv - 1}")
                more = embed(model.encode_image, ViewSet(W / "img", rs[:n_have], list(range(done, nv)), size, mean, std), a.batch // (nv - done) or 1, a.workers)
                have, done, changed = np.concatenate([have, more], axis=1), nv, True
            if n_have < len(rs):  # photos appended to the pool (new species)
                v = max(nv, done)
                log(f"teacher {part} photos {c + n_have}..{c + len(rs)} of {len(rows)}: views 0..{v - 1}")
                new = embed(model.encode_image, ViewSet(W / "img", rs[n_have:], list(range(v)), size, mean, std), a.batch // v or 1, a.workers)
                have, changed = (new if have is None else np.concatenate([have, new], axis=0)), True
            if changed:
                np.save(f, have)
    Tx = np.load(T / "text.npy"); X = load_chunks(T, "test")[:, 0].astype(np.float32)
    test = read_tsv(W / "test.tsv"); y = np.array([idx[r["source"]] for r in test])
    t1, t5 = topk(X @ Tx.T, y)
    json.dump(groups(test, y, X, Tx) | {"top1": t1, "top5": t5, "n": len(y)}, open(T / "test_metrics.json", "w"))
    log(f"teacher (BioCLIP 2) on test: top-1 {t1:.3f} top-5 {t5:.3f} (n={len(y)})")


def load_chunks(T, part):
    return np.concatenate([np.load(f) for f in sorted(T.glob(f"{part}_*.npy"))])


# ---------------------------------------------------------------- step 3: student

def student(arch, dim, pretrained=True):
    import torch, timm

    class Student(torch.nn.Module):
        def __init__(s):
            super().__init__()
            s.body = timm.create_model(arch, pretrained=pretrained, num_classes=0)
            s.head = torch.nn.Linear(getattr(s.body, "head_hidden_size", None) or s.body.num_features, dim)

        def forward(s, x):
            return torch.nn.functional.normalize(s.head(s.body(x)), dim=-1)

    return Student()


def training_rows(rows):
    """Indices of the pool rows used for training (rows marked excluded are kept in pool.tsv only for alignment)."""
    return [k for k, r in enumerate(rows) if r.get("excluded") != "true"]


class TrainSet:
    def __init__(self, img_dir, rows, views, size, keep):
        self.img, self.rows, self.views, self.size, self.keep = img_dir, rows, views, size, keep

    def __len__(self):
        return len(self.keep)

    def __getitem__(self, j):
        import torch
        i = self.keep[j]
        pid = int(self.rows[i]["photo_id"]); v = int(torch.randint(self.views, ()))
        im = Image.open(self.img / f"{pid}.jpg").convert("RGB")
        return to_tensor(make_view(im, pid, v, self.size), *IMAGENET), i, v


def student_eval(model, W, size, a):
    sp = species(); idx = {n: i for i, n in enumerate(sp)}
    test = read_tsv(W / "test.tsv"); y = np.array([idx[r["source"]] for r in test])
    model.eval()
    X = embed(model, ViewSet(W / "img", test, [0], size, *IMAGENET), a.batch, a.workers)[:, 0].astype(np.float32)
    model.train()
    return topk(X @ np.load(W / "teacher/text.npy").T, y)


def cmd_train(a):
    import torch
    W = Path(a.work); R = W / "student"; R.mkdir(exist_ok=True); dev = device()
    torch.manual_seed(0)
    rows = read_tsv(W / "pool.tsv")
    target = torch.from_numpy(load_chunks(W / "teacher", "pool")[:, :a.views])  # photos x views x dim, fp16 (normalised per batch)
    assert len(target) == len(rows), "teacher embeddings do not match pool.tsv; delete teacher/pool_*.npy and rerun"
    assert target.shape[1] == a.views, f"teacher has {target.shape[1]} views, --views is {a.views}; run the teacher step"
    keep = training_rows(rows)
    setting = {k: getattr(a, k) for k in ("arch", "size", "epochs", "batch", "lr", "kd", "tau", "views")} | {"pool": len(rows), "train": len(keep)}
    if a.ce:
        setting["ce"] = a.ce  # older checkpoints have no "ce" key, so --ce 0 still resumes them
    # species label of each pool row from its iNaturalist observation; -1 for the extra "plantae" rows (no label used)
    sp_idx = {n: i for i, n in enumerate(species())}
    label = torch.tensor([sp_idx.get(r["source"], -1) for r in rows])
    text = torch.from_numpy(np.load(W / "teacher/text.npy")).to(dev)
    scale = json.load(open(W / "teacher/text.json"))["logit_scale"]
    model = student(a.arch, target.shape[-1]).to(dev)
    dl = torch.utils.data.DataLoader(TrainSet(W / "img", rows, target.shape[1], a.size, keep), batch_size=a.batch, shuffle=True,
                                     num_workers=a.workers, drop_last=len(keep) > a.batch, pin_memory=dev == "cuda", persistent_workers=a.workers > 0)
    opt = torch.optim.AdamW(model.parameters(), lr=a.lr, weight_decay=0.05)
    steps = a.epochs * len(dl)
    sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=a.lr, total_steps=steps, pct_start=min(0.1, 1 / a.epochs), anneal_strategy="cos")
    scaler = torch.amp.GradScaler(enabled=dev == "cuda")
    start, hist = 0, []
    ck = torch.load(R / "last.pt", map_location=dev) if (R / "last.pt").exists() else None
    if ck and ck.get("setting") != setting:
        log("checkpoint is from other settings, starting fresh:", ck.get("setting")); ck = None
    if not ck:
        log("training from scratch:", json.dumps(setting))
    if ck:
        model.load_state_dict(ck["model"]); opt.load_state_dict(ck["opt"]); sched.load_state_dict(ck["sched"]); scaler.load_state_dict(ck["scaler"])
        start, hist = ck["epoch"], ck["hist"]; log(f"resuming after epoch {start}")
    tau = a.tau
    for ep in range(start, a.epochs):
        t0, tot, n = time.time(), 0.0, 0
        for x, i, v in dl:
            x = x.to(dev, non_blocking=True); t = torch.nn.functional.normalize(target[i, v].to(dev, non_blocking=True).float(), dim=-1)
            with torch.autocast(dev, enabled=dev == "cuda"):
                s = model(x)
            s = s.float()
            l_emb = (1 - (s * t).sum(-1)).mean()
            l_kd = torch.nn.functional.kl_div(torch.log_softmax(scale * s @ text.T / tau, -1), torch.log_softmax(scale * t @ text.T / tau, -1),
                                              log_target=True, reduction="batchmean") * tau * tau
            loss = l_emb + a.kd * l_kd
            if a.ce:  # the photo's own species: corrects the student where the teacher confuses two names
                loss = loss + a.ce * torch.nn.functional.cross_entropy(scale * s @ text.T, label[i].to(dev), ignore_index=-1, label_smoothing=0.1)
            opt.zero_grad(set_to_none=True); scaler.scale(loss).backward(); scaler.step(opt); scaler.update(); sched.step()
            tot += loss.item() * len(x); n += len(x)
        h = {"epoch": ep + 1, "loss": tot / n, "seconds": round(time.time() - t0)}
        if (ep + 1) % a.eval_every == 0 or ep + 1 == a.epochs:
            h["test_top1"], h["test_top5"] = student_eval(model, W, a.size, a)  # for information only: no checkpoint selection
        hist.append(h); log(json.dumps(h))
        torch.save({"model": model.state_dict(), "opt": opt.state_dict(), "sched": sched.state_dict(), "scaler": scaler.state_dict(),
                    "epoch": ep + 1, "hist": hist, "setting": setting}, R / "last.pt")
        save_state(a, "train")
    torch.save(model.state_dict(), R / "student.pt")
    json.dump({"arch": a.arch, "size": a.size, "dim": target.shape[-1], "history": hist, "args": vars(a) | {"func": None}},
              open(R / "train.json", "w"), indent=1, default=str)


# ---------------------------------------------------------------- step 4: export

def onnx_export(model, size, path):
    import torch, onnx
    from onnxruntime.transformers.float16 import convert_float_to_float16
    model = model.cpu().eval()
    torch.onnx.export(model, torch.randn(1, 3, size, size), path, input_names=["pixels"], output_names=["embedding"],
                      dynamic_axes={"pixels": {0: "n"}, "embedding": {0: "n"}}, opset_version=17, dynamo=False)
    half = path.with_name(path.name.replace(".fp32.onnx", ".fp16.onnx"))
    onnx.save(convert_float_to_float16(onnx.load(path), keep_io_types=True), half)
    return half


def cmd_export(a):
    import torch
    W = Path(a.work); O = W / "out"; O.mkdir(exist_ok=True)
    meta = json.load(open(W / "student/train.json"))
    m = student(meta["arch"], meta["dim"], pretrained=False)
    m.load_state_dict(torch.load(W / "student/student.pt", map_location="cpu"))
    half = onnx_export(m, meta["size"], O / "student.fp32.onnx")
    np.save(O / "text_vectors.npy", np.load(W / "teacher/text.npy").astype(np.float16))
    json.dump(list(species()), open(O / "species.json", "w"), indent=0)
    json.dump({"input": "pixels", "output": "embedding (L2-normalised)", "size": meta["size"], "resize": "centre square crop, then bicubic resize",
               "mean": IMAGENET[0], "std": IMAGENET[1], "score": "embedding @ text_vectors.T, highest first",
               "logit_scale": json.load(open(W / "teacher/text.json"))["logit_scale"]}, open(O / "preprocess.json", "w"), indent=1)
    pool = [r for r in read_tsv(W / "pool.tsv") if r.get("excluded") != "true"]
    with open(O / "training-photos.tsv", "w", newline="") as f:
        w = csv.writer(f, delimiter="\t"); w.writerow(["photo_id", "observation_id", "licence", "attribution"])
        w.writerows([r["photo_id"], r["observation_id"], r["licence"], r["attribution"]] for r in pool)
    lic = defaultdict(int)
    for r in pool:
        lic[r["licence"]] += 1
    (O / "MODEL_CARD.md").write_text(model_card(meta, len(pool), dict(lic), half.stat().st_size, len(species())))
    log(f"exported {half.name}: {half.stat().st_size / 1e6:.1f} MB")


def training_line(meta):
    base = "Loss: cosine distance to the teacher embedding plus KL\n  divergence to the teacher's species scores"
    ce = meta.get("args", {}).get("ce")
    if not ce:
        return f"- Trained by distillation only: no species labels were used. {base} (see `ml/distill/distill.py`)."
    return (f"- Trained by distillation plus the iNaturalist species label of each training photo. {base}, plus\n"
            f"  {ce} × cross-entropy on the photo's own species (see `ml/distill/distill.py`).")


def model_card(meta, n, lic, size, n_species):
    return f"""# Red je plant identification student

- Architecture: `{meta['arch']}` (timm, ImageNet-1k weights, Apache-2.0) with a linear head to the {meta['dim']}-d BioCLIP 2 embedding.
- Teacher: [BioCLIP 2](https://huggingface.co/imageomics/bioclip-2) (MIT). The BioCLIP authors ask that derivatives are
  open source; Red je plant is source-available under PolyForm Noncommercial 1.0.0, and says so here openly.
{training_line(meta)}
- Training photos: {n} iNaturalist photos, licences {lic}; the attribution list is `training-photos.tsv`.
  Photographers of the test split are excluded.
- File: `student.fp16.onnx`, {size / 1e6:.1f} MB. Input {meta['size']}×{meta['size']} RGB, see `preprocess.json`.
- Species: {n_species} text vectors (`text_vectors.npy`, rows in the order of `species.json`), computed with BioCLIP 2.
  A new species needs a text vector and a training run that includes its photos: without training the student
  recognises new plants poorly (ADR 0017).
- Evaluation: `metrics.json`, on the test split of `ml/spike-d5/eval-set.tsv`, for the existing and the added plants
  separately (go: top-1 ≥ 75%, top-5 ≥ 90% for each, ADR 0015 and ADR 0017).
"""


# ---------------------------------------------------------------- step 5: evaluate

def onnx_embed(path, W, rows, size, mean, std, a):
    import onnxruntime as ort, torch
    prov = ["CUDAExecutionProvider", "CPUExecutionProvider"] if "CUDAExecutionProvider" in ort.get_available_providers() else ["CPUExecutionProvider"]
    s = ort.InferenceSession(str(path), providers=prov)
    dl = torch.utils.data.DataLoader(ViewSet(W / "img", rows, [0], size, mean, std), batch_size=32, num_workers=a.workers)
    return np.concatenate([s.run(None, {"pixels": x[:, 0].numpy()})[0] for x in dl])


def groups(test, y, X, T):
    S = X @ T.T; r = (S > S[np.arange(len(y)), y][:, None]).sum(1)
    cap = np.array([t["captive"] == "true" for t in test])
    sets = [(label, np.array([t.get("plant_set") == key for t in test])) for key, label in PLANT_SETS.items()]
    out = {}
    for g, k in [("all", np.ones(len(y), bool)), ("cultivated", cap), ("wild", ~cap)] + sets:
        if k.any():
            out[g] = {"n": int(k.sum()), "top1": float(np.mean(r[k] < 1)), "top5": float(np.mean(r[k] < 5))}
    return out


def cmd_evaluate(a):
    W = Path(a.work); O = W / "out"
    sp = species(); idx = {n: i for i, n in enumerate(sp)}
    test = read_tsv(W / "test.tsv"); y = np.array([idx[r["source"]] for r in test])
    pre = json.load(open(O / "preprocess.json")); T = np.load(O / "text_vectors.npy").astype(np.float32)
    res = {}
    for f in ("student.fp16.onnx", "student.fp32.onnx"):
        X = onnx_embed(O / f, W, test, pre["size"], pre["mean"], pre["std"], a)
        res[f] = groups(test, y, X, T) | {"mb": round((O / f).stat().st_size / 1e6, 1)}
        log(f, json.dumps(res[f]))
    res["teacher (BioCLIP 2, PyTorch)"] = json.load(open(W / "teacher/test_metrics.json"))
    s = res["student.fp16.onnx"]
    # go criterion (ADR 0015, ADR 0017): every plant set in the test split on its own, else the whole split
    parts = [g for g in PLANT_SETS.values() if g in s] or ["all"]
    res["go"] = {f"{g} top1>=0.75": s[g]["top1"] >= 0.75 for g in parts} | {f"{g} top5>=0.90": s[g]["top5"] >= 0.90 for g in parts}
    res["go"]["size<=30MB"] = s["mb"] <= 30
    res["decision"] = "GO: ship the student" if all(res["go"].values()) else \
        "NO GO: " + ", ".join(k for k, ok in res["go"].items() if not ok)
    if (O / "fallback/metrics.json").exists():
        res["fallback"] = json.load(open(O / "fallback/metrics.json"))
    # plants the student often gets wrong: kept in the list, but named in the model card (ADR 0017)
    X = onnx_embed(O / "student.fp16.onnx", W, test, pre["size"], pre["mean"], pre["std"], a)
    S = X @ T.T; ok = S.argmax(1) == y; names = list(sp)
    per = defaultdict(list)
    for i, k in enumerate(y):
        per[names[k]].append(bool(ok[i]))
    res["weak_plants"] = {n: {"n": len(v), "top1": round(float(np.mean(v)), 2)} for n, v in sorted(per.items(), key=lambda kv: np.mean(kv[1]))
                          if len(v) >= 3 and np.mean(v) < 0.5}
    if (O / "MODEL_CARD.md").exists() and res["weak_plants"]:
        card = (O / "MODEL_CARD.md").read_text().split("\n- Weak plants")[0].rstrip("\n") + "\n"
        card += "- Weak plants (top-1 below 50% on at least 3 test photos; still in the list): " + ", ".join(
            f"{n} ({v['top1']:.0%} of {v['n']})" for n, v in res["weak_plants"].items()) + ".\n"
        (O / "MODEL_CARD.md").write_text(card)
    json.dump(res, open(O / "metrics.json", "w"), indent=1)
    log(res["decision"], json.dumps(res["go"]))


# ---------------------------------------------------------------- step 6: fallback (BioCLIP, opt-in download)

def cmd_fallback(a):
    import torch
    W = Path(a.work); F = W / "out/fallback"; F.mkdir(parents=True, exist_ok=True)
    sp = species(); names = list(sp); idx = {n: i for i, n in enumerate(names)}
    model, tok, size, mean, std = clip_model(FALLBACK)
    T = text_vectors(model, tok, names, sp)["sci_common"]  # the spike's choice for BioCLIP
    np.save(F / "text_vectors.npy", T.astype(np.float16))

    class Vision(torch.nn.Module):
        def __init__(s, v):
            super().__init__(); s.v = v

        def forward(s, x):
            return torch.nn.functional.normalize(s.v(x), dim=-1)

    half = onnx_export(Vision(model.visual.float()), size, F / "bioclip.fp32.onnx")
    test = read_tsv(W / "test.tsv"); y = np.array([idx[r["source"]] for r in test])
    X = onnx_embed(half, W, test, size, mean, std, a)
    res = groups(test, y, X, T.astype(np.float16).astype(np.float32)) | {"mb": round(half.stat().st_size / 1e6, 1)}
    json.dump({"bioclip.fp16.onnx": res, "size": size, "mean": mean, "std": std}, open(F / "metrics.json", "w"), indent=1)
    (F / "bioclip.fp32.onnx").unlink()
    log("fallback BioCLIP fp16", json.dumps(res))


# ---------------------------------------------------------------- reuse between runs

STATE_FILES = ["pool.tsv", "test.tsv", "names.json", "pool_species.json", "teacher", "student/last.pt", "student/student.pt", "student/train.json"]


def copy_if_changed(src, dst):
    if not src.is_file():
        return
    st = src.stat()
    if dst.exists() and dst.stat().st_size == st.st_size and int(dst.stat().st_mtime) == int(st.st_mtime):
        return
    dst.parent.mkdir(parents=True, exist_ok=True); shutil.copy2(src, dst)


def save_state(a, after):
    """Pack what a later run can reuse into a.save_state: img.tar and cache.tar (rebuilt when they changed), the rest copied."""
    if not a.save_state:
        return
    W, S = Path(a.work), Path(a.save_state); S.mkdir(parents=True, exist_ok=True)
    man = json.load(open(S / "manifest.json")) if (S / "manifest.json").exists() else {}
    t0 = time.time()
    for d in ("img",):  # the iNaturalist cache is left out: pool.tsv and pool_species.json hold what a later run needs
        files = sorted((W / d).rglob("*")) if (W / d).exists() else []
        files = [f for f in files if f.is_file()]
        if not files or man.get(d) == len(files):
            continue
        with tarfile.open(S / f"{d}.tar.part", "w") as t:
            for f in files:
                t.add(f, arcname=str(f.relative_to(W)))
        (S / f"{d}.tar.part").replace(S / f"{d}.tar"); man[d] = len(files)
    for name in STATE_FILES:
        for src in sorted((W / name).rglob("*")) if (W / name).is_dir() else [W / name]:
            copy_if_changed(src, S / src.relative_to(W))
    man |= {"after": after, "saved": time.strftime("%Y-%m-%d %H:%M:%S")}
    json.dump(man, open(S / "manifest.json", "w"), indent=1)
    log(f"state saved to {S} after {after} ({time.time() - t0:.0f}s)")


def restore_state(a):
    """Copy a saved state (or the photo lists of a results folder) into the work directory; never overwrite newer files."""
    W = Path(a.work)
    for src in [Path(p) for p in a.restore_from.split(",") if p]:
        if (src / "manifest.json").exists():
            for d in ("img",):
                if (src / f"{d}.tar").exists():
                    with tarfile.open(src / f"{d}.tar") as t:
                        members = [m for m in t.getmembers() if m.isfile() and not (W / m.name).exists()]
                        try:
                            t.extractall(W, members=members, filter="data")
                        except TypeError:  # Python without tarfile filters; the archive is our own
                            t.extractall(W, members=members)
                    log(f"restored {len(members)} files of {d} from {src}")
            for name in STATE_FILES:
                for f in sorted((src / name).rglob("*")) if (src / name).is_dir() else [src / name]:
                    if not (W / f.relative_to(src)).exists():
                        copy_if_changed(f, W / f.relative_to(src))
            log(f"restored state from {src} (saved {json.load(open(src / 'manifest.json')).get('saved')})")
        elif (src / "pool.tsv").exists() and (src / "test.tsv").exists():
            for name in ("pool.tsv", "test.tsv"):
                if not (W / name).exists():
                    shutil.copy2(src / name, W / name)
            log(f"reusing the photo list of {src} (photos are downloaded again)")
        else:
            log(f"nothing to restore in {src}")


# ---------------------------------------------------------------- CLI

def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("step", choices=["pool", "teacher", "train", "export", "evaluate", "fallback", "all"])
    p.add_argument("--work", required=True, help="work directory (photos, embeddings, checkpoints, out/)")
    p.add_argument("--smoke", action="store_true", help="tiny CPU run: a few species and photos, one epoch")
    p.add_argument("--smoke-species", type=int, default=3)
    p.add_argument("--smoke-pool", type=int, default=6, help="observations per species in smoke mode")
    p.add_argument("--smoke-test", type=int, default=4, help="test photos per species in smoke mode")
    p.add_argument("--licences", default="cc0,cc-by", help="photo licences allowed in the pool")
    p.add_argument("--per-species", type=int, default=400, help="observations per species")
    p.add_argument("--photos-per-obs", type=int, default=2)
    p.add_argument("--plantae", type=int, default=20000, help="extra observations of any plant, for variety")
    p.add_argument("--threads", type=int, default=16, help="download threads")
    p.add_argument("--views", type=int, default=4, help="fixed views per photo with teacher targets (view 0 = centre)")
    p.add_argument("--chunk", type=int, default=8192)
    p.add_argument("--arch", default="mobilenetv4_conv_medium.e500_r256_in1k")
    p.add_argument("--size", type=int, default=256)
    p.add_argument("--epochs", type=int, default=30)
    p.add_argument("--batch", type=int, default=128)
    p.add_argument("--lr", type=float, default=2e-3)
    p.add_argument("--kd", type=float, default=1.0, help="weight of the KL term on species scores")
    p.add_argument("--ce", type=float, default=0.0, help="weight of cross-entropy on each photo's iNaturalist species label (0 = distillation only)")
    p.add_argument("--tau", type=float, default=2.0, help="temperature of the KL term")
    p.add_argument("--eval-every", type=int, default=5)
    p.add_argument("--workers", type=int, default=4)
    p.add_argument("--no-fallback", action="store_true", help="skip the BioCLIP fallback export in `all`")
    p.add_argument("--save-state", default="", help="directory to pack reusable work into after each step")
    p.add_argument("--restore-from", default="", help="comma-separated saved states or results folders to reuse")
    p.add_argument("--refetch", action="store_true", help="search iNaturalist again even if pool.tsv exists")
    a = p.parse_args()
    if a.smoke:
        a.views, a.epochs, a.batch, a.eval_every = min(a.views, 2), min(a.epochs, 1), min(a.batch, 8), 1
    Path(a.work).mkdir(parents=True, exist_ok=True)
    steps = {"pool": cmd_pool, "teacher": cmd_teacher, "train": cmd_train, "fallback": cmd_fallback, "export": cmd_export, "evaluate": cmd_evaluate}
    order = ["pool", "teacher", "train", "export"] + ([] if a.no_fallback else ["fallback"]) + ["evaluate"]
    commit = subprocess.run(["git", "-C", str(Path(__file__).parent), "rev-parse", "--short", "HEAD"], capture_output=True, text=True).stdout.strip()
    log("code", commit or "unknown", "| settings", json.dumps({k: v for k, v in vars(a).items() if k not in ("work", "save_state", "restore_from")}))
    if a.restore_from:
        restore_state(a)
    for s in (order if a.step == "all" else [a.step]):
        log(f"== {s}"); steps[s](a)
        if s in ("pool", "teacher"):
            save_state(a, s)


if __name__ == "__main__":
    main()
