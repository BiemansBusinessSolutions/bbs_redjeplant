"""Accuracy of the int8 ONNX BioCLIP vision tower (same preprocessing and text vectors as the PyTorch run)."""
import json, sys, numpy as np, onnxruntime as ort, open_clip
from PIL import Image
split = json.load(open("data/split.json")); names = sorted(split)
_, _, pre = open_clip.create_model_and_transforms("hf-hub:imageomics/bioclip")
s = ort.InferenceSession(sys.argv[1], providers=["CPUExecutionProvider"])
T = np.load("emb/bioclip/text_sci_common.npy"); y = np.load("emb/bioclip/lab_test.npy")
X = np.concatenate([s.run(None, {"pixels": pre(Image.open(f"data/img/{o['photo']}.jpg").convert("RGB"))[None].numpy()})[0]
                    for n in names for o in split[n]["test"]])
S = X @ T.T; r = (S > S[np.arange(len(y)), y][:, None]).sum(1)
print(sys.argv[1], f"top1 {np.mean(r<1):.3f} top5 {np.mean(r<5):.3f}")
