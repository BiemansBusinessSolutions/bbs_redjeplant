"""Top-1/top-5 overall and by group, and how many photos can be answered on-device at >=90% / >=95% precision."""
import csv, json, sys, numpy as np
split = json.load(open("data/split.json")); names = sorted(split)
cat = {r["scientific_name"]: r["category"] for r in csv.DictReader(open(sys.argv[1]), delimiter="\t")}
ntrain = np.array([len(split[n]["train"]) for n in names])
y = np.load("emb/bioclip/lab_test.npy")
captive = np.array([o["captive"] for n in names for o in split[n]["test"]])
def softmax(S): S = S - S.max(1, keepdims=True); e = np.exp(S); return e / e.sum(1, keepdims=True)
models = {
  "BioCLIP zero-shot": 100 * np.load("emb/bioclip/img_test.npy") @ np.load("emb/bioclip/text_sci_common.npy").T,
  "BioCLIP + probe": np.load("emb/bioclip/probe_scores_test.npy"),
  "BioCLIP 2 zero-shot": 100 * np.load("emb/bioclip2/img_test.npy") @ np.load("emb/bioclip2/text_sci_common.npy").T,
}
try: models["MobileNetV4-M fine-tuned"] = np.load("runs/mnv4/logits_test.npy")
except FileNotFoundError: pass
groups = {"all": np.ones(len(y), bool), "indoor/both": np.array([cat[names[i]] in ("indoor", "both") for i in y]),
          "outdoor": np.array([cat[names[i]] == "outdoor" for i in y]), "captive photos": captive, "wild photos": ~captive,
          "species with <10 train photos": ntrain[y] < 10}
for m, S in models.items():
    r = (S > S[np.arange(len(y)), y][:, None]).sum(1); P = softmax(S); conf = P.max(1); ok = r == 0
    out = [f"{g}: n={k.sum()} top1 {np.mean(ok[k]):.3f} top5 {np.mean(r[k] < 5):.3f}" for g, k in groups.items()]
    cov = []
    for target in (0.90, 0.95):
        best = 0.0
        for t in np.unique(conf):
            k = conf >= t
            if ok[k].mean() >= target: best = max(best, k.mean())
        cov.append(f"answered at {target:.0%} precision: {best:.1%}")
    print(m, "\n  " + "\n  ".join(out + cov))
