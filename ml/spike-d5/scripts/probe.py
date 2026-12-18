"""Prompt choice on the train split; a linear probe on frozen CLIP embeddings, initialised from the zero-shot text weights."""
import sys, numpy as np, torch, torch.nn.functional as F
D = sys.argv[1]; torch.set_num_threads(1); torch.manual_seed(0)
Xtr, ytr, Xte, yte = (np.load(f"{D}/{k}.npy") for k in ("img_train", "lab_train", "img_test", "lab_test"))
def acc(S, y):
    r = (S > S[np.arange(len(y)), y][:, None]).sum(1); return np.mean(r < 1), np.mean(r < 5)
best = max(("sci", "sci_common", "family_sci_common"), key=lambda s: acc(Xtr @ np.load(f"{D}/text_{s}.npy").T, ytr)[0])
for s in ("sci", "sci_common", "family_sci_common"):
    print(s, "train top1/top5 %.3f %.3f" % acc(Xtr @ np.load(f"{D}/text_{s}.npy").T, ytr), "| test %.3f %.3f" % acc(Xte @ np.load(f"{D}/text_{s}.npy").T, yte))
print("prompt chosen on train:", best)
T = torch.tensor(np.load(f"{D}/text_{best}.npy")); W = torch.nn.Parameter(T.clone()); b = torch.nn.Parameter(torch.zeros(len(T)))
X, y = torch.tensor(Xtr), torch.tensor(ytr)
opt = torch.optim.Adam([W, b], lr=1e-3)
for it in range(300):
    loss = F.cross_entropy(100 * X @ W.T + b, y) + 1.0 * ((W - T) ** 2).sum()  # stay close to zero-shot (classes without photos keep their text vector)
    opt.zero_grad(); loss.backward(); opt.step()
S = (100 * torch.tensor(Xte) @ W.T + b).detach().numpy()
print("linear probe (zero-shot init) test top1/top5 %.3f %.3f" % acc(S, yte))
np.save(f"{D}/probe_scores_test.npy", S)
