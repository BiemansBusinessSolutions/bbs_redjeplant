"""Fine-tune an ImageNet-pretrained timm model on the train split; report top-1/top-5 on the test split."""
import json, sys, time, numpy as np, torch, timm
import torch.nn.functional as F
from PIL import Image
from pathlib import Path
import torchvision.transforms.v2 as T
SPLIT, IMG, OUT = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
arch, epochs, size = sys.argv[4], int(sys.argv[5]), int(sys.argv[6])
torch.set_num_threads(4); torch.manual_seed(0)
split = json.load(open(SPLIT)); names = sorted(split)
def load(part, short):
    xs, ys = [], []
    for i, n in enumerate(names):
        for o in split[n][part]:
            im = Image.open(IMG / f"{o['photo']}.jpg").convert("RGB"); w, h = im.size; s = short / min(w, h)
            xs.append(torch.from_numpy(np.asarray(im.resize((round(w*s), round(h*s)), Image.BILINEAR))).permute(2, 0, 1)); ys.append(i)
    return xs, torch.tensor(ys)
mean, std = torch.tensor([0.485, 0.456, 0.406]).view(3,1,1), torch.tensor([0.229, 0.224, 0.225]).view(3,1,1)
train_tf = T.Compose([T.RandomResizedCrop(size, scale=(0.3, 1.0), antialias=True), T.RandomHorizontalFlip(), T.ColorJitter(0.2, 0.2, 0.2)])
test_tf = T.CenterCrop(size)
norm = lambda x: (x.float() / 255 - mean) / std
Xtr, ytr = load("train", int(size * 1.15)); Xte, yte = load("test", size)
print("train", len(Xtr), "test", len(Xte), flush=True)
model = timm.create_model(arch, pretrained=True, num_classes=len(names))
opt = torch.optim.AdamW(model.parameters(), lr=1e-3, weight_decay=0.05)
bs = 64; steps = epochs * ((len(Xtr) + bs - 1) // bs)
sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=1e-3, total_steps=steps, pct_start=0.15)
def evaluate():
    model.eval(); logits = []
    with torch.no_grad():
        for b in range(0, len(Xte), 128):
            logits.append(model(torch.stack([norm(test_tf(t)) for t in Xte[b:b+128]])))
    l = torch.cat(logits); r = (l > l[torch.arange(len(yte)), yte][:, None]).sum(1).numpy()
    return float(np.mean(r < 1)), float(np.mean(r < 5)), l.numpy()
for ep in range(epochs):
    model.train(); perm = torch.randperm(len(Xtr)); t0 = time.time(); tot = 0
    for b in range(0, len(perm), bs):
        idx = perm[b:b+bs]
        x = torch.stack([norm(train_tf(Xtr[i])) for i in idx])
        loss = F.cross_entropy(model(x), ytr[idx], label_smoothing=0.1)
        opt.zero_grad(); loss.backward(); opt.step(); sched.step(); tot += loss.item() * len(idx)
    t1, t5, _ = evaluate()
    print(f"epoch {ep+1}/{epochs} loss {tot/len(perm):.3f} test top1 {t1:.3f} top5 {t5:.3f} ({time.time()-t0:.0f}s)", flush=True)
OUT.mkdir(parents=True, exist_ok=True)
torch.save(model.state_dict(), OUT / "model.pt")
_, _, l = evaluate(); np.save(OUT / "logits_test.npy", l); np.save(OUT / "lab_test.npy", yte.numpy()); json.dump(names, open(OUT / "names.json", "w"))
