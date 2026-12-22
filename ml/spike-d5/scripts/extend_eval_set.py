"""Add test photos to eval-set.tsv for species that have none yet (the plants added on 2026-12-22, and older gaps).

Same rules as the D5 evaluation set: iNaturalist observations with a CC0 or CC BY photo, an ID confirmed by at least
one other person and nobody disagreeing, not one of our reference-photo observations, one photo per observation, at most
2 observations per photographer, photographers of cultivated plants first, up to 10 per species. Photographers of the
existing training split are skipped, so the new test photos never share a photographer with training photos there
(ml/distill also leaves test photographers out of its photo pool).

Usage: python -I extend_eval_set.py REPO CACHE_DIR   (rewrites REPO/ml/spike-d5/eval-set.tsv, sorted by species)
"""
import csv, hashlib, json, random, subprocess, sys, time, urllib.parse, urllib.request
from collections import defaultdict
from pathlib import Path

REPO, CACHE = Path(sys.argv[1]), Path(sys.argv[2])
API = "https://api.inaturalist.org/v1"
UA = "redjeplant-ml-eval/0.1 (https://github.com/BiemansBusinessSolutions/bbs_redjeplant)"
LIC = ["cc0", "cc-by"]
N_TEST, PER_USER = 10, 2
ORIGINAL = "1f0db06"  # last commit of data/curated/plants.tsv with the 282 plants of the D5 spike
EVAL = REPO / "ml/spike-d5/eval-set.tsv"
FIELDS = ["scientific_name", "split", "observation_id", "photo_id", "captive", "licence", "plant_set"]
CACHE.mkdir(parents=True, exist_ok=True)
last = [0.0]


def get(path, **q):
    url = f"{API}/{path}?{urllib.parse.urlencode(q)}"
    f = CACHE / (hashlib.sha1(url.encode()).hexdigest() + ".json")
    if f.exists():
        return json.loads(f.read_text())
    for a in range(6):
        try:
            time.sleep(max(0.0, 1.05 - (time.time() - last[0]))); last[0] = time.time()
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": UA}), timeout=60) as r:
                d = json.load(r)
            f.write_text(json.dumps(d)); return d
        except Exception as e:
            print("retry", e, file=sys.stderr); time.sleep(5 * (a + 1))
    raise RuntimeError(url)


def within(t, tid):
    return t.get("id") == tid or tid in (t.get("ancestor_ids") or [])


plants = [r["scientific_name"] for r in csv.DictReader(open(REPO / "data/curated/plants.tsv"), delimiter="\t")]
original = {l.split("\t")[0] for l in subprocess.run(["git", "-C", str(REPO), "show", f"{ORIGINAL}:data/curated/plants.tsv"],
                                                     capture_output=True, text=True, check=True).stdout.splitlines()[1:]}
assert len(original) == 282, len(original)
rows = list(csv.DictReader(open(EVAL), delimiter="\t"))
for r in rows:
    r.setdefault("plant_set", "")
    r["plant_set"] = r["plant_set"] or ("d5" if r["scientific_name"] in original else "added-2026-12-22")
have_test = {r["scientific_name"] for r in rows if r["split"] == "test"}
todo = [n for n in sorted(plants) if n not in have_test]
taxa = json.load(open(REPO / "data/sources/inaturalist.json"))["taxa"]
ref_obs = {p["observation"] for t in taxa.values() for p in t.get("photos", [])}
used_obs = {int(r["observation_id"]) for r in rows}

train_ids = sorted({int(r["observation_id"]) for r in rows if r["split"] == "train"})
train_users = set()
for i in range(0, len(train_ids), 200):
    for o in get("observations", id=",".join(map(str, train_ids[i:i + 200])), per_page=200)["results"]:
        train_users.add((o.get("user") or {}).get("id"))
print(f"{len(todo)} species without test photos; {len(train_users)} training photographers skipped", file=sys.stderr)

added = []
for k, name in enumerate(todo):
    tid = taxa[name]["taxon_id"]; cands = []
    for captive in ("true", "false"):
        q = {"taxon_id": tid, "captive": captive, "photos": "true", "photo_license": ",".join(LIC),
             "per_page": 200, "order_by": "id", "order": "desc"}
        if captive == "false":
            q["quality_grade"] = "research"
        for o in get("observations", **q)["results"]:
            owner = (o.get("user") or {}).get("id")
            if o["id"] in ref_obs or o["id"] in used_obs or owner in train_users or not o.get("photos"):
                continue
            agree = sum(1 for x in o.get("identifications", []) if x.get("current")
                        and (x.get("user") or {}).get("id") != owner and within(x.get("taxon") or {}, tid))
            if agree < 1 or (o.get("num_identification_disagreements") or 0) or not within(o.get("taxon") or {}, tid):
                continue
            p = o["photos"][0]
            if p.get("license_code") not in LIC:
                continue
            cands.append({"obs": o["id"], "photo": p["id"], "user": owner, "captive": captive == "true", "licence": p["license_code"]})
    rng = random.Random(name)
    by_user = defaultdict(list)
    for c in cands:
        by_user[c["user"]].append(c)
    users = list(by_user); rng.shuffle(users)
    users.sort(key=lambda u: -sum(c["captive"] for c in by_user[u]))  # photographers of cultivated plants first
    test = []
    for u in users:
        if len(test) >= N_TEST:
            break
        test += sorted(by_user[u], key=lambda c: not c["captive"])[:PER_USER][: N_TEST - len(test)]
    for c in test:
        added.append({"scientific_name": name, "split": "test", "observation_id": c["obs"], "photo_id": c["photo"],
                      "captive": str(c["captive"]).lower(), "licence": c["licence"],
                      "plant_set": "d5" if name in original else "added-2026-12-22"})
    print(f"[{k + 1}/{len(todo)}] {name}: {len(test)} test photos ({len(cands)} candidates)", file=sys.stderr)

order = {"test": 0, "train": 1}
out = sorted(rows + added, key=lambda r: (r["scientific_name"], order[r["split"]]))  # stable: keeps the old row order per species
with open(EVAL, "w", newline="") as f:
    w = csv.DictWriter(f, fieldnames=FIELDS, delimiter="\t", lineterminator="\n"); w.writeheader(); w.writerows(out)
print(f"added {len(added)} test photos for {len({r['scientific_name'] for r in added})} species", file=sys.stderr)
