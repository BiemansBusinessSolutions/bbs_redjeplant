"""Split candidates by observer into test (<=10/species) and train (<=30/species); download medium photos."""
import json, sys, urllib.request, random
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
CAND = Path(sys.argv[1]); IMG = Path(sys.argv[2]); SPLIT = Path(sys.argv[3])
UA = "redjeplant-ml-spike/0.1 (https://github.com/BiemansBusinessSolutions/bbs_redjeplant)"
N_TEST, N_TRAIN, PER_USER_TEST = 10, 30, 2
cand = json.load(open(CAND))
split = {}
for name, e in sorted(cand.items()):
    rng = random.Random(name)
    by_user = defaultdict(list)
    for o in e["obs"]: by_user[o["user"]].append(o)
    users = list(by_user); rng.shuffle(users)
    users.sort(key=lambda u: -sum(o["captive"] for o in by_user[u]))  # captive observers first for the test set
    test, train = [], []
    for u in users:
        if len(test) < N_TEST:
            os_ = sorted(by_user[u], key=lambda o: not o["captive"])[:PER_USER_TEST]
            test += os_[: N_TEST - len(test)]
        else:
            train += by_user[u]
    rng.shuffle(train)
    train.sort(key=lambda o: not o["captive"])  # stable: captive first, then wild
    split[name] = {"test": test, "train": train[:N_TRAIN]}
json.dump(split, open(SPLIT, "w"))
jobs = [(o["photo"], o["url"]) for s in split.values() for k in ("test", "train") for o in s[k]]
def dl(job):
    pid, url = job
    p = IMG / f"{pid}.jpg"
    if p.exists(): return 0
    u = url.replace("/square.", "/medium.")
    for _ in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=60) as r:
                p.write_bytes(r.read()); return 1
        except Exception as ex:
            err = ex
    print("fail", pid, err, file=sys.stderr); return 0
IMG.mkdir(parents=True, exist_ok=True)
with ThreadPoolExecutor(8) as ex: n = sum(ex.map(dl, jobs))
print(f"species {len(split)}, test {sum(len(s['test']) for s in split.values())}, train {sum(len(s['train']) for s in split.values())}, downloaded {n}")
