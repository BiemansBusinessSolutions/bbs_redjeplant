"""Collect candidate iNaturalist observations (open licence, verified ID) for each species."""
import json, sys, time, urllib.parse, urllib.request
from pathlib import Path
REPO = Path(sys.argv[1]); OUT = Path(sys.argv[2])
API = "https://api.inaturalist.org/v1"
UA = "redjeplant-ml-spike/0.1 (https://github.com/BiemansBusinessSolutions/bbs_redjeplant)"
LIC = ["cc0", "cc-by", "cc-by-sa"]
taxa = json.load(open(REPO / "data/sources/inaturalist.json"))["taxa"]
ref_obs = {p["observation"] for t in taxa.values() for p in t.get("photos", [])}
out = json.load(open(OUT)) if OUT.exists() else {}
def get(url):
    for a in range(5):
        try:
            time.sleep(1.05)
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": UA}), timeout=60) as r:
                return json.load(r)
        except Exception as e:
            print("retry", e, file=sys.stderr); time.sleep(5 * (a + 1))
    return {"results": []}
def within(t, tid): return t.get("id") == tid or tid in (t.get("ancestor_ids") or [])
for i, (name, t) in enumerate(sorted(taxa.items())):
    if name in out: continue
    tid = t["taxon_id"]; obs = []
    for captive in ("true", "false"):
        q = {"taxon_id": tid, "captive": captive, "photos": "true", "photo_license": ",".join(LIC),
             "per_page": 200, "order_by": "id", "order": "desc"}
        if captive == "false": q["quality_grade"] = "research"
        for o in get(f"{API}/observations?{urllib.parse.urlencode(q)}").get("results", []):
            if o["id"] in ref_obs or not o.get("photos"): continue
            owner = (o.get("user") or {}).get("id")
            agree = sum(1 for x in o.get("identifications", []) if x.get("current")
                        and (x.get("user") or {}).get("id") != owner and within(x.get("taxon") or {}, tid))
            if agree < 1 or (o.get("num_identification_disagreements") or 0) or not within(o.get("taxon") or {}, tid):
                continue
            p = o["photos"][0]
            if p.get("license_code") not in LIC: continue
            obs.append({"obs": o["id"], "photo": p["id"], "user": owner, "captive": captive == "true",
                        "licence": p["license_code"], "url": p.get("url", "")})
    out[name] = {"taxon_id": tid, "obs": obs}
    print(f"[{i+1}/{len(taxa)}] {name}: {sum(o['captive'] for o in obs)} captive, {len(obs)} total", file=sys.stderr)
    if i % 10 == 0: json.dump(out, open(OUT, "w"))
json.dump(out, open(OUT, "w"))
