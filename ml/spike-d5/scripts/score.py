import json, sys, numpy as np
from pathlib import Path
D = Path(sys.argv[1]); part = sys.argv[2] if len(sys.argv) > 2 else "test"
X, y = np.load(D / f"img_{part}.npy"), np.load(D / f"lab_{part}.npy")
for f in sorted(D.glob("text_*.npy")):
    s = X @ np.load(f).T; r = (s > s[np.arange(len(y)), y][:, None]).sum(1)
    print(f.stem, f"n={len(y)} top1={np.mean(r<1):.3f} top5={np.mean(r<5):.3f}")
